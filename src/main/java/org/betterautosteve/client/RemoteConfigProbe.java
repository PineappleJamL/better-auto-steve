package org.betterautosteve.client;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.betterautosteve.client.ConfigurationRead.Kind;
import org.betterautosteve.client.ConfigurationRead.Request;
import org.betterautosteve.client.ConfigurationRead.Result;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Observation;
import org.betterautosteve.inventory.GtVirtualCircuit;
import org.betterautosteve.inventory.WorkbenchAdapter;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.betterautosteve.client.NativeContainerConfigurationClient.field;
import static org.betterautosteve.task.RemoteMachineRoute.text;

/** 配置专用只读请求。网络线程只解码有界数据，玩家、世界及开窗凭据均由本次服务端会话提供。 */
public final class RemoteConfigProbe {
    private RemoteConfigProbe(){}
    private static final int MAX=29000;
    private static void require(boolean valid){
        if(!valid){throw new IllegalArgumentException("联机配置数据与请求不符");}
    }
    public static final class Query implements IMessage {
        public long session,id;
        public int dimension;
        long opening;
        int window,x,y,z,side;
        private Kind kind;
        private boolean serial,fill,collection,binding;
        private final Set<String> fluids=new LinkedHashSet<>();
        Reply reply;
        public Query(){}
        Query(Request r,long opening,int window){
            this.opening=opening;this.window=window;
            dimension=r.dimension;x=r.x;y=r.y;z=r.z;side=r.side;kind=r.kind;
            serial=r.serialInventoryLayout;fill=r.fillDirection;
            collection=!r.requiredFluids.isEmpty();
            if(kind==Kind.FLUID){
                binding=!r.automaticFluid;
                require(r.checkedFluidIdentity!=null&&r.nativeSlotWindow==(opening!=0));
                if(collection){fluids.addAll(r.requiredFluids);}else{fluids.add(r.checkedFluidIdentity);}
            }else{
                require(!r.nativeSlotWindow&&!collection&&(kind!=Kind.INVENTORY||r.automaticInventory));
            }
            validate();
        }
        private void validate(){
            require(Math.abs((long)x)<=29999984&&Math.abs((long)z)<=29999984&&y>=0&&y<=255&&side>=-1&&side<=5);
            require(opening==0&&window==0||opening>0&&kind==Kind.FLUID&&window>0&&window<=255);
            require(!serial||kind==Kind.INVENTORY);
            require(!binding||kind==Kind.FLUID&&!collection&&opening==0&&side>=0);
            if(kind==Kind.FLUID){
                require(!fluids.isEmpty()&&fluids.size()<=32&&(collection?!fill:fluids.size()==1));
            }else{
                require(!collection&&!fill&&fluids.isEmpty()&&(kind==Kind.INVENTORY||kind==Kind.FLUID_SOURCE_DISCOVERY
                        ||kind==Kind.CAPABILITIES||kind==Kind.CIRCUIT||kind==Kind.WORKBENCH));
            }
        }
        Request request(String player){
            validate();
            String k="paired";
            if(serial){return Request.serialInventoryLayout(k,k,k,player,k,dimension,x,y,z,0,side);}
            if(kind==Kind.FLUID_SOURCE_DISCOVERY){return Request.fluidStore(k,k,k,player,k,dimension,x,y,z,0);}
            if(collection){return Request.collectionFluid(k,k,k,player,k,dimension,x,y,z,0,side,fluids,opening!=0);}
            String identity=fluids.isEmpty()?null:fluids.iterator().next();
            if(opening!=0){return Request.nativeFluidWindow(k,k,k,player,k,dimension,x,y,z,0,side,identity,fill);}
            return new Request(k,k,k,player,k,dimension,x,y,z,0,kind,side,identity,fill,kind==Kind.INVENTORY,kind==Kind.FLUID&&!binding);
        }
        @Override public void toBytes(ByteBuf b){
            validate();
            b.writeLong(session).writeLong(id).writeInt(dimension).writeInt(x).writeInt(y).writeInt(z)
                    .writeByte(side).writeByte(kind.ordinal()).writeLong(opening).writeByte(window)
                    .writeByte((serial?1:0)|(fill?2:0)|(collection?4:0)|(binding?8:0)).writeByte(fluids.size());
            for(String identity:fluids){text(b,identity);}
        }
        @Override public void fromBytes(ByteBuf b){
            require(b.readableBytes()<=30000);
            session=b.readLong();id=b.readLong();dimension=b.readInt();x=b.readInt();y=b.readInt();z=b.readInt();
            side=b.readByte();int code=b.readUnsignedByte();require(code<Kind.values().length);kind=Kind.values()[code];
            opening=b.readLong();window=b.readUnsignedByte();int flags=b.readUnsignedByte();require(flags<=15);binding=(flags&8)!=0;
            serial=(flags&1)!=0;fill=(flags&2)!=0;collection=(flags&4)!=0;
            int count=b.readUnsignedByte();require(count<=32);fluids.clear();
            for(int i=0;i<count;i++){require(fluids.add(text(b)));}
            require(!b.isReadable()&&id>opening);validate();
        }
    }

