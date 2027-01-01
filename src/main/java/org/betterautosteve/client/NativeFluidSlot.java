package org.betterautosteve.client;

import java.awt.Rectangle;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.Map;
import java.util.function.Function;

/** 通过原生同步控件持有的液罐对象辨认液格，不使用图标、液名或 tankInfo 数组下标。 */
final class NativeFluidSlot {
    private static final String MUI1="com.gtnewhorizons.modularui.";
    private static final String MUI2="com.cleanroommc.modularui.";
    private static final String GT="gregtech.api.metatileentity.implementations.";
    static final Object UNBINDABLE=new Object();
    private NativeFluidSlot(){ }

    static Object target(Object tile,boolean input)throws ReflectiveOperationException {
        if(tile==null||!"gregtech.api.metatileentity.BaseMetaTileEntity".equals(tile.getClass().getName())){return null;}
        Object meta=get(tile,"getMetaTileEntity");
        if(meta==null||get(meta,"getBaseMetaTileEntity")!=tile){return null;}
        String type=meta.getClass().getName();
        if((GT+"MTEBasicMachineWithRecipe").equals(type)){
            if(!Boolean.TRUE.equals(NativeContainerConfigurationClient.field(meta,input?"hasInputFluidSlot":"hasOutputFluidSlot"))){return null;}
            return get(meta,input?"getFluidTank":"getFluidOutputTank");
        }
        boolean hatch=input?(GT+"MTEHatchInput").equals(type):org.betterautosteve.inventory.GenericFluidPort.nativeOutputHatch(meta.getClass());
        return hatch?get(meta,"getFluidTank"):null;
    }

    /** 服务端对当前打开的容器以及客户端对当前所指控件分别核对同一方向的实体液罐。 */
    static Object owner(Object container,Object tile,boolean input)throws ReflectiveOperationException {
        Object target=target(tile,input);
        if(target==null||container==null){return null;}
        Map<?,?> handlers;
        boolean modern=is(container,MUI2+"screen.ModularContainer");
        if(modern){
            Object panel=get(get(container,"getSyncManager"),"getMainPSM");
            handlers=(Map<?,?>)NativeContainerConfigurationClient.field(panel,"syncHandlers");
        }else if(is(container,MUI1+"common.internal.wrapper.ModularUIContainer")){
            handlers=(Map<?,?>)NativeContainerConfigurationClient.field(get(get(container,"getContext"),"getMainWindow"),"syncedWidgets");
        }else{return null;}
        if(handlers==null||handlers.size()>4096){return null;}
        for(Object value:handlers.values()){
            Object tank=modern?modernHandler(value):oldWidget(value);
            if(tank==target){return tank;}
        }
        return null;
    }

    static Object hovered(Object gui)throws ReflectiveOperationException {
        if(is(gui,MUI2+"screen.GuiContainerWrapper")){
            Object panel=get(get(get(gui,"getScreen"),"getPanelManager"),"getTopMostPanel");
            return panel==null?null:modernWidget(get(panel,"getTopHovering"));
        }
        if(!is(gui,MUI1+"common.internal.wrapper.ModularGui")){return null;}
        return oldWidget(get(get(get(gui,"getContext"),"getCursor"),"getHovered"));
    }

    private static Object modernWidget(Object widget)throws ReflectiveOperationException{
        return is(widget,MUI2+"widgets.slot.FluidSlot")?modernHandler(get(widget,"getSyncHandler")):null;
    }

    /** Pre 早于本帧悬停更新。按本次事件坐标和原生遮挡顺序重新命中，不移动原生光标。 */
    static Object at(Object gui,int x,int y)throws ReflectiveOperationException {
        if(is(gui,MUI2+"screen.GuiContainerWrapper")){
            Object screen=get(gui,"getScreen"),manager=get(screen,"getPanelManager");
            Object top=get(manager,"getTopMostPanel");
            boolean cached=false;
            for(Object panel:(Iterable<?>)get(manager,"getOpenPanels")){
                if(Boolean.TRUE.equals(get(panel,"isEnabled"))){
                    Object hit=modernAt(screen,panel,x,y);
                    if(hit!=null){return panel==top?hit:UNBINDABLE;}
                }
                // 原生按键派发读取整份上帧列表，允许穿透控件。缓存只用来吞键，不可作为选槽证据。
                for(Object located:(Iterable<?>)get(panel,"getHovering")){
                    cached|=is(get(located,"getElement"),MUI2+"widgets.slot.FluidSlot");
                }
                if(Boolean.TRUE.equals(get(panel,"disablePanelsBelow"))){break;}
            }
            return cached?UNBINDABLE:null;
        }
        return is(gui,MUI1+"common.internal.wrapper.ModularGui")?oldAt(gui,x,y):null;
    }

