package org.betterautosteve.client;

import java.util.*;
import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.RemoteMachineRoute;
import org.betterautosteve.task.RemoteMachineRoute.Displaced;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;

/** 原位液只抵扣绑定入口。异液经独立取回核验后，才能在配置它的树中作为物料。 */
final class RemoteDisplacedInputs {
    private final Map<String,Set<String>> local=new LinkedHashMap<>();
    private final Map<String,Set<String>> treeFluids=new LinkedHashMap<>();
    private final Map<String,Map<String,Integer>> capacities=new LinkedHashMap<>();
    private final Set<String> outputs=new HashSet<>(),separate=new HashSet<>(),probes=new HashSet<>();
    private final Map<String,Displaced> sources=new LinkedHashMap<>();

    void include(Job job){
        Set<String> fluids=treeFluids.computeIfAbsent(job.scope,key->new HashSet<>());
        for(ExecutionPlan.Step step:job.plan.treeSteps){
            fluids.addAll(step.node.fluidInputsMbPerRun.keySet());
            fluids.addAll(step.node.outputFluidsMbPerRun.keySet());
            step.node.verifiedFluidAlternatives.values().forEach(fluids::addAll);
        }
        for(SerialRoute.Node node:job.route.nodes){
            if(node.kind==SerialRoute.Kind.FLUID_OUTPUT){outputs.add(node.fluid.physicalOwnerId());}
            if(node.collection!=null){node.collection.fluidPorts.forEach(at->outputs.add(at.physicalOwnerId()));}
            if(node.kind!=SerialRoute.Kind.FLUID_INPUT){continue;}
            Set<String> allowed=local.computeIfAbsent(node.fluid.physicalOwnerId(),key->new HashSet<>());
            allowed.add(node.identity);
            if(job.route.recipes==null){continue;}
            SerialRecipeConfiguration.Group group=job.route.recipes.groupFor(node.id);
            if(group==null||job.plan.unavailableRecipes.containsKey(group.recipeNodeId)
                    ||job.plan.scoped()&&!job.plan.configuredNodeIds.contains(group.recipeNodeId)){continue;}
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(job.plan,group.recipeNodeId);
            if(recipe==null||!recipe.recipeKey.equals(group.recipeKey)||!recipe.fluidInputsMbPerRun.containsKey(node.identity)){continue;}
            allowed.addAll(recipe.verifiedFluidAlternatives.getOrDefault(node.identity,Collections.emptyList()));
            SerialRecipeConfiguration.Capacity limit=group.capacities.get(SerialRecipeConfiguration.fluidKey(node.fluid,node.identity));
            if(limit!=null&&limit.fluid){
                capacities.computeIfAbsent(RemoteScheduleStock.fluidKey(node.fluid),key->new LinkedHashMap<>())
                        .put(job.scope,Math.toIntExact(limit.tankCapacity));
            }
        }
    }
    void invalidate(String owner){
        probes.remove(owner);sources.remove(owner);
        separate.removeIf(key->key.startsWith(owner+":"));
    }
    boolean local(Address at,String id){return local.getOrDefault(at.physicalOwnerId(),Collections.emptySet()).contains(id);}
    boolean separate(Address at){return separate.contains(RemoteScheduleStock.fluidKey(at));}
    private boolean eligible(String scope,Address at,String id,int capacity){
        return treeFluids.getOrDefault(scope,Collections.emptySet()).contains(id)
                &&capacities.getOrDefault(RemoteScheduleStock.fluidKey(at),Collections.emptyMap()).getOrDefault(scope,0)==capacity;
    }

