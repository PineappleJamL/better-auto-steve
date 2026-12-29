package org.betterautosteve.client;

import org.betterautosteve.dev.DevFileBridge;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.io.IOException;

/** 只测试动作合同和参数门；端口没有库存、标记、保存或真实角色写接口。 */
public final class DevConfigurationCameraRotationActionTest {
    private static int checks;
    private DevConfigurationCameraRotationActionTest(){ }
    public static void main(String[] args)throws Exception {
        arguments("{\"yaw\":-180,\"pitch\":90}",true);arguments("{\"yaw\":180,\"pitch\":-90}",true);
        for(String invalid:new String[]{"{}","{\"yaw\":0}","{\"yaw\":0,\"pitch\":0,\"x\":1}","{\"yaw\":181,\"pitch\":0}",
                "{\"yaw\":0,\"pitch\":-91}","{\"yaw\":\"0\",\"pitch\":0}","{\"yaw\":null,\"pitch\":0}","{\"yaw\":1e300,\"pitch\":0}"}){arguments(invalid,false);}
        java.lang.reflect.Field actions=DevFileBridge.class.getDeclaredField("ACTIONS");actions.setAccessible(true);
        check(((java.util.Set<?>)actions.get(null)).contains("rotate_configuration_camera"),"开发桥注册有界旋转动作");
        hostBoundary();markerBoundary();
        for(String old:new String[]{"test-instance-6b522d50","test-instance-af5ace2a","test-instance-8ffd7066","test-instance-23b2ddfa","test-instance-6a686f9b","test-instance-f92aa89a",
                "test-instance-D3FEFDFA","test-instance-d3fefdfa-old","test-instance-12345678"}){
            Fake sealed=new Fake();sealed.instanceName=old;reject(sealed,0,0);check(sealed.writes==0,"旧或未知scope拒绝旋转："+old);
        }
        Fake good=new Fake();Map<String,Object> result=DevConfigurationCameraRotationAction.run(45,-30,good);
        check(good.writes==1&&good.yaw==45&&good.pitch==-30&&Boolean.TRUE.equals(result.get("rotated")),"仅明确配置镜头旋转得到确认");
        check(good.position[0]==1&&good.position[1]==4&&good.position[2]==2&&good.playerYaw==0&&good.playerPitch==0,"真实玩家位置和视角保持");
        check(Boolean.FALSE.equals(result.get("inventoryWriteAttempted"))&&!result.containsKey("inventoryChanged")
                &&Boolean.FALSE.equals(result.get("markerWriteAttempted"))&&Boolean.FALSE.equals(result.get("configurationSaveAttempted")),"只描述本动作未写库存/标记/保存，不伪称现场库存从未变化");
        for(int kind=0;kind<17;kind++){
            Fake bad=new Fake();bad.mode=kind;
            if(kind<8){bad.invalid=true;}
            reject(bad,0,0);
            check(kind>=8||bad.writes==0,"无效scope必须在旋转前拒绝 "+kind);
        }
        reject(new Fake(),Float.NaN,0);reject(new Fake(),0,Float.POSITIVE_INFINITY);reject(new Fake(),181,0);reject(new Fake(),0,-91);
        System.out.println("DevConfigurationCameraRotationActionTest: "+checks+" checks passed");
    }
    private static void markerBoundary()throws Exception {
        Path parent=Files.createTempDirectory(Paths.get("build"),"camera-marker-test-");
        Path instance=Files.createDirectory(parent.resolve("test-instance-d3fefdfa"));
        Map<String,String> markers=new LinkedHashMap<String,String>();
        markers.put(".gtnhwalking-test-instance","isolated-test-instance-v1\r\n");
        markers.put(".gtnhwalking-generic-storage-boundary","generic-storage-fixture-v1\nWalkingGenericStorage\n");
        markers.put(".gtnhwalking-generic-storage-world-attempted","generic-storage-world-attempted-v1\n");
        markers.put(".gtnhwalking-fluid-logistics-boundary","fluid-logistics-fixture-v1\nWalkingGenericStorage\n");
        markers.put(".gtnhwalking-fluid-logistics-fixture-attempted","fluid-logistics-fixture-attempted-v1\n");
        markers.put(".gtnhwalking-fluid-logistics-tree-attempted","fluid-logistics-tree-attempted-v1\n");
        for(Map.Entry<String,String> marker:markers.entrySet()){write(instance.resolve(marker.getKey()),marker.getValue());}
        Path world=Files.createDirectories(instance.resolve("saves/WalkingGenericStorage"));write(world.resolve("level.dat"),"fixture-world");
        Map<String,String> before=snapshot(instance);
        DevConfigurationCameraRotationAction.instance(instance);DevConfigurationCameraRotationAction.instance(instance);
        check(before.equals(snapshot(instance)),"已prepare的唯一af场景重复旋转前校验全只读，不恢复准备许可");
        for(Map.Entry<String,String> marker:markers.entrySet()){
            Path file=instance.resolve(marker.getKey());write(file,"wrong");rejectInstance(instance);
            Files.delete(file);
            if(!marker.getKey().equals(".gtnhwalking-fluid-logistics-tree-attempted")){rejectInstance(instance);}
            write(file,marker.getValue());
        }
        for(String name:new String[]{".gtnhwalking-gt-steam-boundary",".gtnhwalking-unknown","native-start-attempted.json"}){
            Path forbidden=instance.resolve(name);write(forbidden,"old");rejectInstance(instance);Files.delete(forbidden);
        }
        Path wal=world.resolve("data/gtnhwalking/task-runtime.json");Files.createDirectories(wal.getParent());write(wal,"old");
        rejectInstance(instance);Files.delete(wal);
        for(String old:new String[]{"test-instance-6b522d50","test-instance-af5ace2a","test-instance-8ffd7066","test-instance-23b2ddfa","test-instance-6a686f9b","test-instance-f92aa89a",
                "test-instance-D3FEFDFA","test-instance-d3fefdfa-old","test-instance-12345678"}){
            Path sealed=instance.resolveSibling(old);Files.move(instance,sealed);rejectInstance(sealed);Files.move(sealed,instance);
        }
    }
    private static void rejectInstance(Path instance)throws Exception {
        Map<String,String> before=snapshot(instance);
        try{DevConfigurationCameraRotationAction.instance(instance);throw new AssertionError("旧场景、缺失边界或WAL必须拒绝");}
        catch(IOException expected){checks++;}
        check(before.equals(snapshot(instance)),"拒绝旋转许可也不改marker、attempt、世界或WAL");
    }
    private static void write(Path file,String value)throws IOException{Files.write(file,value.getBytes(StandardCharsets.UTF_8));}
    private static Map<String,String> snapshot(Path instance)throws Exception {
        Map<String,String> result=new java.util.TreeMap<String,String>();
        try(java.util.stream.Stream<Path> paths=Files.walk(instance)){
            for(java.util.Iterator<Path> iterator=paths.iterator();iterator.hasNext();){Path file=iterator.next();if(Files.isRegularFile(file)){
                result.put(instance.relativize(file).toString(),java.util.Arrays.toString(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file))));
            }}
        }return result;
    }
    @SuppressWarnings("unchecked")
    private static void hostBoundary(){
        DevConfigurationCameraRotationAction.known(false,null);checks++;
        for(int kind=0;kind<11;kind++){
            Map<String,Object> runtime=new LinkedHashMap<String,Object>();runtime.put("phase","PAUSED");runtime.put("receiptCount",0);runtime.put("workbenchReceiptCount",0);
            Map<String,Object> host=new LinkedHashMap<String,Object>();host.put("hostState","READY");host.put("configurationToken","token");
            host.put("configurationReady",true);host.put("savedTaskPresent",false);host.put("configuredStartPending",false);host.put("runtime",runtime);
            DevConfigurationCameraRotationAction.requireHost(host,"token");checks++;
            switch(kind){
                case 0:host.put("hostState","PREPARING");break;case 1:host.put("configurationToken","old");break;
                case 2:host.put("configurationReady",false);break;case 3:host.put("savedTaskPresent",true);break;
                case 4:host.put("configuredStartPending",true);break;case 5:runtime.put("phase","READY");break;
                case 6:runtime.put("taskId","task");break;case 7:runtime.put("pendingActionId","pending");break;
                case 8:runtime.put("receiptCount",1);break;case 9:runtime.put("workbenchReceiptCount",1);break;
                case 10:host.remove("runtime");break;default:throw new AssertionError();
            }
            try{DevConfigurationCameraRotationAction.requireHost(host,"token");throw new AssertionError("Host边界必须拒绝 "+kind);}
            catch(IllegalStateException expected){checks++;}
        }
        for(int kind=0;kind<2;kind++){
            try{DevConfigurationCameraRotationAction.known(kind==0,kind==1?new Object():null);throw new AssertionError("未知开发搬运不得改变镜头");}
            catch(IllegalStateException expected){checks++;}
        }
    }
    private static void arguments(String json,boolean allowed)throws Exception {
        Constructor<DevFileBridge.Request> constructor=DevFileBridge.Request.class.getDeclaredConstructor(String.class,String.class,JsonObject.class);constructor.setAccessible(true);
        DevFileBridge.Request request=constructor.newInstance("camera-rotation","rotate_configuration_camera",JsonParser.parseString(json).getAsJsonObject());
        Method method=DevActions.class.getDeclaredMethod("validateArguments",DevFileBridge.Request.class);method.setAccessible(true);
        try{method.invoke(null,request);if(!allowed){throw new AssertionError("参数必须拒绝："+json);}}
        catch(InvocationTargetException error){if(allowed||!(error.getCause() instanceof IllegalArgumentException)){throw error;}}
        checks++;
    }
    private static void reject(Fake fake,float yaw,float pitch)throws Exception {
        try{DevConfigurationCameraRotationAction.run(yaw,pitch,fake);throw new AssertionError("无效边界或晚变不能确认成功 "+fake.mode);}
        catch(IllegalStateException|IllegalArgumentException expected){checks++;}
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private static final class Fake implements DevConfigurationCameraRotationAction.Ports {
        final Object world=new Object(),player=new Object(),server=new Object(),camera=new Object(),lease=new Object();
        final double[] position={1,4,2};int mode,writes,contexts;boolean invalid;float yaw,pitch,playerYaw,playerPitch;
        String instanceName="test-instance-d3fefdfa";
        public DevFurnaceConfigurationUiAction.Context context(){
            contexts++;boolean broken=invalid||writes>0&&mode>=8;
            return new DevFurnaceConfigurationUiAction.Context(world,player,server,broken&&mode==10?new Object():camera,broken&&mode==11?new Object():lease,
                    broken&&mode==0?"test-instance-e9384149":instanceName,broken&&mode==1?"WalkingFurnaceChain":"WalkingGenericStorage",
                    "world",broken&&mode==9?"changed":"episode",broken&&mode==8?"changed":"token","snapshot",broken&&mode==2?1:0,
                    broken&&mode==12?2:1,null,!(broken&&mode==3),broken&&mode==4?Float.NaN:playerYaw,playerPitch);
        }
        public double[] playerPosition(Object expected){
            if(expected!=player){throw new AssertionError("错误玩家");}
            if(invalid&&mode==5){return new double[]{Double.NaN,4,2};}
            if(invalid&&mode==6){return null;}
            if(invalid&&mode==7){return new double[]{1,2};}
            return position.clone();
        }
        public float[] cameraRotation(Object expected){return mode==15&&writes>0?new float[]{yaw+1,pitch}:new float[]{yaw,pitch};}
        public void rotateCamera(Object expected,float nextYaw,float nextPitch){
            if(expected!=camera){throw new AssertionError("不能写其他实体");}writes++;yaw=nextYaw;pitch=nextPitch;
            if(mode==13){position[0]++;}if(mode==14){playerYaw++;}
            if(mode==16){throw new IllegalStateException("镜头已写yaw但后续未确认");}
        }
    }
}
