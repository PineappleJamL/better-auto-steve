package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public final class NativeFluidMachineEditorTest {
    private static int checks;
    public static void main(String[] args){
        Map<String,Long> fluids=new LinkedHashMap<String,Long>();fluids.put("water-with-nbt",250L);fluids.put("oil",1000L);
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"recipe","steam",1500,500,Collections.emptyMap(),Collections.emptyMap(),fluids,Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        Set<String> initial=new LinkedHashSet<String>(Collections.singleton("oil"));
        NativeFluidMachineEditor e=new NativeFluidMachineEditor(node,initial,false);
        initial.add("water-with-nbt");check(!e.inputEnabled("water-with-nbt"),"初始化复制已有选择，不借用外部集合");
        check(e.inputEnabled("oil")&&!e.outputEnabled()&&!e.validate(),"已有输入保持，缺失材料不冒充完整");
        e.toggleInput("water-with-nbt");check(!e.validate()&&e.notice().contains("输出"),"输入齐全仍要求真实流体产物输出");
        e.toggleOutput();check(e.validate()&&e.outputEnabled(),"完成选择可交给统一保存");
        check(e.inputMb("water-with-nbt")==250&&e.outputMb()==500&&node.target==1500,"显示每份mB而非目标mB，不改NEI目标");
        Set<String> snapshot=e.selectedInputs();e.toggleInput("oil");check(snapshot.size()==2&&!e.inputEnabled("oil"),"返回选择快照，取消编辑可丢弃整个草稿");
        check(initial.size()==2&&fluids.get("oil")==1000,"草稿切换不写原绑定集合或配方");
        reject(()->e.toggleInput("other"));reject(()->new NativeFluidMachineEditor(node,Arrays.asList("oil","other"),true));
        ExecutionPlan.Node item=new ExecutionPlan.Node(1,"item","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap("water",1000L),Collections.emptyList(),true);
        NativeFluidMachineEditor inputOnly=new NativeFluidMachineEditor(item,Collections.singleton("water"),false);
        check(inputOnly.validate()&&!inputOnly.hasOutput()&&inputOnly.outputIdentity()==null&&inputOnly.outputMb()==0,"物品产物不强迫流体输出");reject(()->inputOnly.toggleOutput());
        reject(()->new NativeFluidMachineEditor(item,Collections.singleton("water"),true));
        System.out.println("NativeFluidMachineEditorTest: "+checks+" checks");
    }
    private static void check(boolean value,String why){checks++;if(!value){throw new AssertionError(why);}}
    private static void reject(Runnable action){try{action.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError("必须拒绝越出配方的流体选择");}
}
