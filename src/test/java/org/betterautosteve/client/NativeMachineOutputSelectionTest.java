package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import java.util.Arrays;
import java.util.Collections;

/** 输出检测身份和范围不能修改NEI产物、输入量或历史授权。 */
public final class NativeMachineOutputSelectionTest {
    private static int checks;
    public static void main(String[] args) {
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","iron",2,1,
                Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
        NativeMachineEditor edit=new NativeMachineEditor(MachineInputConfiguration.empty(plan,0),Collections.<Integer>emptySet(),
                Arrays.asList(0,1,2,3),Arrays.asList(0,1,2,3));
        check(edit.outputIdentity().equals("iron"),"默认独立检测身份等于配方产物");
        edit.outputSelection("iron",SlotSelectionRange.all());
        check(edit.outputs().size()==4,"全部展开当前输出范围");
        edit.outputMode(true);edit.toggleOutputRange();
        check(edit.outputRange().mode==SlotSelectionRange.Mode.SPECIFIED&&edit.outputRange().selected.isEmpty()&&edit.outputs().size()==4,"指定空集仍为全部");
        edit.slot(2);check(edit.outputs().equals(Collections.singleton(2)),"指定后仅用选中物理槽");
        edit.selectOutputIdentity("gold");
        check(edit.outputIdentity().equals("gold")&&plan.steps.get(0).node.output.equals("iron"),"换检测不改NEI产物");
        edit.toggleOutputRange();edit.toggleOutputRange();
        check(edit.outputRange().selected.isEmpty()&&edit.outputs().size()==4,"切全部清选，再指定为空");
        NativeMachineEditor legacy=new NativeMachineEditor(MachineInputConfiguration.empty(plan,0),Collections.singleton(3),Arrays.asList(0),Arrays.asList(1,2,3));
        check(legacy.outputRange().mode==SlotSelectionRange.Mode.FIXED&&legacy.outputs().equals(Collections.singleton(3)),"旧明确槽保持固定，不扩大");
        legacy.outputMode(true);legacy.slot(3);
        check(legacy.outputRange().mode==SlotSelectionRange.Mode.SPECIFIED&&legacy.outputRange().selected.isEmpty()&&legacy.outputs().size()==3,"主动取消旧固定末槽，进入指定空集全部；非加载迁移扩权");
        NativeMachineEditor missing=new NativeMachineEditor(MachineInputConfiguration.empty(plan,0),Collections.<Integer>emptySet(),Arrays.asList(0),Arrays.asList(1,2,3));
        check(missing.outputRange()==null&&missing.outputs().isEmpty(),"旧空集仍未配置");
        edit.outputMode(false);edit.slot(0);edit.selectMaterial("ore");
        edit.outputMode(true);edit.selectOutputIdentity("iron");
        check(edit.input().actualQuantity(0)==1&&!edit.outputs().contains(0),"输出全范围排除本节点投入槽，保留配方量");
        edit.finishSlotRanges(-1);
        check(edit.outputRange().mode==SlotSelectionRange.Mode.ALL&&!edit.outputs().contains(0),"点完成将留空指定范围存为全部，仍排除输入槽");
        legacy.outputMode(true);legacy.slot(2);legacy.finishSlotRanges(-1);
        check(legacy.outputRange().mode==SlotSelectionRange.Mode.SPECIFIED&&legacy.outputs().equals(Collections.singleton(2)),"点完成保留非空指定输出范围");
        NativeMachineEditor furnace=new NativeMachineEditor(MachineInputConfiguration.empty(plan,0),Collections.<Integer>emptySet(),Collections.singletonList(0),Collections.singletonList(2));
        furnace.outputSelection("iron",SlotSelectionRange.specified());
        furnace.finishSlotRanges(0);
        check(furnace.input().materials.equals(Collections.singletonMap(0,"ore"))&&furnace.input().actualQuantity(0)==1,
                "点完成时空的原生炉输入使用其唯一认证槽与配方单次量");
        missing.finishSlotRanges(-1);
        check(missing.input().materials.isEmpty()&&missing.outputRange()==null,"通用机器空输入和旧无输出记录不推断槽位权限");
        System.out.println("NativeMachineOutputSelectionTest: "+checks+" checks");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
