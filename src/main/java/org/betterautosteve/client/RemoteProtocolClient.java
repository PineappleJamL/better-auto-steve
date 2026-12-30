package org.betterautosteve.client;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.network.RemoteProtocol;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

/** 客户端协议状态和只读查询。失败时保持仅客户端原生窗口路径。 */
public final class RemoteProtocolClient {
    public static final RemoteProtocolClient INSTANCE=new RemoteProtocolClient();
    private static final int DISABLED=0,READY=1,INCOMPATIBLE=2,FAILED=3,HANDSHAKING=4;
    private final AtomicLong ids=new AtomicLong();
    private final ConcurrentMap<Long,Pending> pending=new ConcurrentHashMap<Long,Pending>();
    private volatile int state=DISABLED;
    private volatile String reason="服务端协议未连接，使用客户端原生窗口核验";
    private volatile boolean sent;
    private int handshakeTicks;
    private String sessionKey;
    private volatile Set<RemoteProtocol.Port> configured=Collections.emptySet();
    private static boolean registered;
    private RemoteProtocolClient(){}
    public static synchronized void initialize(){
        if(registered){return;}
        RemoteProtocol.network().registerMessage(new HelloHandler(),RemoteProtocol.HelloReply.class,3,Side.CLIENT);
        RemoteProtocol.network().registerMessage(new SnapshotHandler(),RemoteProtocol.Snapshot.class,4,Side.CLIENT);
        FMLCommonHandler.instance().bus().register(INSTANCE);
        registered=true;
    }
    @SubscribeEvent public void clientTick(TickEvent.ClientTickEvent event){
        if(event.phase!=TickEvent.Phase.END){return;}
        try{
            Class<?> type=Class.forName("net.minecraft.client.Minecraft");Object mc=type.getMethod("getMinecraft").invoke(null);
            Object player=field(mc,"thePlayer","field_71439_g"),world=field(mc,"theWorld","field_71441_e");
            boolean single=Boolean.TRUE.equals(call(mc,"isSingleplayer","func_71356_B"));
            if(single||player==null||world==null){sent=false;handshakeTicks=0;sessionKey=null;state=DISABLED;reason="单人世界或无远程服务器，使用单人路径";return;}
            Object serverData=call(mc,"getCurrentServerData","func_147104_D");
            String address=serverData==null?"":String.valueOf(field(serverData,"serverIP","field_78845_b"));
            String uuid=String.valueOf(call(player,"getUniqueID","func_110124_au"));
            String nextSession=address+"|"+uuid;
            if(sessionKey!=null&&!sessionKey.equals(nextSession)){sent=false;handshakeTicks=0;state=HANDSHAKING;reason="服务器或账号已变化，重新核对服务端协议";configured=Collections.emptySet();pending.clear();}
            sessionKey=nextSession;
            if(!sent){sent=true;handshakeTicks=0;state=HANDSHAKING;reason="正在核对服务端协议版本";RemoteProtocol.network().sendToServer(new RemoteProtocol.Hello());}
            else if(state==HANDSHAKING&&++handshakeTicks>100){state=FAILED;reason="服务端协议无响应，回退仅客户端核验";}
        }catch(Exception|LinkageError error){state=FAILED;reason="服务端协议不可用，回退仅客户端："+detail(error);}
    }
    public static int state(){return INSTANCE.state;}
    public static String status(){return INSTANCE.reason;}
    public static boolean ready(){return INSTANCE.state==READY;}
    public static void configure(List<Endpoint> endpoints,List<GenericFluidPort.Address> fluids){INSTANCE.setConfigured(endpoints,fluids);}
    private void setConfigured(List<Endpoint> endpoints,List<GenericFluidPort.Address> fluids){
        LinkedHashSet<RemoteProtocol.Port> next=new LinkedHashSet<RemoteProtocol.Port>();
        if(endpoints!=null){for(Endpoint endpoint:endpoints){if(endpoint!=null&&endpoint.location==org.betterautosteve.task.TaskConfiguration.Location.BLOCK){next.add(RemoteProtocol.Port.item(endpoint));}}}
        if(fluids!=null){for(GenericFluidPort.Address address:fluids){if(address!=null){next.add(RemoteProtocol.Port.fluid(address));}}}
        if(next.size()>4096){throw new IllegalArgumentException("服务端协议配置端口超过4096");}
        configured=Collections.unmodifiableSet(next);
        if(ready()){sendConfiguration();}
    }
    public static Query query(Endpoint endpoint){return INSTANCE.begin(RemoteProtocol.Port.item(endpoint),0);}
    public static Query query(GenericFluidPort.Address address){return INSTANCE.begin(RemoteProtocol.Port.fluid(address),1);}
    static boolean queryable(Endpoint endpoint){return ready()&&endpoint!=null&&INSTANCE.configured.contains(RemoteProtocol.Port.item(endpoint));}
    static boolean queryable(GenericFluidPort.Address address){return ready()&&address!=null&&INSTANCE.configured.contains(RemoteProtocol.Port.fluid(address));}
    private Query begin(RemoteProtocol.Port port,int kind){
        if(!ready()||port==null||!configured.contains(port)){return null;}
        long id=ids.incrementAndGet();Pending value=new Pending(id);pending.put(id,value);
        try{RemoteProtocol.network().sendToServer(new RemoteProtocol.Query(id,port,kind));return new Query(value);}
        catch(RuntimeException error){pending.remove(id);state=FAILED;reason="服务端协议发送失败，回退仅客户端："+detail(error);return null;}
    }
    private void sendConfiguration(){
        if(!ready()){return;}RemoteProtocol.network().sendToServer(new RemoteProtocol.Configure(new ArrayList<RemoteProtocol.Port>(configured)));
    }
    public static final class Query {
        private final Pending pending;Query(Pending pending){this.pending=pending;}
        public Snapshot poll(){if(pending.reply==null&&!pending.failed){return null;}return pending.reply;}
    }
    public static final class Snapshot {
        public final int status;public final String reason;public final Map<Integer,Row> slots;public final List<FluidRow> fluids;
        Snapshot(RemoteProtocol.Snapshot source){status=source.status;reason=source.reason;Map<Integer,Row> rows=new LinkedHashMap<Integer,Row>();for(RemoteProtocol.Row row:source.rows){rows.put(row.slot,new Row(row.slot,row.item,row.count,row.stackLimit,row.slotLimit));}slots=Collections.unmodifiableMap(rows);List<FluidRow> liquids=new ArrayList<FluidRow>();for(RemoteProtocol.FluidRow row:source.fluids){liquids.add(new FluidRow(row.identity,row.amount,row.capacity));}fluids=Collections.unmodifiableList(liquids);}
    }
    public static final class Row {public final int slot,count,stackLimit,slotLimit;public final String item;Row(int s,String i,int c,int stack,int limit){slot=s;item=i;count=c;stackLimit=stack;slotLimit=limit;}}
    public static final class FluidRow {public final String identity;public final int amount,capacity;FluidRow(String i,int a,int c){identity=i;amount=a;capacity=c;}}
    private static final class Pending {final long id;volatile Snapshot reply;volatile boolean failed;Pending(long id){this.id=id;}}
    private static final class HelloHandler implements cpw.mods.fml.common.network.simpleimpl.IMessageHandler<RemoteProtocol.HelloReply,cpw.mods.fml.common.network.simpleimpl.IMessage>{public cpw.mods.fml.common.network.simpleimpl.IMessage onMessage(RemoteProtocol.HelloReply message,cpw.mods.fml.common.network.simpleimpl.MessageContext context){if(message.status==1&&message.version==RemoteProtocol.VERSION){INSTANCE.state=READY;INSTANCE.reason=message.reason;INSTANCE.sendConfiguration();}else{INSTANCE.state=INCOMPATIBLE;INSTANCE.reason=message.reason;INSTANCE.pending.clear();}return null;}}
    private static final class SnapshotHandler implements cpw.mods.fml.common.network.simpleimpl.IMessageHandler<RemoteProtocol.Snapshot,cpw.mods.fml.common.network.simpleimpl.IMessage>{public cpw.mods.fml.common.network.simpleimpl.IMessage onMessage(RemoteProtocol.Snapshot message,cpw.mods.fml.common.network.simpleimpl.MessageContext context){Pending value=INSTANCE.pending.remove(message.requestId);if(value!=null){value.reply=new Snapshot(message);}return null;}}
    private static Object field(Object target,String... names)throws Exception{for(Class<?> c=target.getClass();c!=null;c=c.getSuperclass()){for(String name:names){try{Field f=c.getDeclaredField(name);f.setAccessible(true);return f.get(target);}catch(NoSuchFieldException absent){}}}throw new NoSuchFieldException(names[0]);}
    private static Object call(Object target,String... names)throws Exception{for(String name:names){try{return target.getClass().getMethod(name).invoke(target);}catch(NoSuchMethodException absent){}}throw new NoSuchMethodException(names[0]);}
    private static String detail(Throwable e){while(e.getCause()!=null&&e.getCause()!=e){e=e.getCause();}return e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();}
}
