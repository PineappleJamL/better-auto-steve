package org.betterautosteve.client;

import java.util.Collections;
import java.util.List;
import java.util.function.BiConsumer;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 两种运行环境共用同一份配方输出授权。读到槽位不代表槽内任意物品都是来源。 */
final class RecipeOutputSources {
    private RecipeOutputSources(){}
    interface FluidOutput {
        void accept(int recipe,GenericFluidPort.Address port,String identity);
    }
    static void visit(ExecutionPlan plan,SerialRoute route,BiConsumer<Endpoint,String> items,FluidOutput fluids){
        if(route.recipes==null){return;}
        for(SerialRoute.Node node:route.nodes){
            SerialRecipeConfiguration.Group group=route.recipes.groupFor(node.id);
            if(group==null||!node.ready()){continue;}
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
            if(recipe==null||!recipe.recipeKey.equals(group.recipeKey)){continue;}
            if(node.kind==SerialRoute.Kind.ITEM_OUTPUT){
                for(String identity:candidates(plan,route,node,node.identity)){if(usableOutput(plan,recipe,identity,false)){items.accept(node.item,identity);}}
            }else if(node.kind==SerialRoute.Kind.FLUID_OUTPUT){
                if(usableOutput(plan,recipe,node.identity,true)){fluids.accept(recipe.id,node.fluid,node.identity);}
            }else if(node.kind.collection()){
                for(SerialRoute.Resource resource:node.collection.resources){
                    if(resource.fluid){
                        for(GenericFluidPort.Address port:node.collection.fluidPorts){
                            if(usableOutput(plan,recipe,resource.identity,true)){fluids.accept(recipe.id,port,resource.identity);}
                        }
                    }else{
                        for(Endpoint slot:node.collection.itemSlots){
                            for(String identity:candidates(plan,route,node,resource.identity)){if(usableOutput(plan,recipe,identity,false)){items.accept(slot,identity);}}
                        }
                    }
                }
            }
        }
    }

    private static boolean usableOutput(ExecutionPlan plan,ExecutionPlan.Node recipe,String identity,boolean fluid){
        if(recipe.output.equals(identity)&&fluid==(recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB)){return true;}
        if(plan.unavailableRecipes.containsKey(recipe.id)){return false;}
        return (fluid?recipe.outputFluidsMbPerRun:recipe.outputItemsPerRun).containsKey(identity)
                ||!fluid&&(recipe.verifiedOutputAlternatives.contains(identity)||recipe.returnsPerRun.containsKey(identity));
    }

    static boolean clearBeforeFeed(ExecutionPlan plan,SerialRoute route,SerialRoute.Node node,String item,int count,
            int stackLimit,int slotLimit,long available){
        if(count==0){return false;}
        boolean expected=node.kind.collection()?node.collection.resources.stream().anyMatch(r->!r.fluid&&r.identity.equals(item))
                :candidates(plan,route,node,node.identity).contains(item);
        return !expected||available==0||count>=Math.min(stackLimit,slotLimit);
    }

    // 负值表示异液中仍有预留，整罐保留。收货时其它目标液仍由自己的资源行结算。
    static long oldFluidAmount(SerialRoute.Node node,GenericFluidPort.Tank tank,boolean beforeFeed,long available){
        if(tank.amountMb==0){return 0;}
        boolean expected=node.kind.collection()?node.collection.resources.stream().anyMatch(r->r.fluid&&tank.identity.equals(r.identity))
                :tank.identity.equals(node.identity);
        if(expected&&!beforeFeed){return 0;}
        return !expected&&available<tank.amountMb?-1:available;
    }

    static List<String> candidates(ExecutionPlan plan,SerialRoute route,SerialRoute.Node node,String identity){
        if(route.recipes==null){return Collections.singletonList(identity);}
        SerialRecipeConfiguration.Group group=route.recipes.groupFor(node.id);
        ExecutionPlan.Node recipe=group==null?null:SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
        if(recipe==null||recipe.outputKind!=ExecutionPlan.OutputKind.ITEM_COUNT||recipe.verifiedOutputAlternatives.size()<2
                ||!group.itemOutputs.keySet().equals(new java.util.HashSet<>(recipe.verifiedOutputAlternatives))
                ||!recipe.verifiedOutputAlternatives.contains(identity)){
            return Collections.singletonList(identity);
        }
        return recipe.verifiedOutputAlternatives;
    }
}
