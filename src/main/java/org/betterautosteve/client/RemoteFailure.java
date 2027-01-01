package org.betterautosteve.client;

import java.util.Map;
import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;

/** 终止快照只引用本轮已知的树、配方和动作。共享盘点或整链失败可以没有配方。 */
final class RemoteFailure {
    final Job job;
    final int recipeId;
    final String nodeId,stage,action,target;
    final RemoteOp op;
    final RemoteScheduleBatch batch;

    RemoteFailure(Job job,int recipeId,String nodeId,String stage,String action,String target){
        this(job,recipeId,nodeId,stage,action,target,null,null);
    }
    RemoteFailure(Job job,int recipeId,String nodeId,String stage,String action,RemoteOp op,RemoteScheduleBatch batch){
        this(job,recipeId,nodeId,stage,action,null,op,batch);
    }
    private RemoteFailure(Job job,int recipeId,String nodeId,String stage,String action,String target,RemoteOp op,RemoteScheduleBatch batch){
        this.job=job;this.recipeId=recipeId;this.nodeId=nodeId;this.stage=stage;this.action=action;
        this.target=target;this.op=op;this.batch=batch;
    }

    void describe(Map<String,Object> report){
        report.put("failureTreeScope",job.scope);
        report.put("failureTree",job.target==null?"主树":job.source==null?"补料树":
                "补料树 · 第 "+job.number()+" 组 · "+name(job.target.output));
        if(job.target!=null){report.put("supplyFailure",true);}
        report.put("failureStage",stage);
        report.put("failureAction",action);
        ExecutionPlan.Node recipe=recipeId<0?null:SerialRecipeConfiguration.recipe(job.plan,recipeId);
        if(recipe!=null){
            report.put("failureRecipe",recipeId);
            report.put("failureProduct",name(recipe.output));
            SerialRecipeConfiguration.Group group=job.route.recipes==null?null:job.route.recipes.group(recipeId);
            String machine=SerialRouteWorldPort.machineName(group);
            if(machine.startsWith("gt.recipe.")){report.put("failureMachine",machine);}
        }
        SerialRecipeConfiguration.Group group=recipe==null||job.route.recipes==null?null:job.route.recipes.group(recipeId);
        if(nodeId!=null&&(recipe==null||group!=null&&group.nodeIds.contains(nodeId))){
            for(int i=0;i<job.route.nodes.size();i++){
                SerialRoute.Node node=job.route.nodes.get(i);
                if(nodeId.equals(node.id)){
                    report.put("reviewIndex",i);report.put("reviewNodeId",nodeId);
                    report.put("reviewNodeKind",node.kind.name());
                    if(node.identity!=null){report.put("reviewNodeIdentity",node.identity);}
                    break;
                }
            }
        }
        if(target!=null&&!target.isEmpty()){report.put("failureTarget",target);}
        if(op==null||op.kind==RemoteOp.Kind.BAG||op.kind==RemoteOp.Kind.MERGE){return;}
        report.put("failureTarget","("+op.x()+","+op.y()+","+op.z()+")");
        String slot=op.failureSlot();
        if(!slot.isEmpty()){report.put("failureSlot",slot);}
    }
    private static String name(String identity){
        String name=GameDisplayNames.resource(identity).name;
        if(!"未知物品".equals(name)&&!"未知流体".equals(name)){return name;}
        String fluid=GameDisplayNames.fluidRegistryName(identity);
        return fluid==null?TreeCaptureDiagnostics.identity(identity):fluid;
    }
}
