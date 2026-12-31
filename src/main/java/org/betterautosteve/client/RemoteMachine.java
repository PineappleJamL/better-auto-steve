package org.betterautosteve.client;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.inventory.GtVirtualCircuit;
import org.betterautosteve.inventory.ServerVirtualCircuit;
import org.betterautosteve.network.RemoteProtocol;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings.Binding;
import org.betterautosteve.task.RemoteMachineRoute;
import org.betterautosteve.task.SerialInputCleanupPlan;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 连接内的批次归属证明只在服务端持有。远读不派发写操作，电路只能在走到目标后单独提交。 */
public final class RemoteMachine {
    private static final int START=0,VERIFY=1,CIRCUIT=2,FINISH=3;
    private static final AtomicLong NEXT=new AtomicLong();
    private final long token=NEXT.incrementAndGet();
    final RemoteMachineRoute scope;
    private final Map<String,Tank> before=new LinkedHashMap<>();
    private final boolean craft;
    private boolean entered,conflict,approached;
    private RemoteOp approach;
    private static Node firstInput(RemoteMachineRoute scope){
        for(Node n:scope.batch.nodes){if(n.kind.input()||n.kind.circuit()){return n;}}
        return null;
    }
    RemoteOp approach(){return approach;}
    private final ArrayDeque<RemoteOp> cleaning=new ArrayDeque<>();
    private String reason="";
    private Endpoint clear;
    private Request pending;
    private int waiting,unstableRetries,returnRetry;

    RemoteMachine(SerialRoute route,SerialRecipePlan.Batch batch,ExecutionPlan.Node recipe,
            SerialRecipePlan.Result actual,RemoteScheduleStock stock){
        Map<Node,Integer> retained=new LinkedHashMap<>(),credits=new LinkedHashMap<>();
        if(stock!=null){
            for(Node input:batch.nodes){
                if(input.kind!=SerialRoute.Kind.FLUID_INPUT){continue;}
                Tank tank=stock.inputs.get(RemoteScheduleStock.fluidKey(input.fluid));
                if(tank!=null&&tank.amountMb>0&&!input.identity.equals(tank.identity)){
                    // 此时整树尚未完成占用分配。保留实物，在所有分支核算后再判断能否切换。
                    before.put(input.id,tank);
                }
            }
        }
        craft=batch.nodes.stream().anyMatch(n->n.kind.craft());
        for(Node n:batch.nodes){
            if(n.kind!=SerialRoute.Kind.FLUID_INPUT||actual==null||actual.inputFluidCredits.getOrDefault(n.id,0L)<=0
                    ||!n.identity.equals(actual.inputFluidIdentities.get(n.id))){continue;}
            Tank tank=stock.inputs.get(RemoteScheduleStock.fluidKey(n.fluid));
            long credit=Math.min(n.amount,actual.inputFluidCredits.get(n.id));
            if(tank==null||tank.amountMb<credit||!n.identity.equals(tank.identity)){
                throw new IllegalStateException("本轮已抵扣的输入罐实物尚未核实");
            }
            retained.put(n,tank.amountMb);credits.put(n,Math.toIntExact(credit));
        }
        scope=new RemoteMachineRoute(route,batch,recipe,retained,credits);
    }

    boolean entered(){return entered;}
    boolean hasDisplacedInput(){return !before.isEmpty();}
    boolean waitsForInput(ChainStock.Bag held,RemoteScheduleStock stock){
        for(Node n:scope.batch.nodes){
            Tank tank=before.get(n.id);
            if(tank!=null&&!InputTankRules.canClear(held,n.fluid,tank.identity,stock.displaced.separate(n.fluid))){return true;}
        }
        return false;
    }

