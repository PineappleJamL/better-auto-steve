package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public final class ByproductOutputSelectionTest {
    private static int checks;
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    public static void main(String[] args)throws Exception {
        Map<String,Long> itemOutputs=new LinkedHashMap<String,Long>();itemOutputs.put("iron",1L);itemOutputs.put("dust",2L);
        Map<String,Long> fluidOutputs=new LinkedHashMap<String,Long>();fluidOutputs.put("water",1000L);
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"route","iron",2,1,
                Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<String,Long>emptyMap(),
                Collections.<Integer>emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,true,Collections.<String,Long>emptyMap(),1L,false,
                Collections.<String,List<String>>emptyMap(),Collections.<String,Map<String,Long>>emptyMap(),Collections.singletonList("iron"),
                Collections.<String,List<String>>emptyMap(),Collections.<String,List<String>>emptyMap(),Collections.<String,Map<String,Long>>emptyMap(),
                itemOutputs,fluidOutputs);
        ExecutionPlan plan=ExecutionPlan.compile("byproducts",Collections.singletonList(node),Collections.singletonList(0));
        GenericMachineSelection choice=GenericMachineSelection.fromCapturedNode(plan,0);
        TaskConfiguration.Endpoint machine=TaskConfiguration.Endpoint.inventory("world",0,7,4,2,4,0,2);
        StationBindings value=StationBindings.empty(plan,"world","episode",PLAYER,0).putMachineConfiguration(choice,machine,4,Arrays.asList(0,1,2,3),
                MachineInputConfiguration.empty(plan,0).assign(0,"ore"),Collections.singleton(2));
        value=value.putMachineOutputSelection(0,"iron",SlotSelectionRange.of(SlotSelectionRange.Mode.FIXED,Collections.singletonList(2)));
        check(value.machineOutputProducts(0).containsAll(Arrays.asList("iron","dust")),"主产物保存后仍显示全部NEI候选");
        check(value.machineOutputProducts(0).contains("water"),"流体副产物进入候选但不混入物品选择");
        try{value.putMachineOutputProductSelection(0,"water",SlotSelectionRange.all());throw new AssertionError("流体副产物不得绑定物品槽");}
        catch(IllegalArgumentException expected){check(true,"流体副产物拒绝物品槽");}
        check(!value.machineOutputProductSelected(0,"dust"),"副产物默认未选择");
        value=value.putMachineOutputProductSelection(0,"dust",SlotSelectionRange.all());
        check(value.machineOutputProductSelected(0,"dust"),"副产物选择状态独立保存");
        check(value.machineOutputProductRange(0,"dust").mode==SlotSelectionRange.Mode.ALL,"副产物机器槽范围独立保存");
        Path dir=Files.createTempDirectory("byproduct-output-");Path file=StationBindings.write(dir,value);
        StationBindings restored=StationBindings.read(file,plan,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),Collections.singletonList(choice));
        check(restored.machineOutputProducts(0).containsAll(Arrays.asList("iron","dust")),"恢复后仍保留未选候选集合");
        check(restored.machineOutputProductSelected(0,"dust"),"恢复后副产物选择状态不丢失");
        check(!restored.removeMachineOutputProductSelection(0,"dust").machineOutputProductSelected(0,"dust"),"取消副产物不影响主产物");
        System.out.println("ByproductOutputSelectionTest: "+checks+" checks");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