    void observed(RemoteScheduleStock stock,RemoteOp read,Tank tank){
        Address at=read.fluid;
        String owner=at.physicalOwnerId(),key=RemoteScheduleStock.fluidKey(at);
        if(read.separateInput){separate.add(key);}
        if(tank.amountMb==0||local(at,tank.identity)){return;}
        if(!read.separateInput&&stock.hasPhysicalFluid(at,tank.identity)){return;}
        Displaced prior=sources.get(owner);
        if(prior!=null&&(!prior.identity.equals(tank.identity)||prior.observed!=tank.amountMb
                ||prior.capacity!=(read.separateInput?-tank.capacityMb:tank.capacityMb))){
            throw new IllegalStateException("各面无法确认同一待取回的输入罐");
        }
        if(treeFluids.keySet().stream().noneMatch(scope->eligible(scope,at,tank.identity,tank.capacityMb))){return;}
        if(!read.separateInput&&outputs.contains(owner)){
            throw new IllegalStateException("同机已绑定流体输出，无法确认独立输入罐，已保留原液");
        }
        // 与单人一样先读原绑定，再单独核实可否抽取。首次读不授予来源许可。
        if(!read.verifyDisplaced){
            if(probes.add(owner)){
                RemoteOp verify=new RemoteOp(RemoteOp.Kind.READ,null,at,tank.identity,1,null);
                verify.verifyDisplaced=true;
                stock.visits.addFirst(verify);
            }
            return;
        }
        if(!probes.contains(owner)||!read.identity.equals(tank.identity)||!stock.inputs.containsKey(key)){
            throw new IllegalStateException("异液取回核验与原输入罐不符");
        }
        sources.put(owner,new Displaced(at,tank.identity,read.separateInput?-tank.capacityMb:tank.capacityMb,tank.amountMb,0));
    }
    void view(Job job,ChainStock ledger,ChainStock.View view){
        for(Displaced source:sources.values()){
            if(eligible(job.scope,source.at,source.identity,Math.abs(source.capacity))){
                view.tank(ledger,ChainStock.inputKey(source.at,source.identity,source.capacity<0),source.identity,source.observed);
            }
        }
    }
    void totals(Map<String,Long> result,Job job){
        for(Displaced source:sources.values()){
            if(job==null||eligible(job.scope,source.at,source.identity,Math.abs(source.capacity))){
                result.merge(source.identity,(long)source.observed,Math::addExact);
            }
        }
    }
    void authorize(Job job,ChainStock ledger,RemoteMachineRoute scope){
        for(Displaced source:sources.values()){
            if(!eligible(job.scope,source.at,source.identity,Math.abs(source.capacity))
                    ||scope.batch.nodes.stream().noneMatch(node->node.kind==SerialRoute.Kind.FLUID_INPUT&&source.identity.equals(node.identity))
                    ||scope.batch.nodes.stream().anyMatch(node->node.fluid!=null&&node.fluid.physicalOwnerId().equals(source.at.physicalOwnerId()))){continue;}
            String physical=ChainStock.inputKey(source.at,source.identity,source.capacity<0);
            int free=Math.toIntExact(ledger.availableTank(physical,source.observed));
            if(free>0){scope.authorize(new Displaced(source.at,source.identity,source.capacity,source.observed,source.observed-free));}
        }
    }
    RemoteOp take(RemoteMachineRoute scope,String id,long amount){
        for(Displaced permitted:scope.displaced.values()){
            Displaced live=sources.get(permitted.at.physicalOwnerId());
            if(live==null||!id.equals(live.identity)||live.observed<=permitted.reserved){continue;}
            RemoteOp op=new RemoteOp(RemoteOp.Kind.FLUID_TAKE,null,live.at,id,Math.min(amount,live.observed-permitted.reserved),null);
            op.expectedInputAmount=live.observed;op.cleanupCapacity=live.capacity;
            return op;
        }
        return null;
    }
    void moved(RemoteOp op,long amount,Map<String,Tank> inputs){
        String owner=op.fluid.physicalOwnerId();
        Displaced source=sources.get(owner);
        if(op.expectedInputAmount>0&&(source==null||source.observed!=op.expectedInputAmount||amount>op.amount
                ||!source.identity.equals(op.identity)||op.cleanupCapacity!=source.capacity)){
            throw new IllegalStateException("异液取回回执与本轮原液不符");
        }
        if(source==null||op.kind==RemoteOp.Kind.FLUID_FEED){sources.remove(owner);return;}
        source.observed-=Math.toIntExact(amount);
        if(source.observed<0){throw new IllegalStateException("异液取回量超过原罐");}
        if(source.observed==0){sources.remove(owner);}
        inputs.replaceAll((key,tank)->key.startsWith(owner+":")&&source.identity.equals(tank.identity)
                ?Tank.fromIdentity(source.observed==0?null:source.identity,source.observed,Math.abs(source.capacity)):tank);
    }
}
