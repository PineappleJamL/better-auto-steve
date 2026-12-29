package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

/** 配置图只显示已保存流体用途，不把视觉位置占位转换为物品槽授权。 */
public final class FluidConfigurationGraphTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private FluidConfigurationGraphTest() { }
    public static void main(String[] args){
        ExecutionPlan plan=plan(false);
        StationBindings blank=StationBindings.empty(plan,"world","episode",PLAYER,0);
        LogisticsConfigurationGraph empty=LogisticsConfigurationGraph.from(blank);
        check(empty.nodes.isEmpty()&&empty.edges.isEmpty(),"未配置的流体端口不产生节点或连线");
        GenericFluidPort.Address tank=address(1,0),tankOtherSide=address(1,4),machine=address(5,1);
        StationBindings configured=blank.putFluidPort(0,Role.SOURCE,WATER,tank)
                .putFluidPort(0,Role.SOURCE,WATER,tankOtherSide)
                .putFluidPort(0,Role.INPUT,WATER,machine)
                .putFluidPort(0,Role.OUTPUT,STEAM,address(5,2))
                .putFluidPort(1,Role.INPUT,STEAM,address(5,4))
                .putFluidPort(1,Role.OUTPUT,WATER,address(5,5));
        Map<String,Object> before=configured.toData();
        LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from(configured);
        LogisticsConfigurationGraph.Node source=graph.node(LogisticsConfigurationGraph.fluidSourceId(tank));
        check(graph.nodes.size()==3&&source!=null&&!source.missing,"同物理储液来源跨面合成一个共享仓储节点");
        check(source.kind==LogisticsConfigurationGraph.Kind.STORAGE&&source.endpoint.adapter.equals("fluid-api"),"来源只以流体位置投影展示");
        LogisticsConfigurationGraph.Node a=graph.node("recipe:0"),b=graph.node("recipe:1");
        check(a.kind==LogisticsConfigurationGraph.Kind.MACHINE&&b.kind==LogisticsConfigurationGraph.Kind.MACHINE&&!a.missing&&!b.missing,"仅流体接口配置的机器不再误画成缺项");
        check(graph.shared(a)&&graph.shared(b)&&a.sharedObject.equals(b.sharedObject),"同机不同流体用途仍可识别共机");
        check(edge(graph,source.id,a.id).items.equals(Collections.singletonList(WATER)),"来源连线只携带该节点材料完整流体身份");
        check(edge(graph,source.id,b.id)==null,"来源不因显示共享扩权给另一流体消费者");
        check(edge(graph,a.id,b.id).items.equals(Collections.singletonList(STEAM)),"原树上游产物直接连下游，未插入接收容器");
        check(a.column<b.column&&source.column==0,"流体继续沿原自动列布局显示");
        check(before.equals(configured.toData())&&configured.bindings.isEmpty()&&configured.genericMachines.isEmpty(),"投影不写入物品槽、库存机器或扩大绑定");
        check(graph.nodes.stream().noneMatch(n->n.id.startsWith("receiver:")),"图中没有接收容器");
        StationBindings scope=StationBindings.empty(plan.selectConfiguredNodes(Collections.singletonList(0)),"world","episode",PLAYER,0)
                .putFluidPort(0,Role.INPUT,WATER,machine).putFluidPort(0,Role.OUTPUT,STEAM,address(5,2));
        LogisticsConfigurationGraph scoped=LogisticsConfigurationGraph.from(scope);
        check(scoped.node("recipe:1")==null&&edge(scoped,"recipe:0","recipe:1")==null,"没有配置的流体端口不进入关系图");
        check(scope.plan.configuredNodeIds.equals(Collections.singletonList(0)),"完整显示不改变冻结执行范围");
        StationBindings mixed=StationBindings.empty(plan(true),"world","episode",PLAYER,0).putFluidPort(0,Role.SOURCE,WATER,tank)
                .putFluidPort(0,Role.OUTPUT,STEAM,address(5,2));
        LogisticsConfigurationGraph material=LogisticsConfigurationGraph.from(mixed);
        check(material.node("storage:missing")==null,"未配置物品仓储时只显示真实的流体来源");
        check(edge(material,LogisticsConfigurationGraph.fluidSourceId(tank),"recipe:0").items.equals(Collections.singletonList(WATER)),"流体来源不被误连为物品dust来源");
        Endpoint inventory=Endpoint.inventory("world",0,1,4,2,27,0,1);
        StationBindings dual=mixed.putStorageContainer(inventory,27);
        LogisticsConfigurationGraph dualGraph=LogisticsConfigurationGraph.from(dual);
        LogisticsConfigurationGraph.Node itemSource=dualGraph.node("storage:"+inventory.physicalInventoryId());
        LogisticsConfigurationGraph.Node fluidSource=dualGraph.node(LogisticsConfigurationGraph.fluidSourceId(tank));
        check(itemSource!=null&&fluidSource==null&&dualGraph.sharedStorageOnly().nodes.size()==1,
                "整仓双接口按物理位置只提供一个删除入口");
        check(dualGraph.edges.size()==1&&edge(dualGraph,itemSource.id,"recipe:0").items.equals(Arrays.asList("dust",WATER)),
                "同一条仓储连接保留物品及原有流体身份");
        ConfigurationDraft.Marker marker=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,1);
        StationBindings deleted=dual.removeStorageContainer(marker);
        check(LogisticsConfigurationGraph.from(deleted).sharedStorageOnly().nodes.isEmpty()
                &&deleted.fluidBindings.size()==1&&deleted.fluidBindings.get(0).role==Role.OUTPUT,
                "整仓点一次删除同时撤销物品和流体来源，不撤销机器用途");
        StationBindings dynamic=blank.putFluidStore(tank).putStorageContainer(inventory,27);
        check(LogisticsConfigurationGraph.from(dynamic).sharedStorageOnly().nodes.size()==1,
                "动态纯罐锚点和同址整仓也合并");
        StationBindings legacy=mixed.replaceSlots(0,Role.SOURCE,inventory,27,Collections.singletonList(2));
        LogisticsConfigurationGraph split=LogisticsConfigurationGraph.from(legacy);
        check(!legacy.sharedStorage&&split.sharedStorageOnly().nodes.size()==2
                &&edge(split,itemSource.id,"recipe:0").items.equals(Collections.singletonList("dust"))
                &&edge(split,LogisticsConfigurationGraph.fluidSourceId(tank),"recipe:0").items.equals(Collections.singletonList(WATER)),
                "旧逐槽来源与独立流体授权分卡保留");
        StationBindings itemRemoved=legacy.removeStorageNode(marker,false);
        StationBindings tankRemoved=legacy.removeStorageNode(marker,true);
        check(itemRemoved.bindings.isEmpty()&&itemRemoved.fluidBindings.size()==2,
                "删除逐槽来源不撤销同址独立流体来源");
        check(tankRemoved.bindings.size()==1&&tankRemoved.bindings.get(0).endpoint.slot==2
                &&tankRemoved.fluidBindings.size()==1&&tankRemoved.fluidBindings.get(0).role==Role.OUTPUT,
                "删除独立流体卡片保留同址逐槽取料授权和机器用途");
        check(LogisticsConfigurationGraph.from(configured).nodes.get(0).id.equals(graph.nodes.get(0).id),"同配置流体来源ID稳定");
        System.out.println("FluidConfigurationGraphTest: "+checks+" checks passed");
    }
    private static LogisticsConfigurationGraph.Edge edge(LogisticsConfigurationGraph graph,String from,String to){for(LogisticsConfigurationGraph.Edge e:graph.edges){if(e.from.equals(from)&&e.to.equals(to)){return e;}}return null;}
    private static GenericFluidPort.Address address(int x,int side){return new GenericFluidPort.Address("world",0,x,4,2,side);}
    private static ExecutionPlan plan(boolean items){
        ExecutionPlan.Node a=new ExecutionPlan.Node(0,"make-steam",STEAM,1000,1000,items?Collections.singletonMap("dust",1L):Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(WATER,1000L),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan.Node b=new ExecutionPlan.Node(1,"make-water",WATER,1000,1000,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(STEAM,1000L),Collections.singletonList(0),true,ExecutionPlan.OutputKind.FLUID_MB);
        return ExecutionPlan.compile("graph",Arrays.asList(a,b),Collections.singletonList(1));
    }
    private static void check(boolean value,String why){checks++;if(!value){throw new AssertionError(why);}}
}
