package org.betterautosteve.client;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;
import java.nio.charset.StandardCharsets;

/** 只在电梯等待或实际过门时请求。门的关闭权永远留在服务端本次连接。 */
public final class RemoteWalking implements BoundedWalkingNavigator.DoorControl {
    private static final int POSITION=0,OPEN=1,CLOSE=2;
    private final int dimension;
    private Request pending,opened;
    private int waiting;

    RemoteWalking(int dimension){this.dimension=dimension;}

    public static final class Request implements IMessage {
        public long session,id;
        public int dimension;
        int kind;
        long opening;
        NativeWalkingDoor.Door door;
        Reply reply;
        public Request(){}
        Request(int dimension,int kind,NativeWalkingDoor.Door door,long opening){
            this.dimension=dimension;this.kind=kind;this.door=door;this.opening=opening;
        }
        @Override public void toBytes(ByteBuf b){
            b.writeLong(session).writeLong(id).writeInt(dimension).writeByte(kind);
            if(kind==POSITION){return;}
            byte[] bytes=door.block.getBytes(StandardCharsets.UTF_8);
            if(bytes.length==0||bytes.length>256){throw new IllegalArgumentException("门的注册名长度无效");}
            b.writeLong(opening).writeInt(door.x).writeInt(door.y).writeInt(door.z).writeByte(door.direction)
                    .writeBoolean(door.reversed).writeBoolean(door.centered).writeShort(bytes.length).writeBytes(bytes);
        }
        @Override public void fromBytes(ByteBuf b){
            session=b.readLong();id=b.readLong();dimension=b.readInt();kind=b.readUnsignedByte();
            if(kind==POSITION){return;}
            opening=b.readLong();
            int x=b.readInt(),y=b.readInt(),z=b.readInt(),direction=b.readUnsignedByte();
            boolean reversed=b.readBoolean(),centered=b.readBoolean();
            int size=b.readUnsignedShort();
            if((kind!=OPEN&&kind!=CLOSE)||y<0||y>254||Math.abs((long)x)>29999984||Math.abs((long)z)>29999984
                    ||direction>3||size<1||size>256||size>b.readableBytes()){
                throw new IllegalArgumentException("联机门请求无效");
            }
            byte[] bytes=new byte[size];b.readBytes(bytes);
            door=new NativeWalkingDoor.Door(x,y,z,direction,new String(bytes,StandardCharsets.UTF_8),reversed,centered,true,
                    NativeWalkingDoor.State.CLOSED);
        }
        boolean accepts(Reply value){
            return value.session==session&&value.id==id&&value.dimension==dimension&&value.kind==kind&&reply==null;
        }
    }

    public static final class Reply implements IMessage {
        long session,id;
        int dimension,kind;
        boolean ok,done;
        double x,y,z;
        public Reply(){}
        public Reply(Request request){
            session=request.session;id=request.id;dimension=request.dimension;kind=request.kind;
        }
        @Override public void toBytes(ByteBuf b){
            b.writeLong(session).writeLong(id).writeInt(dimension).writeByte(kind).writeBoolean(ok).writeBoolean(done)
                    .writeDouble(x).writeDouble(y).writeDouble(z);
        }
        @Override public void fromBytes(ByteBuf b){
            session=b.readLong();id=b.readLong();dimension=b.readInt();kind=b.readUnsignedByte();ok=b.readBoolean();done=b.readBoolean();
            x=b.readDouble();y=b.readDouble();z=b.readDouble();
        }
    }

    public static final class Server {
        private Request opened;
        private NativeWalkingDoor.Ownership owner;
        public void cancel(){opened=null;owner=null;}
        public Reply handle(Object player,Request request,double x,double y,double z){
            Reply reply=new Reply(request);
            try{
                if(request.kind==POSITION){
                    if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)){return reply;}
                    reply.x=x;reply.y=y;reply.z=z;reply.done=true;
                }else if(request.kind==OPEN&&request.opening==0){
                    cancel();
                    owner=NativeWalkingDoor.open(player,request.door);
                    opened=request;reply.done=true;
                }else if(request.kind==CLOSE&&opened!=null&&request.opening==opened.id
                        &&opened.session==request.session&&opened.dimension==request.dimension&&opened.door.sameLayout(request.door)){
                    // 已有他人开门时 owner 为空。本轮只通行，不代关。
                    reply.done=owner==null||NativeWalkingDoor.close(player,owner);
                    if(reply.done){cancel();}
                }else{return reply;}
                reply.ok=true;
            }catch(ReflectiveOperationException|RuntimeException|LinkageError failed){cancel();}
            return reply;
        }
    }

    void position(BoundedWalkingNavigator walk,String episode){
        Reply reply=poll(POSITION,null);
        if(reply!=null){
            if(!reply.done||!Double.isFinite(reply.x)||!Double.isFinite(reply.y)||!Double.isFinite(reply.z)){
                throw new IllegalStateException("电梯服务端坐标无效");
            }
            walk.observeServerPosition(episode,reply.dimension,reply.id,reply.x,reply.y,reply.z);
        }
    }
    void endPosition(){
        if(pending!=null&&pending.kind==POSITION){cancel();}
    }
    private Reply poll(int kind,NativeWalkingDoor.Door door){
        if(pending==null){pending=new Request(dimension,kind,door,opened==null?0:opened.id);waiting=0;}
        if(pending.kind!=kind||door!=null&&!door.sameLayout(pending.door)){throw new IllegalStateException("导航目标改变");}
        if(++waiting>100){throw new IllegalStateException("等待联机导航确认超时");}
        Reply reply=RemoteProtocolClient.walk(pending);
        if(reply==null){return null;}
        if(!reply.ok){throw new IllegalStateException(kind==POSITION?"电梯服务端位置未确认":"服务器未确认通道门交互");}
        if(kind==OPEN){opened=pending;}
        pending=null;return reply;
    }
    @Override public boolean open(NativeWalkingDoor.Door door){
        if(opened==null&&poll(OPEN,door)==null){return false;}
        if(!opened.door.sameLayout(door)){throw new IllegalStateException("开门后通道变化");}
        return true;
    }
    @Override public boolean close(NativeWalkingDoor.Door door){
        if(opened==null||!opened.door.sameLayout(door)){throw new IllegalStateException("关门归属无效");}
        Reply reply=poll(CLOSE,door);
        if(reply==null||!reply.done){return false;}
        opened=null;return true;
    }
    @Override public void cancel(){
        if(pending!=null||opened!=null){RemoteProtocolClient.cancel();}
        pending=null;opened=null;
    }
}