    static Object atMainPanel(Object gui,NativeConfigurationKeyboardPanel keyboard,int x,int y)throws ReflectiveOperationException {
        Object main=keyboard.uncoveredMain(gui);
        return main!=null&&Boolean.TRUE.equals(get(main,"isEnabled"))?modernAt(get(gui,"getScreen"),main,x,y):UNBINDABLE;
    }

    private static Object modernAt(Object screen,Object panel,int x,int y)throws ReflectiveOperationException {
        ClassLoader loader=screen.getClass().getClassLoader();
        Class<?> viewport=loader.loadClass(MUI2+"api.layout.IViewport"),stackType=loader.loadClass(MUI2+"api.layout.IViewportStack");
        Class<?> listType=loader.loadClass(MUI2+"utils.ObjectList"),hitsType=loader.loadClass(MUI2+"utils.HoveredWidgetList");
        Object stack=loader.loadClass(MUI2+"screen.viewport.GuiViewportStack").getConstructor().newInstance();
        Object list=listType.getMethod("create").invoke(null);
        Object hits=hitsType.getConstructor(listType).newInstance(list);
        Method push=stack.getClass().getMethod("pushViewport",viewport,loader.loadClass(MUI2+"widget.sizer.Area"));
        Method pop=stack.getClass().getMethod("popViewport",viewport);
        push.invoke(stack,null,get(screen,"getScreenArea"));
        push.invoke(stack,panel,get(panel,"getArea"));
        try{
            panel.getClass().getMethod("transform",stackType).invoke(panel,stack);
            panel.getClass().getMethod("getSelfAt",stackType,hitsType,int.class,int.class).invoke(panel,stack,hits,x,y);
            panel.getClass().getMethod("transformChildren",stackType).invoke(panel,stack);
            panel.getClass().getMethod("getWidgetsAt",stackType,hitsType,int.class,int.class).invoke(panel,stack,hits,x,y);
            boolean covered=false;
            for(Object located:(Iterable<?>)list){
                Object widget=get(located,"getElement");
                if(widget==null||!Boolean.TRUE.equals(get(widget,"isValid"))){continue;}
                if(is(widget,MUI2+"widgets.slot.FluidSlot")){
                    if(covered||!Boolean.TRUE.equals(get(widget,"canHover"))){return UNBINDABLE;}
                    Object tank=modernHandler(get(widget,"getSyncHandler"));
                    return tank==null?UNBINDABLE:tank;
                }
                covered=true;
            }
            return null;
        }finally{pop.invoke(stack,panel);pop.invoke(stack,new Object[]{null});}
    }

    private static Object oldAt(Object gui,int x,int y)throws ReflectiveOperationException{
        ClassLoader loader=gui.getClass().getClassLoader();
        Class<?> parent=loader.loadClass(MUI1+"api.widget.IWidgetParent"),pos=loader.loadClass(MUI1+"api.math.Pos2d");
        Object point=pos.getConstructor(int.class,int.class).newInstance(x,y);
        Method under=loader.loadClass(MUI1+"api.widget.Widget").getMethod("isUnderMouse",pos);
        Method walk=parent.getMethod("forEachByLayer",parent,Function.class);
        Object context=get(gui,"getContext");
        boolean covered=false;
        for(Object window:(Iterable<?>)get(context,"getOpenWindows")){
            if(!Boolean.TRUE.equals(get(window,"isEnabled"))){continue;}
            Object[] top={null};
            int[] layer={Integer.MIN_VALUE};
            boolean[] fluid={false};
            Function<Object,Boolean> visit=widget->{
                try{
                    int current=((Number)get(widget,"getLayer")).intValue();
                    if(Boolean.TRUE.equals(get(widget,"isEnabled"))&&Boolean.TRUE.equals(under.invoke(widget,point))){
                        fluid[0]|=is(widget,MUI1+"common.widget.FluidSlotWidget");
                        if(top[0]==null||current>layer[0]){
                            top[0]=widget;layer[0]=current;
                        }
                    }
                    return false;
                }catch(ReflectiveOperationException error){throw new IllegalStateException("旧版液格坐标无法核对",error);}
            };
            walk.invoke(null,window,visit);
            if(fluid[0]){
                if(covered||!is(top[0],MUI1+"common.widget.FluidSlotWidget")||!Boolean.TRUE.equals(get(top[0],"canHover"))){return UNBINDABLE;}
                Object tank=oldWidget(top[0]);return tank==null?UNBINDABLE:tank;
            }
            covered|=top[0]!=null;
        }
        for(Object widget:(Iterable<?>)get(get(context,"getCursor"),"getAllHovered")){
            if(is(widget,MUI1+"common.widget.FluidSlotWidget")){return UNBINDABLE;}
        }
        return null;
    }

