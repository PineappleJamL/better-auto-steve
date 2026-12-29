package org.betterautosteve.client;

import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.inventory.FurnaceReader;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 树配置只绘制已有纯数据；基本图标不能替代完整NBT身份或实际库存核验。 */
final class TreeConfigurationRenderer {
    private static final String[] FURNACE_NAMES={"输入(0)","燃料(1)","产物(2)"};
    private static final String[] FURNACE_SIDES={"顶面","只读","底面"};
    private final ConfigurationClient.NativeUi ui;
    private final Method rectangle,translate,drawItem;
    private final Map<String,Icon> icons=new LinkedHashMap<String,Icon>();
    private List<String> cachedWorkbenchGrid;
    private boolean cachedWorkbenchValid;

    TreeConfigurationRenderer(ConfigurationClient.NativeUi ui)throws ReflectiveOperationException {
        this.ui=ui;
        rectangle=ConfigurationClient.NativeUi.method(Class.forName("net.minecraft.client.gui.Gui"),
                new Class<?>[]{int.class,int.class,int.class,int.class,int.class},"drawRect","func_73734_a");
        translate=Class.forName("com.gtnewhorizons.angelica.glsm.GLSMMatrices").getMethod("glTranslated",double.class,double.class,double.class);
        Class<?> stack=Class.forName("net.minecraft.item.ItemStack");
        drawItem=Class.forName("codechicken.nei.guihook.GuiContainerManager").getMethod("drawItem",int.class,int.class,stack,boolean.class,String.class);
    }

    /** 节点位置已经由原生树缩放；只在图标外标记，不改原树矩阵或数量。 */
    void nodeMarks(List<NeiTreeBridge.NodePoint> points,Map<Integer,String> states,int selectedNodeId,int treeRight)throws ReflectiveOperationException {
        ui.push.invoke(null,0x46101);
        try {
            for(NeiTreeBridge.NodePoint point:points){
                if(point==null||point.size<1||point.x<2||point.y<28||(long)point.x+point.size+2>treeRight){continue;}
                String state=states.get(point.nodeId);if(state==null){state="未配置";}
                int color="已配置".equals(state)?0xFF8DDEAD:"未保存".equals(state)?0xFFFFCB78:0xFFC1CAD3;
                int left=point.x-2,top=point.y-2,right=point.x+point.size+2,bottom=point.y+point.size+2;
                if(point.nodeId==selectedNodeId){
                    rect(left,top,right,top+1,0xFFFFDE86);rect(left,bottom-1,right,bottom,0xFFFFDE86);
                    rect(left,top,left+1,bottom,0xFFFFDE86);rect(right-1,top,right,bottom,0xFFFFDE86);
                }
                int textWidth=((Number)ui.widthText.invoke(ui.font.get(ui.minecraft),state)).intValue();
                if((long)right+1+textWidth<treeRight){shortText(state,right+1,point.y+Math.max(0,(point.size-9)/2),color);}
                else{
                    // 空间不足时省略标记，完整文字仍在当前节点面板；不使用需猜测含义的符号。
                    if(point.y>=40){shortText(state,Math.max(2,point.x),point.y-10,color);}

                }
            }
        }finally{ui.pop.invoke(null);}
    }

    void draw(TreeConfigurationLayout layout,List<String> lines,List<NearbyInventoryAdapter.Observation> slots,
            Set<Integer> selected,String[] labels,boolean[] enabled,int mouseX,int mouseY)throws ReflectiveOperationException {
        draw(layout,lines,slots,selected,labels,enabled,mouseX,mouseY,null);
    }

    void draw(TreeConfigurationLayout layout,List<String> lines,List<NearbyInventoryAdapter.Observation> slots,
            Set<Integer> selected,String[] labels,boolean[] enabled,int mouseX,int mouseY,List<String> workbenchGrid)throws ReflectiveOperationException {
        draw(layout,lines,slots,selected,labels,enabled,mouseX,mouseY,workbenchGrid,null,false);
    }

