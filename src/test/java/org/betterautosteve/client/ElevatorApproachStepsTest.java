package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration;
import java.util.Collections;

/** 用截图中一格一格升高的入口复现，只有原生按键后的观测才能推进路线。 */
public final class ElevatorApproachStepsTest {
    private ElevatorApproachStepsTest() { }

    public static void main(String[] args) throws Exception {
        int checks = 0;
        for (int yaw = -180; yaw < 180; yaw++) {
            Steps terrain = new Steps(yaw);
            BoundedWalkingNavigator nav = new BoundedWalkingNavigator(terrain);
            nav.request(0, 5, 4, 0, "steps");
            run(nav, terrain, 500);
            check("ARRIVED".equals(nav.status().get("phase")) && terrain.jumps == 4 && terrain.teleports == 1
                    && !terrain.unsafe && !terrain.input(), "逐级走上电梯平台后实际下楼，角度 " + yaw + " "
                    + nav.status() + " position=" + terrain.x + "," + terrain.y + "," + terrain.z);
            checks++;
        }
        checks += approachStationFromStep();
        checks += edgeStarts();
        checks += walkOverMachine();
        checks += walkOverConduit();
        checks += interruptedStep();
        Steps terrain = new Steps(37);
        terrain.roof = true;
        BoundedWalkingNavigator nav = new BoundedWalkingNavigator(terrain);
        nav.request(0, 5, 4, 0, "steps");
        run(nav, terrain, 50);
        check("BLOCKED".equals(nav.status().get("phase")) && terrain.jumps == 0 && terrain.teleports == 0,
                "起跳顶空受阻时拒绝整个没有替代通路的路线");
        checks++;
        terrain = new Steps(-90);
        nav = new BoundedWalkingNavigator(terrain);
        nav.request(0, 5, 4, 0, "steps");
        beginJump(nav, terrain);
        check(terrain.input(), "原生跳跃和方向绑定均已按下");
        nav.cancel("Esc");
        check(!terrain.input() && "IDLE".equals(nav.status().get("phase")), "Esc 释放台阶借用的绑定");
        checks+=2;
        terrain = new Steps(-90);
        terrain.x = 3.5;
        terrain.y = 7;
        nav = new BoundedWalkingNavigator(terrain);
        nav.request(0, 0, 4, 0, "steps");
        run(nav, terrain, 350);
        check("ARRIVED".equals(nav.status().get("phase")) && terrain.jumps == 0 && !terrain.unsafe,
                "下一级台阶自然走落并确认落地：" + nav.status() + " position=" + terrain.x + "," + terrain.y + "," + terrain.z + " unsafe=" + terrain.unsafe);
        checks++;
        System.out.println("ElevatorApproachStepsTest: " + checks + " checks passed");
    }

    private static int edgeStarts(){
        int checks=0;
        for(int yaw=-180;yaw<180;yaw+=7){
            for(double startX:new double[]{2.74,2.96,3.04,3.22}){
                Steps terrain=new Steps(yaw);
                terrain.x=startX;terrain.y=7;
                BoundedWalkingNavigator nav=new BoundedWalkingNavigator(terrain);
                nav.request(0,0,4,0,"steps");
                run(nav,terrain,300);
                check("ARRIVED".equals(nav.status().get("phase"))&&terrain.jumps==0&&!terrain.unsafe&&!terrain.input(),
                        "脚印跨过整格台阶边缘时先回到上层支撑，再逐级下行 "+yaw+" "+startX+" "+nav.status());
                checks++;
            }
        }
        return checks;
    }

    private static int walkOverConduit() {
        int checks=0;
        for(int yaw=-180;yaw<180;yaw+=5){
            Steps terrain=new Steps(yaw);
            terrain.machineLane=true;
            // 模拟中心细管及横向连接。以碰撞盒与玩家脚印的交集决定何时落上、离开管面。
            terrain.pipe=new WalkingCollision.Box(2.41,4.41,0,2.590000033378601,4.590000033378601,1,true);
            BoundedWalkingNavigator nav=new BoundedWalkingNavigator(terrain);
            nav.request(0,5,4,0,"steps");
            run(nav,terrain,350);
            check("ARRIVED".equals(nav.status().get("phase"))&&terrain.jumps==1&&!terrain.unsafe&&!terrain.input(),
                    "跳上细管、走落再到站，角度 "+yaw+" "+nav.status()+" 位置 "+terrain.x+","+terrain.y+","+terrain.z);
            checks++;
        }
        return checks;
    }

