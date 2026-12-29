package org.betterautosteve.client;

/** 由 r47 停步坐标、原生起跳速度和实测支撑面回放，经过正式搜索及按键释放路径。 */
public final class FractionalStepTest {
    private static final double PIPE=7.590000033378601;
    private static int checks;
    private FractionalStepTest(){ }

    public static void main(String[] args){
        cross(7,PIPE,true);
        check(BoundedWalkingNavigator.stepTop(7,PIPE)==10&&BoundedWalkingNavigator.stepTop(7.125,7.75)==10,
                "导管及同格碰撞面跳跃都须核到头顶经过的最高一层");
        check(BoundedWalkingNavigator.stepTop(PIPE,7)==9&&BoundedWalkingNavigator.stepTop(7,8)==10,
                "下降和普通整格起跳净空范围保持不变");
        for(double rise:new double[]{.501,.5625,.625,.6875,.75,.8125,.9375,1.0}){
            cross(7,7+rise,false);
        }
        cross(7.125,7.75,false);
        cross(7.375,8.0,false);
        cross(7.59,8.25,false);
        for(int fault=0;fault<6;fault++){stop(fault);}
        System.out.println("FractionalStepTest: "+checks+" checks passed");
    }

    private static void cross(double from,double to,boolean recorded){
        Lane lane=new Lane(from,to);
        BoundedWalkingNavigator nav=lane.start();
        double vy=.42F;
        int tick=0;
        while(!lane.grounded&&tick<18){
            tick++;
            lane.y+=vy;vy=(vy-.08)*.98F;
            lane.z=Math.max(18.5,19.5-tick*.11);
            if(recorded&&tick==4){
                lane.z=19.066022712553362;
                check(lane.y==8.166109260938214,"跳跃第4刻应与现场脚底坐标完全一致");
            }
            if(vy<0&&lane.y<=to){lane.y=to;lane.grounded=true;}
            nav.tick();nav.releaseElevatorPulse();
            if(!lane.grounded){
                check("STEPPING".equals(nav.status().get("phase")),"正常腾空误停或提前到达，tick="+tick+" "+nav.status());
            }
        }
        for(int i=0;i<5;i++){nav.tick();nav.releaseElevatorPulse();}
        check(lane.grounded&&"ARRIVED".equals(nav.status().get("phase"))&&lane.jumps==1&&!lane.input,
                "只跳一次，落地后确认到站并释放按键 "+nav.status());
    }

    private static void stop(int fault){
        Lane lane=new Lane(7,PIPE);
        BoundedWalkingNavigator nav=lane.start();
        lane.y=8.166109260938214;lane.z=19.066022712553362;
        if(fault==0){lane.y=8.4;}
        if(fault==1){lane.x=23.85;}
        if(fault==2){lane.roof=true;}
        if(fault==3){lane.to=7.625;}
        if(fault==4){lane.y=6.8;}
        if(fault==5){nav.cancel("Esc");}
        nav.tick();nav.releaseElevatorPulse();
        check((fault==5?"IDLE":"BLOCKED").equals(nav.status().get("phase"))&&!lane.input&&lane.jumps==1,
                "异常高度、横向偏移、净空或支撑变化、跌落及接管仍须释放输入 "+fault+" "+nav.status());
    }

    private static final class Lane implements BoundedWalkingNavigator.Access {
        final Object player=new Object(),world=new Object();
        final double from;
        double to,x=23.578392086212705,y,z=19.5;
        int jumps;
        boolean input,roof,grounded=true;
        Lane(double from,double to){this.from=from;this.to=to;y=from;}
        BoundedWalkingNavigator start(){
            BoundedWalkingNavigator nav=new BoundedWalkingNavigator(this);
            nav.request(180,23,(int)to,18,"step");
            for(int i=0;i<12&&jumps==0;i++){nav.tick();}
            check(jumps==1&&"STEPPING".equals(nav.status().get("phase")),"应选中相邻支撑面并起跳 "+nav.status());
            nav.releaseElevatorPulse();grounded=false;
            return nav;
        }
        public BoundedWalkingNavigator.Context context(){
            return new BoundedWalkingNavigator.Context(player,world,180,x,y,z,true,false,-172.76287841796875,37.58317565917969,grounded);
        }
        public boolean safe(int bx,int by,int bz){return standingHeight(bx,by,bz)==by;}
        public double standingHeight(int bx,int by,int bz){
            double feet=bz==19?from:bz==18?to:Double.NaN;
            return bx==23&&by==(int)feet?feet:Double.NaN;
        }
        public boolean partialAt(int bx,int by,int bz){return standingHeight(bx,by,bz)!=by;}
        public double naturalHeight(double px,double pz,double low,double high){
            double feet=pz<19.3?to:from;
            return feet>=low&&feet<=high?feet:Double.NaN;
        }
        public boolean stepClear(int x,double y,int z,int nextX,double nextY,int nextZ){return !roof;}
        public void movement(int forward,int strafe){input=forward!=0||strafe!=0;}
        public void stepMovement(int forward,int strafe,boolean jump){
            movement(forward,strafe);if(jump){jumps++;input=true;}
        }
    }
    private static void check(boolean ok,String message){checks++;if(!ok){throw new AssertionError(message);}}
}