    public static final class Request implements IMessage {
        public long session,id;
        public int dimension;
        private long token;
        private int kind,x,y,z,setting;
        private byte[] payload;
        private RemoteOp.Kind action;
        Reply reply;
        public Request(){}
        private Request(int kind,long token,int dimension){this.kind=kind;this.token=token;this.dimension=dimension;}
        @Override public void toBytes(ByteBuf b){
            b.writeLong(session).writeLong(id).writeInt(dimension).writeLong(token).writeByte(kind);
            if(kind==START){b.writeBytes(payload);}
            if(kind==CIRCUIT||kind==VERIFY){
                b.writeInt(x).writeByte(y).writeInt(z).writeByte(kind==CIRCUIT?setting:action.ordinal());
            }
        }
        @Override public void fromBytes(ByteBuf b){
            session=b.readLong();id=b.readLong();dimension=b.readInt();token=b.readLong();kind=b.readUnsignedByte();
            if(kind>FINISH||token<=0||b.readableBytes()>29971){throw new IllegalArgumentException("联机机器请求无效");}
            if(kind==START){payload=new byte[b.readableBytes()];b.readBytes(payload);}
            if(kind==CIRCUIT||kind==VERIFY){
                x=b.readInt();y=b.readUnsignedByte();z=b.readInt();setting=b.readByte();
                if(Math.abs((long)x)>29999984||Math.abs((long)z)>29999984||setting< -1||setting>24
                        ||kind==VERIFY&&(setting<0||setting>=RemoteOp.Kind.values().length)){
                    throw new IllegalArgumentException("联机机器端点或操作无效");
                }
                if(kind==VERIFY){action=RemoteOp.Kind.values()[setting];}
            }
            if(b.isReadable()){throw new IllegalArgumentException("联机机器请求含多余数据");}
        }
        boolean accepts(Reply r){
            return reply==null&&r.session==session&&r.id==id&&r.dimension==dimension&&r.token==token&&r.kind==kind;
        }
    }
    public static final class Reply implements IMessage {
        long session,id,token;
        int dimension,kind;
        boolean ok,conflict,residue,approach;
        Endpoint clear;
        String reason="";
        public Reply(){}
        public Reply(Request r){session=r.session;id=r.id;dimension=r.dimension;token=r.token;kind=r.kind;}
        @Override public void toBytes(ByteBuf b){
            b.writeLong(session).writeLong(id).writeInt(dimension).writeLong(token).writeByte(kind)
                    .writeBoolean(ok).writeBoolean(conflict).writeBoolean(residue).writeBoolean(approach).writeBoolean(clear!=null);
            if(clear!=null){RemoteMachineRoute.text(b,clear.worldKey);b.writeInt(clear.x).writeByte(clear.y).writeInt(clear.z);}
            RemoteMachineRoute.text(b,reason);
        }
        @Override public void fromBytes(ByteBuf b){
            session=b.readLong();id=b.readLong();dimension=b.readInt();token=b.readLong();kind=b.readUnsignedByte();
            ok=b.readBoolean();conflict=b.readBoolean();residue=b.readBoolean();approach=b.readBoolean();
            if(b.readBoolean()){
                clear=Endpoint.block(RemoteMachineRoute.text(b),dimension,b.readInt(),b.readUnsignedByte(),b.readInt(),
                        GtVirtualCircuit.ADAPTER,1,0,-1);
            }
            reason=RemoteMachineRoute.text(b);
        }
    }
    public interface Permission {boolean allowed(int x,int y,int z,boolean write)throws Exception;}
    interface Writer {void set(Object player,Endpoint point,int setting)throws Exception;}

