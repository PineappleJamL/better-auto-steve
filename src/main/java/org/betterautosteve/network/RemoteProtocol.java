package org.betterautosteve.network;

import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericInventoryPort;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** 双端库存核验协议。只读、按会话配置端口、拒绝未加载区块。 */
public final class RemoteProtocol {
    public static final int VERSION=1;
    public static final String CHANNEL="bas-remote";
    private static final class Channel { static final SimpleNetworkWrapper VALUE=NetworkRegistry.INSTANCE.newSimpleChannel(CHANNEL); }
    public static SimpleNetworkWrapper network(){return Channel.VALUE;}
    private static final ConcurrentMap<String,Set<String>> PORTS=new ConcurrentHashMap<String,Set<String>>();
    private static boolean registered;
    private RemoteProtocol(){}

    public static synchronized void initialize(){
        if(registered){return;}
        network().registerMessage(new HelloHandler(),Hello.class,0,Side.SERVER);
        network().registerMessage(new ConfigureHandler(),Configure.class,1,Side.SERVER);
        network().registerMessage(new QueryHandler(),Query.class,2,Side.SERVER);
        registered=true;
    }

    public static final class Hello implements IMessage {
        int version=VERSION;
        public Hello(){}
        public void fromBytes(ByteBuf b){version=b.readInt();}
        public void toBytes(ByteBuf b){b.writeInt(version);}
    }
    public static final class HelloReply implements IMessage {
        public int version,status;
        public String reason="";
        public HelloReply(){}
        HelloReply(int version,int status,String reason){this.version=version;this.status=status;this.reason=reason==null?"":reason;}
        public void fromBytes(ByteBuf b){version=b.readInt();status=b.readInt();reason=readText(b);}
        public void toBytes(ByteBuf b){b.writeInt(version);b.writeInt(status);writeText(b,reason);}
    }
    public static final class Configure implements IMessage {
        final List<Port> ports=new ArrayList<Port>();
        public Configure(){}
        public Configure(List<Port> ports){this.ports.addAll(ports);}
        public void fromBytes(ByteBuf b){int n=bounded(b.readInt(),0,4096);for(int i=0;i<n;i++){ports.add(Port.read(b));}}
        public void toBytes(ByteBuf b){b.writeInt(ports.size());for(Port port:ports){port.write(b);}}
    }
    public static final class Query implements IMessage {
        public long requestId;
        public Port port;
        public int kind;
        public Query(){}
        public Query(long requestId,Port port,int kind){this.requestId=requestId;this.port=port;this.kind=kind;}
        public void fromBytes(ByteBuf b){requestId=b.readLong();kind=b.readByte();port=Port.read(b);}
        public void toBytes(ByteBuf b){b.writeLong(requestId);b.writeByte(kind);port.write(b);}
    }
    public static final class Snapshot implements IMessage {
        public long requestId;
        public int status;
        public String reason="";
        public final List<Row> rows=new ArrayList<Row>();
        public final List<FluidRow> fluids=new ArrayList<FluidRow>();
        public Snapshot(){}
        Snapshot(long id,int status,String reason){requestId=id;this.status=status;this.reason=reason==null?"":reason;}
        public void fromBytes(ByteBuf b){
            requestId=b.readLong();status=b.readByte();reason=readText(b);
            int rowCount=bounded(b.readInt(),0,4096);
            for(int i=0;i<rowCount;i++){rows.add(Row.read(b));}
            int fluidCount=bounded(b.readInt(),0,256);
            for(int i=0;i<fluidCount;i++){fluids.add(FluidRow.read(b));}
        }
        public void toBytes(ByteBuf b){
            b.writeLong(requestId);b.writeByte(status);writeText(b,reason);
            b.writeInt(rows.size());for(Row row:rows){row.write(b);}
            b.writeInt(fluids.size());for(FluidRow row:fluids){row.write(b);}
        }
    }
    public static final class Row {
        public int slot,count,stackLimit,slotLimit;public String item;
        Row(int slot,String item,int count,int stackLimit,int slotLimit){this.slot=slot;this.item=item;this.count=count;this.stackLimit=stackLimit;this.slotLimit=slotLimit;}
        static Row read(ByteBuf b){return new Row(b.readInt(),nullableText(b),b.readInt(),b.readInt(),b.readInt());}
        void write(ByteBuf b){b.writeInt(slot);writeNullable(b,item);b.writeInt(count);b.writeInt(stackLimit);b.writeInt(slotLimit);}
    }
    public static final class FluidRow {
        public String identity;public int amount,capacity;
        FluidRow(String identity,int amount,int capacity){this.identity=identity;this.amount=amount;this.capacity=capacity;}
        static FluidRow read(ByteBuf b){return new FluidRow(nullableText(b),b.readInt(),b.readInt());}
        void write(ByteBuf b){writeNullable(b,identity);b.writeInt(amount);b.writeInt(capacity);}
    }
    public static final class Port {
        public String worldKey,adapter;public int dimension,x,y,z,slot,side,inventorySlots,adapterVersion;
        Port(){}
        public static Port item(Endpoint e){Port p=base(e);return p;}
        public static Port fluid(GenericFluidPort.Address e){Port p=new Port();p.worldKey=e.worldKey;p.dimension=e.dimension;p.x=e.x;p.y=e.y;p.z=e.z;p.side=e.side;p.adapter="fluid-api";p.adapterVersion=1;p.slot=0;p.inventorySlots=0;return p;}
        private static Port base(Endpoint e){Port p=new Port();p.worldKey=e.worldKey;p.dimension=e.dimension;p.x=e.x;p.y=e.y;p.z=e.z;p.slot=e.slot;p.side=e.side;p.inventorySlots=e.inventorySlots;p.adapter=e.adapter;p.adapterVersion=e.adapterVersion;return p;}
        static Port read(ByteBuf b){Port p=new Port();p.worldKey=readText(b);p.dimension=b.readInt();p.x=b.readInt();p.y=b.readInt();p.z=b.readInt();p.slot=b.readInt();p.side=b.readByte();p.inventorySlots=b.readInt();p.adapterVersion=b.readInt();p.adapter=readText(b);return p;}
        void write(ByteBuf b){writeText(b,worldKey);b.writeInt(dimension);b.writeInt(x);b.writeInt(y);b.writeInt(z);b.writeInt(slot);b.writeByte(side);b.writeInt(inventorySlots);b.writeInt(adapterVersion);writeText(b,adapter);}
        String key(){return worldKey+'|'+dimension+'|'+x+'|'+y+'|'+z+'|'+slot+'|'+side+'|'+inventorySlots+'|'+adapterVersion+'|'+adapter;}
        @Override public int hashCode(){return key().hashCode();}
        @Override public boolean equals(Object other){return other instanceof Port&&key().equals(((Port)other).key());}
        Endpoint endpoint(){return Endpoint.inventory(worldKey,dimension,x,y,z,inventorySlots,slot,side);}
        GenericFluidPort.Address address(){return new GenericFluidPort.Address(worldKey,dimension,x,y,z,side);}
    }
    private static final class HelloHandler implements IMessageHandler<Hello,HelloReply>{
        public HelloReply onMessage(Hello message,MessageContext context){
            Object player=player(context);String key=uuid(player);
            if(message.version!=VERSION){return new HelloReply(VERSION,2,"协议版本不匹配，回退仅客户端核验");}
            if(key!=null){PORTS.remove(key);}
            return new HelloReply(VERSION,1,"服务端直接核验已启用；仅查询已配置且已加载端口");
        }
    }
    private static final class ConfigureHandler implements IMessageHandler<Configure,IMessage>{
        public IMessage onMessage(Configure message,MessageContext context){
            Object player=player(context);String key=uuid(player);
            if(key==null||message.ports.size()>4096){return null;}
            Set<String> accepted=new LinkedHashSet<String>();
            for(Port port:message.ports){if(valid(port)){accepted.add(port.key());}}
            PORTS.put(key,Collections.unmodifiableSet(accepted));return null;
        }
    }
    private static final class QueryHandler implements IMessageHandler<Query,Snapshot>{
        public Snapshot onMessage(Query message,MessageContext context){
            Object player=player(context);String key=uuid(player);
            if(key==null||message.port==null||!valid(message.port)||!PORTS.getOrDefault(key,Collections.<String>emptySet()).contains(message.port.key())){
                return new Snapshot(message.requestId,2,"端口未在本次配置清单中，拒绝远程核验");
            }
            try{
                if(player==null||number(field(player,"dimension","field_71093_bK"))!=message.port.dimension){return unknown(message,"玩家维度已变化");}
                Object world=field(player,"worldObj","field_70170_p");
                if(!loaded(world,message.port.x,message.port.z)){return unknown(message,"端口区块当前未加载");}
                if(message.kind==0){return inventory(message,player,world);}
                if(message.kind==1){return fluid(message,player);}
                return new Snapshot(message.requestId,2,"核验类型无效");
            }catch(Exception|LinkageError error){return unknown(message,detail(error));}
        }
        private Snapshot inventory(Query q,Object player,Object world)throws Exception{
            if(!"inventory-api".equals(q.port.adapter)||q.port.inventorySlots<1||q.port.inventorySlots>4096){return new Snapshot(q.requestId,2,"未配置正规物品库存端口");}
            GenericInventoryPort port=new GenericInventoryPort(player,q.port.worldKey,true);
            Endpoint endpoint=q.port.endpoint();List<TaskRuntime.Slot> slots=port.readAll(endpoint);
            Snapshot result=new Snapshot(q.requestId,1,"服务端已核验已加载端口");
            for(TaskRuntime.Slot slot:slots){result.rows.add(new Row(slot.endpoint.slot,slot.item,slot.count,slot.stackLimit,slot.slotLimit));}
            return result;
        }
        private Snapshot fluid(Query q,Object player)throws Exception{
            if(!"fluid-api".equals(q.port.adapter)){return new Snapshot(q.requestId,2,"未配置正规流体端口");}
            GenericFluidPort.Observation observation=new GenericFluidPort(player,q.port.worldKey).capture(q.port.address());
            Snapshot result=new Snapshot(q.requestId,1,"服务端已核验已加载端口");
            for(GenericFluidPort.Tank tank:observation.tanks){result.fluids.add(new FluidRow(tank.identity,tank.amountMb,tank.capacityMb));}
            return result;
        }
    }
    private static boolean valid(Port p){return p!=null&&p.worldKey!=null&&p.worldKey.length()>0&&p.worldKey.length()<=65536&&p.dimension>=-4096&&p.dimension<=4096&&p.y>=0&&p.y<=255&&Math.abs((long)p.x)<=29999984&&Math.abs((long)p.z)<=29999984&&p.side>=-1&&p.side<=5&&p.adapterVersion>0&&p.adapter!=null&&p.adapter.length()<=256&&(p.inventorySlots>=0&&p.inventorySlots<=4096)&&p.slot>=0&&p.slot<4096;}
    private static Snapshot unknown(Query q,String reason){return new Snapshot(q.requestId,0,reason==null?"端口未知":reason);}
    private static boolean loaded(Object world,int x,int z)throws Exception{
        if(world==null){return false;}
        Object provider=call(world,new Class<?>[0],new Object[0],"getChunkProvider","func_72964_e");
        if(provider==null){return false;}
        Object loaded=call(provider,new Class<?>[]{int.class,int.class},new Object[]{x>>4,z>>4},"chunkExists","func_73149_a");
        return Boolean.TRUE.equals(loaded);
    }
    private static Object player(MessageContext context){try{return field(context.getClass().getMethod("getServerHandler").invoke(context),"playerEntity","field_147369_b");}catch(Exception e){return null;}}
    private static String uuid(Object player){try{return String.valueOf(call(player,new Class<?>[0],new Object[0],"getUniqueID","func_110124_au"));}catch(Exception e){return null;}}
    private static String detail(Throwable e){while(e.getCause()!=null&&e.getCause()!=e){e=e.getCause();}return e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();}
    private static Object field(Object target,String... names)throws Exception{if(target==null){throw new IllegalStateException("缺少服务器玩家");}for(Class<?> c=target.getClass();c!=null;c=c.getSuperclass()){for(String name:names){try{Field f=c.getDeclaredField(name);f.setAccessible(true);return f.get(target);}catch(NoSuchFieldException absent){}}}throw new NoSuchFieldException(names[0]);}
    private static Object call(Object target,Class<?>[] types,Object[] args,String... names)throws Exception{if(target==null){throw new IllegalStateException("缺少世界对象");}for(Class<?> c=target.getClass();c!=null;c=c.getSuperclass()){for(String name:names){try{Method m=c.getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(target,args);}catch(NoSuchMethodException absent){}}}throw new NoSuchMethodException(names[0]);}
    private static int number(Object value){return ((Number)value).intValue();}
    private static int bounded(int value,int min,int max){if(value<min||value>max){throw new IllegalArgumentException("协议列表规模无效");}return value;}
    private static String readText(ByteBuf b){int length=bounded(b.readInt(),0,65536);if(length>b.readableBytes()){throw new IllegalArgumentException("协议文本长度超出数据包");}byte[] bytes=new byte[length];b.readBytes(bytes);return new String(bytes,StandardCharsets.UTF_8);}
    private static String nullableText(ByteBuf b){return b.readBoolean()?readText(b):null;}
    private static void writeText(ByteBuf b,String value){byte[] bytes=(value==null?"":value).getBytes(StandardCharsets.UTF_8);if(bytes.length>65536){throw new IllegalArgumentException("协议文本过长");}b.writeInt(bytes.length);b.writeBytes(bytes);}
    private static void writeNullable(ByteBuf b,String value){b.writeBoolean(value!=null);if(value!=null){writeText(b,value);}}
}
