package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.CatalystRouteBindings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;

/** 编辑器只投影当前配方；切换选择不修改其它配方或旧路线文件。 */
final class SerialRecipeEditor {
    private SerialRecipeEditor() { }

    static SerialRoute visible(SerialRoute route,int recipeId,SerialRoute.Node draft){
        Group group=route.recipes==null?null:route.recipes.group(recipeId);
        List<SerialRoute.Node> nodes=new ArrayList<>();
        for(SerialRoute.Node node:route.nodes){
            if(group!=null&&group.nodeIds.contains(node.id)&&node.id.equals(SerialRecipeConfiguration.inputHead(node,group))){
                nodes.add(draft!=null&&draft.id.equals(node.id)?draft:node);
            }
        }
        if(draft!=null&&nodes.stream().noneMatch(node->node.id.equals(draft.id))){
            insertNew(nodes,null,draft);
        }
        // 此副本只用于显示，故意不携带会授予其它配方步骤的分组。
        return new SerialRoute(route.worldKey,route.playerUuid,route.dimension,nodes)
                .withCatalystBindings(route.catalystBindings).withReceiver(route.receiver,route.receivingSlots);
    }

    // 只插入新节点，不重排旧步骤。预览列表已过滤到当前配方，完整路线则只看本组成员。
    static void insertNew(List<SerialRoute.Node> nodes,Group group,SerialRoute.Node next){
        int position=-1;
        if(next.kind.circuit()||next.kind.catalyst()){
            for(int i=0;i<nodes.size();i++){
                SerialRoute.Node current=nodes.get(i);
                if(group!=null&&!group.nodeIds.contains(current.id)){continue;}
                if(position<0){position=i;}
                if(next.kind.circuit()||current.kind.input()){break;}
                // 玩家可能把收货步骤移到两个准备步骤之间，仍按已有电路、催化剂的顺序续加。
                if(current.kind.circuit()||current.kind.catalyst()){position=i+1;}
            }
        }
        nodes.add(position<0?nodes.size():position,next);
    }

