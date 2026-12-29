package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.util.Arrays;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.Map;

/** 配置图只显示已配置对象，执行前的缺项仍由任务入口核验。 */
public final class LogisticsConfigurationGraphTest {
    private static int checks;
    public static void main(String[] args)throws Exception{
        ExecutionPlan plan=plan();
        StationBindings bindings=StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0);
        LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from(bindings);
        check(graph.nodes.isEmpty()&&graph.edges.isEmpty(),"空配置不生成配方或仓储占位");
        StationBindings pending=bindings.addUnboundNode(StationBindings.UnboundKind.STORAGE)
                .addUnboundNode(StationBindings.UnboundKind.MACHINE);
        LogisticsConfigurationGraph pendingGraph=LogisticsConfigurationGraph.from(pending);
        LogisticsConfigurationGraph.Node machinePending=pendingGraph.node(pending.unboundNodes.get(1).id);
        check(pendingGraph.nodes.size()==2&&pendingGraph.edges.isEmpty()&&machinePending.missing
                &&machinePending.endpoint==null&&machinePending.kind==LogisticsConfigurationGraph.Kind.MACHINE,
                "未绑定节点有图上身份但没有物理端点或连线");
        ConfigurationGraphLayout pendingLayout=ConfigurationGraphLayout.create(pendingGraph,480,240,2);
        ConfigurationGraphLayout.Rect delete=pendingLayout.deleteRect(machinePending);
        check(pendingLayout.hit(delete.x+1,delete.y+1).kind==ConfigurationGraphLayout.HitKind.DELETE,
                "未绑定节点也可以直接删除");

