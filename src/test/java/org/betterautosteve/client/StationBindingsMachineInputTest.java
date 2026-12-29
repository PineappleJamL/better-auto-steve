package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public final class StationBindingsMachineInputTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private StationBindingsMachineInputTest() {}
    public static void main(String[] args)throws Exception {
        ExecutionPlan plan=plan("snapshot");FurnaceSelection choice=FurnaceSelection.fromCapturedPlan(plan);
        StationBindings empty=StationBindings.empty(plan,"world","episode",PLAYER,0);
        MachineInputConfiguration automatic=MachineInputConfiguration.empty(plan,0).assign(0,"raw");
        StationBindings manual=configure(empty,choice,station(),automatic.quantity(0,3),set(2));
        check(manual.revision==1&&empty.furnaces.isEmpty(),"机器编辑不可变且只增一次修订");
        check(input(manual).actualQuantity(0)==3&&input(manual).manualQuantities.get(0)==3L,"手改超量不补齐或改回建议");
        check(input(manual).suggestedQuantity(0)==1&&manual.plan==plan&&manual.plan.steps.get(0).node.target==3,"建议和树目标产率保持");
        check(outputs(manual).equals(set(2)),"输出检测只存物理槽");
        check(manual.toData().get("baseSchema").equals(4),"显式机器配置写schema4");
        reject(()->ready(manual).executionConfiguration());reject(()->ready(manual).furnacePermits());
        StationBindings zero=configure(empty,choice,station(),automatic.quantity(0,0),set(2));
        check(input(zero).actualQuantity(0)==0,"显式零实际保留");reject(()->ready(zero).executionConfiguration());
        StationBindings removed=configure(empty,choice,station(),automatic.remove(0),Collections.<Integer>emptySet());
        check(input(removed).materials.isEmpty()&&outputs(removed).isEmpty(),"允许保存待完成的清空选择");
        reject(()->ready(removed).executionConfiguration());
        StationBindings standard=configure(empty,choice,station(),automatic,set(2));
        check(ready(standard).furnacePermits().size()==1,"旧固定一件许可只接受等价配置");
        StationBindings manualOne=configure(empty,choice,station(),automatic.quantity(0,1),set(2));
        check(ready(manualOne).furnacePermits().size()==1,"手动一件与旧固定许可语义相等");
        StationBindings noOutput=configure(empty,choice,station(),automatic,Collections.<Integer>emptySet());
        reject(()->ready(noOutput).furnacePermits());
        reject(()->configure(empty,choice,station(),automatic.assign(1,"raw"),set(2)));
        reject(()->configure(empty,choice,station(),automatic.assign(2,"raw"),set(2)));
        reject(()->configure(empty,choice,station(),automatic,set(0)));
        reject(()->configure(empty,choice,station(),automatic,set(1)));
        reject(()->configure(empty,choice,station(),automatic,set(3)));
        reject(()->configure(empty,choice,station(),automatic,set((Integer)null)));
        reject(()->configure(empty,choice,station(),null,set(2)));
        reject(()->configure(empty,choice,station(),automatic,null));
        reject(()->configure(empty,choice,station(),MachineInputConfiguration.empty(plan("wrong"),0).assign(0,"raw"),set(2)));
        StationBindings pooled=manual.addStorageContainer(marker(1));
        check(input(pooled).actualQuantity(0)==3&&outputs(pooled).equals(set(2)),"新增来源池保留机器编辑");
        StationBindings afterRemove=pooled.removeStorageContainer(marker(1));
        check(input(afterRemove).actualQuantity(0)==3&&afterRemove.sharedStorage&&afterRemove.storageContainers.isEmpty(),"共享空池与机器编辑同时保留");
        StationBindings deposit=pooled.replaceSlots(0,TaskConfiguration.Role.DEPOSIT,marker(1),Arrays.asList(0,2));
        check(input(deposit).actualQuantity(0)==3&&deposit.bindings.size()==2,"去向改动保留机器编辑");
        StationBindings legacy=empty.putFurnace(choice,station());
        check(input(legacy).actualQuantity(0)==1&&outputs(legacy).equals(set(2)),"旧炉绑定具有等价默认建议");
        check(legacy.toData().get("baseSchema").equals(2),"旧入口schema2字段保持");
        check(manual.clear().furnaces.isEmpty()&&!manual.clear().toData().containsKey("furnaces"),"清空移除机器编辑");
        try{outputs(manual).clear();throw new AssertionError("输出可改");}catch(UnsupportedOperationException expected){checks++;}
        persistence(manual,pooled,zero,removed,legacy,plan);
        System.out.println("StationBindingsMachineInputTest: "+checks+" checks passed");
    }
    private static void persistence(StationBindings manual,StationBindings pooled,StationBindings zero,StationBindings removed,StationBindings legacy,ExecutionPlan plan)throws Exception {
        Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/native-machine-bindings/files")),"bindings-");
        ExecutionPlan current=plan("new-snapshot");FurnaceSelection choice=FurnaceSelection.fromCapturedPlan(current);
        for(StationBindings value:Arrays.asList(manual,pooled,zero,removed,legacy)){
            Path saved=StationBindings.write(directory,value);byte[] before=Files.readAllBytes(saved);
            StationBindings restored=read(saved,current,choice);
            check(input(restored).materials.equals(input(value).materials)&&input(restored).manualQuantities.isEmpty(),"恢复保留选槽并清除旧手改量");
            check(outputs(restored).equals(outputs(value)),"恢复输出检测选择");
            check(restored.sharedStorage==value.sharedStorage&&restored.storageContainers.size()==value.storageContainers.size(),"恢复共享来源模式");
            check(restored.plan==current&&restored.episode.equals("new-episode"),"外层重绑定当次完整计划和代次");
            check(Arrays.equals(before,Files.readAllBytes(saved)),"恢复不改写原文件");
        }
        Path saved=StationBindings.write(directory,manual);
        JsonObject original=JsonParser.parseString(new String(Files.readAllBytes(saved),StandardCharsets.UTF_8)).getAsJsonObject();
        rejectRead(()->StationBindings.read(saved,current,"world","new-episode",PLAYER,0,Collections.<WorkbenchSelection>emptyList()));
        rejectRead(()->StationBindings.read(saved,current,"different","new-episode",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.singletonList(choice)));
        rejectRead(()->StationBindings.read(saved,current,"world","new-episode","00000000-0000-0000-0000-000000000002",0,Collections.<WorkbenchSelection>emptyList(),Collections.singletonList(choice)));
        rejectRead(()->StationBindings.read(saved,current,"world","new-episode",PLAYER,1,Collections.<WorkbenchSelection>emptyList(),Collections.singletonList(choice)));
        JsonObject changed=original.deepCopy();machine(changed).getAsJsonObject("inputConfiguration").getAsJsonObject("node").addProperty("snapshotId","unrelated");rejectJson(directory,changed,current,choice);
        changed=original.deepCopy();machine(changed).getAsJsonObject("inputConfiguration").getAsJsonObject("node").addProperty("target",4);rejectJson(directory,changed,current,choice);
        changed=original.deepCopy();machine(changed).getAsJsonObject("inputConfiguration").getAsJsonArray("slots").get(0).getAsJsonObject().addProperty("slot",1);rejectJson(directory,changed,current,choice);
        changed=original.deepCopy();machine(changed).getAsJsonObject("inputConfiguration").getAsJsonArray("slots").get(0).getAsJsonObject().addProperty("manualQuantity",-1);rejectJson(directory,changed,current,choice);
        changed=original.deepCopy();machine(changed).getAsJsonObject("inputConfiguration").getAsJsonArray("slots").get(0).getAsJsonObject().addProperty("manualQuantity",1.5);rejectJson(directory,changed,current,choice);
        changed=original.deepCopy();machine(changed).getAsJsonObject("inputConfiguration").getAsJsonArray("slots").get(0).getAsJsonObject().addProperty("item","foreign");rejectJson(directory,changed,current,choice);
        changed=original.deepCopy();machine(changed).getAsJsonArray("outputSlots").add(2);rejectJson(directory,changed,current,choice);
        changed=original.deepCopy();machine(changed).getAsJsonArray("outputSlots").set(0,new com.google.gson.JsonPrimitive(1));rejectJson(directory,changed,current,choice);
        changed=original.deepCopy();machine(changed).addProperty("unexpected",true);rejectJson(directory,changed,current,choice);
        changed=original.deepCopy();changed.addProperty("sharedStorage",false);JsonObject container=new JsonObject();container.addProperty("x",1);container.addProperty("y",4);container.addProperty("z",2);container.addProperty("adapter","minecraft-chest");container.addProperty("adapterVersion",1);changed.getAsJsonArray("storageContainers").add(container);rejectJson(directory,changed,current,choice);
        changed=original.deepCopy();changed.getAsJsonObject("plan").getAsJsonArray("roots").add(0);rejectJson(directory,changed,current,choice);
        changed=original.deepCopy();changed.addProperty("schema",3);rejectJson(directory,changed,current,choice);
        check(input(manual).plan==plan,"持久恢复不能改原编辑对象");
    }
    private static JsonObject machine(JsonObject root){return root.getAsJsonArray("furnaces").get(0).getAsJsonObject();}
    private static StationBindings read(Path path,ExecutionPlan plan,FurnaceSelection choice)throws IOException{return StationBindings.read(path,plan,"world","new-episode",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.singletonList(choice));}
    private static void rejectJson(Path dir,JsonObject json,ExecutionPlan plan,FurnaceSelection choice)throws Exception{Path file=Files.createTempFile(dir,"invalid-",".json");Files.write(file,json.toString().getBytes(StandardCharsets.UTF_8));rejectRead(()->read(file,plan,choice));}
    private static StationBindings ready(StationBindings value){return value.replaceSlots(0,TaskConfiguration.Role.SOURCE,marker(1),Collections.singletonList(0)).replaceSlots(0,TaskConfiguration.Role.DEPOSIT,marker(1),Collections.singletonList(1));}
    private static StationBindings configure(StationBindings value,FurnaceSelection choice,TaskConfiguration.Endpoint station,MachineInputConfiguration input,Set<Integer> outputs)throws Exception {
        Method method;
        try{method=StationBindings.class.getMethod("putFurnaceConfiguration",FurnaceSelection.class,TaskConfiguration.Endpoint.class,MachineInputConfiguration.class,Set.class);}
        catch(NoSuchMethodException missing){throw new AssertionError("尚未提供按实际投料量保存机器配置的产品入口",missing);}
        try{return (StationBindings)method.invoke(value,choice,station,input,outputs);}catch(InvocationTargetException wrapped){Throwable error=wrapped.getCause();if(error instanceof IllegalArgumentException){throw (IllegalArgumentException)error;}throw wrapped;}
    }
    private static MachineInputConfiguration input(StationBindings value)throws Exception{return (MachineInputConfiguration)StationBindings.class.getMethod("machineInput",int.class).invoke(value,0);}
    private static Set<?> outputs(StationBindings value)throws Exception{return (Set<?>)StationBindings.class.getMethod("machineOutputSlots",int.class).invoke(value,0);}
    private static Set<Integer> set(Integer... values){return new LinkedHashSet<Integer>(Arrays.asList(values));}
    private static ConfigurationDraft.Marker marker(int x){return new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,x,4,2,5);}
    private static TaskConfiguration.Endpoint station(){return TaskConfiguration.Endpoint.block("world",0,2,4,2,"minecraft-furnace",1,0,-1);}
    private static ExecutionPlan plan(String snapshot){return ExecutionPlan.compile(snapshot,Collections.singletonList(new ExecutionPlan.Node(0,"{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}","cooked",3,1,Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception{try{action.run();throw new AssertionError("无效或旧许可不能忽略的机器编辑应拒绝");}catch(IllegalArgumentException expected){checks++;}}
    private static void rejectRead(Action action)throws Exception{try{action.run();throw new AssertionError("无效机器编辑文件应拒绝");}catch(IOException expected){checks++;}}
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
}