    void draw(TreeConfigurationLayout layout,List<String> lines,List<NearbyInventoryAdapter.Observation> slots,
            Set<Integer> selected,String[] labels,boolean[] enabled,int mouseX,int mouseY,List<String> workbenchGrid,
            FurnaceReader.Observation furnace,boolean furnacePage)throws ReflectiveOperationException {
        draw(layout,lines,slots,selected,labels,enabled,mouseX,mouseY,workbenchGrid,furnace,furnacePage,null);
    }
    void draw(TreeConfigurationLayout layout,List<String> lines,List<NearbyInventoryAdapter.Observation> slots,
            Set<Integer> selected,String[] labels,boolean[] enabled,int mouseX,int mouseY,List<String> workbenchGrid,
            FurnaceReader.Observation furnace,boolean furnacePage,List<String> storageSummary)throws ReflectiveOperationException {
        if(labels.length!=14||enabled.length!=14){throw new IllegalArgumentException("树配置动作清单必须为14项");}
        // WorkbenchSelection发布不可变九格；同一冻结布局不逐帧重建身份列表。
        if(workbenchGrid!=cachedWorkbenchGrid){cachedWorkbenchGrid=workbenchGrid;cachedWorkbenchValid=workbenchGridValid(workbenchGrid);}
        ui.push.invoke(null,0x46101);
        try {
            if(!layout.available){ui.text(layout.reason,8,28,Math.max(160,layout.treeRight));return;}
            ui.matrices.draw(layout.zoom,()->{
                // 先统一缩放，再精确平移，Small奇数面板坐标不能向下取整后错开点击热区。
                translate.invoke(null,layout.left/(double)layout.zoom,layout.top/(double)layout.zoom,0.0);
                int panelHeight=layout.height/layout.zoom;
                MonitorStyle.bevel(rectangle,0,0,192,panelHeight,MonitorStyle.PANEL,false);
                MonitorStyle.bevel(rectangle,4,4,184,65,MonitorStyle.DARK,true);
                for(int row=0;row<Math.min(6,lines.size());row++){ui.text(lines.get(row),8,layout.textY(row),176);}
                if(storageSummary!=null){
                    // 来源配置是整容器授权，不绘制可误认作来源选择的库存格或悬停提示。
                    for(int row=0;row<Math.min(4,storageSummary.size());row++){ui.text(storageSummary.get(row),8,76+row*13,176,MonitorStyle.INK);}
                }else if(furnacePage){drawFurnace(layout,furnace,selected);}
                else if(workbenchGrid!=null){drawWorkbench(layout,workbenchGrid,cachedWorkbenchValid);}
                else for(int slot=0;slot<27;slot++){
                    int x=layout.slotX(slot),y=layout.slotY(slot);
                    NearbyInventoryAdapter.Observation observed=observation(slots,slot);
                    boolean chosen=observed!=null&&selected.contains(observed.endpoint.slot);
                    MonitorStyle.bevel(rectangle,x,y,18,18,chosen?MonitorStyle.SELECTED:MonitorStyle.SLOT,true);
                    if(observed==null){ui.text("?",x+5,y+5,12,MonitorStyle.EDGE);}
                    else if(observed.item!=null){
                        Icon icon=icon(observed.item);
                        if(icon.stack!=null&&!icon.failed){
                            try{drawItem.invoke(null,x+1,y+1,icon.stack,true,observed.count>1?Long.toString(observed.count):"");}
                            catch(ReflectiveOperationException | RuntimeException | LinkageError error){icon.failed=true;}
                        }
                        if(icon.stack==null||icon.failed){ui.text("?",x+5,y+5,12,MonitorStyle.EDGE);}
                    }
                    else{ui.text("-",x+6,y+5,10,MonitorStyle.EDGE);}
                    // 槽号在悬停详情单独显示，不能与未知符号、物品图标或数量叠字。
                    if(chosen){ui.text("+",x+12,y,8,MonitorStyle.BLUE);}
                }
                int hoveredAction=layout.actionAt(mouseX,mouseY);
                for(int id=0;id<labels.length;id++){
                    TreeConfigurationLayout.Rect physical=layout.actionRect(id);
                    int x=(physical.x-layout.left)/layout.zoom,y=(physical.y-layout.top)/layout.zoom;
                    MonitorStyle.bevel(rectangle,x,y,84,18,MonitorStyle.buttonColor(enabled[id],id==hoveredAction),false);
                    ui.text(labels[id],x+3,y+5,78,enabled[id]?MonitorStyle.INK:MonitorStyle.MUTED);
                }
                if(storageSummary!=null){return;}
                if(furnacePage){
                    int hoveredSlot=layout.furnaceSlotAt(mouseX,mouseY);
                    if(hoveredSlot>=0){drawFurnaceTip(layout,furnace,hoveredSlot,mouseY,panelHeight);}
                }else if(workbenchGrid!=null){
                    int hoveredCell=workbenchIndex(layout,mouseX,mouseY);
                    if(cachedWorkbenchValid&&hoveredCell>=0){drawWorkbenchTip(layout,workbenchGrid,hoveredCell,mouseY,panelHeight);}
                }else{
                    int hoveredSlot=layout.slotAt(mouseX,mouseY);
                    if(hoveredSlot>=0){drawSlotTip(layout,slots,hoveredSlot,mouseY,panelHeight);}
                }
            });
        }finally{ui.pop.invoke(null);}
    }

