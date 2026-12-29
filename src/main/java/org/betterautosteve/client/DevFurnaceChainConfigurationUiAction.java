package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Location;
import org.betterautosteve.dev.DevGtSteamFixtureBoundary;
import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.inventory.GtSteamFurnaceInventory;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.client.DevFurnaceConfigurationUiAction.Context;
import org.betterautosteve.client.DevFurnaceConfigurationUiAction.Ports;
import org.betterautosteve.client.DevFurnaceConfigurationUiAction.Target;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 新双目标场景只转独占配置镜头，真实目标由内部设施结果提供。 */
final class DevFurnaceChainConfigurationUiAction {
    private DevFurnaceChainConfigurationUiAction(){}
    static Map<String,Object> runGt(Endpoint target,Ports ports)throws Exception {
        return run(target,ports,true,false,false);
    }
    static Map<String,Object> run(Endpoint target,Ports ports)throws Exception {
        return run(target,ports,false,false,false);
    }
    static Map<String,Object> runGeneric(Endpoint target,Ports ports)throws Exception {return run(target,ports,false,true,false);}
    static Map<String,Object> runFluid(Endpoint target,Ports ports)throws Exception {return run(target,ports,false,true,true);}
    private static Map<String,Object> run(Endpoint target,Ports ports,boolean gt,boolean generic,boolean fluid)throws Exception {
        if(target==null||ports==null){throw rejected();}
        Context before=ports.context();require(before,target,true,gt,generic,fluid);
        double[] observedEye=ports.cameraEye(before.camera),eye=observedEye==null?null:observedEye.clone();
        same(before,ports.context(),target,true,gt,generic,fluid);
        if(eye==null||eye.length!=3||!Double.isFinite(eye[0])||!Double.isFinite(eye[1])||!Double.isFinite(eye[2])
                ||Math.abs(eye[0])>29999984||Math.abs(eye[2])>29999984||eye[1]<0||eye[1]>=256){throw rejected();}
        double dx=target.x+0.5-eye[0],dy=target.y+0.5-eye[1],dz=target.z+0.5-eye[2];
        double distance=dx*dx+dy*dy+dz*dz;
        if(distance<1.0e-8||distance>16.0*16.0){throw rejected();}
        float yaw=(float)Math.toDegrees(Math.atan2(-dx,dz));
        float pitch=(float)-Math.toDegrees(Math.atan2(dy,Math.sqrt(dx*dx+dz*dz)));
        // 真实设施位置仅用于转动独占CameraEntity，真实玩家视角与站位保持。
        ports.rotateCamera(before.camera,yaw,pitch);
        same(before,ports.context(),target,true,gt,generic,fluid);
        int[] observedHit=ports.pick(),hit=observedHit==null?null:observedHit.clone();
        same(before,ports.context(),target,true,gt,generic,fluid);
        if(hit==null||hit.length!=5||hit[0]!=target.dimension||hit[1]!=target.x||hit[2]!=target.y||hit[3]!=target.z
                ||hit[4]<0||hit[4]>5){throw rejected();}
        // 产品mark必须再次真实pick；开发辅助不代选槽位，也不创建任何库存绑定。
        ports.mark(hit.clone());
        same(before,ports.context(),target,false,gt,generic,fluid);
        Map<String,Object> result=new LinkedHashMap<String,Object>();
        result.put("target",before.roleTarget.name());result.put("marked",true);result.put("endpoint",target.toData());
        result.put("hit",Collections.unmodifiableList(Arrays.asList(hit[0],hit[1],hit[2],hit[3],hit[4])));
        result.put("cameraYaw",yaw);result.put("cameraPitch",pitch);return Collections.unmodifiableMap(result);
    }
    private static void require(Context value,Endpoint target,boolean ready,boolean gt,boolean generic,boolean fluid){
        if(value==null||value.world==null||value.player==null||value.server==null||value.camera==null||value.lease==null
                ||value.camera==value.player||ready&&!value.ready||value.roleTarget==null
                ||fluid&&!org.betterautosteve.dev.DevFluidLogisticsFixtureBoundary.freshInstanceName(value.instanceName)
                ||!(generic?value.instanceName!=null&&value.instanceName.matches("test-instance-[0-9a-f]{8}")
                        :gt?DevGtSteamFixtureBoundary.freshInstanceName(value.instanceName):"test-instance-e9384149".equals(value.instanceName))
                ||!(generic?"WalkingGenericStorage":gt?"WalkingGtSteam":"WalkingFurnaceChain").equals(value.worldName)
                ||value.dimension!=0||value.revision<0||!text(value.worldKey)||!text(value.episode)||!text(value.token)||!text(value.snapshotId)
                ||!Float.isFinite(value.playerYaw)||!Float.isFinite(value.playerPitch)
                ||target.location!=Location.BLOCK||target.dimension!=0||!target.worldKey.equals(value.worldKey)
                ||target.playerUuid!=null||target.adapterVersion!=1||target.slot!=0||target.side!=-1
                ||(fluid||generic&&value.roleTarget==Target.CHEST)&&target.inventorySlots<1
                ||target.y<1||target.y>254||Math.abs((long)target.x)>29999984||Math.abs((long)target.z)>29999984
                ||!((fluid?"inventory-api":value.roleTarget==Target.CHEST?(generic?"inventory-api":NearbyInventoryAdapter.CHEST):gt?GtSteamFurnaceInventory.ADAPTER:FurnaceReader.ADAPTER).equals(target.adapter))){throw rejected();}
    }
    private static void same(Context before,Context now,Endpoint target,boolean ready,boolean gt,boolean generic,boolean fluid){
        require(now,target,ready,gt,generic,fluid);
        if(now.world!=before.world||now.player!=before.player||now.server!=before.server||now.camera!=before.camera||now.lease!=before.lease
                ||!now.worldKey.equals(before.worldKey)||!now.episode.equals(before.episode)||!now.token.equals(before.token)
                ||!now.snapshotId.equals(before.snapshotId)||now.revision!=before.revision||now.roleTarget!=before.roleTarget
                ||Float.floatToIntBits(now.playerYaw)!=Float.floatToIntBits(before.playerYaw)
                ||Float.floatToIntBits(now.playerPitch)!=Float.floatToIntBits(before.playerPitch)){throw rejected();}
    }
    private static boolean text(String value){return value!=null&&!value.isEmpty()&&value.length()<=65536;}
    private static IllegalStateException rejected(){return new IllegalStateException("链场景镜头点选条件未知、身份变化或真实射线未命中；未重试");}
}
