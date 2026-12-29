package org.betterautosteve.client;

import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.plan.ExecutionPlan;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** 通用机器必须显式保存正规接口布局，不借用旧炉默认槽。 */
public final class GenericMachineBindingsTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private GenericMachineBindingsTest() { }
    public static void main(String[] args)throws Exception {
        Class<?> selection;
        try{selection=Class.forName("org.betterautosteve.client.GenericMachineSelection");}
        catch(ClassNotFoundException absent){throw new AssertionError("通用机器须使用实际捕获节点选择，旧熔炉选择不能表达任意机器路线",absent);}
        try{StationBindings.class.getMethod("putMachineConfiguration",selection,Endpoint.class,int.class,List.class,MachineInputConfiguration.class,Set.class);}
        catch(NoSuchMethodException absent){throw new AssertionError("当前StationBindings仍仅支持专用炉配置，未保存通用机器输入输出映射",absent);}
        ExecutionPlan plan=plan("snapshot");GenericMachineSelection choice=GenericMachineSelection.fromCapturedNode(plan,0);
        MachineInputConfiguration input=MachineInputConfiguration.empty(plan,0).assign(17,"iron").assign(45,"iron").assign(71,"copper").quantity(17,1).quantity(45,2).quantity(71,2);
        List<Integer> access=Arrays.asList(6,17,45,70,71);Set<Integer> outputs=new TreeSet<Integer>(Arrays.asList(6,70));
        Endpoint machine=machine(72,2),source=Endpoint.inventory("world",0,1,4,2,27,0,5),deposit=Endpoint.inventory("world",0,2,4,2,54,0,5);
        StationBindings selected=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putMachineConfiguration(choice,machine,72,access,input,outputs);
        check(selected.hasLogisticsMachines()&&selected.furnaces.isEmpty()&&selected.genericMachines.size()==1,"通用机器不借旧炉map取得资格");
        selected=selected.putStorageContainer(source,27).replaceSlots(0,Role.DEPOSIT,deposit,54,Collections.singletonList(53));
        TaskConfiguration config=selected.logisticsConfiguration();
        check(config.bindingsFor(0,Role.INPUT).size()==3&&config.bindingsFor(0,Role.OUTPUT).size()==2,"多输入及多检测槽完整展开");
        check(config.bindingsFor(0,Role.INPUT).get(2).slot==71&&config.bindingsFor(0,Role.INPUT).get(2).inventorySlots==72
                &&config.bindingsFor(0,Role.INPUT).get(2).side==2,"末输入槽保完整布局和访问面");
        check(selected.logisticsInputs().get(0).actualQuantity(45)==2&&selected.machineInput(0).suggestedQuantity(45)==2,"手动实际量与配方建议独立");
        check(config.bindingsFor(0,Role.SOURCE).size()==27&&config.bindingsFor(0,Role.DEPOSIT).get(0).slot==53,"仓储编辑保留通用机器及全部来源");
        check(config.bindingsFor(0,Role.BACKPACK).size()==36,"完整主背包仍展开36槽");
        check(selected.toData().get("baseSchema").equals(6),"机器配置独立使用schema6");
        StationBindings value=selected;
        reject(value::executionConfiguration);reject(value::furnacePermits);reject(value::workbenchChoices);
        try{value.genericMachines.clear();throw new AssertionError("machine map mutable");}catch(UnsupportedOperationException expected){checks++;}
        try{value.machineOutputSlots(0).clear();throw new AssertionError("outputs mutable");}catch(UnsupportedOperationException expected){checks++;}
        reject(()->value.putMachineConfiguration(choice,machine,72,access,input,Collections.singleton(71)));
        reject(()->value.putMachineConfiguration(choice,machine,72,access,input,Collections.singleton(69)));
        reject(()->value.putMachineConfiguration(choice,machine,72,access,input.assign(72,"iron"),outputs));
        check(value.putMachineConfiguration(choice,machine(73,2),73,access,input,outputs).genericMachines.get(0).inventorySlots==73,"显式同址换机采用新确认布局，保留其它用途");
        check(value.putMachineConfiguration(choice,machine(72,3),72,access,input,outputs).genericMachines.get(0).side==3,"同配方显式重选访问面不改变其他用途范围");
        reject(()->value.putStorageContainer(machine,72,access));
        reject(()->value.replaceSlots(0,Role.DEPOSIT,machine,72,access,Collections.singletonList(70)));
        reject(()->StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(machine,72,access)
                .putMachineConfiguration(choice,machine,72,access,input,outputs));
        StationBindings incomplete=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putMachineConfiguration(choice,machine,72,access,input.remove(71),outputs)
                .putStorageContainer(source,27).replaceSlots(0,Role.DEPOSIT,deposit,54,Collections.singletonList(53));
        reject(incomplete::logisticsConfiguration);
        check(value.clear().genericMachines.isEmpty()&&value.clear().storageSlotCounts.isEmpty(),"清空不遗留通用机器布局或资格");
        Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/generic-machine-bindings-author")),"files-");Path file=StationBindings.write(directory,value);
        ExecutionPlan fresh=plan("new-snapshot");GenericMachineSelection freshChoice=GenericMachineSelection.fromCapturedNode(fresh,0);
        StationBindings restored=read(file,fresh,Collections.singletonList(freshChoice));
        check(restored.logisticsConfiguration().toData().equals(config.toData())&&restored.plan==fresh&&restored.episode.equals("next"),"恢复重绑当前NEI快照，实际角色端点不变");
        check(restored.machineInput(0).materials.equals(input.materials)&&restored.machineInput(0).manualQuantities.isEmpty(),"恢复原机输入槽并清除手改量");
        check(restored.machineOutputSlots(0).equals(outputs)&&restored.storageAccessibleSlots.get(machine.physicalInventoryId()).equals(access),"保存恢复完整输出检测与侧槽范围");
        reject(()->read(file,fresh,Collections.<GenericMachineSelection>emptyList()));
        reject(()->StationBindings.read(file,fresh,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList()));
        reject(()->read(file,fresh,Collections.singletonList(choice)));
        JsonObject json=JsonParser.parseString(new String(Files.readAllBytes(file),StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject downgraded=json.deepCopy();downgraded.addProperty("schema",5);rejectFile(directory,downgraded,fresh,freshChoice,"downgraded");
        JsonObject layout=json.deepCopy();layout.getAsJsonArray("machineStations").get(0).getAsJsonObject().getAsJsonObject("endpoint").addProperty("inventorySlots",73);rejectFile(directory,layout,fresh,freshChoice,"layout");
        JsonObject overlap=json.deepCopy();overlap.getAsJsonArray("machineStations").get(0).getAsJsonObject().getAsJsonArray("outputSlots").add(71);rejectFile(directory,overlap,fresh,freshChoice,"overlap");
        JsonObject historical=json.deepCopy();historical.getAsJsonArray("machineStations").get(0).getAsJsonObject().getAsJsonObject("inputConfiguration").getAsJsonObject("node").addProperty("snapshotId","unrelated");rejectFile(directory,historical,fresh,freshChoice,"snapshot");
        JsonObject missing=json.deepCopy();missing.getAsJsonArray("inventoryLayouts").remove(0);rejectFile(directory,missing,fresh,freshChoice,"missing-machine-layout");
        JsonObject duplicated=json.deepCopy();duplicated.getAsJsonArray("machineStations").add(duplicated.getAsJsonArray("machineStations").get(0).deepCopy());rejectFile(directory,duplicated,fresh,freshChoice,"duplicate-machine");
        check(StationBindings.readLatest(directory,fresh,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),Collections.singletonList(freshChoice)).bindings.genericMachines.size()==1,"最新匹配恢复入口传递当次机器选择");
        separateAccessSides(plan,choice,input,outputs,source,deposit,directory);
        System.out.println("GenericMachineBindingsTest: "+checks+" checks passed");
    }
    private static void separateAccessSides(ExecutionPlan plan,GenericMachineSelection choice,MachineInputConfiguration input,Set<Integer> outputs,
            Endpoint source,Endpoint deposit,Path directory)throws Exception {
        List<Integer> inputAccess=Arrays.asList(17,45,71),outputAccess=Arrays.asList(6,70);
        StationBindings split=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putMachineConfiguration(choice,machine(72,1),machine(72,0),72,inputAccess,outputAccess,input,outputs)
                .putStorageContainer(source,27).replaceSlots(0,Role.DEPOSIT,deposit,54,Collections.singletonList(53));
        TaskConfiguration configured=split.logisticsConfiguration();
        check(split.genericMachines.get(0).side==1&&split.genericMachineOutputs.get(0).side==0,"机器输入输出保各自明确访问面");
        check(configured.bindingsFor(0,Role.INPUT).get(2).side==1&&configured.bindingsFor(0,Role.OUTPUT).get(1).side==0,
                "实际Runtime INPUT/OUTPUT端点分别按各侧展开");
        try{split.genericMachineOutputs.clear();throw new AssertionError("output anchor map mutable");}catch(UnsupportedOperationException expected){checks++;}
        Path stored=StationBindings.write(directory,split);StationBindings restored=read(stored,plan,Collections.singletonList(choice));
        check(restored.logisticsConfiguration().toData().equals(configured.toData()),"schema6独立输出面保存恢复，仓储编辑不丢该面");
        reject(()->split.putMachineConfiguration(choice,machine(72,1),machine(72,0),72,inputAccess,Arrays.asList(6),input,outputs));
        reject(()->split.putMachineConfiguration(choice,machine(72,1),machine(72,0),72,Arrays.asList(17,45),outputAccess,input,outputs));
        reject(()->split.putMachineConfiguration(choice,machine(72,1),machine(72,0),72,inputAccess,Arrays.asList(6,70,71),input,Collections.singleton(71)));
        Endpoint other=Endpoint.inventory("world",0,8,4,2,72,0,0);
        reject(()->split.putMachineConfiguration(choice,machine(72,1),other,72,inputAccess,outputAccess,input,outputs));
        JsonObject json=JsonParser.parseString(new String(Files.readAllBytes(stored),StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject half=json.deepCopy();half.getAsJsonArray("machineStations").get(0).getAsJsonObject().remove("outputEndpoint");
        rejectFile(directory,half,plan,choice,"half-output-side");
        StationBindings same=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putMachineConfiguration(choice,machine(72,2),72,Arrays.asList(6,17,45,70,71),input,outputs)
                .putStorageContainer(source,27).replaceSlots(0,Role.DEPOSIT,deposit,54,Collections.singletonList(53));
        JsonObject legacy=new com.google.gson.GsonBuilder().serializeNulls().create().toJsonTree(same.toData()).getAsJsonObject();
        JsonObject record=legacy.getAsJsonArray("machineStations").get(0).getAsJsonObject();record.remove("outputEndpoint");record.remove("outputAccessibleSlots");
        Path oldFile=directory.resolve("legacy-schema6-same-side.json");Files.write(oldFile,legacy.toString().getBytes(StandardCharsets.UTF_8));
        StationBindings old=read(oldFile,plan,Collections.singletonList(choice));
        check(old.genericMachineOutputs.get(0).side==2&&old.logisticsConfiguration().toData().equals(same.logisticsConfiguration().toData()),
                "旧schema6单侧记录将同面恢复为输出，不静默改面");
    }
    private static Endpoint machine(int count,int side){return Endpoint.inventory("world",0,7,4,2,count,0,side);}
    private static ExecutionPlan plan(String snapshot){Map<String,Long> materials=new LinkedHashMap<String,Long>();materials.put("iron",4L);materials.put("copper",1L);
        return ExecutionPlan.compile(snapshot,Collections.singletonList(new ExecutionPlan.Node(0,"unknown-mod-route","product",1,1,materials,Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));}
    private static StationBindings read(Path path,ExecutionPlan plan,List<GenericMachineSelection> choices)throws Exception{return StationBindings.read(path,plan,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),choices);}
    private static void rejectFile(Path directory,JsonObject json,ExecutionPlan plan,GenericMachineSelection choice,String name)throws Exception {Path file=directory.resolve(name+".json");Files.write(file,json.toString().getBytes(StandardCharsets.UTF_8));reject(()->read(file,plan,Collections.singletonList(choice)));}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception {try{action.run();}catch(IllegalArgumentException|java.io.IOException expected){checks++;return;}throw new AssertionError("非法通用机器布局/选择或旧许可必须拒绝");}
    private static void check(boolean result,String message){checks++;if(!result){throw new AssertionError(message);}}
}
