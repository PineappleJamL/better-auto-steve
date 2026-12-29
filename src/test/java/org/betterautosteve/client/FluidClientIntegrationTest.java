package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 流体配置客户端接线的纯状态验证；不替代原生窗口实机操作。 */
public final class FluidClientIntegrationTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private FluidClientIntegrationTest() { }
    public static void main(String[] args)throws Exception {
        ExecutionPlan plan=plan();StationBindings empty=StationBindings.empty(plan,"world","episode",PLAYER,0);
        StationBindings value=empty.putFluidPort(0,TaskConfiguration.Role.INPUT,WATER,address(1,1))
                .putFluidPort(0,TaskConfiguration.Role.OUTPUT,STEAM,address(1,2))
                .putFluidPort(1,TaskConfiguration.Role.INPUT,WATER,address(2,3))
                .putFluidPort(1,TaskConfiguration.Role.OUTPUT,STEAM,address(2,2))
                .putFluidPort(0,TaskConfiguration.Role.SOURCE,WATER,address(3,4));
        NativeFluidMachineEditor selected=ConfigurationClient.fluidEditor(value,plan.steps.get(0).node,marker(1,5));
        check(selected.side(WATER,false)==1&&selected.side(STEAM,true)==2,"按选中节点与物理位置恢复输入输出访问面");
        NativeFluidMachineEditor other=ConfigurationClient.fluidEditor(value,plan.steps.get(0).node,marker(2,3));
        check(other.side(WATER,false)==-1&&other.side(STEAM,true)==-1&&!other.all(false)&&!other.all(true),"新配置默认指定接口，其他节点不能冒作当前机器配置");
        NativeFluidMachineEditor source=ConfigurationClient.fluidEditor(value,plan.steps.get(0).node,marker(3,4));
        check(source.side(WATER,false)==-1&&source.side(STEAM,true)==-1,"共享SOURCE不是机器INPUT或OUTPUT");
        NativeFluidMachineEditor partial=ConfigurationClient.fluidEditor(empty.putFluidPort(0,TaskConfiguration.Role.INPUT,WATER,address(1,1)),plan.steps.get(0).node,marker(1,1));
        check(partial.side(WATER,false)==1&&partial.side(STEAM,true)==-1,"只恢复已保存的输入访问面");
        ConfigurationDraft draft=ConfigurationDraft.empty("world","episode",PLAYER,0).mark(marker(1,0));
        ConfigurationDraft restored=ConfigurationClient.restoreDraftMarkers(draft,value);
        check(restored.markers.size()==3,"纯流体SOURCE与机器位置均恢复，同坐标输入输出去重");
        check(restored.markers.stream().anyMatch(at->at.x==1)&&restored.markers.stream().anyMatch(at->at.x==2)&&restored.markers.stream().anyMatch(at->at.x==3),"恢复包含全部已保存纯流体坐标");
        check(ConfigurationClient.restoreDraftMarkers(restored,value).markers.size()==3,"重复恢复不产生位置重复");
        Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports")),"fluid-client-integration-");
        StationBindings loaded=StationBindings.read(StationBindings.write(directory,value),plan,"world","next",PLAYER,0,Collections.emptyList(),Collections.emptyList(),Collections.emptyList());
        check(loaded.fluidBindings.size()==value.fluidBindings.size()&&ConfigurationClient.fluidEditor(loaded,plan.steps.get(0).node,marker(1,0)).validate(),"保存重绑新代次后恢复完整机器流体编辑");
        readMatching(value);
        System.out.println("FluidClientIntegrationTest: "+checks+" checks passed");
    }
    private static void readMatching(StationBindings value){
        Map<String,Object> state=new LinkedHashMap<String,Object>();state.put("worldKey","world");state.put("episode","episode");state.put("playerUuid",PLAYER);state.put("dimension",0);
        ConfigurationRead.Request automatic=request(value,-1,true);
        check(ConfigurationClient.matchingRead(automatic,automatic,value,marker(1,5),"token",state,ConfigurationRead.Kind.FLUID),"自动流体请求side=-1接受同位置不同命中面");
        ConfigurationRead.Request explicit=request(value,1,false);
        check(!ConfigurationClient.matchingRead(explicit,explicit,value,marker(1,5),"token",state,ConfigurationRead.Kind.FLUID),"旧显式面请求不放宽为自动面");
        check(ConfigurationClient.matchingRead(explicit,explicit,value,marker(1,1),"token",state,ConfigurationRead.Kind.FLUID),"旧显式面仍接受原命中面");
        check(!ConfigurationClient.matchingRead(automatic,automatic,value,marker(2,5),"token",state,ConfigurationRead.Kind.FLUID),"自动面不放宽物理位置");
        check(!ConfigurationClient.matchingRead(automatic,automatic,value,marker(1,5),"other",state,ConfigurationRead.Kind.FLUID),"自动面不放宽当前配置租约");
        state.put("episode","next");
        check(!ConfigurationClient.matchingRead(automatic,automatic,value,marker(1,5),"token",state,ConfigurationRead.Kind.FLUID),"自动面旧代次结果失效");
    }
    private static ConfigurationRead.Request request(StationBindings value,int side,boolean automatic){return new ConfigurationRead.Request("token","world","episode",PLAYER,value.plan.snapshotId,0,1,4,2,value.revision,ConfigurationRead.Kind.FLUID,side,WATER,true,false,automatic);}
    private static GenericFluidPort.Address address(int x,int side){return new GenericFluidPort.Address("world",0,x,4,2,side);}
    private static ConfigurationDraft.Marker marker(int x,int side){return new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,x,4,2,side);}
    private static ExecutionPlan plan(){return ExecutionPlan.compile("snapshot",Arrays.asList(node(0),node(1)),Arrays.asList(0,1));}
    private static ExecutionPlan.Node node(int id){return new ExecutionPlan.Node(id,"mix"+id,STEAM,1000,1000,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(WATER,1000L),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);}
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
}
