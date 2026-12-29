package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class SerialRecipeEditorTest {
    private static int checks;
    public static void main(String[] args){
        ExecutionPlan.Node first=new ExecutionPlan.Node(0,"machine-one","product",33,4,
                Collections.singletonMap("iron",2L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node second=new ExecutionPlan.Node(1,"machine-two","product",9,1,
                Collections.singletonMap("copper",3L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Arrays.asList(first,second),Arrays.asList(0,1));
        SerialRoute.Node a=new SerialRoute.Node("a",SerialRoute.Kind.ITEM_INPUT,"iron",2,null,null);
        SerialRoute.Node b=new SerialRoute.Node("b",SerialRoute.Kind.ITEM_INPUT,"copper",3,null,null);
        SerialRoute.Node c=new SerialRoute.Node("c",SerialRoute.Kind.ITEM_OUTPUT,"product",4,null,null);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Arrays.asList(a,b,c))
                .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
        route=SerialRecipeEditor.associate(plan,route,0,Arrays.asList("a","c"));
        route=SerialRecipeEditor.associate(plan,route,1,Collections.singletonList("b"));
        check(SerialRecipeEditor.visible(route,0,null).nodes.equals(Arrays.asList(a,c)),"相同产物按具体配方独立显示步骤");
        check(SerialRecipeEditor.visible(route,1,null).nodes.equals(Collections.singletonList(b)),"切配方不混入其它配方的步骤");
        SerialRoute moved=SerialRecipeEditor.move(route,"c",-1);
        check(moved.nodes.equals(Arrays.asList(c,b,a)),"配方内移动不移动另一配方的位置");
        check(moved.recipes.group(0).nodeIds.equals(Arrays.asList("c","a")),"保存的配方步骤顺序同步更新");
        check(SerialRecipeEditor.amount(plan,0,SerialRoute.Kind.ITEM_INPUT,"iron")==2,"输入量只取所选配方单次向量");
        check(SerialRecipeEditor.amount(plan,1,SerialRoute.Kind.ITEM_INPUT,"iron")==0,"其它配方材料不成为本配方可投资源");
        check(SerialRecipeEditor.total(first,2)==18,"只读全树数量按完整配方向上取整");
        check(SerialRecipeEditor.visible(route,0,new SerialRoute.Node("draft",SerialRoute.Kind.ITEM_INPUT,null,0,null,null)).nodes.size()==3,"未保存新节点只出现在当前配方");
        SerialRecipeConfiguration.Group raw=route.recipes.group(0);
        java.util.Map<String,SerialRecipeConfiguration.Capacity> certified=new java.util.LinkedHashMap<>();
        certified.put("slot",SerialRecipeConfiguration.Capacity.item(64,16));
        SerialRoute disk=route.withRecipes(route.recipes.withGroup(raw.withCapacities(certified)));
        check(!SerialEditorDraft.sameRoute(disk,route)&&!SerialEditorDraft.sameRoute(route,disk),"容量认证补齐前后的配置不能误认精确相同");
        check(SerialEditorDraft.sameRoute(disk,disk),"完整认证结果可以精确核对读回");
        identicalRecipeConfigurationIsCopiedIndependently();
        outputCandidatesUseCompleteMachineResults();
        StationBindings oldBindings=StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0)
                .addUnboundNode(StationBindings.UnboundKind.MACHINE).addUnboundNode(StationBindings.UnboundKind.STORAGE);
        LogisticsConfigurationGraph oldGraph=LogisticsConfigurationGraph.from(oldBindings);
        LogisticsConfigurationGraph currentGraph=oldGraph.sharedStorageOnly().withSerialOperations(SerialRecipeEditor.visible(route,0,null));
        check(currentGraph.nodes.stream().allMatch(node->node.kind==LogisticsConfigurationGraph.Kind.STORAGE||node.kind.operation())
                &&oldGraph.nodes.stream().anyMatch(node->node.kind==LogisticsConfigurationGraph.Kind.MACHINE),
                "新配方页隐藏旧机器数量入口但不删除旧配置");
        System.out.println("SerialRecipeEditorTest: "+checks+" checks");
    }
    private static void identicalRecipeConfigurationIsCopiedIndependently(){
        String key="exact-recipe-key";
        ExecutionPlan.Node one=new ExecutionPlan.Node(0,key,"plate",2,1,Collections.singletonMap("ingot",2L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node two=new ExecutionPlan.Node(1,key,"plate",7,1,Collections.singletonMap("ingot",2L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node three=new ExecutionPlan.Node(2,key,"plate",11,1,Collections.singletonMap("ingot",2L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Arrays.asList(one,two,three),Arrays.asList(0,1,2));
        org.betterautosteve.task.TaskConfiguration.Endpoint sourceSlot=
                org.betterautosteve.task.TaskConfiguration.Endpoint.inventory("world",0,1,2,3,16,0,0);
        SerialRoute.Node input=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"ingot",2,sourceSlot,null);
        SerialRoute.Node output=new SerialRoute.Node("receive",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,sourceSlot,null);
        SerialRoute.Node catalyst=new SerialRoute.Node("catalyst",SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
        SerialRecipeConfiguration.Capacity capacity=SerialRecipeConfiguration.Capacity.item(64,16);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,key,Arrays.asList("feed","receive","catalyst"),
                Collections.singletonMap(SerialRecipeConfiguration.itemKey(
                        sourceSlot,"ingot"),capacity));
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Arrays.asList(input,output,catalyst))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)))
                .withCatalystBindings(Collections.singletonList(org.betterautosteve.task.CatalystRouteBindings.Binding.forSlots(
                        0,key,Collections.singletonMap("tool",sourceSlot),"catalyst")));
        SerialRoute copied=SerialRecipeEditor.synchronizeIdenticalRecipes(plan,route,0);
        SerialRecipeConfiguration.Group first=copied.recipes.group(0),second=copied.recipes.group(1);
        SerialRecipeConfiguration.Group third=copied.recipes.group(2);
        check(second!=null&&third!=null&&second.nodeIds.size()==first.nodeIds.size(),"完整相同 recipeKey 自动创建全部独立配置组");
        check(Collections.disjoint(first.nodeIds,second.nodeIds),"同步配置仍使用各自节点 ID");
        check(Collections.disjoint(second.nodeIds,third.nodeIds),"第三个重复组也使用独立节点 ID");
        check(first.capacities.equals(second.capacities)&&first.itemOutputs.equals(second.itemOutputs),"槽位容量与输出绑定完整复制");
        check(copied.nodes.size()==9,"同步组的节点副本均保留在路线中");
        check(copied.catalystBindings.size()==3&&copied.catalystBindings.stream().anyMatch(binding->binding.recipeNodeId==0)
                &&copied.catalystBindings.stream().anyMatch(binding->binding.recipeNodeId==1)
                &&copied.catalystBindings.stream().anyMatch(binding->binding.recipeNodeId==2),
                "同步催化剂时保留源绑定并复制到每个同配方组");
        check(one.target==2&&two.target==7,"同步配置不改写各节点目标数量");
        org.betterautosteve.task.TaskConfiguration.Endpoint changedSlot=
                org.betterautosteve.task.TaskConfiguration.Endpoint.inventory("world",0,4,2,3,16,0,0);
        SerialRoute.Node changed=new SerialRoute.Node(copied.recipes.group(1).nodeIds.get(0),SerialRoute.Kind.ITEM_INPUT,"ingot",2,changedSlot,null);
        SerialRoute edited=copied.withNodes(Arrays.asList(copied.nodes.get(0),copied.nodes.get(1),copied.nodes.get(2),
                changed,copied.nodes.get(4),copied.nodes.get(5),copied.nodes.get(6),copied.nodes.get(7),copied.nodes.get(8)));
        SerialRoute syncedBack=SerialRecipeEditor.synchronizeIdenticalRecipes(plan,edited,1);
        check(syncedBack.nodes.get(0).item.toData().equals(changedSlot.toData()),"从重复配方编辑时反向同步机器与槽位绑定");
        ExecutionPlan.Node similar=new ExecutionPlan.Node(3,"different-key","plate",1,3,
                Collections.singletonMap("ingot",2L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan other=ExecutionPlan.compile("snapshot",Arrays.asList(one,two,three,similar),Arrays.asList(0,1,2,3));
        SerialRoute isolated=SerialRecipeEditor.synchronizeIdenticalRecipes(other,route,0);
        check(isolated.recipes.group(3)==null,"不同 recipeKey 不复用配置");
        ExecutionPlan.Node changedItem=new ExecutionPlan.Node(1,key,"plate",7,1,Collections.singletonMap("dust",2L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node changedFluid=new ExecutionPlan.Node(2,key,"plate",11,1,Collections.singletonMap("ingot",2L),
                Collections.emptyMap(),Collections.singletonMap("water",337L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan alternatives=ExecutionPlan.compile("alternatives",Arrays.asList(one,changedItem,changedFluid),Arrays.asList(0,1,2));
        SerialRoute separate=SerialRecipeEditor.synchronizeIdenticalRecipes(alternatives,route,0);
        check(separate.recipes.groups.size()==1&&separate.nodes.size()==3,
                "同配方键改选物品或流体后不能复制其它输入向量的绑定");
        SerialRoute preserved=SerialRecipeEditor.synchronizeIdenticalRecipes(alternatives,edited,0);
        check(preserved.nodes.get(3).item.toData().equals(changedSlot.toData()),"不同选材的已有绑定不能被同步覆盖");
    }
    private static void outputCandidatesUseCompleteMachineResults(){
        java.util.Map<String,Long> items=new java.util.LinkedHashMap<>();items.put("salt-dust",4L);
        java.util.Map<String,Long> fluids=new java.util.LinkedHashMap<>();fluids.put("ferric-chloride",1000L);fluids.put("chlorine",3000L);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"chemical-recipe","ferric-chloride",1,1000,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.FLUID_MB,true,Collections.emptyMap(),1000,false,
                Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList("ferric-chloride"),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),items,fluids);
        ExecutionPlan plan=ExecutionPlan.compile("chemical-tree",Collections.singletonList(recipe),Collections.singletonList(0));
        java.util.Map<Integer,NeiPlanAdapter.MachineOutputs> outputs=Collections.singletonMap(0,new NeiPlanAdapter.MachineOutputs(items,fluids));
        List<String> fluidCandidates=SerialRecipeEditor.candidateIdentities(plan,0,SerialRoute.Kind.FLUID_OUTPUT,outputs);
        List<String> itemCandidates=SerialRecipeEditor.candidateIdentities(plan,0,SerialRoute.Kind.ITEM_OUTPUT,outputs);
        check(fluidCandidates.equals(Arrays.asList("ferric-chloride","chlorine")),"当前配方流体输出候选包含主产物和所有已核验副产物");
        check(itemCandidates.equals(Collections.singletonList("salt-dust")),"当前配方物品输出候选显示物品副产物");
        check(SerialRecipeEditor.candidate(plan,0,SerialRoute.Kind.FLUID_OUTPUT,outputs,"chlorine").amount==3000L,
                "选择流体副产物时保留NEI每份数量");
        check(SerialRecipeEditor.candidateIdentities(plan,0,SerialRoute.Kind.FLUID_OUTPUT,Collections.emptyMap())
                .equals(Collections.singletonList("ferric-chloride")),"无物化结果时仍只提供树选主产物");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
