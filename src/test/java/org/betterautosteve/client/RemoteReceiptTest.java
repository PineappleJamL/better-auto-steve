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
            b.writeLong(9);b.writeLong(1);b.writeByte(1);b.writeBoolean(false);text(b,"");
            b.writeInt(slot<0?0:1);
            if(slot>=0){
                b.writeInt(slot);b.writeBoolean(true);text(b,"iron");b.writeInt(2);b.writeInt(64);b.writeInt(64);b.writeBoolean(false);b.writeBoolean(false);
            }
            b.writeInt(tanks);
            for(int i=0;i<tanks;i++){
                b.writeBoolean(true);text(b,"5:water:null");b.writeInt(300);b.writeInt(1000);b.writeBoolean(false);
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
    private static void exchangeReceipt(Address fluid){
        String water="5:water:null";
        RemoteProtocol.Moved swap=new RemoteProtocol.Moved();swap.state.status=RemoteProtocol.EXCHANGED;
        for(int slot=0;slot<36;slot++){swap.bag.add(receipt(slot,0).rows.get(0));}
        for(int slot=0;slot<2;slot++){
            RemoteProtocol.Row old=receipt(slot,0).rows.get(0),now=swap.bag.get(slot);
            old.count=1;now.count=1;
            old.item=slot==0?"waterCell":"can";now.item=slot==0?"emptyCell":"waterCan";
            swap.changedBefore.add(old);
        }
        swap.changedBefore.get(0).contents=new org.betterautosteve.inventory.GenericFluidTransfer.Contents(water,1000,false);
        swap.bag.get(1).contents=new org.betterautosteve.inventory.GenericFluidTransfer.Contents(water,1000,true);
        RemoteOp op=new RemoteOp(RemoteOp.Kind.FLUID_FEED,null,fluid,water,144,null);
        ByteBuf wire=Unpooled.buffer();
        try{
            swap.toBytes(wire);RemoteProtocol.Moved reply=new RemoteProtocol.Moved();reply.fromBytes(wire);
            RemoteOp.Result result=RemoteMove.receipt(op,reply);
            assert result.moved==0&&result.exchangeBefore.get(0).item.equals("waterCell")&&result.bag.get(1).item.equals("waterCan");
            reply.moved=144;rejectMove(reply,op);reply.moved=0;
            reply.bag.get(1).contents=new org.betterautosteve.inventory.GenericFluidTransfer.Contents(water,999,true);
            rejectMove(reply,op);
        }finally{wire.release();}
        swap.changedBefore.clear();swap.state.status=RemoteProtocol.NEED_CARRIER;
        swap.need=new RemoteProtocol.CarrierNeed(water,1000,144);
        assert RemoteMove.receipt(op,swap).need.tail==144;
        swap.need=new RemoteProtocol.CarrierNeed(water,1000,145);rejectMove(swap,op);
    }
    private static void spaceReceipt(Endpoint item){
        Address fluid=new Address("world",180,25,65,26,2);
        exchangeReceipt(fluid);
        RemoteProtocol.Moved reply=new RemoteProtocol.Moved();
        reply.state=receipt(-1,0);reply.state.status=RemoteProtocol.NO_SPACE;reply.state.reason="返还需要空位";
        for(int slot=0;slot<36;slot++){reply.bag.add(receipt(slot,0).rows.get(0));}
        for(RemoteOp.Kind kind:new RemoteOp.Kind[]{RemoteOp.Kind.FLUID_FEED,RemoteOp.Kind.FLUID_TAKE,
                RemoteOp.Kind.FLUID_COLLECT,RemoteOp.Kind.FLUID_CLEAR}){
            RemoteOp op=new RemoteOp(kind,null,fluid,"8:chlorine:null",8000,null);
            if(kind!=RemoteOp.Kind.FLUID_FEED){
                rejectMove(reply,op);
                reply.keepSlot=7;
            }
            RemoteOp.Result zero=RemoteMove.receipt(op,reply);
            assert zero.noSpace&&zero.moved==0&&zero.bag.size()==36&&zero.slots.isEmpty()&&zero.fluids.isEmpty()
                    &&zero.unavailable==null;
            reply.keepSlot=7;
            if(kind==RemoteOp.Kind.FLUID_FEED){rejectMove(reply,op);}
            else{assert RemoteMove.receipt(op,reply).keepSlot==7;}
            reply.keepSlot=36;rejectMove(reply,op);reply.keepSlot=-1;
            reply.moved=1;rejectMove(reply,op);reply.moved=0;
            reply.state.status=0;rejectMove(reply,op);
            reply.state.status=4;rejectMove(reply,op);
            reply.state.status=5;rejectMove(reply,op);
            reply.state.status=RemoteProtocol.NO_SPACE;
        }
        for(RemoteOp.Kind kind:new RemoteOp.Kind[]{RemoteOp.Kind.TAKE,RemoteOp.Kind.COLLECT,RemoteOp.Kind.ITEM_CLEAR}){
            assert RemoteMove.receipt(new RemoteOp(kind,item,null,"iron",2,null),reply).noSpace;
        }
        RemoteOp merge=RemoteOp.merge(RemoteOp.take(item,"iron",2,false));
        rejectMove(reply,merge);
        RemoteProtocol.Moved merged=new RemoteProtocol.Moved();
        merged.state=receipt(-1,0);merged.bag.addAll(reply.bag);
        assert merge.serverMove()&&merge.write()&&!merge.deposit();
        assert !RemoteMove.receipt(merge,merged).noSpace;
        merged.moved=1;assert RemoteMove.receipt(merge,merged).moved==1;
        merged.moved=2;rejectMove(merged,merge);merged.moved=1;
        merged.state.nativeCleanup=true;rejectMove(merged,merge);merged.state.nativeCleanup=false;
        merged.state=receipt(-1,1);rejectMove(merged,merge);
        merged.state=receipt(2,0);rejectMove(merged,merge);
        merged.state=receipt(-1,0);merged.bag.remove(35);rejectMove(merged,merge);
        merged.state.status=0;rejectMove(merged,merge);
        rejectMove(reply,RemoteOp.stow(item,"iron",0,2,72));
        rejectMove(reply,new RemoteOp(RemoteOp.Kind.FEED,item,null,"iron",2,null));
        RemoteOp feed=new RemoteOp(RemoteOp.Kind.FLUID_FEED,null,fluid,"8:chlorine:null",8000,null);
        RemoteProtocol.Moved confirmed=new RemoteProtocol.Moved();
        confirmed.state=receipt(-1,0);confirmed.moved=1000;confirmed.bag.addAll(reply.bag);
        rejectMove(confirmed,feed);
        confirmed.carrierFrom="filled";confirmed.carrierTo="missing";rejectMove(confirmed,feed);
        confirmed.carrierTo="iron";
        assert RemoteMove.receipt(feed,confirmed).moved==1000&&"iron".equals(feed.carrierTo)&&"filled".equals(feed.carrierFrom);
        confirmed.moved=0;rejectMove(confirmed,feed);
        reply.state.nativeCleanup=true;rejectMove(reply,feed);reply.state.nativeCleanup=false;
        reply.state.rows.add(reply.bag.get(0));rejectMove(reply,feed);reply.state.rows.clear();
        reply.state.fluids.addAll(receipt(-1,1).fluids);rejectMove(reply,feed);reply.state.fluids.clear();
        reply.state.reason="";rejectMove(reply,feed);reply.state.reason="返还需要空位";
        java.util.Collections.swap(reply.bag,0,35);rejectMove(reply,feed);
        java.util.Collections.swap(reply.bag,0,35);
        reply.bag.remove(35);rejectMove(reply,feed);
    }
    private static void stowDenied(Endpoint endpoint){
        RemoteOp stow=RemoteOp.stow(endpoint,"iron",0,2,72);
        RemoteProtocol.Moved reply=new RemoteProtocol.Moved();
        reply.state=receipt(-1,0);reply.state.status=5;reply.state.reason="仓储槽不可存取";
        for(int i=0;i<36;i++){reply.bag.add(receipt(i,0).rows.get(0));}
        RemoteOp.Result zero=RemoteMove.receipt(stow,reply);
        assert !zero.noSpace&&zero.moved==0&&zero.bag.size()==36&&zero.slots.isEmpty()&&zero.unavailable==null;
        rejectMove(reply,RemoteOp.take(endpoint,"iron",2,false));
        reply.moved=1;rejectMove(reply,stow);reply.moved=0;
        reply.state.status=0;rejectMove(reply,stow);
        reply.state.status=4;rejectMove(reply,stow);
        reply.state.status=1;rejectMove(reply,stow);
        reply.state=receipt(6,0);reply.state.status=5;reply.state.reason="已拒绝";rejectMove(reply,stow);
        reply.state=receipt(-1,0);reply.state.status=5;reply.state.reason="已拒绝";
        reply.bag.remove(35);rejectMove(reply,stow);
    }
    private static void partialStow(Endpoint endpoint){
        RemoteOp stow=RemoteOp.stow(endpoint,"iron",0,2,72,1);
        RemoteProtocol.Moved reply=new RemoteProtocol.Moved();
        reply.state=receipt(endpoint.slot,0);reply.moved=1;
        for(int i=0;i<36;i++){reply.bag.add(receipt(i,0).rows.get(0));}
        reply.bag.get(0).count=1;
        assert RemoteMove.receipt(stow,reply).bag.get(0).count==1;
        reply.bag.get(0).count=0;reply.bag.get(0).item=null;reply.bag.get(1).count=3;
        rejectMove(reply,stow);
        reply.bag.get(0).count=1;reply.bag.get(0).item="copper";
        rejectMove(reply,stow);
        reply.bag.get(0).item="iron";reply.bag.get(1).count=2;
        reply.state.rows.get(0).count=0;reply.state.rows.get(0).item=null;rejectMove(reply,stow);
        reply.state.rows.get(0).count=2;reply.state.rows.get(0).item="iron";
        reply.bag.get(1).count=3;rejectMove(reply,stow);
        reply.bag.get(1).count=2;reply.moved=0;rejectMove(reply,stow);
        reply.state.status=0;rejectMove(reply,stow);
    }
    private static void cleanupReceipt(Endpoint endpoint){
        RemoteOp cleanup=new RemoteOp(RemoteOp.Kind.ITEM_CLEAR,endpoint,null,"iron",4,null);
        cleanup.inputCleanup=true;
        assert cleanup.serverMove()&&!new RemoteOp(RemoteOp.Kind.RETURN,endpoint,null,"iron",4,null).serverMove();
        RemoteProtocol.Moved reply=new RemoteProtocol.Moved();
        reply.state=receipt(endpoint.slot,0);reply.moved=2;
        for(int i=0;i<36;i++){reply.bag.add(receipt(i,0).rows.get(0));}
        RemoteProtocol.Row left=reply.state.rows.get(0);
        assert RemoteMove.receipt(cleanup,reply).slots.get(endpoint.slot).count==2;
        left.count=3;rejectMove(reply,cleanup);left.count=2;
        left.item="copper";rejectMove(reply,cleanup);left.item="iron";
        left.contents=new org.betterautosteve.inventory.GenericFluidTransfer.Contents("5:water:null",300,false);
        rejectMove(reply,cleanup);left.contents=null;
        reply.moved=0;left.count=4;rejectMove(reply,cleanup);
        reply.moved=4;left.count=0;left.item=null;
        assert RemoteMove.receipt(cleanup,reply).slots.get(endpoint.slot).count==0;
    }
    private static void checkTransfer(Endpoint endpoint){
        RemoteOp take=new RemoteOp(RemoteOp.Kind.TAKE,endpoint,null,"iron",2,null);
        RemoteProtocol.Moved reply=new RemoteProtocol.Moved();
        reply.state=receipt(6,0);reply.moved=2;
        for(int i=0;i<36;i++){reply.bag.add(receipt(i,0).rows.get(0));}
        assert RemoteMove.receipt(take,reply).slots.get(6).count==2;
        reply.state.nativeCleanup=true;
        rejectMove(reply,take);
        reply.state.nativeCleanup=false;
        RemoteProtocol.Row storage=reply.state.rows.get(0);
        storage.count=130;storage.slotLimit=Integer.MAX_VALUE;
        assert RemoteMove.receipt(take,reply).slots.get(6).count==130;
        RemoteProtocol.Row hand=reply.bag.get(0);
        hand.count=130;hand.slotLimit=Integer.MAX_VALUE;
        try{RemoteMove.receipt(take,reply);throw new AssertionError("外部库存容量不能用于背包");}
        catch(IllegalArgumentException expected){/* 背包仍按可携带单栈核验。 */}
        hand.count=2;hand.slotLimit=64;
        storage.slotLimit=129;
        try{RemoteMove.receipt(take,reply);throw new AssertionError("超过外部槽容量不得接纳");}
        catch(IllegalArgumentException expected){/* 底层数量不能超出实际容量。 */}
        storage.count=2;storage.slotLimit=64;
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
        cleanupReceipt(Endpoint.inventory("world",0,1,2,3,10,5,2));
        stowDenied(item.item);
        partialStow(item.item);
        spaceReceipt(item.item);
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
        RemoteOp other=new RemoteOp(RemoteOp.Kind.READ,null,at,"3:oil:null",1,null);
        rejected(receipt(-1,1),other);
        RemoteOp.Result displaced=RemoteRun.surveyRead(receipt(-1,1),other);
        assert displaced.tank.identity.equals("5:water:null")&&displaced.fluids.isEmpty():"异液仅供复核，不能计作可用来源";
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
