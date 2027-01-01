package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 玩家点击或用快捷键绑定原生窗口中的真实槽位。 */
final class SerialNativeSlotPicker {
    static final int NONE=0,DONE=1,CANCEL=2;
    private static final int MAX_BAR_WIDTH=388;
    private final ConfigurationClient.NativeUi ui;
    private final NativeContainerConfigurationClient window;
    private final ConfigurationRead.Result read;
    private final boolean input;
    private final String contextTitle;
    private final boolean catalyst;
    private Endpoint chosen;
    private Object selectedTank;
    private int chosenCatalyst=-1;
    private String selectionNotice="";
    private boolean fluidHighlightFailed;
    private SerialInputPopup popup;
    private ConfigurationGraphPanel inputPanel;
    private SerialRoute.Node collection,initialCollection;
    private final Set<Integer> selectedSlots=new HashSet<>();

    SerialNativeSlotPicker(ConfigurationClient.NativeUi ui,NativeContainerConfigurationClient window,ConfigurationRead.Result read,
            Endpoint previous,boolean input)throws ReflectiveOperationException {
        this(ui,window,read,previous,input,"");
    }
    SerialNativeSlotPicker(ConfigurationClient.NativeUi ui,NativeContainerConfigurationClient window,ConfigurationRead.Result read,
            Endpoint previous,boolean input,String contextTitle)throws ReflectiveOperationException {
        this(ui,window,read,previous,input,contextTitle,false);
    }
    SerialNativeSlotPicker(ConfigurationClient.NativeUi ui,NativeContainerConfigurationClient window,String title)
            throws ReflectiveOperationException {
        this(ui,window,null,null,true,title,true);
    }
    private SerialNativeSlotPicker(ConfigurationClient.NativeUi ui,NativeContainerConfigurationClient window,ConfigurationRead.Result read,
            Endpoint previous,boolean input,String contextTitle,boolean catalyst)throws ReflectiveOperationException {
        this.ui=ui;this.window=window;this.read=read;this.input=input;
        this.catalyst=catalyst;
        this.contextTitle=contextTitle==null?"":contextTitle;
        if(previous!=null&&previous.dimension==read.request.dimension&&previous.physicalInventoryId().equals(read.inventoryEndpoint(0).physicalInventoryId())&&previous.worldKey.equals(read.request.worldKey)){
            chosen=SerialRouteGraph.itemSlot(read,previous.slot,previous.side);
        }
    }

    boolean catalyst(){return catalyst;}
    void editInputs(SerialItemInputDraft draft,ConfigurationGraphPanel.Icon icon){
        popup=new SerialInputPopup(draft.forMachine(read.inventoryEndpoint(0)),icon);
    }
    SerialItemInputDraft inputs(){return popup==null?null:popup.draft;}

