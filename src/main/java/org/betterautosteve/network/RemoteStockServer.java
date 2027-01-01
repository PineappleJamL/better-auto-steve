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
import org.betterautosteve.inventory.GenericFluidTransfer.Direction;
import java.util.List;
import org.betterautosteve.inventory.ServerStockReader;
import org.betterautosteve.inventory.InvalidStorageException;
import org.betterautosteve.inventory.NativeBlockAccess;
import org.betterautosteve.inventory.VanillaDoubleChest;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.inventory.InteractionReach;
import org.betterautosteve.client.RemoteWalking;
import org.betterautosteve.client.RemoteOpening;
import org.betterautosteve.client.RemoteConfigProbe;
import org.betterautosteve.client.RemoteMachine;
import org.betterautosteve.inventory.ServerItemTransfer;
import org.betterautosteve.inventory.ServerFluidTransfer;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.network.RemoteProtocol.*;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import static org.betterautosteve.network.RemoteProtocol.field;

/** 仅注册在独立服务端。网络线程只移交请求，世界、会话和回复均由 END tick 拥有。 */
public final class RemoteStockServer {
    private final ArrayBlockingQueue<Request> inbox=new ArrayBlockingQueue<>(128);
    private final Map<Object,Session> sessions=java.util.Collections.synchronizedMap(new IdentityHashMap<>());
    // 每个已握手连接至多一条撤销，独立于普通请求队列。网络线程不读取世界或修改批次。
    private final Map<Session,Cancel> cancellations=new LinkedHashMap<>();
    private void requestCancel(Object handler,Cancel cancel){
        synchronized(sessions){
            Session session=sessions.get(handler);
            if(session==null||session.id!=cancel.session){return;}
            Cancel prior=cancellations.get(session);
            if(prior==null||cancel.through>prior.through){
                cancellations.put(session,cancel);
            }else if(cancel.through==prior.through&&cancel.endRun){prior.endRun=true;}
        }
    }
    private void applyCancel(Session session){
        Cancel cancel;
        synchronized(sessions){cancel=cancellations.remove(session);}
        if(cancel!=null&&cancel.through>=session.last){
            session.permit=null;session.survey=null;session.walking.cancel();session.config.cancel(session.player,cancel.through);session.last=cancel.through;
            if(cancel.endRun){session.machines.cancel();session.dropInputs();session.scope=null;}
        }
    }
    private final RemoteMachine.Locks machineLocks=new RemoteMachine.Locks();
    private void detach(Object handler){
        Session prior;
        synchronized(sessions){
            prior=sessions.remove(handler);
            if(prior!=null){cancellations.remove(prior);}
        }
        if(prior!=null){prior.config.clear();prior.machines.cancel();}
        visits.remove(handler);
    }
    private final Map<Object,Visit> visits=new IdentityHashMap<>();
    private boolean checkingPermission;
    private static final Class<?>[] XYZ={int.class,int.class,int.class};
    private static final class Request {
        final Object handler;
        final IMessage message;
        Request(Object handler,IMessage message){this.handler=handler;this.message=message;}
    }
    private static final class InputProof {
        final Access access;
        final long request;
        final String identity;
        final int capacity;
        int amount;
        InputProof(Access access,long request,FluidRow row){
            this.access=access;this.request=request;identity=row.identity;
            capacity=row.separateInput?-row.capacity:row.capacity;amount=row.amount;
        }
    }
    static final class Session {
        // 预检仅记录弱引用。重查必须重新读证，旧执行权和本轮核对之间不能共用清理许可。
        private final Map<Port,InputProof> pendingInputs=new LinkedHashMap<>(),activeInputs=new LinkedHashMap<>();
        private RemoteScope activeScope;
        // 仅保留本轮已验证的试装需求及其隔离样本；不得用样本替代任何机器现货或仓储读取。
        private final Map<Long,BorrowProof> carrierNeeds=new LinkedHashMap<>();
        private static final class BorrowProof {
            final RemoteProtocol.CarrierNeed need;
            final Object sample;
            BorrowProof(RemoteProtocol.CarrierNeed need,Object sample){this.need=need;this.sample=sample;}
        }
        void rememberCarrier(RemoteProtocol.CarrierNeed need,Object sample){
            if(carrierNeeds.size()>=36){carrierNeeds.remove(carrierNeeds.keySet().iterator().next());}
            carrierNeeds.put(need.ticket,new BorrowProof(need,sample));
        }
        boolean permitsBorrow(Move move){
            BorrowProof proof=carrierNeeds.get(move.borrow.ticket);
            return proof!=null&&proof.need.same(move.borrow)&&canMerge(move.target.port)&&scope.permits(move.target);
        }
        void dropInputs(){carrierNeeds.clear();pendingInputs.clear();activeInputs.clear();activeScope=null;}
        void rememberInput(Query q,Snapshot snapshot,Access access){
            if(!q.verifyDisplaced||q.session!=id||snapshot.session!=id||snapshot.requestId!=q.requestId
                    ||snapshot.status!=1||snapshot.fluids.size()!=1||!q.input.equals(snapshot.fluids.get(0).identity)){return;}
            // 收货后的定向重查只更新本轮当前端点，不把新许可混入下次任务的预检。
            Map<Port,InputProof> proofs=pendingInputs;
            if(activeScope!=null){
                if(scope!=activeScope||access.generation!=scope.generation||last!=q.requestId||!scope.permits(q)){return;}
                proofs=activeInputs;
            }
            if(proofs.size()>=4096&&!proofs.containsKey(q.port)){proofs.remove(proofs.keySet().iterator().next());}
            proofs.put(q.port,new InputProof(access,q.requestId,snapshot.fluids.get(0)));
        }
        void beginInputs(long after){
            carrierNeeds.clear();
            activeScope=scope;
            activeInputs.clear();
            pendingInputs.forEach((point,proof)->{if(proof.request>after){activeInputs.put(point,proof);}});
            pendingInputs.clear();
        }
        boolean canMerge(Port p){
            return scope!=null&&scope==activeScope&&scope.dimension==p.dimension&&scope.world.equals(p.worldKey);
        }
        boolean permitsInput(Move move,Object tile){
            InputProof proof=activeInputs.get(move.target.port);
            return proof!=null&&tile!=null&&proof.access.first.get()==tile&&move.identity.equals(proof.identity)
                    &&move.expectedInputAmount==proof.amount&&move.cleanupCapacity==proof.capacity;
        }
        void inputMoved(Move move,long amount){
            InputProof proof=activeInputs.get(move.target.port);
            if(proof==null){return;}
            if(move.expectedInputAmount==0||amount>=proof.amount){activeInputs.remove(move.target.port);}
            else{proof.amount-=Math.toIntExact(amount);}
        }
        final long id;
        long last;
        final Object player,world;
        Permit permit;
        RemoteScope scope;
        StorageSurvey survey;
        int surveySize;
        StorageSurvey survey(int flags){
            if(flags==0){return null;}
            if((flags&1)!=0){survey=new StorageSurvey();surveySize=0;}
            if(survey==null||++surveySize>4096){throw new IllegalStateException("整罐盘点已失效或超限");}
            return survey;
        }
        void finishSurvey(Query query,Snapshot snapshot){
            // 已确认失效的仓储没有发布库存。保留其它已核实罐的去重证据，直到本次整罐盘点结束。
            if(snapshot.status!=3&&((query.survey&4)!=0||snapshot.status!=1&&snapshot.status!=Snapshot.INVALID_STORE)){
                survey=null;
            }
        }
        final RemoteMachine.Server machines;
        final RemoteWalking.Server walking=new RemoteWalking.Server();
        final RemoteConfigProbe.Server config=new RemoteConfigProbe.Server();
        boolean accept(long session,long request){
            if(session!=id||request<=last){return false;}
            last=request;return true;
        }
        final Map<String,Access> tiles=new LinkedHashMap<>();
        void remember(int dim,int x,int y,int z,Access access){
            String at=key(dim,x,y,z);
            tiles.remove(at);
            if(tiles.size()>=4096){tiles.remove(tiles.keySet().iterator().next());}
            access.generation=scope==null?null:scope.generation;
            tiles.put(at,access);
        }
        Session(long id,Object player,Object world){this(id,player,world,new RemoteMachine.Locks());}
        Session(long id,Object player,Object world,RemoteMachine.Locks locks){
            this.id=id;this.player=player;this.world=world;machines=new RemoteMachine.Server(locks);
        }
    }
    /** 物理对象和本连接到站证据分开。远读不会产生到站证据、写许可或库存缓存。 */
    static final class Access {
        final int axis;
        final WeakReference<Object> first,second;
        final boolean onSite;
        private Object generation;
        Access(int axis,Object first,Object second){this(axis,first,second,true);}
        Access(int axis,Object first,Object second,boolean onSite){
            this.onSite=onSite;
            this.axis=axis;this.first=new WeakReference<>(first);this.second=new WeakReference<>(second);
        }
        boolean matches(Object world,Port p)throws Exception {
            Object a=first.get(),b=second.get();
            int x=p.x+(axis==1?1:0),z=p.z+(axis==2?1:0);
            return a!=null&&(axis==0||b!=null)&&loaded(world,p.x,p.y,p.z)&&(axis==0||loaded(world,x,p.y,z))
                    &&tile(world,p.x,p.y,p.z)==a&&(axis==0||tile(world,x,p.y,z)==b);
        }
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
            inbox.removeIf(r->r.handler==handler&&(r.message instanceof Move||r.message instanceof ServerCraft||r.message instanceof RemoteOpening.Request
                    ||r.message instanceof RemoteConfigProbe.Query||r.message instanceof RemoteMachine.Request||r.message instanceof RemoteWalking.Request)
                    &&(message instanceof Hello||cancelled((Cancel)message,r.message)));
        }
        if(message instanceof Cancel){requestCancel(handler,(Cancel)message);return;}
        inbox.offer(new Request(handler,message));
    }
    static boolean cancelled(Cancel cancel,IMessage pending){
        if(pending instanceof Move){return cancelled(cancel,(Move)pending);}
        if(pending instanceof ServerCraft){
            ServerCraft craft=(ServerCraft)pending;
            return cancel.session==craft.session&&cancel.through>=craft.id;
        }
        if(pending instanceof RemoteOpening.Request){
            RemoteOpening.Request request=(RemoteOpening.Request)pending;
            return cancel.session==request.session&&cancel.through>=request.id;
        }
        if(pending instanceof RemoteConfigProbe.Query){
            RemoteConfigProbe.Query request=(RemoteConfigProbe.Query)pending;
            return cancel.session==request.session&&cancel.through>=request.id;
        }
        if(pending instanceof RemoteMachine.Request){
            RemoteMachine.Request request=(RemoteMachine.Request)pending;
            return cancel.session==request.session&&cancel.through>=request.id;
        }
        RemoteWalking.Request walk=(RemoteWalking.Request)pending;
        return cancel.session==walk.session&&cancel.through>=walk.id;
    }
    static boolean cancelled(Cancel cancel,Move move){
        return cancel.session==move.target.session&&cancel.through>=move.target.requestId;
    }
    @SubscribeEvent public void dimensionChanged(PlayerEvent.PlayerChangedDimensionEvent event){leave(event);}
    @SubscribeEvent public void respawn(PlayerEvent.PlayerRespawnEvent event){leave(event);}
    @SubscribeEvent public void logout(PlayerEvent.PlayerLoggedOutEvent event){leave(event);}
    private void leave(PlayerEvent event){
        try{
            Object handler=field(field(event,"player"),"playerNetServerHandler","field_71135_a");
            detach(handler);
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
            if(session.player!=visit.player||session.world!=visit.world){return;}
            Endpoint at=Endpoint.inventory("visit",dimension(visit.player),event.x,event.y,event.z,27,0,-1);
            VanillaDoubleChest pair=VanillaDoubleChest.find(visit.world,visit.tile,at);
            if(!org.betterautosteve.client.ServerWindowIdentity.matches(current,field(visit.player,"inventory","field_71071_by"),
                    visit.tile,pair)||field(visit.player,"openContainer","field_71070_bA")!=current){return;}
            if(pair!=null){at=pair.anchor;}
            session.remember(at.dimension,at.x,at.y,at.z,pair==null?new Access(0,visit.tile,null)
                    :new Access(at.doubleChestAxis,pair.first,pair.second));
        }catch(Exception|LinkageError ignored){/* 不保留任何推测的授权。 */}
    }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event){
        if(event.phase!=TickEvent.Phase.END){return;}
        for(int remaining=128;remaining>0;remaining--){
            Session next;
            synchronized(sessions){
                if(cancellations.isEmpty()){break;}
                next=cancellations.keySet().iterator().next();
            }
            applyCancel(next);
        }
        // 无新请求时，已关闭窗口和分步仓储核验的凭据也必须按时失效。
        sessions.forEach((handler,session)->session.config.tick(session.player));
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
            detach(handler);
            if(hello.version==RemoteProtocol.VERSION){sessions.put(handler,new Session(hello.session,player,field(player,"worldObj","field_70170_p"),machineLocks));}
            reply=new HelloReply(hello.session);
        }else{
            Session session=sessions.get(handler);
            if(session==null||session.player!=player||session.world!=field(player,"worldObj","field_70170_p")){detach(handler);return;}
            applyCancel(session);
            if(message instanceof RemoteScope.Packet){
                RemoteScope.Packet page=(RemoteScope.Packet)message;
                if(!session.accept(page.session,page.id)){return;}
                Snapshot receipt=new Snapshot();receipt.session=page.session;receipt.requestId=page.id;receipt.reason="";
                try{
                    if(page.index==0){
                        session.permit=null;session.survey=null;session.walking.cancel();session.machines.cancel();session.config.clear();
                        session.dropInputs();session.scope=new RemoteScope(page.world,page.dimension);
                    }
                    if(session.scope==null||page.dimension!=dimension(player)){throw new IllegalStateException();}
                    session.scope.accept(page);receipt.status=1;
                }catch(IllegalStateException invalid){
                    session.scope=null;receipt.status=0;receipt.reason="盘点范围不完整或维度已变化";
                }
                reply=receipt;
            }else if(message instanceof ServerCraft){
                ServerCraft craft=(ServerCraft)message;
                if(!session.accept(craft.session,craft.id)){return;}
                session.permit=null;session.survey=null;session.walking.cancel();
                reply=craft.handle(player,session.world,(port,first)->allowed(session,port,first,null));
            }else if(message instanceof RemoteOpening.Request){
                RemoteOpening.Request request=(RemoteOpening.Request)message;
                if(!session.accept(request.session,request.id)){return;}
                session.permit=null;session.walking.cancel();
                checkingPermission=true;
                try{reply=session.config.open(player,session.world,request);}
                finally{checkingPermission=false;}
            }else if(message instanceof RemoteConfigProbe.Query){
                RemoteConfigProbe.Query request=(RemoteConfigProbe.Query)message;
                if(!session.accept(request.session,request.id)){return;}
                session.permit=null;session.survey=null;session.walking.cancel();
                // 配置核验发布的权限事件不能被记成玩家原生右键到站。
                checkingPermission=true;
                try{reply=session.config.handle(player,session.world,request);}
                finally{checkingPermission=false;}
            }else if(message instanceof RemoteMachine.Request){
                RemoteMachine.Request request=(RemoteMachine.Request)message;
                if(!session.accept(request.session,request.id)){return;}
                session.permit=null;session.walking.cancel();
                reply=request.dimension==dimension(player)&&!Boolean.TRUE.equals(field(player,"isDead","field_70128_L"))
                        &&field(player,"inventoryContainer","field_71069_bz")==field(player,"openContainer","field_71070_bA")
                        &&field(field(player,"inventory","field_71071_by"),"itemStack","field_70457_g")==null
                        ?session.machines.handle(player,session.world,request,(x,y,z,write)->{
                            if(!loaded(session.world,x,y,z)){return false;}
                            Object first=tile(session.world,x,y,z);
                            Port p=new Port();p.x=x;p.y=y;p.z=z;p.dimension=request.dimension;
                            return first!=null&&allowed(session,p,first,null);
                        }):new RemoteMachine.Reply(request);
            }else if(message instanceof RemoteWalking.Request){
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
                    Snapshot snapshot;
                    if((query.kind==0||query.kind==1)&&(!query.valid()||session.scope==null||!session.scope.permits(query))){
                        snapshot=new Snapshot(query,0,"端口或槽位不在本轮盘点范围内");
                    }else if(query.kind==3){
                        snapshot=new Snapshot(query,0,"端口复核请求无效");
                        if(query.valid()&&query.port.dimension==dimension(player)){
                            snapshot.status=org.betterautosteve.client.RemoteBinding.inspect(player,session.world,query,snapshot);
                        }
                    }else if(query.onSite){
                        snapshot=nearby(query,session,survey);
                    }else{
                        Class<?> type=Class.forName("net.minecraft.entity.player.EntityPlayer");
                        snapshot=read(query,session,type,(q,access)->
                                observe(q,player,survey,type,access.onSite?access.first.get():null),
                                access->remoteAllowed(session,query.port,access,type));
                    }
                    if(!RemoteProtocol.fits(snapshot)){snapshot=new Snapshot(query,0,"库存回执超过协议容量");}
                    session.finishSurvey(query,snapshot);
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
        InteractionReach.Hit hit=InteractionReach.taskHit(player,x,p.y,z,null);
        if(hit==null&&p.axis!=0){x=otherX;z=otherZ;hit=InteractionReach.taskHit(player,x,p.y,z,null);}
        if(hit==null){return false;}
        return interactAllowed(player,world,Class.forName("net.minecraft.entity.player.EntityPlayer"),x,p.y,z,hit.side)
                &&field(player,"worldObj","field_70170_p")==world&&dimension(player)==p.dimension
                &&!Boolean.TRUE.equals(field(player,"isDead","field_70128_L"))
                &&field(player,"inventoryContainer","field_71069_bz")==field(player,"openContainer","field_71070_bA")
                &&field(field(player,"inventory","field_71071_by"),"itemStack","field_70457_g")==null
                &&loaded(world,p.x,p.y,p.z)&&tile(world,p.x,p.y,p.z)==first
                &&(p.axis==0||loaded(world,otherX,p.y,otherZ)&&tile(world,otherX,p.y,otherZ)==second)
                &&hit.sameHit(InteractionReach.taskHit(player,x,p.y,z,null));
    }
    // 只发布权限事件，不激活方块。双箱两半均须通过独立的领地及事件检查。
    private boolean interactAllowed(Object player,Object world,Class<?> type,int x,int y,int z,int side)throws Exception {
        checkingPermission=true;
        try{
            PlayerInteractEvent event=(PlayerInteractEvent)Class.forName("net.minecraftforge.event.ForgeEventFactory")
                    .getMethod("onPlayerInteract",type,PlayerInteractEvent.Action.class,int.class,int.class,int.class,
                            int.class,Class.forName("net.minecraft.world.World"))
                    .invoke(null,player,PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK,x,y,z,side,world);
            return !event.isCanceled()&&event.useBlock!=Event.Result.DENY;
        }finally{checkingPermission=false;}
    }
    private boolean remoteAllowed(Session session,Port p,Access access,Class<?> type)throws Exception {
        Object player=session.player,world=session.world;
        int side=p.side<0?1:p.side;
        // 无实体时不建立访问凭据，事件后仍由 missing 复核原位置和双箱两半。
        int axis=access==null?p.axis:access.axis;
        for(int half=0;half<=(axis==0?0:1);half++){
            int x=p.x+(axis==1?half:0),z=p.z+(axis==2?half:0);
            if((access==null?!loaded(world,x,p.y,z):!access.matches(world,p))||!interactAllowed(player,world,type,x,p.y,z,side)
                    ||field(player,"worldObj","field_70170_p")!=world||dimension(player)!=p.dimension
                    ||Boolean.TRUE.equals(field(player,"isDead","field_70128_L"))
                    ||field(player,"inventoryContainer","field_71069_bz")!=field(player,"openContainer","field_71070_bA")
                    ||field(field(player,"inventory","field_71071_by"),"itemStack","field_70457_g")!=null){return false;}
        }
        return access==null||access.matches(world,p);
    }
    // 合并只涉及本轮已核验的玩家背包。准备与提交绑定同一背包实例，不读取或操作原动作的机器。
    static Moved merge(Session session,Move move,Permit prior){
        Object player=session.player;
        Port p=move.target.port;
        try{
            Object inventory=field(player,"inventory","field_71071_by");
            Object container=field(player,"inventoryContainer","field_71069_bz");
            if(!move.valid()||move.target.kind!=2||move.target.session!=session.id
                    ||!session.canMerge(p)||inventory==null||container==null||field(player,"worldObj","field_70170_p")!=session.world
                    ||dimension(player)!=p.dimension||Boolean.TRUE.equals(field(player,"isDead","field_70128_L"))
                    ||field(player,"openContainer","field_71070_bA")!=container||field(inventory,"itemStack","field_70457_g")!=null){
                return new Moved(move,4,"主背包或本轮合并条件已变化");
            }
            if(move.permit==0){
                session.permit=new Permit(move,player,inventory,System.nanoTime());
                return new Moved(move,2,"");
            }
            if(prior==null||!prior.accepts(move,player,inventory,System.nanoTime())){
                return new Moved(move,4,"本轮空载体合并许可已失效");
            }
            ServerMoveJournal log=new ServerMoveJournal(field(player,"entityUniqueID","field_96093_i"),move);
            Moved reply=new Moved(move,1,"");
            reply.moved=ServerFluidTransfer.mergeEmptyCarriers(player,p.worldKey,p.dimension)>0?1:0;
            TransferObservation.readBag(player,p,reply.bag);
            log.confirm(reply.moved);
            return reply;
        }catch(Exception|LinkageError error){
            return new Moved(move,0,"空载体合并结果未确认，禁止重发");
        }
    }
    // 只允许明确未写入的暂存拒绝和缺位返回背包。终读或日志失败不能换仓重试。
    private static Moved skipped(Session session,Move move,ServerMoveJournal log,int status,Exception cause)throws Exception {
        if(log.hasItemIntent()){throw new IllegalStateException("物品写后结果未确认",cause);}
        Port p=move.target.port;
        Moved reply=new Moved(move,status,cause.getMessage());
        if(cause instanceof ServerFluidTransfer.NoSpace){reply.keepSlot=((ServerFluidTransfer.NoSpace)cause).keepSlot;}
        TransferObservation.readBag(session.player,p,reply.bag);
        log.confirm(0);
        session.machines.moved(p.x,p.y,p.z,move.deposit,0);
        return reply;
    }
    // 注液可能合并多栈空载体。槽位会改变，物品身份和总量必须与联合事务完成时完全一致。
    static void verifyCarrierTotals(List<Stack> expected,List<Row> actual){
        if(expected.size()!=36||actual.size()!=36){throw new IllegalStateException("载体背包布局改变");}
        Map<String,Long> counts=new LinkedHashMap<>();
        for(Stack item:expected){if(item.count>0){counts.merge(item.item,(long)item.count,Math::addExact);}}
        for(Row row:actual){if(row.count>0){counts.merge(row.item,-(long)row.count,Math::addExact);}}
        if(counts.values().stream().anyMatch(n->n!=0)){throw new IllegalStateException("合堆后载体或背包数量已改变");}
    }
    private static boolean matches(Stack stack,Row row){
        return stack.count==row.count&&stack.stackLimit==row.stackLimit&&stack.slotLimit==row.slotLimit
                &&java.util.Objects.equals(stack.item,row.item);
    }
    private Moved transfer(Session session,Move move,Permit prior){
        Object player=session.player,world=session.world;
        Port p=move.target.port;
        try{
            if(!move.valid()||dimension(player)!=p.dimension){return new Moved(move,0,"搬运端口或维度无效");}
            if(move.target.kind==2){return merge(session,move,prior);}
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
            if(move.borrow!=null&&!session.permitsBorrow(move)){
                return new Moved(move,4,"借用位置不在本轮共享仓储");
            }
            if(move.expectedInputAmount>0&&!session.permitsInput(move,first)){
                return new Moved(move,4,"本轮原输入罐的取回凭据已失效");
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
            session.machines.beforeMove(move);
            if(move.outputCapacity>0){
                org.betterautosteve.inventory.OutputTankRead.verify(player,p.address(),move.identity,move.amount,move.outputCapacity);
            }
            if(move.cleanupCapacity!=0){
                Tank tank=ServerStockReader.cleanup(player,p.address(),move.cleanupCapacity<0,true);
                if(tank.capacityMb!=Math.abs(move.cleanupCapacity)||tank.amountMb!=(move.expectedInputAmount>0?move.expectedInputAmount:move.amount)||!move.identity.equals(tank.identity)){
                    return new Moved(move,4,"输入罐异液或绑定容量已变化");
                }
            }
            Moved reply=new Moved(move,1,"");
            List<Stack> converted=null;
            ServerMoveJournal log=new ServerMoveJournal(field(player,"entityUniqueID","field_96093_i"),move);
            if(move.bagSlot>=0){
                try{
                    reply.moved=ServerItemTransfer.stow(player,p.endpoint(),move.identity,move.amount,move.bagSlot,
                            move.bagCount,move.bagTotal,log::beforeItem);
                }catch(ServerItemTransfer.Blocked denied){
                    return skipped(session,move,log,5,denied);
                }
            }else{
                try{
                    if(move.target.kind==1){
                        Direction direction=move.cleanupCapacity<0?Direction.SEPARATE_INPUT_TANK_TO_CARRIER:
                                move.cleanupCapacity>0?Direction.INPUT_TANK_TO_CARRIER:
                                move.deposit?Direction.CARRIER_TO_TANK:Direction.TANK_TO_CARRIER;
                        List<Row> before=new java.util.ArrayList<>();
                        ServerFluidTransfer.Recovery recovery=new ServerFluidTransfer.Recovery(
                                ()->TransferObservation.readBag(player,p,before),
                                move.outputCapacity==0&&session.machines.collectingFluid());
                        GenericFluidTransfer.Result result=ServerFluidTransfer.transfer(player,p.address(),move.identity,move.amount,
                                direction,move.reservedItems,move.expectedInputAmount,move.cleanupCapacity,recovery);
                        if(recovery.exchanged!=null){
                            Moved exchanged=new Moved(move,RemoteProtocol.EXCHANGED,"");
                            TransferObservation.readBag(player,p,exchanged.bag);
                            verifyCarrierTotals(recovery.exchanged.operationBefore,before);
                            verifyCarrierTotals(recovery.exchanged.backpackAfter,exchanged.bag);
                            for(int index=0;index<36;index++){
                                Stack original=recovery.exchanged.operationBefore.get(index);
                                Stack actual=recovery.exchanged.backpackAfter.get(index);
                                if(!matches(original,before.get(index))||!matches(actual,exchanged.bag.get(index))){
                                    throw new IllegalStateException("换装回执与背包实际槽位不一致");
                                }
                                if(!original.sameValue(actual)){exchanged.changedBefore.add(before.get(index));}
                            }
                            log.confirm(0);session.machines.moved(p.x,p.y,p.z,move.deposit,0);
                            return exchanged;
                        }
                        if(recovery.maximum>0){
                            Moved need=skipped(session,move,log,RemoteProtocol.NEED_CARRIER,
                                    new IllegalStateException("缺少兼容流体载体"));
                            need.need=new RemoteProtocol.CarrierNeed(move.identity,recovery.maximum,recovery.tail,move.target.requestId);
                            session.rememberCarrier(need.need,recovery.sample());
                            return need;
                        }
                        if(result!=null){
                            converted=result.backpackAfter;
                            reply.moved=result.actualMb;
                            reply.carrierFrom=result.operationBefore.get(result.request.sourceSlot).item;
                            reply.carrierTo=result.request.carrierAfter.item;
                        }
                    }else{
                        if(move.borrow!=null&&!ServerFluidTransfer.acceptsBorrow(player,p.endpoint(),move.identity,
                                move.borrow.identity,move.borrow.maximum,move.borrow.tail,
                                session.carrierNeeds.get(move.borrow.ticket).sample)){
                            return skipped(session,move,log,RemoteProtocol.BORROW_REJECTED,
                                    new IllegalStateException("本仓位空容器不能按量填排"));
                        }
                        reply.moved=move.inputCleanup
                            ?ServerItemTransfer.cleanup(player,p.endpoint(),move.identity,move.amount,log::beforeItem)
                            :ServerItemTransfer.move(player,p.endpoint(),move.identity,move.amount,move.deposit,move.acceptedTargetItems,
                                    move.target.automaticItemSide,log::beforeItem);
                    }
                }catch(ServerItemTransfer.NoSpace|ServerFluidTransfer.NoSpace unable){
                    return skipped(session,move,log,RemoteProtocol.NO_SPACE,unable);
                }
            }
            if(reply.moved<0||reply.moved>move.amount){throw new IllegalStateException("搬运数量异常");}
            log.confirm(reply.moved);
            session.machines.moved(p.x,p.y,p.z,move.deposit,reply.moved);
            if(move.borrow!=null&&reply.moved>0){session.carrierNeeds.remove(move.borrow.ticket);}
            if(move.target.kind==1&&reply.moved>0){session.inputMoved(move,reply.moved);}
            TransferObservation.capture(player,move,reply);
            if(converted!=null){verifyCarrierTotals(converted,reply.bag);}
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
            if(!q.valid()||q.kind>=2||!q.onSite||dimension(session.player)!=p.dimension){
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
            if(!allowed(session,p,first,second)){
                return new Snapshot(q,0,"现场交互权限或目标已变化");
            }
            if(first==null||p.axis!=0&&second==null){
                return missing(q,session,Class.forName("net.minecraft.entity.player.EntityPlayer"),p.axis,first,second);
            }
            return observeNearby(q,session,survey,new Access(p.axis,first,second),
                    Class.forName("net.minecraft.entity.player.EntityPlayer"));
        }catch(ServerItemTransfer.Blocked blocked){return new Snapshot(q,4,blocked.getMessage());}
        catch(Exception|LinkageError error){return new Snapshot(q,0,"现场库存、接口或访问权限未确认");}
    }
    // 仅由已通过触及和 Forge 许可的到站路径调用。读取期间若更换方块，不发布结果也不记录。
    static Snapshot observeNearby(Query q,Session session,StorageSurvey survey,Access access,Class<?> playerType)throws Exception {
        Snapshot result;
        try{result=observe(q,session.player,survey,playerType,null);}
        catch(InvalidStorageException invalid){
            if(!access.matches(session.world,q.port)||!permitted(session.world,session.player,playerType,q.port,access.axis)
                    ||!access.matches(session.world,q.port)){return new Snapshot(q,0,"现场核验期间目标或访问权限已变化");}
            return invalidStore(q,invalid.getMessage());
        }
        Port p=q.port;
        if(result.status==1){
            if(!access.matches(session.world,p)){return new Snapshot(q,0,"现场核验期间目标已变化");}
            session.remember(p.dimension,p.x,p.y,p.z,access);
            session.rememberInput(q,result,access);
        }
        return result;
    }
    private static Snapshot invalidStore(Query q,String reason){
        boolean source=!q.automaticItemSide&&!q.inputCleanup&&q.catalysts.isEmpty()&&q.input==null;
        return new Snapshot(q,source?Snapshot.INVALID_STORE:0,reason);
    }
    private static Snapshot missing(Query q,Session session,Class<?> playerType,int axis,Object first,Object second)throws Exception {
        Port p=q.port;
        Object world=session.world;
        int x=p.x+(axis==1?1:0),z=p.z+(axis==2?1:0);
        if(permitted(world,session.player,playerType,p,axis)
                &&(first==null?InvalidStorageException.noTileExpected(world,p.x,p.y,p.z)
                    :axis!=0&&second==null&&InvalidStorageException.noTileExpected(world,x,p.y,z))
                &&field(session.player,"worldObj","field_70170_p")==world&&dimension(session.player)==p.dimension
                &&permitted(world,session.player,playerType,p,axis)
                &&loaded(world,p.x,p.y,p.z)&&tile(world,p.x,p.y,p.z)==first
                &&(axis==0||loaded(world,x,p.y,z)&&tile(world,x,p.y,z)==second)){
            return invalidStore(q,"已配置目标不存在");
        }
        return new Snapshot(q,0,"目标实体、区块或访问权限未确认");
    }
    interface Inspection {Snapshot read(Query query,Access access)throws Exception;}
    interface Permission {boolean allowed(Access access)throws Exception;}
    static Snapshot read(Query q,Session session,StorageSurvey survey,Class<?> playerType){
        return read(q,session,playerType,(query,access)->observe(query,session.player,survey,playerType,
                access.onSite?access.first.get():null));
    }
    static Snapshot read(Query q,Session session,Class<?> playerType,Inspection inspection){
        return read(q,session,playerType,inspection,access->permitted(session.world,session.player,playerType,q.port,
                access==null?q.port.axis:access.axis));
    }
    static Snapshot read(Query q,Session session,Class<?> playerType,Inspection inspection,Permission permission){
        Object player=session.player,world=session.world;
        Port p=q.port;
        try{
            if(q.onSite||!q.valid()||session.id!=q.session){return new Snapshot(q,0,"无效的库存请求");}
            if(dimension(player)!=p.dimension||field(player,"worldObj","field_70170_p")!=world){
                session.tiles.clear();return new Snapshot(q,0,"端口或玩家维度已变化");
            }
            if(q.kind==2||q.kind==4){
                if(q.kind==4){session.machines.cancel();session.config.clear();session.permit=null;session.survey=null;session.activeInputs.clear();session.activeScope=null;}
                Snapshot bag=new Snapshot(q,1,"");
                TransferObservation.readBag(player,p,bag.rows);
                if(q.kind==4){session.beginInputs(q.surveyAfter);}
                return bag;
            }
            if(q.kind!=0&&q.kind!=1){return new Snapshot(q,0,"无效的盘点类型");}
            // 取出后只在本次完整核验成功时放回。撤权、换块、卸载和异常都会令旧凭据失效。
            Access access=session.tiles.remove(key(p.dimension,p.x,p.y,p.z));
            boolean current=access!=null&&access.generation==(session.scope==null?null:session.scope.generation);
            // 新任务只复用同一物理目标的现场证据。旧任务远读、旧双箱布局都不能约束新配置。
            if(!current&&access!=null&&(!access.onSite||access.axis!=p.axis)){access=null;}
            int axis=current&&(q.survey&Query.OPTIONAL_FLUID)!=0?access.axis:p.axis;
            int x=p.x+(axis==1?1:0),z=p.z+(axis==2?1:0);
            if(!loaded(world,p.x,p.y,p.z)||axis!=0&&!loaded(world,x,p.y,z)){
                return new Snapshot(q,3,"目标区块未加载，需要靠近核实");
            }
            if(!permitted(world,player,playerType,p,axis)){
                return new Snapshot(q,0,"领地或世界规则拒绝读取仓储");
            }
            if(access!=null&&(access.axis!=axis||!access.matches(world,p))){
                if(current){return new Snapshot(q,0,"盘点目标或双箱配对已变化");}
                access=null;
            }
            if(access==null){
                if(!loaded(world,p.x,p.y,p.z)||axis!=0&&!loaded(world,x,p.y,z)){
                    return new Snapshot(q,0,"盘点期间区块已卸载");
                }
                Object first=tile(world,p.x,p.y,p.z);
                Object second=axis==0||!loaded(world,x,p.y,z)?null:tile(world,x,p.y,z);
                if(first==null||axis!=0&&second==null){
                    if(!permission.allowed(null)){return new Snapshot(q,0,"服务器拒绝盘点或目标在核验时变化");}
                    return missing(q,session,playerType,axis,first,second);
                }
                access=new Access(axis,first,second,false);
            }
            if(!permission.allowed(access)){return new Snapshot(q,0,"服务器拒绝盘点或目标在核验时变化");}
            Snapshot result;
            try{result=inspection.read(q,access);}
            catch(InvalidStorageException invalid){result=invalidStore(q,invalid.getMessage());}
            if(result.status!=1&&result.status!=Snapshot.INVALID_STORE){return result;}
            if(!access.matches(world,p)||!permitted(world,player,playerType,p,axis)
                    ||field(player,"worldObj","field_70170_p")!=world||dimension(player)!=p.dimension
                    ||!access.matches(world,p)){return new Snapshot(q,0,"盘点期间目标或访问权限已变化");}
            if(result.status==Snapshot.INVALID_STORE){return result;}
            session.remember(p.dimension,p.x,p.y,p.z,access);
            session.rememberInput(q,result,access);
            return result;
        }catch(ServerStockReader.SiteRequired local){
            return new Snapshot(q,3,"该接口须到站核实");
        }catch(org.betterautosteve.inventory.InventoryLogisticsAdapter.RemoteStockUnavailableException denied){
            return new Snapshot(q,0,denied.getMessage());
        }catch(ServerItemTransfer.Blocked blocked){return new Snapshot(q,4,blocked.getMessage());}
        catch(Exception|LinkageError failed){return new Snapshot(q,0,"无法确认库存、布局或访问权限");}
    }
    private static boolean permitted(Object world,Object player,Class<?> type,Port p,int axis)throws Exception {
        int x=p.x+(axis==1?1:0),z=p.z+(axis==2?1:0);
        return NativeBlockAccess.allowed(world,player,type,p.x,p.y,p.z)
                &&(axis==0||loaded(world,x,p.y,z)&&NativeBlockAccess.allowed(world,player,type,x,p.y,z));
    }
    private static Snapshot observe(Query q,Object player,StorageSurvey survey,Class<?> playerType,Object visited)throws Exception {
        Port p=q.port;
        Snapshot result=new Snapshot(q,1,"");
        if(q.kind==0){
            Map<String,Contents> contents=new LinkedHashMap<>();
            java.util.Set<String> emptyCarriers=new java.util.HashSet<>();
            Map<Integer,Stack> stacks=new LinkedHashMap<>();
            org.betterautosteve.inventory.GenericInventoryPort port=ServerStockReader.itemPort(player,p.worldKey,q.onSite,visited);
            java.util.List<Integer> outputs=new java.util.ArrayList<>(q.slots);
            if(q.inputCleanup){
                result.nativeCleanup=ServerStockReader.nativeCleanup(port,p.endpoint());
                stacks.putAll(ServerStockReader.machine(port,p.endpoint(),q.slots,contents,result.nativeCleanup));
                outputs.clear();
            }
            if(!q.catalysts.isEmpty()){
                outputs.removeAll(new java.util.HashSet<>(q.catalysts));
                stacks.putAll(q.automaticItemSide?ServerStockReader.machine(port,p.endpoint(),q.catalysts,contents,true)
                        :ServerStockReader.catalyst(port,p.endpoint(),q.catalysts));
            }
            if(!outputs.isEmpty()){
                stacks.putAll(q.automaticItemSide?ServerStockReader.machine(port,p.endpoint(),outputs,contents,false)
                        :ServerStockReader.items(port,p.endpoint(),outputs,contents,emptyCarriers));
            }
            for(int slot:q.slots){
                Stack stack=stacks.get(slot);
                Row row=new Row(slot,stack.item,stack.count,stack.stackLimit,stack.slotLimit);
                row.contents=contents.get(stack.item);row.emptyCarrier=emptyCarriers.contains(stack.item);
                result.rows.add(row);
            }
        }else{
            if((q.survey&Query.OPTIONAL_FLUID)!=0){
                Object world=field(player,"worldObj","field_70170_p");
                if(!loaded(world,p.x,p.y,p.z)){return new Snapshot(q,0,"仓储区块已卸载");}
                Object owner=tile(world,p.x,p.y,p.z);
                if(owner==null){return new Snapshot(q,0,"仓储方块已变化");}
                // 只有已核准访问的普通容器可以没有流体接口。已登记的储罐和机器仍须完整核验。
                if(!Class.forName("net.minecraftforge.fluids.IFluidHandler").isInstance(owner)){
                    // 无流体接口时不会进入流体读取器，现场和远端都必须重查领地许可。
                    return NativeBlockAccess.allowed(world,player,playerType,p.x,p.y,p.z)?result
                            :new Snapshot(q,0,"领地或世界规则拒绝读取仓储");
                }
            }
            if(q.boundOutput){
                Tank tank=org.betterautosteve.inventory.OutputTankRead.read(player,p.address(),q.input,q.onSite,visited);
                result.fluids.add(new FluidRow(tank.identity,tank.amountMb,tank.capacityMb));
                return result;
            }
            if(q.input!=null){
                org.betterautosteve.inventory.GenericFluidPort.Observation observed=
                        ServerStockReader.boundInput(player,p.address(),q.input,q.onSite,q.verifyDisplaced,visited);
                Tank tank=observed.tanks.get(observed.directedTank);
                FluidRow row=new FluidRow(tank.identity,tank.amountMb,tank.capacityMb);
                row.separateInput=observed.tanks.size()>1;
                result.fluids.add(row);
                return result;
            }
            for(Tank tank:ServerStockReader.fluids(player,p.address(),null,q.onSite,survey,visited)){
                result.fluids.add(new FluidRow(tank.identity,tank.amountMb,tank.capacityMb));
            }
        }
        return result;
    }
    private static int dimension(Object player)throws ReflectiveOperationException {
        return ((Number)field(player,"dimension","field_71093_bK")).intValue();
    }
    private static String key(int dim,int x,int y,int z){return dim+":"+x+":"+y+":"+z;}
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