    private static int walkOverMachine() {
        Steps terrain=new Steps(-90);
        terrain.machineLane=true;
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(terrain);
        nav.request(0,5,4,0,"steps");
        run(nav,terrain,350);
        check("ARRIVED".equals(nav.status().get("phase"))&&terrain.jumps==1&&terrain.teleports==0&&!terrain.input(),
                "一格高的机器顶部经真实跳步和落地通过："+nav.status());
        return 1;
    }

    private static int approachStationFromStep() throws Exception {
        // 存档 z=-451 一列：从 y=7 的末级台阶上白色电梯，再下到 y=4 的轧机房。
        Steps terrain = new Steps(37);
        terrain.x = 3.5;
        terrain.y = 7;
        TaskConfiguration.Endpoint machine = TaskConfiguration.Endpoint.block(
                "stairs", 0, 7, 4, 0, "gt-virtual-circuit", 1, 0, -1);
        int[] point = CommonWorkspace.select(Collections.singletonList(machine), 0,
                terrain.x, terrain.y, terrain.z, terrain::safe);
        check(point[0] == 4 && point[1] == 4 && point[2] == 0, "实际选点应在轧机层");
        BoundedWalkingNavigator nav = new BoundedWalkingNavigator(terrain);
        nav.request(0, point[0], point[1], point[2], "steps");
        run(nav, terrain, 350);
        check("ARRIVED".equals(nav.status().get("phase")) && terrain.jumps == 1 && terrain.teleports == 1
                && CommonWorkspace.withinReach(Collections.singletonList(machine), 0, terrain.x, terrain.y, terrain.z),
                "通过常规站点选点和寻路入口到达机器：" + nav.status());
        return 2;
    }

    private static int interruptedStep() {
        for (int interruption = 0; interruption < 3; interruption++) {
            Steps terrain = new Steps(-90);
            BoundedWalkingNavigator nav = new BoundedWalkingNavigator(terrain);
            nav.request(0, 5, 4, 0, "steps");
            beginJump(nav, terrain);
            if (interruption==0) { terrain.usable=false; }
            if (interruption==1) { terrain.world=new Object(); }
            if (interruption==2) { terrain.roof=true; }
            nav.tick();
            check("BLOCKED".equals(nav.status().get("phase")) && !terrain.input(),
                    "台阶途中失焦、换世界或净空变化，停止并释放输入");
        }
        Steps terrain = new Steps(-90);
        BoundedWalkingNavigator nav = new BoundedWalkingNavigator(terrain);
        nav.request(0, 5, 4, 0, "steps");
        beginJump(nav, terrain);
        terrain.failRelease=true;
        nav.releaseElevatorPulse();
        check("BLOCKED".equals(nav.status().get("phase")) && terrain.jump, "释放异常保持导航阻断和释放责任");
        nav.releaseElevatorPulse();
        check("BLOCKED".equals(nav.status().get("phase")) && !terrain.input() && terrain.jumpPresses==1,
                "重试只释放按键，不重复触发跳跃");
        return 5;
    }

    private static void beginJump(BoundedWalkingNavigator nav, Steps terrain) {
        for (int i=0;i<60&&!terrain.jump;i++) { nav.tick(); }
        check(terrain.jump, "回归达到真实按键等待阶段：" + nav.status());
    }