    static SerialRoute associate(ExecutionPlan plan,SerialRoute route,int recipeId,List<String> added){
        return associate(plan,route,recipeId,added,Collections.emptyMap());
    }
    static SerialRoute associate(ExecutionPlan plan,SerialRoute route,int recipeId,List<String> added,
            Map<Integer,NeiPlanAdapter.MachineOutputs> outputs){
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,recipeId);
        if(recipe==null||route.recipes==null){throw new IllegalArgumentException("请先选择当前 NEI 配方");}
        Group prior=route.recipes.group(recipeId);
        // 通用编辑器先追加电路，此处才知道它属于哪个配方。已分组的节点保留玩家指定的位置。
        if(prior!=null&&added.size()==1){
            SerialRoute.Node next=SerialRouteGraph.node(route,SerialRouteGraph.PREFIX+added.get(0));
            if(next!=null&&next.kind.circuit()&&route.recipes.groupFor(next.id)==null){
                List<SerialRoute.Node> nodes=new ArrayList<>(route.nodes);
                nodes.remove(next);
                insertNew(nodes,prior,next);
                route=route.withNodes(nodes);
            }
        }
        List<String> ids=new ArrayList<>();
        for(SerialRoute.Node node:route.nodes){
            if(prior!=null&&prior.nodeIds.contains(node.id)||added.contains(node.id)){
                Group owner=route.recipes.groupFor(node.id);
                if(owner!=null&&owner.recipeNodeId!=recipeId){throw new IllegalArgumentException("步骤已属于其它配方");}
                ids.add(node.id);
            }
        }
        NeiPlanAdapter.MachineOutputs actual=outputs.get(recipeId);
        return route.withRecipes(route.recipes.withGroup(new Group(recipeId,recipe.recipeKey,ids,
                prior==null?Collections.emptyMap():prior.capacities,
                actual!=null?actual.items:prior==null?Collections.emptyMap():prior.itemOutputs,
                actual!=null?actual.fluids:prior==null?Collections.emptyMap():prior.fluidOutputs)));
    }

    static SerialRoute move(SerialRoute route,String id,int delta){
        if(route.recipes==null){throw new IllegalArgumentException("缺少配方分组");}
        Group group=route.recipes.groupFor(id);
        if(group==null){return route;}
        List<SerialRoute.Node> nodes=new ArrayList<>(route.nodes);
        List<Integer> positions=new ArrayList<>();
        List<SerialRoute.Node> heads=new ArrayList<>();
        int from=-1;
        for(int i=0;i<nodes.size();i++){
            SerialRoute.Node node=nodes.get(i);
            if(!group.nodeIds.contains(node.id)){continue;}
            positions.add(i);
            if(node.id.equals(SerialRecipeConfiguration.inputHead(node,group))){
                if(id.equals(node.id)){from=heads.size();}
                heads.add(node);
            }
        }
        if(from<0){return route;}
        int to=Math.max(0,Math.min(heads.size()-1,from+delta));
        if(from==to){return route;}
        Collections.swap(heads,from,to);
        int offset=0;
        for(SerialRoute.Node head:heads){
            for(SerialRoute.Node member:SerialItemInputDraft.members(route,head)){
                nodes.set(positions.get(offset++),member);
            }
        }
        List<String> ids=new ArrayList<>();for(int at:positions){ids.add(nodes.get(at).id);}
        return route.withNodes(nodes).withRecipes(route.recipes.withGroup(group.withNodes(ids)));
    }

    static long amount(ExecutionPlan plan,int recipeId,SerialRoute.Kind kind,String identity){
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,recipeId);
        if(recipe==null||identity==null){return 0;}
        if(kind.input()){
            return (kind.fluid()?recipe.fluidInputsMbPerRun:recipe.inputsPerRun).getOrDefault(identity,0L);
        }
        if(identity.equals(recipe.output)&&kind.fluid()==(recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB)){return recipe.outputPerRun;}
        return kind.fluid()?0:recipe.returnsPerRun.getOrDefault(identity,0L);
    }

    static long total(ExecutionPlan.Node recipe,long perRun){
        long runs=recipe.target/recipe.outputPerRun+(recipe.target%recipe.outputPerRun==0?0:1);
        return Math.multiplyExact(runs,perRun);
    }

    static List<SerialRouteGraph.Candidate> candidates(ExecutionPlan plan,int recipeId,SerialRoute.Kind kind,
            Map<Integer,NeiPlanAdapter.MachineOutputs> outputs){
        List<SerialRouteGraph.Candidate> result=new ArrayList<>();
        for(SerialRouteGraph.Candidate candidate:SerialRouteGraph.resourceCandidates(plan,kind,outputs)){
            if(candidate.recipeId==recipeId&&result.stream().noneMatch(value->value.identity.equals(candidate.identity))){result.add(candidate);}
        }
        return result;
    }

    static List<String> candidateIdentities(ExecutionPlan plan,int recipeId,SerialRoute.Kind kind,
            Map<Integer,NeiPlanAdapter.MachineOutputs> outputs){
        List<String> identities=new ArrayList<>();
        for(SerialRouteGraph.Candidate candidate:candidates(plan,recipeId,kind,outputs)){identities.add(candidate.identity);}
        return identities;
    }

    static SerialRouteGraph.Candidate candidate(ExecutionPlan plan,int recipeId,SerialRoute.Kind kind,
            Map<Integer,NeiPlanAdapter.MachineOutputs> outputs,String identity){
        for(SerialRouteGraph.Candidate candidate:candidates(plan,recipeId,kind,outputs)){
            if(candidate.identity.equals(identity)){return candidate;}
        }
        return null;
    }

    static SerialRoute rebind(SerialRoute route,int recipeId,SerialRoute.Node node){
        return rebind(route,recipeId,node,null);
    }
    static SerialRoute rebind(SerialRoute route,int recipeId,SerialRoute.Node node,SerialRoute.Node previous){
        Group group=route.recipes.group(recipeId);if(group==null){return route;}
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new java.util.LinkedHashMap<>(group.capacities);
        if(node.kind.collection()){
            for(SerialRoute.Resource resource:node.collection.resources){
                boolean retained=previous!=null&&previous.collection!=null&&previous.id.equals(node.id)
                        &&previous.collection.resources.stream().anyMatch(row->row.fluid==resource.fluid&&row.identity.equals(resource.identity));
                if(resource.fluid){
                    for(org.betterautosteve.inventory.GenericFluidPort.Address address:node.collection.fluidPorts){
                        // 原样保留的端口仍用旧容量。重新点选以新地址对象携带本轮服务端回执。
                        if(retained&&previous.collection.fluidPorts.contains(address)){continue;}
                        capacities.remove(SerialRecipeConfiguration.fluidKey(address,resource.identity));
                    }
                }else{
                    for(org.betterautosteve.task.TaskConfiguration.Endpoint endpoint:node.collection.itemSlots){
                        if(retained&&previous.collection.itemSlots.contains(endpoint)){continue;}
                        capacities.remove(SerialRecipeConfiguration.itemKey(endpoint,resource.identity));
                    }
                }
            }
        }else if(node.identity!=null){
            if(node.item!=null){
                for(SerialRoute.Node member:SerialItemInputDraft.members(route,node)){
                    capacities.remove(SerialRecipeConfiguration.itemKey(member.item,member.identity));
                }
            }
            if(node.fluid!=null){capacities.remove(SerialRecipeConfiguration.fluidKey(node.fluid,node.identity));}
        }
        return route.withRecipes(route.recipes.withGroup(group.withCapacities(capacities)));
    }

    static boolean linked(ExecutionPlan plan,SerialRoute route,ExecutionPlan.Node recipe,List<WorkbenchSelection> workbenches){
        if(recipe==null||route==null||route.supplyLinks.isEmpty()){return false;}
        RecipeSupplyLinks links=new RecipeSupplyLinks(plan,route,workbenches);
        return links.linked(links.recipe(recipe.id));
    }

    /** 完整配方身份相同的分组各自保留节点 ID，绑定内容按节点顺序同步。 */
    static SerialRoute synchronizeIdenticalRecipes(ExecutionPlan plan,SerialRoute route,int recipeId){
        return synchronizeIdenticalRecipes(plan,route,recipeId,Collections.emptyList());
    }
    static SerialRoute synchronizeIdenticalRecipes(ExecutionPlan plan,SerialRoute route,int recipeId,List<WorkbenchSelection> workbenches){
        if(route.recipes==null){return route;}
        Group source=route.recipes.group(recipeId);
        if(source==null){return route;}
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,recipeId);
        if(recipe==null||!recipe.recipeKey.equals(source.recipeKey)){throw new IllegalArgumentException("配方身份已变化");}
        List<SerialRoute.Node> nodes=new ArrayList<>(route.nodes);
        SerialRecipeConfiguration configuration=route.recipes;
        List<SerialRecipeConfiguration.SlotCandidates> candidates=new ArrayList<>(configuration.slotCandidates);
        List<CatalystRouteBindings.Binding> catalystBindings=new ArrayList<>(route.catalystBindings);
        List<CatalystRouteBindings.Binding> sourceCatalystBindings=new ArrayList<>(route.catalystBindings);
        RecipeSupplyLinks links=route.supplyLinks.isEmpty()?null:new RecipeSupplyLinks(plan,route,workbenches);
        for(ExecutionPlan.Step step:plan.treeSteps){
            int targetId=step.node.id;
            // NEI 同一配方键下，各书签可独立选择不同用量的输入候选。
            if(targetId==recipeId||!recipe.recipeKey.equals(step.node.recipeKey)||links!=null&&links.linked(links.recipe(targetId))
                    ||!recipe.inputsPerRun.equals(step.node.inputsPerRun)
                    ||!recipe.fluidInputsMbPerRun.equals(step.node.fluidInputsMbPerRun)
                    ||!recipe.catalysts.equals(step.node.catalysts)
                    ||!recipe.verifiedItemAlternatives.equals(step.node.verifiedItemAlternatives)
                    ||!recipe.verifiedAlternativeAmounts.equals(step.node.verifiedAlternativeAmounts)
                    ||!recipe.verifiedFluidAlternatives.equals(step.node.verifiedFluidAlternatives)
                    ||!recipe.verifiedFluidAlternativeAmounts.equals(step.node.verifiedFluidAlternativeAmounts)
                    ||!recipe.verifiedCatalystAlternatives.equals(step.node.verifiedCatalystAlternatives)
                    ||!recipe.verifiedOutputAlternatives.equals(step.node.verifiedOutputAlternatives)){continue;}
            Group target=configuration.group(targetId);
            // 主动清空的分支须由玩家重新配置。未编辑过的分支仍可按原规则同步。
            if(target!=null&&target.nodeIds.isEmpty()){continue;}
            Map<String,String> remap=new LinkedHashMap<>();
            List<String> targetIds=new ArrayList<>();
            if(target!=null&&target.nodeIds.size()==source.nodeIds.size()){
                for(int i=0;i<source.nodeIds.size();i++){remap.put(source.nodeIds.get(i),target.nodeIds.get(i));targetIds.add(target.nodeIds.get(i));}
            }else{
                if(target!=null){for(String old:target.nodeIds){nodes.removeIf(node->node.id.equals(old));}}
                for(String old:source.nodeIds){
                    String suffix="";int marker=old.lastIndexOf("~slot");
                    if(marker>0&&old.substring(marker+5).matches("[1-9][0-9]{0,2}")){
                        String head=old.substring(0,marker);String mappedHead=remap.get(head);
                        if(mappedHead==null){mappedHead=java.util.UUID.randomUUID().toString();remap.put(head,mappedHead);}
                        suffix=old.substring(marker);
                    }
                    String id=suffix.isEmpty()?java.util.UUID.randomUUID().toString():remap.get(old.substring(0,old.lastIndexOf("~slot")))+suffix;
                    remap.put(old,id);targetIds.add(id);
                }
            }
            for(String sourceId:source.nodeIds){
                SerialRoute.Node original=null;
                for(SerialRoute.Node candidate:nodes){if(candidate.id.equals(sourceId)){original=candidate;break;}}
                if(original==null){throw new IllegalArgumentException("相同配方的共享步骤缺失");}
                String targetNodeId=remap.get(sourceId);
                SerialRoute.Node copy=copyNode(original,targetNodeId,targetId);
                boolean replaced=false;
                for(int i=0;i<nodes.size();i++){if(nodes.get(i).id.equals(targetNodeId)){nodes.set(i,copy);replaced=true;break;}}
                if(!replaced){nodes.add(copy);}
            }
            configuration=configuration.withGroup(new Group(targetId,step.node.recipeKey,targetIds,
                    source.capacities,source.itemOutputs,source.fluidOutputs));
            // 同步后的物理端点来自源组，逐槽表也必须使用副本自己的节点 ID。
            candidates.removeIf(slot->slot.recipeNodeId==targetId);
            for(SerialRecipeConfiguration.SlotCandidates slot:route.recipes.slotCandidates){
                if(slot.recipeNodeId!=recipeId){continue;}
                candidates.add(new SerialRecipeConfiguration.SlotCandidates(targetId,remap.get(slot.routeNodeId),
                        slot.input,slot.fluid,slot.item,slot.fluidAddress,slot.candidates));
            }
            List<CatalystRouteBindings.Binding> copied=new ArrayList<>();
            for(CatalystRouteBindings.Binding binding:catalystBindings){
                if(binding.recipeNodeId==targetId){continue;}
                copied.add(binding);
            }
            for(CatalystRouteBindings.Binding binding:sourceCatalystBindings){
                if(binding.recipeNodeId!=recipeId){continue;}
                Map<String,org.betterautosteve.task.TaskConfiguration.Endpoint> slots=new LinkedHashMap<>(binding.catalystSlots);
                if(binding.independent()){
                    copied.add(CatalystRouteBindings.Binding.forSlots(targetId,step.node.recipeKey,slots,remap.get(binding.setup)));
                }else{
                    List<String> inputs=new ArrayList<>();for(String id:binding.inputs){inputs.add(remap.get(id));}
                    copied.add(new CatalystRouteBindings.Binding(targetId,step.node.recipeKey,slots,inputs,
                            remap.get(binding.collection),binding.setup==null?null:remap.get(binding.setup)));
                }
            }
            catalystBindings=copied;
        }
        return configuration==route.recipes?route:route.withNodes(nodes).withRecipes(configuration.withSlotCandidates(candidates))
                .withCatalystBindings(catalystBindings);
    }

    private static SerialRoute.Node copyNode(SerialRoute.Node node,String id,int recipeId){
        if(node.kind.collection()){return SerialRoute.Node.collection(id,node.collection);}
        if(node.kind.craft()){return SerialRoute.Node.craft(id,recipeId,node.amount,node.item);}
        return new SerialRoute.Node(id,node.kind,node.identity,node.amount,node.item,node.fluid);
    }
}
