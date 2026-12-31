package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings.Binding;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 仅检查本轮已保存的机器绑定。世界访问由宿主在服务器线程提供。 */
final class BindingScan {
    interface Probe {
        Finding inspect(Target target)throws Exception;
    }

    static final class Target {
        final Kind kind;
        final Endpoint item;
        final Address fluid;
        final boolean catalyst;
        Target(Kind kind,Endpoint item,Address fluid,boolean catalyst){
            this.kind=kind;this.item=item;this.fluid=fluid;this.catalyst=catalyst;
        }
        String position(){
            if(fluid!=null){return "("+fluid.x+","+fluid.y+","+fluid.z+") 面 "+fluid.side;}
            return "("+item.x+","+item.y+","+item.z+")"+(item.inventorySlots>0?" 槽 "+item.slot:"")
                    +(item.side>=0?" 面 "+item.side:"");
        }
    }

    static final class Finding {
        static final Finding PENDING=new Finding("等待服务端复核",true);
        final String reason;
        final boolean unknown;
        private Finding(String reason,boolean unknown){this.reason=reason;this.unknown=unknown;}
        static Finding invalid(String reason){return new Finding(reason,false);}
        static Finding unknown(String reason){return new Finding(reason,true);}
    }

    static final class Issue {
        final Job job;
        final int recipeId;
        final String nodeId,output,kind,position,reason;
        final boolean unknown,implicit;
        Issue(Job job,int recipeId,String nodeId,String output,String kind,String position,String reason,boolean unknown){
            this(job,recipeId,nodeId,output,kind,position,reason,unknown,false);
        }
        Issue(Job job,int recipeId,String nodeId,String output,String kind,String position,String reason,boolean unknown,boolean implicit){
            this.implicit=implicit;
            this.job=job;this.recipeId=recipeId;this.nodeId=nodeId;this.output=output;
            this.kind=kind;this.position=position;this.reason=reason;this.unknown=unknown;
        }
    }

    /** 分槽配置按编辑器首节点归并，失效与暂不可核验始终分别显示。 */
    private static final class Row {
        final Job job;
        final ExecutionPlan.Node recipe;
        final String nodeId;
        final Kind kind;
        final boolean unknown;
        boolean implicit;
        final Map<String,String> details=new LinkedHashMap<>();
        Row(Job job,ExecutionPlan.Node recipe,String nodeId,Kind kind,boolean unknown){
            this.job=job;this.recipe=recipe;this.nodeId=nodeId;this.kind=kind;this.unknown=unknown;
        }
        Issue issue(){
            String label=ConfigurationGraphPanel.kind(LogisticsConfigurationGraph.Kind.valueOf(kind.name()));
            String first=details.values().iterator().next();
            String reasons=details.values().stream().allMatch(first::equals)?first:String.join("\n",details.values());
            return new Issue(job,recipe.id,nodeId,recipe.output,label,String.join("\n",details.keySet()),reasons,unknown,implicit);
        }
    }

    private static final int LIMIT=16;
    private final Iterator<Job> jobs;
    private final Set<String> scopes=new HashSet<>();
    private final Map<List<Object>,Finding> observed=new HashMap<>();
    private final Map<List<Object>,Row> rows=new LinkedHashMap<>();
    private final ArrayDeque<Target> targets=new ArrayDeque<>();
    private final Map<String,Node> nodes=new HashMap<>();
    private Job current;
    private int groupIndex,nodeIndex,bindingIndex;
    private String nodeId;
    private Kind kind;
    private ExecutionPlan.Node recipe;
    private List<Issue> result;

    BindingScan(Iterable<Job> jobs){this.jobs=jobs.iterator();}