    void editCollection(SerialRoute.Node root){
        if(input||catalyst||root.collection==null){throw new IllegalArgumentException("共用收货只能绑定输出位置");}
        initialCollection=collection=root;selectedTank=null;selectedSlots.clear();
        if(read!=null){
            for(Endpoint prior:root.collection.itemSlots){
                if(prior.slot<read.inventorySize()&&prior.sameInventorySlot(read.inventoryEndpoint(prior.slot))){selectedSlots.add(prior.slot);}
            }
        }
    }
    SerialRoute.Node collection(){return collection;}
    SerialRoute.Node initialCollection(){return initialCollection;}
    List<Endpoint> addedCollectionSlots(){
        List<Endpoint> added=new java.util.ArrayList<>();
        for(Endpoint slot:collection.collection.itemSlots){
            if(!initialCollection.collection.itemSlots.contains(slot)){added.add(slot);}
        }
        return added;
    }
    boolean verifiedCollection(NativeConfigurationWindow.Ticket ticket){
        if(collection==null||ticket==null||ticket.state!=NativeConfigurationWindow.State.OPEN){return false;}
        if(read==null){return ticket.kind==ConfigurationRead.Kind.FLUID&&(selectedTank==null||window.isPhysicalTank(selectedTank));}
        for(Endpoint added:addedCollectionSlots()){
            if(!eligible(ticket,added.slot,added.side,false)
                    ||!added.sameInventorySlot(SerialRouteGraph.itemSlot(read,added.slot,added.side))){return false;}
            boolean present=false;
            for(NativeContainerConfigurationClient.Slot slot:window.slots()){
                if(!slot.player&&slot.physical==added.slot){present=true;break;}
            }
            if(!present){return false;}
        }
        return true;
    }
    SerialRoute.Node confirmedCollection(NativeConfigurationWindow.Ticket ticket){
        if(collection==null||ticket==null||ticket.state!=NativeConfigurationWindow.State.CLOSED||!ticket.error.isEmpty()){
            throw new IllegalArgumentException("共用收货窗口关闭未确认");
        }
        if(read!=null||selectedTank==null){return collection;}
        // 关闭后服务端才给出实际可用的面。不能把控件下标或点选面当作流体授权。
        Address port=ticket.confirmedFluid;
        ConfigurationRead.Request request=ticket.request;
        if(ticket.kind!=ConfigurationRead.Kind.FLUID||port==null||!port.worldKey.equals(request.worldKey)
                ||port.dimension!=request.dimension||port.x!=request.x||port.y!=request.y||port.z!=request.z){
            throw new IllegalArgumentException("共用收货流体端口未确认");
        }
        // 原生输出液格只有一个已认证的实体罐。自动选面变化不应把同一罐变成第二份授权。
        int index=nativePortIndex(request);
        if(index==-2){throw new IllegalArgumentException("同一方块有多个旧端口，请在编辑页逐项移除");}
        if(index>=0){return SerialCollectionEditor.removePosition(collection,true,index);}
        return SerialCollectionEditor.togglePosition(collection,null,port);
    }
    private int nativePortIndex(ConfigurationRead.Request request){
        int index=-1;
        for(int i=0;i<collection.collection.fluidPorts.size();i++){
            Address at=collection.collection.fluidPorts.get(i);
            if(at.dimension==request.dimension&&at.x==request.x&&at.y==request.y&&at.z==request.z&&at.worldKey.equals(request.worldKey)){
                if(index>=0){return -2;}
                index=i;
            }
        }
        return index;
    }

    int mouse(int x,int y,int button,boolean down,int wheel,NativeConfigurationWindow.Ticket ticket)throws ReflectiveOperationException {
        if(popup==null){return NONE;}
        int width=ui.width(window.screen()),height=ui.height(window.screen());
        if(popup.mouse(width,height,x,y,button,down,wheel)||!down||button!=0&&button!=1){return NONE;}
        Layout bar=layout(width,height,window.left(),window.top(),window.slots());
        if(!bar.available){return NONE;}
        int action=bar.action(x,y);
        if(action==CANCEL){return button==0?CANCEL:NONE;}
        if(action==DONE){
            if(button!=0){return NONE;}
            if(selection(ticket)!=null){return DONE;}
            selectionNotice=popup.first()==null?"请先绑定物品":"槽位已变化，请重新绑定";
            return NONE;
        }
        Object nativeSlot=window.machineSlotAt(x,y);
        if(nativeSlot==null){return NONE;}
        if(button==1){
            NativeContainerConfigurationClient.Slot slot=find(nativeSlot);
            if(slot!=null&&!slot.player&&slot.physical>=0){popup.draft.unbind(slot.physical);selectionNotice="";}
            return NONE;
        }
        return bindSlot(nativeSlot,ticket);
    }
    int selectedCatalyst(){return chosenCatalyst;}

    Endpoint doubleChest(){
        Endpoint first=read==null||read.inventorySize()==0?null:read.inventoryEndpoint(0);
        return first!=null&&first.doubleChestAxis!=0?first:null;
    }

