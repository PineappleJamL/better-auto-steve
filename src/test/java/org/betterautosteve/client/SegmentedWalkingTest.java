package org.betterautosteve.client;

import java.util.Collections;

/** 任务行走采用随真实坐标移动的可见窗口，远端一开始没有可读地形。 */
public final class SegmentedWalkingTest {
    private static int checks;
    private SegmentedWalkingTest() {}

    public static void main(String[] args)throws Exception {
        NativeWorld world=new NativeWorld();
        BoundedWalkingNavigator.ClientChunks chunks=new BoundedWalkingNavigator.ClientChunks(NativeWorld.class);
        check(!chunks.loaded(world,-1,32)&&world.calls==0,"不允许对服务端调用取区块接口");
        world.field_72995_K=true;
        check(!chunks.loaded(world,-1,32)&&world.calls==1,"未加载时的客户端占位区块不可通行");
        world.chunk=new NativeChunk();
        check(chunks.loaded(world,-1,32),"新加载的真实区块可重新核验");
        Terrain terrain = new Terrain();
        BoundedWalkingNavigator nav = new BoundedWalkingNavigator(terrain);
        walk(nav, terrain, 160, 0);
        walk(nav, terrain, -96, 0);
        check(terrain.detour, "两段长途穿过墙所在列时应绕行");
        Terrain diagonal = new Terrain();
        diagonal.radius = 10;
        walk(new BoundedWalkingNavigator(diagonal), diagonal, -71, 98);
        Terrain upstairs = new Terrain();
        upstairs.twoFloors = true;
        walk(new BoundedWalkingNavigator(upstairs), upstairs, 80, 0);
        check(upstairs.pulses == 1 && upstairs.floor == 12 && upstairs.vertical == 0,
                "应先在起点附近乘电梯一次，再沿上层走到远端");
        delayedBoundary();
        Terrain plates=new Terrain();
        plates.lastCell=80;plates.plates=true;
        walk(new BoundedWalkingNavigator(plates),plates,72,0);
        Terrain corner=new Terrain();
        corner.corner=true;corner.loadDelay=70;corner.lastCell=80;
        walk(new BoundedWalkingNavigator(corner),corner,72,0);
        Terrain bypass=new Terrain();
        bypass.bypass=true;
        walk(new BoundedWalkingNavigator(bypass),bypass,64,0);
        unavailable();
        Terrain blocked=new Terrain();
        blocked.blockedTarget=true;
        BoundedWalkingNavigator noGoal=new BoundedWalkingNavigator(blocked);
        request(noGoal,12,4,0);
        for(int tick=0;tick<6000&&!"BLOCKED".equals(noGoal.status().get("phase"));tick++){
            noGoal.tick();blocked.move();
        }
        check("BLOCKED".equals(noGoal.status().get("phase"))&&!blocked.moving()&&blocked.x==.5&&blocked.z==.5,
                "已加载的唯一站位不安全，不能无效远行 "+noGoal.status());
        Terrain ring=new Terrain();
        ring.ring=true;
        BoundedWalkingNavigator loop=new BoundedWalkingNavigator(ring);
        request(loop,-80,4,0);
        for(int tick=0;tick<12000&&!"BLOCKED".equals(loop.status().get("phase"));tick++){
            loop.tick();ring.move();
        }
        check("BLOCKED".equals(loop.status().get("phase"))&&!ring.moving()&&ring.x<25&&ring.z<25,
                "大于32段的封闭方环不能无限绕圈 "+loop.status());
        interrupted(false);
        interrupted(true);
        deadEnd(0);
        deadEnd(48);
        System.out.println("SegmentedWalkingTest: " + checks + " checks passed");
    }

    private static void request(BoundedWalkingNavigator nav, int x, int y, int z) {
        nav.request(0, Collections.singletonList(new int[]{x, y, z}), "task", 0.5, 0.5);
        check("SEARCHING".equals(nav.status().get("phase")), "应从当前位置开始局部寻路 " + nav.status());
    }

