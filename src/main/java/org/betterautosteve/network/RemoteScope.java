package org.betterautosteve.network;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.betterautosteve.network.RemoteProtocol.Port;
import org.betterautosteve.network.RemoteProtocol.Query;

/** 客户端从本轮配置生成只读清单。清单限制查询范围，不能替代服务端的物理与权限检查。 */
public final class RemoteScope {
    public static final int STORE=0,OUTPUT=1,MOLD=2,CLEANUP=3,FLUID=4,INPUT=5,BOUND_OUTPUT=6;
    private static final int PAGE=40,MAX=16384;
    // 仅保留轮次标识，连接内的到站记录不能引用上轮整份配置。
    final Object generation=new Object();
    final String world;
    final int dimension;
    private final Map<String,Entry> groups=new LinkedHashMap<>();
    private int next;
    private boolean ready;

    public RemoteScope(String world,int dimension){this.world=world;this.dimension=dimension;}
    private static final class Entry {
        int x,y,z,axis,side,size,use;
        final BitSet slots=new BitSet();
        String key(){return x+"|"+y+"|"+z+"|"+axis+"|"+side+"|"+size+"|"+use;}
        Entry(Port p,int use){
            x=p.x;y=p.y;z=p.z;axis=p.axis;size=p.inventorySlots;this.use=use;
            // 机器输入、输出和模具绑定物理槽，原生允许面每次重新求取。仓储与流体仍绑定原面。
            side=use==STORE||use>=FLUID?p.side:-1;
        }
        Entry(ByteBuf b){
            x=b.readInt();y=b.readUnsignedByte();z=b.readInt();axis=b.readByte();side=b.readByte();
            size=b.readUnsignedShort();use=b.readByte();
            int length=b.readUnsignedShort();
            if(length>512||length==0||size>4096||use<STORE||use>BOUND_OUTPUT){throw new IllegalArgumentException("无效的盘点范围");}
            byte[] bytes=new byte[length];b.readBytes(bytes);slots.or(BitSet.valueOf(bytes));
            if(slots.isEmpty()||slots.length()>Math.max(1,size)){throw new IllegalArgumentException("盘点槽越界");}
        }
        void write(ByteBuf b){
            b.writeInt(x).writeByte(y).writeInt(z).writeByte(axis).writeByte(side).writeShort(size).writeByte(use);
            byte[] bytes=slots.toByteArray();b.writeShort(bytes.length).writeBytes(bytes);
        }
    }
    public void add(Port port,int slot,int use){
        if(!world.equals(port.worldKey)||dimension!=port.dimension||slot<0||slot>=Math.max(1,port.inventorySlots)){
            throw new IllegalArgumentException("盘点范围与本轮世界或端口不符");
        }
        Entry entry=new Entry(port,use);
        groups.computeIfAbsent(entry.key(),k->entry).slots.set(slot);
        if(groups.size()>MAX){throw new IllegalArgumentException("本次盘点端口过多");}
    }
    boolean permits(Query q){
        if(!ready||!world.equals(q.port.worldKey)||dimension!=q.port.dimension){return false;}
        if(q.kind==1){return groups.containsKey(new Entry(q.port,q.boundOutput?BOUND_OUTPUT:q.input==null?FLUID:INPUT).key());}
        if(q.kind!=0){return false;}
        BitSet catalysts=new BitSet();
        for(int slot:q.catalysts){catalysts.set(slot);}
        Entry normal=groups.get(new Entry(q.port,q.inputCleanup?CLEANUP:q.automaticItemSide?OUTPUT:STORE).key());
        Entry mold=groups.get(new Entry(q.port,MOLD).key());
        for(int slot:q.slots){
            Entry group=catalysts.get(slot)?mold:normal;
            if(group==null||!group.slots.get(slot)){return false;}
        }
        return true;
    }
    public ArrayDeque<Packet> packets(){
        ArrayDeque<Packet> pages=new ArrayDeque<>();
        Packet page=new Packet(world,dimension,0);pages.add(page);
        for(Entry e:groups.values()){
            if(page.entries.size()==PAGE){page=new Packet(world,dimension,pages.size());pages.add(page);}
            page.entries.add(e);
        }
        page.last=true;
        return pages;
    }
    void accept(Packet page){
        if(ready||page.index>=((MAX+PAGE-1)/PAGE)||page.index!=next||!world.equals(page.world)||dimension!=page.dimension
                ||groups.size()+page.entries.size()>MAX||!page.last&&page.entries.size()!=PAGE){
            throw new IllegalStateException("盘点范围已变化或不完整");
        }
        for(Entry e:page.entries){groups.put(e.key(),e);}
        next++;ready=page.last;
    }
    public static final class Packet implements IMessage {
        public long session,id;
        String world;
        int dimension,index;
        boolean last;
        private final List<Entry> entries=new ArrayList<>();
        public Packet(){}
        private Packet(String world,int dimension,int index){this.world=world;this.dimension=dimension;this.index=index;}
        @Override public void toBytes(ByteBuf b){
            b.writeLong(session).writeLong(id);RemoteProtocol.writeText(b,world);
            b.writeInt(dimension).writeInt(index).writeBoolean(last).writeByte(entries.size());
            for(Entry e:entries){e.write(b);}
        }
        @Override public void fromBytes(ByteBuf b){
            session=b.readLong();id=b.readLong();world=RemoteProtocol.readText(b);
            dimension=b.readInt();index=b.readInt();last=b.readBoolean();int count=b.readUnsignedByte();
            if(world.isEmpty()||world.length()>1024||count>PAGE){throw new IllegalArgumentException("盘点范围过大");}
            for(int i=0;i<count;i++){entries.add(new Entry(b));}
        }
    }
}