        Map<String,Object> before=bindings.toData();
        Endpoint machine=Endpoint.inventory("world",0,7,4,2,3,0,2),box=Endpoint.inventory("world",0,1,4,2,27,0,5);
        StationBindings configured=machine(bindings,0,machine,"ore");
        configured=machine(configured,1,machine,"ingot").putStorageContainer(box,27)
                .replaceSlots(1,Role.DEPOSIT,box,27,Arrays.asList(1,2));
        Map<String,Object> configuredBefore=configured.toData();
        LogisticsConfigurationGraph populated=LogisticsConfigurationGraph.from(configured);
        check(populated.nodes.size()==3,"同机两配方独立显示，旧接收配置不进入视图");
        LogisticsConfigurationGraph.Node a=populated.node("recipe:0"),b=populated.node("recipe:1");
        check(edge(populated,a.id,b.id)&&a.column<b.column,"已配置的依赖保持加工方向");
        StationBindings withPending=configured.addUnboundNode(StationBindings.UnboundKind.MACHINE)
                .addUnboundNode(StationBindings.UnboundKind.STORAGE);
        LogisticsConfigurationGraph singleRow=LogisticsConfigurationGraph.from(withPending);
        String pendingId=withPending.unboundNodes.get(1).id;
        StationBindings reordered=withPending.withGraphOrder(singleRow.move(pendingId,0));
        Path orderFile=StationBindings.write(Files.createTempDirectory(Paths.get("build"),"ordered-graph-"),reordered);
        StationBindings reopenedOrder=StationBindings.read(orderFile,plan,"world","episode",
                "00000000-0000-0000-0000-000000000001",0,Collections.emptyList(),Collections.emptyList(),
                Arrays.asList(GenericMachineSelection.fromCapturedNode(plan,0),GenericMachineSelection.fromCapturedNode(plan,1)));
        check(LogisticsConfigurationGraph.from(reopenedOrder).nodes.get(0).id.equals(pendingId)
                &&reopenedOrder.graphOrder.equals(reordered.graphOrder),"保存和重开保留改过的节点顺序");
        for(int index=0;index<singleRow.nodes.size();index++){
            LogisticsConfigurationGraph.Node entry=singleRow.nodes.get(index);
            check(entry.column==index&&entry.row==0,"已绑定和未绑定节点共用一行，列号连续");
        }
        check(a!=b&&a.endpoint.toData().equals(b.endpoint.toData())&&a.sharedObject.equals(b.sharedObject),"同机配方节点保持独立与共机标记");
        check(populated.shared(a)&&populated.shared(b),"共机关系可直接显示");
        check(a.output.equals("ingot")&&b.output.equals("plate"),"展示原节点产物而非覆盖路线身份");
        LogisticsConfigurationGraph.Node source=populated.node("storage:"+box.physicalInventoryId());
        check(source!=null&&!populated.shared(source)&&populated.node("receiver:1:"+box.physicalInventoryId())==null,
                "仓储箱只显示取料用途");
        check(!a.missing&&!b.missing&&!source.missing,"已保存对象不画成缺项");
        check(before.equals(bindings.toData())&&configuredBefore.equals(configured.toData()),"投影不改原配置、revision、范围或数量");
        StationBindings subset=machine(bindings,0,machine,"ore");
        LogisticsConfigurationGraph partial=LogisticsConfigurationGraph.from(subset);
        check(partial.node("receiver:0:missing")==null,"单独加工的产物同样回背包");
        check(partial.node("recipe:1")==null&&subset.configuredNodeIds().equals(Collections.singletonList(0)),"删除或未配置的机器不显示，执行范围保持原值");
        StationBindings frozenScope=StationBindings.empty(plan.selectConfiguredNodes(Collections.singletonList(0)),"world","episode","00000000-0000-0000-0000-000000000001",0);
        check(LogisticsConfigurationGraph.from(frozenScope).nodes.isEmpty(),"冻结的执行范围不能凭空生成配置对象");
        StationBindings removed=configured.removeNodeStation(0);
        check(LogisticsConfigurationGraph.from(removed).node("recipe:0")==null,"仍有其他节点时，删除的机器也立即消失");
        StationBindings cleared=removed.removeNodeStation(1).removeStorageContainer(
                new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,box.x,box.y,box.z,box.side));
        check(ConfigurationClient.canSaveBindings(cleared),"删完最后一个节点仍能保存");
        java.nio.file.Path saved=StationBindings.write(java.nio.file.Files.createTempDirectory(
                java.nio.file.Paths.get("build"),"empty-graph-"),cleared);
        StationBindings reopened=StationBindings.read(saved,plan,"world","episode","00000000-0000-0000-0000-000000000001",0,Collections.emptyList());
        LogisticsConfigurationGraph restored=LogisticsConfigurationGraph.from(reopened);
        check(restored.nodes.isEmpty()&&restored.edges.isEmpty()&&reopened.backpackConfiguredNodeIds().isEmpty(),"真实保存、重开后仍为空图");
        check(LogisticsConfigurationGraph.from(configured).nodes.get(0).id.equals(populated.nodes.get(0).id),"同配置投影位置与ID稳定");
        StationBindings legacy=machine(subset,1,machine,"ingot").replaceSlots(0,Role.SOURCE,box,27,Collections.singletonList(0))
                .replaceSlots(1,Role.SOURCE,box,27,Collections.singletonList(1));
        LogisticsConfigurationGraph legacyGraph=LogisticsConfigurationGraph.from(legacy);int sourceCount=0;
        for(LogisticsConfigurationGraph.Node node:legacyGraph.nodes){if(node.kind==LogisticsConfigurationGraph.Kind.STORAGE){sourceCount++;}}
        check(sourceCount==1,"旧逐节点来源槽也按同物理容器同取料用途合为一个节点");
        LogisticsConfigurationGraph.Node legacySource=legacyGraph.nodes.get(0);
        check(edge(legacyGraph,legacySource.id,"recipe:0")&&edge(legacyGraph,legacySource.id,"recipe:1"),"合并显示不丢旧来源各配方归属");
        StationBindings legacyOne=machine(subset,1,machine,"ingot").replaceSlots(0,Role.SOURCE,box,27,Collections.singletonList(0));
        LogisticsConfigurationGraph oneGraph=LogisticsConfigurationGraph.from(legacyOne);
        check(!edge(oneGraph,oneGraph.nodes.get(0).id,"recipe:1"),"旧局部来源不因显示归并而扩大消费者");
        try{populated.nodes.clear();throw new AssertionError("nodes mutable");}catch(UnsupportedOperationException expected){checks++;}
        try{populated.edges.clear();throw new AssertionError("edges mutable");}catch(UnsupportedOperationException expected){checks++;}
        try{populated.edges.get(0).items.clear();throw new AssertionError("edge identities mutable");}catch(UnsupportedOperationException expected){checks++;}
        independentMachineExecutionOrder();
        System.out.println("LogisticsConfigurationGraphTest: "+checks+" checks");
    }
    private static void independentMachineExecutionOrder(){
        ExecutionPlan.Node a=new ExecutionPlan.Node(0,"ore-to-ingot","ingot",1,1,Collections.singletonMap("ore",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node b=new ExecutionPlan.Node(1,"dust-to-plate","plate",1,1,Collections.singletonMap("dust",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan original=ExecutionPlan.compile("independent-machines",Arrays.asList(a,b),Arrays.asList(0,1));
        StationBindings value=StationBindings.empty(original,"world","episode","00000000-0000-0000-0000-000000000001",0);
        value=machine(value,0,Endpoint.inventory("world",0,4,4,2,3,0,2),"ore");
        value=machine(value,1,Endpoint.inventory("world",0,7,4,2,3,0,2),"dust");
        StationBindings sorted=value.withGraphOrder(Arrays.asList("recipe:1","recipe:0"));
        ExecutionPlan frozen=sorted.backpackExecutionBindings().plan;
        check(frozen.orderedConfiguredNodes()&&frozen.steps.get(0).node.id==1,"自动任务冻结玩家排列中的第一台机器");
        check(TaskControlClient.pausePlan(original,frozen.toData()).sameTreeAndScope(frozen),"玩家顺序任务可以从原合成树暂停");
    }

    private static StationBindings machine(StationBindings value,int id,Endpoint endpoint,String input){
        return value.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(value.plan,id),endpoint,3,Arrays.asList(0,2),
                MachineInputConfiguration.empty(value.plan,id).assign(0,input),Collections.singleton(2));
    }
    private static boolean edge(LogisticsConfigurationGraph graph,String from,String to){
        for(LogisticsConfigurationGraph.Edge edge:graph.edges){if(edge.from.equals(from)&&edge.to.equals(to)){return true;}}
        return false;
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static ExecutionPlan plan(){
        ExecutionPlan.Node a=new ExecutionPlan.Node(0,"ore-to-ingot","ingot",1,1,Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan.Node b=new ExecutionPlan.Node(1,"ingot-to-plate","plate",1,1,Collections.singletonMap("ingot",1L),Collections.<String,Long>emptyMap(),Collections.singletonList(0),true);
        return ExecutionPlan.compile("graph-tree",Arrays.asList(a,b),Collections.singletonList(1));
    }
}