    private static void walk(BoundedWalkingNavigator nav, Terrain terrain, int targetX, int targetZ) {
        request(nav, targetX, terrain.twoFloors ? 12 : 4, targetZ);
        for (int tick = 0; tick < 6000; tick++) {
            nav.observeServerPosition("task", 0, tick + 1, terrain.x, terrain.floor, terrain.z);
            nav.tick();
            Object phase = nav.status().get("phase");
            if ("ARRIVED".equals(phase) || "BLOCKED".equals(phase)) { break; }
            terrain.move();
            nav.releaseElevatorPulse();
        }
        check("ARRIVED".equals(nav.status().get("phase")), "应能跨越多个已加载窗口 " + nav.status());
        check(Math.hypot(terrain.x - targetX - 0.5, terrain.z - targetZ - 0.5) <= 0.15,
                "不能把分段终点当作最终到站 " + nav.status());
        check(!terrain.moving() && Boolean.FALSE.equals(nav.status().get("ownsMovement")), "到站立即释放输入");
        for (int tick = 0; tick < 12; tick++) { terrain.move(); }
        check(Math.hypot(terrain.x - targetX - 0.5, terrain.z - targetZ - 0.5) <= 0.15, "减速后仍在目标站位内");
        check(terrain.maxProbe <= terrain.radius, "越过已加载窗口探测地形，最大探测距离 " + terrain.maxProbe);
    }

    private static void delayedBoundary() {
        Terrain terrain = new Terrain();
        terrain.loadDelay = 30;
        walk(new BoundedWalkingNavigator(terrain), terrain, 46, 0);
        check(terrain.sawUnloaded && terrain.loadDelay == 0, "接近区块边界后等待自然加载再通过");
    }

    private static void unavailable(){
        Terrain terrain=new Terrain();
        terrain.loadDelay=10000;terrain.lastCell=80;
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(terrain);
        request(nav,72,4,0);
        for(int tick=0;tick<1200&&!"BLOCKED".equals(nav.status().get("phase"));tick++){
            nav.tick();terrain.move();
        }
        check("BLOCKED".equals(nav.status().get("phase"))&&!terrain.moving()
                        &&String.valueOf(nav.status().get("reason")).contains("区块尚未加载"),
                "未加载区块不能当作无路或无限等待 "+nav.status());
    }

    private static void interrupted(boolean manual) {
        Terrain terrain = new Terrain();
        BoundedWalkingNavigator nav = new BoundedWalkingNavigator(terrain);
        request(nav, 29999900, 4, 0);
        for (int tick = 0; tick < 1200 && (terrain.x < 32 || !terrain.moving()); tick++) {
            nav.tick();
            terrain.move();
        }
        check(terrain.x >= 32 && terrain.moving(), "中断前已越过旧半径并正在行走 " + nav.status());
        if (manual) { terrain.manual = true; nav.tick(); }
        else { nav.cancel("取消自动任务"); }
        check(!terrain.moving() && Boolean.FALSE.equals(nav.status().get("ownsMovement")), "取消或接管时立刻释放按键");
        terrain.manual = false;
        nav.tick();
        check(!terrain.moving() && (manual ? "BLOCKED" : "IDLE").equals(nav.status().get("phase")),
                "取消或接管后不得继续下一段");
    }

    private static void deadEnd(int lastCell) {
        Terrain terrain = new Terrain();
        terrain.lastCell = lastCell;
        BoundedWalkingNavigator nav = new BoundedWalkingNavigator(terrain);
        request(nav, 200, 4, 0);
        for (int tick = 0; tick < 2500 && !"BLOCKED".equals(nav.status().get("phase")); tick++) {
            nav.tick();
            terrain.move();
        }
        check(lastCell == 0 || terrain.x > 24, "应走到后续分段才发现断路");
        check("BLOCKED".equals(nav.status().get("phase")) && !terrain.moving(),
                "起点或后续分段无路须有界停止 " + nav.status());
    }

    private static void check(boolean value, String message) {
        if (!value) { throw new AssertionError(message); }
        checks++;
    }

    public static class NativeChunk {
        public boolean func_76621_g(){return false;}
    }
    public static final class NativeWorld {
        public boolean field_72995_K;
        int calls;
        NativeChunk chunk=new NativeChunk(){@Override public boolean func_76621_g(){return true;}};
        public NativeChunk func_72964_e(int x,int z){
            check(x==-1&&z==2,"负方块坐标向下取整到所在区块");
            calls++;
            return chunk;
        }
    }

