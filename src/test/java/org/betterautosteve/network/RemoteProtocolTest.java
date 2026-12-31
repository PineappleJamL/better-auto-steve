package org.betterautosteve.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Arrays;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 协议离线边界测试。不连接真实服务器，不伪造库存核验成功。 */
public final class RemoteProtocolTest {
    public static final class Player {
        public int field_71093_bK;
        public final World field_70170_p=new World();
    }
    public static final class World {
        int loadedThrough,reads;
        Object tile;
        public boolean func_72899_e(int x,int y,int z){return x<=loadedThrough;}
        public Object func_147438_o(int x,int y,int z){reads++;if(tile!=null){return tile;}throw new AssertionError("无授权或未加载时不能读方块");}
    }
    public static void main(String[] args){
        Endpoint endpoint=Endpoint.inventory("world",0,32,64,48,27,4,2);
        RemoteProtocol.Port port=RemoteProtocol.Port.item(endpoint);
        check(port.equals(RemoteProtocol.Port.item(endpoint)),"同一配置端口应稳定匹配");
        RemoteProtocol.Hello hello=new RemoteProtocol.Hello();hello.version=RemoteProtocol.VERSION;
        RemoteProtocol.Hello copyHello=new RemoteProtocol.Hello();roundTrip(hello,copyHello);check(copyHello.version==RemoteProtocol.VERSION,"握手版本保持");
        RemoteProtocol.Query query=new RemoteProtocol.Query(93,7,port,Arrays.asList(4,6),null);RemoteProtocol.Query copyQuery=new RemoteProtocol.Query();roundTrip(query,copyQuery);
        check(copyQuery.requestId==7&&copyQuery.kind==0&&copyQuery.port.equals(port),"查询保持请求身份");
        RemoteProtocol.Snapshot snapshot=new RemoteProtocol.Snapshot();snapshot.requestId=7;snapshot.status=0;snapshot.reason="端口区块当前未加载";snapshot.rows.add(new RemoteProtocol.Row(4,"minecraft:iron_ingot",3,64,64));snapshot.fluids.add(new RemoteProtocol.FluidRow(null,0,1000));
        RemoteProtocol.Snapshot copySnapshot=new RemoteProtocol.Snapshot();roundTrip(snapshot,copySnapshot);
        check(copySnapshot.status==0&&copySnapshot.rows.size()==1&&copySnapshot.rows.get(0).count==3&&copySnapshot.fluids.get(0).identity==null,"UNKNOWN回执保持且不冒充库存成功");
        Endpoint chest=Endpoint.doubleChest("world",0,15,64,0,1,43);
        RemoteProtocol.Query second=new RemoteProtocol.Query(93,8,RemoteProtocol.Port.item(chest),Arrays.asList(43),null);
        check(copyQuery.valid()&&copyQuery.session==93&&copyQuery.slots.equals(Arrays.asList(4,6)),"授权槽和会话必须保留");
        copyQuery.slots.add(6);
        check(!copyQuery.valid(),"重复的槽不能计数两次");
        copyQuery=new RemoteProtocol.Query();roundTrip(second,copyQuery);
        check(copyQuery.port.endpoint().doubleChestAxis==1,"跨区块双箱方向和后半槽位必须保留");
        Player player=new Player();
        player.field_70170_p.loadedThrough=15;
        check(RemoteStockServer.read(second,player,java.util.Collections.emptyMap()).status==3&&player.field_70170_p.reads==0,"后半区块未加载必须先到站，禁止读方块");
        RemoteProtocol.Query probe=new RemoteProtocol.Query(93,9,RemoteProtocol.Port.fluid(
                new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,5,66,19,0)),java.util.Collections.emptyList(),null);
        probe.survey=13;
        copyQuery=new RemoteProtocol.Query();roundTrip(probe,copyQuery);
        check(copyQuery.valid()&&copyQuery.survey==13,"共享容器允许探测流体能力");
        check(RemoteStockServer.read(probe,player,java.util.Collections.emptyMap()).status==3&&player.field_70170_p.reads==0,
                "可选探测也须有本次访问证据");
        Player holder=new Player();holder.field_70170_p.loadedThrough=5;holder.field_70170_p.tile=new Object();
        java.util.Map<String,java.lang.ref.WeakReference<Object>> verified=java.util.Collections.singletonMap(
                "0:5:66:19",new java.lang.ref.WeakReference<>(holder.field_70170_p.tile));
        RemoteProtocol.Snapshot ordinary=RemoteStockServer.read(probe,holder,verified);
        check(ordinary.status==1&&ordinary.fluids.isEmpty(),"已核准的普通箱没有流体能力时跳过");
        probe.survey=5;
        check(RemoteStockServer.read(probe,holder,verified).status!=1,"已登记储罐失去流体能力时不能当作空罐");
        probe.survey=8;
        check(!probe.valid(),"探测必须属于整罐盘点");
        probe.survey=13;probe.input="5:water:null";
        check(!probe.valid(),"输入罐不得降级为可选能力");
        player.field_70170_p.loadedThrough=16;
        check(RemoteStockServer.read(second,player,java.util.Collections.emptyMap()).status==3,"客户端声明不能授予读取权限");
        second.onSite=true;
        check(RemoteStockServer.read(second,player,java.util.Collections.emptyMap()).status==0,
                "客户端自称到站不得替代专服现场权限核验");
        second.onSite=false;
        player.field_71093_bK=1;
        check(RemoteStockServer.read(second,player,java.util.Collections.emptyMap()).status==0&&player.field_70170_p.reads==0,
                "异维度禁止访问");
        snapshot.rows.get(0).contents=new org.betterautosteve.inventory.GenericFluidTransfer.Contents("5:water:null",1000,true);
        copySnapshot=new RemoteProtocol.Snapshot();roundTrip(snapshot,copySnapshot);
        check(copySnapshot.rows.get(0).contents.partial&&copySnapshot.rows.get(0).contents.amountMb==1000,"携液内容往返");
        snapshot.reason=new String(new char[31000]);
        check(!RemoteProtocol.fits(snapshot),"超长回执不能发送或截断");
        reservations(probe.port,port);
        System.out.println("RemoteProtocolTest passed");
    }
    private static void reservations(RemoteProtocol.Port fluid,RemoteProtocol.Port item){
        check(RemoteProtocol.VERSION==6&&RemoteProtocol.CHANNEL.equals("bas-stock-v6"),"旧协议不能忽略载体预留");
        RemoteProtocol.Move prepare=new RemoteProtocol.Move(93,10,fluid,"5:water:null",500,true,0);
        prepare.reservedItems.put("cell",1L);
        RemoteProtocol.Move copy=new RemoteProtocol.Move();roundTrip(prepare,copy);
        check(copy.valid()&&copy.reservedItems.equals(prepare.reservedItems),"整件保留应完整往返");
        RemoteProtocol.Move commit=new RemoteProtocol.Move(93,11,fluid,"5:water:null",500,true,10);
        check(!commit.commits(copy),"提交不能删除保留");
        commit.reservedItems.put("cell",2L);
        check(!commit.commits(copy),"提交不能更改保留量");
        commit.reservedItems.put("cell",1L);
        check(commit.valid()&&commit.commits(copy),"保留与准备一致时允许提交");
        RemoteProtocol.Move take=new RemoteProtocol.Move(93,12,fluid,"5:water:null",500,false,0);
        take.reservedItems.put("empty",1L);
        check(take.valid(),"取液也应保护整件");
        RemoteProtocol.Move ore=new RemoteProtocol.Move(93,13,item,"ore",1,false,0);
        ore.reservedItems.put("cell",1L);
        check(!ore.valid(),"物品搬运不允许附带载体保留");
        prepare.reservedItems.put("cell",0L);
        check(!prepare.valid(),"保留量必须为正");
        prepare.reservedItems.clear();prepare.reservedItems.put("",1L);
        check(!prepare.valid(),"不可保留空身份");
        prepare.reservedItems.clear();
        for(int i=0;i<36;i++){prepare.reservedItems.put("cell"+i,1L);}
        check(prepare.valid(),"36 个主背包槽均可受保护");
        prepare.reservedItems.put("cell36",1L);
        check(!prepare.valid()&&!RemoteProtocol.fits(prepare),"预留身份不能超过主背包容量");
        ByteBuf buffer=Unpooled.buffer();
        try{
            copy.toBytes(buffer);
            int entry=4+4+8;
            buffer.setInt(buffer.writerIndex()-entry-4,2);
            buffer.writeInt(4).writeBytes(new byte[]{99,101,108,108}).writeLong(2L);
            try{new RemoteProtocol.Move().fromBytes(buffer);throw new AssertionError("重复保留身份不能覆盖");}
            catch(IllegalArgumentException expected){/* 拒绝重复键。 */}
        }finally{buffer.release();}
    }
    private static void roundTrip(cpw.mods.fml.common.network.simpleimpl.IMessage from,cpw.mods.fml.common.network.simpleimpl.IMessage to){ByteBuf buffer=Unpooled.buffer();from.toBytes(buffer);to.fromBytes(buffer);}
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}}
}
