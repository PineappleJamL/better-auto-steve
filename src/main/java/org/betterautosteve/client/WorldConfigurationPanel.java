package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.lang.reflect.Method;

/** 世界对象配置的纯展示面板；按钮只描述输入几何，不读取或修改任何配置。 */
final class WorldConfigurationPanel {
    enum Action { STORAGE,MACHINE,CONFIRM,REMOVE_STORAGE,PREVIOUS_NODE,NEXT_NODE,PREVIOUS_PAGE,NEXT_PAGE,CHOOSE_OTHER,OVERVIEW,SAVE_PLAN,RESTORE_PLAN,CLOSE,
        FLUID_SOURCE,FLUID_INPUT,PREVIOUS_FLUID,NEXT_FLUID,REMOVE_FLUID,BACK_OBJECT,RECHECK,RETRY_SAVE,DISCARD_EDIT }
    static final class Slot {
        final int physical;final String identity;final long count;final boolean inventoryKnown;
        Slot(int physical,String identity,long count){
            this(physical,identity,count,true);
        }
        Slot(int physical,String identity,long count,boolean inventoryKnown){
            if(physical<0||physical>=4096||count<0){throw new IllegalArgumentException("展示槽号或数量无效");}
            if(!inventoryKnown&&(identity!=null||count!=0)){throw new IllegalArgumentException("未知库存不能携带物品数量");}
            this.physical=physical;this.identity=identity;this.count=count;this.inventoryKnown=inventoryKnown;
        }
    }
    static final class View {
        final String objectLabel,itemIdentity,itemLabel,subtitle,notice;
        final List<String> details;final Map<Action,String> disabledReasons;
        final List<String> relations;final List<Action> actions;final Set<Action> enabled;final List<Slot> slots;final Set<Integer> selected;
        View(String objectLabel,String itemIdentity,String itemLabel,String subtitle,List<String> relations,String notice,
                List<Action> actions,Set<Action> enabled,List<Slot> slots,Set<Integer> selected){
            this(objectLabel,itemIdentity,itemLabel,subtitle,relations,notice,actions,enabled,slots,selected,Collections.<String>emptyList(),Collections.<Action,String>emptyMap());
        }
        View(String objectLabel,String itemIdentity,String itemLabel,String subtitle,List<String> relations,String notice,
                List<Action> actions,Set<Action> enabled,List<Slot> slots,Set<Integer> selected,List<String> details,Map<Action,String> disabledReasons){
            if(details==null||disabledReasons==null){throw new IllegalArgumentException("对象检查详情缺失");}
            this.details=Collections.unmodifiableList(new ArrayList<String>(details));this.disabledReasons=Collections.unmodifiableMap(new LinkedHashMap<Action,String>(disabledReasons));
            if(relations==null||actions==null||enabled==null||slots==null||selected==null||actions.size()>8||slots.size()>18
                    ||relations.size()>512){throw new IllegalArgumentException("对象面板展示数据缺失或超过当前页预算");}
            Set<Action> unique=EnumSet.noneOf(Action.class);for(Action action:actions){if(action==null||!unique.add(action)){throw new IllegalArgumentException("对象面板动作重复或缺失");}}
            Set<Integer> physical=new HashSet<Integer>();for(Slot slot:slots){if(slot==null||!physical.add(slot.physical)){throw new IllegalArgumentException("对象面板槽号重复或缺失");}}
            for(String relation:relations){if(relation==null){throw new IllegalArgumentException("对象连接描述缺失");}}
            EnumSet<Action> allowed=EnumSet.noneOf(Action.class);for(Action action:enabled){if(action==null){throw new IllegalArgumentException("对象面板动作状态缺失");}allowed.add(action);}
            Set<Integer> picked=new HashSet<Integer>();for(Integer slot:selected){if(slot==null||slot<0||slot>=4096){throw new IllegalArgumentException("对象面板选中槽号无效");}picked.add(slot);}
            this.objectLabel=string(objectLabel);this.itemIdentity=itemIdentity;this.itemLabel=string(itemLabel);this.subtitle=string(subtitle);this.notice=string(notice);
            this.relations=Collections.unmodifiableList(new ArrayList<String>(relations));this.actions=Collections.unmodifiableList(new ArrayList<Action>(actions));
            this.enabled=Collections.unmodifiableSet(allowed);this.slots=Collections.unmodifiableList(new ArrayList<Slot>(slots));this.selected=Collections.unmodifiableSet(picked);
        }
    }
    static final class Button {
        final int id;final Action action;final String label;final boolean enabled;final int x,y,width,height;
        Button(int id,Action action,String label,boolean enabled,int x,int y,int width,int height){this.id=id;this.action=action;this.label=label;this.enabled=enabled;this.x=x;this.y=y;this.width=width;this.height=height;}
        boolean contains(int mouseX,int mouseY){return mouseX>=x&&mouseY>=y&&(long)mouseX<x+(long)width&&(long)mouseY<y+(long)height;}
    }
    static final class Layout {
        final int zoom,width,height;final List<Button> buttons;
        final int left,top,panelWidth,panelHeight,subtitleY,relationsY,relationRows,noticeY,noticeRows;
        Layout(int width,int height,int left,int top,int panelWidth,int panelHeight,int subtitleY,int relationsY,
                int relationRows,int noticeY,int noticeRows,List<Button> buttons){
            this.zoom=1;this.width=width;this.height=height;this.left=left;this.top=top;this.panelWidth=panelWidth;this.panelHeight=panelHeight;
            this.subtitleY=subtitleY;this.relationsY=relationsY;this.relationRows=relationRows;this.noticeY=noticeY;this.noticeRows=noticeRows;
            this.buttons=Collections.unmodifiableList(new ArrayList<Button>(buttons));
        }
    }
    private final ConfigurationClient.NativeUi ui;
    private final Method rectangle,translate,drawItem,hoveringText;
    private String noticeKey;private List<String> noticeLines=Collections.emptyList();
    WorldConfigurationPanel(ConfigurationClient.NativeUi ui)throws ReflectiveOperationException {
        if(ui==null){throw new IllegalArgumentException("缺少原生绘制接口");}this.ui=ui;
        rectangle=ConfigurationClient.NativeUi.method(Class.forName("net.minecraft.client.gui.Gui"),new Class<?>[]{int.class,int.class,int.class,int.class,int.class},"drawRect","func_73734_a");
        translate=Class.forName("com.gtnewhorizons.angelica.glsm.GLSMMatrices").getMethod("glTranslated",double.class,double.class,double.class);
        Class<?> stack=Class.forName("net.minecraft.item.ItemStack");
        drawItem=Class.forName("codechicken.nei.guihook.GuiContainerManager").getMethod("drawItem",int.class,int.class,stack,boolean.class,String.class);
        Method hover=null;for(String name:new String[]{"drawHoveringText","func_146283_a"}){try{hover=ui.screenType.getDeclaredMethod(name,List.class,int.class,int.class);hover.setAccessible(true);break;}catch(NoSuchMethodException missing){/* 匹配另一发行映射。 */}}
        if(hover==null){throw new NoSuchMethodException("GuiScreen.drawHoveringText");}hoveringText=hover;
    }
    static Layout create(int width,int height,int scaleFactor,View view){return create(width,height,scaleFactor,view,false);}
    /** 总览和原生树共屏，优先保留路线空间，小窗口仍留出完整槽位区。 */
    static Layout createOverview(int width,int height,int scaleFactor,View view){return create(width,height,scaleFactor,view,true);}
    private static Layout create(int width,int height,int scaleFactor,View view,boolean overview){
        if(width<182||height<100||scaleFactor<1||view==null){throw new IllegalArgumentException("对象面板需要有效的原生GUI尺寸与展示数据");}
        // 原生 GuiScreen 已按玩家设置给出逻辑尺寸，紧凑排版压缩行距，不再缩放整个界面。
        int panelWidth=overview?Math.min(240,Math.max(170,width/2-8)):Math.min(288,width-12);
        int relations=Math.min(3,view.relations.size()),notice=view.notice.isEmpty()?0:2;
        int slotRows=(view.slots.size()+8)/9,actionRows=(view.actions.size()+1)/2;
        int available=height-12;
        boolean compact=panelHeight(50,20,relations,notice,slotRows,actionRows)>available;
        int header=compact?(height<160?30:43):50,pitch=compact?18:20;
        int actionColumns=height<160&&panelWidth>=240?3:2;
        actionRows=(view.actions.size()+actionColumns-1)/actionColumns;
        int panelHeight=panelHeight(header,pitch,relations,notice,slotRows,actionRows);
        while(panelHeight>available&&relations>0){relations--;panelHeight=panelHeight(header,pitch,relations,notice,slotRows,actionRows);}
        while(panelHeight>available&&notice>0){notice--;panelHeight=panelHeight(header,pitch,relations,notice,slotRows,actionRows);}
        if(panelHeight>available){throw new IllegalArgumentException("原生GUI没有足够空间显示本页操作");}
        int left=width-panelWidth-6,top=(height-panelHeight)/2;
        int noticeY=header+relations*10+(notice>0?2:0);
        int slotsY=noticeY+notice*10+(slotRows>0?3:0);
        int actionsY=slotsY+slotRows*pitch+(actionRows>0?3:0);
        List<Button> buttons=new ArrayList<Button>();
        int slotPitch=Math.min(pitch,(panelWidth-8)/9);
        int slotLeft=(panelWidth-8*slotPitch-18)/2;
        for(int index=0;index<view.slots.size();index++){
            Slot slot=view.slots.get(index);buttons.add(new Button(2000+slot.physical,null,"",true,
                    left+slotLeft+(index%9)*slotPitch,top+slotsY+(index/9)*pitch,18,18));
        }
        int buttonWidth=(panelWidth-6*(actionColumns+1))/actionColumns;
        for(int index=0;index<view.actions.size();index++){
            Action action=view.actions.get(index);buttons.add(new Button(action.ordinal(),action,label(action),view.enabled.contains(action),
                    left+6+(index%actionColumns)*(buttonWidth+6),top+actionsY+(index/actionColumns)*pitch,buttonWidth,pitch-2));
        }
        int subtitleY=header==30?-1:compact?34:39;
        return new Layout(width,height,left,top,panelWidth,panelHeight,subtitleY,header,relations,noticeY,notice,buttons);
    }
    private static int panelHeight(int header,int pitch,int relations,int notice,int slots,int actions){
        return header+relations*10+(notice>0?2+notice*10:0)+(slots>0?3+slots*pitch:0)+(actions>0?3+actions*pitch:0)+6;
    }
    static String label(Action action){
        switch(action){
            case STORAGE:return "共享仓储";case MACHINE:return "配置机器";case CONFIRM:return "完成";
            case REMOVE_STORAGE:return "移出共享仓储";case PREVIOUS_NODE:return "上个产物";case NEXT_NODE:return "下个产物";
            case PREVIOUS_PAGE:return "上一页";case NEXT_PAGE:return "下一页";case CHOOSE_OTHER:return "另选对象";
            case OVERVIEW:return "计划总览";case SAVE_PLAN:return "保存计划";case RESTORE_PLAN:return "恢复计划";case CLOSE:return "结束配置";
            case BACK_OBJECT:return "取消";case RECHECK:return "重新检查";case RETRY_SAVE:return "重试保存";case DISCARD_EDIT:return "取消未保存修改";
            case FLUID_SOURCE:return "共享流体来源";case FLUID_INPUT:return "流体投到这里";
            case PREVIOUS_FLUID:return "上种流体";case NEXT_FLUID:return "下种流体";case REMOVE_FLUID:return "移除此流体连接";
            default:throw new IllegalArgumentException("未知对象面板动作");
        }
    }
    void draw(Layout layout,View view,int mouseX,int mouseY)throws ReflectiveOperationException {
        if(layout==null||view==null){throw new IllegalArgumentException("缺少对象面板布局或数据");}
        ui.push.invoke(null,0x46101);
        try{ui.matrices.draw(layout.zoom,()->{
            translate.invoke(null,layout.left/(double)layout.zoom,layout.top/(double)layout.zoom,0.0);
            MonitorStyle.bevel(rectangle,0,0,layout.panelWidth,layout.panelHeight,MonitorStyle.PANEL,false);
            ui.text(view.objectLabel.isEmpty()?"先选择箱子或机器":view.objectLabel,7,6,layout.panelWidth-14,MonitorStyle.INK);
            if(view.itemIdentity!=null){
                MonitorStyle.bevel(rectangle,6,15,18,18,MonitorStyle.SLOT,true);
                icon(view.itemIdentity,7,16);
            }
            ui.text(view.itemLabel.isEmpty()?"当前计划产物":view.itemLabel,29,20,layout.panelWidth-36,MonitorStyle.INK);
            if(layout.subtitleY>=0){ui.text(view.subtitle,7,layout.subtitleY,layout.panelWidth-14,MonitorStyle.MUTED);}
            for(int row=0;row<layout.relationRows;row++){
                String relation=view.relations.get(row)+(row==layout.relationRows-1&&view.relations.size()>layout.relationRows?" …":"");
                ui.text(relation,7,layout.relationsY+row*10,layout.panelWidth-14,MonitorStyle.INK);
            }
            List<String> lines=notice(view.notice,layout.panelWidth-16,layout.noticeRows);
            if(!lines.isEmpty()){
                MonitorStyle.bevel(rectangle,4,layout.noticeY-2,layout.panelWidth-8,layout.noticeRows*10+3,MonitorStyle.DARK,true);
                for(int row=0;row<lines.size();row++){ui.text(lines.get(row),8,layout.noticeY+row*10,layout.panelWidth-16);}
            }
            int slotIndex=0;
            for(Button button:layout.buttons){
                int x=(button.x-layout.left)/layout.zoom,y=(button.y-layout.top)/layout.zoom,w=button.width/layout.zoom,h=button.height/layout.zoom;
                boolean hover=button.contains(mouseX,mouseY);
                if(button.action==null){
                    Slot slot=view.slots.get(slotIndex++);boolean selected=view.selected.contains(slot.physical);
                    MonitorStyle.bevel(rectangle,x,y,w,h,selected?MonitorStyle.SELECTED:hover?MonitorStyle.HOVER:MonitorStyle.SLOT,true);
                    if(slot.identity!=null){icon(slot.identity,x+1,y+1);}
                    else if(!slot.inventoryKnown){ui.text("?",x+5,y+4,12,MonitorStyle.EDGE);}
                    if(slot.count>0){String count=compactCount(slot.count);int countWidth=textWidth(count);ui.text(count,x+17-countWidth,y+10,Math.max(18,countWidth));}
                    if(selected){ui.text("+",x+12,y-2,8,MonitorStyle.BLUE);}
                }else{
                    MonitorStyle.bevel(rectangle,x,y,w,h,MonitorStyle.buttonColor(button.enabled,hover),false);
                    int textWidth=Math.min(w-10,textWidth(button.label));
                    ui.text(button.label,x+(w-textWidth)/2,y+(h-8)/2,w-10,button.enabled?MonitorStyle.INK:MonitorStyle.MUTED);
                }
            }
        });}finally{ui.pop.invoke(null);}
        List<String> detail=null;
        if(mouseX>=layout.left&&mouseX<layout.left+layout.panelWidth&&mouseY>=layout.top+(layout.subtitleY<0?16:layout.subtitleY)
                &&mouseY<layout.top+layout.relationsY){
            detail=new ArrayList<String>();
            if(layout.subtitleY<0&&!view.subtitle.isEmpty()){detail.add(view.subtitle);}
            detail.addAll(view.details);
        }
        if(mouseX>=layout.left&&mouseX<layout.left+layout.panelWidth*layout.zoom&&mouseY>=layout.top+layout.noticeY*layout.zoom&&mouseY<layout.top+(layout.noticeY+layout.noticeRows*10)*layout.zoom){detail=Collections.singletonList(view.notice);}
        // 原生悬停同时显示物理槽号、完整数量和本地化名称。
        for(Button button:layout.buttons){if(button.action==null&&button.contains(mouseX,mouseY)){
            for(Slot slot:view.slots){if(slot.physical==button.id-2000){detail=new ArrayList<String>();detail.add("物理槽 "+slot.physical+(view.selected.contains(slot.physical)?" · 已选":" · 未选"));detail.add(slot.inventoryKnown?"数量 "+slot.count:"仅槽位结构，库存尚未读取");if(slot.inventoryKnown){detail.add(slot.identity==null?"本次读取为空":ConfigurationClient.resourceDisplay(slot.identity).name);}break;}}
            break;
        }}
        for(Button button:layout.buttons){if(button.action!=null&&!button.enabled&&button.contains(mouseX,mouseY)){
            String reason=view.disabledReasons.get(button.action);detail=Collections.singletonList(reason==null?"请等待当前读写完成后操作":reason);break;
        }}
        if(detail!=null&&!detail.isEmpty()){
            List<String> wrapped=new ArrayList<String>();int available=Math.max(100,Math.min(280,layout.width-30));
            for(String line:detail){int from=0;while(from<line.length()){int end=from;while(end<line.length()){int next=line.offsetByCodePoints(end,1);if(textWidth(line.substring(from,next))>available){break;}end=next;}if(end==from){end=line.offsetByCodePoints(from,1);}wrapped.add(line.substring(from,end));from=end;}}
            hoveringText.invoke(ui.screen(),wrapped,mouseX,mouseY);
        }
    }
    private List<String> notice(String value,int available,int rows)throws ReflectiveOperationException {
        String bounded=string(value).replace('\n',' ').replace('\r',' ');if(bounded.length()>512){bounded=bounded.substring(0,512)+"…";}
        String key=rows+":"+available+":"+bounded;if(key.equals(noticeKey)){return noticeLines;}
        List<String> result=new ArrayList<String>();int from=0;
        while(from<bounded.length()&&result.size()<rows){
            int end=from;while(end<bounded.length()){
                int next=bounded.offsetByCodePoints(end,1);if(textWidth(bounded.substring(from,next))>available-8){break;}end=next;
            }
            if(end==from){break;}String line=bounded.substring(from,end);
            if(result.size()==rows-1&&end<bounded.length()){line+="…";}result.add(line);from=end;
        }
        noticeKey=key;noticeLines=Collections.unmodifiableList(result);return noticeLines;
    }
    static String compactCount(long count){
        long[] units={1000000000000000000L,1000000000000000L,1000000000000L,1000000000L,1000000L,1000L};
        String[] suffix={"E","P","T","G","M","k"};for(int index=0;index<units.length;index++){if(count>=units[index]){return Long.toString(count/units[index])+suffix[index];}}
        return Long.toString(count);
    }
    void icon(String identity,int x,int y)throws ReflectiveOperationException {
        Object stack=ConfigurationClient.resourceDisplay(identity).stack;
        if(stack!=null){
            try{drawItem.invoke(null,x,y,stack,false,"");return;}
            catch(ReflectiveOperationException|RuntimeException|LinkageError error){/* 以占位符显示无可绘制贴图的资源。 */}
        }
        ui.text("?",x+5,y+4,10,MonitorStyle.INK);
    }
    private int textWidth(String value)throws ReflectiveOperationException{return ((Number)ui.widthText.invoke(ui.font.get(ui.minecraft),value)).intValue();}
    private static String string(String value){return value==null?"":value;}
}
