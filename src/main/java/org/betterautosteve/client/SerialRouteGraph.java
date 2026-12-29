package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 图中独立操作只消费当前树的候选，不使用配方节点编号作为身份。 */
final class SerialRouteGraph {
    static final String PREFIX="operation:";
    private SerialRouteGraph(){}

    static SerialRoute.Node node(SerialRoute route,String graphId) {
        if(route==null||!graphId.startsWith(PREFIX)){return null;}
        String id=graphId.substring(PREFIX.length());
        for(SerialRoute.Node node:route.nodes){if(id.equals(node.id)){return node;}}
        return null;
    }

    static final class Candidate {
        final String identity, recipeOutput;
        final int recipeId;
        final long amount;
        Candidate(String identity,ExecutionPlan.Node recipe,long amount){
            this.identity=identity;recipeOutput=recipe.output;recipeId=recipe.id;this.amount=amount;
        }
        String description(boolean fluid){
            return "配方 "+(recipeId+1)+" · "+ConfigurationClient.resourceDisplay(recipeOutput).name
                    +" · 单次 "+amount+(fluid?" mB":" 件");
        }
    }

    static List<Candidate> resourceCandidates(ExecutionPlan plan,SerialRoute.Kind kind){
        return resourceCandidates(plan,kind,Collections.emptyMap());
    }
    static List<Candidate> resourceCandidates(ExecutionPlan plan,SerialRoute.Kind kind,
            Map<Integer,NeiPlanAdapter.MachineOutputs> machineOutputs){
        List<Candidate> values=new ArrayList<Candidate>();
        if(kind.circuit()||kind.collection()||kind.craft()||kind.catalyst()){return values;}
        for(ExecutionPlan.Step step:plan.treeSteps){
            ExecutionPlan.Node recipe=step.node;
            NeiPlanAdapter.MachineOutputs machine=machineOutputs.get(recipe.id);
            if(kind.input()){
                addCandidates(values,recipe,kind.fluid()?recipe.fluidInputsMbPerRun:recipe.inputsPerRun);
            }else if(machine!=null){
                Map<String,Long> outputs=kind.fluid()?machine.fluids:machine.items;
                Long selected=outputs.get(recipe.output);
                if(selected!=null){values.add(new Candidate(recipe.output,recipe,selected));}
                for(Map.Entry<String,Long> entry:outputs.entrySet()){
                    if(!entry.getKey().equals(recipe.output)){values.add(new Candidate(entry.getKey(),recipe,entry.getValue()));}
                }
            }else{
                if(kind.fluid()==(recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB)){
                    values.add(new Candidate(recipe.output,recipe,recipe.outputPerRun));
                }
                if(!kind.fluid()){addCandidates(values,recipe,recipe.returnsPerRun);}
            }
        }
        return values;
    }
    private static void addCandidates(List<Candidate> values,ExecutionPlan.Node recipe,Map<String,Long> resources){
        for(Map.Entry<String,Long> entry:resources.entrySet()){
            values.add(new Candidate(entry.getKey(),recipe,entry.getValue()));
        }
    }
    static List<Candidate> treeCandidates(ExecutionPlan plan,SerialRoute.Kind kind,Map<Integer,NeiPlanAdapter.MachineOutputs> machineOutputs){
        if(kind.circuit()||kind.collection()||kind.craft()||kind.catalyst()){return Collections.emptyList();}
        // 优先显示本用途的候选，再补齐同类型资源，不消耗树上的候选。
        SerialRoute.Kind alternate=kind.input()?(kind.fluid()?SerialRoute.Kind.FLUID_OUTPUT:SerialRoute.Kind.ITEM_OUTPUT)
                :(kind.fluid()?SerialRoute.Kind.FLUID_INPUT:SerialRoute.Kind.ITEM_INPUT);
        List<Candidate> preferred=resourceCandidates(plan,kind,machineOutputs);
        preferred.addAll(resourceCandidates(plan,alternate,machineOutputs));
        return preferred;
    }
    static List<String> candidates(ExecutionPlan plan,SerialRoute.Kind kind){
        Set<String> identities=new LinkedHashSet<String>();
        for(Candidate candidate:resourceCandidates(plan,kind)){identities.add(candidate.identity);}
        return new ArrayList<String>(identities);
    }
    static List<ExecutionPlan.Step> craftSteps(ExecutionPlan plan,List<WorkbenchSelection> workbenches){
        Set<Integer> selected=new LinkedHashSet<Integer>();
        for(WorkbenchSelection workbench:workbenches){selected.add(workbench.nodeId);}
        List<ExecutionPlan.Step> steps=new ArrayList<ExecutionPlan.Step>();
        for(ExecutionPlan.Step step:plan.treeSteps){if(selected.contains(step.node.id)){steps.add(step);}}
        return steps;
    }
    static ExecutionPlan.Step craftStep(ExecutionPlan plan,Integer nodeId){
        if(nodeId!=null){
            for(ExecutionPlan.Step step:plan.treeSteps){if(step.node.id==nodeId.intValue()){return step;}}
        }
        return null;
    }
    static long defaultAmount(long amount,int limit){return Math.min(amount,limit);}
    static boolean validAmount(long amount,int limit){return amount>0&&amount<=limit;}

