package org.betterautosteve.client;

import java.lang.reflect.Array;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collection;

/** 只观察原生入站通知，原样传给游戏。网络线程只发布窗口号、长度、流水号和应答。 */
final class RemoteWindowSync implements InvocationHandler {
    private int window=-1,size,ackWindow=-1;
    private short expected;
    private Boolean accepted;
    private volatile boolean failed;
    private volatile Object pipeline;
    private Class<?> pipelineClass,contextClass;
    private final String name="bas_observer_"+Integer.toHexString(System.identityHashCode(this));

    synchronized void items(int id,int count) {
        if(id>0){window=id;size=count;}
    }
    synchronized boolean opened(int id,int count) {
        check();
        if(id<=0||id!=window){return false;}
        if(count!=size){throw new IllegalStateException("服务器同步槽数与原生窗口不一致");}
        return true;
    }
    synchronized void arm(int id,short current) {
        check();
        if(ackWindow!=-1||id<=0||id!=window){throw new IllegalStateException("窗口变化或上一次点击未确认");}
        ackWindow=id;expected=(short)(current+1);accepted=null;
    }
    synchronized void ack(int id,short action,boolean ok) {
        if(id==ackWindow&&action==expected&&accepted==null){accepted=ok;}
    }
    synchronized boolean confirmed(int id,short action) {
        check();
        if(id!=ackWindow||id!=window||action!=expected){throw new IllegalStateException("等待回执时窗口或点击流水号变化");}
        if(accepted==null){return false;}
        if(!accepted){throw new IllegalStateException("服务器拒绝此次点击，请复核窗口和物品");}
        ackWindow=-1;
        return true;
    }
    private void check(){
        if(failed){throw new IllegalStateException("服务器窗口同步中断，无法核实操作");}
    }
    synchronized void requireHealthy(){check();}
    void attach(Object channel)throws ReflectiveOperationException {
        Class<?> inbound=Class.forName("io.netty.channel.ChannelInboundHandler");
        pipelineClass=Class.forName("io.netty.channel.ChannelPipeline");
        contextClass=Class.forName("io.netty.channel.ChannelHandlerContext");
        Object handler=Proxy.newProxyInstance(inbound.getClassLoader(),new Class<?>[]{inbound},this);
        Object pipe=Class.forName("io.netty.channel.AbstractChannel").getMethod("pipeline").invoke(channel);
        pipelineClass.getMethod("addBefore",String.class,String.class,Class.forName("io.netty.channel.ChannelHandler"))
                .invoke(pipe,"packet_handler",name,handler);
        pipeline=pipe;
    }
    void detach(){
        Object pipe=pipeline;
        pipeline=null;
        if(pipe!=null){
            try{pipelineClass.getMethod("remove",String.class).invoke(pipe,name);}
            catch(ReflectiveOperationException|RuntimeException ignored){/* 断线时原生管线可能已先销毁。 */}
        }
    }
    @Override public Object invoke(Object proxy,Method method,Object[] args)throws Throwable {
        String event=method.getName();
        if("hashCode".equals(event)){return System.identityHashCode(proxy);}
        if("equals".equals(event)){return proxy==args[0];}
        if("toString".equals(event)){return name;}
        if("handlerAdded".equals(event)||"handlerRemoved".equals(event)){return null;}
        if("channelInactive".equals(event)){failed=true;}
        if("channelRead".equals(event)&&pipeline!=null){
            try{observe(args[1]);}
            catch(ReflectiveOperationException|RuntimeException|LinkageError error){failed=true;}
        }
        String forward="fire"+Character.toUpperCase(event.charAt(0))+event.substring(1);
        try{
            if(args.length==1){contextClass.getMethod(forward).invoke(args[0]);}
            else{contextClass.getMethod(forward,method.getParameterTypes()[1]).invoke(args[0],args[1]);}
        }catch(InvocationTargetException ex){throw ex.getCause();}
        return null;
    }
    private void observe(Object packet)throws ReflectiveOperationException {
        String type=packet.getClass().getName();
        if("net.minecraft.network.play.server.S30PacketWindowItems".equals(type)){
            Object values=RemoteWindow.read(packet,"func_148910_d","getItemStacks");
            int count=values instanceof Collection<?>?((Collection<?>)values).size():Array.getLength(values);
            items((Integer)RemoteWindow.read(packet,"func_148911_c","getWindowId"),
                    count);
        }else if("net.minecraft.network.play.server.S32PacketConfirmTransaction".equals(type)){
            ack((Integer)RemoteWindow.read(packet,"func_148889_c","getWindowId"),
                    (Short)RemoteWindow.read(packet,"func_148890_d","getActionNumber"),
                    (Boolean)RemoteWindow.read(packet,"func_148888_e","wasAccepted"));
        }
    }
}

