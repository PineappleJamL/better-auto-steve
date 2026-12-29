package org.betterautosteve.dev;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;

/** 独占临时目录核固定点选派发；不读取游戏现场，不取得新的准备许可。 */
public final class DevFurnaceConfigurationBridgeTest {
    private static int checks;
    private DevFurnaceConfigurationBridgeTest() {}
    public static void main(String[] args)throws Exception {
        Path parent=Files.createTempDirectory(Paths.get("build"),"furnace-ui-transport-");
        Path root=Files.createDirectory(parent.resolve("test-instance-4580fd3b"));
        write(root.resolve(".gtnhwalking-test-instance"),"isolated-test-instance-v1");
        write(root.resolve(".gtnhwalking-furnace-tree-boundary"),"furnace-native-recipe-tree-v1\nWalkingFurnace\n");
        write(root.resolve(".gtnhwalking-furnace-tree-attempted"),"furnace-native-recipe-tree-attempted-v1\n");
        write(root.resolve(".gtnhwalking-furnace-material-boundary"),"furnace-material-fixture-v1\nWalkingFurnace\nminecraft:beef=1\nminecraft:coal=1\n");
        write(root.resolve(".gtnhwalking-furnace-material-attempted"),"furnace-material-attempted-v1\n");
        Files.createDirectories(root.resolve("saves/WalkingFurnace"));write(root.resolve("saves/WalkingFurnace/level.dat"),"new");
        Path directory=Files.createDirectory(root.resolve("dev-bridge"));
        byte[] attempted=Files.readAllBytes(root.resolve(".gtnhwalking-furnace-material-attempted"));
        try(DevFileBridge bridge=new DevFileBridge(directory)){
            for(String action:new String[]{"aim_furnace_configuration_chest","aim_furnace_configuration_furnace"}){
                write(directory.resolve("request.json"),"{\"id\":\"valid\",\"action\":\""+action+"\",\"args\":{}}");
                DevFileBridge.Request request=null;long deadline=System.nanoTime()+3000000000L;
                while(request==null&&System.nanoTime()<deadline){request=bridge.poll();Thread.sleep(10);}
                check(request!=null&&action.equals(request.action),"合法固定点选须通过既有文件边界后派发");
                bridge.complete(request,Collections.<String,Object>emptyMap());response(directory,"valid");
                write(directory.resolve("request.json"),"{\"id\":\"args\",\"action\":\""+action+"\",\"args\":{\"x\":25}}");
                check(!response(directory,"args").get("ok").getAsBoolean()&&bridge.poll()==null,"拒绝任意物理坐标参数");
            }
            check(Arrays.equals(attempted,Files.readAllBytes(root.resolve(".gtnhwalking-furnace-material-attempted"))),"点选不得改变准备尝试字节");
            Path wal=root.resolve("saves/WalkingFurnace/data/gtnhwalking/task-runtime.json");Files.createDirectories(wal.getParent());write(wal,"unknown");
            write(directory.resolve("request.json"),"{\"id\":\"wal\",\"action\":\"aim_furnace_configuration_furnace\",\"args\":{}}");
            check(!response(directory,"wal").get("ok").getAsBoolean()&&bridge.poll()==null,"存在WAL拒绝点选工具");
        }
        System.out.println("DevFurnaceConfigurationBridgeTest: "+checks+" checks passed");
    }
    private static JsonObject response(Path directory,String id)throws Exception {
        long deadline=System.nanoTime()+3000000000L;
        while(System.nanoTime()<deadline){
            Path path=directory.resolve("response.json");
            if(Files.isRegularFile(path)){JsonObject value=JsonParser.parseString(new String(Files.readAllBytes(path),StandardCharsets.UTF_8)).getAsJsonObject();if(id.equals(value.get("id").getAsString())){return value;}}
            Thread.sleep(10);
        }
        throw new AssertionError("文件桥未返回 "+id);
    }
    private static void write(Path path,String value)throws Exception {Files.write(path,value.getBytes(StandardCharsets.UTF_8));}
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
}
