package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 使用真实面板交互方法验证草稿；不启动游戏或绘制原生窗口。 */
public final class NativeFluidMachinePanelTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        check("未知流体".equals(NativeMachineConfigurationPanel.fluidName("5:water:null")),"未加载流体注册表时使用可读提示");
        check("未知流体".equals(NativeMachineConfigurationPanel.fluidName("3:oil:compound{tag}")),"含NBT的流体也不会显示内部身份");
        Map<String,Long> fluids=new LinkedHashMap<String,Long>();for(int i=0;i<6;i++){fluids.put("fluid"+i,100L+i);}
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"recipe","steam",500,500,Collections.singletonMap("ore",1L),Collections.emptyMap(),fluids,Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan plan=ExecutionPlan.compile("tree",Collections.singletonList(node),Collections.singletonList(0));
        NativeMachineEditor item=new NativeMachineEditor(MachineInputConfiguration.empty(plan,0),Collections.emptySet(),Collections.singletonList(0),Collections.emptyList());
        item.slot(0);item.selectMaterial("ore");
        NativeFluidMachineEditor fluid=new NativeFluidMachineEditor(node,Collections.emptyMap(),null);
        NativeMachineConfigurationPanel panel=allocate();set(panel,"editor",item);set(panel,"fluidEditor",fluid);set(panel,"width",250);
        panel.keyboard(8,'7',true);panel.keyboard(14,'\0',true);panel.keyboard(28,'\0',true);
        check(item.input().actualQuantity(0)==1&&item.input().manualQuantities.isEmpty(),"数字、退格和回车都不改变材料数量");
        check(panel.selectFluidTab(true)&&item.input().actualQuantity(0)==1,"切换流体页不改物品需求");
        check(!fluid.all(false)&&!fluid.all(true),"新流体输入与输出默认指定接口");
        panel.fluidClick(10,80);panel.fluidClick(90,215);
        panel.fluidClick(215,175);panel.fluidClick(10,140);panel.fluidClick(170,240);
        check(fluid.side("fluid0",false)==1&&fluid.side("fluid5",false)==5,"第二页的流体接口选择不覆盖前页草稿");
        panel.fluidClick(80,35);panel.fluidClick(10,80);
        check("steam".equals(get(panel,"editingFluid")),"输出页编辑当前配方产物");
        panel.fluidClick(68,35);check(Boolean.TRUE.equals(get(panel,"fluidOutput")),"输入输出页签间隙不触发切换");
        check(panel.saveReady()&&fluid.all(true)&&!fluid.all(false),"完成后留空输出用全部，输入保留指定接口");
        check(item.outputs().isEmpty()&&item.input().actualQuantity(0)==1,"流体产物不强迫物品输出槽或改写物品量");
        panel.fluidClick(10,35);panel.fluidClick(10,102);check(get(panel,"editingFluid")==null,"mB说明行不能选中流体");
        check(panel.selectFluidTab(false)&&!Boolean.TRUE.equals(get(panel,"fluidTab")),"返回物品页保留两页草稿");
        check(NativeMachineConfigurationPanel.fluidRowAt(249,157)==2&&NativeMachineConfigurationPanel.fluidRowAt(250,157)==-1,"行命中保持面板边界");
        check(panel.keyboard(1,'\0',true)==2&&fluid.side("fluid0",false)==1,"取消只返回取消信号，不提交或清除原配置");
        System.out.println("NativeFluidMachinePanelTest: "+checks+" checks");
    }
    private static NativeMachineConfigurationPanel allocate()throws Exception{Class<?> type=Class.forName("sun.misc.Unsafe");Field singleton=type.getDeclaredField("theUnsafe");singleton.setAccessible(true);return (NativeMachineConfigurationPanel)type.getMethod("allocateInstance",Class.class).invoke(singleton.get(null),NativeMachineConfigurationPanel.class);}
    private static void set(Object target,String name,Object value)throws Exception{Field f=NativeMachineConfigurationPanel.class.getDeclaredField(name);f.setAccessible(true);f.set(target,value);}
    private static Object get(Object target,String name)throws Exception{Field f=NativeMachineConfigurationPanel.class.getDeclaredField(name);f.setAccessible(true);return f.get(target);}
    private static void check(boolean value,String why){checks++;if(!value){throw new AssertionError(why);}}
}
