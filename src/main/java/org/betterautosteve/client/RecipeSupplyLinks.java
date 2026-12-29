package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SupplyLink;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/** 单次配置页的链接视图。节点索引只建立一次，原生书签搜索由客户端逐刻推进。 */
final class RecipeSupplyLinks {
    final ExecutionPlan plan;
    final SerialRoute route;
    final List<SupplyMaterial> materials;
    private final Map<Integer,SupplyMaterial> recipes=new HashMap<>();
    private final List<WorkbenchSelection> workbenches;
    private final Map<Integer,List<SupplyMaterial>> consumers=new HashMap<>();
    private final Map<String,List<SupplyLink>> itemLinks=new HashMap<>(),fluidLinks=new HashMap<>();
    private Map<SupplyLink,String> availableNames;
    private SupplyLinkSearch search;
    private SupplyMaterial focus;
    private boolean managing;
    private SupplyLinkEditor editor;
    String error="";

    RecipeSupplyLinks(ExecutionPlan plan,SerialRoute route,List<WorkbenchSelection> workbenches){
        this.plan=plan;this.route=route;this.workbenches=workbenches;
        materials=SupplyMaterial.all(plan,route,workbenches);
        for(SupplyLink link:route.supplyLinks){
            (link.fluid?fluidLinks:itemLinks).computeIfAbsent(link.material,key->new ArrayList<>()).add(link);
        }
        for(SupplyMaterial row:materials){
            if(row.recipeId>=0){recipes.put(row.recipeId,row);}
        }
    }

    SupplyMaterial recipe(int id){return recipes.get(id);}
    SupplyMaterial leaf(ExecutionPlan.Node owner,String identity,boolean fluid){
        if(owner==null){return null;}
        for(SupplyMaterial row:consumers.computeIfAbsent(owner.id,
                key->SupplyMaterial.forConsumer(plan,route,owner,workbenches))){
            if(row.recipeId<0&&row.fluid==fluid&&row.identity.equals(identity)){return row;}
        }
        return null;
    }
    List<SupplyMaterial> editorRows(SupplyMaterial selected){
        List<SupplyMaterial> rows=new ArrayList<>(materials);
        if(selected!=null&&selected.recipeId<0){
            rows.replaceAll(row->row.recipeId<0&&row.fluid==selected.fluid&&row.identity.equals(selected.identity)?selected:row);
        }
        // 旧身份不再出现在树中时仍可解除，空候选行永不参与检索或替换生产步骤。
        Set<String> items=new HashSet<>(),fluids=new HashSet<>();
        for(SupplyMaterial row:rows){
            if(!row.configured){(row.fluid?fluids:items).add(row.identity);}
        }
        for(SupplyLink link:route.supplyLinks){
            if((link.fluid?fluids:items).add(link.material)){
                rows.add(new SupplyMaterial(link.material,link.fluid,-1,0,Collections.emptyMap(),false));
            }
        }
        return rows;
    }
    private List<SupplyLink> saved(SupplyMaterial row){
        return row==null||row.configured?Collections.emptyList():
                (row.fluid?fluidLinks:itemLinks).getOrDefault(row.identity,Collections.emptyList());
    }
    boolean linked(SupplyMaterial row){
        for(SupplyLink link:saved(row)){if(row.outputs.containsKey(link.output)){return true;}}
        return false;
    }
    boolean broken(SupplyMaterial row){
        if(!linked(row)){return false;}
        for(SupplyLink link:saved(row)){
            if(row.outputs.containsKey(link.output)&&(availableNames==null||availableNames.containsKey(link))){return false;}
        }
        return true;
    }
    boolean managing(){return managing;}
    SupplyLinkEditor editor(){return editor;}

    void start(Path folder,ExecutorService files,String episode,String scope,boolean manage,SupplyMaterial selected)
            throws ReflectiveOperationException {
        close();
        List<SupplyMaterial> rows=materials;
        if(!manage){
            rows=new ArrayList<>();
            for(SupplyMaterial row:materials){if(linked(row)){rows.add(row);}}
            if(rows.isEmpty()){return;}
        }
        search=new SupplyLinkSearch(folder,files,plan,route,episode,scope,rows);
        managing=manage;focus=selected;error="";
    }

    boolean poll()throws Exception {
        if(search==null){return false;}
        Map<SupplyLink,NeiSupplyCatalog.Candidate> result=search.poll();
        if(result==null){return false;}
        search=null;
        verified(result);
        if(managing){editor=new SupplyLinkEditor(editorRows(focus),route.supplyLinks,result,false,focus);}
        return true;
    }

    void verified(Map<SupplyLink,NeiSupplyCatalog.Candidate> result){
        // 关闭编辑界面后不保留其他树的原生预览和画布。
        Map<SupplyLink,String> names=new HashMap<>();
        for(SupplyLink link:route.supplyLinks){
            NeiSupplyCatalog.Candidate candidate=result.get(link);
            if(candidate!=null){names.put(link,candidate.id);}
        }
        availableNames=names;
    }

    void appendHints(SupplyMaterial row,List<String> lines){
        if(row==null){return;}
        lines.add(linked(row)?"右键选择要解除的链接":row.configured?"管理任务链接 · 切换前需确认清空本节点":"右上角管理任务链接");
        int priority=0;
        for(SupplyLink link:saved(row)){
            String name=link.fluid?ConfigurationClient.fluidLabel(link.output):ConfigurationClient.itemLabel(link.output);
            String group=availableNames==null?null:availableNames.get(link);
            String state=!row.outputs.containsKey(link.output)?"当前槽不接受":availableNames==null?
                    (error.isEmpty()?"核验中":"未核验"):group==null?"链接失效":"书签组 "+group+" · 可用";
            lines.add("优先级 "+(++priority)+" · "+name+" · "+state);
            if(priority==8){if(saved(row).size()>8){lines.add("更多来源请打开管理任务链接");}break;}
        }
    }

    void close(){
        if(search!=null){search.cancel();search=null;}
        editor=null;focus=null;managing=false;
    }
}