    /** 只消费Reader已经冻结的三槽；不重造Observation，也不由空输入推断配方或燃料足够。 */
    static Map<?,?> furnaceSlot(FurnaceReader.Observation furnace,int slot){
        if(furnace==null||slot<0||slot>2){return null;}
        Object raw=furnace.toData().get("slots");
        if(!(raw instanceof List<?>)||((List<?>)raw).size()!=3){return null;}
        Object entry=((List<?>)raw).get(slot);
        if(!(entry instanceof Map<?,?>)){return null;}
        Map<?,?> value=(Map<?,?>)entry;
        return Integer.valueOf(slot).equals(value.get("slot"))?value:null;
    }
    static boolean furnaceChosen(Set<Integer> selected,int slot){return slot!=1&&slot>=0&&slot<=2&&selected.contains(slot);}
    private void drawFurnace(TreeConfigurationLayout layout,FurnaceReader.Observation furnace,Set<Integer> selected)throws ReflectiveOperationException {
        for(int slot=0;slot<3;slot++){
            int column=8+slot*54,x=layout.furnaceSlotX(slot),y=layout.furnaceSlotY(slot);
            ui.text(FURNACE_NAMES[slot],column,76,54,MonitorStyle.INK);ui.text(FURNACE_SIDES[slot],column,87,54,MonitorStyle.INK);
            boolean chosen=furnaceChosen(selected,slot);
            MonitorStyle.bevel(rectangle,x,y,18,18,chosen?MonitorStyle.SELECTED:slot==1?MonitorStyle.DISABLED:MonitorStyle.SLOT,true);
            Map<?,?> value=furnaceSlot(furnace,slot);Object identity=value==null?null:value.get("identity");
            if(value==null){ui.text("?",x+5,y+5,12,MonitorStyle.EDGE);ui.text("未知",column,121,54,MonitorStyle.INK);}
            else if(identity==null){ui.text("-",x+6,y+5,10,MonitorStyle.EDGE);ui.text("空",column,121,54,MonitorStyle.INK);}
            else{
                Icon icon=icon((String)identity);String count=String.valueOf(value.get("count"));
                if(icon.stack!=null&&!icon.failed){
                    try{drawItem.invoke(null,x+1,y+1,icon.stack,true,"1".equals(count)?"":count);}
                    catch(ReflectiveOperationException | RuntimeException | LinkageError error){icon.failed=true;}
                }
                if(icon.stack==null||icon.failed){ui.text("?",x+5,y+5,12,MonitorStyle.EDGE);}
                ui.text("数量 "+count,column,121,54,MonitorStyle.INK);
            }
            if(chosen){ui.text("+",x+12,y,8,MonitorStyle.BLUE);}
        }
    }
    private void drawFurnaceTip(TreeConfigurationLayout layout,FurnaceReader.Observation furnace,int slot,
            int mouseY,int panelHeight)throws ReflectiveOperationException {
        Map<?,?> value=furnaceSlot(furnace,slot);int top=Math.min((mouseY-layout.top)/layout.zoom+12,panelHeight-54);
        MonitorStyle.bevel(rectangle,6,top,180,50,MonitorStyle.DARK,true);
        ui.text("原生槽 "+slot+(slot==1?"｜燃料只读":slot==0?"｜输入顶面":"｜产物底面"),10,top+4,172);
        if(value==null){ui.text("尚未读取，库存未知",10,top+15,172);}
        else if(value.get("identity")==null){ui.text("本次实际读取为空",10,top+15,172);}
        else{
            String identity=(String)value.get("identity");Icon icon=icon(identity);
            ui.text(icon.name+" ×"+value.get("count"),10,top+15,172);
        }
        ui.text(slot==1?"设施条件；不选择或补充燃料":"读取时快照；确认前仍需重新读取",10,top+37,172);
    }

