package org.betterautosteve.client;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.betterautosteve.dev.DevFluidLogisticsFixtureBoundary;
import java.io.IOException;
import java.nio.file.Path;

/** 仅旋转当前独占配置镜头的有界开发动作；不选点、保存、搬运或改真实角色。 */
final class DevConfigurationCameraRotationAction {
    interface Ports {
        DevFurnaceConfigurationUiAction.Context context()throws Exception;
        double[] playerPosition(Object expectedPlayer)throws Exception;
        float[] cameraRotation(Object expectedCamera)throws Exception;
        void rotateCamera(Object expectedCamera,float yaw,float pitch)throws Exception;
    }
    private DevConfigurationCameraRotationAction(){ }
    static Map<String,Object> run(float yaw,float pitch,Ports ports)throws Exception {
        angles(yaw,pitch);if(ports==null){throw rejected();}
        DevFurnaceConfigurationUiAction.Context before=ports.context();require(before);
        double[] position=position(ports.playerPosition(before.player));same(before,ports.context());
        ports.rotateCamera(before.camera,yaw,pitch);same(before,ports.context());
        float[] rotation=ports.cameraRotation(before.camera);same(before,ports.context());
        double[] after=position(ports.playerPosition(before.player));same(before,ports.context());
        if(rotation==null||rotation.length!=2||Float.floatToIntBits(rotation[0])!=Float.floatToIntBits(yaw)
                ||Float.floatToIntBits(rotation[1])!=Float.floatToIntBits(pitch)||!Arrays.equals(position,after)){throw rejected();}
        Map<String,Object> result=new LinkedHashMap<String,Object>();
        result.put("rotated",true);result.put("cameraYaw",yaw);result.put("cameraPitch",pitch);
        result.put("playerUnchanged",true);result.put("markerWriteAttempted",false);result.put("configurationSaveAttempted",false);
        result.put("inventoryWriteAttempted",false);result.put("testOnly",true);
        return Collections.unmodifiableMap(result);
    }
    static float[] arguments(JsonObject args){
        if(args==null||args.size()!=2||!args.has("yaw")||!args.has("pitch")){throw new IllegalArgumentException("镜头旋转只接受yaw与pitch");}
        double yaw=number(args.get("yaw")),pitch=number(args.get("pitch"));angles(yaw,pitch);
        return new float[]{(float)yaw,(float)pitch};
    }
    static void known(boolean needsRescan,Object held){if(needsRescan||held!=null){throw rejected();}}
    static void instance(Path instance)throws IOException {
        // 只复核已准备的唯一流体现场，不恢复prepare许可、不读取或重建端点缓存。
        DevFluidLogisticsFixtureBoundary.validateAim(instance);
    }
    static void requireHost(Map<String,Object> host,String token){
        Object value=host==null?null:host.get("runtime");Map<?,?> runtime=value instanceof Map<?,?>?(Map<?,?>)value:Collections.emptyMap();
        if(host==null||!"READY".equals(host.get("hostState"))||!text(token)||!token.equals(host.get("configurationToken"))
                ||!Boolean.TRUE.equals(host.get("configurationReady"))||!Boolean.FALSE.equals(host.get("savedTaskPresent"))
                ||!Boolean.FALSE.equals(host.get("configuredStartPending"))||!"PAUSED".equals(runtime.get("phase"))
                ||runtime.get("taskId")!=null||runtime.get("pendingActionId")!=null
                ||!Integer.valueOf(0).equals(runtime.get("receiptCount"))||!Integer.valueOf(0).equals(runtime.get("workbenchReceiptCount"))){throw rejected();}
    }
    private static double number(JsonElement value){
        if(value==null||!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isNumber()){throw new IllegalArgumentException("镜头角度须为有限数值");}
        return value.getAsDouble();
    }
    private static void angles(double yaw,double pitch){
        if(!Double.isFinite(yaw)||!Double.isFinite(pitch)||yaw< -180||yaw>180||pitch< -90||pitch>90){throw new IllegalArgumentException("yaw须在[-180,180]，pitch须在[-90,90]");}
    }
    private static double[] position(double[] value){
        if(value==null||value.length!=3){throw rejected();}double[] copy=value.clone();
        for(double coordinate:copy){if(!Double.isFinite(coordinate)){throw rejected();}}return copy;
    }
    private static void require(DevFurnaceConfigurationUiAction.Context value){
        if(value==null||!value.ready||value.world==null||value.player==null||value.server==null||value.camera==null||value.lease==null
                ||value.camera==value.player||!DevFluidLogisticsFixtureBoundary.freshInstanceName(value.instanceName)||!"WalkingGenericStorage".equals(value.worldName)
                ||value.dimension!=0||value.revision<0||!text(value.worldKey)||!text(value.episode)||!text(value.token)||!text(value.snapshotId)
                ||!Float.isFinite(value.playerYaw)||!Float.isFinite(value.playerPitch)){throw rejected();}
    }
    private static void same(DevFurnaceConfigurationUiAction.Context before,DevFurnaceConfigurationUiAction.Context now){
        require(now);
        if(now.world!=before.world||now.player!=before.player||now.server!=before.server||now.camera!=before.camera||now.lease!=before.lease
                ||!now.worldKey.equals(before.worldKey)||!now.episode.equals(before.episode)||!now.token.equals(before.token)
                ||!now.snapshotId.equals(before.snapshotId)||now.revision!=before.revision
                ||Float.floatToIntBits(now.playerYaw)!=Float.floatToIntBits(before.playerYaw)
                ||Float.floatToIntBits(now.playerPitch)!=Float.floatToIntBits(before.playerPitch)){throw rejected();}
    }
    private static boolean text(String value){return value!=null&&!value.isEmpty()&&value.length()<=65536;}
    private static IllegalStateException rejected(){return new IllegalStateException("当前隔离配置镜头、空闲或玩家不变条件未确认；可能已部分旋转，未自动重试");}
}
