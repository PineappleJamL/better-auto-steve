package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

public final class MachineOutputBindingsTest {
    private static int checks;
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    public static void main(String[] args)throws Exception {
        ExecutionPlan plan=ExecutionPlan.compile("output-bindings",Collections.singletonList(new ExecutionPlan.Node(0,"route","iron",2,1,
                Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
        GenericMachineSelection choice=GenericMachineSelection.fromCapturedNode(plan,0);
        TaskConfiguration.Endpoint machine=TaskConfiguration.Endpoint.inventory("world",0,7,4,2,4,0,2);
        StationBindings legacy=StationBindings.empty(plan,"world","episode",PLAYER,0).putMachineConfiguration(choice,machine,4,Arrays.asList(0,1,2,3),
                MachineInputConfiguration.empty(plan,0).assign(0,"ore"),Collections.singleton(2));
        check(legacy.machineOutputRange(0).mode==SlotSelectionRange.Mode.FIXED&&legacy.machineOutputIdentity(0).equals("iron"),"旧明确槽固定，检测默认原产物");
        StationBindings edited=legacy.putMachineOutputSelection(0,"gold",SlotSelectionRange.all());
        check(edited.machineOutputSlots(0).equals(new TreeSet<Integer>(Arrays.asList(1,2,3))),"全部输出展开并排除输入槽");
        check(edited.machineOutputIdentity(0).equals("gold")&&plan.steps.get(0).node.output.equals("iron"),"独立身份不改NEI产物");
        check(edited.putReceivingConfiguration(0,TaskConfiguration.Endpoint.inventory("world",0,1,4,2,4,0,3),4,Arrays.asList(0,1,2,3),SlotSelectionRange.Mode.ALL,Collections.<Integer>emptyList()).machineOutputIdentity(0).equals("gold"),"其他用途编辑不能丢检测");
        Path dir=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/output-bindings")),"roundtrip-");
        Path file=StationBindings.write(dir,edited);
        StationBindings restored=StationBindings.read(file,plan,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),Collections.singletonList(choice));
        check(restored.machineOutputIdentity(0).equals("gold")&&restored.machineOutputRange(0).mode==SlotSelectionRange.Mode.ALL&&restored.machineOutputSlots(0).equals(edited.machineOutputSlots(0)),"schema11完整恢复身份模式及精确展开");
        check(restored.removeNodeStation(0).toData().get("schema").equals(8),"删除配方只移其输出元数据，无悬挂记录");
        System.out.println("MachineOutputBindingsTest: "+checks+" checks");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
