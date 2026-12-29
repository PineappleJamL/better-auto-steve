package org.betterautosteve.dev;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Collections;

public final class DevGenericStorageRecipeBridgeTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Path root=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/generic-live-fixture-author")),"recipe-bridge-").toRealPath();
        Path instance=Files.createDirectories(root.resolve("test-instance-abcdef12"));
        write(instance.resolve(".gtnhwalking-test-instance"),"isolated-test-instance-v1\n");
        write(instance.resolve(".gtnhwalking-generic-storage-boundary"),"generic-storage-fixture-v1\nWalkingGenericStorage\n");
        write(instance.resolve(".gtnhwalking-generic-storage-world-attempted"),"generic-storage-world-attempted-v1\n");
        Path world=Files.createDirectories(instance.resolve("saves/WalkingGenericStorage"));write(world.resolve("level.dat"),"new");
        Path directory=Files.createDirectories(instance.resolve("dev-bridge")),attempt=instance.resolve(".gtnhwalking-generic-storage-tree-attempted");
        try(DevFileBridge bridge=new DevFileBridge(directory)){
            send(directory,"first","save_generic_storage_recipe_tree",false);
            DevFileBridge.Request request=awaitRequest(bridge,directory,"first");
            check("save_generic_storage_recipe_tree".equals(request.action),"新正式动作进入客户端，非旧场景替代授权");
            check(Files.exists(attempt)&&new String(Files.readAllBytes(attempt),StandardCharsets.UTF_8).equals("generic-storage-tree-attempted-v1\n"),"客户端接收前已精确持久TREE尝试");
            bridge.complete(request,Collections.<String,Object>singletonMap("nativeSaved",true));awaitResponse(directory,"first");
            byte[] original=Files.readAllBytes(attempt);
            send(directory,"repeat","save_generic_storage_recipe_tree",false);JsonObject rejected=awaitResponse(directory,"repeat");
            check(!rejected.get("ok").getAsBoolean()&&"GENERIC_STORAGE_TREE_REJECTED".equals(rejected.getAsJsonObject("error").get("code").getAsString()),"重复保存拒绝");
            check(bridge.poll()==null&&java.util.Arrays.equals(original,Files.readAllBytes(attempt)),"重复不排队、不改变持久尝试");
            send(directory,"old","save_current_recipe_tree",false);rejected=awaitResponse(directory,"old");
            check("NATIVE_TREE_REJECTED".equals(rejected.getAsJsonObject("error").get("code").getAsString()),"旧save_current原边界未放开");
            send(directory,"args","save_generic_storage_recipe_tree",true);rejected=awaitResponse(directory,"args");
            check("INVALID_REQUEST".equals(rejected.getAsJsonObject("error").get("code").getAsString()),"新动作不接受任意参数");
        }
        DevGenericStorageFixtureBoundary.claim(instance);
        check(Files.exists(instance.resolve(".gtnhwalking-generic-storage-fixture-attempted")),"同场景TREE尝试不阻止后续一次设施claim");
        System.out.println("DevGenericStorageRecipeBridgeTest: "+checks+" checks");
    }
    private static void send(Path directory,String id,String action,boolean args)throws Exception {
        Path temp=directory.resolve("request-test.tmp");write(temp,"{\"id\":\""+id+"\",\"action\":\""+action+"\",\"args\":"+(args?"{\"unsafe\":true}":"{}")+"}");
        Files.move(temp,directory.resolve("request.json"),StandardCopyOption.REPLACE_EXISTING);
    }
    private static DevFileBridge.Request awaitRequest(DevFileBridge bridge,Path directory,String id)throws Exception {
        long until=System.nanoTime()+3000000000L;
        do{DevFileBridge.Request request=bridge.poll();if(request!=null){return request;}
            if(Files.isRegularFile(directory.resolve("response.json"))){JsonObject response=JsonParser.parseString(new String(Files.readAllBytes(directory.resolve("response.json")),StandardCharsets.UTF_8)).getAsJsonObject();if(id.equals(response.get("id").getAsString())){throw new AssertionError("新场景正式选树动作被拒绝："+response);}}
            Thread.sleep(10);
        }while(System.nanoTime()<until);throw new AssertionError("新动作未排队");
    }
    private static JsonObject awaitResponse(Path directory,String id)throws Exception {
        long until=System.nanoTime()+3000000000L;
        do{if(Files.isRegularFile(directory.resolve("response.json"))){JsonObject result=JsonParser.parseString(new String(Files.readAllBytes(directory.resolve("response.json")),StandardCharsets.UTF_8)).getAsJsonObject();if(id.equals(result.get("id").getAsString())){return result;}}
            Thread.sleep(10);
        }while(System.nanoTime()<until);throw new AssertionError("响应超时："+id);
    }
    private static void write(Path path,String value)throws Exception{Files.write(path,value.getBytes(StandardCharsets.UTF_8));}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