    private static void run(BoundedWalkingNavigator nav, Steps terrain, int ticks) {
        for (int i = 0; i < ticks; i++) {
            nav.observeServerPosition("steps", 0, i, terrain.x, terrain.y, terrain.z);
            nav.tick();
            terrain.tick();
            nav.releaseElevatorPulse();
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
    }

    private static final class Steps implements BoundedWalkingNavigator.Access {
        final Object player = new Object();
        Object world = new Object();
        final int yaw;
        double x = 0.5, y = 4, z = 0.5;
        double vx, vy, vz;
        int forward, strafe, jumps, teleports, jumpPresses;
        boolean grounded = true;
        boolean jump, sneak, unsafe, roof, failRelease;
        boolean usable = true;
        boolean machineLane;
        WalkingCollision.Box pipe;

        Steps(int yaw) { this.yaw = yaw; }

        @Override public BoundedWalkingNavigator.Context context() {
            return new BoundedWalkingNavigator.Context(player, world, 0, x, y, z, usable, false, yaw, 0, grounded);
        }

        @Override public boolean safe(int x, int y, int z) {
            if(pipe!=null&&x==2){return false;}
            if(machineLane){return z==0&&x>=0&&x<=5&&y==(x==2?5:4);}
            return z == 0 && (x >= 0 && x <= 4 && y == 4 + x || x >= 4 && x <= 5 && y == 4);
        }

        @Override public double standingHeight(int x,int y,int z){
            if(partialAt(x,y,z)){return naturalHeight(x+.5,z+.5,y,Math.nextDown(y+1.0));}
            return safe(x,y,z)?y:Double.NaN;
        }
        @Override public boolean partialAt(int x,int y,int z){return pipe!=null&&x==2&&y==4&&z==0;}

        @Override public double naturalHeight(double px,double pz,double low,double high){
            double feet=footing(px);
            return pz>=0.3&&pz<=0.7&&feet>=low&&feet<=high?feet:Double.NaN;
        }

        @Override public void movement(int forward, int strafe) {
            if (failRelease && forward==0 && strafe==0) {
                failRelease=false;
                throw new IllegalStateException("导航释放测试故障");
            }
            this.forward = forward;
            this.strafe = strafe;
            jump = false;
            sneak = false;
        }

        @Override public void stepMovement(int forward, int strafe, boolean jump) {
            movement(forward, strafe);
            this.jump = jump;
            if (jump) { jumpPresses++; }
        }

        @Override public boolean stepClear(int x,double y,int z,int nextX,double nextY,int nextZ) {
            return !roof || x != 0 || nextY <= y;
        }

        @Override public void elevator(int direction) {
            jump = direction > 0;
            sneak = direction < 0;
        }

        @Override public Integer elevatorColor(int x, int y, int z) {
            if(machineLane){return null;}
            return x == 4 && z == 0 && (y == 4 || y == 8) ? 0 : null;
        }

        @Override public int elevatorRange() { return 20; }
        boolean input() { return forward != 0 || strafe != 0 || jump || sneak; }

        void tick() {
            if (sneak && grounded && y == 8 && (int)x == 4) {
                teleports++;
                y = 4;
                vx = vy = vz = 0;
                return;
            }
            if (jump && grounded) {
                jumps++;
                vy = 0.42;
            }
            double yawRadians = Math.toRadians(yaw);
            double norm = Math.hypot(forward, strafe);
            double acceleration = (grounded ? 0.1 : 0.02) * (norm > 1 ? 1 : 0.98);
            if (norm > 0) {
                vx += acceleration * (strafe * Math.cos(yawRadians) - forward * Math.sin(yawRadians)) / norm;
                vz += acceleration * (forward * Math.cos(yawRadians) + strafe * Math.sin(yawRadians)) / norm;
            }
            double nextY = y + vy;
            double nextX = x + vx;
            if (footing(nextX) > Math.max(y,nextY) + 1e-8) {
                int boundary = vx >= 0 ? (int)Math.floor(x+0.3) + 1 : (int)Math.floor(x-0.3);
                nextX = vx >= 0 ? Math.min(nextX, boundary-0.3) : Math.max(nextX, boundary+0.3);
                vx = 0;
            }
            double ground = footing(nextX);
            boolean wasGrounded = grounded;
            grounded = nextY <= ground && vy <= 0 && y >= ground - 1e-8;
            if (grounded) { vy = 0; }
            x = nextX;
            z += vz;
            y = grounded ? ground : nextY;
            if (z < 0.3 - 1e-8 || z > 0.7 + 1e-8 || y < 3.9 || Math.abs(y-ground) > 1.3) {
                unsafe = true;
            }
            double drag = wasGrounded ? 0.546 : 0.91;
            vx *= drag;
            vz *= drag;
            vy = (vy - 0.08) * 0.98;
        }

        private double footing(double px) {
            if(pipe!=null&&px>=0&&px<6){
                return pipe.overlapsFootprint(px,z,WalkingCollision.HALF_WIDTH)?pipe.maxY:4;
            }
            double height = 0;
            for (int column = 0; column <= 5; column++) {
                if (px + 0.3 <= column + 1e-8 || px - 0.3 >= column+1 - 1e-8) {continue;}
                double floor = column <= 4 ? 4 + column : 4;
                if(machineLane){floor=column==2?5:4;}
                if (y < 5 && column == 4) { floor = 4; }
                if (y < 5 && column == 5) { floor = 4; }
                height = Math.max(height, floor);
            }
            return height;
        }
    }
}
