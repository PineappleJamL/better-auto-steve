package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.inventory.GenericInventoryPort.BackpackChangedException;
import org.betterautosteve.task.RecipeCapacityIssue;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SupplyLink;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 一轮只读预检。每刻只推进一次盘点、检索或分支选择，不持有任何投料或工作台执行回调。 */
final class ChainPreflight {
    private static final int MAX_UNLINKED_PER_TICK=16;
    interface Access {
        Scan poll(Job job,ChainStock stock,long demand)throws Exception;
        Map<SupplyLink,Job> search(Job job,List<SupplyMaterial> rows)throws Exception;
        default long reserve(Job job,ChainStock stock,SerialRouteRun.Missing need,String output){return 0;}
        default void release(Job job){}
    }
    static final class Job {
        final String scope;
        final ExecutionPlan plan;
        final SerialRoute route;
        final NeiSupplyCatalog.Candidate source;
        final StationBindings stations;
        final ExecutionPlan.Node target;
        private Map<String,Object> identity;
        Job(String scope,ExecutionPlan plan,SerialRoute route,NeiSupplyCatalog.Candidate source,
                StationBindings stations,ExecutionPlan.Node target){
            this.scope=scope;this.plan=plan;this.route=route;this.source=source;this.stations=stations;this.target=target;
        }
        String title(){
            if(target==null){return "主任务";}
            return source==null?"补料任务":"补料任务 · 第 "+source.id.substring(source.id.lastIndexOf('/')+1)+" 组";
        }
        String output(){
            if(target!=null){return target.output;}
            for(int id:plan.treeRoots){
                ExecutionPlan.Node node=SerialRecipeConfiguration.recipe(plan,id);
                if(node!=null){return node.output;}
            }
            return null;
        }
        String number(){return source==null?null:source.id.substring(source.id.lastIndexOf('/')+1);}
        Map<String,Object> identity(){
            if(identity==null){identity=StationBindings.configurationIdentity(plan);}
            return identity;
        }
        ChainReport.Problem problem(int id,String reason,boolean pending,List<RecipeCapacityIssue> issues){
            return problem(id,reason,pending,issues,null);
        }
        ChainReport.Problem dependency(SerialRecipePlan.DependencyFailure failure){
            Map<String,Object> proof=SerialRouteRun.dependencyDetails(failure);
            return problem(failure.recipeId,TaskFailureFeedback.dependencyReason(proof),true,Collections.emptyList(),proof);
        }
        private ChainReport.Problem problem(int id,String reason,boolean pending,List<RecipeCapacityIssue> issues,
                Map<String,Object> dependency){
            ExecutionPlan.Node node=SerialRecipeConfiguration.recipe(plan,id);
            SerialRecipeConfiguration.Group group=route.recipes==null?null:route.recipes.group(id);
            String step=null;
            List<String> circuits=new ArrayList<>();
            if(group!=null){
                int matches=0;
                for(SerialRoute.Node part:route.nodes){
                    if(!group.nodeIds.contains(part.id)){continue;}
                    if(part.kind.circuit()){circuits.add(String.valueOf(part.amount));}
                    else if(step==null&&!issues.isEmpty()&&part.id.equals(issues.get(0).nodeId)){step=part.id;}
                    else if(dependency!=null&&part.kind.input()&&part.identity!=null
                            &&part.identity.equals(dependency.get("identity"))
                            &&part.kind.fluid()==Boolean.TRUE.equals(dependency.get("fluid"))){
                        step=++matches==1?part.id:null;
                    }
                }
            }
            return new ChainReport.Problem(scope,title(),node==null?"任务预检":"配方 "+(id+1),String.join("、",circuits),
                    step,reason,id,pending,issues,node,dependency);
        }
    }
    static final class Need {
        final SerialRouteRun.Missing missing;
        final SupplyMaterial row;
        final ShortageLog.Stock stock;
        Need(SerialRouteRun.Missing missing,SupplyMaterial row){this(missing,row,null);}
        Need(SerialRouteRun.Missing missing,SupplyMaterial row,ShortageLog.Stock stock){
            this.missing=missing;this.row=row;this.stock=stock;
        }
    }
    static final class Scan {
        final List<Need> needs;
        final List<ChainReport.Problem> problems;
        final Set<String> skippedStores=new LinkedHashSet<>();
        final long surplus;
        private TaskMonitor monitor;
        private Map<String,String> catalysts=Collections.emptyMap();
        Scan(List<Need> needs,List<ChainReport.Problem> problems,long surplus){
            this.needs=needs;this.problems=problems;this.surplus=surplus;
        }
        static Scan read(Job job,SerialRouteWorldPort port,SerialRecipePlan.Result result){
            return read(job,result,Collections.emptyList(),port);
        }
        static Scan read(Job job,SerialRecipePlan.Result result,List<WorkbenchSelection> benches,SerialRouteWorldPort port){
            List<Need> needs=new ArrayList<>();
            // 同一身份拆到多个消费槽时，原始总需求只计一次。逐槽分配产生的独立需求则分别累计。
            Map<String,Long> available=new LinkedHashMap<>();
            Set<SerialRecipePlan.Missing> separate=new HashSet<>();
            for(SerialRecipePlan.Missing need:result.missing){
                if(need.routeNodeId!=null){separate.add(need);continue;}
                available.merge((need.fluid?"f:":"i:")+need.identity,need.required-need.amount,Math::addExact);
            }
            // 单人使用已复核容量和候选的现场端口，联机只使用本次已验证的树和回执。
            List<SerialRouteRun.Missing> local=port==null?null:port.preflightNeeds(result);
            int index=0;
            for(SerialRecipePlan.Missing source:result.supplyMissing){
                SerialRouteRun.Missing need=local==null?SupplyMaterial.preflightNeed(job.plan,job.route,result,source):local.get(index++);
                // 主路线先确认本来就需要的首批。若没收到概率产物，实际路线仍按新鲜库存报告缺量。
                if(job.target==null&&!result.incidentalBatches.isEmpty()){continue;}
                SupplyMaterial row=(port==null?SupplyMaterial.missing(job.plan,job.route,need,benches):port.supplyMaterials(need)).get(0);
                if(port!=null&&(port.uncertainPreflight(need.identity,need.fluid)
                        ||row.outputs.keySet().stream().anyMatch(id->port.uncertainPreflight(id,need.fluid)))){continue;}
                String key=(need.fluid?"f:":"i:")+need.identity;
                long required=source.required;
                if(!separate.contains(source)){
                    required=Math.addExact(row.amount,available.getOrDefault(key,0L));
                    available.remove(key);
                }
                needs.add(new Need(need,new SupplyMaterial(row.identity,row.fluid,row.recipeId,row.amount,
                        row.outputs,row.configured,required,false),port==null?null:port.shortageStock(source)));
            }
            Map<Integer,List<RecipeCapacityIssue>> byRecipe=new LinkedHashMap<>();
            for(RecipeCapacityIssue issue:result.capacityIssues){
                byRecipe.computeIfAbsent(issue.recipeId,k->new ArrayList<>()).add(issue);
            }
            List<ChainReport.Problem> problems=new ArrayList<>();
            if(port!=null){
                for(String reason:port.preflightProblems()){
                    problems.add(job.problem(-1,reason,true,Collections.emptyList()));
                }
                port.addCatalystReport(job,needs,problems);
            }
            byRecipe.forEach((id,issues)->problems.add(job.problem(id,"绑定容量不足",false,issues)));
            result.unverified.forEach((id,reason)->problems.add(job.problem(id,reason,true,Collections.emptyList())));
            if(result.dependencyFailure!=null){problems.add(job.dependency(result.dependencyFailure));}
            Scan scan=new Scan(needs,problems,job.target==null?0:result.surplus(job.target.output,
                    job.target.outputKind==ExecutionPlan.OutputKind.FLUID_MB));
            if(port!=null){
                scan.skippedStores.addAll(port.preflightSkippedStores());
                scan.monitor=port.monitor;
                scan.catalysts=port.checkedCatalysts();
            }
            return scan;
        }
    }
    private static final class Result {
        final List<Need> missing=new ArrayList<>();
        final List<ChainReport.Group> groups=new ArrayList<>();
        final List<ChainReport.Problem> problems=new ArrayList<>();
        final Map<String,TaskMonitor> monitors=new LinkedHashMap<>();
        final Map<String,Map<String,String>> catalysts=new LinkedHashMap<>();
        final Map<String,SupplyLink> preferred=new LinkedHashMap<>();
        final Map<String,ChainStock.Bag> reservations=new LinkedHashMap<>();
        final Map<SupplyLink,Long> surplus=new LinkedHashMap<>();
        ChainStock stock;
        Result(ChainStock stock){this.stock=stock;}
        boolean ready(){return missing.isEmpty()&&problems.isEmpty();}
        void accept(Result child){
            stock=child.stock;surplus.clear();surplus.putAll(child.surplus);
            missing.addAll(child.missing);problems.addAll(child.problems);groups.addAll(child.groups);
            child.preferred.forEach(preferred::putIfAbsent);
            reservations.putAll(child.reservations);
            monitors.putAll(child.monitors);
            catalysts.putAll(child.catalysts);
        }
    }
    private static final class Frame {
        final Job job;
        final String path;
        final long demand;
        final Result result;
        final List<SupplyLink> selected;
        Map<String,List<SupplyLink>> priorities;
        final List<SupplyMaterial> rows=new ArrayList<>();
        final Map<SupplyLink,NeiSupplyCatalog.Candidate> options=new LinkedHashMap<>();
        final Set<SupplyLink> tried=new HashSet<>();
        Scan scan;
        Map<SupplyLink,Job> sources;
        int index;
        SupplyLink link;
        Result fallback;
        SupplyLink fallbackLink;
        final List<Result> backups=new ArrayList<>();
        final Map<String,ChainStock.Bag> afterChild=new LinkedHashMap<>();
        final ChainStock.Bag initial=new ChainStock.Bag();
        ChainStock.Bag ownStorage;
        final Set<SupplyLink> cyclic=new HashSet<>();
        Frame(Job job,long demand,Result result,Map<String,List<SupplyLink>> selections,String path){
            this.path=path;
            this.job=job;this.demand=demand;this.result=result;
            initial.copyFrom(result.stock.carried);
            selected=selections.getOrDefault(job.scope,job.route.supplyLinks);
        }
        List<SupplyLink> links(boolean fluid,String material){
            // 无缺口不建立索引。只复用本层授权的顺序，实际候选、库存和分支尝试仍逐项核验。
            if(selected.size()<2){return selected;}
            if(priorities==null){priorities=SupplyPriority.byMaterial(selected);}
            return priorities.getOrDefault(SupplyPriority.key(fluid,material),Collections.emptyList());
        }
        void advance(){
            index++;tried.clear();fallback=null;fallbackLink=null;backups.clear();link=null;
        }
        void choose(SupplyLink chosen,Result child){
            String branch=path+key(job.scope,scan.needs.get(index).missing);
            result.preferred.putIfAbsent(branch,chosen);
            afterChild.putIfAbsent(branch,child.stock.carried);
            result.accept(child);
            if(fallback!=null&&child!=fallback){backups.add(0,fallback);}
            for(Result backup:backups){
                for(ChainReport.Group group:backup.groups){result.groups.add(group.alternative());}
            }
            advance();
        }
        void receive(Result child){
            if(child.ready()){choose(link,child);return;}
            // 优先展示第一条可核算的缺料方案。无法核实的方案不抢占其库存。
            if(fallback==null||!fallback.problems.isEmpty()&&child.problems.isEmpty()){
                if(fallback!=null){backups.add(fallback);}
                fallback=child;fallbackLink=link;
            }else{backups.add(child);}
        }
    }
    private final ArrayDeque<Frame> stack=new ArrayDeque<>();
    // 仓储池由全链共享。已确认失效的站点只供缺料时提示，不参与分支选择或就绪判定。
    private final Set<String> skippedStores=new LinkedHashSet<>();
    private final Map<String,List<SupplyLink>> selections;
    private final Access access;
    private final Map<String,Job> jobs=new LinkedHashMap<>();
    private Result finished;
    private ChainReport report;
    private boolean incompleteStorage;
    void unverifiedStorage(List<String> reasons){
        if(reasons.isEmpty()){return;}
        Frame root=stack.getLast();
        incompleteStorage=true;
        for(String reason:reasons){root.result.problems.add(root.job.problem(-1,reason,true,Collections.emptyList()));}
    }
    private int started;
    ChainPreflight(Job root,Access access,Map<String,List<SupplyLink>> selections){
        this.access=access;this.selections=selections;
        stack.push(new Frame(root,0,new Result(new ChainStock()),selections,""));
        jobs.put(root.scope,root);
    }
    boolean done(){return finished!=null;}
    boolean ready(){return done()&&finished.ready();}
    Map<String,TaskMonitor> monitors(){return Collections.unmodifiableMap(finished.monitors);}
    Map<String,Map<String,String>> catalysts(){return Collections.unmodifiableMap(finished.catalysts);}
    boolean visitedChild(){return started>0;}
    Job job(String scope){return jobs.get(scope);}
    Job currentJob(){return stack.isEmpty()?null:stack.peek().job;}
    String status(){return stack.isEmpty()?"已核对任务链":stack.peek().job.title()+
            (stack.peek().scan==null?" · 核对库存":" · 核对补料来源");}
    static String key(String scope,SerialRouteRun.Missing need){
        return scope+"|"+need.nodeIndex+"|"+(need.fluid?"f:":"i:")+need.identity.length()+":"+need.identity;
    }
    SupplyLink preferred(String scope,SerialRouteRun.Missing need){
        return finished.preferred.get(key(scope,need));
    }
    Map<String,SupplyLink> decisions(){return Collections.unmodifiableMap(finished.preferred);}
    Map<String,ChainStock.Bag> reservations(){return Collections.unmodifiableMap(finished.reservations);}
    void cancel(){while(!stack.isEmpty()){access.release(stack.pop().job);}}
    private boolean sameAncestor(Job next){
        for(Frame frame:stack){
            if(next.identity().equals(frame.job.identity())){return true;}
        }
        return false;
    }
    void tick()throws Exception {
        if(done()){return;}
        Frame frame=stack.peek();
        Job job=frame.job;
        if(frame.scan==null){
            try{frame.scan=access.poll(job,frame.result.stock,frame.demand);}
            catch(ChainStock.Changed|BackpackChangedException changed){throw changed;}
            catch(SerialRecipePlan.DependencyFailure failure){
                frame.scan=new Scan(Collections.emptyList(),Collections.singletonList(job.dependency(failure)),0);
            }
            catch(Exception failure){
                int id=job.target==null?-1:job.target.id;
                ChainReport.Problem problem=job.problem(id,"无法核实库存："+failure.getMessage(),true,Collections.emptyList());
                frame.scan=new Scan(Collections.emptyList(),Collections.singletonList(problem),0);
            }
            if(frame.scan==null){return;}
            skippedStores.addAll(frame.scan.skippedStores);
            if(frame.scan.monitor!=null){frame.result.monitors.put(frame.path,frame.scan.monitor);}
            if(!frame.scan.catalysts.isEmpty()){frame.result.catalysts.put(frame.path+"#"+job.scope,frame.scan.catalysts);}
            frame.ownStorage=frame.result.stock.carried.storageAfter(frame.initial);
            frame.result.problems.addAll(frame.scan.problems);
            // 共享仓储目录未核实，仍盘点已知站点，但不能从不完整的仓储池推断净缺口或启动下级。
            if(!incompleteStorage){for(Need need:frame.scan.needs){frame.rows.add(need.row);}}
            if(!frame.rows.isEmpty()){return;}
        }
        if(frame.sources==null){
            if(frame.rows.stream().noneMatch(row->!row.configured&&!row.outputs.isEmpty())){
                frame.sources=Collections.emptyMap();
            }else{
                try{frame.sources=access.search(job,frame.rows);}
                catch(Exception failure){
                    if(!ChainStorageSearch.localDiscoveryFailure(failure)){throw failure;}
                    frame.sources=Collections.emptyMap();
                    frame.result.problems.add(job.problem(-1,"无法核实补料来源："+failure.getMessage(),true,Collections.emptyList()));
                }
                if(frame.sources==null){return;}
            }
            // 一棵多产物树可对应多个 Job。只在同一祖先路径内共享树身份比较。
            Set<String> ancestors=new HashSet<>();
            for(Frame ancestor:stack){ancestors.add(ancestor.job.scope);}
            Map<ExecutionPlan,Boolean> cycles=new java.util.IdentityHashMap<>();
            for(Map.Entry<SupplyLink,Job> entry:frame.sources.entrySet()){
                Job next=entry.getValue();
                SupplyLink link=entry.getKey();
                if(!ancestors.contains(next.scope)&&!cycles.computeIfAbsent(next.plan,ignored->sameAncestor(next))){
                    frame.options.put(link,next.source);
                }else{frame.cyclic.add(link);}
            }
        }
        // 已查完来源且没有授权链接的缺口只需汇总。分片处理，遇链接仍只推进一次分支选择。
        for(int count=0;frame.index<frame.rows.size();count++){
            if(count>=MAX_UNLINKED_PER_TICK){return;}
            SupplyMaterial row=frame.rows.get(frame.index);
            if(SupplyPriority.linked(row,frame.links(row.fluid,row.identity))){break;}
            frame.result.missing.add(frame.scan.needs.get(frame.index));
            frame.advance();
        }
        if(frame.index>=frame.rows.size()){finish(frame);return;}
        Need need=frame.scan.needs.get(frame.index);
        List<SupplyLink> selected=frame.links(need.row.fluid,need.row.identity);
        SupplyLink chosen=SupplyPriority.first(need.row,selected,frame.options.keySet(),frame.tried);
        if(chosen==null){
            if(frame.fallback!=null){
                frame.choose(frame.fallbackLink,frame.fallback);
            }else{
                frame.result.missing.add(need);
                int id=owner(job,need);
                frame.result.problems.add(job.problem(id,SupplyPriority.first(need.row,selected,frame.cyclic,Collections.emptySet())!=null
                        ?"补料任务循环依赖":"链接失效或生产配置无法核实",
                        true,Collections.emptyList()));
                frame.advance();
            }
            return;
        }
        frame.link=chosen;
        frame.tried.add(chosen);
        Job next=frame.sources.get(chosen);
        if(stack.size()>16||started>=128){
            frame.result.problems.add(job.problem(owner(job,need),"补料核算达到本轮上限",true,Collections.emptyList()));
            frame.advance();return;
        }
        Result branch=new Result(frame.result.stock.copy());
        branch.surplus.putAll(frame.result.surplus);
        long required=Math.addExact(need.row.outputs.get(chosen.output),
                access.reserve(job,branch.stock,need.missing,chosen.output));
        long extra=branch.surplus.getOrDefault(chosen,0L);
        if(extra>=required){
            branch.surplus.put(chosen,extra-required);frame.choose(chosen,branch);return;
        }
        branch.surplus.remove(chosen);
        jobs.put(next.scope,next);started++;
        stack.push(new Frame(next,required-extra,branch,selections,frame.path+key(job.scope,need.missing)));
    }
    private static int owner(Job job,Need need){
        int pos=need.missing.nodeIndex;
        if(pos>=0&&pos<job.route.nodes.size()&&job.route.recipes!=null){
            SerialRecipeConfiguration.Group group=job.route.recipes.groupFor(job.route.nodes.get(pos).id);
            if(group!=null){return group.recipeNodeId;}
        }
        return need.row.recipeId;
    }
    private void finish(Frame frame){
        stack.pop();access.release(frame.job);
        Result result=frame.result;
        // 差量只含后续入选的兄弟任务。父任务的仓储按物理位置保留，背包由正式盘点重新计算。
        frame.afterChild.forEach((path,previous)->{
            ChainStock.Bag later=result.stock.carried.after(previous);
            later.includeParent(frame.ownStorage);
            if(!later.empty()){result.reservations.put(path,later);}
        });
        if(!frame.rows.isEmpty()||!result.problems.isEmpty()){
            List<ChainReport.Problem> local=new ArrayList<>();
            for(ChainReport.Problem p:result.problems){if(p.scope.equals(frame.job.scope)){local.add(p);}}
            result.groups.add(0,new ChainReport.Group(frame.job.scope,frame.job.title(),false,frame.rows,
                    frame.selected,frame.options,frame.job.source,local,frame.job.output(),frame.job.number()));
        }
        if(stack.isEmpty()){finished=result;return;}
        Frame parent=stack.peek();
        if(frame.scan.surplus>0&&result.problems.isEmpty()){
            result.surplus.merge(parent.link,frame.scan.surplus,Math::addExact);
        }
        parent.receive(result);
    }
    static List<SupplyLink> merge(ChainReport report,String scope,List<SupplyLink> original,
            List<SupplyLink> before,List<SupplyLink> after){
        Set<SupplyLink> available=new HashSet<>();
        Map<String,SupplyMaterial> rows=new LinkedHashMap<>();
        for(ChainReport.Group group:report.usages.isEmpty()?report.groups:report.usages){
            if(group.alternative||!group.scope.equals(scope)){continue;}
            available.addAll(group.available.keySet());
            for(SupplyMaterial row:group.materials){
                if(row.configured||row.outputs.isEmpty()){continue;}
                String key=(row.fluid?"f:":"i:")+row.identity;
                SupplyMaterial previous=rows.get(key);
                if(previous==null){rows.put(key,row);continue;}
                Map<String,Long> outputs=new LinkedHashMap<>(previous.outputs);
                outputs.putAll(row.outputs);
                rows.put(key,new SupplyMaterial(row.identity,row.fluid,-1,Math.addExact(previous.amount,row.amount),outputs,false));
            }
        }
        List<SupplyMaterial> changed=SupplyPriority.changed(new ArrayList<>(rows.values()),before,after);
        if(changed.isEmpty()){throw new IllegalArgumentException("当前任务没有可修改的缺料链接");}
        if(report.usages.isEmpty()){return SupplyPriority.merge(changed,original,after,available);}
        // 草稿携带整棵树。只替换实际改动的材料，连同已不属于该槽候选的失效旧链接一起撤下。
        Map<String,List<SupplyLink>> previous=SupplyPriority.byMaterial(before),draft=SupplyPriority.byMaterial(after);
        Set<String> keys=new HashSet<>(previous.keySet());
        keys.addAll(draft.keySet());
        keys.removeIf(key->java.util.Objects.equals(previous.get(key),draft.get(key)));
        if(!rows.keySet().containsAll(keys)){throw new IllegalArgumentException("链接修改超出本轮材料范围");}
        List<SupplyLink> result=new ArrayList<>();
        for(SupplyLink link:original){
            if(!keys.contains(SupplyPriority.key(link.fluid,link.material))){result.add(link);}
        }
        for(SupplyLink link:after){
            String key=SupplyPriority.key(link.fluid,link.material);
            if(!keys.contains(key)){continue;}
            if(!rows.get(key).outputs.containsKey(link.output)||!available.contains(link)){
                throw new IllegalArgumentException("所选链接不属于当前可用任务");
            }
            result.add(link);
        }
        return result;
    }
    ChainReport report(){
        if(report==null){
            List<SupplyMaterial> rows=new ArrayList<>(finished.missing.size());
            for(Need need:finished.missing){rows.add(need.row);}
            report=new ChainReport(rows,finished.groups,finished.problems,skippedStores);
        }
        return report;
    }
    void logShortages(String run,java.util.function.Consumer<String> log){
        ShortageLog.report(run,report(),finished.missing,log);
    }
}
