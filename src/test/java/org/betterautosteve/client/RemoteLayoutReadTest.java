package org.betterautosteve.client;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.betterautosteve.client.ConfigurationRead.Request;
import org.betterautosteve.client.ConfigurationRead.Result;
import org.betterautosteve.client.SerialLayoutSlotPicker.Shape;
import org.betterautosteve.inventory.AutomaticInventorySides;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** 配置回执只包含结构。双箱点击任一半都必须恢复同一物理地址。 */
public final class RemoteLayoutReadTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final Request SERIAL=Request.serialInventoryLayout("t","w","e",PLAYER,"plan",0,2,3,4,0,2);
    private static final Request STORE=new Request("t","w","e",PLAYER,"plan",0,2,3,4,0,
            ConfigurationRead.Kind.INVENTORY,2,null,false,true);
    private RemoteLayoutReadTest(){}
    public static void main(String[] args)throws Exception {
        Map<String,Integer> limits=new LinkedHashMap<>();
        require(RemoteLayoutRead.read(bytes(Result.inventoryAbsent(STORE),0),STORE,limits).inventoryAbsent);
        for(int axis=1;axis<=2;axis++){
            for(int half=0;half<=1;half++){
                Endpoint pair=Endpoint.doubleChest("w",0,2-(axis==1?half:0),3,4-(axis==2?half:0),axis,0);
                Result chest=layout(STORE,pair,Collections.singletonMap(-1,slots(54)),null,false);
                Result restored=RemoteLayoutRead.read(bytes(chest,0),STORE,limits);
                require(restored.inventoryEndpoint(53).toData().equals(chest.inventoryEndpoint(53).toData()));
                require(restored.inventoryAccessible.equals(slots(54))&&limits.isEmpty());
                Result serial=layout(SERIAL,pair,chest.inventorySides,null,true);
                Result bound=RemoteLayoutRead.read(bytes(serial,64),SERIAL,limits);
                require(bound.remoteSlotShape==null&&bound.nativeInventoryReach&&limits.size()==54);
                require(limits.get(RemoteConfiguration.slotKey(chest.inventoryEndpoint(53)))==64);
                reject(bytes(serial,0),SERIAL);
                limits.clear();
            }
        }
        Map<Integer,List<Integer>> sides=new LinkedHashMap<>();
        for(int side=0;side<6;side++){sides.put(side,slots(4096));}
        Result large=layout(STORE,Endpoint.inventory("w",0,2,3,4,4096,0,0),sides,null,false);
        ByteBuf data=bytes(large,0);
        require(data.readableBytes()<3200);
        Result restored=RemoteLayoutRead.read(data,STORE,limits);
        require(restored.inventorySides.equals(sides)&&restored.inventorySlots.isEmpty()&&limits.isEmpty());
        sides.clear();sides.put(0,Arrays.asList(1,2));sides.put(1,Collections.singletonList(0));
        sides.put(2,Collections.emptyList());sides.put(5,Collections.singletonList(2));
        Endpoint first=Endpoint.inventory("w",0,2,3,4,3,0,0);
        Result machine=layout(SERIAL,first,sides,null,false);
        ByteBuf generic=bytes(machine,32);
        Result actual=RemoteLayoutRead.read(generic.duplicate(),SERIAL,limits);
        require(actual.remoteSlotShape==null&&limits.size()==4&&limits.get(RemoteConfiguration.slotKey(first.inventorySlot(3,0,1)))==32);
        reject(generic.duplicate(),STORE);
        reject(generic.slice(0,generic.readableBytes()-4),SERIAL);
        reject(bytes(machine,-1),SERIAL);
        limits.clear();
        Result furnace=layout(SERIAL,first,sides,Shape.FURNACE,true);
        ByteBuf good=bytes(furnace,16);
        Result decoded=RemoteLayoutRead.read(good.duplicate(),SERIAL,limits);
        require(decoded.nativeInventoryReach&&decoded.remoteSlotShape==Shape.FURNACE&&decoded.inventorySides.equals(sides));
        require(limits.size()==4&&limits.get(RemoteConfiguration.slotKey(first.inventorySlot(3,2,5)))==16);
        require(!limits.containsKey(RemoteConfiguration.slotKey(first)));
        Result bus=layout(SERIAL,Endpoint.inventory("w",0,2,3,4,2,0,1),
                Collections.singletonMap(1,Collections.singletonList(0)),Shape.ULV_INPUT_BUS,false);
        limits.clear();
        require(RemoteLayoutRead.read(bytes(bus,64),SERIAL,limits).remoteSlotShape==Shape.ULV_INPUT_BUS&&limits.size()==1);
        Result single=layout(SERIAL,Endpoint.inventory("w",0,2,3,4,27,0,-1),
                Collections.singletonMap(-1,slots(27)),Shape.CHEST,false);
        limits.clear();
        require(RemoteLayoutRead.read(bytes(single,64),SERIAL,limits).remoteSlotShape==Shape.CHEST&&limits.size()==27);
        reject(good.duplicate(),STORE);
        reject(good.copy().writeByte(0),SERIAL);
        reject(good.copy().setInt(good.writerIndex()-4,0),SERIAL);
        reject(good.copy().setShort(0,4097),SERIAL);
        reject(good.copy().setByte(2,1),SERIAL);
        reject(good.copy().setByte(3,2),SERIAL);
        reject(good.copy().setByte(4,255),SERIAL);
        reject(good.copy().setByte(5,3),SERIAL);
        reject(good.copy().setByte(6,128),SERIAL);
        for(int i=0;i<good.readableBytes();i++){reject(good.slice(0,i),SERIAL);}
        System.out.println("RemoteLayoutReadTest OK");
    }
    private static void reject(ByteBuf data,Request request)throws Exception {
        Map<String,Integer> limits=new LinkedHashMap<>();limits.put("prior",42);
        try{RemoteLayoutRead.read(data,request,limits);throw new AssertionError("损坏的槽位结构被接受");}
        catch(IllegalArgumentException|IndexOutOfBoundsException expected){require(limits.equals(Collections.singletonMap("prior",42)));}
    }
    private static ByteBuf bytes(Result layout,int limit){
        ByteBuf data=Unpooled.buffer();RemoteLayoutRead.encode(data,layout,limit);return data;
    }
    private static List<Integer> slots(int count){
        List<Integer> slots=new ArrayList<>();for(int i=0;i<count;i++){slots.add(i);}return slots;
    }
    private static Result layout(Request request,Endpoint anchor,Map<Integer,List<Integer>> sides,Shape shape,boolean reach){
        List<Endpoint> points=new ArrayList<>();TreeSet<Integer> accessible=new TreeSet<>();
        for(List<Integer> side:sides.values()){accessible.addAll(side);}
        int side=AutomaticInventorySides.choose(sides);
        for(int i=0;i<anchor.inventorySlots;i++){points.add(anchor.inventorySlot(anchor.inventorySlots,i,side));}
        return Result.structure(request,points,new ArrayList<>(accessible),sides,shape,reach);
    }
    private static void require(boolean condition){if(!condition){throw new AssertionError();}}
}
