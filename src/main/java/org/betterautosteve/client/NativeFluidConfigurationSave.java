package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.util.ArrayList;
import java.util.List;

/** 各接口只读核验全部成功后才发布两页共同候选，不改变当前正式绑定。 */
public final class NativeFluidConfigurationSave {
    private final StationBindings original;
    private StationBindings candidate;
    private final int node;
    private final ConfigurationDraft.Marker at;
    private final List<String> identities=new ArrayList<String>();
    private final List<Integer> sides=new ArrayList<Integer>();
    private final int inputs;
    private int index;
    private ConfigurationRead.Request pending;
    private boolean failed;
    public NativeFluidConfigurationSave(StationBindings original,StationBindings candidate,int node,ConfigurationDraft.Marker at,NativeFluidMachineEditor editor){
        if(original==null||candidate==null||at==null||editor==null||!editor.validate()
                ||!original.worldKey.equals(candidate.worldKey)||!original.episode.equals(candidate.episode)
                ||!original.playerUuid.equals(candidate.playerUuid)||original.dimension!=candidate.dimension
                ||!original.plan.snapshotId.equals(candidate.plan.snapshotId)||!original.plan.sameTreeAndScope(candidate.plan)
                ||candidate.revision<original.revision||at.dimension!=original.dimension||at.stepNodeId!=-1&&at.stepNodeId!=node
                ||!original.plan.steps.stream().anyMatch(step->step.node.id==node)){
            throw new IllegalArgumentException("两页保存缺少同一计划、位置或完整流体选择");
        }
        this.original=original;this.candidate=candidate;this.node=node;this.at=at;
        org.betterautosteve.plan.ExecutionPlan.Node current=original.plan.steps.stream().filter(step->step.node.id==node).findFirst().get().node;
        if(!current.fluidInputsMbPerRun.keySet().equals(new java.util.LinkedHashSet<String>(editor.inputs()))
                ||editor.hasOutput()!=(current.outputKind==org.betterautosteve.plan.ExecutionPlan.OutputKind.FLUID_MB)
                ||editor.hasOutput()&&!current.output.equals(editor.outputIdentity())){
            throw new IllegalArgumentException("流体编辑器不属于当前节点配方");
        }
        identities.addAll(editor.inputs());inputs=identities.size();if(editor.hasOutput()){identities.add(editor.outputIdentity());}
        // 冻结本次请求，避免异步核验期间草稿变化影响已确认的一组流体。
        for(int i=0;i<identities.size();i++){sides.add(editor.side(identities.get(i),i>=inputs));}
    }
    public StationBindings original(){return original;}
    public boolean complete(){return !failed&&pending==null&&index==identities.size();}
    public StationBindings result(){if(!complete()){throw new IllegalStateException("流体接口尚未全部核验，不发布两页候选");}return candidate;}
    public ConfigurationRead.Request nextRequest(String token){
        if(failed){throw new IllegalStateException("本次保存核验失败，正式配置未改变");}
        if(pending!=null){return pending;}
        if(complete()){return null;}
        int side=sides.get(index);
        pending=new ConfigurationRead.Request(token,original.worldKey,original.episode,original.playerUuid,original.plan.snapshotId,
                at.dimension,at.x,at.y,at.z,original.revision,ConfigurationRead.Kind.FLUID,side,identities.get(index),index<inputs,false,side<0);
        return pending;
    }
    public void accept(ConfigurationRead.Result result){
        if(failed||pending==null){throw new IllegalStateException("没有匹配的待核流体读取");}
        GenericFluidPort.Observation observed=result==null?null:result.fluid;
        if(result==null||result.request!=pending||!pending.id.equals(result.request.id)||!result.error.isEmpty()||observed==null
                ||!pending.checkedFluidIdentity.equals(observed.checkedFluidIdentity)||observed.fillDirection==null
                ||observed.fillDirection.booleanValue()!=pending.fillDirection||!Boolean.TRUE.equals(observed.directionAllowed)
                ||observed.tanks.isEmpty()||!original.worldKey.equals(observed.address.worldKey)||observed.address.dimension!=at.dimension
                ||observed.address.x!=at.x||observed.address.y!=at.y||observed.address.z!=at.z
                ||pending.side>=0&&observed.address.side!=pending.side){
            failed=true;throw new IllegalArgumentException("流体读取身份、用途、位置或真实权限不符，未保存任何页");
        }
        try{candidate=candidate.putFluidPort(node,index<inputs?Role.INPUT:Role.OUTPUT,identities.get(index),observed.address);}
        catch(RuntimeException rejected){failed=true;throw rejected;}
        index++;pending=null;
    }
}
