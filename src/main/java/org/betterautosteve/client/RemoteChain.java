package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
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

/** 联机先核实每条已选链接，再走访主树与所有下级共用的仓储。此阶段没有世界写入口。 */
final class RemoteChain {
    interface Catalog {
        Map<SupplyLink,Job> search(Job parent,List<SupplyMaterial> rows)throws Exception;
        void cancel();
    }

    private final Job root;
    private final ChainStorageSearch discovery;
    private final Catalog catalog;
    private final Map<String,Map<SupplyLink,Job>> found=new LinkedHashMap<>();
    private final Map<String,Map<SupplyLink,Job>> selected=new LinkedHashMap<>();
    private final Map<String,List<WorkbenchSelection>> benches=new LinkedHashMap<>();
    private List<Job> order;
    private int parentIndex,linkIndex;
    private Map<String,List<SupplyMaterial>> byOutput;
    private Map<SupplyLink,Job> current;
    private boolean cancelled,done;

    private final ChainPreflight.Access access=new ChainPreflight.Access(){
        @Override public ChainPreflight.Scan poll(Job job,ChainStock stock,long demand){
            throw new UnsupportedOperationException("联机任务链核验不能访问单人库存");
        }
        @Override public Map<SupplyLink,Job> search(Job job,List<SupplyMaterial> rows)throws Exception {
            Map<SupplyLink,Job> verified=catalog.search(job,rows);
            if(verified!=null){found.put(job.scope,verified);}
            return verified;
        }
    };

    RemoteChain(Path folder,ExecutorService files,String episode,Job root,List<WorkbenchSelection> rootBenches){
        this(root,rootBenches,new NativeCatalog(folder,files,episode,root.route));
    }

    RemoteChain(Job main,List<WorkbenchSelection> rootBenches,Catalog catalog){
        root=main.scope==null||main.scope.isEmpty()
                ?new Job("remote-main",main.plan,main.route,main.source,main.stations,null):main;
        this.catalog=catalog;
        benches.put(root.scope,Collections.unmodifiableList(new ArrayList<>(rootBenches)));
        discovery=new ChainStorageSearch(root,Collections.emptyMap(),benches.get(root.scope));
    }

    boolean tick()throws Exception {
        if(cancelled||done){return done;}
        if(order==null){
            if(!discovery.tick(access)){return false;}
            if(!discovery.problems().isEmpty()){throw new IllegalStateException(discovery.problems().get(0));}
            order=Collections.unmodifiableList(new ArrayList<>(discovery.jobs().values()));
        }
        Job parent=order.get(parentIndex);
        if(current==null){
            requireContext(parent);
            if(parent!=root){
                benches.put(parent.scope,parent.source==null?Collections.emptyList():
                        Collections.unmodifiableList(new ArrayList<>(parent.source.selections.workbenches)));
            }
            current=new LinkedHashMap<>();
            byOutput=parent.route.supplyLinks.isEmpty()?Collections.emptyMap():
                    SupplyLinkSearch.byOutput(SupplyMaterial.all(parent.plan,parent.route,benches.get(parent.scope)));
        }
        for(int n=0;linkIndex<parent.route.supplyLinks.size();n++){
            if(n==16){return false;}
            SupplyLink link=parent.route.supplyLinks.get(linkIndex++);
            Job first=discovery.jobs().get(link.treeScope);
            if(first==null||first==root||first==parent||first.identity().equals(root.identity())
                    ||first.identity().equals(parent.identity())){continue;}
            // 仓储按书签去重。菱形可沿用已核实的目标，多根则必须取本链接独立核实的那一根。
            Job child=found.getOrDefault(parent.scope,Collections.emptyMap()).getOrDefault(link,first);
            if(child.target==null||!child.scope.equals(first.scope)||!child.identity().equals(first.identity())){
                throw new IllegalStateException("核验期间补料书签已变化，请重新开始");
            }
            requireContext(child);
            for(SupplyMaterial row:byOutput.getOrDefault(link.output,Collections.emptyList())){
                if(!row.configured&&link.equals(SupplyLinkSearch.link(row,child.target,child.scope))){
                    current.put(link,child);break;
                }
            }
        }
        selected.put(parent.scope,Collections.unmodifiableMap(current));
        found.remove(parent.scope);
        current=null;byOutput=null;linkIndex=0;
        done=++parentIndex==order.size();
        return done;
    }

