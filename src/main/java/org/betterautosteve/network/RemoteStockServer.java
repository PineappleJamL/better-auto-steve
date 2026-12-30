package org.betterautosteve.network;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.inventory.ServerStockReader;
import org.betterautosteve.network.RemoteProtocol.*;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import static org.betterautosteve.network.RemoteProtocol.field;

/** 仅注册在独立服务端。网络线程只移交请求，世界、会话和回复均由 END tick 拥有。 */
public final class RemoteStockServer {
    private final ArrayBlockingQueue<Request> inbox=new ArrayBlockingQueue<>(128);
    private final Map<Object,Session> sessions=new IdentityHashMap<>();
    private final Map<Object,Visit> visits=new IdentityHashMap<>();
    private static final Class<?>[] XYZ={int.class,int.class,int.class};
    private static final class Request {
        final Object handler;
        final IMessage message;
        Request(Object handler,IMessage message){this.handler=handler;this.message=message;}
    }
    private static final class Session {
        final long id;
        long last;
        final Map<String,WeakReference<Object>> tiles=new LinkedHashMap<>();
        Session(long id){this.id=id;}
    }
    private static final class Visit {
        final Object player,world,tile,previous;
        final PlayerInteractEvent event;
        Visit(Object player,Object world,Object tile,Object previous,PlayerInteractEvent event){
            this.player=player;this.world=world;this.tile=tile;this.previous=previous;this.event=event;
        }
    }
    public static void initialize(){
        RemoteStockServer service=new RemoteStockServer();
        FMLCommonHandler.instance().bus().register(service);
        MinecraftForge.EVENT_BUS.register(service);
        RemoteProtocol.server((handler,message)->service.inbox.offer(new Request(handler,message)));
    }
    @SubscribeEvent public void logout(PlayerEvent.PlayerLoggedOutEvent event){
        try{
            Object handler=field(field(event,"player"),"playerNetServerHandler","field_71135_a");
            sessions.remove(handler);visits.remove(handler);
            inbox.removeIf(request->request.handler==handler);
        }catch(ReflectiveOperationException ignored){/* 不接受失效连接。 */}
    }

