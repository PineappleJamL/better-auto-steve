package org.betterautosteve.network;

import java.util.Collections;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.network.RemoteProtocol.Port;
import org.betterautosteve.network.RemoteProtocol.Query;
import org.betterautosteve.network.RemoteProtocolTest.Player;
import org.betterautosteve.network.RemoteProtocolTest.World;
import org.betterautosteve.network.RemoteStockServer.Access;
import org.betterautosteve.network.RemoteStockServer.Session;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 远距盘点只接受本连接现场核准过的完整目标。 */
public final class RemoteStockAccessTest {
    public static void main(String[] args)throws Exception {
        cancelWhenFull(null);
        Player player=new Player();
        World world=player.field_70170_p;
        world.loadedThrough=16;
        world.tile=new Object();world.other=new Object();
        Session session=new Session(93,player,world);
        Query chest=new Query(93,8,Port.item(Endpoint.doubleChest("world",0,15,64,0,1,43)),
                Collections.singletonList(43),null);
        session.remember(0,15,64,0,new Access(0,world.tile,null));
        assert status(chest,session)==3&&world.reads==0:"单半箱凭证不得授权另一半";
        Access pair=new Access(1,world.tile,world.other);
        session.remember(0,15,64,0,pair);
        world.loadedThrough=15;
        assert status(chest,session)==3&&world.reads==0:"双箱后半区块未加载不得读取方块";
        world.loadedThrough=16;
        assert status(chest,session)==3&&world.reads==0:"加载区块不能恢复已过期证据";
        session.remember(0,15,64,0,pair);
        assert pair.matches(world,chest.port);
        world.other=new Object();
        assert status(chest,session)==3&&session.tiles.isEmpty():"双箱仅换后半也必须到站";

        Query probe=new Query(93,9,Port.fluid(new Address("world",0,5,66,19,0)),Collections.emptyList(),null);
        probe.survey=13;probe.onSite=true;
        Access first=new Access(0,world.tile,null);
        assert RemoteStockServer.observeNearby(probe,session,null,first,Player.class).status==1:"普通箱到站无流体接口可跳过";
        probe.onSite=false;
        assert status(probe,session)==1:"无需开窗，已核实目标可以再次远程盘点";
        assert status(probe,new Session(93,player,world))==3:"重连不沿用旧凭证";
        assert status(probe,new Session(93,player,new Object()))==0:"切换世界后旧凭证无效";
        world.permitted=false;
        assert status(probe,session)==3:"撤权后普通箱也不能继续远程探测";
        probe.onSite=true;
        Session denied=new Session(93,player,world);
        assert RemoteStockServer.observeNearby(probe,denied,null,first,Player.class).status==0&&denied.tiles.isEmpty()
                :"被撤权的可选探测不能靠到站回退记录证据";
        probe.onSite=false;
        world.permitted=true;
        first.first.clear();
        int reads=world.reads;
        assert status(probe,session)==3&&world.reads==reads:"失效弱引用不可读取方块";
        probe.onSite=true;
        assert RemoteStockServer.observeNearby(probe,session,null,new Access(0,new Object(),null),Player.class).status==0;
        assert session.tiles.isEmpty():"核验期间替换目标不得留下证据";
        for(int x=0;x<4097;x++){session.remember(0,x,64,0,pair);}
        assert session.tiles.size()==4096&&!session.tiles.containsKey("0:0:64:0"):"证据必须有上限";
        session.remember(0,100,64,0,pair);
        assert session.tiles.size()==4096:"重复到站不得额外淘汰其它证据";
        System.out.println("RemoteStockAccessTest passed");
    }
    @SuppressWarnings("unchecked")
    public static void cancelWhenFull(org.betterautosteve.client.RemoteMachine.Server owner)throws Exception{
        RemoteStockServer service=new RemoteStockServer();
        Object handler=new Object();
        Session session=new Session(47,new Object(),new Object());
        if(owner!=null){
            java.lang.reflect.Field machines=Session.class.getDeclaredField("machines");
            machines.setAccessible(true);machines.set(session,owner);
        }
        java.lang.reflect.Field registry=RemoteStockServer.class.getDeclaredField("sessions");
        registry.setAccessible(true);
        ((java.util.Map<Object,Session>)registry.get(service)).put(handler,session);
        java.lang.reflect.Method send=RemoteStockServer.class.getDeclaredMethod("offer",Object.class,
                cpw.mods.fml.common.network.simpleimpl.IMessage.class);
        send.setAccessible(true);
        for(int i=0;i<128;i++){send.invoke(service,new Object(),new Query());}
        session.last=6;
        RemoteProtocol.Cancel cancel=new RemoteProtocol.Cancel(47,7);
        cancel.endRun=true;
        send.invoke(service,handler,cancel);
        send.invoke(service,handler,new RemoteProtocol.Cancel(47,7));
        send.invoke(service,handler,new RemoteProtocol.Cancel(47,6));
        send.invoke(service,handler,new RemoteProtocol.Cancel(46,50));
        service.tick(new cpw.mods.fml.common.gameevent.TickEvent.ServerTickEvent(
                cpw.mods.fml.common.gameevent.TickEvent.Phase.END));
        assert session.last==7&&!session.accept(47,7):"满队列也必须优先撤销旧请求，不能被过期撤销覆盖";
        assert session.accept(47,8);
    }
    private static int status(Query query,Session session){
        return RemoteStockServer.read(query,session,null,Player.class).status;
    }
}
