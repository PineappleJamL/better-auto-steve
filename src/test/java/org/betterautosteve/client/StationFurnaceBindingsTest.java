package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.FurnacePermit;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class StationFurnaceBindingsTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private StationFurnaceBindingsTest() {}
    public static void main(String[] args)throws Exception {
        ExecutionPlan plan=plan("snapshot",1,1,"raw");
        FurnaceSelection choice=FurnaceSelection.fromCapturedPlan(plan);
        StationBindings empty=StationBindings.empty(plan,"world","episode",PLAYER,0);
        Endpoint station=station(2,0,-1);
        StationBindings furnace=empty.putFurnace(choice,station);
        check(empty.furnaces.isEmpty()&&furnace.furnaces.size()==1&&furnace.revision==1,"不可变逐节点绑定炉");
        check(furnace.furnaceChoices().get(0)==choice,"保留当次选择而非文件重建");
        reject(furnace::executionConfiguration);
        reject(furnace::workbenchChoices);reject(furnace::workbenchPermits);reject(furnace::workbenchChoice);
        StationBindings source=furnace.replaceSlots(0,Role.SOURCE,marker(1),Arrays.asList(0,26));
        reject(source::executionConfiguration);
        StationBindings ready=source.replaceSlots(0,Role.DEPOSIT,marker(1),Arrays.asList(0,1,26));
        check(ready.furnaceChoices().get(0)==choice&&ready.revision==3,"配置来源去向保留炉和选择");
        TaskConfiguration config=ready.executionConfiguration();
        check(config.bindingsFor(0,Role.INPUT).size()==1&&config.bindingsFor(0,Role.INPUT).get(0).slot==0&&config.bindingsFor(0,Role.INPUT).get(0).side==1,"只有原料0槽顶面输入");
        check(config.bindingsFor(0,Role.OUTPUT).size()==1&&config.bindingsFor(0,Role.OUTPUT).get(0).slot==2&&config.bindingsFor(0,Role.OUTPUT).get(0).side==0,"只有产物2槽底面输出");
        check(config.bindingsFor(0,Role.RETURN).isEmpty(),"燃料不借返还角色获得动作许可");
        check(config.endpoints().size()==41,"同箱多角色去重并保留炉两动作槽和背包36槽");
        for(Endpoint endpoint:config.endpoints()){
            if(endpoint.adapter.equals("minecraft-furnace")){check(endpoint.slot!=1,"燃料槽没有动作端点");}
        }
        for(int i=0;i<36;i++){
            Endpoint endpoint=config.bindingsFor(0,Role.BACKPACK).get(i);
            check(endpoint.slot==i&&endpoint.playerUuid.equals(PLAYER)&&endpoint.adapter.equals("player-main"),"完整真实玩家背包基线");
        }
        List<FurnacePermit> permits=ready.furnacePermits();
        check(permits.size()==1&&permits.get(0).station.toData().equals(station.toData()),"生成独立整炉观察配置资格");
        permits.get(0).verify(plan,config,"episode");checks++;
        check(Boolean.FALSE.equals(ready.toData().get("executable"))&&Boolean.FALSE.equals(ready.toData().get("autoStart")),"保存与展开不授执行或自启");
        try{ready.furnaces.clear();throw new AssertionError("炉映射可改");}catch(UnsupportedOperationException expected){checks++;}
        try{ready.furnaceChoices().clear();throw new AssertionError("炉选择可改");}catch(UnsupportedOperationException expected){checks++;}
        try{permits.clear();throw new AssertionError("炉许可可改");}catch(UnsupportedOperationException expected){checks++;}
        reject(()->empty.putFurnace(choice,station(2,1,-1)));
        reject(()->empty.putFurnace(choice,station(2,0,1)));
        reject(()->empty.putFurnace(choice,Endpoint.block("other",0,2,4,2,"minecraft-furnace",1,0,-1)));
        reject(()->empty.putFurnace(choice,Endpoint.block("world",1,2,4,2,"minecraft-furnace",1,0,-1)));
        reject(()->empty.putFurnace(choice,Endpoint.block("world",0,2,4,2,"minecraft-chest",1,0,-1)));
        reject(()->empty.putFurnace(FurnaceSelection.fromCapturedPlan(plan("other",1,1,"raw")),station));
        reject(()->empty.putFurnace(FurnaceSelection.fromCapturedPlan(plan("snapshot",2,1,"raw")),station));
        reject(()->empty.putFurnace(FurnaceSelection.fromCapturedPlan(plan("snapshot",1,1,"other")),station));
        reject(()->source.replaceSlots(0,Role.DEPOSIT,marker(2),Collections.singletonList(0)));
        reject(()->empty.replaceSlots(0,Role.SOURCE,marker(2),Collections.singletonList(0)).putFurnace(choice,station));
        reject(()->furnace.replaceSlots(0,Role.INPUT,marker(1),Collections.singletonList(1)));
        WorkbenchSelection fakeWorkbench=workbench(plan.steps.get(0).node);
        reject(()->furnace.putWorkbench(fakeWorkbench,Endpoint.block("world",0,3,4,2,"minecraft-workbench",1,0,-1)));
        reject(()->empty.putWorkbench(fakeWorkbench,Endpoint.block("world",0,3,4,2,"minecraft-workbench",1,0,-1)).putFurnace(choice,station));
        StationBindings cleared=ready.clear();
        check(cleared.furnaces.isEmpty()&&cleared.workbenches.isEmpty()&&cleared.bindings.isEmpty()&&cleared.revision==ready.revision+1,"清空原子移除全部配置");
        check(cleared.toData().get("baseSchema").equals(1)&&!cleared.toData().containsKey("furnaces"),"无炉writer保持schema1原字段结构");
        reject(cleared::furnaceChoices);
        capacity(furnace);
        persistence(ready,plan,choice);
        System.out.println("StationFurnaceBindingsTest: "+checks+" checks passed");
    }
    private static void capacity(StationBindings furnace)throws Exception {
        List<Integer> all=new ArrayList<Integer>();for(int slot=0;slot<27;slot++){all.add(slot);}
        StationBindings large=furnace;
        for(int chest=10;chest<18;chest++){large=large.replaceSlots(0,Role.SOURCE,marker(chest),all);}
        large=large.replaceSlots(0,Role.SOURCE,marker(18),Arrays.asList(0,1))
                .replaceSlots(0,Role.DEPOSIT,marker(10),Collections.singletonList(0));
        check(large.executionConfiguration().endpoints().size()==256,"含背包和两动作槽恰好256个配置端点仍通过");
        StationBindings oversized=large.replaceSlots(0,Role.SOURCE,marker(18),Arrays.asList(0,1,2));
        reject(oversized::executionConfiguration);
        check(oversized.bindings.size()==220,"超范围不偷偷截断用户配置");
    }
    private static void persistence(StationBindings ready,ExecutionPlan plan,FurnaceSelection choice)throws Exception {
        Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/furnace-bindings-worker/files")),"bindings-");
        Path saved=StationBindings.write(directory,ready);byte[] before=Files.readAllBytes(saved);
        JsonObject json=JsonParser.parseString(new String(before,StandardCharsets.UTF_8)).getAsJsonObject();
        check(json.get("baseSchema").getAsInt()==2&&json.getAsJsonArray("furnaces").size()==1&&json.getAsJsonArray("workbenches").size()==0,"schema2明确区分熔炉与工作台");
        rejectRead(()->StationBindings.read(saved,plan,"world","new",PLAYER,0,Collections.<WorkbenchSelection>emptyList()));
        ExecutionPlan current=plan("current",1,1,"raw");FurnaceSelection currentChoice=FurnaceSelection.fromCapturedPlan(current);
        StationBindings restored=read(saved,current,currentChoice,"new");
        check(restored.plan==current&&restored.episode.equals("new")&&restored.revision==ready.revision,"恢复绑定当前计划及代次而不复用历史许可");
        check(restored.furnaceChoices().get(0)==currentChoice&&restored.furnaces.get(0).toData().equals(ready.furnaces.get(0).toData()),"只采用当次真实选择并保留存储站点");
        restored.furnacePermits().get(0).verify(current,restored.executionConfiguration(),"new");checks++;
        StationBindings.Latest latest=StationBindings.readLatest(directory,current,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.singletonList(currentChoice));
        check(latest.name.startsWith("station-latest-")&&latest.bindings.episode.equals("next"),"新列表入口复用最近有效选择");
        rejectRead(()->StationBindings.readLatest(directory,current,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList()));
        rejectRead(()->read(saved,current,choice,"new"));
        rejectRead(()->StationBindings.read(saved,current,"world","new",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList()));
        rejectRead(()->StationBindings.read(saved,current,"other","new",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.singletonList(currentChoice)));
        rejectRead(()->StationBindings.read(saved,current,"world","new","00000000-0000-0000-0000-000000000002",0,Collections.<WorkbenchSelection>emptyList(),Collections.singletonList(currentChoice)));
        rejectRead(()->StationBindings.read(saved,current,"world","new",PLAYER,1,Collections.<WorkbenchSelection>emptyList(),Collections.singletonList(currentChoice)));
        ExecutionPlan larger=plan("different",2,1,"raw");
        check(read(saved,larger,FurnaceSelection.fromCapturedPlan(larger),"new").plan==larger,"新目标保留熔炉绑定");
        for(String field:new String[]{"executable","autoStart"}){JsonObject changed=json.deepCopy();changed.addProperty(field,true);rejectJson(directory,changed,current,currentChoice);}
        JsonObject changed=json.deepCopy();changed.addProperty("schema",1);rejectJson(directory,changed,current,currentChoice);
        changed=json.deepCopy();changed.addProperty("surprise",true);rejectJson(directory,changed,current,currentChoice);
        changed=json.deepCopy();changed.getAsJsonArray("furnaces").get(0).getAsJsonObject().addProperty("stepNodeId",1);rejectJson(directory,changed,current,currentChoice);
        changed=json.deepCopy();changed.getAsJsonArray("furnaces").get(0).getAsJsonObject().addProperty("extra",true);rejectJson(directory,changed,current,currentChoice);
        changed=json.deepCopy();changed.getAsJsonArray("furnaces").get(0).getAsJsonObject().getAsJsonObject("endpoint").addProperty("side",1);rejectJson(directory,changed,current,currentChoice);
        changed=json.deepCopy();changed.getAsJsonArray("furnaces").get(0).getAsJsonObject().getAsJsonObject("endpoint").addProperty("slot",1);rejectJson(directory,changed,current,currentChoice);
        changed=json.deepCopy();changed.getAsJsonArray("furnaces").get(0).getAsJsonObject().getAsJsonObject("endpoint").remove("playerUuid");rejectJson(directory,changed,current,currentChoice);
        changed=json.deepCopy();changed.getAsJsonArray("bindings").get(0).getAsJsonObject().getAsJsonObject("endpoint").remove("playerUuid");rejectJson(directory,changed,current,currentChoice);
        changed=json.deepCopy();changed.getAsJsonArray("bindings").get(0).getAsJsonObject().addProperty("role","INPUT");rejectJson(directory,changed,current,currentChoice);
        changed=json.deepCopy();changed.getAsJsonArray("bindings").get(0).getAsJsonObject().addProperty("role","RETURN");rejectJson(directory,changed,current,currentChoice);
        changed=json.deepCopy();changed.getAsJsonArray("furnaces").add(changed.getAsJsonArray("furnaces").get(0).deepCopy());rejectJson(directory,changed,current,currentChoice);
        changed=json.deepCopy();changed.getAsJsonArray("furnaces").remove(0);rejectJson(directory,changed,current,currentChoice);
        check(Arrays.equals(before,Files.readAllBytes(saved)),"恢复与拒绝路径不改写已保存文件");
    }
    private static StationBindings read(Path path,ExecutionPlan plan,FurnaceSelection selection,String episode)throws IOException{return StationBindings.read(path,plan,"world",episode,PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.singletonList(selection));}
    private static void rejectJson(Path directory,JsonObject json,ExecutionPlan plan,FurnaceSelection selection)throws Exception{Path path=Files.createTempFile(directory,"invalid-",".json");Files.write(path,json.toString().getBytes(StandardCharsets.UTF_8));rejectRead(()->read(path,plan,selection,"current"));}
    private static ExecutionPlan plan(String snapshot,long target,long yield,String input){return ExecutionPlan.compile(snapshot,Collections.singletonList(new ExecutionPlan.Node(0,"{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}","cooked",target,yield,Collections.singletonMap(input,1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));}
    private static Endpoint station(int x,int slot,int side){return Endpoint.block("world",0,x,4,2,"minecraft-furnace",1,slot,side);}
    private static ConfigurationDraft.Marker marker(int x){return new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,x,4,2,5);}
    private static WorkbenchSelection workbench(ExecutionPlan.Node node)throws Exception{List<String> grid=Collections.nCopies(9,"original");return WorkbenchSelection.select(new ExecutionPlan.Node(node.id,node.recipeKey,node.output,node.target,node.outputPerRun,Collections.singletonMap("raw",9L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true),grid,Collections.singletonList(new WorkbenchSelection.Material("raw",Collections.singletonList("original"),"original")));}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception{try{action.run();throw new AssertionError("应拒绝无效熔炉配置");}catch(IllegalArgumentException expected){checks++;}}
    private static void rejectRead(Action action)throws Exception{try{action.run();throw new AssertionError("应拒绝无效熔炉配置文件");}catch(IOException expected){checks++;}}
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
}
