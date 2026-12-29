package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;

/** 真实面板的模态列表只能关闭自己；选择保留原生页未保存输入与范围。 */
public final class NativeMachineOutputPanelTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        responsiveLayout();
        check(!NativeMachineConfigurationPanel.outputSlotEditable(SlotSelectionRange.all()),"全部输出模式吞原生槽点击，不改变标记");
        check(NativeMachineConfigurationPanel.outputSlotEditable(SlotSelectionRange.of(SlotSelectionRange.Mode.SPECIFIED,Collections.<Integer>emptyList())),"指定空集可开始标槽");
        check(NativeMachineConfigurationPanel.outputSlotEditable(null),"历史未配输出仍可显式配槽");
        check(NativeMachineConfigurationPanel.outputRangePrompt(null,0).contains("尚未配置"),"历史空输出不假装全部");
        check(NativeMachineConfigurationPanel.outputRangePrompt(SlotSelectionRange.of(SlotSelectionRange.Mode.FIXED,Collections.singletonList(2)),1).contains("未自动扩大"),"历史范围明确保留");
        check(NativeMachineConfigurationPanel.outputRangePrompt(SlotSelectionRange.of(SlotSelectionRange.Mode.SPECIFIED,Collections.<Integer>emptyList()),4)
                .equals("留空并点击完成时使用全部可提取产物槽"),"指定空集解释点完成后的行为");
        check(NativeMachineConfigurationPanel.tabAt(67,14,14)==0&&NativeMachineConfigurationPanel.tabAt(70,14,14)==1,"物品流体页签点击区域与绘制边界一致");
        check(NativeMachineConfigurationPanel.tabAt(68,40,34)==-1&&NativeMachineConfigurationPanel.tabAt(138,40,34)==-1,"页签间隙与内容区边缘不能触发切换");
        check(NativeMachineConfigurationPanel.tabAt(0,52,34)==-1,"页签底部连接线不捕获内容区点击");
        NativeMachineEditor draft=editor();
        NativeMachineConfigurationPanel.slotClick(draft,0,true);
        check(draft.selected()<0&&draft.input().materials.isEmpty(),"右键空槽不新建选择");
        NativeMachineConfigurationPanel.slotClick(draft,0,false);draft.selectMaterial("ore");
        NativeMachineConfigurationPanel.slotClick(draft,1,true);
        check(draft.input().materials.containsKey(0),"右键空槽不移除其它输入");
        NativeMachineConfigurationPanel.slotClick(draft,0,true);
        check(draft.input().materials.isEmpty()&&draft.selected()<0,"右键解除指定输入绑定");
        draft.outputMode(true);
        NativeMachineConfigurationPanel.slotClick(draft,2,false);
        check(draft.outputRange().mode==SlotSelectionRange.Mode.FIXED,"重复左键不解除输出或改变旧授权");
        NativeMachineConfigurationPanel.slotClick(draft,1,true);
        check(draft.outputRange().selected.equals(Collections.singletonList(2)),"右键不能新增输出");
        NativeMachineConfigurationPanel.slotClick(draft,2,true);
        NativeMachineConfigurationPanel.slotClick(draft,2,true);
        draft.finishSlotRanges(-1);
        check(draft.outputRange()==null&&draft.outputs().isEmpty(),"右键取消最后一个显式输出后，不能自动扩大到全部槽");
        check(NativeMachineConfigurationPanel.scrolledPage(0,2,-120)==1
                &&NativeMachineConfigurationPanel.scrolledPage(1,2,-120)==1
                &&NativeMachineConfigurationPanel.scrolledPage(0,2,120)==0,"滚轮一次仅翻一页且不越界");
        NativeMachineEditor automatic=editor();
        java.util.List<NativeContainerConfigurationClient.Slot> visible=Arrays.asList(
                new NativeContainerConfigurationClient.Slot(null,null,0,0,0,false),
                new NativeContainerConfigurationClient.Slot(null,null,1,0,0,false),
                new NativeContainerConfigurationClient.Slot(null,null,1,0,0,true),
                new NativeContainerConfigurationClient.Slot(null,null,2,0,0,false));
        check(NativeMachineConfigurationPanel.uniqueAutomaticItemInput(automatic,visible,slot->slot.physical!=0,Long.MAX_VALUE)==1,
                "自动输入仅选择唯一确认的机器槽，排除背包和已指定输出");
        check(NativeMachineConfigurationPanel.uniqueAutomaticItemInput(automatic,visible,slot->true,Long.MAX_VALUE)==-1,
                "多槽都接受时保留手动选择");
        check(NativeMachineConfigurationPanel.uniqueAutomaticItemInput(automatic,visible,slot->true,System.nanoTime())==-1,
                "超时不会采用部分候选的结果");
        for(int cell=0;cell<8;cell++){
            check(NativeMachineConfigurationPanel.pickerRowAt(10,72+cell*22+10)==cell,"每个可见行都能单选");
            check(NativeMachineConfigurationPanel.pickerRowAt(10,72+cell*22+20)==-1,"行间隙不能误选下项");
        }
        check(NativeMachineConfigurationPanel.pickerRowAt(-1,80)==-1&&NativeMachineConfigurationPanel.pickerRowAt(250,80)==-1,"列表不接收面板外点击");
        NativeMachineEditor editor=editor();editor.slot(0);editor.selectMaterial("ore");editor.outputMode(true);
        NativeMachineConfigurationPanel panel=allocate();field("editor").set(panel,editor);field("width").setInt(panel,250);
        NativeOutputItemPicker picker=picker();field("picker").set(panel,picker);
        check(panel.keyboard(1,'\0',false)==0&&field("picker").get(panel)==picker,"Esc释放不能取消列表");
        check(panel.keyboard(1,'\0',true)==0&&field("picker").get(panel)==null,"Esc按下仅关列表，不能取消原生页");
        check(editor.input().actualQuantity(0)==7&&editor.outputIdentity().equals("iron"),"关闭列表保留输入草稿与原检测身份");
        check(panel.keyboard(1,'\0',true)==2,"列表关闭后再按Esc才取消原生页");
        field("slotsOnly").setBoolean(panel,true);
        check(panel.keyboard(1,'\0',true)==0&&!field("slotsOnly").getBoolean(panel),"槽位视图中的Esc只返回设置页");
        check(editor.input().actualQuantity(0)==7,"返回设置页保留输入草稿");
        Method mouse=NativeMachineConfigurationPanel.class.getDeclaredMethod("pickerMouse",int.class,int.class);mouse.setAccessible(true);
        picker=picker();field("picker").set(panel,picker);mouse.invoke(panel,10,290);
        check(field("picker").get(panel)==null&&editor.outputIdentity().equals("iron"),"列表取消按钮不保存候选，也不返回整页取消");
        picker=picker();field("picker").set(panel,picker);SlotSelectionRange before=editor.outputRange();
        mouse.invoke(panel,10,92);check(field("picker").get(panel)==picker,"点击候选行间隙不选择");
        mouse.invoke(panel,10,80);
        check(field("picker").get(panel)==null&&editor.outputIdentity().equals("8:mod:item:0:compound{3:key=i9;}"),"单选完整NBT身份后返回原槽页");
        check(editor.outputRange()==before&&editor.input().actualQuantity(0)==7,"换检测物不更改输出范围、配方输入量或NEI产物");
        check(editor.input().node.output.equals("iron"),"异物检测身份不能覆盖NEI原产物");
        System.out.println("NativeMachineOutputPanelTest: "+checks+" checks");
    }
    private static void responsiveLayout(){
        NativeMachineConfigurationPanel.Layout compact=NativeMachineConfigurationPanel.fit(472,204,148,19,176,3);
        check(compact.zoom<1&&compact.zoom*3>=1,"自动缩放下水平和垂直空间都不足时适配现有侧栏");
        check((compact.x-6)*compact.zoom>=324&&(compact.x+256)*compact.zoom<=472,"侧栏在原生容器右侧且背景完整可见");
        check((compact.y-6)*compact.zoom>=0&&(compact.y+310)*compact.zoom<=204,"高度较小时完成按钮仍完整可见");
        check(compact.localX((int)Math.ceil((compact.x+128)*compact.zoom))>=128,"缩放后取消按钮仍使用实际绘制的坐标");
        check(compact.localX((int)Math.floor((compact.x+128)*compact.zoom)-1)<128,"按钮左侧间隙不提前触发取消");
        check(compact.localY((int)Math.ceil((compact.y+286)*compact.zoom))>=286,"缩放后底部按钮命中真实显示区域");
        NativeMachineConfigurationPanel.Layout shortWindow=NativeMachineConfigurationPanel.fit(712,308,268,71,176,2);
        check(shortWindow.zoom<1&&(shortWindow.y+310)*shortWindow.zoom<=308,"窗口高度略低于旧阈值时仍能完整配置");
        NativeMachineConfigurationPanel.Layout narrowSmall=NativeMachineConfigurationPanel.fit(960,540,392,187,176,1);
        check(narrowSmall.zoom==1&&(narrowSmall.x+256)*narrowSmall.zoom<=960,"小界面使用原生逻辑坐标");
        NativeMachineConfigurationPanel.Layout left=NativeMachineConfigurationPanel.fit(640,360,400,90,176,2);
        check(left.zoom==1&&(left.x+256)<=400,"左侧有更大空间时保留原字号");
        NativeMachineConfigurationPanel.Layout normal=NativeMachineConfigurationPanel.fit(800,400,312,100,176,2);
        check(normal.zoom==1&&normal.x==500&&normal.y==88,"足够空间保留原布局");
        NativeMachineConfigurationPanel.Layout small=NativeMachineConfigurationPanel.fit(1280,720,552,277,176,1);
        check(small.zoom==1,"大窗口也尊重玩家选择的界面尺寸");
        for(int scale:new int[]{1,2,3}){
            NativeMachineConfigurationPanel.Layout narrow=NativeMachineConfigurationPanel.fit(320,190,72,10,176,scale);
            double leftEdge=(narrow.x-6)*narrow.zoom,rightEdge=(narrow.x+256)*narrow.zoom;
            check(narrow.overlay&&Math.abs((leftEdge+rightEdge)/2-160)<1,"窄窗口居中显示设置页");
            check(leftEdge>0&&rightEdge<320&&(narrow.y+310)*narrow.zoom<=190,"窄窗口设置页与保存按钮完整显示");
            check(narrow.slotsReturnAt(narrow.slotsReturnX,2)&&!narrow.slotsReturnAt(narrow.slotsReturnX+64,2)
                    &&narrow.slotsReturnX+64<=72,"返回设置按钮使用原生坐标，不覆盖原生槽");
        }
    }
    private static NativeMachineEditor editor(){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","iron",1,1,Collections.singletonMap("ore",7L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("tree",Collections.singletonList(recipe),Collections.singletonList(0));
        return new NativeMachineEditor(MachineInputConfiguration.empty(plan,0),Collections.singleton(2),Arrays.asList(0,1),Arrays.asList(1,2));
    }
    private static NativeOutputItemPicker picker()throws ReflectiveOperationException {
        NativeOutputItemPicker result=new NativeOutputItemPicker(new NativeOutputItemPicker.Source(){
            public int size(){return 1;}public String name(int index){return "item";}
            public Object copy(int index){return new Object();}public String identity(Object stack){return "8:mod:item:0:compound{3:key=i9;}";}
        });result.scan();return result;
    }
    private static NativeMachineConfigurationPanel allocate()throws Exception {
        Class<?> unsafe=Class.forName("sun.misc.Unsafe");Field singleton=unsafe.getDeclaredField("theUnsafe");singleton.setAccessible(true);
        return (NativeMachineConfigurationPanel)unsafe.getMethod("allocateInstance",Class.class).invoke(singleton.get(null),NativeMachineConfigurationPanel.class);
    }
    private static Field field(String name)throws ReflectiveOperationException {Field result=NativeMachineConfigurationPanel.class.getDeclaredField(name);result.setAccessible(true);return result;}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
