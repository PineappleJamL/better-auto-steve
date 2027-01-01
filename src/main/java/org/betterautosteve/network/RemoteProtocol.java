package org.betterautosteve.network;

import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.nio.charset.StandardCharsets;

/** 双端库存与近距物流。准备只核实目标，提交仅消费同一会话的一次许可。 */
public final class RemoteProtocol {
    public static final int VERSION=12;
    public static final String CHANNEL="bas-stock-v12";
    /** 只用于确认本次尚未改写库存，缺少返还位置。必须带回经服务端核验的完整背包。 */
    public static final int NO_SPACE=6, CRAFT_MISMATCH=7, EXCHANGED=8, NEED_CARRIER=9, BORROW_REJECTED=10;
    public static final String MERGE_EMPTY="merge-empty-carriers";
    private static final class Channel { static final SimpleNetworkWrapper VALUE=NetworkRegistry.INSTANCE.newSimpleChannel(CHANNEL); }
    public static SimpleNetworkWrapper network(){return Channel.VALUE;}
    public interface Receiver {void accept(Object handler,IMessage message);}
    private static volatile Receiver client;
    private static volatile Receiver server;
    public static void client(Receiver receiver){client=receiver;}
    static void server(Receiver receiver){server=receiver;}
    private static boolean registered;
    private RemoteProtocol(){}

    // 两个物理端必须使用完全相同的编码表。网络回调只交接消息，不访问世界。
    public static synchronized void initialize(){
        if(registered){return;}
        register(Hello.class,0,Side.SERVER);
        register(Query.class,1,Side.SERVER);
        register(HelloReply.class,2,Side.CLIENT);
        register(Snapshot.class,3,Side.CLIENT);
        register(Move.class,4,Side.SERVER);
        register(Moved.class,5,Side.CLIENT);
        register(Cancel.class,6,Side.SERVER);
        register(org.betterautosteve.client.RemoteWalking.Request.class,7,Side.SERVER);
        register(org.betterautosteve.client.RemoteWalking.Reply.class,8,Side.CLIENT);
        register(org.betterautosteve.client.RemoteMachine.Request.class,9,Side.SERVER);
        register(org.betterautosteve.client.RemoteMachine.Reply.class,10,Side.CLIENT);
        register(org.betterautosteve.client.RemoteOpening.Request.class,15,Side.SERVER);
        register(org.betterautosteve.client.RemoteOpening.Reply.class,16,Side.CLIENT);
        register(ServerCraft.class,17,Side.SERVER);
        register(RemoteScope.Packet.class,18,Side.SERVER);
        register(org.betterautosteve.client.RemoteConfigProbe.Query.class,19,Side.SERVER);
        register(org.betterautosteve.client.RemoteConfigProbe.Reply.class,20,Side.CLIENT);
        registered=true;
    }
    private static <T extends IMessage> void register(Class<T> type,int id,Side side){
        network().registerMessage(new IMessageHandler<T,IMessage>(){
            public IMessage onMessage(T message,MessageContext context){
                Receiver receiver=side.isServer()?server:client;
                if(receiver!=null&&context.side==side){
                    try{receiver.accept(field(context,"netHandler"),message);}
                    catch(ReflectiveOperationException ignored){/* 握手或请求超时后保守处理。 */}
                }
                return null;
            }
        },type,id,side);
    }
    static Object field(Object target,String... names)throws ReflectiveOperationException {
        for(Class<?> c=target.getClass();c!=null;c=c.getSuperclass()){
            for(String name:names){
                try{Field field=c.getDeclaredField(name);field.setAccessible(true);return field.get(target);}
                catch(NoSuchFieldException absent){/* 尝试发行别名。 */}
            }
        }
        throw new NoSuchFieldException(names[0]);
    }

