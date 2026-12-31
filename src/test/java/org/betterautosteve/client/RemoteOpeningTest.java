package org.betterautosteve.client;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import org.betterautosteve.network.RemoteProtocol;
import org.betterautosteve.network.RemoteStockServer;
import java.util.List;
import org.betterautosteve.client.RemoteOpening.Request;
import org.betterautosteve.client.RemoteOpening.Reply;

/** 快捷栏占满时不代用手持物品，也不能把上一次开窗的回执交给新的动作。 */
public final class RemoteOpeningTest {
    private RemoteOpeningTest(){}
    public static void main(String[] args)throws Exception {
        for(String owner:new String[]{"cpw.mods.ironchest.BlockIronChest","net.minecraft.block.BlockHopper",
                "net.minecraft.block.BlockDispenser","net.minecraft.block.BlockBrewingStand"}){
            check(RemoteOpening.inventoryKind(false,owner)==RemoteOpening.INVENTORY);
        }
        check(RemoteOpening.inventoryKind(true,null)==RemoteOpening.INVENTORY);
        check(RemoteOpening.inventoryKind(false,"example.BlockHopper")==0);
        check(RemoteOpening.inventoryKind(false,"net.minecraft.block.Block")==0);
        Object held=new Object();
        Object[] entries=new Object[36];
        Arrays.fill(entries,0,9,held);
        List<Object> bag=Arrays.asList(entries);
        check(RemoteWindow.emptyHandSlot(bag,3)==-1&&bag.get(3)==held);
        entries[5]=null;
        check(RemoteWindow.emptyHandSlot(bag,3)==5&&RemoteWindow.emptyHandSlot(bag,5)==5);
        try{RemoteWindow.emptyHandSlot(bag,9);throw new AssertionError();}
        catch(IllegalStateException expected){/* 无效选择不能发出请求。 */}
        Request request=new Request(180,3,65,-4,RemoteOpening.BENCH);
        request.session=21;request.id=60;
        ByteBuf buffer=Unpooled.buffer();
        try{
            request.toBytes(buffer);
            Request read=new Request();read.fromBytes(buffer);
            check(read.valid()&&read.session==21&&read.id==60&&read.dimension==180&&read.x==3&&read.y==65
                    &&read.z==-4&&read.kind==RemoteOpening.BENCH&&!read.task&&buffer.readableBytes()==0);
            new Reply(read,32).toBytes(buffer);
            Reply reply=new Reply();reply.fromBytes(buffer);
            check(reply.matches(request)&&reply.window==32&&buffer.readableBytes()==0);
            reply.id--;check(!reply.matches(request));reply.id++;
            reply.session--;check(!reply.matches(request));reply.session++;
            Request inventory=new Request(180,3,65,-4,RemoteOpening.INVENTORY);
            inventory.session=21;inventory.id=61;
            inventory.toBytes(buffer);read.fromBytes(buffer);
            check(read.valid()&&read.kind==RemoteOpening.INVENTORY&&buffer.readableBytes()==0);
            Request task=new Request(180,3,65,-4,RemoteOpening.GT,true);
            task.session=21;task.id=62;
            task.toBytes(buffer);read.fromBytes(buffer);
            check(read.valid()&&read.task&&read.kind==RemoteOpening.GT&&buffer.readableBytes()==0);
            read.kind=RemoteOpening.CHEST;check(!read.valid());
            read.kind=RemoteOpening.INVENTORY;check(!read.valid());
            read.kind=RemoteOpening.BENCH;check(read.valid());
            read.kind=99;check(!read.valid());
            read.kind=RemoteOpening.GT;read.y=256;check(!read.valid());
            read.y=5;read.x=Integer.MIN_VALUE;check(!read.valid());
            read.x=0;read.id=0;check(!read.valid());
            check(!new Request(0,0,65,0,RemoteOpening.GT).valid());
        }finally{buffer.release();}
        check(RemoteOpening.handle(new Object(),new Object(),request).window==0);
        callbacks(request);
        probeCallbacks();
        System.out.println("RemoteOpeningTest OK");
    }
    private static Field state(String name)throws Exception {
        Field field=RemoteProtocolClient.class.getDeclaredField(name);field.setAccessible(true);return field;
    }
    private static void callbacks(Request request)throws Exception {
        Method receive=RemoteProtocolClient.class.getDeclaredMethod("receive",Object.class,
                cpw.mods.fml.common.network.simpleimpl.IMessage.class);
        receive.setAccessible(true);
        Object handler=new Object();
        state("connection").set(null,handler);state("session").setLong(null,request.session);
        state("state").setInt(null,1);state("pendingOpen").set(null,request);
        Reply expected=new Reply(request,12);
        receive.invoke(null,new Object(),expected);
        check(RemoteProtocolClient.open(request)==null);
        Reply stale=new Reply(request,13);stale.id--;
        receive.invoke(null,handler,stale);
        check(RemoteProtocolClient.open(request)==null);
        receive.invoke(null,handler,expected);
        receive.invoke(null,handler,new Reply(request,14));
        check(RemoteProtocolClient.open(request)==expected&&state("pendingOpen").get(null)==null);
        try{RemoteProtocolClient.open(request);throw new AssertionError();}
        catch(IllegalStateException expired){/* 同一请求不能再次消费。 */}
        Method cancelled=RemoteStockServer.class.getDeclaredMethod("cancelled",RemoteProtocol.Cancel.class,
                cpw.mods.fml.common.network.simpleimpl.IMessage.class);
        cancelled.setAccessible(true);
        check(!(Boolean)cancelled.invoke(null,new RemoteProtocol.Cancel(request.session,request.id-1),request));
        check(!(Boolean)cancelled.invoke(null,new RemoteProtocol.Cancel(request.session+1,request.id),request));
        check((Boolean)cancelled.invoke(null,new RemoteProtocol.Cancel(request.session,request.id),request));
        RemoteProtocolClient.disconnect();
    }
    private static void probeCallbacks()throws Exception {
        Method receive=RemoteProtocolClient.class.getDeclaredMethod("receive",Object.class,
                cpw.mods.fml.common.network.simpleimpl.IMessage.class);
        receive.setAccessible(true);
        Object handler=new Object();
        RemoteConfigProbe.Query request=new RemoteConfigProbe.Query();
        request.session=31;request.id=65;
        state("connection").set(null,handler);state("session").setLong(null,request.session);
        state("state").setInt(null,1);
        state("pendingProbe").set(null,request);state("probeStarted").setLong(null,System.nanoTime());
        RemoteConfigProbe.Reply expected=new RemoteConfigProbe.Reply(request);
        receive.invoke(null,new Object(),expected);
        RemoteConfigProbe.Reply stale=new RemoteConfigProbe.Reply(request);stale.id--;
        receive.invoke(null,handler,stale);
        stale.id++;stale.session--;receive.invoke(null,handler,stale);
        RemoteProtocolClient.cancelProbe(new RemoteConfigProbe.Query());
        check(RemoteProtocolClient.probe(request)==null);
        try{RemoteProtocolClient.open(new Request());throw new AssertionError();}
        catch(IllegalStateException busy){/* 配置读取与开窗不得并发。 */}
        receive.invoke(null,handler,expected);
        receive.invoke(null,handler,new RemoteConfigProbe.Reply(request));
        check(RemoteProtocolClient.probe(request)==expected&&state("pendingProbe").get(null)==null);
        try{RemoteProtocolClient.probe(request);throw new AssertionError();}
        catch(IllegalStateException expired){/* 回执只能消费一次。 */}
        state("pendingOpen").set(null,new Request());
        try{RemoteProtocolClient.probe(new RemoteConfigProbe.Query());throw new AssertionError();}
        catch(IllegalStateException busy){/* 未确认的开窗不能被配置请求替换。 */}
        state("pendingOpen").set(null,null);
        RemoteConfigProbe.Query slow=new RemoteConfigProbe.Query();
        slow.session=31;slow.id=66;
        state("pendingProbe").set(null,slow);state("probeStarted").setLong(null,System.nanoTime()-6000000000L);
        try{RemoteProtocolClient.probe(slow);throw new AssertionError();}
        catch(IllegalStateException expired){check(expired.getMessage().contains("超时"));}
        check(state("pendingProbe").get(null)==null);
        state("state").setInt(null,0);state("pendingProbe").set(null,slow);
        RemoteProtocolClient.disconnect();
        check(state("pendingProbe").get(null)==null);
        state("connection").set(null,handler);state("state").setInt(null,1);state("session").setLong(null,32);
        RemoteConfigProbe.Query next=new RemoteConfigProbe.Query();
        next.session=32;next.id=slow.id;
        state("pendingProbe").set(null,next);state("probeStarted").setLong(null,System.nanoTime());
        receive.invoke(null,handler,new RemoteConfigProbe.Reply(slow));
        check(RemoteProtocolClient.probe(next)==null);
        state("state").setInt(null,0);RemoteProtocolClient.cancelProbe(next);
        check(state("pendingProbe").get(null)==null);
        RemoteProtocolClient.disconnect();
    }
    private static void check(boolean result){if(!result){throw new AssertionError();}}
}