    int bindHovered(NativeConfigurationWindow.Ticket ticket)throws ReflectiveOperationException {
        if(read==null&&!catalyst){
            return bindTank(window.hoveredTank());
        }
        return bindSlot(window.hoveredSlot(),ticket);
    }
    Object selectedTank(){return selectedTank;}
    int bindTank(Object tank){
        if(read!=null||catalyst||!window.isPhysicalTank(tank)){
            selectionNotice="请指向当前方向的实体液格，过滤和显示图标不能绑定";return NONE;
        }
        if(collection!=null){
            selectedTank=selectedTank==tank?null:tank;selectionNotice="";return NONE;
        }
        selectedTank=tank;selectionNotice="";return DONE;
    }
    int bindSlot(Object nativeSlot,NativeConfigurationWindow.Ticket ticket){
        if(popup!=null&&popup.target!=null){return NONE;}
        NativeContainerConfigurationClient.Slot slot=find(nativeSlot);
        if(catalyst){
            chosenCatalyst=slot!=null&&!slot.player&&ticket!=null&&ticket.state==NativeConfigurationWindow.State.OPEN
                    &&ticket.catalystInputs.contains(slot.physical)?slot.physical:-1;
            if(chosenCatalyst<0){selectionNotice="请指向机器的实体输入槽";return NONE;}
            selectionNotice="";
            return DONE;
        }
        if(read==null){return NONE;}
        if(slot==null){selectionNotice="请指向机器的真实物品槽";return NONE;}
        if(slot.player||slot.physical<0){selectionNotice=slot.player?"玩家背包槽不能绑定":"显示或过滤槽不能绑定";return NONE;}
        Endpoint candidate=endpoint(read,ticket,slot.physical,input);
        if(candidate==null){selectionNotice="该槽不允许当前方向访问";return NONE;}
        if(popup!=null){popup.slot(candidate,0);selectionNotice="";return NONE;}
        if(collection!=null){
            try{
                collection=SerialCollectionEditor.togglePosition(collection,candidate,null);
                if(SerialCollectionEditor.containsPosition(collection,candidate,null)){selectedSlots.add(slot.physical);}
                else{selectedSlots.remove(slot.physical);}
                selectionNotice="";
            }catch(IllegalArgumentException invalid){selectionNotice=invalid.getMessage();}
            return NONE;
        }
        chosen=candidate;selectionNotice="";return DONE;
    }
    private NativeContainerConfigurationClient.Slot find(Object raw){
        if(raw==null){return null;}
        for(NativeContainerConfigurationClient.Slot slot:window.slots()){if(slot.nativeSlot==raw){return slot;}}
        return null;
    }
    private Object describedSlot;
    private String contents="";
    private long describedAt;
    private String present(NativeContainerConfigurationClient.Slot slot)throws ReflectiveOperationException {
        long now=System.nanoTime();
        if(describedSlot==slot.nativeSlot&&now-describedAt<200000000L){return contents;}
        Object raw=ConfigurationClient.NativeUi.method(slot.nativeSlot.getClass(),new Class<?>[0],"getStack","func_75211_c").invoke(slot.nativeSlot);
        String value="空";
        if(raw!=null){
            Object copy=ConfigurationClient.NativeUi.method(raw.getClass(),new Class<?>[0],"copy","func_77946_l").invoke(raw);
            value=String.valueOf(ConfigurationClient.NativeUi.method(copy.getClass(),new Class<?>[0],"getDisplayName","func_82833_r").invoke(copy))
                    +" ×"+ConfigurationClient.NativeUi.field(copy.getClass(),"stackSize","field_77994_a").getInt(copy);
        }
        describedSlot=slot.nativeSlot;describedAt=now;contents=value;return value;
    }
    Endpoint selection(NativeConfigurationWindow.Ticket ticket){
        if(popup!=null){
            if(popup.target!=null){return null;}
            for(org.betterautosteve.task.SerialRoute.Node node:popup.draft.nodes()){
                Endpoint endpoint=node.item;
                if(!eligible(ticket,endpoint.slot,endpoint.side,true)
                        ||!endpoint.sameInventorySlot(SerialRouteGraph.itemSlot(read,endpoint.slot,endpoint.side))){return null;}
                boolean visible=false;
                for(NativeContainerConfigurationClient.Slot slot:window.slots()){
                    if(!slot.player&&slot.physical==endpoint.slot){visible=true;break;}
                }
                if(!visible){return null;}
            }
            return popup.first();
        }
        if(chosen==null||!eligible(ticket,chosen.slot,chosen.side,input)){return null;}
        for(NativeContainerConfigurationClient.Slot slot:window.slots()){
            if(!slot.player&&slot.physical==chosen.slot){return chosen;}
        }
        return null;
    }

