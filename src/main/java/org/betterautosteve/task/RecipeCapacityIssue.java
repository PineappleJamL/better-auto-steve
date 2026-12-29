package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRecipeConfiguration.SlotCandidates;
import org.betterautosteve.task.SerialRecipePlan.Position;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 只读的单份配方容量诊断。使用实际分配器的端点身份、候选许可及同槽互斥规则。 */
public final class RecipeCapacityIssue {
    public final int recipeId;
    public final String identity;
    public final boolean fluid,input,shared;
    public final long required,capacity;
    public final List<String> positions;

    /** 由参与容量统计的实际分配位置确定，同一物理槽可对应多个不同的投入步骤。 */
    public final String nodeId;

    private RecipeCapacityIssue(int recipeId,String identity,boolean fluid,boolean input,long required,long capacity,
            List<String> positions,boolean shared,String nodeId){
        this.recipeId=recipeId;this.identity=identity;this.input=input;this.fluid=fluid;
        this.required=required;this.capacity=capacity;this.positions=Collections.unmodifiableList(positions);
        this.shared=shared;this.nodeId=nodeId;
    }

    public static List<RecipeCapacityIssue> inspect(ExecutionPlan plan,SerialRoute route,int id){
        Group group=route==null||route.recipes==null?null:route.recipes.group(id);
        if(group==null||group.nodeIds.isEmpty()||plan==null||plan.unavailableRecipes.containsKey(id)){
            return Collections.emptyList();
        }
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,id);
        if(recipe==null||!recipe.recipeKey.equals(group.recipeKey)){return Collections.emptyList();}
        List<SerialRoute.Node> steps=new ArrayList<>();
        Set<String> members=new HashSet<>(group.nodeIds);
        Map<String,String> labels=new LinkedHashMap<>();
        for(SerialRoute.Node step:route.nodes){
            if(!members.contains(step.id)){continue;}
            if(step.kind.craft()){return Collections.emptyList();}
            if(step.kind.catalyst()||step.kind.circuit()){continue;}
            steps.add(step);
            if(step.item!=null){label(labels,step.item);}
            if(step.fluid!=null){label(labels,step.fluid);}
            if(step.kind.collection()){
                for(Endpoint slot:step.collection.itemSlots){label(labels,slot);}
                for(Address port:step.collection.fluidPorts){label(labels,port);}
            }
        }
        List<RecipeCapacityIssue> issues=new ArrayList<>();
        if(steps.isEmpty()){return Collections.emptyList();}
        // 完全没有对应投入步骤时，已授权容量确实为零。已有位置但尚未采样时仍须到站核实。
        missingInputs(recipe.id,recipe.inputsPerRun,false,steps,issues);
        missingInputs(recipe.id,recipe.fluidInputsMbPerRun,true,steps,issues);
        inspectDirection(recipe,route,group,steps,labels,true,issues);
        inspectDirection(recipe,route,group,steps,labels,false,issues);
        return Collections.unmodifiableList(issues);
    }

    private static void missingInputs(int id,Map<String,Long> inputs,boolean fluid,List<SerialRoute.Node> steps,
            List<RecipeCapacityIssue> issues){
        Set<String> bound=new HashSet<>();
        for(SerialRoute.Node step:steps){
            if(step.kind.input()&&step.kind.fluid()==fluid){bound.add(step.identity);}
        }
        inputs.forEach((identity,required)->{
            if(required>0&&!bound.contains(identity)){
                issues.add(new RecipeCapacityIssue(id,identity,fluid,true,required,0,Collections.emptyList(),false,null));
            }
        });
    }

    private static void label(Map<String,String> labels,Endpoint item){
        labels.put("item:"+item.physicalSlotId(),"("+item.x+","+item.y+","+item.z+") 槽 "+item.slot);
    }
    private static void label(Map<String,String> labels,Address port){
        labels.put("fluid:"+port.physicalOwnerId(),"("+port.x+","+port.y+","+port.z+")");
    }

    private static void inspectDirection(ExecutionPlan.Node recipe,SerialRoute route,Group group,List<SerialRoute.Node> steps,
            Map<String,String> labels,boolean input,List<RecipeCapacityIssue> issues){
        Map<String,String> items=new LinkedHashMap<>(),fluids=new LinkedHashMap<>();
        Map<String,SlotCandidates> explicit=new LinkedHashMap<>();
        if(input){
            // 缺料时仍按正规分配器允许的一份候选计算，不能用主选容量否决其它合法身份。
            SerialRecipePlan.approvedMachineAlternatives(recipe,group,steps).forEach((bound,allowed)->
                    items.put(bound,allowed.contains(bound)?bound:allowed.get(0)));
            SerialRecipePlan.approvedFluidAlternatives(recipe,group,steps).forEach((bound,allowed)->
                    fluids.put(bound,allowed.contains(bound)?bound:allowed.get(0)));
            for(SlotCandidates slot:route.recipes.slotCandidates){
                if(slot.input&&slot.recipeNodeId==group.recipeNodeId){explicit.put(slot.routeNodeId,slot);}
            }
        }
        Map<String,List<Position>> endpoints=new LinkedHashMap<>();
        for(SerialRoute.Node step:steps){
            if(step.kind.input()!=input){continue;}
            if(input&&!explicit.isEmpty()){
                checkSlot(recipe,group,step,explicit.get(step.id),labels,issues);
                continue;
            }
            try{
                SerialRecipePlan.positions(group,Collections.singletonList(step),input,items,fluids,recipe)
                        .forEach((key,values)->endpoints.computeIfAbsent(key,ignored->new ArrayList<>()).addAll(values));
            }catch(IllegalArgumentException incomplete){
                // 未完成或未采样的绑定不能冒充零容量。执行端仍须逐项检查。
            }
        }
        Map<String,Long> units=new LinkedHashMap<>();
        for(String key:endpoints.keySet()){
            boolean fluid=key.startsWith("f:");
            String identity=key.substring(2);
            if(input&&!(fluid?recipe.fluidInputsMbPerRun:recipe.inputsPerRun).containsKey(identity)){continue;}
            long required=!input?SerialRecipeConfiguration.output(group,recipe,identity,fluid):
                    fluid?recipe.alternativeFluidAmount(identity,fluids.getOrDefault(identity,identity)):
                            recipe.alternativeItemAmount(identity,items.getOrDefault(identity,identity));
            if(required<=0){continue;}
            long maximum=SerialRecipePlan.capacity(endpoints,key);
            if(maximum<required){
                issues.add(issue(recipe.id,input,key,required,maximum,endpoints,labels,false));
            }else{units.put(key,required);}
        }
        // 只有共享同一个槽或仓的资源才需要联合匹配。独立分组不能被其它资源的冲突牵连。
        Map<String,List<String>> owners=new LinkedHashMap<>();
        for(String key:units.keySet()){
            for(Position position:endpoints.get(key)){
                owners.computeIfAbsent(position.physical,ignored->new ArrayList<>()).add(key);
            }
        }
        Set<String> seen=new HashSet<>();
        for(String key:units.keySet()){
            if(!seen.add(key)){continue;}
            Map<String,Long> connected=new LinkedHashMap<>();
            List<String> queue=new ArrayList<>();queue.add(key);
            for(int i=0;i<queue.size();i++){
                String current=queue.get(i);
                connected.put(current,units.get(current));
                for(Position position:endpoints.get(current)){
                    List<String> neighbours=owners.remove(position.physical);
                    if(neighbours!=null){for(String next:neighbours){if(seen.add(next)){queue.add(next);}}}
                }
            }
            if(connected.size()<2||SerialRecipePlan.fitsOne(endpoints,connected)){continue;}
            for(String resource:connected.keySet()){
                issues.add(issue(recipe.id,input,resource,units.get(resource),SerialRecipePlan.capacity(endpoints,resource),
                        endpoints,labels,true));
            }
        }
    }

    private static RecipeCapacityIssue issue(int id,boolean input,String resource,long required,long capacity,
            Map<String,List<Position>> endpoints,Map<String,String> labels,boolean shared){
        Set<String> positions=new LinkedHashSet<>();
        for(Position position:endpoints.get(resource)){positions.add(labels.get(position.physical));}
        return new RecipeCapacityIssue(id,resource.substring(2),resource.startsWith("f:"),input,required,capacity,
                new ArrayList<>(positions),shared,endpoints.get(resource).get(0).nodeId);
    }

    /** 显式槽位各有自己的投入份额；不借用另一槽的剩余容量，也不合并同槽互斥的候选。 */
    private static void checkSlot(ExecutionPlan.Node recipe,Group group,SerialRoute.Node step,SlotCandidates slot,
            Map<String,String> labels,List<RecipeCapacityIssue> issues){
        if(step.identity==null||step.amount<1||step.kind.fluid()&&step.fluid==null||!step.kind.fluid()&&step.item==null){return;}
        boolean fluid=step.kind.fluid();
        if(!(fluid?recipe.fluidInputsMbPerRun:recipe.inputsPerRun).containsKey(step.identity)){return;}
        String physical=fluid?"fluid:"+step.fluid.physicalOwnerId():"item:"+step.item.physicalSlotId();
        List<SerialRecipeConfiguration.Candidate> candidates=slot==null
                ?Collections.singletonList(new SerialRecipeConfiguration.Candidate(fluid,step.identity,step.amount,"LEGACY",true))
                :slot.candidates;
        List<String> allowed=(fluid?recipe.verifiedFluidAlternatives:recipe.verifiedItemAlternatives).get(step.identity);
        RecipeCapacityIssue issue=null;
        for(SerialRecipeConfiguration.Candidate candidate:candidates){
            String actual=candidate.identity;
            if(!candidate.consumed||allowed!=null&&!allowed.contains(actual)){continue;}
            if(allowed!=null&&candidate.amount!=(fluid?recipe.alternativeFluidAmount(step.identity,actual):
                    recipe.alternativeItemAmount(step.identity,actual))){return;}
            Capacity capacity=group.capacities.get(SerialRecipePlan.inputCapacityKey(step,actual));
            if(capacity==null||capacity.fluid!=fluid){continue;}
            if(capacity.maximum()>=candidate.amount){return;}
            if(issue==null||actual.equals(step.identity)){
                issue=new RecipeCapacityIssue(recipe.id,actual,fluid,true,candidate.amount,capacity.maximum(),
                        Collections.singletonList(labels.get(physical)),false,step.id);
            }
        }
        if(issue!=null){issues.add(issue);}
    }
}