    public static final class Hello implements IMessage {
        public int version=VERSION;
        public long session;
        public Hello(){}
        public Hello(long session){this.session=session;}
        public void fromBytes(ByteBuf b){version=b.readInt();session=b.readLong();}
        public void toBytes(ByteBuf b){b.writeInt(version);b.writeLong(session);}
    }
    public static final class HelloReply implements IMessage {
        public int version=VERSION;
        public long session;
        public HelloReply(){}
        HelloReply(long session){this.session=session;}
        public void fromBytes(ByteBuf b){version=b.readInt();session=b.readLong();}
        public void toBytes(ByteBuf b){b.writeInt(version);b.writeLong(session);}
    }
    /** 每次只发一个当前配置的视图，服务端另核本连接的原生访问凭据。 */
    public static final class Query implements IMessage {
        public long session,requestId,surveyAfter;
        public Port port;
        public int kind;
        public boolean onSite,automaticItemSide,inputCleanup,verifyDisplaced,boundOutput;
        // 仅整罐盘点使用。1 开始，2 继续，4 在本次回执后结束。
        public static final int OPTIONAL_FLUID=8;
        public int survey;
        public final List<Integer> slots=new ArrayList<>(),catalysts=new ArrayList<>();
        public String input;
        public Query(){}
        public static Query bag(long session,long id,String world,int dimension){
            Query q=new Query();q.session=session;q.requestId=id;q.kind=2;
            Port p=new Port();p.worldKey=world;p.dimension=dimension;p.adapter="player-main";
            p.adapterVersion=1;p.side=-1;p.inventorySlots=36;q.port=p;
            return q;
        }
        public Query(long session,long id,Port port,List<Integer> slots,String input){
            this.session=session;requestId=id;this.port=port;kind=slots.isEmpty()?1:0;
            this.slots.addAll(slots);this.input=input;
        }
        public void fromBytes(ByteBuf b){
            session=b.readLong();requestId=b.readLong();kind=b.readByte();onSite=b.readBoolean();automaticItemSide=b.readBoolean();inputCleanup=b.readBoolean();verifyDisplaced=b.readBoolean();boundOutput=b.readBoolean();survey=b.readUnsignedByte();port=Port.read(b);
            if(kind==4){surveyAfter=b.readLong();}
            int count=bounded(b.readInt(),0,4096);
            for(int i=0;i<count;i++){slots.add(b.readUnsignedShort());}
            input=nullableText(b);
            int inputs=bounded(b.readInt(),0,count);
            for(int i=0;i<inputs;i++){catalysts.add(b.readUnsignedShort());}
        }
        public void toBytes(ByteBuf b){
            b.writeLong(session);b.writeLong(requestId);b.writeByte(kind);b.writeBoolean(onSite);b.writeBoolean(automaticItemSide);b.writeBoolean(inputCleanup);b.writeBoolean(verifyDisplaced);b.writeBoolean(boundOutput);b.writeByte(survey);port.write(b);
            if(kind==4){b.writeLong(surveyAfter);}
            b.writeInt(bounded(slots.size(),0,4096));
            for(int slot:slots){b.writeShort(bounded(slot,0,4095));}
            writeNullable(b,input);
            b.writeInt(bounded(catalysts.size(),0,slots.size()));
            for(int slot:catalysts){b.writeShort(bounded(slot,0,4095));}
        }
        boolean valid(){
            if(port==null||port.worldKey.isEmpty()||port.worldKey.length()>1024||port.adapterVersion!=1
                    ||port.y<0||port.y>255||Math.abs((long)port.x)>29999984||Math.abs((long)port.z)>29999984
                    ||port.side< -1||port.side>5||requestId<=0){return false;}
            if(surveyAfter<0||surveyAfter>=requestId||kind!=4&&surveyAfter!=0){return false;}
            if(boundOutput&&(kind!=1||input==null||verifyDisplaced||survey!=0)){return false;}
            if(verifyDisplaced&&(kind!=1||input==null)){return false;}
            int phase=survey&~OPTIONAL_FLUID;
            if(survey!=0&&(kind!=1||input!=null||phase!=1&&phase!=2&&phase!=5&&phase!=6)){return false;}
            if(inputCleanup&&(kind!=0||slots.size()!=1||!catalysts.isEmpty()||port.axis!=0)){return false;}
            if(automaticItemSide&&(kind!=0||port.axis!=0||port.side<0)){return false;}
            if(kind==3){return !onSite&&slots.isEmpty()&&catalysts.isEmpty()
                    &&org.betterautosteve.client.RemoteBinding.valid(this);}
            // 4 为新任务完成预检前的背包复核，同时撤销同一连接上一轮的执行权。
            if(kind==2||kind==4){return !onSite&&"player-main".equals(port.adapter)&&port.side==-1&&port.inventorySlots==36
                    &&port.axis==0&&port.slot==0&&slots.isEmpty()&&catalysts.isEmpty()&&input==null;}
            if(kind==1){return catalysts.isEmpty()&&"fluid-api".equals(port.adapter)&&port.side>=0&&slots.isEmpty()&&port.axis==0
                    &&port.inventorySlots==0&&port.slot==0&&(input==null||!input.isEmpty());}
            if(kind!=0||!"inventory-api".equals(port.adapter)||input!=null||slots.isEmpty()||slots.get(0)!=port.slot
                    ||port.inventorySlots<1||port.inventorySlots>4096||port.axis<0||port.axis>2
                    ||port.axis!=0&&(port.inventorySlots!=54||port.side!=-1)){return false;}
            boolean[] seen=new boolean[port.inventorySlots];
            for(int slot:slots){
                if(slot<0||slot>=seen.length||seen[slot]){return false;}
                seen[slot]=true;
            }
            for(int slot:catalysts){
                if(slot<0||slot>=seen.length||!seen[slot]||port.axis!=0){return false;}
                seen[slot]=false;
            }
            return true;
        }
    }
    public static final class Snapshot implements IMessage {
        /** 只读核验已确认原接口失效。仅本轮独立仓储盘点允许跳过。 */
        public static final int INVALID_STORE=5;
        public long session,requestId;
        public int status;
        public boolean nativeCleanup;
        public String reason="";
        public final List<Row> rows=new ArrayList<Row>();
        public final List<FluidRow> fluids=new ArrayList<FluidRow>();
        public Snapshot(){}
        Snapshot(Query q,int status,String reason){session=q.session;requestId=q.requestId;this.status=status;this.reason=reason==null?"":reason;}
        public void fromBytes(ByteBuf b){
            session=b.readLong();requestId=b.readLong();status=b.readByte();nativeCleanup=b.readBoolean();reason=readText(b);
            int rowCount=bounded(b.readInt(),0,4096);
            for(int i=0;i<rowCount;i++){rows.add(Row.read(b));}
            int fluidCount=bounded(b.readInt(),0,256);
            for(int i=0;i<fluidCount;i++){fluids.add(FluidRow.read(b));}
        }
        public void toBytes(ByteBuf b){
            b.writeLong(session);b.writeLong(requestId);b.writeByte(status);b.writeBoolean(nativeCleanup);writeText(b,reason);
            b.writeInt(rows.size());for(Row row:rows){row.write(b);}
            b.writeInt(fluids.size());for(FluidRow row:fluids){row.write(b);}
        }
    }
    public static final class CarrierNeed {
        public final String identity;
        public final int maximum,tail;
        public final long ticket;
        public CarrierNeed(String identity,int maximum,int tail){
            this(identity,maximum,tail,0);
        }
        public CarrierNeed(String identity,int maximum,int tail,long ticket){
            if(identity==null||identity.isEmpty()||maximum<=0||tail<0||tail>=maximum||ticket<0){
                throw new IllegalArgumentException("载体需求无效");
            }
            this.identity=identity;this.maximum=maximum;this.tail=tail;this.ticket=ticket;
        }
        public boolean same(CarrierNeed other){
            return other!=null&&identity.equals(other.identity)&&maximum==other.maximum&&tail==other.tail&&ticket==other.ticket;
        }
        static CarrierNeed read(ByteBuf b){return b.readBoolean()?new CarrierNeed(readText(b),b.readInt(),b.readInt(),b.readLong()):null;}
        static void write(ByteBuf b,CarrierNeed need){
            b.writeBoolean(need!=null);
            if(need!=null){writeText(b,need.identity);b.writeInt(need.maximum);b.writeInt(need.tail);b.writeLong(need.ticket);}
        }
    }
    /** 每个提交都要引用服务端刚核实的同一个目标和用量。0 仅请求准备，不执行。 */
    public static final class Move implements IMessage {
        public final Query target=new Query();
        public String identity;
        public boolean deposit,inputCleanup;
        public long amount,permit;
        public int bagSlot=-1,bagCount,cleanupCapacity,expectedInputAmount;
        public long bagTotal;
        public int outputCapacity;
        public CarrierNeed borrow;
        public final List<String> acceptedTargetItems=new ArrayList<>();
        public final Map<String,Long> reservedItems=new LinkedHashMap<>();
        public Move(){}
        public static Move merge(long session,long id,String world,int dimension,long permit){
            Move move=new Move();
            move.target.session=session;move.target.requestId=id;
            move.target.kind=2;move.target.port=Query.bag(session,id,world,dimension).port;
            move.identity=MERGE_EMPTY;move.amount=1;move.permit=permit;
            return move;
        }
        public Move(long session,long id,Port port,String identity,long amount,boolean deposit,long permit){
            target.session=session;target.requestId=id;target.port=port;
            target.kind="fluid-api".equals(port.adapter)?1:0;
            if(target.kind==0){target.slots.add(port.slot);}
            this.identity=identity;this.amount=amount;this.deposit=deposit;this.permit=permit;
            if(deposit&&target.kind==0){acceptedTargetItems.add(identity);}
        }
        boolean valid(){
            if(target.boundOutput||outputCapacity<0||outputCapacity>0&&(target.kind!=1||deposit||inputCleanup
                    ||cleanupCapacity!=0||amount>outputCapacity)){return false;}
            if(borrow!=null&&(borrow.ticket<=0||borrow.ticket>=target.requestId||target.kind!=0||target.automaticItemSide||amount!=1||deposit||inputCleanup)){return false;}
            // 仅整理本玩家的空载体，不能夹带目标方块、其它物品、批次数量或清理权限。
            if(target.kind==2){
                return target.valid()&&target.port.x==0&&target.port.y==0&&target.port.z==0
                        &&MERGE_EMPTY.equals(identity)&&amount==1&&permit>=0&&permit<target.requestId
                        &&!deposit&&!inputCleanup&&bagSlot==-1&&bagCount==0&&bagTotal==0
                        &&cleanupCapacity==0&&expectedInputAmount==0&&acceptedTargetItems.isEmpty()&&reservedItems.isEmpty();
            }
            if(inputCleanup&&(target.kind!=0||deposit||target.port==null||target.port.axis!=0)){return false;}
            if(expectedInputAmount<0||expectedInputAmount>0&&(cleanupCapacity==0||expectedInputAmount<amount
                    ||expectedInputAmount>Math.abs(cleanupCapacity))){return false;}
            if(cleanupCapacity!=0&&(target.kind!=1||deposit||Math.abs(cleanupCapacity)<amount)){return false;}
            if(bagSlot!=-1){
                if(bagSlot<0||bagSlot>=36||!deposit||target.kind!=0||target.automaticItemSide||bagCount<amount
                        ||bagCount>64||bagTotal<bagCount||bagTotal>2304||acceptedTargetItems.size()!=1){return false;}
            }else if(bagCount!=0||bagTotal!=0){return false;}
            if(deposit&&target.kind==0){
                if(!acceptedTargetItems.contains(identity)||acceptedTargetItems.size()>64
                        ||new java.util.HashSet<>(acceptedTargetItems).size()!=acceptedTargetItems.size()){return false;}
                for(String item:acceptedTargetItems){if(item==null||item.isEmpty()){return false;}}
            }else if(!acceptedTargetItems.isEmpty()){return false;}
            if(reservedItems.size()>36||target.kind!=1&&!reservedItems.isEmpty()){return false;}
            for(Map.Entry<String,Long> item:reservedItems.entrySet()){
                if(item.getKey()==null||item.getKey().isEmpty()||item.getValue()==null||item.getValue()<=0){return false;}
            }
            return target.survey==0&&!target.inputCleanup&&!target.onSite&&target.kind<2&&target.valid()&&target.catalysts.isEmpty()&&target.input==null&&target.slots.size()<=1&&identity!=null&&!identity.isEmpty()
                    &&amount>0&&permit>=0&&permit<target.requestId;
        }
        boolean commits(Move prepared){
            return prepared!=null&&prepared.permit==0&&permit==prepared.target.requestId
                    &&target.session==prepared.target.session&&target.kind==prepared.target.kind&&target.port.equals(prepared.target.port)
                    &&target.automaticItemSide==prepared.target.automaticItemSide&&acceptedTargetItems.equals(prepared.acceptedTargetItems)
                    &&expectedInputAmount==prepared.expectedInputAmount&&inputCleanup==prepared.inputCleanup&&cleanupCapacity==prepared.cleanupCapacity&&bagSlot==prepared.bagSlot&&bagCount==prepared.bagCount&&bagTotal==prepared.bagTotal
                    &&reservedItems.equals(prepared.reservedItems)&&outputCapacity==prepared.outputCapacity
                    &&(borrow==null?prepared.borrow==null:borrow.same(prepared.borrow))
                    &&deposit==prepared.deposit&&amount==prepared.amount&&identity.equals(prepared.identity);
        }
        public void fromBytes(ByteBuf b){
            target.fromBytes(b);identity=readText(b);amount=b.readLong();deposit=b.readBoolean();permit=b.readLong();
            bagSlot=b.readByte();bagCount=b.readInt();bagTotal=b.readLong();cleanupCapacity=b.readInt();expectedInputAmount=b.readInt();outputCapacity=b.readInt();borrow=CarrierNeed.read(b);inputCleanup=b.readBoolean();
            int count=bounded(b.readInt(),0,64);
            for(int i=0;i<count;i++){acceptedTargetItems.add(readText(b));}
            int reserved=bounded(b.readInt(),0,36);
            for(int i=0;i<reserved;i++){
                String item=readText(b);
                long held=b.readLong();
                if(item.isEmpty()||held<=0||reservedItems.putIfAbsent(item,held)!=null){
                    throw new IllegalArgumentException("整件保留身份或数量无效");
                }
            }
        }
        public void toBytes(ByteBuf b){
            target.toBytes(b);writeText(b,identity);b.writeLong(amount);b.writeBoolean(deposit);b.writeLong(permit);
            b.writeByte(bagSlot);b.writeInt(bagCount);b.writeLong(bagTotal);b.writeInt(cleanupCapacity);b.writeInt(expectedInputAmount);b.writeInt(outputCapacity);CarrierNeed.write(b,borrow);b.writeBoolean(inputCleanup);
            b.writeInt(bounded(acceptedTargetItems.size(),0,64));
            for(String item:acceptedTargetItems){writeText(b,item);}
            b.writeInt(bounded(reservedItems.size(),0,36));
            reservedItems.forEach((item,held)->{writeText(b,item);b.writeLong(held);});
        }
    }
    public static final class Moved implements IMessage {
        public Snapshot state;
        public long moved;
        // 只有取液缺位回执携带服务端实查可用的载体槽，客户端至少保留一件。
        public int keepSlot=-1;
        public String carrierFrom,carrierTo;
        public final List<Row> bag=new ArrayList<>();
        public final List<Row> changedBefore=new ArrayList<>();
        public CarrierNeed need;
        public Moved(){state=new Snapshot();}
        Moved(Move request,int status,String reason){state=new Snapshot(request.target,status,reason);}
        public void fromBytes(ByteBuf b){
            state.fromBytes(b);moved=b.readLong();keepSlot=bounded(b.readByte(),-1,35);
            carrierFrom=nullableText(b);carrierTo=nullableText(b);
            need=CarrierNeed.read(b);
            int changes=bounded(b.readInt(),0,4);
            for(int i=0;i<changes;i++){changedBefore.add(Row.read(b));}
            int size=bounded(b.readInt(),0,36);
            for(int i=0;i<size;i++){bag.add(Row.read(b));}
        }
        public void toBytes(ByteBuf b){
            state.toBytes(b);b.writeLong(moved);b.writeByte(bounded(keepSlot,-1,35));
            writeNullable(b,carrierFrom);writeNullable(b,carrierTo);
            CarrierNeed.write(b,need);
            b.writeInt(bounded(changedBefore.size(),0,4));
            for(Row row:changedBefore){row.write(b);}
            b.writeInt(bounded(bag.size(),0,36));
            for(Row row:bag){row.write(b);}
        }
    }
    public static final class Cancel implements IMessage {
        public long session,through;
        public boolean endRun;
        public Cancel(){}
        public Cancel(long session,long through){this.session=session;this.through=through;}
        public void fromBytes(ByteBuf b){session=b.readLong();through=b.readLong();endRun=b.readBoolean();}
        public void toBytes(ByteBuf b){b.writeLong(session);b.writeLong(through);b.writeBoolean(endRun);}
    }
    public static final class Row {
        public int slot,count,stackLimit,slotLimit;public String item;public Contents contents;public boolean emptyCarrier;
        Row(int slot,String item,int count,int stackLimit,int slotLimit){this.slot=slot;this.item=item;this.count=count;this.stackLimit=stackLimit;this.slotLimit=slotLimit;}
        static Row read(ByteBuf b){
            Row row=new Row(b.readInt(),nullableText(b),b.readInt(),b.readInt(),b.readInt());
            row.emptyCarrier=b.readBoolean();
            if(b.readBoolean()){row.contents=new Contents(readText(b),b.readInt(),b.readBoolean());}
            return row;
        }
        void write(ByteBuf b){b.writeInt(slot);writeNullable(b,item);b.writeInt(count);b.writeInt(stackLimit);b.writeInt(slotLimit);
            b.writeBoolean(emptyCarrier);b.writeBoolean(contents!=null);
            if(contents!=null){writeText(b,contents.identity);b.writeInt(contents.amountMb);b.writeBoolean(contents.partial);}
        }
    }
    public static final class FluidRow {
        public String identity;public int amount,capacity;
        public boolean separateInput;
        FluidRow(String identity,int amount,int capacity){this.identity=identity;this.amount=amount;this.capacity=capacity;}
        static FluidRow read(ByteBuf b){
            FluidRow row=new FluidRow(nullableText(b),b.readInt(),b.readInt());row.separateInput=b.readBoolean();return row;
        }
        void write(ByteBuf b){writeNullable(b,identity);b.writeInt(amount);b.writeInt(capacity);b.writeBoolean(separateInput);}
    }
    public static final class Port {
        public String worldKey,adapter;public int dimension,x,y,z,slot,side,inventorySlots,adapterVersion,axis;
        Port(){}
        public static Port item(Endpoint e){Port p=base(e);return p;}
        public static Port fluid(GenericFluidPort.Address e){Port p=new Port();p.worldKey=e.worldKey;p.dimension=e.dimension;p.x=e.x;p.y=e.y;p.z=e.z;p.side=e.side;p.adapter="fluid-api";p.adapterVersion=1;p.slot=0;p.inventorySlots=0;return p;}
        private static Port base(Endpoint e){Port p=new Port();p.worldKey=e.worldKey;p.dimension=e.dimension;p.x=e.x;p.y=e.y;p.z=e.z;p.axis=e.doubleChestAxis;p.slot=e.slot;p.side=e.side;p.inventorySlots=e.inventorySlots;p.adapter=e.adapter;p.adapterVersion=e.adapterVersion;return p;}
        static Port read(ByteBuf b){Port p=new Port();p.worldKey=readText(b);p.dimension=b.readInt();p.x=b.readInt();p.y=b.readInt();p.z=b.readInt();p.slot=b.readInt();p.side=b.readByte();p.inventorySlots=b.readInt();p.adapterVersion=b.readInt();p.adapter=readText(b);p.axis=b.readByte();return p;}
        void write(ByteBuf b){writeText(b,worldKey);b.writeInt(dimension);b.writeInt(x);b.writeInt(y);b.writeInt(z);b.writeInt(slot);b.writeByte(side);b.writeInt(inventorySlots);b.writeInt(adapterVersion);writeText(b,adapter);b.writeByte(axis);}
        String key(){return worldKey+'|'+dimension+'|'+x+'|'+y+'|'+z+'|'+slot+'|'+side+'|'+inventorySlots+'|'+adapterVersion+'|'+adapter+'|'+axis;}
        @Override public int hashCode(){return key().hashCode();}
        @Override public boolean equals(Object other){return other instanceof Port&&key().equals(((Port)other).key());}
        Endpoint endpoint(){return axis==0?Endpoint.inventory(worldKey,dimension,x,y,z,inventorySlots,slot,side):Endpoint.doubleChest(worldKey,dimension,x,y,z,axis,slot);}
        GenericFluidPort.Address address(){return new GenericFluidPort.Address(worldKey,dimension,x,y,z,side);}
    }
    // 在交给 Forge 编码之前检查实际字节数，超限返回 UNKNOWN，绝不截断身份。
    public static boolean fits(IMessage message){
        ByteBuf buffer=io.netty.buffer.Unpooled.buffer(256,30000);
        try{message.toBytes(buffer);return true;}
        catch(IndexOutOfBoundsException|IllegalArgumentException tooLarge){return false;}
        finally{buffer.release();}
    }
    private static int bounded(int value,int min,int max){if(value<min||value>max){throw new IllegalArgumentException("协议列表规模无效");}return value;}
    static String readText(ByteBuf b){int length=bounded(b.readInt(),0,65536);if(length>b.readableBytes()){throw new IllegalArgumentException("协议文本长度超出数据包");}byte[] bytes=new byte[length];b.readBytes(bytes);return new String(bytes,StandardCharsets.UTF_8);}
    static String nullableText(ByteBuf b){return b.readBoolean()?readText(b):null;}
    static void writeText(ByteBuf b,String value){byte[] bytes=(value==null?"":value).getBytes(StandardCharsets.UTF_8);if(bytes.length>65536){throw new IllegalArgumentException("协议文本过长");}b.writeInt(bytes.length);b.writeBytes(bytes);}
    static void writeNullable(ByteBuf b,String value){b.writeBoolean(value!=null);if(value!=null){writeText(b,value);}}
}
