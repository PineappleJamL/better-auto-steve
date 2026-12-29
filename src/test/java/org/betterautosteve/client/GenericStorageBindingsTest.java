package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

/** 通用容器只保存明确布局，不保存库存或授予执行资格。 */
public final class GenericStorageBindingsTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    public static void main(String[] args)throws Exception {
        try{StationBindings.class.getMethod("putStorageContainer",Endpoint.class,int.class);}
        catch(NoSuchMethodException absent){throw new AssertionError("通用仓储必须接受正规接口的实际槽数，不能固定普通箱27槽",absent);}
        ExecutionPlan plan=plan("snapshot");StationBindings base=base(plan);
        Endpoint first=container(1,2),second=container(2,-1);
        StationBindings selected=put(put(base,first,72),second,54);
        selected=replace(selected,first,72,Arrays.asList(0,71));
        TaskConfiguration configuration=selected.logisticsConfiguration();
        check(configuration.bindingsFor(0,Role.SOURCE).size()==126,"两种布局完整展开72+54");
        Endpoint deposit=configuration.bindingsFor(0,Role.DEPOSIT).get(1);
        check(deposit.slot==71&&deposit.side==2&&deposit.adapter.equals("inventory-api"),"末槽与访问面保持");
        check(selected.toData().get("baseSchema").equals(5),"通用布局使用schema5");
        @SuppressWarnings("unchecked") Map<String,Integer> counts=(Map<String,Integer>)StationBindings.class.getField("storageSlotCounts").get(selected);
        check(counts.get(first.physicalInventoryId())==72&&counts.get(second.physicalInventoryId())==54,"完整布局显式保存");
        try{counts.clear();throw new AssertionError("布局必须不可变");}catch(UnsupportedOperationException expected){checks++;}
        StationBindings frozen=selected;
        check(put(frozen,first,72)==frozen,"同一容器同布局幂等");
        reject(()->put(frozen,container(1,3),72));
        reject(()->put(frozen,first,73));
        reject(()->replace(frozen,first,71,Collections.singletonList(70)));
        reject(()->replace(frozen,first,72,Collections.singletonList(72)));
        reject(()->replace(frozen,first,72,Arrays.asList(1,1)));
        reject(()->put(base,container(3,0),0));reject(()->put(base,container(3,0),4097));
        Endpoint oldChest=Endpoint.block("world",0,1,4,2,"minecraft-chest",1,0,-1);
        reject(()->put(frozen,oldChest,27));
        Path directory=Files.createTempDirectory(Paths.get("build"),"generic-storage-bindings-");
        Path file=StationBindings.write(directory,frozen);ExecutionPlan fresh=plan("new-snapshot");
        StationBindings restored=StationBindings.read(file,fresh,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),
                Collections.singletonList(FurnaceSelection.fromCapturedPlan(fresh)));
        check(restored.logisticsConfiguration().toData().equals(configuration.toData()),"恢复保实际布局端点与原角色数量");
        check(restored.episode.equals("next")&&restored.plan==fresh,"恢复重绑当前身份与完整NEI计划");
        JsonObject json=JsonParser.parseString(new String(Files.readAllBytes(file),StandardCharsets.UTF_8)).getAsJsonObject();
        check(json.getAsJsonArray("bindings").get(1).getAsJsonObject().getAsJsonObject("endpoint").get("inventorySlots").getAsInt()==72,
                "写入去向端点携带完整布局数，不能恢复为未知任意槽");
        JsonObject mismatched=json.deepCopy();mismatched.getAsJsonArray("inventoryLayouts").get(0).getAsJsonObject().addProperty("slotCount",73);
        rejectFile(directory,mismatched,fresh,"changed-layout");
        JsonObject duplicate=json.deepCopy();duplicate.getAsJsonArray("inventoryLayouts").add(duplicate.getAsJsonArray("inventoryLayouts").get(0).deepCopy());
        rejectFile(directory,duplicate,fresh,"duplicate-layout");
        JsonObject missing=json.deepCopy();missing.getAsJsonArray("inventoryLayouts").remove(0);
        rejectFile(directory,missing,fresh,"missing-layout");
        JsonObject access=json.deepCopy();access.getAsJsonArray("inventoryLayouts").get(0).getAsJsonObject().getAsJsonArray("accessibleSlots").add(0);
        rejectFile(directory,access,fresh,"duplicate-access");
        json.addProperty("schema",4);Path old=directory.resolve("old-schema.json");Files.write(old,json.toString().getBytes(StandardCharsets.UTF_8));
        reject(()->StationBindings.read(old,fresh,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),
                Collections.singletonList(FurnaceSelection.fromCapturedPlan(fresh))));
        StationBindings vanilla=base.addStorageContainer(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,3,4,2,1));
        check(vanilla.toData().get("baseSchema").equals(4),"旧原炉和单箱仍写schema4");
        check(put(frozen,container(4,1),300).logisticsConfiguration().bindingsFor(0,Role.SOURCE).size()==426,
                "通用仓储超过旧256槽门仍完整展开，不截断布局");
        StationBindings maximum=put(frozen,container(5,-1),4096);reject(maximum::logisticsConfiguration);
        StationBindings side=call(base,"putStorageContainer",new Class<?>[]{Endpoint.class,int.class,java.util.List.class},first,72,Arrays.asList(71,2));
        side=replace(side,first,72,Collections.singletonList(71));
        java.util.List<Endpoint> accessible=side.logisticsConfiguration().bindingsFor(0,Role.SOURCE);
        check(accessible.size()==2&&accessible.get(0).slot==2&&accessible.get(1).slot==71,"侧面只枚举确认可访问槽，不把其它70槽当可取来源");
        check(accessible.get(1).inventorySlots==72,"有限来源视图仍携带完整72物理槽保护范围");
        StationBindings sided=side;
        reject(()->call(sided,"putStorageContainer",new Class<?>[]{Endpoint.class,int.class,java.util.List.class},first,72,Collections.singletonList(2)));
        reject(()->replace(sided,first,72,Collections.singletonList(0)));
        reject(()->call(base,"putStorageContainer",new Class<?>[]{Endpoint.class,int.class,java.util.List.class},first,72,Arrays.asList(2,2)));
        reject(()->call(base,"putStorageContainer",new Class<?>[]{Endpoint.class,int.class,java.util.List.class},first,72,Collections.singletonList(72)));
        StationBindings removed=side.removeStorageContainer(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,3));
        check(removed.storageContainers.isEmpty()&&removed.bindings.size()==1&&removed.storageSlotCounts.get(first.physicalInventoryId())==72,
                "移除来源容器仍保留同容器去向及其明确布局");
        check(side.clear().storageSlotCounts.isEmpty(),"清空配置不遗留通用布局授权");
        workbench(directory);
        System.out.println("GenericStorageBindingsTest: "+checks+" checks passed");
    }
    private static ExecutionPlan plan(String snapshot){return ExecutionPlan.compile(snapshot,Collections.singletonList(new ExecutionPlan.Node(0,"furnace-route","cooked",1,1,
            Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));}
    private static StationBindings base(ExecutionPlan plan){return StationBindings.empty(plan,"world","episode",PLAYER,0).putFurnaceConfiguration(
            FurnaceSelection.fromCapturedPlan(plan),Endpoint.block("world",0,7,4,2,"minecraft-furnace",1,0,-1),
            MachineInputConfiguration.empty(plan,0).assign(0,"raw"),Collections.singleton(2));}
    private static void workbench(Path directory)throws Exception {
        ExecutionPlan plan=ExecutionPlan.compile("bench",Collections.singletonList(new ExecutionPlan.Node(3,"bench-route","crafted",1,1,
                Collections.singletonMap("iron",9L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(3));
        WorkbenchSelection choice=WorkbenchSelection.select(plan.steps.get(0).node,Collections.nCopies(9,"original"),
                Collections.singletonList(new WorkbenchSelection.Material("iron",Collections.singletonList("original"),"original")));
        Endpoint anchor=container(10,-1);
        StationBindings value=StationBindings.empty(plan,"world","episode",PLAYER,0).putWorkbench(choice,
                Endpoint.block("world",0,11,4,2,"minecraft-workbench",1,0,-1));
        value=put(value,anchor,54);
        value=call(value,"replaceSlots",new Class<?>[]{int.class,Role.class,Endpoint.class,int.class,java.util.List.class},3,Role.DEPOSIT,anchor,54,Collections.singletonList(53));
        check(value.executionConfiguration().bindingsFor(3,Role.SOURCE).size()==54,"通用共享仓储配置可与原有工作台共存");
        Path file=StationBindings.write(directory,value);
        StationBindings restored=StationBindings.read(file,plan,"world","next",PLAYER,0,Collections.singletonList(choice));
        check(restored.furnaces.isEmpty()&&restored.executionConfiguration().bindingsFor(3,Role.DEPOSIT).get(0).slot==53,
                "schema5无熔炉配置仍走原工作台恢复入口，不要求虚假炉选择");
    }
    private static Endpoint container(int x,int side){return Endpoint.block("world",0,x,4,2,"inventory-api",1,0,side);}
    private static StationBindings put(StationBindings value,Endpoint endpoint,int count)throws Exception{return call(value,"putStorageContainer",new Class<?>[]{Endpoint.class,int.class},endpoint,count);}
    private static StationBindings replace(StationBindings value,Endpoint endpoint,int count,java.util.List<Integer> slots)throws Exception {
        return call(value,"replaceSlots",new Class<?>[]{int.class,Role.class,Endpoint.class,int.class,java.util.List.class},0,Role.DEPOSIT,endpoint,count,slots);
    }
    private static StationBindings call(StationBindings value,String name,Class<?>[] types,Object...args)throws Exception {
        try{return (StationBindings)StationBindings.class.getMethod(name,types).invoke(value,args);}
        catch(InvocationTargetException error){Throwable cause=error.getCause();if(cause instanceof Exception){throw (Exception)cause;}throw error;}
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static void rejectFile(Path directory,JsonObject json,ExecutionPlan current,String name)throws Exception {
        Path path=directory.resolve(name+".json");Files.write(path,json.toString().getBytes(StandardCharsets.UTF_8));
        reject(()->StationBindings.read(path,current,"world","new",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),
                Collections.singletonList(FurnaceSelection.fromCapturedPlan(current))));
    }
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception{try{action.run();}catch(IllegalArgumentException|java.io.IOException expected){checks++;return;}throw new AssertionError("应拒绝布局漂移、旧schema扩权或无效槽");}
}
