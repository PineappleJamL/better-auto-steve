package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Collections;

/** 配置恢复必须重核完整流体需求，不能只核物品向量与产率。 */
public final class ConfigurationFluidRouteTest {
    private ConfigurationFluidRouteTest(){ }
    public static void main(String[] args){
        ExecutionPlan expected=plan("5:water:null",1000);
        if(ConfigurationClient.matchingTreePlan(expected,plan("5:water:null",999))){throw new AssertionError("流体mB改变必须作废当前配置上下文");}
        if(ConfigurationClient.matchingTreePlan(expected,plan("4:lava:null",1000))){throw new AssertionError("流体完整身份改变必须作废配置");}
        if(!ConfigurationClient.matchingTreePlan(expected,plan("5:water:null",1000))){throw new AssertionError("相同完整树可重新核对");}
        if(!"5:water:null".equals(ConfigurationClient.fluidIdentity(expected.steps.get(0).node,-1))){throw new AssertionError("流体切换保留完整NEI身份");}
        if(!"未知流体".equals(ConfigurationClient.fluidLabel("5:water:null"))){throw new AssertionError("离线缺少游戏名称注册表时显示未知流体，不泄露注册名");}
        if(!"water".equals(GameDisplayNames.fluidRegistryName("5:water:null"))
                ||GameDisplayNames.fluidRegistryName("4:water:null")!=null){throw new AssertionError("显示回退不改变流体身份长度校验");}
        if(!"水".equals(GameDisplayNames.readableName("水","fluid.water","water","未知流体"))
                ||!"未知流体".equals(GameDisplayNames.readableName("fluid.water","fluid.water","water","未知流体"))){throw new AssertionError("流体标签使用可读名称，未翻译语言键回退未知流体");}
        if(!"东面".equals(ConfigurationClient.sideLabel(5))){throw new AssertionError("原Forge侧面含义保持");}
        org.betterautosteve.inventory.GenericFluidPort.Address source=new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,1,4,3,2),
                input=new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,3,4,3,5);
        StationBindings bindings=StationBindings.empty(expected,"world","episode","00000000-0000-0000-0000-000000000001",0)
                .putFluidPort(0,org.betterautosteve.task.TaskConfiguration.Role.SOURCE,"5:water:null",source)
                .putFluidPort(0,org.betterautosteve.task.TaskConfiguration.Role.INPUT,"5:water:null",input);
        WorldConfigurationOverlay.Scene scene=WorldConfigurationOverlay.capture(bindings,0,null);
        if(scene.points.size()!=2||scene.links.size()!=1||!scene.links.get(0).itemIdentity.equals("5:water:null")){throw new AssertionError("世界中显示已配置流体来源到投入端口关系");}
        bindings=bindings.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(expected,0),
                org.betterautosteve.task.TaskConfiguration.Endpoint.inventory("world",0,3,4,3,2,0,5),2,java.util.Arrays.asList(0,1),
                org.betterautosteve.task.MachineInputConfiguration.empty(expected,0),Collections.singleton(1))
                .replaceSlots(0,org.betterautosteve.task.TaskConfiguration.Role.DEPOSIT,
                        org.betterautosteve.task.TaskConfiguration.Endpoint.inventory("world",0,9,4,3,2,0,5),2,Collections.singletonList(0));
        scene=WorldConfigurationOverlay.capture(bindings,0,null);
        if(scene.points.size()!=2||scene.links.size()!=1){throw new AssertionError("仅显示机器和流体来源，历史接收容器不生成连线");}
        WorldConfigurationOverlay.Link fluidLink=scene.links.get(0);
        if(fluidLink.from.x!=1||fluidLink.to.x!=3||!fluidLink.itemIdentity.equals("5:water:null")
                ||!fluidLink.to.label.contains("机器")||!fluidLink.to.label.contains("流体投入")){
            throw new AssertionError("流体连线引用合并后的机器与投入端口");
        }
        System.out.println("ConfigurationFluidRouteTest: 11 checks passed");
    }
    private static ExecutionPlan plan(String identity,long amount){
        return ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","gear",1,1,
                Collections.<String,Long>emptyMap(),Collections.<String,Long>emptyMap(),Collections.singletonMap(identity,amount),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
    }
}
