package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.TaskRuntime;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 同一完整计划下工作台与通用机器配置不可分裂或借用对方节点资格。 */
public final class MixedStationBindingsTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private MixedStationBindingsTest() { }
    public static void main(String[] args)throws Exception {
        ExecutionPlan plan=plan("mixed");WorkbenchSelection bench=bench(plan);GenericMachineSelection machine=GenericMachineSelection.fromCapturedNode(plan,0);
        Endpoint pool=Endpoint.inventory("world",0,1,4,1,54,0,1),input=Endpoint.inventory("world",0,3,4,1,72,0,1),output=Endpoint.inventory("world",0,3,4,1,72,0,0),
                table=Endpoint.block("world",0,2,4,1,"minecraft-workbench",1,0,-1);
        MachineInputConfiguration edit=MachineInputConfiguration.empty(plan,0).assign(17,"mid").assign(71,"ore");
        StationBindings bindings=StationBindings.empty(plan,"world","episode",PLAYER,0).putWorkbench(bench,table)
                .putMachineConfiguration(machine,input,output,72,Arrays.asList(17,71),Collections.singletonList(6),edit,Collections.singleton(6))
                .putStorageContainer(pool,54).replaceSlots(1,Role.DEPOSIT,pool,54,Collections.singletonList(52))
                .replaceSlots(0,Role.DEPOSIT,pool,54,Collections.singletonList(53));
        check(bindings.workbenches.size()==1&&bindings.genericMachines.size()==1,"同计划不同节点保两类站点");
        TaskConfiguration configured=bindings.logisticsConfiguration();
        check(configured.bindingsFor(1,Role.INPUT).get(0).toData().equals(table.toData())
                &&configured.bindingsFor(1,Role.OUTPUT).get(0).toData().equals(table.toData()),"工作台角色是同一真实虚拟站点");
        check(configured.bindingsFor(0,Role.INPUT).get(1).slot==71&&configured.bindingsFor(0,Role.OUTPUT).get(0).side==0,"机器完整布局及独立输出面不变");
        check(configured.bindingsFor(1,Role.BACKPACK).size()==36&&configured.bindingsFor(0,Role.BACKPACK).size()==36,"两节点同一完整主背包");
        check(bindings.logisticsInputs().size()==1&&bindings.logisticsInputs().get(0).node.id==0,"机器编辑列表不为工作台伪造输入预算");
        List<TaskRuntime.WorkbenchPermit> permits=bindings.mixedWorkbenchPermits();
        check(bindings.hasMixedRoutes()&&permits.size()==1&&permits.get(0).nodeId==1&&permits.get(0).grid.equals(bench.grid),"混合许可只含工作台节点原九格");
        check(configured.bindingsFor(1,Role.DEPOSIT).get(0).physicalSlotId().equals(configured.bindingsFor(0,Role.SOURCE).get(52).physicalSlotId()),
                "显式中间成品存回共享池，下一节点来源自然含同物理槽");
        reject(bindings::executionConfiguration);reject(bindings::workbenchPermits);
        GenericMachineSelection sameNode=GenericMachineSelection.fromCapturedNode(plan,1);
        reject(()->bindings.putMachineConfiguration(sameNode,input,72,Arrays.asList(6,17),MachineInputConfiguration.empty(plan,1).assign(17,"base"),Collections.singleton(6)));
        Path directory=Paths.get("build/reports/mixed-station-bindings-author");Files.createDirectories(directory);Path file=StationBindings.write(directory,bindings);
        ExecutionPlan fresh=plan("fresh");WorkbenchSelection freshBench=bench(fresh);GenericMachineSelection freshMachine=GenericMachineSelection.fromCapturedNode(fresh,0);
        StationBindings restored=StationBindings.read(file,fresh,"world","next",PLAYER,0,Collections.singletonList(freshBench),Collections.<FurnaceSelection>emptyList(),Collections.singletonList(freshMachine));
        check(restored.toData().get("baseSchema").equals(6)&&restored.hasMixedRoutes(),"schema6保存两种站点而不升级WAL");
        check(restored.logisticsConfiguration().toData().equals(configured.toData())&&restored.mixedWorkbenchPermits().get(0).grid.equals(bench.grid),"新快照恢复同完整配置与工作台九格");
        reject(()->StationBindings.read(file,fresh,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),Collections.singletonList(freshMachine)));
        reject(()->StationBindings.read(file,fresh,"world","next",PLAYER,0,Collections.singletonList(freshBench),Collections.<FurnaceSelection>emptyList(),Collections.<GenericMachineSelection>emptyList()));
        check(ConfigurationClient.matchingTreePlan(plan,plan)&&!ConfigurationClient.matchingTreePlan(plan,fresh),"统一同树验证仍要求快照身份，不偷换当前计划");
        check(ConfigurationClient.matchingRouteChoices(Collections.singletonList(bench),Collections.singletonList(machine),Collections.singletonList(freshBench),Collections.singletonList(freshMachine)),
                "同原生路线与九格重新捕获后可核同种类节点");
        check(!ConfigurationClient.matchingRouteChoices(Collections.singletonList(bench),Collections.singletonList(machine),Collections.<WorkbenchSelection>emptyList(),Collections.singletonList(freshMachine)),
                "同树验证不能遗漏工作台子集");
        try{bindings.mixedWorkbenchPermits().clear();throw new AssertionError("permits mutable");}catch(UnsupportedOperationException expected){checks++;}
        backpackConfiguration(plan,bench,machine,pool,input,output,table,edit);
        sparseConfiguration();
        legacyShapelessCandidates(table);
        System.out.println("MixedStationBindingsTest: "+checks+" checks passed");
    }
    private static void legacyShapelessCandidates(Endpoint table)throws Exception {
        String tool="23:gregtech:gt.metatool.01:12:null";
        String otherTool="23:gregtech:gt.metatool.01:14:null";
        Map<String,Long> inputs=new LinkedHashMap<>();
        inputs.put("base",1L);inputs.put(tool,1L);
        List<String> grid=Arrays.asList("base",tool,null,null,null,null,null,null,null);
        java.util.Set<String> materials=new java.util.HashSet<>(Arrays.asList("base","alternate"));
        java.util.Set<String> tools=new java.util.HashSet<>(Arrays.asList(tool,otherTool));
        for (String type:Arrays.asList("ShapedRecipeHandler","ShapelessRecipeHandler")) {
            String key="{\"handlerName\":\"codechicken.nei.recipe."+type+"\"}";
            ExecutionPlan.Node node=new ExecutionPlan.Node(0,key,"result",1,1,inputs,Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("legacy",Collections.singletonList(node),Collections.singletonList(0));
            WorkbenchSelection selection=WorkbenchSelection.select(node,grid,Arrays.asList(
                    new WorkbenchSelection.Material("base",Arrays.asList("base","alternate"),"base",materials,false),
                    new WorkbenchSelection.Material(tool,Arrays.asList(tool,otherTool),tool,tools,true)),
                    Arrays.asList(materials,tools,null,null,null,null,null,null,null));
            TaskRuntime.WorkbenchPermit permit=StationBindings.empty(plan,"world","episode",PLAYER,0).putWorkbench(selection,table)
                    .backpackExecutionBindings().backpackWorkbenchPermits().get(0);
            boolean shaped="ShapedRecipeHandler".equals(type);
            check(permit.candidates.get(0).contains("alternate")==shaped,"旧无序任务只授权原材料身份，有序保留逐格候选");
            check(permit.candidates.get(3).contains(org.betterautosteve.task.WorkbenchTransaction.toolCandidateKey(otherTool))==shaped,
                    "旧无序任务不扩展到其它工具种类");
            check(permit.candidates.get(3).contains(org.betterautosteve.task.WorkbenchTransaction.toolCandidateKey(tool))
                    &&selection.candidates.get(0).contains("alternate"),"旧工具损耗可续用，串行仍使用完整捕获");
        }
    }
    private static void backpackConfiguration(ExecutionPlan plan,WorkbenchSelection bench,GenericMachineSelection machine,
            Endpoint oldReceiver,Endpoint input,Endpoint output,Endpoint table,MachineInputConfiguration edit)throws Exception {
        StationBindings empty=StationBindings.empty(plan,"world","episode",PLAYER,0);
        StationBindings historical=empty.replaceSlots(0,Role.DEPOSIT,oldReceiver,54,Collections.singletonList(53))
                .replaceSlots(0,Role.SOURCE,oldReceiver,54,Collections.singletonList(0));
        reject(historical::backpackExecutionBindings);
        StationBindings workbench=historical.putWorkbench(bench,table);
        Map<String,Object> saved=workbench.toData();
        StationBindings frozen=workbench.backpackExecutionBindings();
        TaskConfiguration configuration=frozen.backpackConfiguration();
        check(frozen.plan.configuredNodeIds.equals(Collections.singletonList(1))&&frozen.plan.treeSteps.size()==2,
                "背包执行范围仅授实际工作台节点，保留未执行的完整原树");
        check(configuration.backpackOutput&&configuration.bindingsFor(1,Role.BACKPACK).size()==36
                &&configuration.bindingsFor(1,Role.SOURCE).isEmpty()&&configuration.bindingsFor(1,Role.DEPOSIT).isEmpty(),
                "只有背包也可以执行已配置工作台");
        check(frozen.bindings.isEmpty()&&saved.equals(workbench.toData()),"旧收货与其他步骤来源不进入执行配置，旧存档可继续读取");
        check(frozen.backpackMachineInputs().isEmpty()&&frozen.backpackWorkbenchPermits().get(0).nodeId==1,"纯工作台许可从同一配置展开");
        Map<String,Object> state=new LinkedHashMap<String,Object>();
        state.put("hostState","READY");state.put("worldKey","world");state.put("episode","episode");
        state.put("playerUuid",PLAYER);state.put("dimension",0);
        check(TaskControlClient.directReason(workbench,plan,state,true,"").isEmpty(),"合成树开始入口接受仅配置工作台的路线");

        StationBindings mixed=empty.putWorkbench(bench,table)
                .putMachineConfiguration(machine,input,output,72,Arrays.asList(17,71),Collections.singletonList(6),edit,Collections.singleton(6))
                .backpackExecutionBindings();
        TaskConfiguration mixedConfiguration=mixed.backpackConfiguration();
        check(mixedConfiguration.backpackOutput&&mixedConfiguration.bindingsFor(0,Role.SOURCE).isEmpty()
                &&mixedConfiguration.bindingsFor(0,Role.DEPOSIT).isEmpty()&&mixedConfiguration.bindingsFor(1,Role.DEPOSIT).isEmpty(),
                "无外部来源与接收配置时可冻结混合任务，工作台产物经背包供给机器");
        check(mixed.backpackMachineInputs().get(0).node.id==0&&mixed.backpackWorkbenchPermits().get(0).nodeId==1
                &&mixedConfiguration.bindingsFor(0,Role.OUTPUT).get(0).side==0,"背包模式保留输入许可、工作台原配方和机器输出面");
    }
    private static void sparseConfiguration()throws Exception {
        ExecutionPlan first=sparsePlan("sparse-original"),fresh=sparsePlan("sparse-restored");
        WorkbenchSelection original=sparseBench(first),replacement=sparseBench(fresh);
        Endpoint table=Endpoint.block("world",0,2,4,1,"minecraft-workbench",1,0,-1),pool=Endpoint.inventory("world",0,1,4,1,54,0,1),
                input=Endpoint.inventory("world",0,3,4,1,72,0,1),output=Endpoint.inventory("world",0,3,4,1,72,0,0);
        GenericMachineSelection machine=GenericMachineSelection.fromCapturedNode(first,0);
        StationBindings configured=StationBindings.empty(first,"world","episode",PLAYER,0).putWorkbench(original,table)
                .putMachineConfiguration(machine,input,output,72,Collections.singletonList(17),Collections.singletonList(6),
                        MachineInputConfiguration.empty(first,0).assign(17,"mid"),Collections.singleton(6))
                .putStorageContainer(pool,54).replaceSlots(1,Role.DEPOSIT,pool,54,Collections.singletonList(52))
                .replaceSlots(0,Role.DEPOSIT,pool,54,Collections.singletonList(53));
        check(configured.mixedWorkbenchPermits().get(0).grid.equals(Arrays.asList("base",null,null,null,null,null,null,"base",null)),
                "稀疏正规九格配置保留明确空位，不要求无效填满九格");
        Path temporary=Paths.get("build/reports/sparse-station-bindings-test");Files.createDirectories(temporary);
        Path file=StationBindings.write(Files.createTempDirectory(temporary,"state-"),configured);
        StationBindings restored=StationBindings.read(file,fresh,"world","new-episode",PLAYER,0,Collections.singletonList(replacement),
                Collections.<FurnaceSelection>emptyList(),Collections.singletonList(GenericMachineSelection.fromCapturedNode(fresh,0)));
        check(restored.mixedWorkbenchPermits().get(0).grid.equals(original.grid)
                &&restored.logisticsConfiguration().toData().equals(configured.logisticsConfiguration().toData()),
                "正式schema6保存与新快照恢复保留稀疏九格和全部机器/仓储授权");
        WorkbenchSelection wrong=WorkbenchSelection.select(fresh.steps.get(0).node,Arrays.asList("base",null,null,null,null,null,"base",null,null),
                Collections.singletonList(new WorkbenchSelection.Material("base",Collections.singletonList("base"),"base")));
        reject(()->StationBindings.read(file,fresh,"world","new-episode",PLAYER,0,Collections.singletonList(wrong),
                Collections.<FurnaceSelection>emptyList(),Collections.singletonList(GenericMachineSelection.fromCapturedNode(fresh,0))));
    }
    private static ExecutionPlan sparsePlan(String snapshot){
        return ExecutionPlan.compile(snapshot,Arrays.asList(new ExecutionPlan.Node(0,"machine-key","product",1,1,Collections.singletonMap("mid",1L),
                Collections.<String,Long>emptyMap(),Collections.singletonList(1),true),new ExecutionPlan.Node(1,"workbench-key","mid",1,1,
                Collections.singletonMap("base",2L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
    }
    private static WorkbenchSelection sparseBench(ExecutionPlan plan)throws Exception {
        return WorkbenchSelection.select(plan.steps.get(0).node,Arrays.asList("base",null,null,null,null,"base",null,null,null),
                Collections.singletonList(new WorkbenchSelection.Material("base",Collections.singletonList("base"),"base")));
    }
    private static ExecutionPlan plan(String snapshot){Map<String,Long> inputs=new LinkedHashMap<String,Long>();inputs.put("mid",1L);inputs.put("ore",1L);
        return ExecutionPlan.compile(snapshot,Arrays.asList(new ExecutionPlan.Node(0,"machine-key","product",1,1,inputs,Collections.<String,Long>emptyMap(),Collections.singletonList(1),true),
                new ExecutionPlan.Node(1,"workbench-key","mid",1,1,Collections.singletonMap("base",9L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));}
    private static WorkbenchSelection bench(ExecutionPlan plan)throws Exception {ExecutionPlan.Node node=plan.steps.get(0).node;
        return WorkbenchSelection.select(node,Collections.nCopies(9,"base"),Collections.singletonList(new WorkbenchSelection.Material("base",Collections.singletonList("base"),"base")));}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception {checks++;try{action.run();}catch(IllegalArgumentException|java.io.IOException expected){return;}throw new AssertionError("错节点或缺当前路线资格应拒绝");}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
