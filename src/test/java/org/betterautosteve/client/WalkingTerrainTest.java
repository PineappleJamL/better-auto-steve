package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.List;

public final class WalkingTerrainTest {
    private WalkingTerrainTest() { }

    public static void main(String[] args) {
        check(BoundedWalkingNavigator.hasExternalSpeedEffect("team.chisel.block.BlockConcrete")
                &&BoundedWalkingNavigator.hasExternalSpeedEffect("team.chisel.block.BlockCarvableConcreteStairs")
                &&BoundedWalkingNavigator.hasExternalSpeedEffect("team.chisel.block.BlockCarvableConcreteSlab")
                &&!BoundedWalkingNavigator.hasExternalSpeedEffect("team.chisel.block.BlockCarvable"),
                "Chisel 独立速度事件覆盖整砖、楼梯和半砖，普通雕刻砖不受影响");
        Fixture up=new Fixture(0.5,4);
        run(up,4,6);
        Fixture down=new Fixture(4.5,6);
        down.simulateFall=true;
        run(down,0,4);
        check(down.airborneReleases>0,"下降尚未落地时只释放输入，落地后继续");
        Fixture lowerSlab=new Fixture(1.5,4.5);
        run(lowerSlab,4,6);
        Fixture tread=new Fixture(2.1,4.5);
        run(tread,4,6);
        Fixture seam=new Fixture(2.82,5.5);
        run(seam,0,4);
        Fixture lip=new Fixture(2.198,4.5);
        check(!Double.isFinite(lip.naturalHeight(lip.x,lip.z,4.49,4.51)),
                "玩家靠近上半阶时，预测脚印的保护余量与实际宽度不同");
        run(lip,4,6);
        for(int yaw=-180;yaw<180;yaw+=9){
            for(double side:new double[]{.12,.91}){
                Fixture corner=new Fixture(2.82,5.5);
                corner.z=side;corner.yaw=yaw;
                run(corner,4,6);
                check(corner.yaw==yaw,"不得接管玩家视角");
            }
        }
        Fixture roof=new Fixture(2.82,5.5);
        roof.boxes.add(new WalkingCollision.Box(3,7,0,4,8,1,false));
        rejectStart(roof,"脚印另一列低顶不能只核中心");
        Fixture unknown=new Fixture(2.82,5.5);
        unknown.unknown=true;
        rejectStart(unknown,"脚印涉及未加载区块不得起步");
        Fixture slabGoal=new Fixture(0.5,4);
        run(slabGoal,1,4.5);
        Fixture atSeam=new Fixture(0.98,4.5);
        run(atSeam,0,4);
        Fixture upperSlab=new Fixture(0.5,4);
        upperSlab.boxes.removeIf(box->box.minX==1);
        upperSlab.boxes.add(new WalkingCollision.Box(1,3.5,0,2,4,1,true));
        run(upperSlab,1,4);
        Fixture overhead=new Fixture(0.5,4);
        overhead.boxes.add(new WalkingCollision.Box(1,6,0,2,7,1,false));
        check(Double.isNaN(overhead.standingHeight(1,4,0)),"半砖上方缺少实体净空");
        Fixture backOfStair=new Fixture(0.5,4);
        backOfStair.boxes.removeIf(box->box.minX>=1);
        backOfStair.boxes.add(new WalkingCollision.Box(1,4,0,2,4.5,1,true));
        backOfStair.boxes.add(new WalkingCollision.Box(1,4.5,0,1.5,5,1,true));
        BoundedWalkingNavigator blocked=new BoundedWalkingNavigator(backOfStair);
        blocked.request(0,1,5,0,"stair-back");
        for(int tick=0;tick<30;tick++){blocked.tick();}
        check("BLOCKED".equals(blocked.status().get("phase"))&&backOfStair.commands==0,
                "楼梯背面一格直壁不能伪装成连续半阶");
        System.out.println("WalkingTerrainTest: 94 scenarios passed");
    }

    private static void rejectStart(Fixture terrain,String message){
        BoundedWalkingNavigator navigator=new BoundedWalkingNavigator(terrain);
        navigator.request(0,0,4,0,"unsafe-start");
        check("BLOCKED".equals(navigator.status().get("phase"))&&terrain.commands==0,message);
    }

