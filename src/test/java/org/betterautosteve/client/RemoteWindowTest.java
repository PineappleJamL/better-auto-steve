package org.betterautosteve.client;

/** 回执必须来自当前窗口的指定流水号。单靠点击后的本地预测不能通过。 */
public final class RemoteWindowTest {
    private RemoteWindowTest() { }
    public static void main(String[] args) throws Exception {
        RemoteWindowSync sync=new RemoteWindowSync();
        require(!sync.opened(7,45));
        sync.items(5,45);
        require(!sync.opened(7,45));
        sync.items(7,45);
        require(sync.opened(7,45));
        expectFailure(()->sync.opened(7,44));
        sync.arm(7,Short.MAX_VALUE);
        expectFailure(()->sync.arm(7,Short.MAX_VALUE));
        sync.ack(6,Short.MIN_VALUE,true);
        sync.ack(7,Short.MAX_VALUE,true);
        require(!sync.confirmed(7,Short.MIN_VALUE));
        expectFailure(()->sync.confirmed(7,Short.MAX_VALUE));
        sync.ack(7,Short.MIN_VALUE,true);
        require(sync.confirmed(7,Short.MIN_VALUE));
        sync.arm(7,(short)0);
        require(!sync.confirmed(7,(short)1));
        sync.ack(7,(short)1,false);
        sync.ack(7,(short)1,true);
        expectFailure(()->sync.confirmed(7,(short)1));
        require(RemoteWindow.describe(null,64).count==0);
        RemoteWindow window=new RemoteWindow(new Object());
        require(!window.active()&&window.close());
        expectFailure(()->window.click(-999,0));
        expectFailure(window::pollClick);
        window.abandon();
        require(!window.active());
        Object overlay=new Object();
        require(RemoteWindow.restoreAfterClose(overlay,null,true,true));
        require(!RemoteWindow.restoreAfterClose(overlay,new Object(),true,true));
        require(!RemoteWindow.restoreAfterClose(overlay,null,true,false));
        require(!RemoteWindow.restoreAfterClose(overlay,null,false,true));
        require(!RemoteWindow.restoreAfterClose(null,null,true,true));
        taskOpening();
        nettyIfPresent();
        System.out.println("RemoteWindowTest OK");
    }
    private static void taskOpening()throws Exception {
        org.betterautosteve.inventory.InteractionReachTest.Game game=new org.betterautosteve.inventory.InteractionReachTest.Game();
        game.theWorld.isRemote=true;game.thePlayer.posY=65.625;
        require(RemoteWindow.reachable(game,game.thePlayer,2,65,0,RemoteOpening.GT));
        require(RemoteWindow.reachable(game,game.thePlayer,2,65,0,RemoteOpening.BENCH));
        require(!RemoteWindow.reachable(game,game.thePlayer,2,65,0,0));
        require(RemoteWindow.reachable(game,game.thePlayer,5,65,0,0));
        require(!RemoteWindow.reachable(game,game.thePlayer,6,65,0,RemoteOpening.GT));
        org.betterautosteve.task.TaskConfiguration.Endpoint point=
                org.betterautosteve.task.TaskConfiguration.Endpoint.inventory("world",180,19,64,20,8,5,1);
        for(RemoteOp.Kind kind:new RemoteOp.Kind[]{RemoteOp.Kind.INSTALL,RemoteOp.Kind.RETURN}){
            RemoteOp op=new RemoteOp(kind,point,null,"mold",1,null);
            require(RemoteWindow.taskKind(op)==RemoteOpening.GT&&op.item==point&&op.item.slot==5&&op.item.side==1);
        }
        require(RemoteWindow.taskKind(new RemoteOp(RemoteOp.Kind.CRAFT,point,null,null,1,null))==RemoteOpening.BENCH);
        expectFailure(()->RemoteWindow.taskKind(new RemoteOp(RemoteOp.Kind.READ,point,null,null,0,null)));
    }
    /** 无需把游戏运行库加入产品依赖。独立验证时传入整合包原版 Netty。 */
    private static void nettyIfPresent()throws Exception {
        Class<?> channel;
        try{channel=Class.forName("io.netty.channel.embedded.EmbeddedChannel");}
        catch(ClassNotFoundException absent){return;}
        Class<?> handler=Class.forName("io.netty.channel.ChannelHandler");
        Class<?> adapter=Class.forName("io.netty.channel.ChannelInboundHandlerAdapter");
        Object handlers=java.lang.reflect.Array.newInstance(handler,1);
        java.lang.reflect.Array.set(handlers,0,adapter.getConstructor().newInstance());
        Object embedded=channel.getConstructor(handlers.getClass()).newInstance(handlers);
        Object pipe=channel.getMethod("pipeline").invoke(embedded);
        Class<?> pipeline=Class.forName("io.netty.channel.ChannelPipeline");
        pipeline.getMethod("addFirst",String.class,handler).invoke(pipe,"packet_handler",adapter.getConstructor().newInstance());
        Object names=pipeline.getMethod("names").invoke(pipe);
        RemoteWindowSync sync=new RemoteWindowSync();
        sync.attach(embedded);
        Object packet=new Object();
        require((Boolean)channel.getMethod("writeInbound",Object[].class).invoke(embedded,(Object)new Object[]{packet}));
        require(channel.getMethod("readInbound").invoke(embedded)==packet);
        require(channel.getMethod("readOutbound").invoke(embedded)==null);
        sync.detach();
        require(names.equals(pipeline.getMethod("names").invoke(pipe)));
        channel.getMethod("finish").invoke(embedded);
        System.out.println("RemoteWindowTest EmbeddedChannel OK");
    }
    interface Attempt {void run() throws Exception;}
    private static void expectFailure(Attempt a) throws Exception {
        try{a.run();}catch(IllegalStateException expected){return;}
        throw new AssertionError("本应拒绝");
    }
    private static void require(boolean b){if(!b){throw new AssertionError();}}
}

