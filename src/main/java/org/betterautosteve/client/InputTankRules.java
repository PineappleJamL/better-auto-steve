package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;

/** 两端只按本轮物理罐的实物分配判断占用。配置中的液种集合本身不代表预留。 */
final class InputTankRules {
    private InputTankRules(){}

    static boolean canClear(ChainStock.Bag held,Address at,String identity,boolean separate){
        return held.heldFluid(ChainStock.inputKey(at,identity,separate))==0;
    }

    // 只提升共用入口中已有实际抵扣量、且不等待上游的配方。其它分支保留原相对顺序。
    static void order(ExecutionPlan plan,SerialRoute route,Map<Integer,Long> runs,
            List<SerialRecipePlan.SlotInputDependency> dependencies,Map<String,Long> credits){
        FrozenSlotInputBatch.producersFirst(runs,dependencies);
        if(runs.size()<2||credits.isEmpty()||route.recipes==null){return;}
        List<Integer> ids=new ArrayList<>(runs.keySet());
        Map<Integer,Integer> position=new HashMap<>();
        for(int i=0;i<ids.size();i++){position.put(ids.get(i),i);}
        Map<String,Integer> firstUse=new HashMap<>();
        Map<Integer,Set<String>> retained=new HashMap<>();
        for(SerialRoute.Node node:route.nodes){
            if(node.kind!=SerialRoute.Kind.FLUID_INPUT||node.fluid==null){continue;}
            SerialRecipeConfiguration.Group group=route.recipes.groupFor(node.id);
            if(group==null||!runs.containsKey(group.recipeNodeId)){continue;}
            String owner=node.fluid.physicalOwnerId();
            firstUse.merge(owner,position.get(group.recipeNodeId),Math::min);
            if(credits.getOrDefault(node.id,0L)>0){
                retained.computeIfAbsent(group.recipeNodeId,k->new HashSet<>()).add(owner);
            }
        }
        // 只移到最早的竞争者前。无关的先行节点、上游生产者及其相对顺序保持不变。
        Map<Integer,List<Integer>> insert=new HashMap<>();
        for(Integer id:ids){
            Set<String> owners=retained.get(id);
            if(owners==null){continue;}
            int first=position.get(id);
            for(String owner:owners){first=Math.min(first,firstUse.get(owner));}
            if(first==position.get(id)){continue;}
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,id);
            if(recipe==null||!Collections.disjoint(recipe.dependencies,runs.keySet())
                    ||dependencies.stream().anyMatch(edge->edge.recipeNodeId==id&&runs.containsKey(edge.producerNodeId))){continue;}
            insert.computeIfAbsent(ids.get(first),k->new ArrayList<>()).add(id);
        }
        if(insert.isEmpty()){return;}
        Map<Integer,Long> ordered=new LinkedHashMap<>();
        for(Integer id:ids){
            for(Integer prior:insert.getOrDefault(id,Collections.emptyList())){ordered.put(prior,runs.get(prior));}
            ordered.put(id,runs.get(id));
        }
        runs.clear();runs.putAll(ordered);
    }
}
