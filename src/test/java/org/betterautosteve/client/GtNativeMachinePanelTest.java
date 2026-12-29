package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import java.util.Collections;

/** 显示必须沿当前物理布局，不能把GT5/6误报为原炉0/2。 */
public final class GtNativeMachinePanelTest {
    private static int checks;
    private GtNativeMachinePanelTest() {}
    public static void main(String[] args) {
        check(NativeMachineConfigurationPanel.inputPrompt(5).equals("点击原生输入槽5选择材料"),"GT输入提示必须是5");
        check(NativeMachineConfigurationPanel.outputPrompt(Collections.singleton(6),6).equals("输出检测：已标记产物槽6"),"GT6已标记不能显示未标记");
        check(NativeMachineConfigurationPanel.outputPrompt(Collections.<Integer>emptySet(),6).equals("输出检测：未标记；点击产物槽6"),"GT未标记提示6");
        check(NativeMachineConfigurationPanel.outputPrompt(Collections.singleton(2),6).startsWith("输出检测：未标记"),"原炉2不能作为GT6已选证明");
        check(NativeMachineConfigurationPanel.inputPrompt(0).equals("点击原生输入槽0选择材料"),"原炉提示0保留");
        check(NativeMachineConfigurationPanel.outputPrompt(Collections.singleton(2),2).equals("输出检测：已标记产物槽2"),"原炉检测2保留");
        check(NativeMachineConfigurationPanel.outputPrompt(Collections.singleton(6),2).startsWith("输出检测：未标记"),"GT6不能扩大原炉2");
        ExecutionPlan strict=ExecutionPlan.compile("strict",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","plate",3,1,
                Collections.singletonMap("ore",1L),Collections.emptyMap(),Collections.emptyList(),true)),Collections.singletonList(0));
        MachineInputConfiguration input=MachineInputConfiguration.empty(strict.asConfigurationOnly(repeat('a',64)),0).assign(4,"ore");
        check(NativeMachineConfigurationPanel.quantitySuggestionLabel(input,4).contains("待核验")
                        &&!NativeMachineConfigurationPanel.quantitySuggestionLabel(input,4).contains("1"),
                "配置快照中的占位投入量不显示为真实树建议");
        check(NativeMachineConfigurationPanel.quantitySuggestionLabel(MachineInputConfiguration.empty(strict,0).assign(4,"ore"),4)
                        .contains("每份 1 件"),"严格计划只读展示单份需求");
        System.out.println("GtNativeMachinePanelTest: "+checks+" checks passed");
    }
    private static String repeat(char value,int count){char[] result=new char[count];java.util.Arrays.fill(result,value);return new String(result);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
