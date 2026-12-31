package org.betterautosteve.client;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import org.betterautosteve.network.RemoteProtocol;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.inventory.GenericFluidPort.Address;

/** 只构造通信输入，验证实际回执解析和断线隔离，不产生库存或点击。 */
public final class RemoteReceiptTest {
    public static final class Client {
        final Object handler=new Object();
        public Object func_147114_u(){return handler;}
    }
    private static void text(ByteBuf b,String value){
        byte[] bytes=value.getBytes(StandardCharsets.UTF_8);
        b.writeInt(bytes.length);b.writeBytes(bytes);
    }
    private static RemoteProtocol.Snapshot receipt(int slot,int tanks){
        ByteBuf b=Unpooled.buffer();
        try{
            b.writeLong(9);b.writeLong(1);b.writeByte(1);text(b,"");
            b.writeInt(slot<0?0:1);
            if(slot>=0){
                b.writeInt(slot);b.writeBoolean(true);text(b,"iron");b.writeInt(2);b.writeInt(64);b.writeInt(64);b.writeBoolean(false);
            }
            b.writeInt(tanks);
            for(int i=0;i<tanks;i++){
                b.writeBoolean(true);text(b,"5:water:null");b.writeInt(300);b.writeInt(1000);
            }
            RemoteProtocol.Snapshot result=new RemoteProtocol.Snapshot();result.fromBytes(b);return result;
        }finally{b.release();}
    }
    private static void rejected(RemoteProtocol.Snapshot reply,RemoteOp op){
        try{RemoteRun.serverRead(reply,op);throw new AssertionError("未知、错槽或错罐回执不能进入库存");}
        catch(IllegalStateException expected){/* 由 RemoteRun 暂停整轮。 */}
    }
    private static void rejectMove(RemoteProtocol.Moved reply,RemoteOp op){
        try{RemoteMove.receipt(op,reply);throw new AssertionError("无效搬运回执不能推进本轮");}
        catch(IllegalStateException expected){/* 现场不明时不得重发。 */}
    }
    private static void checkTransfer(Endpoint endpoint){
        RemoteOp take=new RemoteOp(RemoteOp.Kind.TAKE,endpoint,null,"iron",2,null);
        RemoteProtocol.Moved reply=new RemoteProtocol.Moved();
        reply.state=receipt(6,0);reply.moved=2;
        for(int i=0;i<36;i++){reply.bag.add(receipt(i,0).rows.get(0));}
        assert RemoteMove.receipt(take,reply).slots.get(6).count==2;
        reply.moved=3;rejectMove(reply,take);
        reply.moved=-1;rejectMove(reply,take);
        reply.moved=2;reply.state=receipt(5,0);rejectMove(reply,take);
        reply.state=receipt(6,0);
        java.util.Collections.swap(reply.bag,0,35);rejectMove(reply,take);
        java.util.Collections.swap(reply.bag,0,35);
        reply.bag.remove(35);rejectMove(reply,take);
    }
    public static void main(String[] args)throws Exception {
        RemoteOp item=new RemoteOp(RemoteOp.Kind.READ,Endpoint.inventory("world",0,1,2,3,27,6,-1),null,null,0,null);
        checkTransfer(item.item);
        assert RemoteRun.serverRead(receipt(6,0),item).slots.get(6).count==2;
        rejected(receipt(0,0),item);
        RemoteProtocol.Snapshot unknown=receipt(6,0);unknown.status=0;rejected(unknown,item);
        RemoteProtocol.Snapshot inaccessible=receipt(-1,0);
        inaccessible.status=4;inaccessible.reason="已绑定输出槽没有允许取出的访问面";
        assert RemoteRun.surveyRead(inaccessible,item).unavailable.equals(inaccessible.reason);
        rejected(inaccessible,item);
        try{RemoteRun.surveyRead(unknown,item);throw new AssertionError("未知回执不能转换成局部不可读");}
        catch(IllegalStateException expected){/* 保留 UNKNOWN 屏障。 */}
        Address at=new Address("world",0,1,2,3,0);
        RemoteOp output=new RemoteOp(RemoteOp.Kind.READ,null,at,null,0,null);
        assert RemoteRun.serverRead(receipt(-1,2),output).fluids.get("5:water:null")==600;
        RemoteOp input=new RemoteOp(RemoteOp.Kind.READ,null,at,"5:water:null",1,null);
        assert RemoteRun.serverRead(receipt(-1,1),input).tank.amountMb==300;
        rejected(receipt(-1,2),input);
        rejected(receipt(-1,1),new RemoteOp(RemoteOp.Kind.READ,null,at,"3:oil:null",1,null));
        Client mc=new Client();RemoteProtocolClient.connect(mc,"first");
        assert RemoteProtocolClient.waiting();
        Field session=RemoteProtocolClient.class.getDeclaredField("session");session.setAccessible(true);
        Field sent=RemoteProtocolClient.class.getDeclaredField("sent");sent.setAccessible(true);sent.setBoolean(null,true);
        RemoteProtocol.HelloReply reply=new RemoteProtocol.HelloReply();reply.session=session.getLong(null);
        Method receive=RemoteProtocolClient.class.getDeclaredMethod("receive",Object.class,cpw.mods.fml.common.network.simpleimpl.IMessage.class);
        receive.setAccessible(true);receive.invoke(null,new Object(),reply);RemoteProtocolClient.connect(mc,"first");
        assert RemoteProtocolClient.waiting();
        receive.invoke(null,mc.handler,reply);RemoteProtocolClient.connect(mc,"first");assert RemoteProtocolClient.ready();
        Field pending=RemoteProtocolClient.class.getDeclaredField("pending");pending.setAccessible(true);
        RemoteProtocolClient.Query slow=new RemoteProtocolClient.Query(15,true);
        pending.set(null,slow);
        for(int tick=0;tick<200;tick++){assert slow.pollMove()==null;}
        try{slow.pollMove();throw new AssertionError("超时必须暂停");}
        catch(IllegalStateException expected){
            assert pending.get(null)==slow:"必须保留待撤销请求，直至暂停交还执行权";
        }
        pending.set(null,null);
        RemoteProtocolClient.connect(mc,"second");sent.setBoolean(null,true);
        receive.invoke(null,mc.handler,reply);RemoteProtocolClient.connect(mc,"second");assert RemoteProtocolClient.waiting();
        for(int i=0;i<101;i++){RemoteProtocolClient.connect(mc,"second");}
        reply.session=session.getLong(null);receive.invoke(null,mc.handler,reply);RemoteProtocolClient.connect(mc,"second");
        assert !RemoteProtocolClient.ready()&&RemoteProtocolClient.status().contains("服务端")
                &&RemoteProtocolClient.status().contains("无法启动")&&!RemoteProtocolClient.status().contains("原生窗口");
        assert RemoteProtocol.VERSION>3&&!RemoteProtocol.CHANNEL.equals("bas-stock-v3");
        RemoteProtocolClient.disconnect();assert RemoteProtocolClient.status().isEmpty()&&RemoteProtocolClient.state()==0;
        System.out.println("RemoteReceiptTest OK");
    }
}
