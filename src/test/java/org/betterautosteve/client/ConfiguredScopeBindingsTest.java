package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

/** 配置子集必须显式冻结；不把未选上游或下游变成执行授权。 */
public final class ConfiguredScopeBindingsTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    public static void main(String[] args)throws Exception {
        ExecutionPlan.Node upstream=node(0,"raw","ore",Collections.<Integer>emptyList());
        ExecutionPlan.Node middle=node(1,"ingot","raw",Collections.singletonList(0));
        ExecutionPlan.Node downstream=node(2,"pickaxe","ingot",Collections.singletonList(1));
        ExecutionPlan full=ExecutionPlan.compile("scope",Arrays.asList(upstream,middle,downstream),Collections.singletonList(2));
        StationBindings empty=StationBindings.empty(full,"world","episode",PLAYER,0);
        reject(empty);
        WorkbenchSelection choice=WorkbenchSelection.select(middle,Arrays.asList("raw",null,null,null,null,null,null,null,null),Collections.singletonList(new WorkbenchSelection.Material("raw",Collections.singletonList("raw"),"raw")));
        StationBindings partial=empty.putWorkbench(choice,TaskConfiguration.Endpoint.block("world",0,20,4,5,"minecraft-workbench",1,0,-1));
        reject(partial);
        partial=partial.replaceSlots(1,TaskConfiguration.Role.SOURCE,marker(1),Collections.singletonList(0))
                .replaceSlots(1,TaskConfiguration.Role.DEPOSIT,marker(2),Collections.singletonList(0));
        StationBindings scoped=execution(partial);
        check(scoped.plan.steps.size()==1&&scoped.plan.steps.get(0).node==middle,"仅中间节点，原节点目标与依赖不改");
        check(scoped.plan.roots.equals(Collections.singletonList(1)),"中间节点成为执行终端收存");
        check(partial.plan==full&&partial.plan.steps.size()==3,"完整NEI树保留");
        TaskConfiguration config=scoped.executionConfiguration();
        for(TaskConfiguration.Binding binding:config.bindings){check(binding.stepNodeId==1,"未配置上下游不得获得扫描或动作角色");}
        Path directory=Files.createTempDirectory(java.nio.file.Paths.get("build"),"configured-scope-");
        Path saved=StationBindings.write(directory,partial);
        StationBindings restored=StationBindings.read(saved,full,"world","next",PLAYER,0,Collections.singletonList(choice));
        check(execution(restored).plan.steps.size()==1,"保存恢复显式单节点范围");
        Map<String,Object> data=partial.toData();
        check(Integer.valueOf(8).equals(data.get("schema"))&&data.containsKey("executionNodeIds"),"新schema显式保存执行范围");
        com.google.gson.JsonObject json=com.google.gson.JsonParser.parseString(new String(Files.readAllBytes(saved),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        json.getAsJsonArray("executionNodeIds").add(0);
        Path changed=directory.resolve("wrong-scope.json");Files.write(changed,json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        rejectRead(changed,full,choice);
        json.getAsJsonArray("executionNodeIds").remove(1);json.remove("executionNodeIds");json.remove("baseSchema");json.addProperty("schema",1);
        Path old=directory.resolve("legacy-partial.json");Files.write(old,json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));rejectRead(old,full,choice);
        json.add("executionNodeIds",new com.google.gson.JsonArray());
        Path smuggled=directory.resolve("legacy-scope.json");Files.write(smuggled,json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));rejectRead(smuggled,full,choice);
        StationBindings half=partial.replaceSlots(2,TaskConfiguration.Role.DEPOSIT,marker(2),Collections.singletonList(1));reject(half);
        org.betterautosteve.task.MachineInputConfiguration input=org.betterautosteve.task.MachineInputConfiguration.empty(full,1).assign(0,"raw");
        StationBindings machine=empty.putStorageContainer(TaskConfiguration.Endpoint.inventory("world",0,1,4,5,2,0,5),2)
                .putMachineConfiguration(GenericMachineSelection.fromCapturedNode(full,1),TaskConfiguration.Endpoint.inventory("world",0,20,4,5,2,0,1),2,Arrays.asList(0,1),input,Collections.singleton(1))
                .replaceSlots(1,TaskConfiguration.Role.DEPOSIT,TaskConfiguration.Endpoint.inventory("world",0,2,4,5,2,0,5),2,Collections.singletonList(0));
        StationBindings machineScope=execution(machine);
        check(machineScope.plan.steps.size()==1&&machineScope.logisticsInputs().get(0).plan==machineScope.plan,"机器实际输入重绑同一子集计划");
        for(TaskConfiguration.Binding binding:machineScope.logisticsConfiguration().bindings){check(binding.stepNodeId==1,"机器扫描和许可不扩展未配节点");}
        Path machinePath=StationBindings.write(directory,machine);
        StationBindings machineRead=StationBindings.read(machinePath,full,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),Collections.singletonList(GenericMachineSelection.fromCapturedNode(full,1)));
        check(execution(machineRead).plan.steps.size()==1,"通用机器中间节点保存恢复保持独立子集");
        System.out.println("ConfiguredScopeBindingsTest: "+checks+" checks passed");
    }
    private static StationBindings execution(StationBindings value)throws Exception {
        try{return (StationBindings)StationBindings.class.getMethod("executionBindings").invoke(value);}
        catch(InvocationTargetException wrapped){Throwable cause=wrapped.getCause();if(cause instanceof IllegalArgumentException){throw (IllegalArgumentException)cause;}throw wrapped;}
        catch(NoSuchMethodException missing){throw new AssertionError("缺少显式执行子集投影，完整树不能充当整树授权",missing);}
    }
    private static void rejectRead(Path path,ExecutionPlan plan,WorkbenchSelection choice)throws Exception {
        try{StationBindings.read(path,plan,"world","next",PLAYER,0,Collections.singletonList(choice));throw new AssertionError("篡改范围或无局部授权旧文件应拒绝");}
        catch(java.io.IOException expected){checks++;}
    }
    private static void reject(StationBindings value)throws Exception {try{execution(value);throw new AssertionError("缺少配置或来源去向必须拒绝");}catch(IllegalArgumentException expected){checks++;}}
    private static ExecutionPlan.Node node(int id,String output,String input,java.util.List<Integer> dependencies){return new ExecutionPlan.Node(id,"recipe-"+id,output,3,1,Collections.singletonMap(input,1L),Collections.<String,Long>emptyMap(),dependencies,true);}
    private static ConfigurationDraft.Marker marker(int x){return new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,x,4,5,1);}
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
}
