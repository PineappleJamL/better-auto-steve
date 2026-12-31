package org.betterautosteve.client;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.betterautosteve.client.RemoteWindow.Cell;
import org.betterautosteve.client.RemoteWindow.Frame;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.task.WorkbenchTransaction;

/** 仅对当前窗口中可识别的原生控件操作。禁止通过客户端 TileEntity 写入液体或电路。 */
final class RemoteGt {
    private static final String MUI="com.cleanroommc.modularui.";
    private static final String OLD="com.gtnewhorizons.modularui.";
    private static final String CIRCUIT="gregtech.common.modularui2.widget.GhostCircuitSlotWidget";
    private RemoteGt(){ }

    private static boolean instance(Object object,String name){
        if(object==null){return false;}
        for(Class<?> type=object.getClass();type!=null;type=type.getSuperclass()){
            if(name.equals(type.getName())){return true;}
        }
        return false;
    }
    /** GT 5.09.54.275 右键会检查实际命中面的封面。只读许可，绝不试调用封面的右键动作。 */
    static int openingFaces(Object tile)throws ReflectiveOperationException {
        java.util.function.IntPredicate allowed=clickableFaces(tile);
        if(allowed==null){return 63;}
        int faces=0;
        for(int side=0;side<6;side++){if(allowed.test(side)){faces|=1<<side;}}
        if(faces==0){throw new IllegalStateException("机器封面均不允许开窗");}
        return faces;
    }
    static java.util.function.IntPredicate clickableFaces(Object tile)throws ReflectiveOperationException {
        if(!instance(tile,"gregtech.api.metatileentity.BaseMetaTileEntity")){return null;}
        Class<?> direction=Class.forName("net.minecraftforge.common.util.ForgeDirection");
        Object[] sides=direction.getEnumConstants();
        java.lang.reflect.Method cover=tile.getClass().getMethod("getCoverAtSide",direction);
        java.lang.reflect.Method clickable=cover.getReturnType().getMethod("isGUIClickable");
        return side->{
            try{return Boolean.TRUE.equals(clickable.invoke(cover.invoke(tile,sides[side])));}
            catch(ReflectiveOperationException failure){throw new IllegalStateException("无法核对机器封面开窗许可",failure);}
        };
    }
    private static Object get(Object obj,String method)throws ReflectiveOperationException {
        return obj.getClass().getMethod(method).invoke(obj);
    }
    private static List<Object> widgets(Frame frame,String name)throws Exception {
        List<Object> result=new ArrayList<>();
        if(!instance(frame.screen,MUI+"screen.GuiContainerWrapper")){return result;}
        Object manager=get(get(frame.screen,"getScreen"),"getPanelManager");
        Object main=get(manager,"getMainPanel");
        if(main==null||main!=get(manager,"getTopMostPanel")){return result;}
        ArrayDeque<Object> queue=new ArrayDeque<>();
        queue.add(main);
        int visited=0;
        while(!queue.isEmpty()){
            Object widget=queue.removeFirst();
            if(!Boolean.TRUE.equals(get(widget,"isEnabled"))||!Boolean.TRUE.equals(get(widget,"isValid"))){continue;}
            if(instance(widget,name)){result.add(widget);}
            for(Object child:(Iterable<?>)get(widget,"getChildren")){
                if(++visited>4096){throw new IllegalStateException("原生窗口控件数量超限");}
                queue.add(child);
            }
        }
        return result;
    }

    static Object circuitWidget(Frame frame)throws Exception {
        List<Object> list=widgets(frame,CIRCUIT);
        if(list.size()!=1){return null;}
        Object widget=list.get(0),sync=get(widget,"getSyncHandler");
        if(get(sync,"getIndexSync")==null||frame.tile==null
                ||get(NativeContainerConfigurationClient.field(sync,"mte"),"getBaseMetaTileEntity")!=frame.tile){return null;}
        return widget;
    }
    static Integer circuit(Frame frame)throws Exception {
        Object widget=circuitWidget(frame);
        if(widget==null){return null;}
        int number=(Integer)get(get(get(widget,"getSyncHandler"),"getGhostCircuitHandler"),"getCircuitConfig");
        return number==-1||number>=1&&number<=24?number:null;
    }
    static int nextCircuit(int current,int button){
        int index=current==-1?0:current;
        int next=(index+(button==0?1:24))%25;
        return next==0?-1:next;
    }
    static int direction(int current,int target){
        return (target-(current==-1?0:current)+25)%25<=12?0:1;
    }
    static void press(Object widget,int button)throws Exception {
        if(widget==null){throw new IllegalStateException("原生控件已关闭");}
        Class<?> interactable=Class.forName(MUI+"api.widget.Interactable",false,widget.getClass().getClassLoader());
        if(Boolean.TRUE.equals(interactable.getMethod("hasShiftDown").invoke(null))){
            throw new IllegalStateException("按住 Shift 会改变原生控件行为，已暂停");
        }
        widget.getClass().getMethod("onMousePressed",int.class).invoke(widget,button);
    }