    static boolean fluidSelected(int prior,boolean toggled){
        return prior!=-2&&((prior>=0)!=toggled);
    }

    void draw(int mouseX,int mouseY,NativeConfigurationWindow.Ticket ticket,boolean remote)throws ReflectiveOperationException {
        if(popup!=null){
            if(inputPanel==null){inputPanel=new ConfigurationGraphPanel(ui);}
            inputPanel.drawNativeInputs(window,popup,selectionNotice,mouseX,mouseY);
            return;
        }
        NativeContainerConfigurationClient.Slot slot=read==null&&!catalyst?null:find(window.hoveredSlot());
        int width=ui.width(window.screen()),height=ui.height(window.screen());
        String key=ui.keyName(ui.selectSlot);
        boolean itemSlot=read!=null||catalyst;
        String target=itemSlot?"槽位":"当前方向的实体液格";
        String help=ui.code(ui.selectSlot)==0?"左键绑定"+target:"左键或悬停按 "+key+" 绑定"+target;
        String title=contextTitle.isEmpty()?(input?"物品输入":"物品输出"):contextTitle;
        java.awt.Rectangle fluidHighlight=null;
        if(collection!=null){
            help="左键多选，再点取消 · Esc 返回世界继续选择";
            if(read==null){
                int prior=nativePortIndex(ticket.request);
                boolean selected=fluidSelected(prior,selectedTank!=null);
                title+=prior==-2?" · 多个旧端口，请在编辑页移除":selected?" · 已选":" · 未选";
                if(remote&&selected){fluidHighlight=fluidHighlight();}
            }else{title+=" · 本机已选 "+selectedSlots.size()+" 个";}
        }
        String detail=!selectionNotice.isEmpty()?selectionNotice:slot==null?help:slot.player?"玩家背包槽不能绑定":
                slot.physical<0?"显示或过滤槽不能绑定":"槽 "+slot.physical+" 格内现有："+present(slot)+" · "+help;
        if(read==null&&!catalyst){
            Object tank=window.hoveredTank();
            if(tank!=null&&selectionNotice.isEmpty()){
                long now=System.nanoTime();
                if(describedSlot!=tank||now-describedAt>=200000000L){
                    contents=NativeFluidSlot.present(tank);describedSlot=tank;describedAt=now;
                }
                detail="格内现有："+contents+" · "+help;
            }
        }
        int y=window.top()>=26?1:Math.max(0,height-25);
        ui.push.invoke(null,0x46101);
        try{
            if(fluidHighlight!=null&&new java.awt.Rectangle(width,height).contains(fluidHighlight)){
                int left=fluidHighlight.x,top=fluidHighlight.y;
                ui.rectangle.invoke(null,left,top,left+fluidHighlight.width,top+fluidHighlight.height,0x994BBF67);
            }
            if(!selectedSlots.isEmpty()){
                for(NativeContainerConfigurationClient.Slot visible:window.slots()){
                    if(visible.player||!selectedSlots.contains(visible.physical)){continue;}
                    int left=window.left()+visible.x,top=window.top()+visible.y;
                    ui.rectangle.invoke(null,left,top,left+16,top+16,0x994BBF67);
                }
            }
            int w=Math.min(width-4,MAX_BAR_WIDTH),x=(width-w)/2;
            MonitorStyle.bevel(ui.rectangle,x,y,w,24,MonitorStyle.PANEL,false);
            ui.text(title,x+4,y+2,w-8,MonitorStyle.INK);
            MonitorStyle.bevel(ui.rectangle,x+2,y+11,w-4,12,MonitorStyle.DARK,true);
            ui.text(detail,x+5,y+13,w-10);
        }finally{ui.pop.invoke(null);}
    }

