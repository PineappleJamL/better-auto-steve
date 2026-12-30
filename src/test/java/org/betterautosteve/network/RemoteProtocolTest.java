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
        public boolean func_72899_e(int x,int y,int z){return x<=loadedThrough;}
        public Object func_147438_o(int x,int y,int z){reads++;throw new AssertionError("无授权或未加载时不能读方块");}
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
        check(RemoteStockServer.read(second,player,java.util.Collections.emptyMap()).status==0,"后半区块未加载必须先返回未知");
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
        System.out.println("RemoteProtocolTest: 13 checks passed");
    }
    private static void roundTrip(cpw.mods.fml.common.network.simpleimpl.IMessage from,cpw.mods.fml.common.network.simpleimpl.IMessage to){ByteBuf buffer=Unpooled.buffer();from.toBytes(buffer);to.fromBytes(buffer);}
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}}
}
