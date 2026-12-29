package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 只验纯配置场景，不能背书原生GL或真实库存。 */
public final class WorldConfigurationOverlayTest {
    private static int checks;
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private WorldConfigurationOverlayTest() { }
    public static void main(String[] args)throws Exception {
        ExecutionPlan plan=plan();StationBindings empty=StationBindings.empty(plan,"world","episode",PLAYER,0);
        WorldConfigurationOverlay.Scene blank=WorldConfigurationOverlay.capture(empty,0,null);
        check(blank.points.isEmpty()&&blank.links.isEmpty(),"空配置不能根据计划猜机器、来源或去向");
        ConfigurationDraft.Marker selected=marker(9);WorldConfigurationOverlay.Scene picked=WorldConfigurationOverlay.capture(empty,0,selected);
        check(picked.points.size()==1&&picked.links.isEmpty()&&picked.points.get(0).x==9,"未绑定选中对象只有边框");
        Endpoint pool=inventory(1,54),machine=inventory(3,72);
        StationBindings configured=empty.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(plan,0),machine,72,
                Arrays.asList(6,71),MachineInputConfiguration.empty(plan,0).assign(71,"raw"),Collections.singleton(6))
                .putStorageContainer(pool,54).replaceSlots(0,Role.DEPOSIT,pool,54,Arrays.asList(52,53));
        WorldConfigurationOverlay.Scene scene=WorldConfigurationOverlay.capture(configured,0,marker(1));
        check(scene.points.size()==2&&scene.links.size()==1,"历史去向槽不产生世界连线");
        check(scene.links.get(0).from.x==1&&scene.links.get(0).to.x==3&&"raw".equals(scene.links.get(0).itemIdentity),"来源到当前已绑机器的方向与材料提示");
        check(scene.points.get(0).label.contains("已选")&&scene.points.get(0).label.contains("仓储")&&!scene.points.get(0).label.contains("去向"),"仓储点保留选择标记与取料用途");
        check(WorldConfigurationOverlay.capture(configured,1,null).links.isEmpty(),"其它节点没有站点时不猜物流关系");
        check(WorldConfigurationOverlay.capture(configured,99,selected).points.size()==1,"未知节点不继承计划级关系");
        check(configured.bindings.size()==2&&configured.storageContainers.size()==1,"捕获不扩槽或修改原纯配置");
        WorldConfigurationOverlay.Scene frozen=scene;
        rejectMutable(()->frozen.points.clear());rejectMutable(()->frozen.links.clear());
        List<WorldConfigurationOverlay.Point> points=new ArrayList<WorldConfigurationOverlay.Point>(scene.points);
        List<WorldConfigurationOverlay.Link> links=new ArrayList<WorldConfigurationOverlay.Link>(scene.links);
        WorldConfigurationOverlay.Scene copy=new WorldConfigurationOverlay.Scene(points,links);points.clear();links.clear();
        check(copy.points.size()==2&&copy.links.size()==1,"场景不持有调用方可变列表");
        StationBindings furnace=empty.putFurnace(FurnaceSelection.fromCapturedNode(plan,0),Endpoint.block("world",0,4,4,1,"minecraft-furnace",1,0,-1))
                .putStorageContainer(pool,54).replaceSlots(0,Role.DEPOSIT,inventory(2,54),54,Collections.singletonList(53));
        WorldConfigurationOverlay.Scene furnaceScene=WorldConfigurationOverlay.capture(furnace,0,null);
        check(furnaceScene.links.size()==1&&!contains(furnaceScene,2),"仅作历史接收的容器不出现在世界标记");
        WorkbenchSelection choice=WorkbenchSelection.select(plan.steps.get(1).node,Arrays.asList("raw",null,null,null,null,null,null,null,null),
                Collections.singletonList(new WorkbenchSelection.Material("raw",Collections.singletonList("raw"),"raw")));
        StationBindings bench=configured.putWorkbench(choice,Endpoint.block("world",0,5,4,1,"minecraft-workbench",1,0,-1))
                .replaceSlots(1,Role.DEPOSIT,pool,54,Collections.singletonList(51));
        WorldConfigurationOverlay.Scene benchScene=WorldConfigurationOverlay.capture(bench,1,null);
        check(benchScene.links.size()==1&&benchScene.links.get(0).to.x==5,"多节点仅显示当前工作台，不连其它已绑机器");
        StationBindings many=configured;
        for(int i=10;i<100;i++){many=many.putStorageContainer(inventory(i,1),1);}
        WorldConfigurationOverlay.Scene bounded=WorldConfigurationOverlay.capture(many,0,marker(150));
        check(bounded.points.size()==64&&bounded.links.size()<=128,"多仓储场景受64点128线预算约束");
        check(bounded.points.get(0).x==150&&contains(bounded,3),"预算先保当前选择与已绑加工站");
        Map<String,Long> materials=new LinkedHashMap<String,Long>();materials.put("raw",1L);materials.put("copper",1L);materials.put("tin",1L);
        ExecutionPlan richPlan=ExecutionPlan.compile("rich",Collections.singletonList(new ExecutionPlan.Node(0,"many-materials","product",1,1,
                materials,Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
        StationBindings rich=StationBindings.empty(richPlan,"world","episode",PLAYER,0).putMachineConfiguration(
                GenericMachineSelection.fromCapturedNode(richPlan,0),machine,72,Arrays.asList(0,1,2,6),
                MachineInputConfiguration.empty(richPlan,0).assign(0,"raw").assign(1,"copper").assign(2,"tin"),Collections.singleton(6));
        for(Endpoint storage:many.storageContainers){rich=rich.putStorageContainer(storage,storage.inventorySlots);}
        WorldConfigurationOverlay.Scene manyLinks=WorldConfigurationOverlay.capture(rich,0,null);
        check(manyLinks.points.size()==64&&manyLinks.links.size()==128,"多材料多仓储实际触及128线硬上限");
        System.out.println("WorldConfigurationOverlayTest: "+checks+" checks");
    }
    private static boolean contains(WorldConfigurationOverlay.Scene scene,int x){for(WorldConfigurationOverlay.Point point:scene.points){if(point.x==x){return true;}}return false;}
    private static ConfigurationDraft.Marker marker(int x){return new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,x,4,1,1);}
    private static Endpoint inventory(int x,int count){return Endpoint.inventory("world",0,x,4,1,count,0,1);}
    private static ExecutionPlan plan(){return ExecutionPlan.compile("snapshot",Arrays.asList(
            new ExecutionPlan.Node(0,"machine","product",1,1,Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true),
            new ExecutionPlan.Node(1,"bench","other",1,1,Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Arrays.asList(0,1));}
    private static void rejectMutable(Runnable operation){try{operation.run();throw new AssertionError("场景列表必须不可变");}catch(UnsupportedOperationException expected){checks++;}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
