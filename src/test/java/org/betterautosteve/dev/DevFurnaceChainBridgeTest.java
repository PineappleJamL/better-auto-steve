package org.betterautosteve.dev;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;

/** 只在独占临时目录验证派发前落盘，不启动或调用游戏。 */
public final class DevFurnaceChainBridgeTest {
    private static int checks;
    private DevFurnaceChainBridgeTest() {}
    public static void main(String[] args)throws Exception {
        Path root=Files.createTempDirectory(Paths.get("build"),"chain-tree-bridge-");
        Path instance=Files.createDirectory(root.resolve("test-instance-e9384149"));
        write(instance.resolve(".gtnhwalking-test-instance"),"isolated-test-instance-v1\n");
        write(instance.resolve(".gtnhwalking-furnace-chain-boundary"),"furnace-chain-native-tree-v1\nWalkingFurnaceChain\n");
        Files.createDirectories(instance.resolve("saves/WalkingFurnaceChain"));
        write(instance.resolve("saves/WalkingFurnaceChain/level.dat"),"saved");
        Path directory=Files.createDirectory(instance.resolve("dev-bridge"));
        try(DevFileBridge bridge=new DevFileBridge(directory)){
            send(directory,"bad-args",1,"{\"x\":1}");
            check(!response(directory,"bad-args").get("ok").getAsBoolean()&&bridge.poll()==null,"额外参数不派发");
            check(!Files.exists(instance.resolve(".gtnhwalking-furnace-chain-tree-attempted-1")),"参数错不消耗第一尝试");
            send(directory,"first",1,"{}");
            DevFileBridge.Request first=await(bridge,directory,"first");
            check("save_furnace_chain_recipe_1".equals(first.action),"第一阶段固定动作派发");
            check(Files.isRegularFile(instance.resolve(".gtnhwalking-furnace-chain-tree-attempted-1")),"派发前第一标记已落盘");
            bridge.complete(first,Collections.<String,Object>emptyMap());response(directory,"first");
            send(directory,"first-again",1,"{}");
            check(!response(directory,"first-again").get("ok").getAsBoolean()&&bridge.poll()==null,"第一阶段不重复派发");
            send(directory,"second",2,"{}");DevFileBridge.Request second=await(bridge,directory,"second");
            check(Files.isRegularFile(instance.resolve(".gtnhwalking-furnace-chain-tree-attempted-2")),"第二标记独立先落盘");
            bridge.fail(second,"TEST_UNKNOWN","原生结果未知");response(directory,"second");
            send(directory,"second-again",2,"{}");
            check(!response(directory,"second-again").get("ok").getAsBoolean()&&bridge.poll()==null,"结果未知不重派第二阶段");
            write(directory.resolve("request.json"),"{\"id\":\"merge\",\"action\":\"merge_furnace_chain_groups\",\"args\":{}}");
            DevFileBridge.Request merge=await(bridge,directory,"merge");
            check(Files.isRegularFile(instance.resolve(".gtnhwalking-furnace-chain-tree-merged")),"合组派发前也先持久标记");
            bridge.complete(merge,Collections.<String,Object>emptyMap());response(directory,"merge");
            write(directory.resolve("request.json"),"{\"id\":\"merge-again\",\"action\":\"merge_furnace_chain_groups\",\"args\":{}}");
            check(!response(directory,"merge-again").get("ok").getAsBoolean()&&bridge.poll()==null,"合组不重复派发");
            write(directory.resolve("request.json"),"{\"id\":\"search\",\"action\":\"nei_search\",\"args\":{\"query\":\"cooked chicken\"}}");
            DevFileBridge.Request search=await(bridge,directory,"search");
            check("cooked chicken".equals(search.args.get("query").getAsString()),"NEI搜索保留原字符串");
            bridge.complete(search,Collections.<String,Object>emptyMap());response(directory,"search");
            write(directory.resolve("request.json"),"{\"id\":\"recipe\",\"action\":\"nei_open_furnace_recipe\",\"args\":{\"registryName\":\"minecraft:cooked_chicken\"}}");
            DevFileBridge.Request recipe=await(bridge,directory,"recipe");
            check("minecraft:cooked_chicken".equals(recipe.args.get("registryName").getAsString()),"仅固定炉导航动作递交registryName");
            bridge.complete(recipe,Collections.<String,Object>emptyMap());response(directory,"recipe");
        }
        try(DevFileBridge restarted=new DevFileBridge(directory)){
            send(directory,"restart-first",1,"{}");
            check(!response(directory,"restart-first").get("ok").getAsBoolean()&&restarted.poll()==null,"重启不重新发第一阶段");
        }
        System.out.println("DevFurnaceChainBridgeTest: "+checks+" checks passed");
    }
    private static DevFileBridge.Request await(DevFileBridge bridge,Path directory,String id)throws Exception {
        long end=System.nanoTime()+3000000000L;
        while(System.nanoTime()<end){
            DevFileBridge.Request request=bridge.poll();if(request!=null){return request;}
            Path response=directory.resolve("response.json");
            if(Files.isRegularFile(response)){
                JsonObject data=JsonParser.parseString(new String(Files.readAllBytes(response),StandardCharsets.UTF_8)).getAsJsonObject();
                if(id.equals(data.get("id").getAsString())){throw new AssertionError("预期派发却返回："+data);}
            }
            Thread.sleep(10);
        }throw new AssertionError("没有派发"+id);
    }
    private static void send(Path directory,String id,int ordinal,String args)throws Exception {
        write(directory.resolve("request.json"),"{\"id\":\""+id+"\",\"action\":\"save_furnace_chain_recipe_"+ordinal+"\",\"args\":"+args+"}");
    }
    private static JsonObject response(Path directory,String id)throws Exception {
        long end=System.nanoTime()+3000000000L;
        while(System.nanoTime()<end){
            Path path=directory.resolve("response.json");
            if(Files.isRegularFile(path)){
                JsonObject data=JsonParser.parseString(new String(Files.readAllBytes(path),StandardCharsets.UTF_8)).getAsJsonObject();
                if(id.equals(data.get("id").getAsString())){return data;}
            }Thread.sleep(10);
        }throw new AssertionError("没有响应"+id);
    }
    private static void write(Path path,String value)throws Exception {Files.write(path,value.getBytes(StandardCharsets.UTF_8));}
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
}
