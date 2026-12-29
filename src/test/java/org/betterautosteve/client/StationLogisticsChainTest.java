package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 完整多炉配置不得截断节点；同炉复用与跨快照恢复仍逐项核实际输入。 */
public final class StationLogisticsChainTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private StationLogisticsChainTest() { }
    public static void main(String[] args)throws Exception {
        ExecutionPlan plan=plan("chain");
        List<FurnaceSelection> selections=selections(plan);
        check(selections.size()==2&&selections.get(0).plan==plan&&selections.get(1).plan==plan,"资格保留同一完整拓扑计划");
        StationBindings partial=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .addStorageContainer(marker(3));
        partial=put(partial,selections.get(0),0,0);
        final StationBindings missing=partial;
        reject(()->missing.logisticsConfiguration());
        Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/inventory-logistics-chain-station/files")),"saved-");
        Path partialPath=StationBindings.write(directory,partial);
        StationBindings partialRead=read(partialPath,plan,selections);
        check(partialRead.furnaces.size()==1,"不完整编辑可保存恢复，不自动补另节点");
        reject(()->partialRead.logisticsConfiguration());
        for(boolean sharedFurnace:new boolean[]{false,true}) {
            StationBindings configured=put(partial,selections.get(1),2,sharedFurnace?0:1);
            final StationBindings noDeposit=configured;
            reject(()->noDeposit.logisticsConfiguration());
            configured=configured.replaceSlots(0,TaskConfiguration.Role.DEPOSIT,marker(3),Collections.singletonList(1));
            configured=configured.replaceSlots(1,TaskConfiguration.Role.DEPOSIT,marker(3),Collections.singletonList(2));
            TaskConfiguration config=configured.logisticsConfiguration();
            List<MachineInputConfiguration> inputs=configured.logisticsInputs();
            check(inputs.size()==2&&inputs.get(0).node.id==0&&inputs.get(0).actualQuantity(0)==0
                    &&inputs.get(1).node.id==1&&inputs.get(1).actualQuantity(0)==2,"各节点实际0/2不配平且按拓扑传入");
            for(int id=0;id<2;id++) {
                check(config.bindingsFor(id,TaskConfiguration.Role.SOURCE).size()==27,"来源共享池完整展开到当前节点");
                check(config.bindingsFor(id,TaskConfiguration.Role.BACKPACK).size()==36,"每节点绑定同一完整36背包");
                check(config.bindingsFor(id,TaskConfiguration.Role.INPUT).get(0).slot==0
                        &&config.bindingsFor(id,TaskConfiguration.Role.INPUT).get(0).side==1
                        &&config.bindingsFor(id,TaskConfiguration.Role.OUTPUT).get(0).slot==2
                        &&config.bindingsFor(id,TaskConfiguration.Role.OUTPUT).get(0).side==0,"每节点明确原生输入输出及侧面");
            }
            check(config.bindingsFor(0,TaskConfiguration.Role.INPUT).get(0).physicalSlotId()
                    .equals(config.bindingsFor(1,TaskConfiguration.Role.INPUT).get(0).physicalSlotId())==sharedFurnace,"不同节点允许显式复用同一炉");
            StationBindings bounded=configured;
            for(int i=0;i<7;i++){bounded=bounded.addStorageContainer(marker(100+i));}
            check(bounded.logisticsConfiguration().endpoints().size()==(sharedFurnace?254:256),"完整256物理槽边界包含共享背包且同炉只计一次");
            final StationBindings tooWide=bounded.addStorageContainer(marker(107));
            reject(()->tooWide.logisticsConfiguration());
            final StationBindings legacy=configured;
            reject(()->legacy.furnacePermits());
            reject(()->legacy.actualFurnacePermit());
            Path saved=StationBindings.write(directory,configured);
            ExecutionPlan current=plan("current");
            StationBindings restored=read(saved,current,selections(current));
            check(restored.plan==current&&restored.furnaces.size()==2&&restored.logisticsInputs().get(0).actualQuantity(0)==1
                    &&restored.logisticsInputs().get(1).actualQuantity(0)==1,"完整文件重绑当次全计划快照，旧手填的0/2均按当前配方重算为1");
            check(restored.logisticsConfiguration().bindings.size()==config.bindings.size(),"恢复不截断任何节点或角色");
            rejectRead(()->read(saved,current,Collections.singletonList(selections(current).get(0))));
            rejectRead(()->read(saved,current,Arrays.asList(selections(current).get(0),selections(current).get(0))));
            JsonObject json=JsonParser.parseString(new String(Files.readAllBytes(saved),StandardCharsets.UTF_8)).getAsJsonObject();
            json.getAsJsonArray("furnaces").get(1).getAsJsonObject().addProperty("stepNodeId",0);
            Path duplicate=directory.resolve("duplicate-"+sharedFurnace+".json");Files.write(duplicate,json.toString().getBytes(StandardCharsets.UTF_8));
            rejectRead(()->read(duplicate,current,selections(current)));
        }
        System.out.println("StationLogisticsChainTest: "+checks+" checks passed");
    }
    private static StationBindings put(StationBindings value,FurnaceSelection selected,int actual,int station) {
        return value.putFurnaceConfiguration(selected,TaskConfiguration.Endpoint.block("world",0,station,4,5,"minecraft-furnace",1,0,-1),
                MachineInputConfiguration.empty(value.plan,selected.nodeId).assign(0,selected.input).quantity(0,actual),Collections.singleton(2));
    }
    static StationBindings configuredForHost()throws Exception {
        ExecutionPlan plan=plan("host-chain");List<FurnaceSelection> choices=selections(plan);
        StationBindings value=StationBindings.empty(plan,"world","episode",PLAYER,0).addStorageContainer(marker(3));
        for(int i=0;i<choices.size();i++){
            value=put(value,choices.get(i),i==0?0:2,i)
                    .replaceSlots(choices.get(i).nodeId,TaskConfiguration.Role.DEPOSIT,marker(3),Collections.singletonList(i+1));
        }
        return value;
    }
    private static List<FurnaceSelection> selections(ExecutionPlan plan)throws Exception {
        Method method;
        try{method=FurnaceSelection.class.getDeclaredMethod("fromCapturedNode",ExecutionPlan.class,int.class);}
        catch(NoSuchMethodException missing){throw new AssertionError("缺少完整机器树的逐节点配置资格",missing);}
        method.setAccessible(true);List<FurnaceSelection> values=new ArrayList<FurnaceSelection>();
        for(ExecutionPlan.Step step:plan.steps){try{values.add((FurnaceSelection)method.invoke(null,plan,step.node.id));}
            catch(InvocationTargetException wrapped){throw new AssertionError("完整多炉节点资格仍被单根门拒绝",wrapped.getCause());}}
        return values;
    }
    private static StationBindings read(Path path,ExecutionPlan plan,List<FurnaceSelection> choices)throws Exception {
        return StationBindings.read(path,plan,"world","new-episode",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),choices);
    }
    private static ExecutionPlan plan(String snapshot) {
        String handler="{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\",\"stage\":";
        return ExecutionPlan.compile(snapshot,Arrays.asList(
                new ExecutionPlan.Node(0,handler+"0}","mid",1,1,Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true),
                new ExecutionPlan.Node(1,handler+"1}","final",1,1,Collections.singletonMap("mid",1L),Collections.<String,Long>emptyMap(),Collections.singletonList(0),true)),Collections.singletonList(1));
    }
    private static ConfigurationDraft.Marker marker(int x){return new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,x,4,5,1);}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception{try{action.run();throw new AssertionError("不完整或旧单根执行入口应拒绝多节点");}catch(IllegalArgumentException expected){checks++;}}
    private static void rejectRead(Action action)throws Exception{try{action.run();throw new AssertionError("缺失或重复当次节点资格应拒绝恢复");}catch(java.io.IOException expected){checks++;}}
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
}
