package org.betterautosteve.network;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.ObjLongConsumer;
import static org.betterautosteve.network.RemoteProtocol.field;

/** 仅用于恢复 NEI 入口。独立于任务协议，旧服未公布通道时不发送。 */
public final class TreeInventorySync {
    public static final String CHANNEL="bas-tree-sync";
    private static SimpleNetworkWrapper network;
    private static volatile ObjLongConsumer<Object> receiver;
    private final ArrayDeque<Request> inbox=new ArrayDeque<>();
    private final Map<Object,Long> nextAllowed=new WeakHashMap<>();
    private long tick;

    public static void initialize(){
        TreeInventorySync service=new TreeInventorySync();
        SimpleNetworkWrapper channel=NetworkRegistry.INSTANCE.newSimpleChannel(CHANNEL);
        channel.registerMessage((Request request,cpw.mods.fml.common.network.simpleimpl.MessageContext context)->{
            if(context.side.isServer()){
                try{service.offer(field(context,"netHandler"),request);}
                catch(ReflectiveOperationException ignored){/* 无法确认连接，保留原保护。 */}
            }
            return null;
        },Request.class,0,Side.SERVER);
        channel.registerMessage((Reply reply,cpw.mods.fml.common.network.simpleimpl.MessageContext context)->{
            ObjLongConsumer<Object> client=receiver;
            if(context.side.isClient()&&client!=null){
                try{client.accept(field(context,"netHandler"),reply.token);}
                catch(ReflectiveOperationException ignored){/* 不接受无来源的同步。 */}
            }
            return null;
        },Reply.class,1,Side.CLIENT);
        FMLCommonHandler.instance().bus().register(service);
        network=channel;
    }
    public static void client(ObjLongConsumer<Object> client){receiver=client;}
    public static void request(long token,int dimension){
        Request request=new Request();request.token=token;request.dimension=dimension;
        if(network!=null){network.sendToServer(request);}
    }
    public static final class Request implements IMessage {
        private Object handler;
        private long token;
        private int dimension;
        public void fromBytes(ByteBuf b){token=b.readLong();dimension=b.readInt();}
        public void toBytes(ByteBuf b){b.writeLong(token);b.writeInt(dimension);}
    }
    public static final class Reply implements IMessage {
        private long token;
        public void fromBytes(ByteBuf b){token=b.readLong();}
        public void toBytes(ByteBuf b){b.writeLong(token);}
    }

    private synchronized void offer(Object handler,Request request){
        if(handler==null||request.token==0||inbox.size()>=128){return;}
        for(Request queued:inbox){if(queued.handler==handler){return;}}
        request.handler=handler;inbox.addLast(request);
    }
    private synchronized Request poll(){return inbox.pollFirst();}

    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event){
        if(event.phase!=TickEvent.Phase.END){return;}
        tick++;
        for(int i=0;i<8;i++){
            Request request=poll();
            if(request==null){return;}
            Object handler=request.handler;
            if(tick<nextAllowed.getOrDefault(handler,0L)){continue;}
            nextAllowed.put(handler,tick+20);
            try{
                Object player=field(handler,"playerEntity","field_147369_b");
                if(!synchronize(handler,player,request.dimension)){continue;}
                Reply reply=new Reply();reply.token=request.token;
                network.getClass().getMethod("sendTo",IMessage.class,Class.forName("net.minecraft.entity.player.EntityPlayerMP"))
                        .invoke(network,reply,player);
            }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){/* 无回执不能恢复。 */}
        }
    }

    static boolean synchronize(Object handler,Object player,int dimension)throws ReflectiveOperationException {
        if(player==null||field(player,"playerNetServerHandler","field_71135_a")!=handler
                ||!Integer.valueOf(dimension).equals(field(player,"dimension","field_71093_bK"))
                ||Boolean.TRUE.equals(field(player,"isDead","field_70128_L"))){return false;}
        Object container=field(player,"inventoryContainer","field_71069_bz");
        if(container==null||container!=field(player,"openContainer","field_71070_bA")
                ||!Integer.valueOf(0).equals(field(container,"windowId","field_75152_c"))
                ||!Integer.valueOf(0).equals(field(container,"dragEvent","field_94536_g"))
                ||!((Set<?>)field(container,"dragSlots","field_94537_h")).isEmpty()
                ||field(field(player,"inventory","field_71071_by"),"itemStack","field_70457_g")!=null){return false;}
        Class<?> type=Class.forName("net.minecraft.inventory.Container");
        if(!Boolean.TRUE.equals(type.getMethod("func_75129_b",Class.forName("net.minecraft.entity.player.EntityPlayer"))
                .invoke(container,player))){return false;}
        // 原生发送背包全量和光标，再由同一连接回送本次编号。绝不调用点击、关窗或修改交易许可。
        player.getClass().getMethod("func_71120_a",type).invoke(player,container);
        return field(handler,"playerEntity","field_147369_b")==player
                &&field(player,"openContainer","field_71070_bA")==container;
    }
}