    public static final class Reply implements IMessage {
        long session,id;
        String error="";
        byte[] payload=new byte[0];
        public Reply(){}
        Reply(Query query){session=query.session;id=query.id;}
        boolean matches(Query query){return query.id==id&&query.session==session&&query.reply==null;}
        @Override public void toBytes(ByteBuf b){
            b.writeLong(session).writeLong(id);text(b,error);
            b.writeShort(payload.length).writeBytes(payload);
        }
        @Override public void fromBytes(ByteBuf b){
            require(b.readableBytes()<=30000);session=b.readLong();id=b.readLong();error=text(b);
            int length=b.readUnsignedShort();require(length<=MAX&&length==b.readableBytes()&&(length==0||error.isEmpty()));
            payload=new byte[length];b.readBytes(payload);
        }
        Capacity capacity(boolean optional){
            if(!error.isEmpty()){throw new IllegalStateException(error);}
            require(payload.length==4);
            ByteBuf in=Unpooled.wrappedBuffer(payload);
            try{
                int size=in.readInt();
                if(size==0&&optional){return null;}
                if(size<=0){throw new IllegalArgumentException("所选面不允许该流体通过");}
                return Capacity.fluid(size);
            }finally{in.release();}
        }
        Result read(Request r,Map<String,Integer> limits){
            if(!error.isEmpty()){throw new IllegalStateException(error);}
            ByteBuf in=Unpooled.wrappedBuffer(payload);
            try{
                Result result;
                switch(r.kind){
                    case INVENTORY:result=RemoteLayoutRead.read(in,r,limits);break;
                    case FLUID:result=Result.remoteFluid(r,RemoteFluidRead.read(in,r));break;
                    case FLUID_SOURCE_DISCOVERY:
                        int present=in.readUnsignedByte();require(present<=1);result=Result.fluidStore(r,present==1);break;
                    case WORKBENCH:require(in.readByte()==1);result=new Result(r,"",Collections.emptyList(),true);break;
                    case CIRCUIT:
                        int setting=in.readUnsignedByte();require(setting<=GtVirtualCircuit.MAX_SETTING);
                        Map<String,Object> observed=new LinkedHashMap<>();
                        observed.put("station",point(r,GtVirtualCircuit.ADAPTER).toData());observed.put("setting",setting);
                        observed.put("minimum",GtVirtualCircuit.MIN_SETTING);observed.put("maximum",GtVirtualCircuit.MAX_SETTING);
                        observed.put("capability","GT virtual configuration circuit");
                        result=Result.circuit(r,observed);break;
                    case CAPABILITIES:result=RemoteCapabilityRead.read(in,r);break;
                    default:throw new IllegalArgumentException("不支持的配置核验");
                }
                require(!in.isReadable());return result;
            }finally{in.release();}
        }
    }
    private static Endpoint point(Request r,String adapter){
        return Endpoint.block(r.worldKey,r.dimension,r.x,r.y,r.z,adapter,1,0,-1);
    }
    static final class Proof {
        final long opening;
        final int window,dimension,x,y,z;
        final Object tile,input,output;
        Proof(long opening,int window,int dimension,int x,int y,int z,Object tile,Object input,Object output){
            this.opening=opening;this.window=window;this.dimension=dimension;this.x=x;this.y=y;this.z=z;
            this.tile=tile;this.input=input;this.output=output;
        }
        boolean canClose(long through,int currentWindow,Object actual,Object expected){
            return through==opening&&currentWindow==window&&actual!=null&&actual==expected;
        }
        boolean matches(Query q,Request r,Object current,Object tank){
            return q.opening==opening&&q.window==window&&r.dimension==dimension&&r.x==x&&r.y==y&&r.z==z
                    &&r.nativeSlotWindow&&r.kind==Kind.FLUID&&current==tile&&tank!=null&&tank==(r.fillDirection?input:output);
        }
    }
    public static final class Server {
        private Proof opened;
        private Object storage,container;
        private int remaining;
        public void clear(){opened=null;storage=null;container=null;remaining=0;}
        public void cancel(Object player,long through){
            try{
                if(opened==null||container==null){return;}
                Object actual=field(player,"openContainer","field_71070_bA");
                if(actual==container&&opened.canClose(through,(Integer)field(actual,"windowId","field_75152_c"),actual,container)
                        &&actual!=field(player,"inventoryContainer","field_71069_bz")
                        &&field(field(player,"inventory","field_71071_by"),"itemStack","field_70457_g")==null){
                    ConfigurationClient.NativeUi.method(player.getClass(),new Class<?>[0],"closeScreen","func_71053_j").invoke(player);
                }
            }catch(ReflectiveOperationException|RuntimeException ignored){/* 不能核对原窗时绝不关闭玩家的其它窗口。 */}
            finally{clear();}
        }
        public void tick(Object player){
            if(opened==null&&storage==null){return;}
            try{
                Object current=field(player,"openContainer","field_71070_bA");
                if(container!=null&&current==container){return;}
                container=null;
                if(current!=field(player,"inventoryContainer","field_71069_bz")||--remaining<=0){clear();}
            }catch(ReflectiveOperationException|RuntimeException changed){clear();}
        }
        public RemoteOpening.Reply open(Object player,Object world,RemoteOpening.Request r){
            clear();
            RemoteOpening.Reply reply=RemoteOpening.handle(player,world,r);
            if(reply.window>0&&!r.task&&r.kind==RemoteOpening.GT){
                try{
                    Object container=field(player,"openContainer","field_71070_bA");
                    if(!Boolean.TRUE.equals(TaskRuntimeHost.coords(world,r.x,r.y,r.z,"blockExists","func_72899_e"))){return reply;}
                    Object tile=TaskRuntimeHost.coords(world,r.x,r.y,r.z,"getTileEntity","func_147438_o");
                    Object input=NativeFluidSlot.owner(container,tile,true),output=NativeFluidSlot.owner(container,tile,false);
                    if(input!=null||output!=null){
                        opened=new Proof(r.id,reply.window,r.dimension,r.x,r.y,r.z,tile,input,output);
                        this.container=container;remaining=100;
                    }
                }catch(Exception|LinkageError ignored){/* 无真实液罐证明时，仍允许普通物品选槽，禁止确认液格。 */}
            }
            return reply;
        }
        public Reply handle(Object player,Object world,Query q){
            Proof proof=opened;Object previous=storage;clear();
            Reply reply=new Reply(q);
            ByteBuf out=Unpooled.buffer(128,MAX);
            try{
                Request r=q.request(field(player,"entityUniqueID","field_96093_i").toString());
                NativeConfigurationWindow.ProbeAccess access=new NativeConfigurationWindow.ProbeAccess(player,world,r,previous);
                switch(r.kind){
                    case INVENTORY:RemoteLayoutRead.write(out,player,world,r);break;
                    case FLUID_SOURCE_DISCOVERY:
                        out.writeBoolean(TaskRuntimeHost.readStoredFluids(player,world,r.worldKey,
                                new Address(r.worldKey,r.dimension,r.x,r.y,r.z,0),null)!=null);break;
                    case FLUID:
                        if(q.binding){
                            Address at=new Address(r.worldKey,r.dimension,r.x,r.y,r.z,r.side);
                            Observation fixed=new GenericFluidPort(player,r.worldKey).captureBindingCapacity(at,r.checkedFluidIdentity,r.fillDirection);
                            if(fixed.directionAllowed==null){throw new IllegalStateException("无法核对绑定流体方向");}
                            out.writeInt(fixed.directionAllowed?Math.toIntExact(SerialRecipeCapacity.tankCapacity(fixed)):0);
                            break;
                        }
                        verifyTank(proof,q,r,access.tile);
                        Observation observation=RemoteFluidRead.capture(player,r);
                        verifyTank(proof,q,r,access.tile);
                        RemoteFluidRead.write(out,observation);break;
                    case WORKBENCH:
                        new WorkbenchAdapter(player,r.worldKey).validate(point(r,WorkbenchAdapter.WORKBENCH));
                        out.writeByte(1);break;
                    case CIRCUIT:
                        Map<String,Object> circuit=new GtVirtualCircuit(player,r.worldKey).observe(point(r,GtVirtualCircuit.ADAPTER));
                        out.writeByte((Integer)circuit.get("setting"));break;
                    case CAPABILITIES:RemoteCapabilityRead.write(out,player,r);break;
                    default:throw new IllegalArgumentException("此类配置无法后台核验");
                }
                access.verify();
                if(r.kind==Kind.INVENTORY&&!r.serialInventoryLayout){storage=access.tile;remaining=100;}
                reply.payload=new byte[out.readableBytes()];out.readBytes(reply.payload);
            }catch(Exception|LinkageError denied){
                String reason=denied.getMessage();
                reply.error=reason==null||reason.isEmpty()||reason.length()>256?"服务端无法核实所选方块、访问权限或接口":reason;
            }finally{out.release();}
            return reply;
        }
        private static void verifyTank(Proof proof,Query q,Request r,Object tile)throws ReflectiveOperationException {
            if(r.nativeSlotWindow&&(proof==null||!proof.matches(q,r,tile,NativeFluidSlot.target(tile,r.fillDirection)))){
                throw new IllegalStateException("原生窗口、方块或所选液罐已变化，请重新选择");
            }
        }
    }
}
