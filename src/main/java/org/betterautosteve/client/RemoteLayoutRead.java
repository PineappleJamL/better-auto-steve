package org.betterautosteve.client;

import io.netty.buffer.ByteBuf;
import org.betterautosteve.client.ConfigurationRead.Request;
import org.betterautosteve.client.ConfigurationRead.Result;
import org.betterautosteve.client.SerialLayoutSlotPicker.Shape;
import org.betterautosteve.inventory.AutomaticInventorySides;
import org.betterautosteve.inventory.GenericInventoryPort;
import org.betterautosteve.inventory.InteractionReach;
import org.betterautosteve.inventory.VanillaDoubleChest;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 独立服配置读取仅返回真实布局和结构上限，不读取物品，也不打开容器。 */
final class RemoteLayoutRead {
    private RemoteLayoutRead(){}
    static void write(ByteBuf out,Object player,Object world,Request request)throws Exception {
        checkRequest(request);
        Endpoint at=Endpoint.block(request.worldKey,request.dimension,request.x,request.y,request.z,"inventory-api",1,0,request.side);
        Object tile=loadedTile(world,at);
        if(!Class.forName("net.minecraft.inventory.IInventory").isInstance(tile)){
            encode(out,Result.inventoryAbsent(request),0);return;
        }
        GenericInventoryPort.LayoutConfiguration port=request.serialInventoryLayout
                ?GenericInventoryPort.forSerialLayoutConfiguration(player,request.worldKey)
                :GenericInventoryPort.forLayoutConfiguration(player,request.worldKey);
        VanillaDoubleChest pair=VanillaDoubleChest.find(world,tile,at);
        GenericInventoryPort.Structure layout=port.captureSelected(at,pair);
        Endpoint first=layout.endpoints.get(0);
        Shape shape=request.serialInventoryLayout?Shape.identify(tile,layout.endpoints.size()):null;
        if(shape==Shape.CHEST&&!TaskRuntimeHost.singleChestStructure(world,tile,at)){shape=null;}
        // 原生 getInventoryStackLimit 对整个库存生效，只需在首个已许可的槽复核一次。
        int limit=!request.serialInventoryLayout?0:port.bindingSlotLimit(layout.endpoints.get(layout.sides.get(first.side).get(0)));
        boolean reach=request.serialInventoryLayout&&InteractionReach.canSee(player,first);
        if(loadedTile(world,at)!=tile){throw new IllegalStateException("槽位布局目标已变化");}
        VanillaDoubleChest current=VanillaDoubleChest.find(world,tile,at);
        if(pair==null?current!=null:!pair.samePair(current)){throw new IllegalStateException("双箱连接已变化");}
        encode(out,Result.structure(request,layout.endpoints,layout.accessible,layout.sides,shape,reach),limit);
    }
    private static Object loadedTile(Object world,Endpoint at)throws ReflectiveOperationException {
        if(!Boolean.TRUE.equals(TaskRuntimeHost.coords(world,at.x,at.y,at.z,"blockExists","func_72899_e"))){
            throw new IllegalStateException("槽位布局目标未加载");
        }
        return TaskRuntimeHost.coords(world,at.x,at.y,at.z,"getTileEntity","func_147438_o");
    }
    private static void checkRequest(Request request){
        if(request.kind!=ConfigurationRead.Kind.INVENTORY||!request.automaticInventory||request.nativeSlotWindow){
            throw new IllegalArgumentException("仅允许读取自动物品布局");
        }
    }
    // 双箱方向取负表示点中后一半。面掩码最低位代表无面库存，其余六位依次代表 0..5。
    static void encode(ByteBuf out,Result result,int limit){
        if(result.inventoryAbsent){out.writeShort(0);return;}
        Endpoint first=result.configurationEndpoints.get(0);
        int count=result.inventorySize(),mask=0;
        for(int side:result.inventorySides.keySet()){mask|=1<<(side+1);}
        out.writeShort(count);
        out.writeByte(first.x==result.request.x&&first.z==result.request.z?first.doubleChestAxis:-first.doubleChestAxis);
        out.writeBoolean(result.nativeInventoryReach);
        out.writeByte(result.remoteSlotShape==null?0:result.remoteSlotShape.ordinal()+1);
        out.writeByte(mask);
        for(int side=-1;side<=5;side++){
            List<Integer> slots=result.inventorySides.get(side);
            if(slots==null){continue;}
            byte[] bits=new byte[(count+7)/8];
            for(int slot:slots){bits[slot/8]|=(byte)(1<<(slot%8));}
            out.writeBytes(bits);
        }
        if(result.request.serialInventoryLayout){out.writeInt(limit);}
    }
    static Result read(ByteBuf in,Request request,Map<String,Integer> limits){
        checkRequest(request);
        int count=in.readUnsignedShort();
        if(count==0&&!in.isReadable()){return Result.inventoryAbsent(request);}
        int offset=in.readByte(),reach=in.readUnsignedByte(),id=in.readUnsignedByte(),mask=in.readUnsignedByte();
        if(count==0||count>4096||offset< -2||offset>2||offset!=0&&(count!=54||mask!=1)
                ||reach>1||id>Shape.values().length||!request.serialInventoryLayout&&(id!=0||reach!=0)
                ||mask==0||mask>127||(mask&1)!=0&&mask!=1){
            throw new IllegalArgumentException("联机库存布局无效");
        }
        Shape shape=id==0?null:Shape.values()[id-1];
        int length=(count+7)/8;
        if(in.readableBytes()!=Integer.bitCount(mask)*length+(request.serialInventoryLayout?4:0)){
            throw new IllegalArgumentException("联机库存布局长度不符");
        }
        Map<Integer,List<Integer>> sides=new LinkedHashMap<>();
        BitSet union=new BitSet(count);
        for(int side=-1;side<=5;side++){
            if((mask&(1<<(side+1)))==0){continue;}
            byte[] bytes=new byte[length];in.readBytes(bytes);
            BitSet bits=BitSet.valueOf(bytes);
            if(bits.length()>count||offset!=0&&bits.cardinality()!=54){throw new IllegalArgumentException("联机库存槽位无效");}
            union.or(bits);sides.put(side,slots(bits));
        }
        int selected=AutomaticInventorySides.choose(sides);
        Endpoint first=offset==0?Endpoint.inventory(request.worldKey,request.dimension,request.x,request.y,request.z,count,0,selected)
                :Endpoint.doubleChest(request.worldKey,request.dimension,request.x-(offset==-1?1:0),request.y,
                        request.z-(offset==-2?1:0),Math.abs(offset),0);
        List<Endpoint> endpoints=new ArrayList<>(count);
        for(int i=0;i<count;i++){endpoints.add(first.inventorySlot(count,i,selected));}
        Result result=Result.structure(request,endpoints,slots(union),sides,shape,reach!=0);
        if(request.serialInventoryLayout){
            int limit=in.readInt();
            if(limit<=0){throw new IllegalArgumentException("联机绑定槽容量无效");}
            for(Map.Entry<Integer,List<Integer>> side:sides.entrySet()){
                for(int slot:side.getValue()){
                    limits.put(RemoteConfiguration.slotKey(first.inventorySlot(count,slot,side.getKey())),limit);
                }
            }
        }
        return result;
    }
    private static List<Integer> slots(BitSet bits){
        List<Integer> slots=new ArrayList<>(bits.cardinality());
        for(int i=bits.nextSetBit(0);i>=0;i=bits.nextSetBit(i+1)){slots.add(i);}
        return slots;
    }
}
