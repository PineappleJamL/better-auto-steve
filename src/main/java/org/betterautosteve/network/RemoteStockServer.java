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
import org.betterautosteve.inventory.GenericFluidPort.StorageSurvey;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.inventory.ServerStockReader;
import org.betterautosteve.inventory.InteractionReach;
import org.betterautosteve.client.RemoteWalking;
import org.betterautosteve.inventory.ServerItemTransfer;
import org.betterautosteve.inventory.ServerFluidTransfer;
import org.betterautosteve.network.RemoteProtocol.*;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import static org.betterautosteve.network.RemoteProtocol.field;

/** 仅注册在独立服务端。网络线程只移交请求，世界、会话和回复均由 END tick 拥有。 */
public final class RemoteStockServer {
    private final ArrayBlockingQueue<Request> inbox=new ArrayBlockingQueue<>(128);
    private final Map<Object,Session> sessions=new IdentityHashMap<>();
    private final Map<Object,Visit> visits=new IdentityHashMap<>();
    private boolean checkingPermission;
    private static final Class<?>[] XYZ={int.class,int.class,int.class};
    private static final class Request {
        final Object handler;
        final IMessage message;
        Request(Object handler,IMessage message){this.handler=handler;this.message=message;}
    }
    static final class Session {
        final long id;
        long last;
        final Object player,world;
        Permit permit;
        StorageSurvey survey;
        int surveySize;
        StorageSurvey survey(int flags){
            if(flags==0){return null;}
            if((flags&1)!=0){survey=new StorageSurvey();surveySize=0;}
            if(survey==null||++surveySize>4096){throw new IllegalStateException("整罐盘点已失效或超限");}
            return survey;
        }
        final RemoteWalking.Server walking=new RemoteWalking.Server();
        boolean accept(long session,long request){
            if(session!=id||request<=last){return false;}
            last=request;return true;
        }
        final Map<String,WeakReference<Object>> tiles=new LinkedHashMap<>();
        Session(long id,Object player,Object world){this.id=id;this.player=player;this.world=world;}
    }
    /** 许可仅在一次往返内有效。方块、任一半箱子或玩家改变时须重新发起任务。 */
    static final class Permit {
        final Move request;
        final Object first,second;
        final long start;
        Permit(Move request,Object first,Object second,long start){
            this.request=request;this.first=first;this.second=second;this.start=start;
        }
        boolean accepts(Move commit,Object tile,Object other,long now){
            return commit.valid()&&commit.commits(request)&&tile==first&&other==second&&now-start<=10000000000L;
        }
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
        RemoteProtocol.server(service::offer);
    }
    private void offer(Object handler,IMessage message){
        // 撤销尚在队列中的旧提交。已进入主线程的写入只能按实际回执结算。
        if(message instanceof Cancel||message instanceof Hello){
            inbox.removeIf(r->r.handler==handler&&(r.message instanceof Move||r.message instanceof RemoteWalking.Request)
                    &&(message instanceof Hello||cancelled((Cancel)message,r.message)));
        }
        inbox.offer(new Request(handler,message));
    }
    static boolean cancelled(Cancel cancel,IMessage pending){
        if(pending instanceof Move){return cancelled(cancel,(Move)pending);}
        RemoteWalking.Request walk=(RemoteWalking.Request)pending;
        return cancel.session==walk.session&&cancel.through>=walk.id;
    }
    static boolean cancelled(Cancel cancel,Move move){
        return cancel.session==move.target.session&&cancel.through>=move.target.requestId;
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
        if(checkingPermission||event.action!=PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK||event.useBlock==Event.Result.DENY){return;}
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
            if(session.player!=visit.player||session.world!=visit.world
                    ||!org.betterautosteve.client.ServerWindowIdentity.matches(current,field(visit.player,"inventory","field_71071_by"),
                            visit.world,visit.tile,event.x,event.y,event.z)
                    ||field(visit.player,"openContainer","field_71070_bA")!=current){return;}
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
            if(hello.version==RemoteProtocol.VERSION){sessions.put(handler,new Session(hello.session,player,field(player,"worldObj","field_70170_p")));}
            reply=new HelloReply(hello.session);
        }else{
            Session session=sessions.get(handler);
            if(session==null||session.player!=player||session.world!=field(player,"worldObj","field_70170_p")){return;}
            if(message instanceof Cancel){
                Cancel cancel=(Cancel)message;
                if(session.id==cancel.session&&cancel.through>=session.last){
                    session.permit=null;session.survey=null;session.walking.cancel();session.last=cancel.through;
                }
                return;
            }
            if(message instanceof RemoteWalking.Request){
                RemoteWalking.Request walk=(RemoteWalking.Request)message;
                if(!session.accept(walk.session,walk.id)){return;}
                session.permit=null;
                reply=walk.dimension==dimension(player)&&!Boolean.TRUE.equals(field(player,"isDead","field_70128_L"))
                        &&field(player,"inventoryContainer","field_71069_bz")==field(player,"openContainer","field_71070_bA")
                        &&field(field(player,"inventory","field_71071_by"),"itemStack","field_70457_g")==null
                        ?session.walking.handle(player,walk,coordinate(player,"posX","field_70165_t"),
                            coordinate(player,"posY","field_70163_u"),coordinate(player,"posZ","field_70161_v"))
                        :new RemoteWalking.Reply(walk);
            }else{
                Move move=message instanceof Move?(Move)message:null;
                Query query=move==null?(Query)message:move.target;
                if(!session.accept(query.session,query.requestId)){return;}
                session.walking.cancel();
                Permit prior=session.permit;session.permit=null;
                if(move==null){
                    StorageSurvey survey=query.valid()?session.survey(query.survey):null;
                    Snapshot snapshot=query.onSite?nearby(query,session,survey):read(query,player,session.tiles,survey);
                    if(!RemoteProtocol.fits(snapshot)){snapshot=new Snapshot(query,0,"库存回执超过协议容量");}
                    if(snapshot.status!=3&&((query.survey&4)!=0||snapshot.status!=1)){session.survey=null;}
                    reply=snapshot;
                }else{
                    session.survey=null;
                    reply=transfer(session,move,prior);
                    if(!RemoteProtocol.fits(reply)){reply=new Moved(move,0,"搬运回执超过协议容量，禁止重发");}
                }
            }
        }
        RemoteProtocol.network().getClass().getMethod("sendTo",IMessage.class,Class.forName("net.minecraft.entity.player.EntityPlayerMP"))
                .invoke(RemoteProtocol.network(),reply,player);
    }

    /** 领地监听器可能在上次开窗之后撤权。只发权限事件，不调用方块激活方法。 */
    private boolean allowed(Session session,Port p,Object first,Object second)throws Exception {
        Object player=session.player,world=session.world;
        int otherX=p.x+(p.axis==1?1:0),otherZ=p.z+(p.axis==2?1:0);
        int x=p.x,z=p.z;
        InteractionReach.Hit hit=InteractionReach.serverHit(player,x,p.y,z);
        if(hit==null&&second!=null){x=otherX;z=otherZ;hit=InteractionReach.serverHit(player,x,p.y,z);}
        if(hit==null){return false;}
        Class<?> type=Class.forName("net.minecraft.entity.player.EntityPlayer");
        Class<?> action=PlayerInteractEvent.Action.class;
        PlayerInteractEvent event;
        checkingPermission=true;
        try{
            event=(PlayerInteractEvent)Class.forName("net.minecraftforge.event.ForgeEventFactory").getMethod("onPlayerInteract",
                    type,action,int.class,int.class,int.class,int.class,Class.forName("net.minecraft.world.World"))
                    .invoke(null,player,PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK,x,p.y,z,hit.side,world);
        }finally{checkingPermission=false;}
        return !event.isCanceled()&&event.useBlock!=Event.Result.DENY
                &&field(player,"worldObj","field_70170_p")==world&&dimension(player)==p.dimension
                &&!Boolean.TRUE.equals(field(player,"isDead","field_70128_L"))
                &&field(player,"inventoryContainer","field_71069_bz")==field(player,"openContainer","field_71070_bA")
                &&field(field(player,"inventory","field_71071_by"),"itemStack","field_70457_g")==null
                &&loaded(world,p.x,p.y,p.z)&&tile(world,p.x,p.y,p.z)==first
                &&(second==null||loaded(world,otherX,p.y,otherZ)&&tile(world,otherX,p.y,otherZ)==second)
                &&hit.sameHit(InteractionReach.serverHit(player,x,p.y,z));
    }
    private Moved transfer(Session session,Move move,Permit prior){
        Object player=session.player,world=session.world;
        Port p=move.target.port;
        try{
            if(!move.valid()||dimension(player)!=p.dimension){return new Moved(move,0,"搬运端口或维度无效");}
            int x=p.x+(p.axis==1?1:0),z=p.z+(p.axis==2?1:0);
            if(!loaded(world,p.x,p.y,p.z)||p.axis!=0&&!loaded(world,x,p.y,z)){
                return new Moved(move,0,"搬运端口区块未加载");
            }
            Object first=tile(world,p.x,p.y,p.z),second=p.axis==0?null:tile(world,x,p.y,z);
            if(first==null||p.axis!=0&&second==null||field(player,"openContainer","field_71070_bA")
                    !=field(player,"inventoryContainer","field_71069_bz")
                    ||field(field(player,"inventory","field_71071_by"),"itemStack","field_70457_g")!=null
                    ||Boolean.TRUE.equals(field(player,"isDead","field_70128_L"))
                    ||!(move.target.kind==0?InteractionReach.canReach(player,p.endpoint()):InteractionReach.canReach(player,p.x,p.y,p.z))){
                return new Moved(move,0,"玩家、光标、默认容器或原生触及范围不符");
            }
            // 提交时必须重新获得当前 Forge 交互许可，不把历史开窗当成写入权限。
            if(move.permit==0){
                session.permit=new Permit(move,first,second,System.nanoTime());
                return new Moved(move,2,"");
            }
            if(prior==null||!prior.accepts(move,first,second,System.nanoTime())){
                return new Moved(move,0,"一次性搬运许可失效");
            }
            if(!allowed(session,p,first,second)){return new Moved(move,4,"服务器拒绝交互或目标在核验时变化");}
            // 客户端已经持久记录本动作。服务端同样在提交前保留可独立核对的玩家与端口证据。
            Moved reply=new Moved(move,1,"");
            ServerMoveJournal log=new ServerMoveJournal(field(player,"entityUniqueID","field_96093_i"),move);
            reply.moved=move.target.kind==0
                    ?ServerItemTransfer.move(player,p.endpoint(),move.identity,move.amount,move.deposit,move.acceptedTargetItems,move.target.automaticItemSide,log::beforeItem)
                    :ServerFluidTransfer.move(player,p.address(),move.identity,move.amount,move.deposit,move.reservedItems);
            if(reply.moved<0||reply.moved>move.amount){throw new IllegalStateException("搬运数量异常");}
            log.confirm(reply.moved);
            TransferObservation.capture(player,move,reply);
            return reply;
        }catch(ServerItemTransfer.Blocked|ServerFluidTransfer.Blocked blocked){
            return new Moved(move,4,blocked.getMessage());
        }catch(Exception|LinkageError error){
            String reason=error.getMessage();
            return new Moved(move,0,reason==null?"服务端无法核实搬运结果":reason.substring(0,Math.min(180,reason.length())));
        }
    }

    private Snapshot nearby(Query q,Session session,StorageSurvey survey){
        try{
            Port p=q.port;
            if(!q.valid()||q.kind==2||!q.onSite||dimension(session.player)!=p.dimension){
                return new Snapshot(q,0,"现场端口或维度无效");
            }
            int x=p.x+(p.axis==1?1:0),z=p.z+(p.axis==2?1:0);
            Object world=session.world;
            if(!loaded(world,p.x,p.y,p.z)||p.axis!=0&&!loaded(world,x,p.y,z)
                    ||!(q.kind==0?InteractionReach.canReach(session.player,p.endpoint())
                        :InteractionReach.canReach(session.player,p.x,p.y,p.z))){
                return new Snapshot(q,0,"现场端口未加载或角色尚不可触及");
            }
            Object first=tile(world,p.x,p.y,p.z),second=p.axis==0?null:tile(world,x,p.y,z);
            if(first==null||p.axis!=0&&second==null||!allowed(session,p,first,second)){
                return new Snapshot(q,0,"现场交互权限或目标已变化");
            }
            return observe(q,session.player,survey);
        }catch(ServerItemTransfer.Blocked blocked){return new Snapshot(q,4,blocked.getMessage());}
        catch(Exception|LinkageError error){return new Snapshot(q,0,"现场库存、接口或访问权限未确认");}
    }
    static Snapshot read(Query q,Object player,Map<String,WeakReference<Object>> evidence){
        return read(q,player,evidence,null);
    }
    private static Snapshot read(Query q,Object player,Map<String,WeakReference<Object>> evidence,StorageSurvey survey){
        try{
            Port p=q.port;
            if(q.onSite||!q.valid()||dimension(player)!=p.dimension){return new Snapshot(q,0,"端口或玩家维度已变化");}
            if(q.kind==2){
                Snapshot bag=new Snapshot(q,1,"");
                TransferObservation.readBag(player,p,bag.rows);
                return bag;
            }
            Object world=field(player,"worldObj","field_70170_p");
            int x=p.x+(p.axis==1?1:0),z=p.z+(p.axis==2?1:0);
            if(!loaded(world,p.x,p.y,p.z)||p.axis!=0&&!loaded(world,x,p.y,z)){
                return new Snapshot(q,3,"端口区块当前未加载，须到站核实");
            }
            if(!matches(evidence,world,p,p.x,p.z)&&(p.axis==0||!matches(evidence,world,p,x,z))){
                return new Snapshot(q,3,"本连接须先到站核实");
            }
            return observe(q,player,survey);
        }catch(org.betterautosteve.inventory.InventoryLogisticsAdapter.RemoteStockUnavailableException local){
            return new Snapshot(q,3,"该接口须到站核实");
        }catch(ServerItemTransfer.Blocked blocked){return new Snapshot(q,4,blocked.getMessage());}
        catch(Exception|LinkageError failed){return new Snapshot(q,0,"无法确认库存、布局或访问权限");}
    }
    private static Snapshot observe(Query q,Object player,StorageSurvey survey)throws Exception {
        Port p=q.port;
        Snapshot result=new Snapshot(q,1,"");
        if(q.kind==0){
            Map<String,Contents> contents=new LinkedHashMap<>();
            Map<Integer,Stack> stacks=new LinkedHashMap<>();
            java.util.List<Integer> outputs=new java.util.ArrayList<>(q.slots);
            if(!q.catalysts.isEmpty()){
                outputs.removeAll(new java.util.HashSet<>(q.catalysts));
                stacks.putAll(q.automaticItemSide?ServerStockReader.machine(player,p.endpoint(),q.catalysts,contents,q.onSite,true)
                        :ServerStockReader.catalyst(player,p.endpoint(),q.catalysts,q.onSite));
            }
            if(!outputs.isEmpty()){
                stacks.putAll(q.automaticItemSide?ServerStockReader.machine(player,p.endpoint(),outputs,contents,q.onSite,false)
                        :ServerStockReader.items(player,p.endpoint(),outputs,contents,q.onSite));
            }
            for(int slot:q.slots){
                Stack stack=stacks.get(slot);
                Row row=new Row(slot,stack.item,stack.count,stack.stackLimit,stack.slotLimit);
                row.contents=contents.get(stack.item);
                result.rows.add(row);
            }
        }else{
            if((q.survey&Query.OPTIONAL_FLUID)!=0){
                Object world=field(player,"worldObj","field_70170_p");
                if(!loaded(world,p.x,p.y,p.z)){return new Snapshot(q,0,"仓储区块已卸载");}
                Object owner=tile(world,p.x,p.y,p.z);
                if(owner==null){return new Snapshot(q,0,"仓储方块已变化");}
                // 只有已核准访问的普通容器可以没有流体接口。已登记的储罐和机器仍须完整核验。
                if(!Class.forName("net.minecraftforge.fluids.IFluidHandler").isInstance(owner)){return result;}
            }
            for(Tank tank:ServerStockReader.fluids(player,p.address(),q.input,q.onSite,survey)){
                result.fluids.add(new FluidRow(tank.identity,tank.amountMb,tank.capacityMb));
            }
        }
        return result;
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