    static final class Liquid {
        final Object widget,owner,sample;
        final boolean modern,allowed;
        final int capacity;
        Liquid(Object widget,Object owner,boolean modern,boolean input)throws Exception {
            this.widget=widget;this.owner=owner;this.modern=modern;
            Object handler=modern?get(widget,"getSyncHandler"):widget;
            allowed=Boolean.TRUE.equals(get(handler,input?"canFillSlot":"canDrainSlot"));
            Object fluid=get(owner,"getFluid");
            sample=fluid==null?null:get(fluid,"copy");
            capacity=(Integer)get(owner,"getCapacity");
        }
        GenericFluidPort.Observation snapshot(GenericFluidPort.Address address,String identity,boolean input)throws Exception {
            return GenericFluidPort.synchronizedTank(address,sample,capacity,identity,input,allowed);
        }
    }
    static Liquid liquid(Frame frame,boolean input)throws Exception {
        Object target=NativeFluidSlot.owner(frame.container,frame.tile,input);
        boolean modern=instance(frame.screen,MUI+"screen.GuiContainerWrapper");
        Iterable<?> candidates;
        if(modern){candidates=widgets(frame,MUI+"widgets.slot.FluidSlot");}
        else if(instance(frame.screen,OLD+"common.internal.wrapper.ModularGui")){
            Object main=get(get(frame.container,"getContext"),"getMainWindow");
            Map<?,?> synced=(Map<?,?>)NativeContainerConfigurationClient.field(main,"syncedWidgets");
            if(synced.size()>4096){return null;}
            candidates=synced.values();
        }else{return null;}
        // 只有一个可辨认的通用液格时才允许按窗口绑定。机器绝不回退到相反方向的罐。
        if(target==null&&(NativeFluidSlot.target(frame.tile,input)!=null||NativeFluidSlot.target(frame.tile,!input)!=null)){return null;}
        Liquid found=null;
        for(Object widget:candidates){
            Object tank;
            if(modern){
                Object handler=get(widget,"getSyncHandler");
                if(Boolean.TRUE.equals(get(handler,"isPhantom"))){continue;}
                tank=get(handler,"getFluidTank");
            }else{
                if(!instance(widget,OLD+"common.widget.FluidSlotWidget")||Boolean.TRUE.equals(get(widget,"isPhantom"))){continue;}
                Object handler=NativeContainerConfigurationClient.field(widget,"handler");
                if(!instance(handler,OLD+"api.fluids.FluidTanksHandler")){continue;}
                int index=NativeContainerConfigurationClient.number(widget,"tank");
                Object delegate=handler.getClass().getMethod("getFluidTank",int.class).invoke(handler,index);
                if(!instance(delegate,OLD+"api.fluids.FluidTankLongDelegate")){continue;}
                tank=NativeContainerConfigurationClient.field(delegate,"tank");
            }
            if(tank==null||target!=null&&tank!=target){continue;}
            if(found!=null){return null;}
            found=new Liquid(widget,tank,modern,input);
        }
        return found;
    }
    static Object tank(Frame frame,Object tile,boolean input)throws Exception {
        if(tile==null||tile!=frame.tile){return null;}
        Liquid liquid=liquid(frame,input);
        return liquid==null?null:liquid.owner;
    }
    static GenericFluidPort.Observation observation(Frame frame,GenericFluidPort.Address address,String identity,
            boolean input)throws Exception {
        if(address.x!=frame.x||address.y!=frame.y||address.z!=frame.z){throw new IllegalStateException("原生液格位置已变化");}
        Liquid liquid=liquid(frame,input);
        if(liquid==null){throw new IllegalStateException("无法确认原生窗口中对应方向的唯一同步液格");}
        return liquid.snapshot(address,identity,input);
    }

    /** 0 至 8 恰好是九宫格，9 为派生结果。相邻箱子和快捷背包不在此集合内。 */
    static Cell[] grid(Frame frame)throws Exception {
        Object matrix;
        try{matrix=NativeContainerConfigurationClient.field(frame.container,"craftMatrix","field_75162_e");}
        catch(NoSuchFieldException absent){return null;}
        if(matrix==null){return null;}
        Cell[] result=new Cell[10];
        for(Cell cell:frame.cells){
            if(cell.player){continue;}
            int index;
            if(cell.inventory==matrix){
                index=cell.index;
                if(index<0||index>=9||cell.phantom){return null;}
            }else if(WorkbenchTransaction.nativeResultSlot(cell.slot.getClass().getName())){index=9;}
            else{continue;}
            if(!cell.enabled||result[index]!=null){return null;}
            result[index]=cell;
        }
        for(Cell cell:result){if(cell==null){return null;}}
        return result;
    }
    static boolean workbench(Frame frame)throws Exception {return grid(frame)!=null;}
}