    private java.awt.Rectangle fluidHighlight(){
        if(fluidHighlightFailed){return null;}
        try{return window.fluidSelectionBounds();}
        catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            // 标记绘制失效时保留原有文字反馈、选择和保存。
            fluidHighlightFailed=true;
            org.apache.logging.log4j.LogManager.getLogger(SerialNativeSlotPicker.class).warn("无法绘制已选流体槽",error);
            return null;
        }
    }

    static final class Layout {
        final ConfigurationGraphLayout.Rect confirm,cancel,title;
        final boolean available;
        Layout(int width,int y,boolean available){
            this.available=available;
            int w=Math.min(width-8,MAX_BAR_WIDTH),x=(width-w)/2;
            cancel=new ConfigurationGraphLayout.Rect(x,y,76,20);
            confirm=new ConfigurationGraphLayout.Rect(x+w-84,y,84,20);
            title=new ConfigurationGraphLayout.Rect(x+80,y+6,Math.max(0,w-168),10);
        }
        int action(double x,double y){
            if(!available){return NONE;}
            return cancel.contains(x,y)?CANCEL:confirm.contains(x,y)?DONE:NONE;
        }
    }
    static Layout layout(int width,int height,int left,int top,List<NativeContainerConfigurationClient.Slot> slots){
        if(width<172||height<28){return new Layout(width,4,false);}
        // 优先底栏；整行避开所有真实槽，按钮与文字都不会挡住取样目标。
        int w=Math.min(width-8,MAX_BAR_WIDTH);
        for(int y=height-24;y>=4;y--){
            ConfigurationGraphLayout.Rect row=new ConfigurationGraphLayout.Rect((width-w)/2,y,w,20);
            boolean clear=true;
            for(NativeContainerConfigurationClient.Slot slot:slots){
                if(row.overlaps(new ConfigurationGraphLayout.Rect(left+slot.x-1,top+slot.y-1,18,18))){clear=false;break;}
            }
            if(clear){return new Layout(width,y,true);}
        }
        return new Layout(width,4,false);
    }

    static NativeContainerConfigurationClient.Slot hit(List<NativeContainerConfigurationClient.Slot> slots,int x,int y){
        for(NativeContainerConfigurationClient.Slot slot:slots){
            if(!slot.player&&slot.physical>=0&&x>=slot.x&&x<slot.x+16&&y>=slot.y&&y<slot.y+16){return slot;}
        }
        return null;
    }

    static Endpoint endpoint(ConfigurationRead.Result read,NativeConfigurationWindow.Ticket ticket,int slot,boolean input){
        int preferred=read.request.side;
        if(eligible(ticket,slot,preferred,input)){
            Endpoint selected=SerialRouteGraph.itemSlot(read,slot,preferred);if(selected!=null){return selected;}
        }
        for(int side:read.inventorySides.keySet()){
            if(!eligible(ticket,slot,side,input)){continue;}
            Endpoint selected=SerialRouteGraph.itemSlot(read,slot,side);if(selected!=null){return selected;}
        }
        return null;
    }

    private static boolean eligible(NativeConfigurationWindow.Ticket ticket,int slot,int side,boolean input){
        if(ticket==null||ticket.state!=NativeConfigurationWindow.State.OPEN||slot<0||slot>=ticket.machineSlotCount){return false;}
        if(ticket.kind==ConfigurationRead.Kind.INVENTORY){
            List<Integer> available=ticket.accessibleSides.get(side);return available!=null&&available.contains(slot);
        }
        if(ticket.kind==ConfigurationRead.Kind.FURNACE){return slot==(input?0:2);}
        return ticket.kind==ConfigurationRead.Kind.CHEST;
    }
}
