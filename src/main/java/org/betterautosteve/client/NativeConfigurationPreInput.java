package org.betterautosteve.client;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.IEventListener;
import cpw.mods.fml.common.eventhandler.ListenerList;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** 只在独占GT配置租约内拦截MUI2的全局前置输入。 */
public final class NativeConfigurationPreInput implements AutoCloseable {
    interface Owner {
        boolean owns(Object gui);
        void input(boolean mouse) throws Exception;
        default boolean claims(boolean mouse)throws Exception{return true;}
        void failed(Throwable error);
    }
    private final Class<? extends Event> mouseType,keyboardType;
    private final Field gui;
    private final Owner owner;
    private final Thread thread=Thread.currentThread();
    private final Event[] recent=new Event[16];
    private int next;
    private Object bus;
    private int busId=-1;
    private ListenerList mouseListeners,keyboardListeners;
    private boolean mouseRegistered,keyboardRegistered,verified,closed;
    private final IEventListener listener=new IEventListener(){
        @Override public void invoke(Event event){NativeConfigurationPreInput.this.event(event);}
    };
    private Event probe;
    private boolean dispatched;
    long mouseEvents,keyboardEvents;
    NativeConfigurationPreInput(Class<? extends Event> mouseType,Class<? extends Event> keyboardType,Field gui,Owner owner) {
        this.mouseType=mouseType;this.keyboardType=keyboardType;this.gui=gui;this.owner=owner;
    }
    static NativeConfigurationPreInput open(Owner owner)throws ReflectiveOperationException {
        Class<?> screen=Class.forName("net.minecraft.client.gui.GuiScreen");
        Class<?> base=Class.forName("net.minecraftforge.client.event.GuiScreenEvent");
        Field gui=base.getField("gui");
        if(gui.getDeclaringClass()!=base||gui.getType()!=screen||Modifier.isStatic(gui.getModifiers())){
            throw new IllegalStateException("MUI2前置事件GUI字段未认证");
        }
        Class<? extends Event> mouse=Class.forName("com.cleanroommc.modularui.api.event.MouseInputEvent$Pre").asSubclass(Event.class);
        Class<? extends Event> keyboard=Class.forName("com.cleanroommc.modularui.api.event.KeyboardInputEvent$Pre").asSubclass(Event.class);
        NativeConfigurationPreInput result=new NativeConfigurationPreInput(mouse,keyboard,gui,owner);
        Object bus=Class.forName("net.minecraftforge.common.MinecraftForge").getField("EVENT_BUS").get(null);
        Class<?> busType=Class.forName("cpw.mods.fml.common.eventhandler.EventBus");
        Field id=busType.getDeclaredField("busID");
        if(bus==null||bus.getClass()!=busType||id.getDeclaringClass()!=busType||id.getType()!=int.class
                ||!Modifier.isPrivate(id.getModifiers())||!Modifier.isFinal(id.getModifiers())||Modifier.isStatic(id.getModifiers())){
            throw new IllegalStateException("Forge事件总线身份或编号字段未认证");
        }
        id.setAccessible(true);
        Event mouseProbe=mouse.getConstructor(screen).newInstance(new Object[]{null});
        Event keyboardProbe=keyboard.getConstructor(screen).newInstance(new Object[]{null});
        result.attach(bus,id.getInt(bus),mouseProbe,keyboardProbe);
        return result;
    }
    /** 直接注册两个叶事件，避免Forge父列表首次重建清掉兄弟的失效通知。 */
    void attach(Object bus,int busId,Event mouseProbe,Event keyboardProbe)throws ReflectiveOperationException {
        if(Thread.currentThread()!=thread||closed||this.bus!=null||mouseRegistered||keyboardRegistered||bus==null||busId<0
                ||mouseProbe==null||keyboardProbe==null||mouseProbe.getClass()!=mouseType||keyboardProbe.getClass()!=keyboardType
                ||!mouseProbe.isCancelable()||!keyboardProbe.isCancelable()){
            throw new IllegalStateException("Pre注册线程、总线或精确事件不符");
        }
        ListenerList mouseList=mouseProbe.getListenerList(),keyboardList=keyboardProbe.getListenerList();
        if(mouseList==null||keyboardList==null||mouseList.getClass()!=ListenerList.class||keyboardList.getClass()!=ListenerList.class
                ||mouseList==keyboardList){throw new IllegalStateException("Pre必须提供两个精确独立监听列表");}
        this.bus=bus;this.busId=busId;mouseListeners=mouseList;keyboardListeners=keyboardList;
        try {
            mouseListeners.register(busId,EventPriority.HIGHEST,listener);mouseRegistered=true;
            keyboardListeners.register(busId,EventPriority.HIGHEST,listener);keyboardRegistered=true;
            // 使用已取消的真实Pre核实两条实际派发；HIGH原生处理器不会执行。
            verifyDispatch(mouseProbe);verifyDispatch(keyboardProbe);
            if(mouseProbe.getListenerList()!=mouseListeners||keyboardProbe.getListenerList()!=keyboardListeners){
                throw new IllegalStateException("Pre认证期间监听列表身份变化");
            }
            verified=true;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            try{close();}catch(ReflectiveOperationException|RuntimeException|LinkageError cleanup){error.addSuppressed(cleanup);}throw error;
        }
    }
    private void verifyDispatch(Event event)throws ReflectiveOperationException {
        event.setCanceled(true);probe=event;dispatched=false;
        try {
            Method post=bus.getClass().getMethod("post",Event.class);post.invoke(bus,event);
            if(!dispatched||!event.isCanceled()){throw new IllegalStateException("真实Pre未到达独占HIGHEST屏障："+event.getClass().getName());}
        }finally{probe=null;}
    }
    public void event(Event event) {
        if(Thread.currentThread()!=thread||closed||event==null){return;}
        boolean mouse=mouseType.isInstance(event),keyboard=keyboardType.isInstance(event);
        if(!mouse&&!keyboard){return;}
        if(event==probe){event.setCanceled(true);dispatched=true;return;}
        try {
            if(!owner.owns(gui.get(event))||!owner.claims(mouse)){return;}
            boolean canceled=event.isCanceled();
            // 先封住原生路径，再核scope、版本和重复事件。失败也不能把输入交还原槽。
            event.setCanceled(true);
            if(!verified||canceled||event.getClass()!=(mouse?mouseType:keyboardType)){
                throw new IllegalStateException("Pre已取消或事件版本不符，拒绝编辑");
            }
            for(Event seen:recent){if(seen==event){throw new IllegalStateException("同一Pre不能重复解码");}}
            recent[next]=event;next=(next+1)%recent.length;
            if(mouse){mouseEvents++;}else{keyboardEvents++;}
            owner.input(mouse);
        }catch(Exception|LinkageError error){
            try{owner.failed(error);}catch(RuntimeException|LinkageError ignored){/* 已取消的输入保持隔离。 */}
        }
    }
    @Override public void close()throws ReflectiveOperationException {
        if(Thread.currentThread()!=thread){throw new IllegalStateException("Pre屏障必须由客户端owner注销");}
        closed=true;verified=false;bus=null;probe=null;
        if(mouseRegistered||keyboardRegistered){
            // 与EventBus.unregister保持同一全列表语义；Hodgepodge也须清理已预热派生缓存。
            // listener是本屏障独占对象，只注销此身份，不影响同总线的其他订阅者。
            ListenerList.unregisterAll(busId,listener);
            mouseRegistered=false;keyboardRegistered=false;
        }
    }
    boolean active(){return verified&&bus!=null;}
}
