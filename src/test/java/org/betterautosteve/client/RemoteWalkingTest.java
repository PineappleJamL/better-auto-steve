package org.betterautosteve.client;

import org.betterautosteve.inventory.InteractionReach;
import org.betterautosteve.inventory.InteractionReachTest;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Paths;
import java.util.Collections;

/** 失败释放移动键后，仍需保留导航器重试，不能让旧输入进入下一轮。 */
public final class RemoteWalkingTest {
    public static void main(String[] args)throws Exception {
        wire();
        Method job=RemoteChainTest.class.getDeclaredMethod("job",int.class,String.class,SupplyLink[].class);
        job.setAccessible(true);
        ChainPreflight.Job root=(ChainPreflight.Job)job.invoke(null,0,"product",new SupplyLink[0]);
        RemoteRun run=new RemoteRun(new Object(),new Object(),new Object(),Paths.get("."),null,"episode",root,Collections.emptyList());
        reach(root);
        failureDetail();
        pulse(root);
        disconnect(root);
        Fake fake=new Fake();
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);
        nav.request(0,3,4,0,"episode");
        for(int i=0;i<50&&!fake.held;i++){nav.tick();}
        assert fake.held;
        Field field=RemoteRun.class.getDeclaredField("walk");field.setAccessible(true);field.set(run,nav);
        run.stop("Esc",false);
        run.releasePulse();
        assert !fake.held:"暂停时释放失败必须继续重试";
        System.out.println("RemoteWalkingTest OK");
    }
    public static final class Client {
        public final InteractionReachTest.World theWorld=new InteractionReachTest.World();
        public final Client thePlayer=this,playerController=this,boundingBox=this;
        public final InteractionReachTest.World worldObj=theWorld;
        public double posX=.5,posY=65.94,posZ=.5,minY=64.32;
        public float getEyeHeight(){return .12F;}
        public float getBlockReachDistance(){return 4.5F;}
    }
    private static void reach(ChainPreflight.Job root)throws Exception {
        Client mc=new Client();mc.theWorld.isRemote=true;
        assert InteractionReach.canReachClient(mc,mc.thePlayer,5,65,0);
        assert !InteractionReach.canReachFrom(mc.theWorld,.5,mc.posY+mc.getEyeHeight(),.5,4.5,5,65,0);
        RemoteRun run=new RemoteRun(mc,mc.thePlayer,mc.theWorld,Paths.get("."),null,"episode",root,Collections.emptyList());
        Endpoint at=Endpoint.inventory("world",0,5,65,0,27,0,1);
        set(run,"op",new RemoteOp(RemoteOp.Kind.READ,at,null,null,0,null));
        Method arrived=RemoteRun.class.getDeclaredMethod("arrived");arrived.setAccessible(true);
        assert Boolean.TRUE.equals(arrived.invoke(run)):"客户端本已能触及目标，不应再寻路";
        RemoteRun stale=new RemoteRun(mc,mc.thePlayer,new Object(),Paths.get("."),null,"episode",root,Collections.emptyList());
        set(stale,"op",new RemoteOp(RemoteOp.Kind.READ,at,null,null,0,null));
        try{arrived.invoke(stale);throw new AssertionError("位置可达不能继承前一世界的动作");}
        catch(java.lang.reflect.InvocationTargetException rejected){assert rejected.getCause() instanceof IllegalStateException;}
    }
    private static void failureDetail(){
        Throwable issue=new IllegalStateException("无法到站"){
            private static final long serialVersionUID=1L;
            private int visits;
            @Override public Throwable getCause(){
                if(++visits>32){throw new AssertionError("错误诊断不能在循环原因链中卡住客户端线程");}
                return super.getCause();
            }
        };
        Throwable wrapper=new IllegalStateException("导航失败",issue);
        assert RemoteRun.detail(wrapper).equals("无法到站");
        issue.initCause(wrapper);
        assert !RemoteRun.detail(issue).isEmpty();
        assert RemoteRun.detail(new IllegalStateException(new String(new char[4096]))).length()<=2048;
    }
    private static void disconnect(ChainPreflight.Job root)throws Exception {
        java.nio.file.Path folder=java.nio.file.Files.createTempDirectory(Paths.get("build"),"release-");
        java.nio.file.Files.createFile(folder.resolve(".gtnhwalking-test-instance"));
        TaskRuntimeHost host=new TaskRuntimeHost(folder);
        try{
            Fake fake=new Fake();
            BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);
            nav.request(0,3,4,0,"episode");
            for(int i=0;i<50&&!fake.held;i++){nav.tick();}
            assert fake.held;
            RemoteRun run=new RemoteRun(new Object(),new Object(),new Object(),folder,null,"episode",root,Collections.emptyList());
            set(run,"walk",nav);set(host,"remoteRun",run);
            Method stop=TaskRuntimeHost.class.getDeclaredMethod("stopRemoteContext",String.class);
            stop.setAccessible(true);stop.invoke(host,"断线");
            host.clientTick(new cpw.mods.fml.common.gameevent.TickEvent.ClientTickEvent(
                    cpw.mods.fml.common.gameevent.TickEvent.Phase.END));
            assert fake.failed&&!fake.held&&!host.remoteSession():"断线不能丢弃释放未成功的按键";
        }finally{host.close();}
    }
    private static void pulse(ChainPreflight.Job root)throws Exception {
        java.nio.file.Path folder=java.nio.file.Files.createTempDirectory(Paths.get("build"),"pulse-");
        java.nio.file.Files.createFile(folder.resolve(".gtnhwalking-test-instance"));
        TaskRuntimeHost host=new TaskRuntimeHost(folder);
        try{
            RemoteRun run=new RemoteRun(new Object(),new Object(),new Object(),folder,null,"episode",root,Collections.emptyList());
            BoundedWalkingNavigator nav=new BoundedWalkingNavigator(new Fake());
            set(nav,"elevatorPressed",true);
            set(run,"walk",nav);
            set(host,"remoteRun",run);
            host.prepareLegacyElevatorInput(new cpw.mods.fml.common.gameevent.TickEvent.ClientTickEvent(
                    cpw.mods.fml.common.gameevent.TickEvent.Phase.START));
            assert run.running();
            host.prepareLegacyElevatorInput(new cpw.mods.fml.common.gameevent.TickEvent.ClientTickEvent(
                    cpw.mods.fml.common.gameevent.TickEvent.Phase.END));
            assert !run.running():"电梯脉冲前必须再次确认联机许可";
        }finally{host.close();}
    }
    private static void set(Object target,String name,Object value)throws Exception {
        Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);f.set(target,value);
    }
    private static void wire(){
        io.netty.buffer.ByteBuf b=io.netty.buffer.Unpooled.buffer();
        try{
            RemoteWalking.Request sent=new RemoteWalking.Request(180,0,null,0);
            sent.session=9;sent.id=125;sent.toBytes(b);
            RemoteWalking.Request request=new RemoteWalking.Request();request.fromBytes(b);
            assert !b.isReadable();
            RemoteWalking.Server server=new RemoteWalking.Server();
            RemoteWalking.Reply response=server.handle(new Object(),request,1.25,64.5,-2.75);
            b.clear();response.toBytes(b);
            RemoteWalking.Reply reply=new RemoteWalking.Reply();reply.fromBytes(b);
            assert !b.isReadable()&&reply.ok&&reply.done&&sent.accepts(reply);
            assert reply.x==1.25&&reply.y==64.5&&reply.z==-2.75;
            reply.session++;assert !sent.accepts(reply);reply.session--;
            reply.id--;assert !sent.accepts(reply);reply.id++;
            reply.dimension++;assert !sent.accepts(reply);reply.dimension--;
            reply.kind++;assert !sent.accepts(reply);reply.kind--;
            sent.reply=reply;assert !sent.accepts(reply);
            assert !server.handle(new Object(),request,1,Double.NaN,0).ok;
            NativeWalkingDoor.Door door=new NativeWalkingDoor.Door(19,64,20,3,"door",false,true,true,NativeWalkingDoor.State.OPENED);
            RemoteWalking.Request close=new RemoteWalking.Request(180,2,door,125);
            close.session=9;close.id=126;
            b.clear();close.toBytes(b);
            RemoteWalking.Request decoded=new RemoteWalking.Request();decoded.fromBytes(b);
            assert !b.isReadable()&&decoded.door.sameLayout(door)&&decoded.opening==125;
            assert !server.handle(new Object(),decoded,19,64,20).ok:"禁止没有本次开门归属的关门";
        }finally{b.release();}
    }
    private static final class Fake implements BoundedWalkingNavigator.Access {
        boolean held,failed;
        public BoundedWalkingNavigator.Context context(){return new BoundedWalkingNavigator.Context(this,this,0,.5,4,.5,true,false);}
        public boolean safe(int x,int y,int z){return y==4&&z==0&&x>=0&&x<=4;}
        public void movement(int f,int s){
            if(held&&f==0&&s==0&&!failed){failed=true;throw new IllegalStateException("释放失败");}
            held=f!=0||s!=0;
        }
    }
}
