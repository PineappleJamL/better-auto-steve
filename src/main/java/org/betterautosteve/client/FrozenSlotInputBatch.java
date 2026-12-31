package org.betterautosteve.client;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SlotCandidateAllocator;

/** 两端按共同的原生槽位、上游依赖及已确认份数冻结首个可派发的候选批次。 */
final class FrozenSlotInputBatch {
    final long runs;
    final Map<String,String> identities;
    private FrozenSlotInputBatch(long runs,Map<String,String> identities){this.runs=runs;this.identities=identities;}

    static void producersFirst(Map<Integer,Long> recipeRuns,List<SerialRecipePlan.SlotInputDependency> slotInputDependencies){
        if(slotInputDependencies.isEmpty()||recipeRuns.size()<2){return;}
        LinkedHashMap<Integer,Long> remaining=new LinkedHashMap<>(recipeRuns),ordered=new LinkedHashMap<>();
        while(!remaining.isEmpty()){
            Integer ready=null;
            for(Integer candidate:remaining.keySet()){
                boolean waiting=false;
                for(SerialRecipePlan.SlotInputDependency dependency:slotInputDependencies){
                    if(dependency.recipeNodeId==candidate&&remaining.containsKey(dependency.producerNodeId)){
                        waiting=true;break;
                    }
                }
                if(!waiting){ready=candidate;break;}
            }
            if(ready==null){throw new IllegalArgumentException("逐槽候选上游依赖存在循环，停止执行");}
            ordered.put(ready,remaining.remove(ready));
        }
        recipeRuns.clear();recipeRuns.putAll(ordered);
    }

    static FrozenSlotInputBatch freeze(ExecutionPlan plan,SerialRoute route,int recipeId,long remainingRuns,boolean bench,
            List<SlotCandidateAllocator.Result> allocations,List<SerialRecipePlan.SlotInputDependency> slotInputDependencies,
            Map<String,Map<String,Long>> confirmedSlotInputRuns){
        if(allocations==null||allocations.isEmpty()){return null;}
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,recipeId);
        SerialRecipeConfiguration.Group group=route.recipes.group(recipeId);
        if(recipe==null||group==null
                ||recipe.outputKind!=ExecutionPlan.OutputKind.ITEM_COUNT||recipe.verifiedOutputAlternatives.size()!=1
                ||!recipe.catalysts.isEmpty()||!recipe.returnsPerRun.isEmpty()
                ||!recipe.fluidInputsMbPerRun.isEmpty()||bench){
            return null;
        }
        Map<String,Map<String,Long>> assignedRuns=new LinkedHashMap<>();
        for(SlotCandidateAllocator.Result allocation:allocations){
            allocation.runsBySlot.forEach((slot,uses)->uses.forEach((identity,count)->
                    assignedRuns.computeIfAbsent(slot,ignored->new LinkedHashMap<>()).merge(identity,count,Math::addExact)));
        }
        for(SerialRecipePlan.SlotInputDependency dependency:slotInputDependencies){
            if(dependency.recipeNodeId!=recipeId){continue;}
            SerialRecipeConfiguration.SlotCandidates slot=slotCandidate(route,recipeId,dependency.routeNodeId);
            if(slot==null||dependency.fluid||!dependency.consumed){return null;}
            SerialRecipeConfiguration.Candidate candidate=candidate(slot,dependency.identity);
            if(candidate==null||dependency.amount%candidate.amount!=0){return null;}
            assignedRuns.computeIfAbsent(slot.routeNodeId,ignored->new LinkedHashMap<>())
                    .merge(dependency.identity,dependency.amount/candidate.amount,Math::addExact);
        }
        Map<String,String> selected=new LinkedHashMap<>();long batchRuns=remainingRuns;long inputCount=0;
        for(SerialRecipeConfiguration.SlotCandidates slot:route.recipes.slotCandidates){
            if(slot.recipeNodeId!=recipeId||!slot.input){continue;}
            inputCount++;
            if(slot.fluid||slot.candidates.isEmpty()){return null;}
            Map<String,Long> uses=new LinkedHashMap<>(assignedRuns.getOrDefault(slot.routeNodeId,Collections.emptyMap()));
            Map<String,Long> completed=confirmedSlotInputRuns.getOrDefault(slot.routeNodeId,Collections.emptyMap());
            for(Map.Entry<String,Long> done:completed.entrySet()){
                long left=uses.getOrDefault(done.getKey(),0L)-done.getValue();
                if(left<0){return null;}
                if(left==0){uses.remove(done.getKey());}else{uses.put(done.getKey(),left);}
            }
            long total=0;for(long count:uses.values()){total=Math.addExact(total,count);}
            if(total!=remainingRuns){return null;}
            String selectedIdentity=null;long selectedRuns=0;
            for(SerialRecipeConfiguration.Candidate value:slot.candidates){
                if(value.fluid||!value.consumed){continue;}
                long available=uses.getOrDefault(value.identity,0L);
                if(available>0){selectedIdentity=value.identity;selectedRuns=available;break;}
            }
            if(selectedIdentity==null||candidate(slot,selectedIdentity)==null){return null;}
            selected.put(slot.routeNodeId,selectedIdentity);
            batchRuns=Math.min(batchRuns,selectedRuns);
        }
        long inputs=0;
        for(String nodeId:group.nodeIds){
            for(SerialRoute.Node node:route.nodes){
                if(!node.id.equals(nodeId)){continue;}
                if(node.kind==SerialRoute.Kind.ITEM_INPUT){inputs++;}
                else if(node.kind==SerialRoute.Kind.FLUID_INPUT||node.kind.craft()){return null;}
                break;
            }
        }
        if(inputs<1||inputs!=selected.size()||inputs!=inputCount||batchRuns<1){return null;}
        return new FrozenSlotInputBatch(batchRuns,selected);
    }
    static SerialRecipeConfiguration.SlotCandidates slotCandidate(SerialRoute route,int recipeId,String routeNodeId){
        for(SerialRecipeConfiguration.SlotCandidates slot:route.recipes.slotCandidates){
            if(slot.recipeNodeId==recipeId&&slot.input&&slot.routeNodeId.equals(routeNodeId)){return slot;}
        }
        return null;
    }
    static SerialRecipeConfiguration.Candidate candidate(SerialRecipeConfiguration.SlotCandidates slot,String identity){
        for(SerialRecipeConfiguration.Candidate candidate:slot.candidates){if(candidate.identity.equals(identity)){return candidate;}}
        return null;
    }
}
