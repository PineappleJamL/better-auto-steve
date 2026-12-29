package org.betterautosteve.client;

import java.lang.reflect.Method;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/** 原生背景和槽位由原GUI绘制；助手只叠加标记和纯配置控件。 */
final class NativeMachineConfigurationPanel {
    private static final int PANEL_WIDTH=250,SLOT_RETURN_WIDTH=64;
    private static final int TAB_WIDTH=68,TAB_STEP=70,TAB_HEIGHT=18;
    private static final int RESOURCE_TABS_Y=14,ROLE_TABS_Y=34;
    private static final String[] FLUID_SIDES={"底面","顶面","北面","南面","西面","东面"};
    private static final int FLUID_ROWS=3,FLUID_MODE_Y=56,FLUID_AUTO_Y=190;
    private final ConfigurationClient.NativeUi ui;
    private final NativeContainerConfigurationClient window;
    private final NativeMachineEditor editor;
    private final NativeFluidMachineEditor fluidEditor;
    private final int inputSlot,outputSlot;
    private final Method rectangle,drawItem;
    private final Map<String,GameDisplayNames.Display> icons=new LinkedHashMap<String,GameDisplayNames.Display>();
    private int x,y,width=PANEL_WIDTH,materialPage;
    private Layout placement;
    private NativeOutputItemPicker picker;
    private String pickerNotice="",disabledHint="";
    private boolean pickerFailed;
    private boolean fluidTab,fluidOutput,slotsOnly;
    private int fluidPage;
    private String editingFluid;
    NativeMachineConfigurationPanel(ConfigurationClient.NativeUi ui,NativeContainerConfigurationClient window,
            NativeMachineEditor editor,Function<String,String> label,int inputSlot,int outputSlot)throws ReflectiveOperationException {
        this(ui,window,editor,label,inputSlot,outputSlot,null);
    }
    NativeMachineConfigurationPanel(ConfigurationClient.NativeUi ui,NativeContainerConfigurationClient window,
            NativeMachineEditor editor,Function<String,String> label,int inputSlot,int outputSlot,NativeFluidMachineEditor fluidEditor)throws ReflectiveOperationException {
        this.ui=ui;this.window=window;this.editor=editor;
        this.fluidEditor=fluidEditor;
        if(!itemOutputAllowed()){editor.outputMode(false);}
        this.inputSlot=inputSlot;this.outputSlot=outputSlot;
        rectangle=ConfigurationClient.NativeUi.method(Class.forName("net.minecraft.client.gui.Gui"),new Class<?>[]{int.class,int.class,int.class,int.class,int.class},"drawRect","func_73734_a");
        Class<?> stack=Class.forName("net.minecraft.item.ItemStack");
        drawItem=Class.forName("codechicken.nei.guihook.GuiContainerManager").getMethod("drawItem",int.class,int.class,stack,boolean.class,String.class);
    }
    private void layout()throws ReflectiveOperationException {
        Object screen=window.screen();
        placement=fit(ui.width(screen),ui.height(screen),window.left(),window.top(),window.inventoryWidth(),ui.scaleFactor());
        if(!placement.overlay){slotsOnly=false;}
        x=placement.x;
        y=placement.y;
        materialPage=Math.min(materialPage,materialPages(editor.materials().size())-1);
    }
    static Layout fit(int wide,int high,int nativeLeft,int nativeTop,int nativeWidth,int guiScale){
        int right=nativeLeft+nativeWidth+12,left=nativeLeft-12;
        double heightZoom=Math.min(1,high/330.0);
        // 留出面板背景和取整余量，缩放后也不会覆盖原生槽。
        double rightZoom=(wide-right)/(PANEL_WIDTH+7.0),leftZoom=left/(PANEL_WIDTH+7.0);
        boolean useRight=rightZoom>=heightZoom||rightZoom>=leftZoom;
        double zoom=Math.min(heightZoom,useRight?rightZoom:leftZoom);
        boolean overlay=zoom*guiScale<1;
        if(overlay){zoom=Math.min(heightZoom,wide/(PANEL_WIDTH+24.0));}
        if(zoom<=0){throw new IllegalStateException("配置窗口尺寸无效");}
        int x=overlay?(int)Math.round((wide/zoom-PANEL_WIDTH)/2)
                :useRight?(int)Math.ceil(right/zoom):(int)Math.floor(left/zoom)-PANEL_WIDTH;
        int y=overlay?12:Math.max(12,Math.min((int)Math.floor(nativeTop/zoom),(int)Math.floor(high/zoom)-312));
        int slotsReturnX=nativeLeft>=SLOT_RETURN_WIDTH+6?6:Math.max(0,wide-SLOT_RETURN_WIDTH-6);
        return new Layout(x,y,zoom,overlay,slotsReturnX);
    }
    static final class Layout {
        final int x,y,slotsReturnX;
        final double zoom;
        final boolean overlay;
        Layout(int x,int y,double zoom,boolean overlay,int slotsReturnX){this.x=x;this.y=y;this.zoom=zoom;this.overlay=overlay;this.slotsReturnX=slotsReturnX;}
        int localX(int mouseX){return (int)Math.floor(mouseX/zoom)-x;}
        int localY(int mouseY){return (int)Math.floor(mouseY/zoom)-y;}
        boolean slotsReturnAt(int mouseX,int mouseY){return mouseX>=slotsReturnX&&mouseX<slotsReturnX+SLOT_RETURN_WIDTH&&mouseY>=2&&mouseY<20;}
    }
    void draw(int mouseX,int mouseY)throws Exception {
        layout();disabledHint="";ui.push.invoke(null,0x46101);
        try {
            SlotSelectionRange outputRange=editor.outputRange();
            java.util.Collection<Integer> detected=outputRange!=null&&outputRange.mode==SlotSelectionRange.Mode.SPECIFIED
                    ?outputRange.selected:editor.outputs();
            for(NativeContainerConfigurationClient.Slot slot:window.slots()){
                if(slot.player||slot.physical<0){continue;}
                boolean input=editor.input().materials.containsKey(slot.physical),output=detected.contains(slot.physical);
                if(!input&&!output&&editor.selected()!=slot.physical){continue;}
                int color=output?0xFF6AD8EE:0xFFFFC76A,xx=window.left()+slot.x-1,yy=window.top()+slot.y-1;
                rect(xx,yy,xx+18,yy+1,color);rect(xx,yy+17,xx+18,yy+18,color);rect(xx,yy,xx+1,yy+18,color);rect(xx+17,yy,xx+18,yy+18,color);
            }
            // 窄窗口切换时让真实槽位完整露出，点击仍使用原生容器坐标。
            if(slotsOnly){
                drawButton(placement.slotsReturnX,2,SLOT_RETURN_WIDTH,18,"返回设置",true,mouseX,mouseY);
                return;
            }
            ui.matrices.draw(placement.zoom,()->{
                MonitorStyle.bevel(rectangle,x-6,y-6,width+12,316,MonitorStyle.PANEL,false);
                if(picker!=null){drawPicker(mouseX,mouseY);return;}
                text(inputSlot<0?"机器槽位配置":"熔炉槽位配置",0,0);
                if(slotSwitchVisible()){button(168,-6,82,"选择槽位",true,mouseX,mouseY);}
                if(fluidEditor!=null){
                    tabs(RESOURCE_TABS_Y,"物品","流体",fluidTab,mouseX,mouseY);
                    if(fluidTab){drawFluid(mouseX,mouseY);return;}
                }else{text("原界面 · 配置点击不取放",0,14);}
                if(!itemOutputAllowed()){
                    text("物品输入",0,36);
                    if(editor.materials().isEmpty()){text("当前配方没有物品输入",0,60);text("流体产物请在流体页配置",0,84);}
                    else{drawInput(mouseX,mouseY);}
                    status(editor.notice());button(0,286,120,"完成",true,mouseX,mouseY);button(128,286,122,"取消",true,mouseX,mouseY);return;
                }
                if(editor.materials().isEmpty()){text("输出检测",0,36);}
                else{
                    tabs(ROLE_TABS_Y,"输入设置","输出检测",editor.outputMode(),mouseX,mouseY);
                }
                if(!editor.outputMode()){drawInput(mouseX,mouseY);}
                else{
                    text("点击更换检测物品",0,60);
                    button(0,78,width,"",true,mouseX,mouseY);icon(editor.outputIdentity(),x+3,y+80);
                    ui.text(resourceName(editor.outputIdentity()),x+22,y+84,width-26,MonitorStyle.INK);
                    button(0,108,width,outputModeLabel(editor.outputRange()),true,mouseX,mouseY);
                    text(outputRangePrompt(editor.outputRange(),editor.outputs().size()),0,134);
                    if(outputSlotEditable(editor.outputRange())){text("左键标记产物槽，右键解除绑定",0,154);}
                    text(editor.outputIdentity().equals(editor.input().node.output)?"检测配方产物，按原目标与产率核账":"异于配方产物：仅观察，不取走、不计目标",0,180);
                }
                String feedback=pickerNotice.isEmpty()?editor.notice():pickerNotice;
                if(!editor.outputMode()){
                    int at=placement.localX(mouseX),row=placement.localY(mouseY);
                    if(at>=0&&at<250&&row>=78&&row<126&&at%128<122&&(row-78)%24<20){
                        int index=materialIndex(editor.materials().size(),materialPage,((row-78)/24)*2+at/128);
                        if(index>=0){feedback=resourceName(editor.materials().get(index));}
                    }
                }
                status(feedback);
                button(0,286,120,"完成",true,mouseX,mouseY);button(128,286,122,"取消",true,mouseX,mouseY);
            });
        }finally{ui.pop.invoke(null);}
    }
    private boolean itemOutputAllowed(){return editor.input().node.outputKind==org.betterautosteve.plan.ExecutionPlan.OutputKind.ITEM_COUNT;}
    private void tabs(int row,String first,String second,boolean secondSelected,int mouseX,int mouseY)throws ReflectiveOperationException {
        int hovered=tabAt(placement.localX(mouseX),placement.localY(mouseY),row);
        rect(x-2,y+row+TAB_HEIGHT,x+width+2,y+row+TAB_HEIGHT+1,MonitorStyle.SHADE);
        tab(0,row,first,!secondSelected,hovered==0);
        tab(TAB_STEP,row,second,secondSelected,hovered==1);
    }
    private void tab(int at,int row,String value,boolean selected,boolean hovered)throws ReflectiveOperationException {
        int left=x+at,top=y+row+(selected?0:2),right=left+TAB_WIDTH,bottom=y+row+TAB_HEIGHT;
        MonitorStyle.bevel(rectangle,left,top,right-left,bottom-top,selected?MonitorStyle.SELECTED:MonitorStyle.buttonColor(true,hovered),selected);
        ui.text(value,left+6,y+row+6,TAB_WIDTH-12,selected?MonitorStyle.BLUE:MonitorStyle.INK);
    }
    static int tabAt(int at,int row,int tabsY){
        if(row<tabsY||row>=tabsY+TAB_HEIGHT||at<0){return -1;}
        if(at<TAB_WIDTH){return 0;}
        return at>=TAB_STEP&&at<TAB_STEP+TAB_WIDTH?1:-1;
    }
    private void drawFluid(int mouseX,int mouseY)throws ReflectiveOperationException {
        tabs(ROLE_TABS_Y,"输入","输出",fluidOutput,mouseX,mouseY);
        int count=fluidCount(),pages=fluidPages(count);
        fluidPage=Math.min(fluidPage,pages-1);
        boolean all=fluidEditor.all(fluidOutput);
        if(count>0){button(0,FLUID_MODE_Y,width,all?"模式：全部":"模式：指定接口",true,mouseX,mouseY);}
        for(int cell=0;cell<FLUID_ROWS;cell++){
            int index=fluidPage*FLUID_ROWS+cell;if(index>=count){break;}
            String identity=fluidIdentity(index);
            long mb=fluidOutput?fluidEditor.outputMb():fluidEditor.inputMb(identity);
            int row=78+cell*30;
            if(identity.equals(editingFluid)&&!all){MonitorStyle.bevel(rectangle,x,y+row,width,20,MonitorStyle.SELECTED,true);}
            else{button(0,row,width,"",!all,mouseX,mouseY);}
            icon(identity,x+3,y+row+2);
            ui.text(fluidName(identity),x+22,y+row+6,width-26,all?MonitorStyle.MUTED:MonitorStyle.INK);
            text(mb+" mB / 份",4,row+21);
        }
        if(count==0){text(fluidOutput?"当前配方没有流体产物":"当前配方没有流体材料",0,84);}
        if(pages>1){button(0,168,40,"<",fluidPage>0,mouseX,mouseY);text((fluidPage+1)+" / "+pages,96,174);button(210,168,40,">",fluidPage+1<pages,mouseX,mouseY);}
        if(!all&&editingFluid!=null){drawFluidSides(mouseX,mouseY);}
        String feedback=fluidEditor.notice();int xx=placement.localX(mouseX),yy=placement.localY(mouseY),cell=fluidRowAt(xx,yy);
        if(cell>=0&&fluidPage*FLUID_ROWS+cell<count){feedback=fluidName(fluidIdentity(fluidPage*FLUID_ROWS+cell));}
        status(feedback);button(0,286,120,"完成",true,mouseX,mouseY);button(128,286,122,"取消",true,mouseX,mouseY);
    }
    private void drawFluidSides(int mouseX,int mouseY)throws ReflectiveOperationException {
        int selected=fluidEditor.side(editingFluid,fluidOutput);
        fluidSideButton(0,FLUID_AUTO_Y,width,"自动选择接口",selected==-1,mouseX,mouseY);
        for(int side=0;side<FLUID_SIDES.length;side++){
            fluidSideButton(side%3*84,214+side/3*22,82,FLUID_SIDES[side],side==selected,mouseX,mouseY);
        }
    }
    private void fluidSideButton(int at,int row,int size,String label,boolean selected,int mouseX,int mouseY)throws ReflectiveOperationException {
        if(selected){
            MonitorStyle.bevel(rectangle,x+at,y+row,size,20,MonitorStyle.SELECTED,true);
            ui.text(label,x+at+5,y+row+6,size-10,MonitorStyle.BLUE);
        }else{button(at,row,size,label,true,mouseX,mouseY);}
    }
    private int fluidCount(){return fluidOutput?(fluidEditor.hasOutput()?1:0):fluidEditor.inputs().size();}
    private static int fluidPages(int count){return Math.max(1,(count+FLUID_ROWS-1)/FLUID_ROWS);}
    private String fluidIdentity(int index){return fluidOutput?fluidEditor.outputIdentity():fluidEditor.inputs().get(index);}
    static int fluidRowAt(int at,int row){return at>=0&&at<250&&row>=78&&row<78+FLUID_ROWS*30&&(row-78)%30<20?(row-78)/30:-1;}
    static String fluidName(String identity){return ConfigurationClient.fluidLabel(identity);}
    boolean selectFluidTab(boolean value){
        if(fluidEditor==null){return false;}
        fluidTab=value;pickerNotice="";return true;
    }
    boolean saveReady(){
        if(fluidEditor!=null&&!fluidEditor.validate()){fluidTab=true;return false;}
        editor.finishSlotRanges(inputSlot>=0?inputSlot:automaticItemInputSlot());
        return true;
    }
    private int automaticItemInputSlot(){
        String identity=editor.unassignedMaterial();
        if(identity==null||window==null){return -1;}
        TreeConfigurationRenderer.VisualIdentity parsed=TreeConfigurationRenderer.parseIdentity(identity);
        if(parsed==null||parsed.hasNbt){return -1;}
        try{
            long deadline=System.nanoTime()+10000000L;
            Object stack=iconData(identity).stack;
            PlayerInventoryReader reader=new PlayerInventoryReader();
            if(stack==null||!identity.equals(reader.captureStack(stack).get("identity"))){return -1;}
            Class<?> stackType=Class.forName("net.minecraft.item.ItemStack");
            Class<?> slotType=Class.forName("net.minecraft.inventory.Slot");
            Class<?> inventoryType=Class.forName("net.minecraft.inventory.IInventory");
            Class<?> sidedType=Class.forName("net.minecraft.inventory.ISidedInventory");
            Method copy=ConfigurationClient.NativeUi.method(stackType,new Class<?>[0],"copy","func_77946_l");
            Method nativeAccepts=ConfigurationClient.NativeUi.method(slotType,new Class<?>[]{stackType},"isItemValid","func_75214_a");
            Method inventoryAccepts=ConfigurationClient.NativeUi.method(inventoryType,new Class<?>[]{int.class,stackType},"isItemValidForSlot","func_94041_b");
            Method faceAccepts=ConfigurationClient.NativeUi.method(sidedType,new Class<?>[]{int.class,stackType,int.class},"canInsertItem","func_102007_a");
            int accepted=uniqueAutomaticItemInput(editor,window.slots(),slot->{
                if(!inventoryType.isInstance(slot.inventory)){throw new ReflectiveOperationException("无法核验槽所属的库存");}
                if(!Boolean.TRUE.equals(nativeAccepts.invoke(slot.nativeSlot,copy.invoke(stack)))
                        ||!Boolean.TRUE.equals(inventoryAccepts.invoke(slot.inventory,slot.physical,copy.invoke(stack)))){return false;}
                if(sidedType.isInstance(slot.inventory)){
                    for(int side:editor.fallbackInputSides(slot.physical)){
                        if(System.nanoTime()>=deadline){return false;}
                        if(side>=0&&Boolean.TRUE.equals(faceAccepts.invoke(slot.inventory,slot.physical,copy.invoke(stack),side))){return true;}
                    }
                    return false;
                }
                return true;
            },deadline);
            return accepted>=0&&System.nanoTime()<deadline&&window.ready()&&System.nanoTime()<deadline?accepted:-1;
        }catch(Exception|LinkageError unavailable){return -1;}
    }
    interface InputSlotProof {boolean accepts(NativeContainerConfigurationClient.Slot slot)throws ReflectiveOperationException;}
    static int uniqueAutomaticItemInput(NativeMachineEditor editor,List<NativeContainerConfigurationClient.Slot> slots,
            InputSlotProof proof,long deadline)throws ReflectiveOperationException {
        if(editor.unassignedMaterial()==null){return -1;}
        int accepted=-1;
        // 不能按原生槽顺序猜投料位置；所有可用候选只允许产生一个明确结果。
        for(NativeContainerConfigurationClient.Slot slot:slots){
            if(System.nanoTime()>=deadline){return -1;}
            if(slot.player||!editor.fallbackInputCandidate(slot.physical)||!proof.accepts(slot)){continue;}
            if(accepted>=0){return -1;}
            accepted=slot.physical;
        }
        return System.nanoTime()<deadline?accepted:-1;
    }
    void fluidClick(int xx,int yy){
        if(xx<0||xx>=width){return;}
        int role=tabAt(xx,yy,ROLE_TABS_Y);
        if(role>=0){
            if(fluidOutput!=(role==1)){fluidOutput=role==1;fluidPage=0;editingFluid=null;}
            return;
        }
        int count=fluidCount(),pages=fluidPages(count);
        if(count>0&&yy>=FLUID_MODE_Y&&yy<FLUID_MODE_Y+20){fluidEditor.toggleMode(fluidOutput);editingFluid=null;return;}
        if(yy>=168&&yy<188){
            if(xx<40&&fluidPage>0){fluidPage--;editingFluid=null;}
            else if(xx>=210&&fluidPage+1<pages){fluidPage++;editingFluid=null;}
            return;
        }
        if(fluidEditor.all(fluidOutput)){return;}
        int cell=fluidRowAt(xx,yy),index=fluidPage*FLUID_ROWS+cell;
        if(cell>=0&&index<count){editingFluid=fluidIdentity(index);return;}
        if(editingFluid==null){return;}
        if(yy>=FLUID_AUTO_Y&&yy<FLUID_AUTO_Y+20){fluidEditor.selectSide(editingFluid,fluidOutput,-1);return;}
        int side=sideAt(xx,yy);
        if(side>=0){fluidEditor.selectSide(editingFluid,fluidOutput,side);}
    }
    private void drawInput(int mouseX,int mouseY)throws ReflectiveOperationException {
        text(editor.selected()<0?inputPrompt(inputSlot):"输入槽："+editor.selected(),0,60);
        int count=editor.materials().size(),pages=materialPages(count);
        if(pages>1){
            text((materialPage+1)+"/"+pages,148,60);
            button(188,56,28,"<",materialPage>0,mouseX,mouseY);button(220,56,30,">",materialPage+1<pages,mouseX,mouseY);
        }
        String chosen=editor.selected()<0?null:editor.input().materials.get(editor.selected());
        for(int cell=0;cell<4;cell++){
            int index=materialIndex(count,materialPage,cell);if(index<0){break;}
            String material=editor.materials().get(index);int at=cell%2*128,row=78+cell/2*24;
            boolean selected=material.equals(chosen),available=editor.selected()>=0;
            if(selected){MonitorStyle.bevel(rectangle,x+at,y+row,122,20,MonitorStyle.SELECTED,true);}
            else{button(at,row,122,"",available,mouseX,mouseY);}
            icon(material,x+at+3,y+row+2);
            ui.text((selected?"✓ ":"")+resourceName(material),x+at+22,y+row+6,96,available?MonitorStyle.INK:MonitorStyle.MUTED);
        }
        boolean assigned=chosen!=null;
        if(assigned){
            text(quantitySuggestionLabel(editor.input(),editor.selected()),0,140);
            text("按已选输入槽自动分配",0,158);
            button(128,174,122,"清除此输入槽",true,mouseX,mouseY);
        }else if(editor.selected()>=0){text("请选择当前配方材料",0,138);}
    }
    static int materialPages(int count){if(count<0||count>512){throw new IllegalArgumentException("配方材料数量超限");}return Math.max(1,(count+3)/4);}
    static int materialIndex(int count,int page,int cell){
        if(page<0||page>=materialPages(count)||cell<0||cell>=4){return -1;}
        int index=page*4+cell;return index<count?index:-1;
    }
    static int sideAt(int at,int row){
        if(at<0||at>=250||row<214||row>=256){return -1;}
        int column=at/84,relative=row-214,line=relative/22;
        return column<3&&at%84<82&&relative%22<20?line*3+column:-1;
    }
    static String inputPrompt(int slot){return slot<0?"点击要配置的输入槽":"点击原生输入槽"+slot+"选择材料";}
    static String quantitySuggestionLabel(org.betterautosteve.task.MachineInputConfiguration input,int slot){
        if(input.plan.configurationOnly){return "树用量待核验";}
        return "每份 "+input.node.inputsPerRun.get(input.materials.get(slot))+" 件";
    }
    static String outputPrompt(java.util.Set<Integer> outputs,int slot){
        if(slot<0){return outputs.isEmpty()?"点击产物槽，标记输出检测":"已标记 "+outputs.size()+" 个产物槽";}
        return "输出检测："+(outputs.contains(slot)?"已标记产物槽"+slot:"未标记；点击产物槽"+slot);
    }
    static String outputModeLabel(SlotSelectionRange range){
        return "输出模式："+(range==null?"未配置":range.mode==SlotSelectionRange.Mode.ALL?"全部":"指定槽位");
    }
    static boolean outputSlotEditable(SlotSelectionRange range){return range==null||range.mode!=SlotSelectionRange.Mode.ALL;}
    static int pickerRowAt(int at,int row){return at>=0&&at<250&&row>=72&&row<248&&(row-72)%22<20?(row-72)/22:-1;}
    static String outputRangePrompt(SlotSelectionRange range,int count){
        if(range==null){return "尚未配置输出范围；请切换模式或选择槽位";}
        if(range.mode==SlotSelectionRange.Mode.FIXED){return "旧配置固定范围："+count+"个槽；未自动扩大";}
        if(range.mode==SlotSelectionRange.Mode.SPECIFIED&&range.selected.isEmpty()){return "留空并点击完成时使用全部可提取产物槽";}
        return range.mode==SlotSelectionRange.Mode.ALL?"使用全部可提取产物位置，输入槽除外":"已指定 "+count+" 个产物槽";
    }
    static int scrolledPage(int page,int pages,int wheel){
        return Math.max(0,Math.min(pages-1,page-Integer.signum(wheel)));
    }
    /** 滚轮仅作用于当前可见列表，不向原生机器窗口派发。 */
    int mouse(int mouseX,int mouseY,int button,boolean down,int wheel)throws Exception {
        if(wheel==0&&(!down||button!=0&&button!=1)){return 0;}
        layout();int xx=placement.localX(mouseX),yy=placement.localY(mouseY);
        if(wheel!=0){
            if(slotsOnly||xx<0||xx>=width){return 0;}
            if(picker!=null){
                if(!pickerFailed&&yy>=72&&yy<272){picker.page(scrolledPage(picker.page(),picker.pages(),wheel));}
            }else if(fluidTab){
                if(yy>=78&&yy<188){
                    int next=scrolledPage(fluidPage,fluidPages(fluidCount()),wheel);
                    if(next!=fluidPage){fluidPage=next;editingFluid=null;}
                }
            }else if(!editor.outputMode()&&yy>=56&&yy<126){
                materialPage=scrolledPage(materialPage,materialPages(editor.materials().size()),wheel);
            }
            return 0;
        }
        if(button==1){
            if(picker!=null||slotsOnly&&placement.slotsReturnAt(mouseX,mouseY)){return 0;}
            if(slotsOnly||!placement.overlay&&(xx<0||xx>=width||yy< -6||yy>=310)){
                selectSlot(mouseX,mouseY,true);
            }else if(fluidTab){
                int cell=fluidRowAt(xx,yy),index=fluidPage*FLUID_ROWS+cell;
                if(cell>=0&&index<fluidCount()&&fluidIdentity(index).equals(editingFluid)){editingFluid=null;}
            }
            return 0;
        }
        if(slotsOnly){
            if(placement.slotsReturnAt(mouseX,mouseY)){slotsOnly=false;}
            else{selectSlot(mouseX,mouseY,false);}
            return 0;
        }
        if(picker!=null){return pickerMouse(xx,yy);}
        if(xx>=0&&xx<width&&yy>=-6&&yy<310){
            if(slotSwitchVisible()&&xx>=168&&yy<14){
                slotsOnly=true;
                return 0;
            }
            if(yy>=286&&yy<306){if(xx<120){return saveReady()?1:0;}if(xx>=128){return 2;}}
            int resource=tabAt(xx,yy,RESOURCE_TABS_Y);
            if(fluidEditor!=null&&resource>=0){selectFluidTab(resource==1);return 0;}
            if(fluidTab){fluidClick(xx,yy);return 0;}
            if(!itemOutputAllowed()&&editor.materials().isEmpty()){return 0;}
            int role=tabAt(xx,yy,ROLE_TABS_Y);
            if(role>=0&&!editor.materials().isEmpty()&&itemOutputAllowed()){
                if(editor.outputMode()!=(role==1)){editor.outputMode(role==1);}
                return 0;
            }
            if(!editor.outputMode()){
                if(yy>=56&&yy<76&&editor.materials().size()>4){
                    if(xx>=188&&xx<216&&materialPage>0){materialPage--;}
                    else if(xx>=220&&materialPage+1<materialPages(editor.materials().size())){materialPage++;}
                    return 0;
                }
                if(yy>=78&&yy<126){
                    int column=xx/128,row=(yy-78)/24;
                    if(column<2&&xx%128<122&&(yy-78)%24<20){
                        int index=materialIndex(editor.materials().size(),materialPage,row*2+column);
                        if(index>=0){editor.selectMaterial(editor.materials().get(index));}
                    }
                    return 0;
                }
                if(yy>=174&&yy<194&&xx>=128&&editor.input().materials.containsKey(editor.selected())){
                    editor.clearSlot();return 0;
                }
            }else{
                if(yy>=78&&yy<98){openPicker();return 0;}
                if(yy>=108&&yy<128){editor.toggleOutputRange();pickerNotice="";return 0;}
            }
            return 0;
        }
        if(!placement.overlay){selectSlot(mouseX,mouseY,false);}
        return 0;
    }
    private boolean slotSwitchVisible(){
        return placement.overlay&&!fluidTab
                &&(editor.outputMode()?outputSlotEditable(editor.outputRange()):!editor.materials().isEmpty());
    }
    static void slotClick(NativeMachineEditor editor,int physical,boolean remove){
        if(editor.outputMode()){
            SlotSelectionRange range=editor.outputRange();
            boolean marked=range!=null&&range.selected.contains(physical);
            if(marked!=remove){return;}
            editor.slot(physical);
            // “指定留空”在完成时会转为全部槽。明确解绑最后一槽时须恢复为未配置。
            if(remove&&range.selected.size()==1){editor.outputSelection(editor.outputIdentity(),null);}
        }else if(!remove){editor.slot(physical);}
        else if(editor.input().materials.containsKey(physical)||editor.selected()==physical){
            editor.slot(physical);
            if(editor.selected()==physical){editor.clearSlot();}
        }
    }
    private void selectSlot(int mouseX,int mouseY,boolean remove){
        if(fluidTab||!itemOutputAllowed()&&editor.materials().isEmpty()){return;}
        for(NativeContainerConfigurationClient.Slot slot:window.slots()){
            if(!slot.player&&slot.physical>=0&&mouseX>=window.left()+slot.x&&mouseX<window.left()+slot.x+16&&mouseY>=window.top()+slot.y&&mouseY<window.top()+slot.y+16){
                if(editor.outputMode()&&(!itemOutputAllowed()||!outputSlotEditable(editor.outputRange()))){return;}
                slotClick(editor,slot.physical,remove);return;
            }
        }
    }
    int keyboard(int key,char character,boolean down) {
        if(!down){return 0;}
        if(picker!=null){if(picker.key(key,character)){picker=null;pickerNotice="";pickerFailed=false;}return 0;}
        if(slotsOnly){if(key==1){slotsOnly=false;}return 0;}
        if(key==1){return 2;}
        return 0;
    }
    private void openPicker(){
        try{picker=NativeOutputItemPicker.open();pickerNotice="";pickerFailed=false;}
        catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){pickerNotice="无法打开物品列表："+failure(unavailable);}
    }
    private void drawPicker(int mouseX,int mouseY)throws ReflectiveOperationException {
        text("选择输出检测物品",0,0);
        MonitorStyle.bevel(rectangle,x,y+26,width,20,MonitorStyle.DARK,true);
        ui.text("搜索："+(picker.query().isEmpty()?"输入游戏内名称":picker.query()+"▏"),x+5,y+32,width-10);
        if(!pickerFailed){
            try{picker.scan();}catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){pickerFailed=true;pickerNotice=failure(unavailable);}
        }
        text(pickerFailed?"读取失败，请取消后重新打开":picker.complete()?"找到 "+picker.matches()+" 个物品":"搜索中 "+picker.scanned()+"/"+picker.size()+" · 找到 "+picker.matches(),0,54);
        if(!pickerFailed){
            for(int cell=0;cell<8;cell++){
                NativeOutputItemPicker.Entry entry;
                try{entry=picker.row(cell);}catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){pickerFailed=true;pickerNotice=failure(unavailable);break;}
                if(entry==null){break;}int row=72+cell*22;
                button(0,row,width,"",true,mouseX,mouseY);
                MonitorStyle.bevel(rectangle,x+2,y+row+1,18,18,MonitorStyle.SLOT,true);
                if(!entry.iconFailed){try{drawItem.invoke(null,x+3,y+row+2,entry.stack,false,"");}
                    catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){entry.iconFailed=true;}}
                if(entry.iconFailed){ui.text("?",x+7,y+row+6,12,MonitorStyle.EDGE);}
                ui.text(entry.name,x+23,y+row+6,width-27,MonitorStyle.INK);
            }
        }
        if(!pickerFailed&&picker.pages()>1){
            button(0,252,50,"<",picker.page()>0,mouseX,mouseY);text((picker.page()+1)+"/"+picker.pages(),66,258);
            button(200,252,50,">",picker.page()+1<picker.pages(),mouseX,mouseY);
        }
        if(pickerFailed){status(pickerNotice);}
        else if(!disabledHint.isEmpty()){
            MonitorStyle.bevel(rectangle,x,y+54,width,14,MonitorStyle.DARK,true);
            ui.text(disabledHint,x+4,y+57,width-8);
        }
        button(0,286,width,"取消",true,mouseX,mouseY);
    }
    private int pickerMouse(int xx,int yy){
        if(xx<0||xx>=width){return 0;}
        if(yy>=286&&yy<306){picker=null;pickerNotice="";pickerFailed=false;return 0;}
        if(pickerFailed){return 0;}
        if(picker.pages()>1&&yy>=252&&yy<272){if(xx<50){picker.page(picker.page()-1);}else if(xx>=200){picker.page(picker.page()+1);}return 0;}
        int cell=pickerRowAt(xx,yy);
        if(cell>=0){
            try{String identity=picker.choose(cell);if(identity!=null){editor.selectOutputIdentity(identity);picker=null;pickerNotice="";}}
            catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){pickerFailed=true;pickerNotice=failure(unavailable);}
        }
        return 0;
    }
    private static String failure(Throwable error){
        Throwable cause=error;for(int depth=0;depth<8&&cause.getCause()!=null;depth++){cause=cause.getCause();}
        return cause.getMessage()==null?cause.getClass().getSimpleName():cause.getMessage();
    }
    private void button(int at,int row,int size,String text,boolean enabled,int mouseX,int mouseY)throws ReflectiveOperationException {
        drawButton(x+at,y+row,size,20,text,enabled,x+placement.localX(mouseX),y+placement.localY(mouseY));
    }
    private void drawButton(int at,int row,int size,int high,String value,boolean enabled,int mouseX,int mouseY)throws ReflectiveOperationException {
        boolean hover=mouseX>=at&&mouseX<at+size&&mouseY>=row&&mouseY<row+high;
        if(hover&&!enabled){
            disabledHint="<".equals(value)?"已是第一页":">".equals(value)?"已是最后一页":
                    fluidTab?"全部模式无需逐项选择，请先切换至指定接口":"请先点击原生输入槽，再选择材料";
        }
        MonitorStyle.bevel(rectangle,at,row,size,high,MonitorStyle.buttonColor(enabled,hover),false);
        ui.text(value,at+5,row+(high-8)/2,size-10,enabled?MonitorStyle.INK:MonitorStyle.MUTED);
    }
    private GameDisplayNames.Display iconData(String identity){
        GameDisplayNames.Display icon=icons.get(identity);
        if(icon==null){
            icon=ConfigurationClient.resourceDisplay(identity);
            if(icons.size()>=64){icons.remove(icons.keySet().iterator().next());}
            icons.put(identity,icon);
        }
        return icon;
    }
    private String resourceName(String identity){return iconData(identity).name;}
    private void icon(String identity,int at,int row)throws ReflectiveOperationException {
        MonitorStyle.bevel(rectangle,at-1,row-1,18,18,MonitorStyle.SLOT,true);
        GameDisplayNames.Display icon=iconData(identity);
        if(icon.stack!=null){try{drawItem.invoke(null,at,row,icon.stack,false,"");return;}
            catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){icons.put(identity,new GameDisplayNames.Display(icon.name,null));}}
        ui.text("?",at+4,row+4,12,MonitorStyle.EDGE);
    }
    private void status(String value)throws ReflectiveOperationException {
        String remaining=disabledHint.isEmpty()?value:disabledHint;
        if(remaining.isEmpty()){return;}
        MonitorStyle.bevel(rectangle,x,y+258,width,26,MonitorStyle.DARK,true);
        Object font=ui.font.get(ui.minecraft);
        for(int line=0;line<2&&!remaining.isEmpty();line++){
            int end=0,next=0;
            while(next<remaining.length()){
                next=remaining.offsetByCodePoints(next,1);
                if(((Number)ui.widthText.invoke(font,remaining.substring(0,next))).intValue()>width-8){break;}end=next;
            }
            if(end==0){end=remaining.offsetByCodePoints(0,1);}
            ui.text(remaining.substring(0,end),x+4,y+261+line*11,width-8);remaining=remaining.substring(end);
        }
    }
    private void text(String value,int at,int row)throws ReflectiveOperationException {ui.text(value,x+at,y+row,width-at,MonitorStyle.INK);}
    private void rect(int left,int top,int right,int bottom,int color)throws ReflectiveOperationException {rectangle.invoke(null,left,top,right,bottom,color);}
}
