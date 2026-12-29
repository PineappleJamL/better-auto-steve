package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** 仅记录玩家选择的来源。调用时仍须核对当前槽的合法候选、来源书签及生产配置。 */
public final class SupplyLink {
    static final int MAX_LINKS=4096;
    public final boolean fluid;
    public final String material,output,treeScope,recipeKey;

    public SupplyLink(boolean fluid,String material,String output,String treeScope,String recipeKey){
        TaskConfiguration.text(material);
        TaskConfiguration.text(output);
        TaskConfiguration.text(recipeKey);
        SerialRouteStore.requireTreeScope(treeScope);
        this.fluid=fluid;
        this.material=material;
        this.output=output;
        this.treeScope=treeScope;
        this.recipeKey=recipeKey;
    }

    @Override public boolean equals(Object other){
        if(!(other instanceof SupplyLink)){return false;}
        SupplyLink link=(SupplyLink)other;
        return fluid==link.fluid&&material.equals(link.material)&&output.equals(link.output)
                &&treeScope.equals(link.treeScope)&&recipeKey.equals(link.recipeKey);
    }

    @Override public int hashCode(){return Objects.hash(fluid,material,output,treeScope,recipeKey);}

    static List<SupplyLink> checkedCopy(List<SupplyLink> links){
        if(links==null||links.size()>MAX_LINKS){throw new IllegalArgumentException("任务链接数量无效");}
        if(links.isEmpty()){return Collections.emptyList();}
        Set<SupplyLink> seen=new HashSet<>();
        for(SupplyLink link:links){
            if(link==null||!seen.add(link)){throw new IllegalArgumentException("任务链接为空或重复");}
        }
        return Collections.unmodifiableList(new ArrayList<>(links));
    }

    public static boolean configured(SerialRoute route,int recipeId){
        SerialRecipeConfiguration.Group group=route==null||route.recipes==null?null:route.recipes.group(recipeId);
        return group!=null&&!group.nodeIds.isEmpty();
    }

    /** 整树共享来源。只有玩家逐项确认切换的生产节点才清空，取消链接不会恢复原授权。 */
    public static SerialRoute apply(SerialRoute base,ExecutionPlan plan,List<SupplyLink> links,Set<Integer> clearRecipeIds){
        if(base==null||base.recipes==null||plan==null||clearRecipeIds==null||clearRecipeIds.size()>SerialRoute.MAX_NODES){
            throw new IllegalArgumentException("任务链接缺少当前配方分组");
        }
        SerialRoute next=base.withSupplyLinks(links);
        if(clearRecipeIds.isEmpty()){return next;}
        Set<String> removed=new HashSet<>();
        for(Integer id:clearRecipeIds){
            if(id==null||!configured(base,id)){throw new IllegalArgumentException("要切换的生产节点已变化");}
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,id);
            SerialRecipeConfiguration.Group group=base.recipes.group(id);
            if(recipe==null||!recipe.recipeKey.equals(group.recipeKey)||next.supplyLinks.stream().noneMatch(link->
                    link.fluid==(recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB)&&link.material.equals(recipe.output))){
                throw new IllegalArgumentException("任务链接与要清空的生产节点不符");
            }
            removed.addAll(group.nodeIds);
        }
        List<SerialRoute.Node> nodes=new ArrayList<>(base.nodes);
        nodes.removeIf(node->removed.contains(node.id));
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>(base.recipes.groups);
        // 空分组表示玩家主动清空。保留配方身份和原生产率，不保留步骤、端点或容量权限。
        groups.replaceAll(group->clearRecipeIds.contains(group.recipeNodeId)
                ?new SerialRecipeConfiguration.Group(group.recipeNodeId,group.recipeKey,Collections.emptyList(),
                        Collections.emptyMap(),group.itemOutputs,group.fluidOutputs):group);
        List<SerialRecipeConfiguration.SlotCandidates> slots=new ArrayList<>(base.recipes.slotCandidates);
        slots.removeIf(slot->clearRecipeIds.contains(slot.recipeNodeId));
        List<CatalystRouteBindings.Binding> bindings=new ArrayList<>(base.catalystBindings);
        bindings.removeIf(binding->clearRecipeIds.contains(binding.recipeNodeId));
        next=next.withNodes(nodes).withRecipes(new SerialRecipeConfiguration(groups,slots)).withCatalystBindings(bindings);
        SerialRecipeConfiguration.verifyCatalystConfiguration(plan,next);
        return next;
    }
}