    static SerialRoute replace(SerialRoute route,SerialRoute.Node previous,SerialRoute.Node next) {
        if(previous!=null&&previous.kind==SerialRoute.Kind.ITEM_INPUT&&next==null&&route.recipes!=null){
            return SerialItemInputDraft.remove(route,previous);
        }
        List<SerialRoute.Node> nodes=new ArrayList<SerialRoute.Node>(route.nodes);
        if(previous==null){nodes.add(next);}
        else{
            int index=nodes.indexOf(previous);
            if(index<0){throw new IllegalStateException("该操作已从配置图移除");}
            if(next==null){nodes.remove(index);}
            else{nodes.set(index,next);}
        }
        SerialRoute changed=route.withNodes(nodes);
        if(previous!=null&&next==null&&route.recipes!=null){changed=changed.withRecipes(route.recipes.withoutNode(previous.id));}
        if(previous!=null&&previous.kind.catalyst()&&next==null){
            List<org.betterautosteve.task.CatalystRouteBindings.Binding> bindings=new ArrayList<>(route.catalystBindings);
            bindings.removeIf(binding->previous.id.equals(binding.setup));
            return changed.withCatalystBindings(bindings);
        }
        return changed;
    }

    static SerialRoute reorder(SerialRoute route,List<String> graphOrder) {
        List<SerialRoute.Node> order=new ArrayList<SerialRoute.Node>();
        for(String id:graphOrder){
            SerialRoute.Node operation=node(route,id);
            if(operation!=null){order.addAll(SerialItemInputDraft.members(route,operation));}
        }
        if(route.recipes!=null&&order.size()!=route.nodes.size()){
            if(order.isEmpty()){return route;}
            org.betterautosteve.task.SerialRecipeConfiguration.Group group=route.recipes.groupFor(order.get(0).id);
            if(group==null||order.size()!=group.nodeIds.size()||order.stream().anyMatch(node->!group.nodeIds.contains(node.id))){
                throw new IllegalArgumentException("配方排序缺少步骤或跨越其它配方");
            }
            List<SerialRoute.Node> all=new ArrayList<>(route.nodes);int offset=0;
            for(int i=0;i<all.size();i++){if(group.nodeIds.contains(all.get(i).id)){all.set(i,order.get(offset++));}}
            List<String> ids=new ArrayList<>();for(SerialRoute.Node node:order){ids.add(node.id);}
            return route.withNodes(all).withRecipes(route.recipes.withGroup(group.withNodes(ids)));
        }
        if(order.size()!=route.nodes.size()){throw new IllegalArgumentException("操作排序缺少节点");}
        if(route.recipes!=null&&!order.isEmpty()){
            org.betterautosteve.task.SerialRecipeConfiguration.Group group=route.recipes.groupFor(order.get(0).id);
            if(group!=null&&group.nodeIds.size()==order.size()){
                List<String> ids=new ArrayList<>();for(SerialRoute.Node node:order){ids.add(node.id);}
                return route.withNodes(order).withRecipes(route.recipes.withGroup(group.withNodes(ids)));
            }
        }
        return order.equals(route.nodes)?route:route.withNodes(order);
    }

    static Endpoint itemSlot(ConfigurationRead.Result result,int slot,int side) {
        if(!result.error.isEmpty()||result.request.kind!=ConfigurationRead.Kind.INVENTORY){return null;}
        if(slot<0||!result.inventoryAccessible.contains(slot)){return null;}
        Endpoint seen=result.inventoryEndpoint(slot);
        if(!result.inventorySides.getOrDefault(side,java.util.Collections.<Integer>emptyList()).contains(slot)){return null;}
        return seen.inventorySlot(seen.inventorySlots,slot,side);
    }

    static NativeOutputItemPicker registeredFluids()throws ReflectiveOperationException {
        Object registry=Class.forName("net.minecraftforge.fluids.FluidRegistry").getMethod("getRegisteredFluids").invoke(null);
        if(!(registry instanceof java.util.Map<?,?>)){throw new IllegalStateException("缺少流体注册表");}
        List<String> identities=new ArrayList<String>();
        for(Object key:((java.util.Map<?,?>)registry).keySet()){
            if(!(key instanceof String)){continue;}
            String name=(String)key;
            String identity=name.length()+":"+name+":null";
            if(GameDisplayNames.fluidRegistryName(identity)!=null){identities.add(identity);}
        }
        java.util.Collections.sort(identities);
        // 注册表枚举的是无标签流体；带标签的变体仍使用合成树捕获的完整身份。
        return new NativeOutputItemPicker(new NativeOutputItemPicker.Source(){
            public String language(){return cpw.mods.fml.common.FMLCommonHandler.instance().getCurrentLanguage();}
            public int size(){return identities.size();}
            public String name(int index){return ConfigurationClient.fluidLabel(identities.get(index));}
            public Object copy(int index){return identities.get(index);}
            public String identity(Object value){return (String)value;}
        });
    }
}