    private static final class Terrain implements BoundedWalkingNavigator.Access {
        final Object player = new Object(), world = new Object();
        double x = 0.5, z = 0.5, vx, vz, maxProbe;
        int forward, strafe, loadDelay, radius = 24, lastCell = -1;
        int floor = 4, vertical, pulses;
        boolean manual, detour, sawUnloaded, twoFloors,plates,corner,bypass,blockedTarget,ring;

        @Override public BoundedWalkingNavigator.Context context() {
            return new BoundedWalkingNavigator.Context(player, world, 0, x, floor, z, true, manual, 0, 12);
        }

        @Override public boolean loaded(int bx, int by, int bz) {
            if(corner&&bz<0){return false;}
            if (loadDelay > 0 && bx >= 32) {
                sawUnloaded = true;
                return false;
            }
            return Math.hypot(bx + 0.5 - x, bz + 0.5 - z) <= radius;
        }

        @Override public boolean safe(int bx, int by, int bz) {
            double range = Math.hypot(bx + 0.5 - x, bz + 0.5 - z);
            maxProbe = Math.max(maxProbe, range);
            if (!loaded(bx, by, bz)) { throw new AssertionError("尝试读未加载地形 " + bx + "," + bz); }
            return passable(bx, by, bz);
        }

        private boolean passable(int bx, int by, int bz) {
            if (twoFloors) { return bz == 0 && bx >= 0 && (by == 4 && bx < 80 || by == 12 && bx <= 80); }
            if (by != 4) { return false; }
            if(blockedTarget&&bx==12&&bz==0){return false;}
            if(ring){return bx>=0&&bx<=300&&bz>=0&&bz<=300&&(bx==0||bx==300||bz==0||bz==300);}
            if(bypass){return (bx==0||bx==64)&&bz>=0&&bz<=250||bz==250&&bx>=0&&bx<=64;}
            if (lastCell >= 0) { return bx >= 0 && bx <= lastCell && bz == 0; }
            return bx != 55 || Math.abs(bz) > 16;
        }

        @Override public boolean pressurePlate(int bx,int by,int bz){return plates&&bx>0&&by==4&&bz==0;}

        @Override public Integer elevatorColor(int bx, int by, int bz) {
            return twoFloors && bx == 2 && bz == 0 && (by == 4 || by == 12) ? 1 : null;
        }

        @Override public int elevatorRange() { return 16; }

        @Override public void elevator(int direction) {
            vertical = direction;
            if (direction != 0) { pulses++; }
        }

        @Override public void movement(int requestedForward, int requestedStrafe) {
            forward = requestedForward;
            strafe = requestedStrafe;
        }

        boolean moving() { return forward != 0 || strafe != 0; }

        void move() {
            if (vertical != 0) {
                check(twoFloors && Math.hypot(x - 2.5, z - 0.5) <= 0.15 && floor == 4 && vertical == 1,
                        "仅可在真实电梯位置使用上楼输入");
                floor = 12;
                vx = vz = 0;
            }
            // 固定朝向，只按实际按键和地面惯性更新坐标，禁止直接跳到导航目标。
            double acceleration = forward != 0 && strafe != 0 ? 0.1 / Math.sqrt(2) : 0.098;
            vx = vx * 0.546 + strafe * acceleration;
            vz = vz * 0.546 + forward * acceleration;
            x += vx;
            z += vz;
            if (x >= 30.5 && loadDelay > 0) { loadDelay--; }
            for (int dx = -1; dx <= 1; dx += 2) {
                for (int dz = -1; dz <= 1; dz += 2) {
                    int bx = (int) Math.floor(x + 0.3 * dx), bz = (int) Math.floor(z + 0.3 * dz);
                    if (!passable(bx, floor, bz) || (loadDelay > 0 && bx >= 32)) {
                        throw new AssertionError("分段路径穿墙 " + x + "," + z);
                    }
                }
            }
            if ((int) Math.floor(x) == 55) { detour = true; }
        }
    }
}
