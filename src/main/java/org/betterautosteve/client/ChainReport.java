package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.RecipeCapacityIssue;
import org.betterautosteve.task.SupplyLink;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 仅供本轮客户端查看。来源预览不进入存档、通用诊断或跨轮缓存。 */
final class ChainReport {
    final List<SupplyMaterial> totals;
    final List<Group> groups;
    // 用料目录只提供本轮的可编辑范围。汇总与实测需求继续取自原始预检结果。
    final List<Group> usages;
    final List<Problem> problems;
    final List<String> skippedStores;
    ChainReport(List<SupplyMaterial> missing,List<Group> groups,List<Problem> problems){
        this(missing,groups,problems,Collections.emptyList());
    }
    ChainReport(List<SupplyMaterial> missing,List<Group> groups,List<Problem> problems,Collection<String> skippedStores){
        Map<String,SupplyMaterial> totals=new LinkedHashMap<>();
        for(SupplyMaterial row:missing){totals.merge(key(row),row,ChainReport::combine);}
        this.totals=Collections.unmodifiableList(new ArrayList<>(totals.values()));
        this.groups=copy(groups);this.problems=copy(problems);this.usages=Collections.emptyList();
        this.skippedStores=copy(skippedStores);
    }
    private ChainReport(ChainReport report,List<Group> usages){
        totals=report.totals;groups=report.groups;problems=report.problems;this.usages=copy(usages);
        skippedStores=report.skippedStores;
    }
    ChainReport withUsages(List<Group> usages){
        return new ChainReport(this,usages);
    }
    static String key(SupplyMaterial material){
        return (material.catalyst?"c:":material.fluid?"f:":"i:")+material.identity;
    }
    static SupplyMaterial combine(SupplyMaterial first,SupplyMaterial next){
        if(first.catalyst){
            // 同一实物可跨步骤复用，取缺口最大的现场，避免拼接两处不同的实盘量。
            return next.amount>first.amount||next.amount==first.amount&&next.required>first.required?next:first;
        }
        return new SupplyMaterial(first.identity,first.fluid,-1,Math.addExact(first.amount,next.amount),
                Collections.emptyMap(),false,Math.addExact(first.required,next.required),false);
    }
    private static <T> List<T> copy(Collection<T> values){return Collections.unmodifiableList(new ArrayList<>(values));}
    static final class Group {
        final String scope,title,output,number;
        final boolean alternative;
        final List<SupplyMaterial> materials,inputs;
        final Map<String,List<SupplyMaterial>> byInput;
        final List<SupplyLink> selected;
        final Map<SupplyLink,NeiSupplyCatalog.Candidate> available;
        final NeiSupplyCatalog.Candidate source;
        final List<Problem> problems;
        Group(String scope,String title,boolean alternative,List<SupplyMaterial> materials,List<SupplyLink> selected,
                Map<SupplyLink,NeiSupplyCatalog.Candidate> available){
            this(scope,title,alternative,materials,selected,available,null);
        }
        Group(String scope,String title,boolean alternative,List<SupplyMaterial> materials,List<SupplyLink> selected,
                Map<SupplyLink,NeiSupplyCatalog.Candidate> available,NeiSupplyCatalog.Candidate source){
            this(scope,title,alternative,materials,selected,available,source,Collections.emptyList());
        }
        Group(String scope,String title,boolean alternative,List<SupplyMaterial> materials,List<SupplyLink> selected,
                Map<SupplyLink,NeiSupplyCatalog.Candidate> available,NeiSupplyCatalog.Candidate source,List<Problem> problems){
            this(scope,title,alternative,materials,selected,available,source,problems,null,null);
        }
        Group(String scope,String title,boolean alternative,List<SupplyMaterial> materials,List<SupplyLink> selected,
                Map<SupplyLink,NeiSupplyCatalog.Candidate> available,NeiSupplyCatalog.Candidate source,List<Problem> problems,
                String output,String number){
            this(scope,title,alternative,materials,selected,available,source,problems,output,number,Collections.emptyList());
        }
        Group(String scope,String title,boolean alternative,List<SupplyMaterial> materials,List<SupplyLink> selected,
                Map<SupplyLink,NeiSupplyCatalog.Candidate> available,NeiSupplyCatalog.Candidate source,List<Problem> problems,
                String output,String number,List<SupplyMaterial> inputs){
            this.inputs=copy(inputs);
            Map<String,List<SupplyMaterial>> entries=new LinkedHashMap<>();
            for(SupplyMaterial row:inputs){entries.computeIfAbsent(key(row),k->new ArrayList<>()).add(row);}
            entries.replaceAll((id,values)->Collections.unmodifiableList(values));
            byInput=Collections.unmodifiableMap(entries);
            this.output=output;this.number=number;
            this.problems=copy(problems);
            this.scope=scope;this.title=title;this.alternative=alternative;this.materials=copy(materials);
            this.selected=copy(selected);this.available=Collections.unmodifiableMap(new LinkedHashMap<>(available));
            this.source=source;
        }
        Group alternative(){return new Group(scope,title,true,materials,selected,available,source,problems,output,number,inputs);}
    }
    static final class Problem {
        final String scope,title,recipe,circuit,nodeId,reason;
        final int recipeId;
        final boolean pending;
        final List<RecipeCapacityIssue> issues;
        final ExecutionPlan.Node outputNode;
        final Map<String,Object> dependency;
        Problem(String scope,String title,String recipe,String circuit,String nodeId,String reason,int recipeId,
                boolean pending,List<RecipeCapacityIssue> issues){
            this(scope,title,recipe,circuit,nodeId,reason,recipeId,pending,issues,null);
        }
        Problem(String scope,String title,String recipe,String circuit,String nodeId,String reason,int recipeId,
                boolean pending,List<RecipeCapacityIssue> issues,ExecutionPlan.Node outputNode){
            this(scope,title,recipe,circuit,nodeId,reason,recipeId,pending,issues,outputNode,null);
        }
        Problem(String scope,String title,String recipe,String circuit,String nodeId,String reason,int recipeId,
                boolean pending,List<RecipeCapacityIssue> issues,ExecutionPlan.Node outputNode,Map<String,Object> dependency){
            this.scope=scope;this.title=title;this.recipe=recipe;this.circuit=circuit;this.nodeId=nodeId;this.reason=reason;
            this.recipeId=recipeId;this.pending=pending;this.issues=copy(issues);this.outputNode=outputNode;
            this.dependency=dependency;
        }
    }
}