    // 原生右键未被拒绝、近距、同一玩家从默认容器实际切换窗口才留下本连接的现场证据。
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void interact(PlayerInteractEvent event){
        if(event.action!=PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK||event.useBlock==Event.Result.DENY){return;}
        try{
            Object player=field(event,"entityPlayer"),handler=field(player,"playerNetServerHandler","field_71135_a");
            if(!sessions.containsKey(handler)){return;}
            visits.remove(handler);
            Object world=field(player,"worldObj","field_70170_p"),previous=field(player,"openContainer","field_71070_bA");
            if(previous!=field(player,"inventoryContainer","field_71069_bz")||world!=field(event,"world")){return;}
            double dx=coordinate(player,"posX","field_70165_t")-event.x-0.5;
            double dy=coordinate(player,"posY","field_70163_u")-event.y-0.5;
            double dz=coordinate(player,"posZ","field_70161_v")-event.z-0.5;
            if(!(dx*dx+dy*dy+dz*dz<=64)||!loaded(world,event.x,event.y,event.z)){return;}
            Object tile=tile(world,event.x,event.y,event.z);
            if(tile!=null){visits.put(handler,new Visit(player,world,tile,previous,event));}
        }catch(Exception|LinkageError ignored){/* 未能证明原生访问时不授予远程能力。 */}
    }
    private static double coordinate(Object player,String name,String alias)throws ReflectiveOperationException {
        return ((Number)field(player,name,alias)).doubleValue();
    }
    private void confirm(Object handler,Visit visit){
        try{
            Session session=sessions.get(handler);
            PlayerInteractEvent event=visit.event;
            Object current=field(visit.player,"openContainer","field_71070_bA");
            if(session==null||event.isCanceled()||event.useBlock==Event.Result.DENY||current==null||current==visit.previous
                    ||field(handler,"playerEntity","field_147369_b")!=visit.player
                    ||field(visit.player,"worldObj","field_70170_p")!=visit.world
                    ||!loaded(visit.world,event.x,event.y,event.z)||tile(visit.world,event.x,event.y,event.z)!=visit.tile){return;}
            if(session.tiles.size()>=4096){session.tiles.remove(session.tiles.keySet().iterator().next());}
            session.tiles.put(key(dimension(visit.player),event.x,event.y,event.z),new WeakReference<>(visit.tile));
        }catch(Exception|LinkageError ignored){/* 不保留任何推测的授权。 */}
    }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event){
        if(event.phase!=TickEvent.Phase.END){return;}
        if(!visits.isEmpty()){visits.forEach(this::confirm);visits.clear();}
        long start=System.nanoTime();
        for(int i=0;i<8&&System.nanoTime()-start<3000000L;i++){
            Request request=inbox.poll();
            if(request==null){return;}
            try{handle(request.handler,request.message);}
            catch(Exception|LinkageError ignored){/* 无法确认连接或回复时，客户端超时暂停。 */}
        }
    }
    private void handle(Object handler,IMessage message)throws Exception {
        Object player=field(handler,"playerEntity","field_147369_b");
        if(player==null||field(player,"playerNetServerHandler","field_71135_a")!=handler){return;}
        Object manager=field(handler,"netManager","field_147371_a");
        if(!Boolean.TRUE.equals(call(manager,new Class<?>[0],new Object[0],"isChannelOpen","func_150724_d"))){return;}
        IMessage reply;
        if(message instanceof Hello){
            Hello hello=(Hello)message;
            sessions.remove(handler);
            if(hello.version==RemoteProtocol.VERSION){sessions.put(handler,new Session(hello.session));}
            reply=new HelloReply(hello.session);
        }else{
            Query query=(Query)message;
            Session session=sessions.get(handler);
            if(session==null||query.session!=session.id||query.requestId<=session.last){return;}
            session.last=query.requestId;
            reply=read(query,player,session.tiles);
            if(!RemoteProtocol.fits(reply)){reply=new Snapshot(query,0,"库存回执超过协议容量");}
        }
        RemoteProtocol.network().getClass().getMethod("sendTo",IMessage.class,Class.forName("net.minecraft.entity.player.EntityPlayerMP"))
                .invoke(RemoteProtocol.network(),reply,player);
    }

    static Snapshot read(Query q,Object player,Map<String,WeakReference<Object>> evidence){
        try{
            Port p=q.port;
            if(!q.valid()||dimension(player)!=p.dimension){return new Snapshot(q,0,"端口或玩家维度已变化");}
            Object world=field(player,"worldObj","field_70170_p");
            int x=p.x+(p.axis==1?1:0),z=p.z+(p.axis==2?1:0);
            if(!loaded(world,p.x,p.y,p.z)||p.axis!=0&&!loaded(world,x,p.y,z)){
                return new Snapshot(q,0,"端口区块当前未加载");
            }
            if(!matches(evidence,world,p,p.x,p.z)&&(p.axis==0||!matches(evidence,world,p,x,z))){
                return new Snapshot(q,3,"本连接须先通过原生窗口核实");
            }
            Snapshot result=new Snapshot(q,1,"");
            if(q.kind==0){
                Map<String,Contents> contents=new LinkedHashMap<>();
                Map<Integer,Stack> stacks=ServerStockReader.items(player,p.endpoint(),q.slots,contents);
                for(int slot:q.slots){
                    Stack stack=stacks.get(slot);
                    Row row=new Row(slot,stack.item,stack.count,stack.stackLimit,stack.slotLimit);
                    row.contents=contents.get(stack.item);
                    result.rows.add(row);
                }
            }else{
                for(Tank tank:ServerStockReader.fluids(player,p.address(),q.input)){
                    result.fluids.add(new FluidRow(tank.identity,tank.amountMb,tank.capacityMb));
                }
            }
            return result;
        }catch(Exception|LinkageError failed){return new Snapshot(q,0,"无法确认库存、布局或访问权限");}
    }
    private static int dimension(Object player)throws ReflectiveOperationException {
        return ((Number)field(player,"dimension","field_71093_bK")).intValue();
    }
    private static String key(int dim,int x,int y,int z){return dim+":"+x+":"+y+":"+z;}
    private static boolean matches(Map<String,WeakReference<Object>> evidence,Object world,Port p,int x,int z)throws Exception {
        WeakReference<Object> ref=evidence.get(key(p.dimension,x,p.y,z));
        Object saved=ref==null?null:ref.get();
        return saved!=null&&tile(world,x,p.y,z)==saved;
    }
    private static boolean loaded(Object world,int x,int y,int z)throws Exception {
        return Boolean.TRUE.equals(call(world,XYZ,new Object[]{x,y,z},"blockExists","func_72899_e"));
    }
    private static Object tile(Object world,int x,int y,int z)throws Exception {
        return call(world,XYZ,new Object[]{x,y,z},"getTileEntity","func_147438_o");
    }
    private static Object call(Object target,Class<?>[] types,Object[] args,String... names)throws Exception {
        for(String name:names){
            try{Method method=target.getClass().getMethod(name,types);return method.invoke(target,args);}
            catch(NoSuchMethodException absent){/* 尝试发行别名。 */}
        }
        throw new NoSuchMethodException(names[0]);
    }
}
