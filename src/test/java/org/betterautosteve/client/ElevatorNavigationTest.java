package org.betterautosteve.client;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** 原生触发只发按键，测试位置由假游戏tick确认；不把按键成功当到达。 */
public final class ElevatorNavigationTest {
    private static int checks;
    private ElevatorNavigationTest() { }
    public static void main(String[] args)throws Exception {
        shorterElevatorRoute();
        multiFloor();failedTeleport();cancelRelease();changedLanding();boundedDiscovery();serverConfirmation();elevatorTimeoutDiagnostics();obstruction();changedContext();releaseFailure();endReleaseFailure();hostEndRelease();
        System.out.println("ElevatorNavigationTest: "+checks+" checks passed");
    }
    private static void shorterElevatorRoute(){
        Fake fake=new Fake();fake.floors.addAll(Arrays.asList(4,12,20));
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);
        nav.request(0,Arrays.asList(new int[]{4,4,0},new int[]{1,20,0}),"two-goals");
        run(nav,fake,350);
        check("ARRIVED".equals(nav.status().get("phase"))&&fake.up==2&&fake.y==20&&Math.abs(fake.x-1.5)<.15,
                "两段电梯加一步短于同层四步，不能按垂直格数高估剩余代价 "+nav.status());
    }
    private static void multiFloor(){
        Fake fake=new Fake();fake.floors.addAll(Arrays.asList(4,12,20));fake.yaw=37;
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);nav.request(0,4,20,0,"elevators");
        run(nav,fake,700);
        check("ARRIVED".equals(nav.status().get("phase")),"自动发现同柱两段电梯并继续目标层步行："+nav.status());
        check(fake.up==2&&fake.down==0&&fake.y==20,"每段上楼各一个真实跳跃沿，不直接跳过中间楼层");
        check(fake.yaw==37&&!fake.vertical&&!fake.walking,"不改视角，到达释放电梯和普通移动绑定");
        BoundedWalkingNavigator back=new BoundedWalkingNavigator(fake);back.request(0,0,4,0,"downstairs");run(back,fake,700);
        check("ARRIVED".equals(back.status().get("phase"))&&fake.down==2&&fake.y==4,"潜行逐层下楼后到达原楼层");
    }
    private static void failedTeleport(){
        Fake fake=new Fake();fake.floors.addAll(Arrays.asList(4,12));fake.reject=true;
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);nav.request(0,0,12,0,"reject");run(nav,fake,250);
        check("BLOCKED".equals(nav.status().get("phase"))&&fake.up==1&&fake.y==4&&!fake.vertical,
                "原生规则拒绝不伪造到达、不反复触发，只有限等待后解释失败");
    }
    private static void cancelRelease(){
        Fake fake=new Fake();fake.floors.addAll(Arrays.asList(4,12));fake.reject=true;
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);nav.request(0,0,12,0,"cancel");
        for(int i=0;i<200&&fake.up==0;i++){nav.tick();fake.move();}
        check(fake.vertical,"停止前已拥有原生电梯输入");nav.cancel("Esc停止");
        check(!fake.vertical&&!fake.walking&&!Boolean.TRUE.equals(nav.status().get("ownsForward")),"Esc同时释放电梯和普通移动输入");
    }
    private static void changedLanding(){
        Fake fake=new Fake();fake.floors.addAll(Arrays.asList(4,12));
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);nav.request(0,0,12,0,"changed");
        for(int i=0;i<200&&fake.up==0;i++){nav.tick();fake.move();}
        fake.colorChanged=true;run(nav,fake,15);
        check("BLOCKED".equals(nav.status().get("phase")),"传送落点颜色改变不能继承早先路径许可");
    }
    private static void boundedDiscovery(){
        Fake fake=new Fake();fake.floors.addAll(Arrays.asList(4,100));BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);nav.request(0,0,100,0,"missing");
        for(int tick=0;tick<500;tick++){fake.probes=0;nav.tick();check(fake.probes<=17,"每tick电梯高度查询有16步扫描加1入口硬上限");if("BLOCKED".equals(nav.status().get("phase"))){break;}}
        check("BLOCKED".equals(nav.status().get("phase"))&&fake.up==0,"没有电梯链时不输入并给出失败");
    }
    private static void serverConfirmation(){
        Fake fake=new Fake();fake.floors.addAll(Arrays.asList(4,12,20));
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);nav.request(0,0,20,0,"server");
        nav.observeServerPosition("server",0,1,0.5,12,0.5);
        for(int i=0;i<150&&fake.up==0;i++){nav.tick();fake.move();}
        for(int i=0;i<10;i++){nav.tick();fake.move();}
        check("ELEVATOR_WAIT".equals(nav.status().get("phase"))&&fake.up==1,"过期的目标层服务端位置不能确认第一段或触发第二段");
        nav.observeServerPosition("other",0,2,0.5,12,0.5);nav.tick();
        nav.observeServerPosition("server",1,2,0.5,12,0.5);nav.tick();
        check("ELEVATOR_WAIT".equals(nav.status().get("phase")),"其它世界代次及维度的位置不确认到达");
        nav.observeServerPosition("server",0,2,0.5,12,0.5);nav.tick();
        check("WALKING".equals(nav.status().get("phase"))&&fake.up==1,"同代次按键后新服务端位置确认该段");
        fake.sequence=2;run(nav,fake,250);
        check("ARRIVED".equals(nav.status().get("phase"))&&fake.up==2,"第二段也独立确认服务端到达");
    }
    private static void obstruction(){
        for(int rule:new int[]{-1,1}){
            Fake fake=new Fake();fake.floors.addAll(Arrays.asList(4,12));fake.obstruction=rule;
            BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);nav.request(0,0,12,0,"rules");run(nav,fake,300);
            check("BLOCKED".equals(nav.status().get("phase"))&&fake.up==0,"未知区块、禁穿或超过穿块数时不选原生不可达楼层");
        }
    }
    private static void elevatorTimeoutDiagnostics(){
        for(int failure=0;failure<3;failure++){
            Fake fake=new Fake();fake.floors.addAll(Arrays.asList(4,12));fake.y=12;
            fake.reject=failure==0;
            BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);nav.request(0,0,4,0,"diagnostics");
            nav.observeServerPosition("diagnostics",0,7,0.5,12,0.5);
            for(int i=0;i<200&&fake.down==0;i++){nav.tick();fake.move();nav.releaseElevatorPulse();}
            if(failure==1){fake.grounded=false;}
            for(int i=0;i<90;i++){
                nav.observeServerPosition("diagnostics",0,8+i,fake.x,failure==2?12:fake.y,fake.z);
                nav.tick();fake.move();nav.releaseElevatorPulse();
            }
            String reason=String.valueOf(nav.status().get("reason"));
            String expected=failure==0?"本地未到目标层":failure==1?"本地尚未落地":"服务端未出现按键后的目标位置";
            check("BLOCKED".equals(nav.status().get("phase"))&&reason.contains(expected),"下楼超时说明实际未确认条件："+reason);
            check(reason.contains("目标=(0,4,0)")&&reason.contains("/7")&&fake.down==1,
                    "保留有界目标/位置/新旧序号证据且不重复按键："+reason);
            check(nav.status().get("clientPosition") instanceof java.util.List<?>
                    &&Boolean.valueOf(failure!=1).equals(nav.status().get("clientGrounded"))
                    &&nav.status().get("elevatorTarget") instanceof java.util.List<?>,"停止后保留最后本地位置和电梯目标");
        }
    }
    private static void changedContext(){
        for(boolean worldChange:new boolean[]{false,true}){
            Fake fake=new Fake();fake.floors.addAll(Arrays.asList(4,12));fake.reject=true;
            BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);nav.request(0,0,12,0,"context");
            for(int i=0;i<200&&fake.up==0;i++){nav.tick();fake.move();}
            if(worldChange){fake.world=new Object();}else{fake.usable=false;}
            nav.tick();check("BLOCKED".equals(nav.status().get("phase"))&&!fake.vertical,"电梯等待中换世界或失焦立即释放输入");
        }
        Fake fake=new Fake();fake.floors.addAll(Arrays.asList(4,12));fake.rotate=true;
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);nav.request(0,4,12,0,"rotation");run(nav,fake,500);
        check("ARRIVED".equals(nav.status().get("phase"))&&fake.yaw==90,"原生旋转电梯的实际新朝向可继续固定视角选键");
    }
    private static void releaseFailure(){
        Fake fake=new Fake();fake.floors.addAll(Arrays.asList(4,12));fake.reject=true;
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);nav.request(0,0,12,0,"release");
        for(int i=0;i<200&&fake.up==0;i++){nav.tick();fake.move();}
        fake.failRelease=true;nav.cancel("Esc");
        check(!fake.vertical&&Boolean.TRUE.equals(nav.status().get("ownsForward")),"普通移动释放失败仍尝试释放电梯，保留待重试所有权");
        nav.tick();check(!Boolean.TRUE.equals(nav.status().get("ownsForward"))&&fake.up==1,"下一tick只补释放，不重复电梯按键");
    }
    private static void endReleaseFailure(){
        Fake fake=new Fake();fake.floors.addAll(Arrays.asList(4,12));fake.reject=true;
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);nav.request(0,0,12,0,"end-failure");
        for(int i=0;i<200&&fake.up==0;i++){nav.tick();fake.move();}
        fake.failVerticalRelease=true;nav.releaseElevatorPulse();
        check("BLOCKED".equals(nav.status().get("phase"))&&fake.vertical&&Boolean.TRUE.equals(nav.status().get("ownsForward")),
                "END释放失败立即阻断并保留电梯输入所有权");
        nav.releaseElevatorPulse();
        check("BLOCKED".equals(nav.status().get("phase"))&&!fake.vertical&&!Boolean.TRUE.equals(nav.status().get("ownsForward"))&&fake.up==1,
                "下一END只重试释放，错误保持阻断且不再次触发");
    }
    private static void hostEndRelease()throws Exception {
        java.nio.file.Path parent=java.nio.file.Files.createTempDirectory(java.nio.file.Paths.get("build"),"elevator-end-lock-");
        java.nio.file.Path instance=java.nio.file.Files.createDirectory(parent.resolve("test-instance-elevator-end"));
        java.nio.file.Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
        try(TaskRuntimeHost host=new TaskRuntimeHost(instance)){
            Fake fake=new Fake();fake.floors.addAll(Arrays.asList(4,12));fake.reject=true;
            BoundedWalkingNavigator nav=new BoundedWalkingNavigator(fake);nav.request(0,0,12,0,"end-lock");
            for(int i=0;i<200&&fake.up==0;i++){nav.tick();fake.move();}
            java.lang.reflect.Field navigator=TaskRuntimeHost.class.getDeclaredField("navigator");navigator.setAccessible(true);navigator.set(host,nav);
            java.lang.reflect.Field lockField=TaskRuntimeHost.class.getDeclaredField("walkLock");lockField.setAccessible(true);
            java.util.concurrent.locks.Lock lock=(java.util.concurrent.locks.Lock)lockField.get(host);
            java.util.concurrent.CountDownLatch held=new java.util.concurrent.CountDownLatch(1),release=new java.util.concurrent.CountDownLatch(1);
            Thread server=new Thread(()->{lock.lock();try{held.countDown();release.await(2,java.util.concurrent.TimeUnit.SECONDS);}
                catch(InterruptedException interrupted){Thread.currentThread().interrupt();}finally{lock.unlock();}},"elevator-transfer-lock");
            server.start();
            try{
                check(held.await(2,java.util.concurrent.TimeUnit.SECONDS),"服务端事务锁测试前置");
                host.clientTick(new cpw.mods.fml.common.gameevent.TickEvent.ClientTickEvent(cpw.mods.fml.common.gameevent.TickEvent.Phase.START));
                check(fake.vertical,"服务端持锁导致START跳过，仍待本帧END释放");
                host.clientTick(new cpw.mods.fml.common.gameevent.TickEvent.ClientTickEvent(cpw.mods.fml.common.gameevent.TickEvent.Phase.END));
                check(!fake.vertical&&!Boolean.TRUE.equals(nav.status().get("ownsForward"))&&fake.up==1,"Host服务端持锁时END仍及时释放一次脉冲，不等待下一START");
            }finally{release.countDown();server.join(2500);}
        }
    }
    private static void run(BoundedWalkingNavigator nav,Fake fake,int count){for(int i=0;i<count;i++){
        nav.observeServerPosition(String.valueOf(nav.status().get("episode")),0,++fake.sequence,fake.x,fake.y,fake.z);nav.tick();fake.move();nav.releaseElevatorPulse();
    }}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private static final class Fake implements BoundedWalkingNavigator.Access {
        final Object player=new Object();Object world=new Object();final Set<Integer> floors=new HashSet<Integer>();
        double x=0.5,y=4,z=0.5,vx,vz;float yaw;int forward,strafe,up,down,probes,pending,obstruction;long sequence;
        boolean walking,vertical,reject,colorChanged,usable=true,rotate,failRelease,failVerticalRelease,grounded=true;
        @Override public BoundedWalkingNavigator.Context context(){return new BoundedWalkingNavigator.Context(player,world,0,x,y,z,usable,false,yaw,0,grounded);}
        @Override public boolean safe(int x,int y,int z){return floors.contains(y)&&z==0&&x>=0&&x<=4;}
        @Override public void movement(int forward,int strafe){if(failRelease&&forward==0&&strafe==0){failRelease=false;throw new IllegalStateException("release");}this.forward=forward;this.strafe=strafe;walking=forward!=0||strafe!=0;}
        @Override public Integer elevatorColor(int x,int y,int z){probes++;return x==0&&z==0&&floors.contains(y)?colorChanged&&y!=4?2:1:null;}
        @Override public int elevatorRange(){return 16;}
        @Override public int elevatorObstruction(int x,int y,int z){return y==8?obstruction:0;}
        @Override public void elevator(int direction){if(direction==0&&failVerticalRelease){failVerticalRelease=false;throw new IllegalStateException("vertical release");}vertical=direction!=0;if(direction>0){up++;}if(direction<0){down++;}if(direction!=0&&!reject){pending=direction;}}
        void move(){
            if(pending!=0){int next=(int)y+pending*8;if(floors.contains(next)){y=next;vx=0;vz=0;if(rotate){yaw=90;}}pending=0;}
            double radians=Math.toRadians(yaw),length=Math.hypot(forward,strafe);
            double dx=length==0?0:(strafe*Math.cos(radians)-forward*Math.sin(radians))/length;
            double dz=length==0?0:(forward*Math.cos(radians)+strafe*Math.sin(radians))/length;
            double acceleration=length>1?0.1:length==0?0:0.098;
            vx=vx*0.546+dx*acceleration;vz=vz*0.546+dz*acceleration;x+=vx;z+=vz;
        }
    }
}
