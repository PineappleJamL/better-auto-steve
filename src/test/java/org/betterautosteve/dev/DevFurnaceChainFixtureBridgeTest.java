package org.betterautosteve.dev;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** 独占临时文件验证初始预置先claim后派发，不访问真实游戏。 */
public final class DevFurnaceChainFixtureBridgeTest {
    private static int checks;
    private DevFurnaceChainFixtureBridgeTest() {}
    public static void main(String[] args)throws Exception {
        Path root=Files.createTempDirectory(Paths.get("build"),"chain-fixture-transport-");
        Path instance=Files.createDirectory(root.resolve("test-instance-e9384149"));
        write(instance.resolve(".gtnhwalking-test-instance"),"isolated-test-instance-v1\n");
        write(instance.resolve(".gtnhwalking-furnace-chain-boundary"),"furnace-chain-native-tree-v1\nWalkingFurnaceChain\n");
        for(int index=1;index<=2;index++){write(instance.resolve(".gtnhwalking-furnace-chain-tree-attempted-"+index),"furnace-chain-native-tree-attempted-v1\n"+index+"\n");}
        write(instance.resolve(".gtnhwalking-furnace-chain-tree-merged"),"furnace-chain-native-tree-merged-v1\n");
        Files.createDirectories(instance.resolve("saves/WalkingFurnaceChain"));write(instance.resolve("saves/WalkingFurnaceChain/level.dat"),"saved");
        Path directory=Files.createDirectory(instance.resolve("dev-bridge"));
        Path attempt=instance.resolve(".gtnhwalking-furnace-chain-fixture-attempted");
        try(DevFileBridge bridge=new DevFileBridge(directory)){
            send(directory,"bad-args","{\"count\":2}");
            check(!response(directory,"bad-args").get("ok").getAsBoolean()&&bridge.poll()==null,"参数不能改变材料数");
            check(!Files.exists(attempt),"无效参数不消耗初始预置");
            send(directory,"first","{}");DevFileBridge.Request request=null;long end=System.nanoTime()+3000000000L;
            while(request==null&&System.nanoTime()<end){request=bridge.poll();Thread.sleep(10);}
            check(request!=null&&"prepare_furnace_chain_fixture".equals(request.action),"固定预置动作派发");
            check(Files.isRegularFile(attempt),"派发前一次性事实已落盘");
            byte[] original=Files.readAllBytes(attempt);bridge.fail(request,"TEST_UNKNOWN","未知部分结果");response(directory,"first");
            send(directory,"again","{}");
            check(!response(directory,"again").get("ok").getAsBoolean()&&bridge.poll()==null,"未知部分失败不得重发");
            check(java.util.Arrays.equals(original,Files.readAllBytes(attempt)),"保留原尝试不覆盖");
        }
        try(DevFileBridge restarted=new DevFileBridge(directory)){
            send(directory,"restart","{}");check(!response(directory,"restart").get("ok").getAsBoolean()&&restarted.poll()==null,"重启不能补料");
        }
        System.out.println("DevFurnaceChainFixtureBridgeTest: "+checks+" checks passed");
    }
    private static void send(Path directory,String id,String args)throws Exception {
        write(directory.resolve("request.json"),"{\"id\":\""+id+"\",\"action\":\"prepare_furnace_chain_fixture\",\"args\":"+args+"}");
    }
    private static JsonObject response(Path directory,String id)throws Exception {
        long end=System.nanoTime()+3000000000L;
        while(System.nanoTime()<end){Path path=directory.resolve("response.json");if(Files.isRegularFile(path)){
            JsonObject value=JsonParser.parseString(new String(Files.readAllBytes(path),StandardCharsets.UTF_8)).getAsJsonObject();
            if(id.equals(value.get("id").getAsString())){return value;}
        }Thread.sleep(10);}throw new AssertionError("没有匹配响应："+id);
    }
    private static void write(Path path,String value)throws Exception {Files.write(path,value.getBytes(StandardCharsets.UTF_8));}
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
}
