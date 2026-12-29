package org.betterautosteve.client;

import org.betterautosteve.inventory.GtSteamFurnaceInventory;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Collections;

/** 同一产品编辑工厂必须使用真实站点槽图，不能继承同坐标原炉默认值。 */
public final class GtNativeMachineEditorTest {
    private static int checks;
    private GtNativeMachineEditorTest() {}
    public static void main(String[] args) {
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}","cooked",3,1,
                Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(node),Collections.singletonList(0));
        FurnaceSelection choice=FurnaceSelection.fromCapturedPlan(plan);
        StationBindings initial=StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0);
        Endpoint gt=station(GtSteamFurnaceInventory.ADAPTER),vanilla=station("minecraft-furnace");
        NativeMachineEditor edit=ConfigurationClient.nativeMachineEditor(initial,choice,gt);
        check(edit.input().materials.isEmpty()&&edit.outputs().equals(Collections.singleton(6))&&edit.outputRange().mode==SlotSelectionRange.Mode.SPECIFIED,"GT新草稿输入留空；输出默认指定槽位");
        edit.slot(5);check(edit.selected()==5&&edit.input().materials.isEmpty(),"选中GT物理5不擅自选择唯一材料");
        edit.selectMaterial("raw");check(edit.input().materials.containsKey(5)&&edit.input().actualQuantity(5)==1,"GT输入必须明确选择物理5和材料，原0不可替代");
        for(int slot:new int[]{0,1,2,3,4,6,7,8,35,36}){
            edit.slot(slot);check(edit.selected()==-1&&edit.input().materials.size()==1,"未认证槽不能作为输入："+slot);
        }
        edit.outputMode(true);
        for(int slot:new int[]{0,1,2,3,4,5,7,8,35,36}){edit.slot(slot);check(edit.outputs().equals(Collections.singleton(6)),"非6不能获得检测权："+slot);}
        edit.slot(6);check(edit.outputs().equals(Collections.singleton(6)),"GT只显式选择输出6");
        StationBindings saved=initial.putFurnaceConfiguration(choice,gt,edit.input(),edit.outputs());
        NativeMachineEditor restored=ConfigurationClient.nativeMachineEditor(saved,choice,gt);
        check(restored.input().actualQuantity(5)==1&&restored.outputs().equals(Collections.singleton(6)),"同GT站点恢复5/6及配方量");
        NativeMachineEditor moved=ConfigurationClient.nativeMachineEditor(saved,choice,Endpoint.block("world",0,2,4,3,GtSteamFurnaceInventory.ADAPTER,1,0,-1));
        check(moved.input().materials.isEmpty()&&moved.outputRange().mode==SlotSelectionRange.Mode.SPECIFIED,"不同机器不沿用输入编辑，输出默认指定槽位");
        StationBindings old=initial.putFurnaceConfiguration(choice,vanilla,MachineInputConfiguration.empty(plan,0).assign(0,choice.input).quantity(0,8),Collections.singleton(2));
        NativeMachineEditor replaced=ConfigurationClient.nativeMachineEditor(old,choice,gt);
        check(replaced.input().materials.isEmpty()&&replaced.outputs().equals(Collections.singleton(6)),"同坐标更换adapter不可继承原炉0/2");
        NativeMachineEditor original=ConfigurationClient.nativeMachineEditor(old,choice,vanilla);
        check(original.input().actualQuantity(0)==1&&original.outputs().equals(Collections.singleton(2)),"原炉恢复保留0/2与配方量");
        original.slot(5);check(original.selected()==-1,"GT输入5不能扩大原炉布局");
        NativeMachineEditor reverse=ConfigurationClient.nativeMachineEditor(saved,choice,vanilla);
        check(reverse.input().materials.isEmpty()&&reverse.outputs().equals(Collections.singleton(2)),"GT5/6不能沿用到同坐标原炉");
        NativeMachineEditor recreated=ConfigurationClient.nativeMachineEditor(old,choice,station("minecraft-furnace"));
        check(recreated.input().actualQuantity(0)==1&&recreated.outputs().equals(Collections.singleton(2)),"同站点新Endpoint实例保留固定范围并恢复NEI量");
        check(node.target==3&&node.outputPerRun==1&&node.inputsPerRun.get("raw")==1L,"编辑不修改NEI目标、产率、材料或路线");
        reject(()->ConfigurationClient.nativeMachineEditor(initial,choice,station("unknown-machine")));
        reject(()->ConfigurationClient.nativeMachineEditor(initial,choice,Endpoint.block("other-world",0,1,4,3,GtSteamFurnaceInventory.ADAPTER,1,0,-1)));
        reject(()->ConfigurationClient.nativeMachineEditor(initial,choice,Endpoint.block("world",0,1,4,3,GtSteamFurnaceInventory.ADAPTER,1,5,1)));
        System.out.println("GtNativeMachineEditorTest: "+checks+" checks passed");
    }
    private static Endpoint station(String adapter){return Endpoint.block("world",0,1,4,3,adapter,1,0,-1);}
    private interface Action {void run();}
    private static void reject(Action action){try{action.run();throw new AssertionError("非本站点配置应拒绝");}catch(IllegalArgumentException expected){checks++;}}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
