package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import java.util.Arrays;
import java.util.Collections;

public final class NativeMachineEditorTest {
    private static int checks;
    public static void main(String[] args) {
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"recipe","product",2,1,Collections.singletonMap("input",10L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(node),Collections.singletonList(0));
        NativeMachineEditor edit=new NativeMachineEditor(MachineInputConfiguration.empty(plan,0).assign(0,"input").quantity(0,30),Collections.<Integer>emptySet(),Arrays.asList(0,3),Collections.singletonList(2));
        check(edit.input().actualQuantity(0)==10&&edit.input().manualQuantities.isEmpty(),"已存手改量须恢复配方单份用量");
        edit.slot(0);edit.selectMaterial("input");edit.slot(3);edit.selectMaterial("input");
        check(edit.input().actualQuantity(0)==5&&edit.input().actualQuantity(3)==5,"槽点击沿既有均分模型");
        check(!edit.notice().contains("手动")&&edit.input().manualQuantities.isEmpty(),"选择材料不再保留手改量");
        edit.outputMode(true);edit.slot(0);edit.selectMaterial("input");check(edit.outputs().isEmpty(),"输出模式不误标输入槽");
        edit.slot(2);check(edit.outputs().contains(2)&&edit.input().materials.size()==2,"检测不改输入配置");
        edit.slot(2);check(edit.outputRange().selected.isEmpty()&&edit.outputs().contains(2),"撤销末槽后指定为空，仍用全部可提取输出位置");
        edit.outputMode(false);edit.slot(3);edit.selectMaterial("input");edit.clearSlot();
        check(edit.input().materials.size()==1&&edit.input().actualQuantity(0)==10,"清槽重算自动建议");
        edit.slot(1);check(edit.selected()==-1,"未认证燃料/玩家槽不选择");
        check(node.target==2&&node.inputsPerRun.get("input")==10L,"编辑不改树");
        NativeMachineEditor switching=new NativeMachineEditor(MachineInputConfiguration.empty(plan,0),Collections.<Integer>emptySet(),Arrays.asList(0,3),Collections.singletonList(2));
        switching.slot(0);check(switching.input().materials.isEmpty(),"单材料也需明确点选，不猜选");switching.selectMaterial("input");switching.slot(3);
        check(switching.input().actualQuantity(0)==10&&switching.selected()==3,"切槽保留已选材料和配方需求");
        switching.selectMaterial("input");switching.slot(0);switching.outputMode(true);
        check(switching.outputMode()&&switching.input().actualQuantity(3)==5,"切输出页不改变自动分摊量");
        java.util.Map<String,Long> choices=new java.util.LinkedHashMap<String,Long>();choices.put("iron",3L);choices.put("copper",4L);
        ExecutionPlan options=ExecutionPlan.compile("options",Collections.singletonList(new ExecutionPlan.Node(1,"mix","product",1,1,choices,Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(1));
        NativeMachineEditor direct=new NativeMachineEditor(MachineInputConfiguration.empty(options,1),Collections.<Integer>emptySet(),Arrays.asList(0,3),Collections.singletonList(2));
        direct.slot(0);check(direct.input().materials.isEmpty()&&direct.selected()==0,"多种材料不在点槽时猜选第一种");
        check(direct.selectMaterial("copper")&&direct.input().materials.get(0).equals("copper"),"直接选择后方材料，无需循环");
        check(direct.input().actualQuantity(0)==4,"选择铜显示每份4件");
        direct.selectMaterial("iron");check(direct.input().materials.get(0).equals("iron")&&direct.input().actualQuantity(0)==3,"切为铁后展示铁的配方量");
        java.util.Map<Integer,java.util.List<Integer>> sides=new java.util.LinkedHashMap<Integer,java.util.List<Integer>>();
        sides.put(1,Arrays.asList(0,2,3));sides.put(3,Collections.singletonList(2));sides.put(5,Arrays.asList(0,2,3));direct.accessSides(sides,1,3);
        check(!direct.selectSide(3)&&direct.inputSide()==1&&direct.input().actualQuantity(0)==3,"不含已配输入的面明确拒绝，不改变配方量");
        check(direct.selectSide(5)&&direct.inputSide()==5,"直接点东面保权限，不依赖循环");
        direct.slot(0);check(direct.selectSide(1)&&direct.inputSide()==1&&direct.selected()==-1,"切面只清理槽选择");
        System.out.println("NativeMachineEditorTest: "+checks+" checks");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