    /** 只取当前主面板中唯一的真实液格几何，不从光标、同步编号或相邻图标推算。 */
    static Rectangle selectionBounds(Object gui,NativeConfigurationKeyboardPanel keyboard,Object tank)
            throws ReflectiveOperationException {
        if(tank==null){return null;}
        boolean modern=is(gui,MUI2+"screen.GuiContainerWrapper");
        Object main;
        if(modern){
            if(keyboard!=null){main=keyboard.uncoveredMain(gui);}
            else{
                Object manager=get(get(gui,"getScreen"),"getPanelManager");
                main=soleMain(get(manager,"getOpenPanels"),get(manager,"getMainPanel"));
            }
            // 面板自身可能仍在缩放，等布局稳定后再画屏幕坐标的标记。
            if(main==null||((Number)get(main,"getScale")).floatValue()!=1F){return null;}
        }else if(is(gui,MUI1+"common.internal.wrapper.ModularGui")){
            Object context=get(gui,"getContext");
            main=soleMain(get(context,"getOpenWindows"),get(context,"getMainWindow"));
        }else{return null;}
        if(main==null||!Boolean.TRUE.equals(get(main,"isEnabled"))){return null;}
        ArrayDeque<Object> children=new ArrayDeque<>();
        children.add(main);
        Rectangle bounds=null;
        int visited=1;
        while(!children.isEmpty()){
            Object widget=children.removeFirst();
            if(widget!=main){
                if(!Boolean.TRUE.equals(get(widget,"isEnabled"))||modern&&!Boolean.TRUE.equals(get(widget,"isValid"))){continue;}
                if((modern?modernWidget(widget):oldWidget(widget))==tank){
                    if(bounds!=null){return null;}
                    Object rect=get(widget,modern?"getArea":"getRenderAbsoluteRectangle");
                    if(!(rect instanceof Rectangle)||((Rectangle)rect).isEmpty()){return null;}
                    bounds=new Rectangle((Rectangle)rect);
                }
            }
            if(modern||is(widget,MUI1+"api.widget.IWidgetParent")){
                for(Object child:(Iterable<?>)get(widget,"getChildren")){
                    if(++visited>4096){return null;}
                    if(child!=null){children.addLast(child);}
                }
            }
        }
        return bounds;
    }

    private static Object soleMain(Object layers,Object main){
        if(main==null||!(layers instanceof Iterable<?>)){return null;}
        Iterator<?> open=((Iterable<?>)layers).iterator();
        return open.hasNext()&&open.next()==main&&!open.hasNext()?main:null;
    }

    static String present(Object tank)throws ReflectiveOperationException {
        Object fluid=get(tank,"getFluid");
        if(fluid==null){return "空";}
        Object copy=get(fluid,"copy");
        return get(copy,"getLocalizedName")+" "+NativeContainerConfigurationClient.number(copy,"amount")+" mB";
    }
    private static Object modernHandler(Object handler)throws ReflectiveOperationException {
        if(!is(handler,MUI2+"value.sync.FluidSlotSyncHandler")||Boolean.TRUE.equals(get(handler,"isPhantom"))){return null;}
        return get(handler,"getFluidTank");
    }
    private static Object oldWidget(Object value)throws ReflectiveOperationException {
        if(!is(value,MUI1+"common.widget.FluidSlotWidget")||Boolean.TRUE.equals(get(value,"isPhantom"))){return null;}
        Object handler=NativeContainerConfigurationClient.field(value,"handler");
        if(!is(handler,MUI1+"api.fluids.FluidTanksHandler")){return null;}
        int index=NativeContainerConfigurationClient.number(value,"tank");
        if(index<0||index>=((Number)get(handler,"getTanks")).intValue()){return null;}
        Object delegate=handler.getClass().getMethod("getFluidTank",int.class).invoke(handler,index);
        return is(delegate,MUI1+"api.fluids.FluidTankLongDelegate")?NativeContainerConfigurationClient.field(delegate,"tank"):null;
    }
    private static boolean is(Object value,String type)throws ClassNotFoundException {
        if(value==null){return false;}
        try{return Class.forName(type,false,value.getClass().getClassLoader()).isInstance(value);}
        catch(ClassNotFoundException absent){return false;}
    }
    private static Object get(Object value,String name)throws ReflectiveOperationException {
        Method method=value.getClass().getMethod(name);return method.invoke(value);
    }
}
