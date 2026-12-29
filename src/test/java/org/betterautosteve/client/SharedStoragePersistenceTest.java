package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 只使用临时纯配置文件；不读取游戏现场或任务WAL。 */
public final class SharedStoragePersistenceTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String OTHER_PLAYER="00000000-0000-0000-0000-000000000002";
    private static int checks;
    private SharedStoragePersistenceTest() {}

    public static void main(String[] args)throws Exception {
        Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/shared-storage-persistence-agent/files")),"case-");
        ExecutionPlan original=plan("old-snapshot",1);
        FurnaceSelection originalChoice=FurnaceSelection.fromCapturedPlan(original);
        StationBindings empty=StationBindings.empty(original,"world","old-episode",PLAYER,0);
        StationBindings legacy=empty.replaceSlots(0,Role.SOURCE,marker(1),Collections.singletonList(3));
        StationBindings pooled=legacy.addStorageContainer(marker(1));
        check(pooled.sharedStorage&&pooled.storageContainers.size()==1&&pooled.bindings.isEmpty(),
                "只有显式选整箱才清除旧SOURCE并切换共享模式");
        check(!legacy.sharedStorage&&legacy.storageContainers.isEmpty()&&legacy.bindings.get(0).endpoint.slot==3,
                "原编辑值不可变，旧槽授权不扩到整箱");
        StationBindings ready=pooled.replaceSlots(0,Role.DEPOSIT,marker(1),Collections.singletonList(26))
                .putFurnace(originalChoice,station(2));
        check(ready.sharedStorage&&ready.storageContainers.size()==1&&ready.bindings.size()==1,
                "复制去向及putFurnace保留共享池并保留明确去向");
        check(ready.executionConfiguration().bindingsFor(0,Role.SOURCE).size()==27,
                "恢复前只生成完整单箱待扫范围，不固定某一种材料所在槽");
        check(ready.addStorageContainer(marker(1))==ready,"重复显式选同容器不增加重复授权或修订");
        reject(()->ready.replaceSlots(0,Role.SOURCE,marker(3),Collections.singletonList(0)));
        reject(()->ready.addStorageContainer(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,1,3,4,2,0)));
        reject(()->ready.addStorageContainer(marker(2)));

        Path saved=StationBindings.write(directory,ready);
        byte[] savedBytes=Files.readAllBytes(saved);
        JsonObject json=JsonParser.parseString(new String(savedBytes,StandardCharsets.UTF_8)).getAsJsonObject();
        check(json.get("baseSchema").getAsInt()==3&&json.getAsJsonArray("storageContainers").size()==1,
                "共享池明确保存schema3，不伪装成旧槽模式");
        JsonObject container=json.getAsJsonArray("storageContainers").get(0).getAsJsonObject();
        check(container.entrySet().size()==5&&!container.has("slot")&&!container.has("side")&&!container.has("item"),
                "持久化容器身份不保存来源槽、面或库存事实");
        ExecutionPlan current=plan("new-snapshot",1);
        FurnaceSelection currentChoice=FurnaceSelection.fromCapturedPlan(current);
        StationBindings restored=read(saved,current,currentChoice,"new-episode");
        check(restored.sharedStorage&&restored.storageContainers.size()==1&&restored.plan==current
                &&restored.episode.equals("new-episode")&&restored.revision==ready.revision,
                "等价新snapshot和新episode恢复只绑定当前计划和代次");
        check(restored.furnaceChoices().get(0)==currentChoice&&restored.storageContainers.get(0).x==1
                &&restored.storageContainers.get(0).slot==0&&restored.storageContainers.get(0).side==-1,
                "当次炉选择与容器身份锚点精确保持");
        check(restored.executionConfiguration().bindingsFor(0,Role.SOURCE).size()==27,
                "恢复共享容器池仍待Runtime全槽新读，不恢复物品观察");
        StationBindings.Latest latest=StationBindings.readLatest(directory,current,"world","next-episode",PLAYER,0,
                Collections.<WorkbenchSelection>emptyList(),Collections.singletonList(currentChoice));
        check(latest.name.startsWith("station-latest-")&&latest.bindings.sharedStorage
                &&latest.bindings.episode.equals("next-episode"),"最近有效配置保留共享模式且绑定当前代次");
        rejectRead(()->StationBindings.read(saved,current,"world","new",PLAYER,0,Collections.<WorkbenchSelection>emptyList()));
        rejectRead(()->StationBindings.read(saved,current,"other","new",PLAYER,0,
                Collections.<WorkbenchSelection>emptyList(),Collections.singletonList(currentChoice)));
        rejectRead(()->StationBindings.read(saved,current,"world","new",OTHER_PLAYER,0,
                Collections.<WorkbenchSelection>emptyList(),Collections.singletonList(currentChoice)));
        rejectRead(()->StationBindings.read(saved,current,"world","new",PLAYER,1,
                Collections.<WorkbenchSelection>emptyList(),Collections.singletonList(currentChoice)));
        ExecutionPlan changedTarget=plan("different",2);
        check(read(saved,changedTarget,FurnaceSelection.fromCapturedPlan(changedTarget),"new").plan==changedTarget,"新目标保留共享来源");

        StationBindings removed=ready.removeStorageContainer(marker(1));
        check(removed.sharedStorage&&removed.storageContainers.isEmpty()&&removed.bindings.size()==1,
                "删除最后容器保留共享空模式和原去向，不复活旧SOURCE");
        reject(removed::executionConfiguration);
        Path removedFile=StationBindings.write(directory,removed);
        StationBindings removedAgain=read(removedFile,current,currentChoice,"new");
        check(removedAgain.sharedStorage&&removedAgain.storageContainers.isEmpty()
                &&((Number)removedAgain.toData().get("baseSchema")).intValue()==3,"共享空池持久化仍schema3");
        reject(removedAgain::executionConfiguration);
        reject(()->removedAgain.replaceSlots(0,Role.SOURCE,marker(1),Collections.singletonList(3)));
        check(ready.clear().sharedStorage&&ready.clear().storageContainers.isEmpty()&&ready.clear().bindings.isEmpty()
                &&ready.clear().furnaces.isEmpty(),"清空保留池模式且移除全部授权与站点");
        check(!legacy.clear().sharedStorage,"清空旧配置保持旧模式，不自动升级");

        StationBindings oldReady=legacy.replaceSlots(0,Role.DEPOSIT,marker(1),Collections.singletonList(26))
                .putFurnace(originalChoice,station(2));
        StationBindings oldRestored=read(StationBindings.write(directory,oldReady),current,currentChoice,"new");
        check(!oldRestored.sharedStorage&&oldRestored.storageContainers.isEmpty()
                &&oldRestored.executionConfiguration().bindingsFor(0,Role.SOURCE).size()==1
                &&oldRestored.executionConfiguration().bindingsFor(0,Role.SOURCE).get(0).slot==3,
                "schema2恢复仍仅旧slot3，不擅自扩大来源权限");
        Path oldSingle=StationBindings.write(directory,legacy);
        StationBindings oldSingleRestored=StationBindings.read(oldSingle,current,"world","new",PLAYER,0,
                Collections.<WorkbenchSelection>emptyList());
        check(!oldSingleRestored.sharedStorage&&oldSingleRestored.bindings.get(0).endpoint.slot==3
                &&((Number)oldSingleRestored.toData().get("baseSchema")).intValue()==1,"schema1旧槽配置按原语义恢复");

        malformed(directory,json,current,currentChoice,legacy);
        immutable(ready);
        check(Arrays.equals(savedBytes,Files.readAllBytes(saved)),"恢复与所有拒绝路径均不改写原保存文件");
        System.out.println("SharedStoragePersistenceTest: "+checks+" checks passed");
    }

    private static void malformed(Path directory,JsonObject json,ExecutionPlan plan,FurnaceSelection choice,StationBindings legacy)throws Exception {
        JsonObject changed=json.deepCopy();changed.getAsJsonArray("storageContainers").add(container(changed).deepCopy());rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();container(changed).addProperty("adapter","unknown-storage");rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();container(changed).addProperty("adapterVersion",2);rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();container(changed).addProperty("slot",0);rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();container(changed).addProperty("side",-1);rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();container(changed).addProperty("x",2147483648L);rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();container(changed).addProperty("x",1.5);rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();container(changed).addProperty("x","1");rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();container(changed).remove("y");rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();container(changed).addProperty("x",2);rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();changed.addProperty("executable",true);rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();changed.addProperty("autoStart",true);rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();changed.addProperty("schema",2);rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();changed.addProperty("surprise",true);rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();changed.getAsJsonArray("bindings").add(JsonParser.parseString(new com.google.gson.Gson().toJson(legacy.bindings.get(0).toData())));rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();changed.getAsJsonObject("plan").getAsJsonArray("nodes").get(0).getAsJsonObject().getAsJsonObject("inputs").addProperty("raw",2);rejectJson(directory,changed,plan,choice);
        changed=json.deepCopy();JsonArray oversized=new JsonArray();for(int index=0;index<129;index++){JsonObject extra=container(json).deepCopy();extra.addProperty("x",100+index);oversized.add(extra);}changed.add("storageContainers",oversized);rejectJson(directory,changed,plan,choice);
    }

    private static void immutable(StationBindings ready) {
        try{ready.storageContainers.clear();throw new AssertionError("共享容器清单可变");}catch(UnsupportedOperationException expected){checks++;}
        Map<String,Object> data=ready.toData();
        try{data.clear();throw new AssertionError("外层纯数据可变");}catch(UnsupportedOperationException expected){checks++;}
        List<?> containers=(List<?>)data.get("storageContainers");
        try{containers.clear();throw new AssertionError("序列化容器清单可变");}catch(UnsupportedOperationException expected){checks++;}
        Map<?,?> container=(Map<?,?>)containers.get(0);
        try{container.clear();throw new AssertionError("容器身份纯数据可变");}catch(UnsupportedOperationException expected){checks++;}
    }
    private static JsonObject container(JsonObject root){return root.getAsJsonArray("storageContainers").get(0).getAsJsonObject();}
    private static StationBindings read(Path path,ExecutionPlan plan,FurnaceSelection choice,String episode)throws IOException {
        return StationBindings.read(path,plan,"world",episode,PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.singletonList(choice));
    }
    private static void rejectJson(Path directory,JsonObject data,ExecutionPlan plan,FurnaceSelection choice)throws Exception {
        Path invalid=Files.createTempFile(directory,"invalid-",".json");
        Files.write(invalid,data.toString().getBytes(StandardCharsets.UTF_8));
        rejectRead(()->read(invalid,plan,choice,"current"));
    }
    private static ExecutionPlan plan(String snapshot,long target){
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}","cooked",target,1,
                Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        return ExecutionPlan.compile(snapshot,Collections.singletonList(node),Collections.singletonList(0));
    }
    private static Endpoint station(int x){return Endpoint.block("world",0,x,4,2,"minecraft-furnace",1,0,-1);}
    private static ConfigurationDraft.Marker marker(int x){return new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,x,4,2,5);}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception{try{action.run();throw new AssertionError("应拒绝无效共享来源配置");}catch(IllegalArgumentException expected){checks++;}}
    private static void rejectRead(Action action)throws Exception{try{action.run();throw new AssertionError("应拒绝无效共享来源文件");}catch(IOException expected){checks++;}}
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
}
