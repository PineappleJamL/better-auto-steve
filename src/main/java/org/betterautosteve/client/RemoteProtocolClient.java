package org.betterautosteve.client;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import java.lang.ref.WeakReference;
import java.util.UUID;
import org.betterautosteve.network.RemoteProtocol;
import org.betterautosteve.network.RemoteProtocol.HelloReply;
import org.betterautosteve.network.RemoteProtocol.Port;
import org.betterautosteve.network.RemoteProtocol.Snapshot;

/** 按连接与世界轮次握手。旧服不发自定义请求；握手成功后，失败的读取不能降级成空库存。 */
public final class RemoteProtocolClient {
    private static final RemoteProtocolClient INSTANCE=new RemoteProtocolClient();
    private static final int DISABLED=0,READY=1,FALLBACK=2,HANDSHAKING=4;
    private static volatile WeakReference<Object> advertised=new WeakReference<>(null);
    private static volatile int state;
    private static volatile String reason="";
    private static Object connection;
    private static String episode;
    private static int ticks;
    private static long session,serial;
    private static boolean sent;
    private static HelloReply handshake;
    private static Query pending;
    private RemoteProtocolClient(){}
    public static void initialize(){
        FMLCommonHandler.instance().bus().register(INSTANCE);
        RemoteProtocol.client(RemoteProtocolClient::receive);
    }
    // Forge 发行版的泛型上界为混淆 INetHandler，编译期仅使用事件本身的字段。
    @SuppressWarnings("rawtypes")
    @SubscribeEvent public void channels(FMLNetworkEvent.CustomPacketRegistrationEvent event){
        if(!event.side.isClient()||!event.registrations.contains(RemoteProtocol.CHANNEL)){return;}
        try{
            Object handler=event.getClass().getField("handler").get(event);
            if("REGISTER".equals(event.operation)){advertised=new WeakReference<>(handler);}
            else if(handler==advertised.get()){advertised.clear();}
        }catch(ReflectiveOperationException ignored){/* 未核实通道时保留原生窗口。 */}
    }
    static synchronized void connect(Object mc,String next){
        try{
            Object handler=ConfigurationClient.NativeUi.method(mc.getClass(),new Class<?>[0],"getNetHandler","func_147114_u").invoke(mc);
            if(handler==null){throw new IllegalStateException();}
            if(handler!=connection||!next.equals(episode)){
                disconnect();
                connection=handler;episode=next;session=UUID.randomUUID().getLeastSignificantBits();
                state=HANDSHAKING;reason="联机 · 正在核对服务端能力";
            }
            if(state!=HANDSHAKING){return;}
            if(handshake!=null){
                if(handshake.version==RemoteProtocol.VERSION){state=READY;reason="双端 · 仅已加载配置端口";}
                else{fallback("协议不兼容");}
                handshake=null;
            }else if(++ticks>100){fallback(sent?"握手超时":"服务端未提供协议");}
            else if(!sent&&advertised.get()==handler){
                sent=true;
                RemoteProtocol.network().sendToServer(new RemoteProtocol.Hello(session));
            }
        }catch(Exception|LinkageError error){fallback("握手不可用");}
    }
    private static void fallback(String cause){
        state=FALLBACK;reason="仅客户端 · 原生窗口（"+cause+"）";
    }
    static synchronized void disconnect(){
        connection=null;episode=null;handshake=null;pending=null;sent=false;ticks=0;
        state=DISABLED;reason="";
    }
    public static int state(){return state;}
    public static String status(){return reason;}
    static boolean ready(){return state==READY;}
    static boolean waiting(){return state==HANDSHAKING;}
    static synchronized void cancel(){pending=null;}
    static synchronized Query query(RemoteOp op){
        if(!ready()||op.kind!=RemoteOp.Kind.READ){throw new IllegalStateException("未取得只读核验能力");}
        Port port=op.item==null?Port.fluid(op.fluid):Port.item(op.item);
        RemoteProtocol.Query request=new RemoteProtocol.Query(session,++serial,port,op.readSlots,op.fluid==null?null:op.identity);
        if(!RemoteProtocol.fits(request)){throw new IllegalStateException("库存请求超过协议容量");}
        pending=new Query(serial);
        RemoteProtocol.network().sendToServer(request);
        return pending;
    }
    private static synchronized void receive(Object handler,IMessage message){
        if(handler!=connection||handler==null){return;}
        if(message instanceof HelloReply){
            HelloReply reply=(HelloReply)message;
            if(state==HANDSHAKING&&sent&&reply.session==session&&handshake==null){handshake=reply;}
        }else if(message instanceof Snapshot){
            Snapshot result=(Snapshot)message;
            if(ready()&&pending!=null&&result.session==session&&pending.id==result.requestId&&pending.reply==null){
                pending.reply=result;
            }
        }
    }
    static final class Query {
        final long id;
        private Snapshot reply;
        private int waited;
        Query(long id){this.id=id;}
        Snapshot poll(){
            synchronized(RemoteProtocolClient.class){
                if(pending!=this||!ready()){throw new IllegalStateException("库存会话已失效");}
                if(reply==null&&++waited<=200){return null;}
                pending=null;
                if(reply==null){throw new IllegalStateException("库存核验超时");}
                return reply;
            }
        }
    }
}
