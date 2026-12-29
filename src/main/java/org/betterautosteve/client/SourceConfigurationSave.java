package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import java.util.Map;

/** 两份同现场观察原子合成一个来源草稿；不发布状态、不保存文件、不授予执行。 */
public final class SourceConfigurationSave {
    private SourceConfigurationSave() { }
    public static StationBindings apply(StationBindings original,ConfigurationRead.Result inventory,ConfigurationRead.Result fluids){
        if(original==null||inventory==null||!inventory.error.isEmpty()||fluids==null||fluids.request.kind!=ConfigurationRead.Kind.FLUID_SOURCE_DISCOVERY||!fluids.error.isEmpty()){
            throw new IllegalArgumentException("流体来源识别尚未成功，不能保存部分未知来源");
        }
        ConfigurationRead.Request request=fluids.request;
        if(!sameOriginal(original,request)||inventory.request.kind!=ConfigurationRead.Kind.INVENTORY||!sameContext(inventory.request,request)){
            throw new IllegalArgumentException("物品与流体来源观察不属于同一配置现场");
        }
        StationBindings candidate=original;boolean found=false;
        // 重识别替换同一物理容器的旧流体来源许可；机器接口及其它容器不受影响。
        for(TaskConfiguration.FluidBinding previous:original.fluidBindings){
            GenericFluidPort.Address at=previous.address;
            if(previous.role==TaskConfiguration.Role.SOURCE&&request.worldKey.equals(at.worldKey)&&request.dimension==at.dimension
                    &&request.x==at.x&&request.y==at.y&&request.z==at.z){
                candidate=candidate.removeFluidPort(previous.stepNodeId,previous.role,previous.fluidIdentity,at);
            }
        }
        if(!inventory.inventoryAbsent&&inventory.inventorySize()>0&&!inventory.inventoryAccessible.isEmpty()){
            candidate=candidate.putStorageContainer(inventory.inventoryEndpoint(0),inventory.inventorySize(),inventory.inventoryAccessible);
            if(inventory.request.automaticInventory){candidate=candidate.withAutomaticAccess(-1,TaskConfiguration.Role.SOURCE,inventory.inventoryEndpoint(0),inventory.inventorySides);}
            found=true;
        }
        for(Map.Entry<String,GenericFluidPort.Observation> source:fluids.fluidSources.entrySet()){
            Integer consumer=null;for(ExecutionPlan.Step step:original.plan.steps){if(StationBindings.acceptsSourceFluid(step.node,source.getKey())){consumer=step.node.id;break;}}
            if(consumer==null){continue;}
            candidate=candidate.putFluidPort(consumer,TaskConfiguration.Role.SOURCE,source.getKey(),source.getValue().address);found=true;
        }
        // 双接口仓储通过物品仓锚点统一盘点；纯储罐需要独立位置，即使当前为空或仅链接任务会用到。
        if(!found&&fluids.fluidStore!=null){return candidate.putFluidStore(fluids.fluidStore);}
        if(!found){throw new IllegalArgumentException("此对象没有可配置的物品或流体仓储接口");}
        return candidate;
    }
    private static boolean sameOriginal(StationBindings original,ConfigurationRead.Request request){
        return original.worldKey.equals(request.worldKey)&&original.episode.equals(request.episode)&&original.playerUuid.equals(request.playerUuid)
                &&original.dimension==request.dimension&&original.plan.snapshotId.equals(request.snapshotId)&&original.revision==request.revision;
    }
    private static boolean sameContext(ConfigurationRead.Request first,ConfigurationRead.Request second){
        return first.token.equals(second.token)&&first.worldKey.equals(second.worldKey)&&first.episode.equals(second.episode)
                &&first.playerUuid.equals(second.playerUuid)&&first.snapshotId.equals(second.snapshotId)&&first.revision==second.revision
                &&first.dimension==second.dimension&&first.x==second.x&&first.y==second.y&&first.z==second.z;
    }
}