    private void requireContext(Job job){
        SerialRoute route=job.route;
        StationBindings stations=job.stations;
        // 未单独配置仓储时只贡献路线本身的许可，仍须核实这棵树的身份。
        boolean wrongStorage=stations!=null&&(!route.worldKey.equals(stations.worldKey)
                ||!route.playerUuid.equals(stations.playerUuid)||route.dimension!=stations.dimension);
        if(!root.route.worldKey.equals(route.worldKey)||!root.route.playerUuid.equals(route.playerUuid)
                ||root.route.dimension!=route.dimension||wrongStorage){
            throw new IllegalStateException("联机任务的服务器、账号或维度不一致，请重新核对配置");
        }
    }

    void cancel(){cancelled=true;done=false;catalog.cancel();found.clear();}
    private void requireReady(){if(!done){throw new IllegalStateException("联机任务链尚未核实");}}
    List<Job> jobs(){requireReady();return order;}
    Map<String,Map<SupplyLink,Job>> links(){requireReady();return Collections.unmodifiableMap(selected);}
    Map<String,List<WorkbenchSelection>> choices(){requireReady();return Collections.unmodifiableMap(benches);}

    /** 书签快照只在客户端检查，文件线程按已冻结的配方和玩家身份核对本地授权。 */
    private static final class NativeCatalog implements Catalog {
        private final Path folder;
        private final ExecutorService files;
        private final String episode;
        private final SerialRoute route;
        private final Set<String> scopes=new HashSet<>();
        private Set<Map<String,Object>> confirmed;
        private NeiSupplyCatalog.Search search;
        private Map<SupplyLink,Job> result;
        private Map<String,List<SupplyMaterial>> rowsByOutput;
        private List<NeiSupplyCatalog.Candidate> batch;
        private Future<TaskRuntimeHost.SupplyMatches> reading;

        NativeCatalog(Path folder,ExecutorService files,String episode,SerialRoute route){
            this.folder=folder;this.files=files;this.episode=episode;this.route=route;
        }

        @Override public Map<SupplyLink,Job> search(Job parent,List<SupplyMaterial> rows)throws Exception {
            if(search==null){
                rowsByOutput=SupplyLinkSearch.byOutput(rows);
                search=new NeiSupplyCatalog.Search(rowsByOutput.keySet());
                confirmed=new HashSet<>();result=new LinkedHashMap<>();
                scopes.clear();
                for(SupplyLink link:parent.route.supplyLinks){scopes.add(link.treeScope);}
            }
            if(reading!=null){
                if(!reading.isDone()){return null;}
                for(TaskRuntimeHost.StoredSupplyRoute hit:reading.get().routes){
                    NeiSupplyCatalog.Candidate tree=batch.get(hit.index);
                    Job child=new Job(tree.treeScope,tree.plan,hit.route,tree,hit.stations,hit.target);
                    for(SupplyMaterial row:rowsByOutput.getOrDefault(hit.target.output,Collections.emptyList())){
                        SupplyLink link=SupplyLinkSearch.link(row,hit.target,tree.treeScope);
                        if(link!=null){result.putIfAbsent(link,child);}
                    }
                }
                reading=null;batch=null;
            }
            List<NeiSupplyCatalog.Candidate> candidates=search.poll();
            if(search.finished()){
                Map<SupplyLink,Job> verified=result;
                search=null;result=null;confirmed=null;rowsByOutput=null;
                return verified;
            }
            if(candidates==null||candidates.isEmpty()){return null;}
            batch=new ArrayList<>();
            List<NeiPlanAdapter.RouteSelections> trees=new ArrayList<>();
            List<String> groups=new ArrayList<>();
            for(NeiSupplyCatalog.Candidate tree:candidates){
                if(!scopes.contains(tree.treeScope)){continue;}
                batch.add(tree);trees.add(tree.selections);groups.add(tree.treeScope);
            }
            if(!trees.isEmpty()){reading=verify(files,folder,trees,rows,route,episode,confirmed,groups);}
            return null;
        }

        private static Future<TaskRuntimeHost.SupplyMatches> verify(ExecutorService files,Path folder,
                List<NeiPlanAdapter.RouteSelections> trees,List<SupplyMaterial> rows,SerialRoute route,String episode,
                Set<Map<String,Object>> confirmed,List<String> groups){
            return files.submit(()->TaskRuntimeHost.readSupplyBatch(folder,trees,rows,Collections.emptyList(),
                    route.worldKey,episode,route.playerUuid,route.dimension,confirmed,groups,Collections.emptyList()));
        }

        @Override public void cancel(){
            if(reading!=null){reading.cancel(false);reading=null;}
            search=null;result=null;batch=null;confirmed=null;rowsByOutput=null;
        }
    }
}
