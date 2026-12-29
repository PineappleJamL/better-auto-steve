package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration.Binding;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.FluidBinding;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 图节点删除只撤销对应配置，不把共用物理对象的其他用途一并删除。 */
public final class StationBindingsNodeRemovalTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001",WATER="5:water:null";
    private static int checks;
    private StationBindingsNodeRemovalTest(){ }
    public static void main(String[] args)throws Exception {
        try{
            StationBindings.class.getMethod("removeNodeStation",int.class);
            StationBindings.class.getMethod("removeReceivingContainer",int.class,Endpoint.class);
        }catch(NoSuchMethodException absent){throw new AssertionError("关系图须能分别删除配方站点及接收用途，不能清空共用对象",absent);}
        sharedMachineAndWorkbench();
        legacySourcePurpose();
        legacyFurnace();
        fluidInput();
        emptyPersistence();
        System.out.println("StationBindingsNodeRemovalTest: "+checks+" checks passed");
    }
    private static void legacySourcePurpose()throws Exception {
        ExecutionPlan plan=ExecutionPlan.compile("legacy-source",Arrays.asList(node(0,"metal","ore",1),node(1,"ore","raw",-1)),Collections.singletonList(0));
        Endpoint box=Endpoint.inventory("world",0,1,4,2,9,0,5),other=Endpoint.inventory("world",0,2,4,2,9,0,5),
                furnace=Endpoint.block("world",0,7,4,2,"minecraft-furnace",1,0,-1);
        List<Integer> visible=Arrays.asList(0,3,8);
        StationBindings value=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .replaceSlots(0,Role.SOURCE,box,9,visible,Collections.singletonList(0))
                .replaceSlots(1,Role.SOURCE,box,9,visible,Collections.singletonList(3))
                .replaceSlots(0,Role.SOURCE,other,9,visible,Collections.singletonList(8))
                .putReceivingConfiguration(0,box,9,visible,SlotSelectionRange.Mode.ALL,Collections.<Integer>emptyList());
        List<FurnaceSelection> choices=Arrays.asList(FurnaceSelection.fromCapturedNode(plan,0),FurnaceSelection.fromCapturedNode(plan,1));
        for(int id=0;id<2;id++){
            value=value.putFurnaceConfiguration(choices.get(id),furnace,
                    MachineInputConfiguration.empty(plan,id).assign(0,id==0?"ore":"raw").quantity(0,id+1),Collections.singleton(2));
        }
        ConfigurationDraft.Marker marker=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,0);
        StationBindings removed=value.removeStorageContainer(marker);int selectedSources=0,otherSources=0;
        for(Binding binding:removed.bindings){
            if(binding.role!=Role.SOURCE){continue;}
            if(binding.endpoint.physicalInventoryId().equals(box.physicalInventoryId())){selectedSources++;}
            if(binding.endpoint.physicalInventoryId().equals(other.physicalInventoryId())){otherSources++;}
        }
        check(selectedSources==0&&otherSources==1,"旧SOURCE图用途删除同物理箱全部配方来源，保其他箱来源");
        check(removed.revision==value.revision+1&&!removed.sharedStorage&&removed.storageContainers.isEmpty(),"旧来源删除只推进一次修订，不升级共享池");
        check(count(removed,0,box)==3&&removed.receivingRange(0,box).mode==SlotSelectionRange.Mode.ALL,"删旧来源保同箱接收用途和显式全部模式");
        check(removed.furnaces.equals(value.furnaces)&&removed.machineInputs.equals(value.machineInputs)&&removed.machineOutputs.equals(value.machineOutputs),"来源红叉不改配方站点及手改投入检测");
        check(value.bindings.size()==6&&value.revision+1==removed.revision,"旧配置不可变且没有多次隐式删除");
        check(removed.removeStorageContainer(marker)==removed,"重复删旧来源为no-op");
        Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports")),"legacy-source-removal-");
        StationBindings restored=StationBindings.read(StationBindings.write(directory,removed),plan,"world","next",PLAYER,0,
                Collections.<WorkbenchSelection>emptyList(),choices);
        check(restored.bindings.size()==4&&restored.receivingRange(0,box).mode==SlotSelectionRange.Mode.ALL&&!restored.sharedStorage,"删除保存读回不复活旧SOURCE，也不丢接收模式");
        StationBindings fixed=value.replaceSlots(0,Role.DEPOSIT,box,9,visible,Collections.singletonList(8)).removeStorageContainer(marker);
        restored=StationBindings.read(StationBindings.write(directory,fixed),plan,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),choices);
        check(fixed.toData().get("schema").equals(8)&&restored.bindings.size()==2&&restored.receivingRange(0,box).mode==SlotSelectionRange.Mode.FIXED,"旧schema8固定去向及其他来源槽精确保留");
    }
    private static void sharedMachineAndWorkbench()throws Exception {
        ExecutionPlan plan=plan();Endpoint machine=Endpoint.inventory("world",0,7,4,2,72,0,1),
                output=Endpoint.inventory("world",0,7,4,2,72,0,0),pool=Endpoint.inventory("world",0,1,4,2,54,0,5),
                other=Endpoint.inventory("world",0,2,4,2,27,0,5),table=Endpoint.block("world",0,3,4,2,"minecraft-workbench",1,0,-1);
        WorkbenchSelection bench2=bench(plan,2,"base"),bench3=bench(plan,3,"raw");
        StationBindings value=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(pool,54)
                .putWorkbench(bench2,table).putWorkbench(bench3,table);
        for(int id=0;id<2;id++){
            value=value.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(plan,id),machine,output,72,
                    Collections.singletonList(17),Collections.singletonList(6),
                    MachineInputConfiguration.empty(plan,id).assign(17,id==0?"mid0":"mid1"),Collections.singleton(6));
        }
        for(int id=0;id<4;id++){value=value.replaceSlots(id,Role.DEPOSIT,pool,54,id==0?Arrays.asList(48,50):Collections.singletonList(50+id));}
        value=value.replaceSlots(0,Role.DEPOSIT,other,27,Collections.singletonList(2));
        StationBindings original=value,removed=station(value,0);
        check(removed.plan==plan&&removed.revision==value.revision+1,"撤销只产生一次配置修订且保原树");
        check(!removed.genericMachines.containsKey(0)&&removed.genericMachines.get(1)==value.genericMachines.get(1),"同机其他配方站点保留");
        check(!removed.machineInputs.containsKey(0)&&!removed.machineOutputs.containsKey(0)&&!removed.genericMachineOutputs.containsKey(0),"本节点输入输出及产物锚点同时删除");
        check(removed.machineInput(1).toData().equals(value.machineInput(1).toData())&&removed.machineOutputSlots(1).equals(value.machineOutputSlots(1)),"同机其他配方投入和检测设置不变");
        check(removed.workbenches.equals(value.workbenches)&&removed.bindings.equals(value.bindings)&&removed.storageContainers.equals(value.storageContainers),"配方删除保接收用途、工作台及共享仓储");
        check(value.genericMachines.size()==2&&value.machineInputs.size()==2,"原冻结对象未改变");
        check(station(removed,0)==removed,"重复删除不存在站点不增修订");
        removed=station(removed,1);
        check(!removed.storageAccessibleSlots.containsKey(machine.physicalInventoryId())&&removed.storageAccessibleSlots.containsKey(pool.physicalInventoryId()),"最后同机配方删除后不遗留机器布局且保仓储布局");
        removed=station(removed,2);
        check(!removed.workbenches.containsKey(2)&&removed.workbenches.get(3)==table,"同工作台其他配方站点保留");
        Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports")),"node-removal-");
        StationBindings restored=StationBindings.read(StationBindings.write(directory,removed),plan,"world","next",PLAYER,0,
                Arrays.asList(bench2,bench3),Collections.<FurnaceSelection>emptyList(),Collections.<GenericMachineSelection>emptyList());
        check(restored.workbenches.keySet().equals(Collections.singleton(3))&&restored.machineInputs.isEmpty()&&restored.genericMachines.isEmpty(),"保存恢复无已删站点choice或输入残留");
        StationBindings receiver=receiver(original,0,pool);
        check(receiver.revision==original.revision+1&&count(receiver,0,pool)==0,"接收节点一次删除该配方同容器全部指定槽");
        check(count(receiver,1,pool)==1&&count(receiver,0,other)==1,"同容器其他配方及同配方其他容器接收均保留");
        check(receiver.storageContainers.equals(original.storageContainers)&&receiver.genericMachines.equals(original.genericMachines),"删接收保同箱取料用途及机器");
        check(receiver(receiver,0,pool)==receiver,"重复删接收不增修订");
        check(count(receiver(original,0,Endpoint.inventory("world",0,1,4,2,54,10,0)),0,pool)==0,"按同物理容器删除，不以面和槽伪造第二份用途");
        reject(()->station(original,99));reject(()->receiver(original,99,pool));
        reject(()->receiver(original,0,Endpoint.inventory("other",0,1,4,2,54,0,5)));
        reject(()->receiver(original,0,Endpoint.inventory("world",1,1,4,2,54,0,5)));
        reject(()->receiver(original,0,Endpoint.player("world",0,PLAYER,"player-main",1,0)));
        reject(()->receiver(original,0,null));
    }
    private static void legacyFurnace()throws Exception {
        ExecutionPlan plan=ExecutionPlan.compile("furnace",Arrays.asList(
                node(0,"metal","ore",1),node(1,"ore","raw",-1)),Collections.singletonList(0));
        Endpoint furnace=Endpoint.block("world",0,7,4,2,"minecraft-furnace",1,0,-1);
        StationBindings value=StationBindings.empty(plan,"world","episode",PLAYER,0);
        for(int id=0;id<2;id++){
            value=value.putFurnaceConfiguration(FurnaceSelection.fromCapturedNode(plan,id),furnace,
                    MachineInputConfiguration.empty(plan,id).assign(0,id==0?"ore":"raw"),Collections.singleton(2));
        }
        StationBindings removed=station(value,0);
        check(removed.furnaces.keySet().equals(Collections.singleton(1))&&removed.machineInputs.keySet().equals(Collections.singleton(1)),"旧炉删除按配方，不影响同炉其他配方");
        check(station(removed,1).furnaces.isEmpty(),"旧炉最后节点可删干净");
    }
    private static void fluidInput()throws Exception {
        ExecutionPlan plan=ExecutionPlan.compile("fluid",Arrays.asList(
                new ExecutionPlan.Node(0,"mix","product",1,1,Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.singletonMap(WATER,1000L),Collections.<Integer>emptyList(),true),
                new ExecutionPlan.Node(1,"mix","other",1,1,Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.singletonMap(WATER,1000L),Collections.<Integer>emptyList(),true)),Arrays.asList(0,1));
        GenericFluidPort.Address source=new GenericFluidPort.Address("world",0,1,4,2,1),input=new GenericFluidPort.Address("world",0,7,4,2,1);
        StationBindings value=StationBindings.empty(plan,"world","episode",PLAYER,0).putFluidPort(0,Role.SOURCE,WATER,source)
                .putFluidPort(0,Role.INPUT,WATER,input).putFluidPort(1,Role.INPUT,WATER,input);
        StationBindings removed=station(value,0);int sources=0,inputs=0;
        for(FluidBinding binding:removed.fluidBindings){if(binding.role==Role.SOURCE){sources++;}else{inputs++;check(binding.stepNodeId==1,"删除只撤销该机器节点流体投入");}}
        check(sources==2&&inputs==1&&removed.revision==value.revision+1,"共享流体来源全树覆盖保留，其他配方流体输入保留");
    }
    private static void emptyPersistence()throws Exception {
        ExecutionPlan plan=ExecutionPlan.compile("empty",Collections.singletonList(node(0,"base","raw",-1)),Collections.singletonList(0));
        StationBindings value=StationBindings.empty(plan,"world","episode",PLAYER,0).putWorkbench(bench(plan,0,"raw"),Endpoint.block("world",0,3,4,2,"minecraft-workbench",1,0,-1));
        StationBindings empty=station(value,0);Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports")),"empty-node-removal-");
        StationBindings restored=StationBindings.read(StationBindings.write(directory,empty),plan,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList());
        check(empty.revision==2&&restored.revision==2&&restored.configuredNodeIds().isEmpty()&&restored.workbenches.isEmpty(),"删除最后配置可明确保存为空且恢复不复活节点");
        Endpoint receiver=Endpoint.inventory("world",0,1,4,2,27,0,5);
        StationBindings noReceiver=receiver(empty.replaceSlots(0,Role.DEPOSIT,receiver,27,Arrays.asList(2,3)),0,receiver);
        restored=StationBindings.read(StationBindings.write(directory,noReceiver),plan,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList());
        check(restored.bindings.isEmpty()&&restored.storageSlotCounts.isEmpty()&&restored.configuredNodeIds().isEmpty(),"删除最后接收用途可保存空配置且不遗留授权布局");
    }
    private static ExecutionPlan plan(){return ExecutionPlan.compile("removal",Arrays.asList(node(0,"product","mid0",1),node(1,"mid0","mid1",2),node(2,"mid1","base",3),node(3,"base","raw",-1)),Collections.singletonList(0));}
    private static ExecutionPlan.Node node(int id,String output,String input,int child){return new ExecutionPlan.Node(id,"route-"+id,output,1,1,Collections.singletonMap(input,1L),Collections.<String,Long>emptyMap(),child<0?Collections.<Integer>emptyList():Collections.singletonList(child),true);}
    private static WorkbenchSelection bench(ExecutionPlan plan,int id,String input)throws Exception {
        ExecutionPlan.Node selected=null;for(ExecutionPlan.Step step:plan.steps){if(step.node.id==id){selected=step.node;}}
        return WorkbenchSelection.select(selected,Arrays.asList(input,null,null,null,null,null,null,null,null),Collections.singletonList(new WorkbenchSelection.Material(input,Collections.singletonList(input),input)));
    }
    private static int count(StationBindings value,int id,Endpoint anchor){int count=0;for(Binding binding:value.bindings){if(binding.stepNodeId==id&&binding.role==Role.DEPOSIT&&binding.endpoint.physicalInventoryId().equals(anchor.physicalInventoryId())){count++;}}return count;}
    private static StationBindings station(StationBindings value,int id)throws Exception{return invoke("removeNodeStation",value,new Class<?>[]{int.class},id);}
    private static StationBindings receiver(StationBindings value,int id,Endpoint anchor)throws Exception{return invoke("removeReceivingContainer",value,new Class<?>[]{int.class,Endpoint.class},id,anchor);}
    private static StationBindings invoke(String name,StationBindings value,Class<?>[] types,Object... args)throws Exception {
        Method method=StationBindings.class.getMethod(name,types);try{return (StationBindings)method.invoke(value,args);}
        catch(InvocationTargetException wrapper){Throwable cause=wrapper.getCause();if(cause instanceof Exception){throw (Exception)cause;}throw wrapper;}
    }
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception {try{action.run();throw new AssertionError("不属于当前计划或世界的删除应拒绝");}catch(IllegalArgumentException expected){checks++;}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