    private static final class Run {
        final RemoteMachineRoute scope;
        final MachineGuard guard;
        final ArrayDeque<Node> settings=new ArrayDeque<>(),inputs=new ArrayDeque<>();
        private final Map<String,Endpoint> programmed=new LinkedHashMap<>();
        private final Map<String,Integer> expected=new HashMap<>();
        long remaining;
        RemoteMachineRoute.Displaced withdrawing;
        int withdrawn;
        void requireDisplaced(RemoteProtocol.Move move){
            RemoteProtocol.Port p=move.target.port;
            Node input=inputs.peek();
            String owner=new Address(p.worldKey,p.dimension,p.x,p.y,p.z,p.side).physicalOwnerId();
            RemoteMachineRoute.Displaced source=scope.displaced.get(owner);
            if(input==null||input.kind!=SerialRoute.Kind.FLUID_INPUT||!input.identity.equals(move.identity)
                    ||source==null||!source.identity.equals(move.identity)||source.capacity!=move.cleanupCapacity
                    ||source.at.side!=p.side||source.observed!=move.expectedInputAmount||move.amount<1
                    ||move.amount>remaining-withdrawn||move.amount>source.observed-source.reserved){
                throw new IllegalStateException("原输入罐与本批取液许可、预留或实物不符");
            }
            withdrawing=source;
        }
        private long allowance(Node n){return n.amount-scope.credits.getOrDefault(n,0);}
        Run(RemoteMachineRoute scope,MachineGuard guard){
            this.scope=scope;this.guard=guard;
            for(Node n:scope.batch.nodes){
                if(n.kind.circuit()){settings.add(n);}
                if(n.kind.input()&&allowance(n)>0){inputs.add(n);}
            }
            if(!inputs.isEmpty()){remaining=allowance(inputs.getFirst());}
        }
        // 只有对应物理槽、身份和本批有余额的下一个输入可以提交。分次投入按实际回执扣量。
        void requireInput(RemoteProtocol.Move move){
            Node n=inputs.peek();
            if(n==null||move.amount<=0||move.amount>remaining||!n.identity.equals(move.identity)
                    ||!move.target.port.equals(n.fluid==null?RemoteProtocol.Port.item(n.item):RemoteProtocol.Port.fluid(n.fluid))){
                throw new IllegalStateException("本次投料与当前节点或剩余用量不符");
            }
        }
        void confirmInput(long amount){
            if(inputs.isEmpty()||amount<=0||amount>remaining){throw new IllegalStateException("本次投料回执超出剩余用量");}
            remaining-=amount;withdrawn-=Math.min(withdrawn,Math.toIntExact(amount));
            if(remaining==0){
                inputs.removeFirst();
                if(!inputs.isEmpty()){remaining=allowance(inputs.getFirst());}
            }
            guard.confirmedFeed();
        }
        void circuit(Object player,Request r,Permission permission,Writer writer)throws Exception{
            boolean automatic=r.setting<0;
            Node step=settings.peek();
            Endpoint point=automatic?guard.nextCircuit():step==null?null:step.item;
            if(point==null||point.x!=r.x||point.y!=r.y||point.z!=r.z||!automatic&&step.amount!=r.setting
                    ||!permission.allowed(r.x,r.y,r.z,true)){throw new IllegalStateException("未确认当前电路节点、机器或交互许可");}
            if(automatic){guard.beforeClear(point);}
            else{
                if(guard.nextCircuit()!=null){throw new IllegalStateException("须先确认旧电路已清空");}
                guard.beforeWrite(true);
            }
            writer.set(player,point,automatic?0:r.setting);
            if(automatic){guard.confirmedClear(point);}else{settings.remove();}
            String key=point.physicalInventoryId();
            programmed.put(key,point);expected.put(key,automatic?0:r.setting);
        }
        void verify(Request r){
            boolean feed=r.action==RemoteOp.Kind.FEED||r.action==RemoteOp.Kind.FLUID_FEED;
            if(feed&&!settings.isEmpty()){throw new IllegalStateException("编程电路尚未设置");}
            if(r.action==RemoteOp.Kind.BORROW||r.action==RemoteOp.Kind.TAKE||r.action==RemoteOp.Kind.FLUID_TAKE||r.action==RemoteOp.Kind.STOW){
                if(!guard.storageAllowed(r.dimension,r.x,r.y,r.z)){throw new IllegalStateException("取料位置属于在途机器");}
            }
            // 清理仅能退回本批的旧输入，不得因此允许后续投料跳过残留复核。
            guard.beforeWrite((r.action!=RemoteOp.Kind.ITEM_CLEAR&&r.action!=RemoteOp.Kind.FLUID_CLEAR&&r.action!=RemoteOp.Kind.RETURN&&r.action!=RemoteOp.Kind.STOW&&r.action!=RemoteOp.Kind.BORROW)||!guard.cleanupFirst());
        }
    }
    /** 仅属于同一专服，所有读写均在服务端线程。连接内仍由单人的 MachineGuard 分配并行批次。 */
    public static final class Locks {
        private final Map<MachineGuard,Server> held=new IdentityHashMap<>();
        boolean acquire(Server owner,MachineGuard guard){
            for(Map.Entry<MachineGuard,Server> entry:held.entrySet()){
                if(entry.getValue()!=owner&&!Collections.disjoint(entry.getKey().currentProof().owners,guard.currentProof().owners)){
                    return false;
                }
            }
            held.put(guard,owner);
            return true;
        }
        void check(Server owner,int dimension,int x,int y,int z){
            String key=dimension+":"+x+","+y+","+z;
            for(Map.Entry<MachineGuard,Server> entry:held.entrySet()){
                if(entry.getValue()!=owner&&entry.getKey().currentProof().owners.contains(key)){
                    throw new IllegalStateException("该端口正在供另一名玩家的机器任务使用");
                }
            }
        }
    }
    public static final class Server {
        private final Locks locks;
        private final Set<MachineGuard> active=new LinkedHashSet<>();
        private final Map<String,String> serialRecipes=new HashMap<>();
        private final Map<Long,Run> runs=new HashMap<>();
        private final MachineIsolation.Access api;
        private final Writer writer;
        private Request verified;
        public Server(Locks locks){
            this(locks,new MachineIsolation.Access(){
                @Override boolean allowed(Object world,Object player,int x,int y,int z)throws ReflectiveOperationException{
                    if(!super.allowed(world,player,x,y,z)){return false;}
                    ServerVirtualCircuit.checkOwner(world,player,x,y,z);return true;
                }
            },ServerVirtualCircuit::set);
        }
        Server(Locks locks,MachineIsolation.Access api,Writer writer){this.locks=locks;this.api=api;this.writer=writer;}
        public void cancel(){
            for(MachineGuard guard:active){locks.held.remove(guard);}
            verified=null;runs.clear();active.clear();serialRecipes.clear();
        }
        public Reply handle(Object player,Object world,Request r,Permission permission){
            Reply reply=new Reply(r);verified=null;
            try{
                Run run=runs.get(r.token);
                if(r.kind==START){
                    if(run!=null||runs.size()>=128||serialRecipes.size()>4096){throw new IllegalStateException("联机机器批次重复或超限");}
                    ByteBuf b=Unpooled.wrappedBuffer(r.payload);
                    RemoteMachineRoute scope;
                    try{
                        scope=RemoteMachineRoute.read(b,r.dimension,ServerVirtualCircuit.playerId(player).toString());
                        if(b.isReadable()){throw new IllegalArgumentException("机器检查数据不完整");}
                    }finally{b.release();}
                    Node anchor=firstInput(scope);
                    if(anchor!=null&&active.isEmpty()&&!ServerVirtualCircuit.loaded(world,
                            anchor.item!=null?anchor.item.x:anchor.fluid.x,anchor.item!=null?anchor.item.y:anchor.fluid.y,
                            anchor.item!=null?anchor.item.z:anchor.fluid.z)){
                        reply.ok=true;reply.approach=true;return reply;
                    }
                    MachineGuard.Probe probe=(route,nodes,owners,recipe)->MachineIsolation.inspect(
                            world,route.dimension,nodes,route,player,api,owners,recipe);
                    if(!active.isEmpty()&&!active.iterator().next().available(scope.route,scope.batch.nodes,scope.recipe)){
                        reply.ok=true;reply.conflict=true;reply.reason="等待在途机器收货";return reply;
                    }
                    MachineGuard guard=new MachineGuard(Long.toString(r.token),active,serialRecipes,probe);
                    run=new Run(scope,guard);
                    if(!guard.enter(scope.route,scope.batch,r.id,scope.recipe)){
                        reply.reason=guard.reason();guard.clear();reply.conflict=true;reply.ok=true;return reply;
                    }
                    if(!locks.acquire(this,guard)){
                        guard.clear();reply.conflict=true;reply.ok=true;reply.reason="等待其他玩家的机器任务完成";return reply;
                    }
                    guard.remember(scope.recipe.id);
                    scope.retained.forEach(guard::retainInputFluid);
                    reply.residue=guard.cleanupFirst();
                    runs.put(r.token,run);
                }else{
                    if(run==null||run.scope.route.dimension!=r.dimension){throw new IllegalStateException("本轮机器核验已失效");}
                    switch(r.kind){
                        case CIRCUIT:run.circuit(player,r,permission,writer);break;
                        case FINISH:locks.held.remove(run.guard);run.guard.clear();runs.remove(r.token);break;
                        case VERIFY:
                            if(r.action==RemoteOp.Kind.RETURN&&!run.guard.returnable(run.scope.route,run.scope.recipe)){
                                reply.ok=true;reply.conflict=true;reply.reason="机器仍在加工，等待取回输入";return reply;
                            }
                            run.verify(r);verified=r;break;
                        default:throw new IllegalArgumentException("联机机器操作无效");
                    }
                }
                reply.clear=run.guard.nextCircuit();reply.ok=true;
            }catch(Exception|LinkageError failure){
                // 任何异常都不能使未知的设置动作获得第二次派发机会。
                cancel();
                String message=failure instanceof IllegalStateException?failure.getMessage():null;
                reply.reason=message!=null&&message.length()<=1024?message:"无法核实本轮机器状态，已停止操作";
            }
            return reply;
        }
        public void beforeMove(RemoteProtocol.Move move){
            RemoteProtocol.Port p=move.target.port;
            locks.check(this,p.dimension,p.x,p.y,p.z);
            if(runs.isEmpty()){
                // 工作台可以从仓储取料、暂存本轮余料。撤销机器批次后不能退化为无归属的投料。
                if(move.inputCleanup||move.cleanupCapacity!=0||move.outputCapacity>0||move.deposit&&move.bagSlot<0){throw new IllegalStateException("本轮机器投料许可已撤销");}
                return;
            }
            if(verified==null||verified.x!=p.x||verified.y!=p.y||verified.z!=p.z
                    ||(move.borrow!=null)!=(verified.action==RemoteOp.Kind.BORROW)
                    ||move.outputCapacity>0&&verified.action!=RemoteOp.Kind.FLUID_COLLECT
                    ||move.inputCleanup!=(verified.action==RemoteOp.Kind.ITEM_CLEAR)
                    ||(move.cleanupCapacity!=0&&move.expectedInputAmount==0)!=(verified.action==RemoteOp.Kind.FLUID_CLEAR)
                    ||move.expectedInputAmount!=0&&verified.action!=RemoteOp.Kind.FLUID_TAKE
                    ||(move.bagSlot>=0)!=(verified.action==RemoteOp.Kind.STOW)
                    ||move.deposit!=(verified.action==RemoteOp.Kind.FEED||verified.action==RemoteOp.Kind.FLUID_FEED
                            ||verified.action==RemoteOp.Kind.STOW)){
                throw new IllegalStateException("机器搬运缺少对应的本轮核验");
            }
            Run run=runs.get(verified.token);
            run.verify(verified);
            boolean fluid=move.target.kind==1;
            if(!run.scope.route.worldKey.equals(p.worldKey)||run.scope.route.dimension!=p.dimension
                    ||fluid!=(verified.action==RemoteOp.Kind.FLUID_FEED||verified.action==RemoteOp.Kind.FLUID_TAKE
                            ||verified.action==RemoteOp.Kind.FLUID_CLEAR||verified.action==RemoteOp.Kind.FLUID_COLLECT)){
                throw new IllegalStateException("本轮机器搬运类型或世界改变");
            }
            run.withdrawing=null;
            if(move.expectedInputAmount!=0){
                run.requireDisplaced(move);
                return;
            }
            if(verified.action==RemoteOp.Kind.BORROW||verified.action==RemoteOp.Kind.TAKE||verified.action==RemoteOp.Kind.FLUID_TAKE||verified.action==RemoteOp.Kind.STOW){return;}
            if(move.inputCleanup){
                if(run.guard.cleanupFirst()&&run.scope.batch.nodes.stream().anyMatch(n->n.kind==SerialRoute.Kind.ITEM_INPUT
                        &&p.equals(RemoteProtocol.Port.item(n.item)))&&run.scope.route.catalystBindings.stream()
                        .noneMatch(binding->binding.catalystSlots.values().stream().anyMatch(at->p.equals(RemoteProtocol.Port.item(at))))){return;}
                throw new IllegalStateException("本批没有该物品输入槽的清理许可");
            }
            if(move.cleanupCapacity!=0){
                if(run.guard.cleanupFirst()&&run.scope.batch.nodes.stream().anyMatch(n->n.kind==SerialRoute.Kind.FLUID_INPUT
                        &&!n.identity.equals(move.identity)&&!run.scope.retained.containsKey(n)
                        &&p.equals(RemoteProtocol.Port.fluid(n.fluid)))){
                    String owner=new Address(p.worldKey,p.dimension,p.x,p.y,p.z,p.side).physicalOwnerId();
                    boolean output=run.scope.batch.nodes.stream().anyMatch(n->n.kind.collection()
                            ?n.collection.fluidPorts.stream().anyMatch(a->a.physicalOwnerId().equals(owner))
                            :n.kind==SerialRoute.Kind.FLUID_OUTPUT&&n.fluid.physicalOwnerId().equals(owner));
                    if(!output||move.cleanupCapacity<0){return;}
                }
                throw new IllegalStateException("本批没有该输入罐的异液清理许可");
            }
            if(move.deposit){
                run.requireInput(move);
                run.programmed.forEach((key,point)->run.guard.currentProof().requireCircuit(point,run.expected.get(key),api));
                return;
            }
            for(Node n:run.scope.batch.nodes){
                if(n.kind.collection()){
                    if(fluid?n.collection.fluidPorts.stream().anyMatch(a->p.equals(RemoteProtocol.Port.fluid(a))):
                            n.collection.itemSlots.stream().anyMatch(e->p.equals(RemoteProtocol.Port.item(e)))){return;}
                }
                if(n.kind.input()||n.kind.circuit()||n.kind.catalyst()||n.kind.collection()){continue;}
                if(n.fluid!=null&&p.equals(RemoteProtocol.Port.fluid(n.fluid))||n.item!=null&&p.equals(RemoteProtocol.Port.item(n.item))){return;}
            }
            throw new IllegalStateException("本轮机器搬运端口或投料身份与批次不符");
        }
        public boolean collectingFluid(){
            return verified!=null&&verified.action==RemoteOp.Kind.FLUID_COLLECT;
        }
        public void moved(int x,int y,int z,boolean deposit,long amount){
            if(verified!=null&&verified.action==RemoteOp.Kind.FLUID_TAKE&&amount>0){
                Run run=runs.get(verified.token);
                if(run.withdrawing!=null){
                    run.withdrawing.observed-=Math.toIntExact(amount);run.withdrawn+=Math.toIntExact(amount);
                    run.withdrawing=null;
                }
            }
            if(verified!=null&&verified.action!=RemoteOp.Kind.STOW&&deposit&&amount>0&&verified.x==x&&verified.y==y&&verified.z==z){
                runs.get(verified.token).confirmInput(amount);
            }
            verified=null;
        }
    }