    /** 配方九格是冻结材料预览，不创建Observation、Endpoint或持久槽选择。 */
    private void drawWorkbench(TreeConfigurationLayout layout,List<String> grid,boolean valid)throws ReflectiveOperationException {
        if(!valid){ui.text("配方布局尚未认证",8,76,176,MonitorStyle.INK);ui.text("不显示推测图标或库存",8,90,176,MonitorStyle.INK);return;}
        for(int cell=0;cell<9;cell++){
            int layoutSlot=(cell/3)*9+cell%3,x=layout.slotX(layoutSlot),y=layout.slotY(layoutSlot);
            MonitorStyle.bevel(rectangle,x,y,18,18,MonitorStyle.SLOT,true);
            Icon icon=icon(grid.get(cell));
            if(icon.stack!=null&&!icon.failed){
                try{drawItem.invoke(null,x+1,y+1,icon.stack,false,"");}
                catch(ReflectiveOperationException | RuntimeException | LinkageError error){icon.failed=true;}
            }
            if(icon.stack==null||icon.failed){ui.text("?",x+5,y+5,12,MonitorStyle.EDGE);}
        }
        ui.text("配方九格预览",70,88,112,MonitorStyle.INK);
        ui.text("非库存",70,102,112,MonitorStyle.MUTED);
    }
    private void drawWorkbenchTip(TreeConfigurationLayout layout,List<String> grid,int cell,int mouseY,int panelHeight)throws ReflectiveOperationException {
        int top=Math.min((mouseY-layout.top)/layout.zoom+12,panelHeight-54);
        MonitorStyle.bevel(rectangle,6,top,180,50,MonitorStyle.DARK,true);
        Icon icon=icon(grid.get(cell));
        ui.text("配方格 "+(cell/3+1)+"行 "+(cell%3+1)+"列",10,top+4,172);
        ui.text(icon.name,10,top+15,172);
        ui.text(icon.hasNbt?"含NBT基本外观；非实际库存":"冻结配方材料；非实际库存",10,top+37,172);
    }
    static boolean workbenchGridValid(List<String> grid){
        if(grid==null||grid.size()!=9){return false;}
        for(String identity:grid){if(parseIdentity(identity)==null){return false;}}
        return true;
    }
    static int workbenchIndex(TreeConfigurationLayout layout,int physicalX,int physicalY){
        int slot=layout.slotAt(physicalX,physicalY);
        return slot<0||slot%9>=3?-1:(slot/9)*3+slot%9;
    }