    private static void run(Fixture terrain,int targetX,double feet) {
        BoundedWalkingNavigator navigator=new BoundedWalkingNavigator(terrain);
        navigator.request(0,targetX,(int)feet,0,"partial-terrain");
        for(int tick=0;tick<300;tick++){
            navigator.tick();
            terrain.move();
            String phase=(String)navigator.status().get("phase");
            if("ARRIVED".equals(phase)||"BLOCKED".equals(phase)){break;}
        }
        check("ARRIVED".equals(navigator.status().get("phase"))&&terrain.y==feet
                &&Math.hypot(terrain.x-targetX-0.5,terrain.z-.5)<=0.15&&terrain.jump==0&&terrain.strafe==0&&terrain.forward==0,
                "普通移动通过半砖和连续楼梯，不按跳跃键 "+navigator.status()+" x="+terrain.x+" y="+terrain.y);
    }

    private static void check(boolean pass,String reason){if(!pass){throw new AssertionError(reason);}}

    private static final class Fixture implements BoundedWalkingNavigator.Access {
        final Object player=new Object(),world=new Object();
        final List<WalkingCollision.Box> boxes=new ArrayList<>();
        int forward,strafe,jump,commands,airborneReleases,yaw;
        double x,y,z=.5,velocity,velocityZ,landingFeet=Double.NaN;
        boolean simulateFall,unknown;

        Fixture(double x,double y) {
            this.x=x;this.y=y;
            boxes.add(new WalkingCollision.Box(0,3,0,1,4,1,true));
            boxes.add(new WalkingCollision.Box(1,4,0,2,4.5,1,true));
            boxes.add(new WalkingCollision.Box(2,4,0,3,4.5,1,true));
            boxes.add(new WalkingCollision.Box(2.5,4.5,0,3,5,1,true));
            boxes.add(new WalkingCollision.Box(3,5,0,4,5.5,1,true));
            boxes.add(new WalkingCollision.Box(3.5,5.5,0,4,6,1,true));
            boxes.add(new WalkingCollision.Box(4,5,0,5,6,1,true));
        }

        @Override public BoundedWalkingNavigator.Context context(){
            return new BoundedWalkingNavigator.Context(player,world,0,x,y,z,true,false,yaw,0,Double.isNaN(landingFeet));
        }
        @Override public boolean safe(int x,int y,int z){return standingHeight(x,y,z)==y;}
        @Override public double standingHeight(int x,int y,int z){
            return z==0?naturalHeight(x+0.5,0.5,y,y+0.5):Double.NaN;
        }
        @Override public boolean partialAt(int x,int y,int z){return x>=1&&x<=3&&z==0;}
        @Override public double naturalHeight(double x,double z,double low,double high){
            if(unknown&&x+WalkingCollision.FOOTPRINT>3){return Double.NaN;}
            return WalkingCollision.feet(boxes,x,z,low,high);
        }
        @Override public double groundAt(double x,double z,double feet){
            if(unknown&&x+WalkingCollision.HALF_WIDTH>3){return Double.NaN;}
            return WalkingCollision.feet(boxes,x,z,feet-.01,feet+.01,WalkingCollision.HALF_WIDTH);
        }
        @Override public void movement(int forward,int side){
            this.forward=forward;strafe=side;
            if(forward!=0||side!=0){commands++;}
            else if(!Double.isNaN(landingFeet)){airborneReleases++;}
        }
        @Override public void stepMovement(int forward,int side,boolean jumped){if(jumped){jump++;}movement(forward,side);}
        void move(){
            if(!Double.isNaN(landingFeet)){y=landingFeet;landingFeet=Double.NaN;velocity=0;return;}
            double radians=Math.toRadians(yaw),norm=Math.hypot(forward,strafe);
            double acceleration=norm>1?.1/norm:.098;
            double nextVelocity=velocity*.546+(strafe*Math.cos(radians)-forward*Math.sin(radians))*acceleration;
            double nextZ=velocityZ*.546+(forward*Math.cos(radians)+strafe*Math.sin(radians))*acceleration;
            double height=WalkingCollision.feet(boxes,x+nextVelocity,z+nextZ,y-.5,y+.5,WalkingCollision.HALF_WIDTH);
            if(!Double.isFinite(height)){velocity=0;velocityZ=0;return;}
            x+=nextVelocity;z+=nextZ;
            velocity=nextVelocity;velocityZ=nextZ;
            if(simulateFall&&height<y){
                landingFeet=height;
                y=(y+height)/2;
            }else{y=height;}
        }
    }
}