    boolean tick(Probe probe)throws Exception{
        if(result!=null){return true;}
        for(int i=0;i<LIMIT;i++){
            if(targets.isEmpty()){
                if(current==null){
                    if(!jobs.hasNext()){
                        List<Issue> list=new ArrayList<>();
                        for(Row row:rows.values()){list.add(row.issue());}
                        result=Collections.unmodifiableList(list);
                        rows.clear();observed.clear();nodes.clear();
                        return true;
                    }
                    Job job=jobs.next();
                    if(job.route.recipes==null||!scopes.add(job.scope)){continue;}
                    current=job;
                    groupIndex=nodeIndex=bindingIndex=0;
                    nodes.clear();
                    for(Node node:job.route.nodes){nodes.put(node.id,node);}
                }
                enqueue();
                if(targets.isEmpty()){continue;}
            }
            Target target=targets.getFirst();
            // 仅本次扫描复用，按完整布局、访问面和用途隔离。复查另建扫描，不沿用旧结果。
            List<Object> key=Arrays.asList(target.kind,target.item==null?target.fluid.toData():target.item.toData());
            Finding finding=observed.get(key);
            if(finding==null&&!observed.containsKey(key)){
                finding=probe.inspect(target);
                // 等待期间保留同一目标，不把缺失回执写入本次检查结果。
                if(finding==Finding.PENDING){return false;}
                if(observed.size()<8192){observed.put(key,finding);}
            }
            if(finding!=null){
                List<Object> id=Arrays.asList(current.scope,nodeId,kind,finding.unknown);
                Row row=rows.get(id);
                if(row==null){row=new Row(current,recipe,nodeId,kind,finding.unknown);rows.put(id,row);}
                row.implicit=target.catalyst&&nodes.get(nodeId).kind.input();
                row.details.put(target.position(),finding.reason);
            }
            targets.removeFirst();
        }
        return false;
    }

    /** 一次只展开一个节点至多 64 个端口。独立模具与旧式隐含模具均从原始绑定读取。 */
    private void enqueue(){
        List<Group> groups=current.route.recipes.groups;
        if(groupIndex<groups.size()){
            Group group=groups.get(groupIndex);
            if(nodeIndex==group.nodeIds.size()){groupIndex++;nodeIndex=0;return;}
            if(nodeIndex==0){recipe=SerialRecipeConfiguration.recipe(current.plan,group.recipeNodeId);}
            Node node=nodes.get(group.nodeIds.get(nodeIndex++));
            if(node==null||recipe==null||!recipe.recipeKey.equals(group.recipeKey)){return;}
            nodeId=SerialRecipeConfiguration.inputHead(node,group);
            kind=node.kind;
            if(node.collection!=null){
                for(Endpoint slot:node.collection.itemSlots){targets.add(new Target(Kind.ITEM_OUTPUT,slot,null,false));}
                for(Address tank:node.collection.fluidPorts){targets.add(new Target(Kind.FLUID_OUTPUT,null,tank,false));}
            }else if(node.item!=null||node.fluid!=null){
                targets.add(new Target(kind,node.item,node.fluid,false));
            }
        }else if(bindingIndex<current.route.catalystBindings.size()){
            Binding binding=current.route.catalystBindings.get(bindingIndex++);
            Group owner=current.route.recipes.group(binding.recipeNodeId);
            Node node=nodes.get(binding.setup==null?binding.inputs.get(0):binding.setup);
            recipe=SerialRecipeConfiguration.recipe(current.plan,binding.recipeNodeId);
            if(node==null||owner==null||!owner.nodeIds.contains(node.id)||recipe==null
                    ||!recipe.recipeKey.equals(owner.recipeKey)||!recipe.recipeKey.equals(binding.recipeKey)){return;}
            nodeId=SerialRecipeConfiguration.inputHead(node,owner);
            kind=Kind.BIND_CATALYST;
            for(Endpoint slot:binding.catalystSlots.values()){targets.add(new Target(kind,slot,null,true));}
        }else{current=null;}
    }

    List<Issue> issues(){
        if(result==null){throw new IllegalStateException("绑定检查尚未完成");}
        return result;
    }
}