    private void drawSlotTip(TreeConfigurationLayout layout,List<NearbyInventoryAdapter.Observation> slots,int slot,
            int mouseY,int panelHeight)throws ReflectiveOperationException {
        NearbyInventoryAdapter.Observation observed=observation(slots,slot);
        int top=Math.min((mouseY-layout.top)/layout.zoom+12,panelHeight-54);
        MonitorStyle.bevel(rectangle,6,top,180,50,MonitorStyle.DARK,true);
        ui.text("槽 "+(observed==null?slot+1:observed.endpoint.slot+1)+(observed==null?"｜尚未读取":observed.item==null?"｜已读取为空":"｜数量 "+observed.count),10,top+4,172);
        if(observed==null){ui.text("库存未知，不提供选槽授权",10,top+15,172);return;}
        if(observed.item==null){ui.text("空槽来自本次实际读取",10,top+15,172);return;}
        Icon icon=icon(observed.item);
        ui.text(icon.name,10,top+15,172);
        ui.text(icon.failed?"图标未适配，身份保持原值":icon.hasNbt?"含NBT变体；图标仅显示基本外观":"读取时快照；执行前仍需核验",10,top+37,172);
    }
    private static NearbyInventoryAdapter.Observation observation(List<NearbyInventoryAdapter.Observation> slots,int index){
        if(slots==null||slots.isEmpty()||slots.size()>27||index>=slots.size()){return null;}
        NearbyInventoryAdapter.Observation value=slots.get(index);
        int offset=slots.get(0).endpoint.slot;
        return value!=null&&value.endpoint!=null&&value.endpoint.slot==offset+index?value:null;
    }
    void pager(TreeConfigurationLayout layout,int page,int pages)throws ReflectiveOperationException {
        ui.push.invoke(null,0x46101);
        try{ui.matrices.draw(layout.zoom,()->{
            translate.invoke(null,layout.left/(double)layout.zoom,layout.top/(double)layout.zoom,0.0);
            MonitorStyle.bevel(rectangle,4,62,184,13,MonitorStyle.DARK,true);
            ui.text("‹ 上页",8,64,36);ui.text((page+1)+" / "+pages,74,64,62);ui.text("下页 ›",144,64,36);
        });}finally{ui.pop.invoke(null);}
    }
    private Icon icon(String identity){
        Icon cached=icons.get(identity);if(cached!=null){return cached;}
        VisualIdentity parsed=parseIdentity(identity);
        GameDisplayNames.Display display=ConfigurationClient.resourceDisplay(identity);
        Icon result=new Icon(display.stack,display.name,parsed!=null&&parsed.hasNbt);
        if(icons.size()>=64){icons.remove(icons.keySet().iterator().next());}icons.put(identity,result);return result;
    }
    private void rect(int left,int top,int right,int bottom,int color)throws ReflectiveOperationException {rectangle.invoke(null,left,top,right,bottom,color);}
    private void shortText(String value,int x,int y,int color)throws ReflectiveOperationException {ui.text.invoke(ui.font.get(ui.minecraft),value,x,y,color);}

    /** 仅解析绘制基本图标所需的前缀；不从规范化NBT文本重建或授权物品。 */
    static VisualIdentity parseIdentity(String identity){
        if(identity==null){return null;}
        try {
            int separator=identity.indexOf(':');if(separator<=0||separator>4){return null;}
            String lengthText=identity.substring(0,separator);int length=Integer.parseInt(lengthText);
            if(length<1||length>1024||!lengthText.equals(Integer.toString(length))){return null;}
            int start=separator+1,end=start+length;
            if(end>=identity.length()||identity.charAt(end)!=':'){return null;}
            String registryName=identity.substring(start,end);int namespace=registryName.indexOf(':');
            if(namespace<=0||namespace==registryName.length()-1||namespace!=registryName.lastIndexOf(':')){return null;}
            for(int i=0;i<registryName.length();i++){char c=registryName.charAt(i);if(Character.isWhitespace(c)||Character.isISOControl(c)||c=='\u00a7'){return null;}}
            int damageEnd=identity.indexOf(':',end+1);if(damageEnd<0){return null;}
            String damageText=identity.substring(end+1,damageEnd);int damage=Integer.parseInt(damageText);
            if(damage<0||!damageText.equals(Integer.toString(damage))){return null;}
            int nbtStart=damageEnd+1;boolean absent=identity.length()==nbtStart+4&&identity.startsWith("null",nbtStart);
            if(!absent&&(!identity.startsWith("compound{",nbtStart)||!identity.endsWith("}"))){return null;}
            return new VisualIdentity(registryName,damage,!absent);
        }catch(IndexOutOfBoundsException | NumberFormatException invalid){return null;}
    }
    static final class VisualIdentity {
        final String registry;final int damage;final boolean hasNbt;
        private VisualIdentity(String registry,int damage,boolean hasNbt){this.registry=registry;this.damage=damage;this.hasNbt=hasNbt;}
    }
    private static final class Icon {
        final Object stack;final String name;final boolean hasNbt;boolean failed;
        Icon(Object stack,String name,boolean hasNbt){this.stack=stack;this.name=name;this.hasNbt=hasNbt;}
    }
}