    Request start(){
        Request request=new Request(START,token,scope.route.dimension);
        ByteBuf b=Unpooled.buffer(256,29971);
        try{scope.write(b);request.payload=new byte[b.readableBytes()];b.readBytes(request.payload);}
        catch(IndexOutOfBoundsException tooLarge){throw new IllegalStateException("本批机器端口和配方超过联机核验容量");}
        finally{b.release();}
        return request;
    }
    Request setting(Endpoint point,int value){
        Request r=new Request(CIRCUIT,token,scope.route.dimension);r.x=point.x;r.y=point.y;r.z=point.z;r.setting=value;return r;
    }
    boolean enter(){
        if(entered||craft){return true;}
        if(pending==null){pending=start();}
        Reply r=poll(START);
        if(r==null){return false;}
        opened(r);return !r.approach;
    }
    void opened(Reply r){
        approach=null;
        if(r.approach){
            Node anchor=firstInput(scope);
            if(approached||anchor==null){throw new IllegalStateException("到站后机器区块仍未加载");}
            // 只朝本轮自己配置的端口行走。服务器不能指定额外坐标，也不授予取放许可。
            approach=new RemoteOp(RemoteOp.Kind.READ,anchor.item,anchor.fluid,null,0,null);
            approached=true;return;
        }
        conflict=r.conflict;reason=r.reason;entered=!conflict;
        if(conflict&&(MachineIsolation.UNSTABLE.equals(reason)||MachineIsolation.UNBOUND.equals(reason))&&++unstableRetries>12){
            throw new IllegalStateException(reason);
        }
        if(!entered){return;}
        if(!r.residue){
            if(!before.isEmpty()){throw new IllegalStateException("预检后输入罐状态已改变，未投料");}
            return;
        }
        // 同单人仅保留本批物理节点和同配方模具，不能把其它配方的配置带进清槽许可。
        List<Binding> bindings=new ArrayList<>();
        for(Binding binding:scope.route.catalystBindings){
            if(binding.recipeNodeId==scope.recipe.id){bindings.add(binding);}
        }
        SerialRoute selected=new SerialRoute(scope.route.worldKey,scope.route.playerUuid,scope.route.dimension,scope.batch.nodes)
                .withCatalystBindings(bindings);
        for(SerialInputCleanupPlan.Group group:SerialInputCleanupPlan.build(selected).values()){
            if(!group.overlappingOutputSlots.isEmpty()){throw new IllegalStateException("同一物品槽同时绑定输入和收货，无法安全清理");}
            for(Node input:group.fluidInputs){
                Tank tank=before.get(input.id);
                if(tank==null){continue;}
                SerialRecipeConfiguration.Group saved=scope.route.recipes.group(scope.recipe.id);
                Node original=scope.route.nodes.stream().filter(n->n.id.equals(input.id)).findFirst().orElseThrow(IllegalStateException::new);
                SerialRecipeConfiguration.Capacity capacity=saved.capacities.get(
                        SerialRecipeConfiguration.alternativeFluidKey(input.fluid,original.identity,input.identity));
                if(capacity==null||!capacity.fluid||capacity.tankCapacity!=tank.capacityMb){
                    throw new IllegalStateException("异液输入罐容量与原绑定不符");
                }
                cleaning.add(displaced(input,tank,group.fluidOutputPossible));
            }
            for(Endpoint at:group.itemSlots){
                // 只核实原输入槽。由服务端区分普通提取和需要原生窗口的 GT 实体输入。
                RemoteOp read=new RemoteOp(Collections.singletonMap(at.slot,at),Collections.emptySet(),true);
                read.inputCleanup=true;
                cleaning.add(read);
            }
        }
    }
    static RemoteOp displaced(Node input,Tank tank,boolean separate){
        if(tank.amountMb==0||input.identity.equals(tank.identity)){return null;}
        RemoteOp result=new RemoteOp(RemoteOp.Kind.FLUID_CLEAR,null,input.fluid,tank.identity,tank.amountMb,null);
        result.cleanupCapacity=separate?-tank.capacityMb:tank.capacityMb;
        return result;
    }
    RemoteOp cleanup(){return cleaning.peek();}
    boolean cleaned(RemoteOp op,RemoteOp.Result result){
        if(op!=cleaning.peek()){return false;}
        cleaning.remove();
        if(op.kind==RemoteOp.Kind.READ){
            Stack stack=result.slots.get(op.item.slot);
            if(stack==null){throw new IllegalStateException("本批已授权的旧输入尚未核实");}
            if(stack.count>0){
                RemoteOp take=new RemoteOp(op.nativeCleanup?RemoteOp.Kind.RETURN:RemoteOp.Kind.ITEM_CLEAR,op.item,null,stack.item,stack.count,null);
                take.inputCleanup=true;
                cleaning.addFirst(take);
            }
        }else{
            if(result.moved<=0||result.moved>op.amount){throw new IllegalStateException("旧输入的退回数量未确认");}
            if(result.moved<op.amount){cleaning.addFirst(op.withAmount(op.amount-result.moved));}
        }
        return true;
    }
    boolean conflict(){return conflict;}
    String reason(){return reason;}
    Endpoint nextCircuit(){return clear;}
    boolean circuit(Endpoint point,int setting){
        if(pending==null){pending=setting(point,setting);}
        return poll(CIRCUIT)!=null;
    }
    boolean verify(RemoteOp op){
        if(craft||op.kind==RemoteOp.Kind.BAG||op.kind==RemoteOp.Kind.CIRCUIT||op.kind==RemoteOp.Kind.READ){return true;}
        if(returnRetry>0){returnRetry--;return false;}
        if(pending==null){pending=check(op);}
        Reply reply=poll(VERIFY);
        if(reply==null){return false;}
        if(reply.conflict){returnRetry=10;reason=reply.reason;return false;}
        return true;
    }
    Request check(RemoteOp op){
        Request request=new Request(VERIFY,token,scope.route.dimension);
        request.action=op.borrow==null?op.kind:RemoteOp.Kind.BORROW;request.x=op.x();request.y=op.y();request.z=op.z();return request;
    }
    boolean finish(){
        if(!entered){return true;}
        if(pending==null){pending=new Request(FINISH,token,scope.route.dimension);}
        if(poll(FINISH)==null){return false;}
        entered=false;return true;
    }
    private Reply poll(int kind){
        if(pending.kind!=kind||++waiting>200){throw new IllegalStateException("联机机器核验超时或动作改变，禁止重发");}
        if(pending.id==0&&!RemoteProtocol.fits(pending)){throw new IllegalStateException("联机机器核验请求过大");}
        Reply result=RemoteProtocolClient.machine(pending);
        if(result==null){return null;}
        pending=null;waiting=0;
        if(!result.ok){throw new IllegalStateException(result.reason.isEmpty()?"服务器未确认本批机器操作":result.reason);}
        clear=result.clear;return result;
    }
}
