package org.betterautosteve.client;

/** 用真实观察推进，长时间工作和重复消费同一观察不等于卡住。 */
public final class NavigationProgressTest {
    private static int checks;
    private NavigationProgressTest(){ }
    public static void main(String[] args)throws Exception {
        Fake slow=new Fake();BoundedWalkingNavigator nav=new BoundedWalkingNavigator(slow);
        nav.request(0,4,4,0,"slow");
        for(int i=0;i<1500;i++){slow.sequence++;if("WALKING".equals(nav.status().get("phase"))){slow.x+=.001;}nav.tick();}
        check("WALKING".equals(nav.status().get("phase")),"超过1200tick但持续接近节点不得被总时长停止："+nav.status());
        Fake repeated=new Fake();nav=new BoundedWalkingNavigator(repeated);nav.request(0,4,4,0,"repeat");
        for(int i=0;i<10&&!"WALKING".equals(nav.status().get("phase"));i++){repeated.sequence++;nav.tick();}
        repeated.sequence++;nav.tick();
        int presses=repeated.presses;
        for(int i=0;i<100;i++){nav.tick();}
        check("WALKING".equals(nav.status().get("phase"))&&repeated.presses==presses,"同一客户端tick不累计停滞、不重复派发移动键");
        for(int i=0;i<100;i++){repeated.sequence++;repeated.x=(i&1)==0?.51:.50;nav.tick();}
        check("BLOCKED".equals(nav.status().get("phase"))&&!repeated.moving,"来回抖动未改善到节点距离，有限新观察后释放停止");
        Fake lift=new Fake();lift.elevator=true;nav=new BoundedWalkingNavigator(lift);nav.request(0,0,12,0,"lift");
        nav.observeServerPosition("lift",0,1,.5,4,.5);
        for(int i=0;i<100&&lift.lifts==0;i++){lift.sequence++;nav.tick();}
        check(lift.lifts==1,"电梯只发一次原生触发");
        for(int i=0;i<200;i++){lift.sequence++;nav.tick();nav.releaseElevatorPulse();}
        check("ELEVATOR_WAIT".equals(nav.status().get("phase"))&&lift.lifts==1,"没有新服务端样本时继续等待，不把客户端tick当原生拒绝");
        lift.y=12;
        for(int i=0;i<90;i++){lift.sequence++;nav.tick();}
        check("ELEVATOR_WAIT".equals(nav.status().get("phase")),"本地已到达仍等待新服务端确认");
        nav.observeServerPosition("lift",0,2,.5,12,.5);lift.sequence++;nav.tick();
        check("WALKING".equals(nav.status().get("phase"))&&lift.lifts==1,"迟到但同代次服务端位置完成双端确认，不重触发");
        Fake rejected=new Fake();rejected.elevator=true;nav=new BoundedWalkingNavigator(rejected);nav.request(0,0,12,0,"reject");
        for(int i=0;i<100&&rejected.lifts==0;i++){rejected.sequence++;nav.tick();}
        for(int i=1;i<100;i++){nav.observeServerPosition("reject",0,i,.5,4,.5);rejected.sequence++;nav.tick();}
        check("BLOCKED".equals(nav.status().get("phase"))&&rejected.lifts==1&&!rejected.moving,"持续收到原层服务端样本证明无进展，有限停止不重按");
        Step slowStep=new Step();nav=new BoundedWalkingNavigator(slowStep);nav.request(0,1,5,0,"step");
        for(int i=0;i<100&&slowStep.jumps==0;i++){slowStep.sequence++;nav.tick();}
        check(slowStep.jumps==1,"只通过原生一次跳跃开始台阶");
        for(int i=0;i<70;i++){slowStep.sequence++;slowStep.x+=.01;slowStep.y+=.01;slowStep.grounded=false;nav.tick();nav.releaseElevatorPulse();}
        check("STEPPING".equals(nav.status().get("phase"))&&slowStep.jumps==1,"台阶超过45个观察但持续向落点推进，不因总时长失败");
        Fake movingLift=new Fake();movingLift.elevator=true;nav=new BoundedWalkingNavigator(movingLift);nav.request(0,0,12,0,"moving-lift");
        for(int i=0;i<100&&movingLift.lifts==0;i++){movingLift.sequence++;nav.tick();}
        for(int i=1;i<=120;i++){
            movingLift.y=4+i*.04;nav.observeServerPosition("moving-lift",0,i,.5,movingLift.y,.5);movingLift.sequence++;nav.tick();nav.releaseElevatorPulse();
        }
        check("ELEVATOR_WAIT".equals(nav.status().get("phase"))&&movingLift.lifts==1,"电梯本地和服务端持续接近目标层，超过80个样本继续确认");
        commandReceipt();
        System.out.println("NavigationProgressTest: "+checks+" checks passed");
    }
    private static void commandReceipt()throws Exception {
        TaskControlClient control=new TaskControlClient(null,null,()->true,null);
        java.util.Map<String,Object> state=new java.util.LinkedHashMap<>();state.put("worldKey","world");state.put("episode","episode");state.put("playerUuid","player");state.put("dimension",0);
        java.lang.reflect.Method submit=TaskControlClient.class.getDeclaredMethod("submittedCommand",String.class,java.util.Map.class);submit.setAccessible(true);
        java.lang.reflect.Method poll=TaskControlClient.class.getDeclaredMethod("pollCommandResult",java.util.Map.class,long.class);poll.setAccessible(true);
        java.lang.reflect.Field pending=TaskControlClient.class.getDeclaredField("pending");pending.setAccessible(true);
        java.lang.reflect.Field submitted=TaskControlClient.class.getDeclaredField("submitted");submitted.setAccessible(true);
        submit.invoke(control,"request",state);long now=submitted.getLong(control)+8000000000L;
        check(poll.invoke(control,state,now)!=null&&"request".equals(pending.get(control)),"七秒仅提醒等待，保留原请求防止重复提交");
        check(poll.invoke(control,state,now+1)==null,"同一请求等待提醒只发一次");
        state.put("completedCommandId","old");state.put("commandError","");poll.invoke(control,state,now+2);
        check("request".equals(pending.get(control)),"旧请求的回执不能清除当前请求");
        state.put("completedCommandId","request");
        check(poll.invoke(control,state,now+3)==null,"成功回执清除等待，不再弹出横幅");
        submit.invoke(control,"failed",state);state.put("completedCommandId","failed");state.put("commandError","控制权失效");
        check(String.valueOf(poll.invoke(control,state,now+3)).contains("控制权失效"),"失败回执保留具体原因");
        check(pending.get(control)==null,"确定的原请求回执才结束等待");
        submit.invoke(control,"next",state);state.put("episode","replacement");poll.invoke(control,state,now+4);
        check(pending.get(control)==null,"上下文撤销丢弃旧请求引用，不能自动重发");
        submit.invoke(control,"cancelled",state);state.put("cancelledCommandId","cancelled");poll.invoke(control,state,now+5);
        check(pending.get(control)==null,"Esc明确取消原请求后即使完成字段已被停止回执覆盖也结束等待");
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private static final class Fake implements BoundedWalkingNavigator.Access {
        final Object player=new Object(),world=new Object();long sequence;double x=.5,y=4;boolean elevator,moving;int presses,lifts;
        public long observationSequence(){return sequence;}
        public BoundedWalkingNavigator.Context context(){return new BoundedWalkingNavigator.Context(player,world,0,x,y,.5,true,false,0,0,true);}
        public boolean safe(int x,int y,int z){return z==0&&x>=0&&x<=4&&(y==4||elevator&&y==12);}
        public void movement(int forward,int strafe){moving=forward!=0||strafe!=0;if(moving){presses++;}}
        public Integer elevatorColor(int x,int y,int z){return elevator&&x==0&&z==0&&(y==4||y==12)?1:null;}
        public int elevatorRange(){return elevator?16:0;}
        public void elevator(int direction){if(direction!=0){lifts++;}}
    }
    private static final class Step implements BoundedWalkingNavigator.Access {
        final Object player=new Object(),world=new Object();long sequence;double x=.5,y=4;int jumps;boolean grounded=true;
        public long observationSequence(){return sequence;}
        public BoundedWalkingNavigator.Context context(){return new BoundedWalkingNavigator.Context(player,world,0,x,y,.5,true,false,0,0,grounded);}
        public boolean safe(int x,int y,int z){return z==0&&(x==0&&y==4||x==1&&y==5);}
        public boolean stepClear(int x,double y,int z,int nextX,double nextY,int nextZ){return true;}
        public void movement(int forward,int strafe){ }
        public void stepMovement(int forward,int strafe,boolean jump){if(jump){jumps++;}}
    }
}
