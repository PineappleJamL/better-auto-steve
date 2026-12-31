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

/** 首次读、连续复核、换块和重连均按本次实物与权限判定。 */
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
        int[] inventory={7};
        RemoteStockServer.Inspection inspection=(q,access)->{
            RemoteProtocol.Snapshot result=new RemoteProtocol.Snapshot(q,1,"");
            result.rows.add(new RemoteProtocol.Row(q.port.slot,"iron",inventory[0],64,64));
            return result;
        };
        assert RemoteStockServer.read(chest,session,Player.class,inspection).rows.get(0).count==7;
        assert session.permit==null:"首次双箱核验不产生搬运许可";
        inventory[0]=3;
        assert RemoteStockServer.read(chest,session,Player.class,inspection).rows.get(0).count==3:"不能复用旧数量";
        world.loadedThrough=15;
        int before=world.reads;
        assert RemoteStockServer.read(chest,session,Player.class,inspection).status==3&&world.reads==before;
        assert session.tiles.isEmpty():"后半区块未加载不能保留凭据";
        world.loadedThrough=16;
        Access pair=new Access(1,world.tile,world.other);
        session.remember(0,15,64,0,pair);
        world.other=new Object();
        assert RemoteStockServer.read(chest,session,Player.class,inspection).status==0&&session.tiles.isEmpty();
        world.deniedX=16;
        assert RemoteStockServer.read(chest,session,Player.class,(q,a)->{throw new AssertionError("后半撤权时不能读库存");}).status==0;
        world.deniedX=-1;
        assert RemoteStockServer.read(chest,session,Player.class,(q,a)->{
            world.other=new Object();return inspection.read(q,a);
        }).status==0&&session.tiles.isEmpty():"回调更换后半箱不能发布库存";
        Query single=new Query(93,10,Port.item(Endpoint.inventory("world",0,5,66,19,27,2,1)),
                Collections.singletonList(2),null);
        assert RemoteStockServer.read(single,session,Player.class,inspection).rows.get(0).count==3;
        // 在同一连接启动下一轮，上一轮缓存不能阻止按照新实物重新核验。
        session.scope=new RemoteScope("world",0);
        world.tile=new Object();
        assert RemoteStockServer.read(single,session,Player.class,inspection).status==1:"前一轮远读缓存阻塞新任务";
        RemoteStockServer.Inspection special=(q,a)->{
            if(!a.onSite){throw new org.betterautosteve.inventory.ServerStockReader.SiteRequired();}
            return inspection.read(q,a);
        };
        assert RemoteStockServer.read(single,session,Player.class,special).status==3:"普通远读不证明到站";
        session.remember(0,5,66,19,new Access(0,world.tile,null));
        assert RemoteStockServer.read(single,session,Player.class,special).status==1;
        session.scope=new RemoteScope("world",0);
        assert RemoteStockServer.read(single,session,Player.class,special).status==1:"新轮可复用未变化的到站证据";
        world.tile=new Object();
        session.scope=new RemoteScope("world",0);
        assert RemoteStockServer.read(single,session,Player.class,special).status==3:"新方块不能继承旧到站证据";
        session.remember(0,5,66,19,new Access(0,world.tile,null));
        assert RemoteStockServer.read(single,new Session(93,player,world),Player.class,special).status==3;
        RemoteProtocol.Snapshot rejected=RemoteStockServer.read(single,session,Player.class,(q,a)->{
            throw new org.betterautosteve.inventory.InventoryLogisticsAdapter.RemoteStockUnavailableException("私有 GT 机器不属于当前玩家");
        });
        assert rejected.status==0&&"私有 GT 机器不属于当前玩家".equals(rejected.reason)&&session.tiles.isEmpty();
        session.remember(0,5,66,19,new Access(0,world.tile,null));
        world.permitted=false;
        assert RemoteStockServer.read(single,session,Player.class,special).status==0&&session.tiles.isEmpty();
        world.permitted=true;

        Query probe=new Query(93,9,Port.fluid(new Address("world",0,5,66,19,0)),Collections.emptyList(),null);
        probe.survey=13;probe.onSite=true;
        Access first=new Access(0,world.tile,null);
        assert RemoteStockServer.observeNearby(probe,session,null,first,Player.class).status==1:"普通箱到站无流体接口可跳过";
        probe.onSite=false;
        assert status(probe,session)==1:"无需开窗，已核实目标可以再次远程盘点";
        assert status(probe,new Session(93,player,world))==1:"重连后普通仓库独立核验，不要求开窗";
        assert status(probe,new Session(93,player,new Object()))==0:"切换世界后旧凭证无效";
        world.permitted=false;
        assert status(probe,session)==0&&session.tiles.isEmpty():"撤权后停止并丢弃凭据";
        probe.onSite=true;
        Session denied=new Session(93,player,world);
        assert RemoteStockServer.observeNearby(probe,denied,null,first,Player.class).status==0&&denied.tiles.isEmpty()
                :"被撤权的可选探测不能靠到站回退记录证据";
        probe.onSite=false;
        world.permitted=true;
        session.remember(0,5,66,19,first);
        first.first.clear();
        int reads=world.reads;
        assert status(probe,session)==0&&world.reads==reads:"失效弱引用不可读取方块";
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
        Object player=new Object(){
            public final Object inventoryContainer=new Object(),openContainer=inventoryContainer;
        };
        Session session=new Session(47,player,new Object());
        java.lang.reflect.Field storage=session.config.getClass().getDeclaredField("storage");
        storage.setAccessible(true);storage.set(session.config,new Object());
        java.lang.reflect.Field remaining=session.config.getClass().getDeclaredField("remaining");
        remaining.setAccessible(true);remaining.setInt(session.config,3);
        if(owner!=null){
            java.lang.reflect.Field machines=Session.class.getDeclaredField("machines");
            machines.setAccessible(true);machines.set(session,owner);
        }
        java.lang.reflect.Field registry=RemoteStockServer.class.getDeclaredField("sessions");
        registry.setAccessible(true);
        ((java.util.Map<Object,Session>)registry.get(service)).put(handler,session);
        service.tick(new cpw.mods.fml.common.gameevent.TickEvent.ServerTickEvent(
                cpw.mods.fml.common.gameevent.TickEvent.Phase.END));
        assert remaining.getInt(session.config)==2&&storage.get(session.config)!=null:"空队列也须推进配置凭据有效期";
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
        assert storage.get(session.config)==null:"撤销后不能沿用上一轮仓储配置凭据";
        assert session.accept(47,8);
    }
    private static int status(Query query,Session session){
        return RemoteStockServer.read(query,session,null,Player.class).status;
    }
}
