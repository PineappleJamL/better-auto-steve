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
    private static final int DISABLED=0,READY=1,BLOCKED=2,HANDSHAKING=4;
    private static volatile WeakReference<Object> advertised=new WeakReference<>(null);
    private static volatile int state;
    private static volatile String reason="";
    private static Object connection;
    private static String episode;
    private static int ticks;
    private static long session,serial;
    private static boolean sent,machineSession;
    private static HelloReply handshake;
    private static Query pending;
    private static RemoteOpening.Request pendingOpen;
    private static RemoteConfigProbe.Query pendingProbe;
    private static long probeStarted;
    private static RemoteWalking.Request pendingWalk;
    private static RemoteMachine.Request pendingMachine;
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
            else if(handler==advertised.get()){
                synchronized(RemoteProtocolClient.class){
                    advertised.clear();
                    if(handler==connection){block("服务端已撤销协议");}
                }
            }
        }catch(ReflectiveOperationException ignored){/* 未核实通道时不允许执行。 */}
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
                if(handshake.version==RemoteProtocol.VERSION){state=READY;reason="双端 · 服务端核验和搬运";}
                else{block("协议不兼容");}
                handshake=null;
            }else if(++ticks>100){block(sent?"握手超时":"服务端未提供协议");}
            else if(!sent&&advertised.get()==handler){
                sent=true;
                RemoteProtocol.network().sendToServer(new RemoteProtocol.Hello(session));
            }
        }catch(Exception|LinkageError error){block("握手不可用");}
    }
    private static void block(String cause){
        pending=null;pendingOpen=null;pendingProbe=null;pendingWalk=null;pendingMachine=null;handshake=null;
        state=BLOCKED;reason="联机无法启动 · "+cause+"，请在服务端和客户端安装同一版本";
    }
    static synchronized void disconnect(){
        endRun();
        connection=null;episode=null;handshake=null;pending=null;sent=false;ticks=0;
        state=DISABLED;reason="";machineSession=false;
    }
    public static int state(){return state;}
    public static String status(){return reason;}
    static boolean ready(){return state==READY;}
    static boolean waiting(){return state==HANDSHAKING;}
    static synchronized void cancel(){cancel(false);}
    static synchronized void endRun(){
        cancel(machineSession);machineSession=false;
    }
    private static boolean busy(){
        return pending!=null||pendingOpen!=null||pendingProbe!=null||pendingWalk!=null||pendingMachine!=null;
    }
    private static void cancel(boolean endRun){
        if(!endRun&&!busy()){return;}
        pending=null;pendingOpen=null;pendingProbe=null;pendingWalk=null;pendingMachine=null;
        if(ready()){
            RemoteProtocol.Cancel request=new RemoteProtocol.Cancel(session,serial);
            request.endRun=endRun;
            try{RemoteProtocol.network().sendToServer(request);}
            catch(RuntimeException|LinkageError unavailable){block("无法撤销旧请求");}
        }
    }
    static synchronized RemoteOpening.Reply open(RemoteOpening.Request request){
        if(!ready()||pending!=null||pendingProbe!=null||pendingMachine!=null||pendingWalk!=null){throw new IllegalStateException("开窗会话不可用");}
        if(request.id==0){
            if(pendingOpen!=null){throw new IllegalStateException("上一开窗请求尚未核实");}
            request.id=++serial;request.session=session;
            pendingOpen=request;
            RemoteProtocol.network().sendToServer(request);
            return null;
        }
        if(pendingOpen!=request||request.session!=session){throw new IllegalStateException("开窗请求已失效");}
        if(request.reply!=null){pendingOpen=null;}
        return request.reply;
    }
    static synchronized void cancelOpen(RemoteOpening.Request request){
        if(request==null){return;}
        if(pendingOpen==request){cancel();return;}
        // 已收到窗口号，但客户端仍在等原生槽同步时，Esc 也要撤销本次已开窗口。
        if(ready()&&!busy()&&request.session==session&&request.id==serial&&request.reply!=null&&request.reply.window>0){
            try{RemoteProtocol.network().sendToServer(new RemoteProtocol.Cancel(session,serial));}
            catch(RuntimeException|LinkageError unavailable){block("无法撤销旧窗口");}
        }
    }
    static synchronized RemoteConfigProbe.Reply probe(RemoteConfigProbe.Query request){
        if(!ready()||pending!=null||pendingOpen!=null||pendingMachine!=null||pendingWalk!=null){
            throw new IllegalStateException("配置核验会话不可用");
        }
        if(request.id==0){
            if(pendingProbe!=null){throw new IllegalStateException("上一配置请求尚未核实");}
            request.id=++serial;request.session=session;
            if(!RemoteProtocol.fits(request)){throw new IllegalStateException("配置请求超过协议容量");}
            pendingProbe=request;probeStarted=System.nanoTime();
            try{RemoteProtocol.network().sendToServer(request);}
            catch(RuntimeException|LinkageError failure){cancelProbe(request);throw failure;}
            return null;
        }
        if(pendingProbe!=request||request.session!=session){throw new IllegalStateException("配置请求已失效");}
        if(System.nanoTime()-probeStarted>5000000000L){
            cancelProbe(request);throw new IllegalStateException("服务端配置核验超时");
        }
        if(request.reply!=null){pendingProbe=null;}
        return request.reply;
    }
    static synchronized void cancelProbe(RemoteConfigProbe.Query request){
        if(request!=null&&pendingProbe==request){cancel();}
    }
    static synchronized RemoteMachine.Reply machine(RemoteMachine.Request request){
        if(!ready()||pending!=null||pendingOpen!=null||pendingProbe!=null||pendingWalk!=null){throw new IllegalStateException("机器核验会话不可用");}
        if(request.id==0){
            if(pendingMachine!=null){throw new IllegalStateException("上一机器请求尚未核实");}
            request.id=++serial;request.session=session;
            pendingMachine=request;machineSession=true;
            RemoteProtocol.network().sendToServer(request);
            return null;
        }
        if(pendingMachine!=request||request.session!=session){throw new IllegalStateException("机器请求已失效");}
        if(request.reply!=null){pendingMachine=null;}
        return request.reply;
    }
    static synchronized RemoteWalking.Reply walk(RemoteWalking.Request request){
        if(!ready()||pending!=null||pendingOpen!=null||pendingProbe!=null||pendingMachine!=null){throw new IllegalStateException("导航会话不可用");}
        if(request.id==0){
            if(pendingWalk!=null){throw new IllegalStateException("上一导航请求尚未核实");}
            request.id=++serial;request.session=session;
            pendingWalk=request;
            RemoteProtocol.network().sendToServer(request);
            return null;
        }
        if(pendingWalk!=request||request.session!=session){throw new IllegalStateException("导航请求已失效");}
        if(request.reply!=null){pendingWalk=null;}
        return request.reply;
    }
    static synchronized Query move(RemoteOp op,long permit){
        if(!ready()||busy()||!op.serverMove()){throw new IllegalStateException("没有有效的双端搬运会话");}
        RemoteProtocol.Move request;
        if(op.kind==RemoteOp.Kind.MERGE){
            String world=op.item==null?op.fluid.worldKey:op.item.worldKey;
            request=RemoteProtocol.Move.merge(session,++serial,world,op.dimension(),permit);
        }else{
            Port port=op.item==null?Port.fluid(op.fluid):Port.item(op.item);
            request=new RemoteProtocol.Move(session,++serial,port,op.identity,op.amount,op.deposit(),permit);
        }
        request.inputCleanup=op.kind==RemoteOp.Kind.ITEM_CLEAR;
        request.borrow=op.borrow;request.outputCapacity=op.outputCapacity;
        request.cleanupCapacity=op.cleanupCapacity;request.expectedInputAmount=op.expectedInputAmount;
        request.bagSlot=op.bagSlot;request.bagCount=op.bagCount;request.bagTotal=op.bagTotal;
        request.reservedItems.putAll(op.reservedItems);
        request.acceptedTargetItems.clear();request.acceptedTargetItems.addAll(op.acceptedTargetItems);
        if(!RemoteProtocol.fits(request)){throw new IllegalStateException("搬运请求超过协议容量");}
        request.target.automaticItemSide=op.automaticItemSide;
        pending=new Query(serial,true);
        RemoteProtocol.network().sendToServer(request);
        return pending;
    }
    static synchronized long surveyStart(){return serial;}
    static synchronized Query beginRun(String world,int dimension,long surveyAfter){
        RemoteProtocol.Query bag=RemoteProtocol.Query.bag(0,0,world,dimension);bag.kind=4;bag.surveyAfter=surveyAfter;
        return submit(bag);
    }
    static synchronized Query binding(RemoteProtocol.Query request){
        if(request.kind!=3){throw new IllegalArgumentException("端口复核类型错误");}
        return submit(request);
    }
    private static Query submit(RemoteProtocol.Query request){
        if(!ready()||busy()||!RemoteProtocol.fits(request)){throw new IllegalStateException("端口复核会话不可用");}
        request.session=session;request.requestId=++serial;
        pending=new Query(serial,false);
        RemoteProtocol.network().sendToServer(request);
        return pending;
    }
    static synchronized Query scope(org.betterautosteve.network.RemoteScope.Packet request){
        if(!ready()||busy()||!RemoteProtocol.fits(request)){throw new IllegalStateException("无法登记本轮盘点范围");}
        request.session=session;request.id=++serial;
        pending=new Query(serial,false);machineSession=true;
        RemoteProtocol.network().sendToServer(request);
        return pending;
    }
    static synchronized Query craft(org.betterautosteve.network.ServerCraft request){
        if(!ready()||busy()||!RemoteProtocol.fits(request)){throw new IllegalStateException("工作台合成会话不可用");}
        request.session=session;request.id=++serial;
        pending=new Query(serial,false);
        RemoteProtocol.network().sendToServer(request);
        return pending;
    }
    static synchronized Query query(RemoteOp op,String world,int dimension,boolean onSite,int survey){
        if(!ready()||busy()||op.write()){throw new IllegalStateException("未取得只读核验能力");}
        RemoteProtocol.Query request=stockRequest(op,world,dimension,onSite,survey,session,++serial);
        if(!RemoteProtocol.fits(request)){throw new IllegalStateException("库存请求超过协议容量");}
        pending=new Query(serial,false);
        RemoteProtocol.network().sendToServer(request);
        return pending;
    }
    static RemoteProtocol.Query stockRequest(RemoteOp op,String world,int dimension,boolean onSite,int survey,long connectionId,long id){
        RemoteProtocol.Query request;
        if(op.kind==RemoteOp.Kind.BAG){
            request=RemoteProtocol.Query.bag(connectionId,id,world,dimension);
        }else{
            Port port=op.item==null?Port.fluid(op.fluid):Port.item(op.item);
            request=new RemoteProtocol.Query(connectionId,id,port,op.readSlots,op.fluid==null?null:op.identity);
            request.inputCleanup=op.inputCleanup;request.verifyDisplaced=op.verifyDisplaced;request.boundOutput=op.boundOutput;request.survey=survey;request.automaticItemSide=op.automaticItemSide;request.onSite=onSite;request.catalysts.addAll(op.catalystSlots);
        }
        return request;
    }
    private static synchronized void receive(Object handler,IMessage message){
        if(handler!=connection||handler==null){return;}
        if(message instanceof HelloReply){
            HelloReply reply=(HelloReply)message;
            if(state==HANDSHAKING&&sent&&reply.session==session&&handshake==null){handshake=reply;}
        }else if(message instanceof RemoteOpening.Reply){
            RemoteOpening.Reply value=(RemoteOpening.Reply)message;
            if(ready()&&pendingOpen!=null&&value.matches(pendingOpen)){pendingOpen.reply=value;}
        }else if(message instanceof RemoteConfigProbe.Reply){
            RemoteConfigProbe.Reply value=(RemoteConfigProbe.Reply)message;
            if(ready()&&pendingProbe!=null&&value.matches(pendingProbe)){pendingProbe.reply=value;}
        }else if(message instanceof RemoteMachine.Reply){
            RemoteMachine.Reply value=(RemoteMachine.Reply)message;
            if(ready()&&pendingMachine!=null&&pendingMachine.accepts(value)){pendingMachine.reply=value;}
        }else if(message instanceof RemoteWalking.Reply){
            RemoteWalking.Reply value=(RemoteWalking.Reply)message;
            if(ready()&&pendingWalk!=null&&pendingWalk.accepts(value)){pendingWalk.reply=value;}
        }else if(message instanceof RemoteProtocol.Moved){
            RemoteProtocol.Moved result=(RemoteProtocol.Moved)message;
            if(ready()&&pending!=null&&pending.move&&result.state.session==session
                    &&pending.id==result.state.requestId&&pending.reply==null){
                pending.moved=result;pending.reply=result.state;
            }
        }else if(message instanceof Snapshot){
            Snapshot result=(Snapshot)message;
            if(ready()&&pending!=null&&!pending.move&&result.session==session&&pending.id==result.requestId&&pending.reply==null){
                pending.reply=result;
            }
        }
    }
    static final class Query {
        final long id;
        private Snapshot reply;
        private int waited;
        private final boolean move;
        private RemoteProtocol.Moved moved;
        Query(long id,boolean move){this.id=id;this.move=move;}
        RemoteProtocol.Moved pollMove(){return poll()==null?null:moved;}
        Snapshot poll(){
            synchronized(RemoteProtocolClient.class){
                if(pending!=this||!ready()){throw new IllegalStateException("库存会话已失效");}
                if(reply==null&&++waited<=200){return null;}
                // 暂停路径仍需用 pending 发撤销。先清空会让排队中的旧提交保留执行权。
                if(reply==null){throw new IllegalStateException("服务端回执超时");}
                pending=null;
                return reply;
            }
        }
    }
}
