package org.betterautosteve.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Arrays;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 协议离线边界测试。不连接真实服务器，不伪造库存核验成功。 */
public final class RemoteProtocolTest {
    public static void main(String[] args){
        Endpoint endpoint=Endpoint.inventory("world",0,32,64,48,27,4,2);
        RemoteProtocol.Port port=RemoteProtocol.Port.item(endpoint);
        check(port.equals(RemoteProtocol.Port.item(endpoint)),"同一配置端口应稳定匹配");
        RemoteProtocol.Hello hello=new RemoteProtocol.Hello();hello.version=RemoteProtocol.VERSION;
        RemoteProtocol.Hello copyHello=new RemoteProtocol.Hello();roundTrip(hello,copyHello);check(copyHello.version==RemoteProtocol.VERSION,"握手版本保持");
        RemoteProtocol.Configure configure=new RemoteProtocol.Configure(Arrays.asList(port));RemoteProtocol.Configure copyConfigure=new RemoteProtocol.Configure();roundTrip(configure,copyConfigure);
        check(copyConfigure.ports.size()==1&&copyConfigure.ports.get(0).equals(port),"配置清单保持端口边界");
        RemoteProtocol.Query query=new RemoteProtocol.Query(7,port,0);RemoteProtocol.Query copyQuery=new RemoteProtocol.Query();roundTrip(query,copyQuery);
        check(copyQuery.requestId==7&&copyQuery.kind==0&&copyQuery.port.equals(port),"查询保持请求身份");
        RemoteProtocol.Snapshot snapshot=new RemoteProtocol.Snapshot();snapshot.requestId=7;snapshot.status=0;snapshot.reason="端口区块当前未加载";snapshot.rows.add(new RemoteProtocol.Row(4,"minecraft:iron_ingot",3,64,64));snapshot.fluids.add(new RemoteProtocol.FluidRow(null,0,1000));
        RemoteProtocol.Snapshot copySnapshot=new RemoteProtocol.Snapshot();roundTrip(snapshot,copySnapshot);
        check(copySnapshot.status==0&&copySnapshot.rows.size()==1&&copySnapshot.rows.get(0).count==3&&copySnapshot.fluids.get(0).identity==null,"UNKNOWN回执保持且不冒充库存成功");
        System.out.println("RemoteProtocolTest: 5 checks passed");
    }
    private static void roundTrip(cpw.mods.fml.common.network.simpleimpl.IMessage from,cpw.mods.fml.common.network.simpleimpl.IMessage to){ByteBuf buffer=Unpooled.buffer();from.toBytes(buffer);to.fromBytes(buffer);}
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}}
}
