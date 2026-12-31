package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class BoundedWalkingNavigatorTest {
    private static int checks;
    private BoundedWalkingNavigatorTest() {}
    public static void main(String[] args) throws Exception {
        taskDisplacement();
        justOutsideReach();
        serverRejectedStanceRequiresAlternateGoal();
        flatSearchCost();
        check(BoundedWalkingNavigator.isKnownWalkingSurface("minecraft:iron_block")
                &&BoundedWalkingNavigator.isKnownWalkingSurface("minecraft:quartz_block"),"普通铁块和石英块可作为机房地面");
        concreteCircuitApproach();
        reachableWorkspaceAlternative();
        obstructedBlockApproach();
        adjacentStations();
        walkingDirectionFailureReroutesOnce();
        crossingTaskWorkspaceUsesCurrentPosition();
        doorExitUsesLocalWindow();
        check(BoundedWalkingNavigator.fullFloorBounds(-1,63,18,-1,63,18,0,64,19),
                "非不透明装饰块仍可提供完整方块碰撞");
        check(!BoundedWalkingNavigator.fullFloorBounds(-1,63,18,-1,63,18,0,63.5,19)
                &&!BoundedWalkingNavigator.fullFloorBounds(-1,63,18,-1,63,18,0,64.5,19),
                "半砖和超出方块高度的碰撞不能按整格地板处理");
        Fake fixedView = new Fake(); fixedView.yaw=37;fixedView.pitch=12;
        BoundedWalkingNavigator fixedNavigation = new BoundedWalkingNavigator(fixedView);
        fixedNavigation.request(0,4,4,0,"view");run(fixedNavigation,fixedView,150);
        check("ARRIVED".equals(fixedNavigation.status().get("phase")) && fixedView.viewWrites==0
                && fixedView.yaw==37 && fixedView.pitch==12,"实际移动到站不得写入玩家yaw或pitch");
        for(float yaw:new float[]{-179,-135,-91,-45,-22.5f,-7,0,7,22.5f,37,45,67.5f,89,91,135,179}){
            Fake corridor=new Fake();corridor.yaw=yaw;corridor.pitch=-19;
            for(int x=0;x<=6;x++){corridor.allowed.add(x+":0");}
            for(int z=0;z<=5;z++){corridor.allowed.add("6:"+z);}
            for(int x=1;x<=6;x++){corridor.allowed.add(x+":5");}
            for(int z=5;z<=9;z++){corridor.allowed.add("1:"+z);}
            BoundedWalkingNavigator turns=new BoundedWalkingNavigator(corridor);turns.request(0,1,4,9,"fixed-view-turns");run(turns,corridor,800);
            check("ARRIVED".equals(turns.status().get("phase")),"固定朝向多拐角窄通道到达，yaw="+yaw+" "+turns.status()+" pos="+corridor.x+","+corridor.z);
            check(corridor.yaw==yaw && corridor.pitch==-19 && corridor.viewWrites==0,"窄通道不写视角");
            check(!corridor.unsafeMove && !corridor.forward,"真实0.6宽脚印不越墙且到达释放全部移动输入");
            for(int settling=0;settling<12;settling++){corridor.move();}
            check(Math.hypot(corridor.x-1.5,corridor.z-9.5)<=0.15 && !corridor.unsafeMove,"释放后的自然惯性仍停在到达误差内");
            check(corridor.maximumMovementProbes<=6,"每个行走tick至多6次地形检查，脚印候选共享当tick缓存");
            int ticks=(Integer)turns.status().get("ticks"),changes=(Integer)turns.status().get("inputChanges");
            check(changes<ticks*0.7,"方向滞回避免每tick左右振荡，yaw="+yaw+" changes="+changes+" ticks="+ticks);
        }
        String failedYaw="";double worstInputChangeRatio=0;
        for(int yaw=-180;yaw<180;yaw++){
            Fake lane=new Fake();lane.yaw=yaw;lane.pitch=21;
            for(int x=0;x<=12;x++){lane.allowed.add(x+":0");}
            BoundedWalkingNavigator straight=new BoundedWalkingNavigator(lane);straight.request(0,12,4,0,"yaw-sweep");run(straight,lane,400);
            for(int settling=0;settling<12;settling++){lane.move();}
            worstInputChangeRatio=Math.max(worstInputChangeRatio,((Integer)straight.status().get("inputChanges")).doubleValue()/((Integer)straight.status().get("ticks")));
            if(!"ARRIVED".equals(straight.status().get("phase")) || lane.unsafeMove || lane.yaw!=yaw || lane.pitch!=21
                    || Math.hypot(lane.x-12.5,lane.z-0.5)>0.15){failedYaw=yaw+" "+straight.status();break;}
        }
        check(failedYaw.isEmpty(),"360个整数视角的窄直通道与停稳误差扫描："+failedYaw);
        check(worstInputChangeRatio<0.7,"360视角移动组合切换均非逐tick振荡，最大比例="+worstInputChangeRatio);
        Fake diagnostic = new Fake(); diagnostic.contextFailure = new java.lang.reflect.InvocationTargetException(new UnsupportedOperationException());
        BoundedWalkingNavigator failed = new BoundedWalkingNavigator(diagnostic); failed.request(0, 4, 4, 0, "diagnostic");
        String originalReason = String.valueOf(failed.status().get("reason"));
        check(originalReason.contains("InvocationTargetException") && originalReason.contains("UnsupportedOperationException"), "无message反射异常保留包装类及真实cause");
        failed.cancel("Host已停止移动");
        check("BLOCKED".equals(failed.status().get("phase")) && originalReason.equals(failed.status().get("reason")), "终态取消只释放不覆盖原失败诊断");
        Throwable deep = new Exception("hidden-root");
        for (int i = 0; i < 10; i++) { deep = new java.lang.reflect.InvocationTargetException(deep); }
        check(!BoundedWalkingNavigator.diagnostic(deep).contains("hidden-root"), "cause诊断最多追溯八层");
        StringBuilder large = new StringBuilder(); for (int i = 0; i < 4096; i++) { large.append('x'); }
        check(BoundedWalkingNavigator.diagnostic(new Exception(large.toString())).length() == 2048, "诊断文本总长不得超过2048字符");
        Fake fake = new Fake(); BoundedWalkingNavigator nav = new BoundedWalkingNavigator(fake);
        nav.request(0, 4, 4, 0, "episode");
        check("SEARCHING".equals(nav.status().get("phase")) && !fake.forward, "请求不冒称已经到达或输入");
        run(nav, fake, 150);
        check("ARRIVED".equals(nav.status().get("phase")) && !fake.forward, "真实位置到站才释放并到达");
        check(fake.x > 4.3 && fake.x < 4.7, "不能距离目标三格就提前到达");
        Map<String, Object> arrived = nav.status();
        check("episode".equals(arrived.get("episode")) && Integer.valueOf(4).equals(arrived.get("x")), "结果带原请求目标和代次");
        fake = new Fake(); fake.blocked.add("2:0"); fake.blocked.add("2:1"); fake.blocked.add("2:-1");
        nav = new BoundedWalkingNavigator(fake); nav.request(0, 5, 4, 0, "detour"); run(nav, fake, 250);
        check("ARRIVED".equals(nav.status().get("phase")) && fake.furthestZ >= 1.8 && !fake.unsafeMove, "完整实体障碍必须沿安全格绕行");
        fake = new Fake(); nav = new BoundedWalkingNavigator(fake); nav.request(0, 25, 4, 0, "far");
        check("BLOCKED".equals(nav.status().get("phase")) && fake.probes == 0, "超工作区不扫描世界");
        nav.request(0, 4, 5, 0, "height");run(nav,fake,60);check("BLOCKED".equals(nav.status().get("phase")), "没有可验证电梯时禁止猜测跳跃或上下楼");
        nav.request(1, 4, 4, 0, "dimension"); check("BLOCKED".equals(nav.status().get("phase")), "跨维度不输入");
        nav.request(0, 4, 4, 0, null); check("BLOCKED".equals(nav.status().get("phase")), "没有代次不输入");
        fake = new Fake(); nav = walking(fake); fake.manual = true; nav.tick();
        check("BLOCKED".equals(nav.status().get("phase")) && !fake.forward, "真实物理按键接管立刻释放自动所有权");
        check(!nav.routeExhausted(),"玩家接管不能改为跳过仓位继续任务");
        fake = new Fake(); nav=walking(fake);fake.yaw+=4;nav.tick();
        check("BLOCKED".equals(nav.status().get("phase")) && !fake.forward,"手动改变yaw即接管，助手不追回原视角");
        fake = new Fake(); nav=walking(fake);fake.pitch+=4;nav.tick();
        check("BLOCKED".equals(nav.status().get("phase")) && !fake.forward,"手动改变pitch同样停止而不改回视角");
        fake = new Fake(); nav = walking(fake); fake.usable = false; nav.tick();
        check("BLOCKED".equals(nav.status().get("phase")) && !fake.forward, "GUI失焦或暂停停止输入");
        fake = new Fake(); nav = walking(fake); fake.world = new Object(); nav.tick();
        check("BLOCKED".equals(nav.status().get("phase")) && !fake.forward, "世界对象改变释放输入");
        fake = new Fake(); nav = walking(fake); fake.player = new Object(); nav.tick();
        check("BLOCKED".equals(nav.status().get("phase")) && !fake.forward, "真实玩家对象改变释放输入");
        fake = new Fake(); nav = walking(fake); fake.blocked.add("1:0"); nav.tick();
        check("BLOCKED".equals(nav.status().get("phase")) && !fake.forward, "已搜索通路变化拒绝继续");
        fake = new Fake(); nav = walking(fake); for (int i = 0; i < 45; i++) { nav.tick(); }
        check("BLOCKED".equals(nav.status().get("phase")) && !fake.forward, "卡住有限等待不无限按键");
        fake = new Fake(); nav = walking(fake); nav.cancel("暂停");
        check("IDLE".equals(nav.status().get("phase")) && !fake.forward, "显式暂停释放输入");
        for (int failures = 1; failures <= 2; failures++) {
            fake = new Fake(); nav = walking(fake); fake.releaseFailures = failures;
            int presses = fake.presses; nav.cancel("暂停时释放瞬时失败");
            check("BLOCKED".equals(nav.status().get("phase")) && Boolean.TRUE.equals(nav.status().get("ownsForward")), "释放失败保留所有权与阻断状态");
            for (int i = 0; i < failures; i++) { nav.tick(); }
            check(!fake.forward && Boolean.FALSE.equals(nav.status().get("ownsForward")), "非活动tick继续有限释放直到成功");
            check(fake.presses == presses, "释放重试绝不重新发送前进输入");
        }
        fake = new Fake(); nav = walking(fake); fake.releaseFailures = 2;
        int beforeReplacement = fake.presses; nav.cancel("释放失败"); nav.request(0, 6, 4, 0, "replacement");
        check("BLOCKED".equals(nav.status().get("phase")) && "walking".equals(nav.status().get("episode")), "旧输入未释放不得替换请求或进入搜索");
        nav.tick(); check(!fake.forward && fake.presses == beforeReplacement, "拒绝替换后只重试释放不按下");
        fake = new Fake(); nav = walking(fake); nearArrival(nav,fake);fake.blankReleaseFailure = true; fake.releaseFailures = 1;
        run(nav,fake,30);
        check("BLOCKED".equals(nav.status().get("phase")) && Boolean.TRUE.equals(nav.status().get("ownsForward")), "到达时无message释放异常不能伪报ARRIVED");
        check(fake.maximumReleaseCalls==1,"减速或到达释放失败时，同一导航tick不能再次调用释放");
        check(String.valueOf(nav.status().get("reason")).contains("Exception"), "无message释放失败保留异常类名诊断");
        nav.tick(); check(!fake.forward && Boolean.FALSE.equals(nav.status().get("ownsForward")), "无message到达失败后继续释放而非继续移动");
        fake = new Fake(); nav = walking(fake); fake.blankReleaseFailure = true; fake.releaseFailures = 2;
        int beforeBlank = fake.presses; nav.cancel("取消时无message异常");
        check("BLOCKED".equals(nav.status().get("phase")), "取消时无message释放异常仍阻断");
        nav.request(0, 6, 4, 0, "blank-replacement");
        check("BLOCKED".equals(nav.status().get("phase")) && "walking".equals(nav.status().get("episode")), "无message失败也禁止新请求覆盖");
        nav.tick(); check(!fake.forward && fake.presses == beforeBlank, "无message取消或替换失败只重试释放");
        fake = new Fake(); fake.closed = true; nav = new BoundedWalkingNavigator(fake); nav.request(0, 4, 4, 0, "closed"); run(nav, fake, 30);
        check("BLOCKED".equals(nav.status().get("phase")) && !fake.forward, "封闭工作区拒绝且不输入");
        check(nav.routeExhausted(),"普通封路可跳过只读复查仓位");
        fake = new Fake(); nav = new BoundedWalkingNavigator(fake); nav.request(0, 24, 4, 0, "budget");
        int before = fake.probes; nav.tick();
        check(fake.probes - before <= 512, "单tick展开不超过128个节点");
        check(((Integer)nav.status().get("expanded")) <= 4096, "搜索总节点有界");
        bindingOwnership();
        sprintProtection();
        speedProtection();
        final BoundedWalkingNavigator threaded = nav; final boolean[] denied = {false};
        Thread thread = new Thread(new Runnable() { @Override public void run() { try { threaded.tick(); } catch (IllegalStateException expected) { denied[0] = true; } } });
        thread.start(); thread.join(); check(denied[0], "禁止跨服务端线程接触导航对象");
        System.out.println("BoundedWalkingNavigatorTest: " + checks + " checks passed");
    }

    private static BoundedWalkingNavigator taskWalk(Fake ground){
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(ground);
        nav.request(0,Collections.singletonList(new int[]{5,4,0}),"displaced",.5,.5);
        for(int tick=0;tick<50&&!ground.forward&&!"BLOCKED".equals(nav.status().get("phase"));tick++){nav.tick();}
        return nav;
    }
    private static void taskDisplacement(){
        Fake ground=new Fake();
        ground.grounded=false;
        BoundedWalkingNavigator nav=taskWalk(ground);
        check(Boolean.TRUE.equals(nav.status().get("movementRetry"))&&!ground.forward,"起点离地应等落地后重寻路 "+nav.status());
        ground.grounded=true;
        nav.request(0,Collections.singletonList(new int[]{5,4,0}),"retry",.5,.5);
        run(nav,ground,150);
        check("ARRIVED".equals(nav.status().get("phase"))&&Boolean.FALSE.equals(nav.status().get("movementRetry")),
                "从最新位置重试成功不能带旧位移标记");
        ground=new Fake();nav=taskWalk(ground);
        for(int tick=0;tick<55;tick++){ground.x-=.0001;nav.tick();}
        check("BLOCKED".equals(nav.status().get("phase"))&&Boolean.TRUE.equals(nav.status().get("movementRetry"))
                &&!ground.forward&&Boolean.FALSE.equals(nav.status().get("ownsMovement")),"持续微小推离应有界松键并允许退避重试 "+nav.status());
        ground=new Fake();nav=taskWalk(ground);
        for(int tick=0;tick<55;tick++){if(tick%4==1){ground.z+=.001;}nav.tick();}
        check(Boolean.TRUE.equals(nav.status().get("movementRetry"))&&!ground.forward,"间歇推离不能只按超时的最后一帧判定");
        ground=new Fake();nav=taskWalk(ground);
        ground.x=-4.5;nav.tick();
        check(Boolean.TRUE.equals(nav.status().get("movementRetry"))&&!ground.forward,"击退偏离通路不能继续按旧路线前进");
        ground=new Fake();nav=taskWalk(ground);
        ground.grounded=false;nav.tick();
        check(Boolean.TRUE.equals(nav.status().get("movementRetry"))&&!ground.forward,"走路时离地应释放输入等重新落地");
        ground=new Fake();nav=taskWalk(ground);
        ground.grounded=false;ground.releaseFailures=1;nav.tick();
        check(Boolean.FALSE.equals(nav.status().get("movementRetry"))&&ground.forward,"释放失败不得以位移为由重试");
        nav.tick();
        check(!ground.forward&&Boolean.FALSE.equals(nav.status().get("movementRetry")),"下一刻只释放输入，保留释放故障");
        ground=new Fake();nav=taskWalk(ground);
        ground.manual=true;ground.grounded=false;nav.tick();
        check(Boolean.FALSE.equals(nav.status().get("movementRetry"))&&!ground.forward,"手动接管优先于位移等待");
        ground=new Fake();nav=taskWalk(ground);
        for(int tick=0;tick<55;tick++){nav.tick();}
        check("BLOCKED".equals(nav.status().get("phase"))&&Boolean.FALSE.equals(nav.status().get("movementRetry"))
                &&!ground.forward,"静态卡死仍需报错");
        check(StorageUnavailable.walking(new IllegalStateException("真实步行停止："+nav.status().get("reason")+"；站点=5")),
                "保留原仓储备选路径对静态卡死的识别");
        for(boolean moving:new boolean[]{false,true}){
            ground=new Fake();ground.sequence=5;ground.blocked.add("0:0");nav=taskWalk(ground);
            check("SEARCHING".equals(nav.status().get("phase"))&&ground.presses==0,"起步同一原生刻不能当成静止证据");
            ground.sequence++;if(moving){ground.x+=.01;}nav.tick();
            check("BLOCKED".equals(nav.status().get("phase"))&&Boolean.valueOf(moving).equals(nav.status().get("movementRetry"))
                    &&ground.presses==0,"不安全落脚点只在确有位移时重试");
        }
        for(boolean moving:new boolean[]{false,true}){
            ground=new Fake();ground.closed=true;ground.floor="minecraft:iron_block";nav=new BoundedWalkingNavigator(ground);
            nav.request(0,Collections.singletonList(new int[]{5,4,0}),"enclosed",.5,.5);
            for(int tick=0;tick<5;tick++){if(moving){ground.z+=.0001;}nav.tick();}
            check("BLOCKED".equals(nav.status().get("phase"))&&Boolean.valueOf(moving).equals(nav.status().get("movementRetry"))
                    &&!ground.forward,"封闭地形只在实际位移时重试 "+nav.status());
        }
        ground=new Fake();ground.floor="minecraft:iron_block";
        ground.world=new WalkingReachFixture(8,4,0);
        List<TaskConfiguration.Endpoint> targets=Collections.singletonList(
                TaskConfiguration.Endpoint.inventory("workspace",0,8,4,0,27,0,-1));
        nav=new BoundedWalkingNavigator(ground);
        nav.requestForBlocks(0,Collections.singletonList(new int[]{5,4,0}),"drift",targets,4.5,1.62,.5,.5);
        for(int tick=0;tick<50&&!ground.forward;tick++){nav.tick();}
        ground.x=5.4;nav.tick();
        check("ARRIVED".equals(nav.status().get("phase"))&&!ground.forward,"持续位移中已能触及站点时不强求刹停 "+nav.status());
        for(boolean occluded:new boolean[]{false,true}){
            ground=new Fake();ground.floor="minecraft:iron_block";ground.x=4.5;
            WalkingReachFixture world=new WalkingReachFixture(8,4,0);ground.world=world;
            world.blocked=occluded;
            nav=new BoundedWalkingNavigator(ground);
            nav.requestForBlocks(0,Collections.singletonList(new int[]{5,4,0}),"pushed",targets,4.5,1.62,4.5,.5);
            check("ARRIVED".equals(nav.status().get("phase"))&&ground.presses==0,
                    "自动任务起点已入距时无需寻找视线或走到预选格 "+nav.status());
        }
        ground=new Fake();ground.floor="minecraft:iron_block";ground.x=3.5;
        WalkingReachFixture wall=new WalkingReachFixture(8,4,0);wall.blocked=true;ground.world=wall;
        nav=new BoundedWalkingNavigator(ground);
        nav.requestForBlocks(0,Collections.singletonList(new int[]{4,4,0}),"wall",targets,4.5,1.62,ground.x,ground.z);
        for(int tick=0;tick<50&&!ground.forward;tick++){nav.tick();}
        check(ground.forward,"隔墙且眼高造成距离稍超限，仍要正常接近 "+nav.status());
        ground.x=3.55;nav.tick();
        check("ARRIVED".equals(nav.status().get("phase"))&&!ground.forward&&ground.releaseCalls==1,
                "隔墙真实入距的首刻释放移动，不要求走到格心 "+nav.status());
        ground=new Fake();ground.floor="minecraft:iron_block";ground.x=4.4;ground.world=wall;
        ground.allowed.add("4:0");ground.allowed.add("5:0");
        nav=new BoundedWalkingNavigator(ground);
        nav.requestForBlocks(0,java.util.Arrays.asList(new int[]{4,4,0},new int[]{5,4,0}),"cover",targets,
                4.5,1.62,ground.x,ground.z,false,1<<5);
        for(int tick=0;tick<50&&!ground.forward;tick++){nav.tick();}
        check(ground.forward,"近面被封，允许开窗的远面尚未入距，继续靠近 "+nav.status());
        ground.x=4.6;nav.tick();
        check("ARRIVED".equals(nav.status().get("phase"))&&!ground.forward,"允许开窗的远面入距后停止 "+nav.status());
        for(boolean grounded:new boolean[]{false,true}){
            ground=new Fake();ground.floor="minecraft:iron_block";ground.x=4.5;ground.world=wall;
            ground.grounded=grounded;
            if(grounded){ground.blocked.add("4:0");}
            nav=new BoundedWalkingNavigator(ground);
            nav.requestForBlocks(0,Collections.singletonList(new int[]{5,4,0}),"unsafe",targets,4.5,1.62,ground.x,ground.z);
            nav.tick();
            check("BLOCKED".equals(nav.status().get("phase"))&&!ground.forward,
                    "入距也不能在空中或不安全的落脚点报告到站 "+nav.status());
        }
    }
    private static void justOutsideReach(){
        Fake ground=new Fake();ground.floor="minecraft:iron_block";ground.x=3.49;ground.allowed.add("3:0");
        WalkingReachFixture wall=new WalkingReachFixture(8,5,0);wall.blocked=true;ground.world=wall;
        List<TaskConfiguration.Endpoint> targets=Collections.singletonList(
                TaskConfiguration.Endpoint.inventory("workspace",0,8,5,0,27,0,-1));
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(ground);
        nav.requestForBlocks(0,Collections.singletonList(new int[]{3,4,0}),"edge",targets,4.5,1.62,ground.x,ground.z);
        run(nav,ground,100);
        check("ARRIVED".equals(nav.status().get("phase"))&&ground.x>=3.5&&ground.presses==1&&!ground.forward
                &&!ground.unsafeMove,"距离仅差 0.01 格时仍向安全格心迈步，不放弃唯一站位 "+nav.status());
    }
    private static void serverRejectedStanceRequiresAlternateGoal(){
        Fake ground=new Fake();
        ground.floor="minecraft:iron_block";ground.x=4.5;ground.world=new WalkingReachFixture(8,4,0);
        List<TaskConfiguration.Endpoint> targets=Collections.singletonList(
                TaskConfiguration.Endpoint.inventory("workspace",0,8,4,0,27,0,-1));
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(ground);
        nav.requestForBlocks(0,Collections.singletonList(new int[]{5,4,0}),"alternate-after-server-rejection",
                targets,4.5,1.62,4.5,.5,true);
        for(int tick=0;tick<50&&!ground.forward;tick++){nav.tick();}
        for(int tick=0;tick<6;tick++){ground.x-=.002;nav.tick();}
        check("WALKING".equals(nav.status().get("phase")),"换位请求不能在旧格因客户端可见再次报告到达");
        run(nav,ground,150);
        check("ARRIVED".equals(nav.status().get("phase"))&&!ground.forward&&ground.x>=5&&ground.viewWrites==0,
                "走到替代站位才报告到达并释放输入，视角保持");
    }
    private static void flatSearchCost(){
        Fake terrain=new Fake();terrain.floor="minecraft:iron_block";
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(terrain);
        nav.request(0,20,4,0,"flat-search");
        for(int i=0;i<100&&"SEARCHING".equals(nav.status().get("phase"));i++){nav.tick();}
        System.out.println("flat 20 blocks search: probes="+terrain.probes+" visited="+nav.status().get("expanded"));
        check("WALKING".equals(nav.status().get("phase"))&&terrain.probes<400,
                "平地单站无需向所有方向等距扩散 "+nav.status());
    }
    private static void adjacentStations(){
        for(boolean edgeOnly:new boolean[]{false,true}){
            Fake ground=new Fake();
            ground.floor="minecraft:iron_block";
            WalkingReachFixture world=new WalkingReachFixture(8,4,0);
            world.isRemote=true;
            ground.world=world;
            for(int i=0;i<=(edgeOnly?4:5);i++){ground.allowed.add(i+":0");}
            List<TaskConfiguration.Endpoint> targets=Collections.singletonList(
                    TaskConfiguration.Endpoint.inventory("workspace",0,8,4,0,27,0,-1));
            List<int[]> goals=CommonWorkspace.candidates(targets,0,ground.x,4,ground.z,4.5,1.62,false);
            BoundedWalkingNavigator navigator=new BoundedWalkingNavigator(ground);
            navigator.requestForBlocks(0,goals,"aisle",targets,4.5,1.62,ground.x,ground.z);
            run(navigator,ground,200);
            check("ARRIVED".equals(navigator.status().get("phase"))&&ground.x>=3.54&&ground.x<4
                    &&!ground.forward,"真实入距即停，不为相邻操作余量额外行走 "+navigator.status());
        }
    }
    private static void obstructedBlockApproach(){
        Fake ground=new Fake();
        ground.floor="minecraft:iron_block";
        WalkingReachFixture world=new WalkingReachFixture(5,4,0);
        world.isRemote=true;world.visibleFrom=2.0;
        ground.world=world;
        List<TaskConfiguration.Endpoint> targets=Collections.singletonList(
                TaskConfiguration.Endpoint.block("workspace",0,5,4,0,"minecraft-workbench",1,0,-1));
        List<int[]> goals=CommonWorkspace.candidates(targets,0,ground.x,4,ground.z,4.5,1.62,true);
        BoundedWalkingNavigator navigator=new BoundedWalkingNavigator(ground);
        navigator.requestForBlocks(0,goals,"behind-wall",targets,4.5,1.62);
        run(navigator,ground,200);
        check("ARRIVED".equals(navigator.status().get("phase"))&&ground.x>=2&&ground.x<3&&!ground.forward,
                "跳过近处被遮挡的候选，走到第一个有实际射线的站位 "+navigator.status());
        world.blocked=true;
        ground.allowed.add("2:0");
        navigator.requestForBlocks(0,goals,"sealed",targets,4.5,1.62);
        run(navigator,ground,200);
        check("BLOCKED".equals(navigator.status().get("phase"))&&!ground.forward,
                "全部候选被遮挡时不能到站或重复发键");
    }
    private static void reachableWorkspaceAlternative() throws Exception {
        Fake ground=new Fake();
        for(int x=0;x<=6;x++){ground.allowed.add(x+":0");}
        for(int z=1;z<=4;z++){ground.allowed.add("6:"+z);}
        ground.allowed.add("3:2");
        List<TaskConfiguration.Endpoint> station=Collections.singletonList(
                TaskConfiguration.Endpoint.block("workspace",0,6,4,5,"minecraft-workbench",1,0,-1));
        List<int[]> goals=CommonWorkspace.candidates(station,0,ground.x,4,ground.z);
        int[] closest=CommonWorkspace.select(station,0,ground.x,4,ground.z,ground::safe);
        check(closest[0]==3&&closest[2]==2,"最近的安全站位与起点不连通");
        BoundedWalkingNavigator navigator=new BoundedWalkingNavigator(ground);
        navigator.request(0,goals,"alternate");run(navigator,ground,400);
        check("ARRIVED".equals(navigator.status().get("phase"))&&Integer.valueOf(6).equals(navigator.status().get("x"))
                &&CommonWorkspace.withinReach(station,0,ground.x,4,ground.z)&&!ground.forward,
                "同次有界寻路采用另一个实际可达站位，释放输入后才能操作");
        Fake changed=new Fake();
        BoundedWalkingNavigator finalCheck=new BoundedWalkingNavigator(changed);
        finalCheck.request(0,0,4,0,"changed");
        finalCheck.tick();
        changed.blocked.add("0:0");
        finalCheck.tick();
        check("BLOCKED".equals(finalCheck.status().get("phase"))&&changed.presses==0,
                "搜索后、到达前脚下被占用时不得确认到达");
    }
    private static void walkingDirectionFailureReroutesOnce() throws Exception {
        Fake fake=new Fake();
        BoundedWalkingNavigator navigator=new BoundedWalkingNavigator(fake);
        navigator.request(0,4,4,0,"reroute");
        for(int tick=0;tick<80&&!fake.forward;tick++){navigator.tick();fake.move();}
        check("WALKING".equals(navigator.status().get("phase"))&&fake.forward,"重寻路回归已进入真实行走");
        fake.failSafeBodyOnceWhenMoving=true;
        navigator.tick();
        check("SEARCHING".equals(navigator.status().get("phase"))
                        &&String.valueOf(navigator.status().get("reason")).contains("重新寻找其它安全通路")
                        &&!fake.forward,"当前方向失败后释放输入并重新搜索");
        run(navigator,fake,250);
        check("ARRIVED".equals(navigator.status().get("phase"))&&!fake.forward,
                "一次重寻路成功后到达并释放输入");
    }
    private static void crossingTaskWorkspaceUsesCurrentPosition() throws Exception {
        Fake ground=new Fake();ground.x=18.5;ground.enforceRange=true;ground.rangeOriginX=0.5;ground.rangeOriginZ=0.5;
        List<TaskConfiguration.Endpoint> stations=java.util.Arrays.asList(
                TaskConfiguration.Endpoint.block("workspace",0,18,4,0,"minecraft-chest",1,0,-1),
                TaskConfiguration.Endpoint.block("workspace",0,-18,4,0,"minecraft-chest",1,0,-1));
        CommonWorkspace.validateTour(stations,0,0.5,4,0.5);
        List<int[]> firstGoals=CommonWorkspace.candidates(java.util.Collections.singletonList(stations.get(0)),0,
                ground.x,4,ground.z,0.5,0.5);
        BoundedWalkingNavigator navigator=new BoundedWalkingNavigator(ground);
        navigator.request(0,firstGoals,"tour",0.5,0.5);run(navigator,ground,600);
        check("ARRIVED".equals(navigator.status().get("phase"))&&CommonWorkspace.withinReach(
                java.util.Collections.singletonList(stations.get(0)),0,ground.x,4,ground.z),"首站在真实触及范围内到达");
        List<int[]> returnGoals=CommonWorkspace.candidates(java.util.Collections.singletonList(stations.get(1)),0,
                ground.x,4,ground.z,0.5,0.5);
        check(!returnGoals.isEmpty()&&Math.hypot(returnGoals.get(0)[0]+0.5-ground.x,
                returnGoals.get(0)[2]+0.5-ground.z)>24,"距当前起点超过24格的第二站仍有目标");
        navigator.request(0,returnGoals,"tour",0.5,0.5);run(navigator,ground,1200);
        check("ARRIVED".equals(navigator.status().get("phase"))&&!ground.unsafeMove&&!ground.outOfRange
                        &&CommonWorkspace.withinReach(java.util.Collections.singletonList(stations.get(1)),0,
                        ground.x,4,ground.z)&&!ground.forward,"跨直径巡回不越界，真实到站并释放输入");
        Fake edge=new Fake();edge.x=24.45;edge.z=1.5;
        BoundedWalkingNavigator boundary=new BoundedWalkingNavigator(edge);
        boundary.request(0,Collections.singletonList(new int[]{23,4,1}),"edge-center",.5,.5);
        run(boundary,edge,100);
        check("ARRIVED".equals(boundary.status().get("phase"))&&!edge.forward,
                "跨过旧圈边界时仍能从实际脚下出发");
        boundary.request(0,Collections.singletonList(new int[]{-60,4,1}),"next",.5,.5);
        run(boundary,edge,1600);
        check("ARRIVED".equals(boundary.status().get("phase"))&&Math.abs(edge.x+59.5)<.15&&!edge.forward,
                "多段移动只有最终抵达才报告到站");
        boundary.request(0,0,4,0,"configuration");
        check("BLOCKED".equals(boundary.status().get("phase"))&&!edge.forward,"配置接近仍保留原距离限制");
    }
    private static void doorExitUsesLocalWindow() throws Exception {
        Fake ground=new Fake();ground.x=41.5;
        ground.doorX=32;
        for(int x=25;x<=41;x++){ground.allowed.add(x+":0");}
        BoundedWalkingNavigator navigator=new BoundedWalkingNavigator(ground);
        navigator.request(0,Collections.singletonList(new int[]{25,4,0}),"door-tour",0.5,0.5);
        for(int tick=0;tick<10&&"SEARCHING".equals(navigator.status().get("phase"));tick++){navigator.tick();}
        check("WALKING".equals(navigator.status().get("phase"))&&!ground.forward
                        &&Integer.valueOf(25).equals(navigator.status().get("x")),
                "远离任务起点时按当前局部窗口核验门出口："+navigator.status());
        navigator.cancel("门出口搜索回归结束");
    }
    private static void concreteCircuitApproach() throws Exception {
        Fake ground = new Fake();
        ground.floor = "etfuturum:concrete";
        ground.x = 0.46;
        ground.z = 0.40;
        ground.blocked.add("6:0");
        List<TaskConfiguration.Endpoint> target = Collections.singletonList(
                TaskConfiguration.Endpoint.block("concrete", 0, 6, 6, 0, "gt-virtual-circuit", 1, 0, -1));
        // 现场玩家和机器相差六格，机器高出脚底两格，附近的空位只有混凝土支撑。
        check(!CommonWorkspace.withinReach(target, 0, ground.x, 4, ground.z), "必须先走近才能设置电路");
        int[] point = CommonWorkspace.select(target, 0, ground.x, 4, ground.z, ground::safe);
        BoundedWalkingNavigator navigator = new BoundedWalkingNavigator(ground);
        navigator.request(0, point[0], point[1], point[2], "concrete");
        run(navigator, ground, 150);
        check("ARRIVED".equals(navigator.status().get("phase")) && ground.presses > 0 && !ground.forward
                        && CommonWorkspace.withinReach(target, 0, ground.x, 4, ground.z),
                "混凝土上找到操作点，走近机器并释放输入");
        check(!BoundedWalkingNavigator.isKnownWalkingSurface("etfuturum:concrete_powder")
                        && !BoundedWalkingNavigator.isKnownWalkingSurface("minecraft:ice"),
                "混凝土粉末和低摩擦地面不使用普通步行模型");
    }
    private static void bindingOwnership()throws Exception {
        Class<?> type=Class.forName("org.betterautosteve.client.BoundedWalkingNavigator$ReflectiveAccess");
        java.lang.reflect.Constructor<?> constructor=type.getDeclaredConstructor(Object.class,Class.class);constructor.setAccessible(true);
        FakeMinecraft minecraft=new FakeMinecraft();FakeSettings settings=minecraft.gameSettings;
        BoundedWalkingNavigator.Access access=createAccess(constructor,minecraft);
        settings.keyBindBack.pressed=true;access.movement(1,1);
        check(settings.keyBindForward.pressed && settings.keyBindLeft.pressed,"正规移动适配器只写当前方向所需的两个绑定");
        check(settings.keyBindBack.pressed && !settings.keyBindRight.pressed,"不清空未拥有的其它绑定");
        settings.keyBindForward.failure=true;settings.keyBindLeft.code=0;
        boolean failed=false;try{access.movement(0,0);}catch(ReflectiveOperationException expected){failed=true;}
        check(failed && !settings.keyBindLeft.pressed && settings.keyBindForward.pressed,"一个绑定释放失败仍释放其它已拥有绑定");
        settings.keyBindForward.failure=false;settings.keyBindForward.code=0;access.movement(0,0);
        check(!settings.keyBindForward.pressed && settings.keyBindBack.pressed,"重试释放只处理剩余所有权，不动私人按键状态");
        minecraft=new FakeMinecraft();settings=minecraft.gameSettings;access=createAccess(constructor,minecraft);
        settings.keyBindLeft.code=settings.keyBindForward.code;failed=false;
        try{access.movement(1,1);}catch(IllegalStateException expected){failed=true;}
        check(failed && !settings.keyBindForward.pressed && !settings.keyBindLeft.pressed,"重复移动绑定在任何按下之前拒绝");
        minecraft=new FakeMinecraft();settings=minecraft.gameSettings;access=createAccess(constructor,minecraft);
        settings.keyBindRight.code=0;failed=false;try{access.movement(1,0);}catch(IllegalStateException expected){failed=true;}
        check(failed && !settings.keyBindForward.pressed,"移动绑定不完整时不留下部分按下");
        minecraft=new FakeMinecraft();settings=minecraft.gameSettings;access=createAccess(constructor,minecraft);
        for(int pulse=0;pulse<8;pulse++){
            access.movement(1,0);minecraft.thePlayer.gameStep(true);
            settings.keyBindForward.code=0;access.movement(0,0);settings.keyBindForward.code=17;minecraft.thePlayer.gameStep(false);
        }
        check(!minecraft.thePlayer.sprinting && minecraft.thePlayer.forwardEdges==8,"正规移动适配器反复前进脉冲也不会触发原版双击疾跑分支");
        minecraft.thePlayer.sprinting=true;minecraft.thePlayer.sprintToggleTimer=5;failed=false;
        try{access.movement(1,0);}catch(IllegalStateException expected){failed=true;}
        check(failed && !settings.keyBindForward.pressed && minecraft.thePlayer.sprintToggleTimer==5,"已有疾跑拒绝在实际移动按下之前，不改原计时");
        minecraft=new FakeMinecraft();settings=minecraft.gameSettings;access=createAccess(constructor,minecraft);
        settings.keyBindJump.code=56;settings.keyBindSneak.code=42;access.elevator(1);
        check(settings.keyBindJump.pressed&&!settings.keyBindSneak.pressed&&!settings.keyBindForward.pressed,"电梯上楼使用玩家实际重绑的跳跃键，不借用普通前进");
        settings.keyBindJump.code=0;access.elevator(-1);
        check(!settings.keyBindJump.pressed&&settings.keyBindSneak.pressed,"潜行下楼前先释放原跳跃所有权");
        settings.keyBindSneak.code=0;access.elevator(0);
        check(!settings.keyBindSneak.pressed,"电梯输入可在绑定变更后按原所有权释放");
        minecraft=new FakeMinecraft();settings=minecraft.gameSettings;access=createAccess(constructor,minecraft);
        settings.keyBindJump.code=settings.keyBindForward.code;failed=false;
        try{access.elevator(1);}catch(IllegalStateException expected){failed=true;}
        check(failed&&!settings.keyBindJump.pressed,"电梯键与移动键冲突时任何按下之前拒绝");
        settings.keyBindJump.code=0;failed=false;
        try{access.elevator(1);}catch(IllegalStateException expected){failed=true;}
        check(failed&&!settings.keyBindJump.pressed,"跳跃未绑定时不猜默认键或伪造电梯事件");
    }
    private static BoundedWalkingNavigator.Access createAccess(java.lang.reflect.Constructor<?> constructor,FakeMinecraft minecraft)throws Exception {
        Object access=constructor.newInstance(minecraft,Object.class);java.lang.reflect.Field player=access.getClass().getDeclaredField("currentPlayer");
        player.setAccessible(true);player.set(access,minecraft.thePlayer);return (BoundedWalkingNavigator.Access)access;
    }
    private static void sprintProtection()throws Exception {
        java.lang.reflect.Method prepare=BoundedWalkingNavigator.class.getDeclaredMethod("prepareWalkingInput",Object.class);prepare.setAccessible(true);
        FakePlayer player=new FakePlayer();player.sprintToggleTimer=6;prepare.invoke(null,player);
        check(player.sprintToggleTimer==0 && !player.sprinting,"助手发移动输入前清除双击计时，不能由虚拟前进脉冲启动疾跑");
        player.sprinting=true;player.sprintToggleTimer=5;boolean failed=false;
        try{prepare.invoke(null,player);}catch(java.lang.reflect.InvocationTargetException expected){failed=expected.getCause() instanceof IllegalStateException;}
        check(failed && player.sprinting && player.sprintToggleTimer==5,"已有疾跑保守拒绝，不改玩家疾跑状态或原计时");
        WrongSprintCounter wrong=new WrongSprintCounter();failed=false;
        try{prepare.invoke(null,wrong);}catch(java.lang.reflect.InvocationTargetException expected){failed=expected.getCause() instanceof IllegalStateException;}
        check(failed && "7".equals(wrong.sprintToggleTimer),"计时器字段形状不符在任何写入前拒绝");
    }
    private static void speedProtection()throws Exception {
        Class<?> type=Class.forName("org.betterautosteve.client.BoundedWalkingNavigator$ReflectiveAccess");
        java.lang.reflect.Constructor<?> constructor=type.getDeclaredConstructor(Object.class,Class.class);constructor.setAccessible(true);
        for(float speed:new float[]{0.2f,0.13f,0.05f,0,-0.1f,Float.NaN,Float.POSITIVE_INFINITY}){
            FakeMinecraft minecraft=new FakeMinecraft();minecraft.thePlayer.speed=speed;minecraft.thePlayer.sprintToggleTimer=6;
            BoundedWalkingNavigator.Access access=createAccess(constructor,minecraft);boolean failed=false;
            try{access.movement(1,0);}catch(IllegalStateException expected){failed=true;}
            check(failed && !minecraft.gameSettings.keyBindForward.pressed && minecraft.thePlayer.sprintToggleTimer==6,
                    "非模型有效速度在发键和计时改动前拒绝，speed="+speed);
        }
        FakeMinecraft unknown=new FakeMinecraft();unknown.thePlayer.speedFailure=true;unknown.thePlayer.sprintToggleTimer=6;
        BoundedWalkingNavigator.Access access=createAccess(constructor,unknown);boolean failed=false;
        try{access.movement(1,0);}catch(ReflectiveOperationException expected){failed=true;}
        check(failed && !unknown.gameSettings.keyBindForward.pressed && unknown.thePlayer.sprintToggleTimer==6,"未知有效速度读取失败不得猜测默认速度");
        java.lang.reflect.Method prepare=BoundedWalkingNavigator.class.getDeclaredMethod("prepareWalkingInput",Object.class);prepare.setAccessible(true);
        MissingSpeedPlayer absent=new MissingSpeedPlayer();failed=false;
        try{prepare.invoke(null,absent);}catch(java.lang.reflect.InvocationTargetException expected){failed=expected.getCause() instanceof NoSuchMethodException;}
        check(failed && absent.sprintToggleTimer==6,"旧映射读取接口不存在时明确失败，不猜测字段回退");
        WrongSpeedShape wrong=new WrongSpeedShape();failed=false;
        try{prepare.invoke(null,wrong);}catch(java.lang.reflect.InvocationTargetException expected){failed=expected.getCause() instanceof IllegalStateException;}
        check(failed && wrong.sprintToggleTimer==6 && wrong.reads==0,"速度接口非原版float形状时不调用未知实现、不改计时");
        SrgSpeedPlayer srg=new SrgSpeedPlayer();prepare.invoke(null,srg);
        check(srg.field_71156_d==0,"精确本地SRG别名可认证普通0.1速度，不依赖猜测类名");
        FakeMinecraft releasing=new FakeMinecraft();access=createAccess(constructor,releasing);access.movement(1,0);
        releasing.thePlayer.speedFailure=true;releasing.gameSettings.keyBindForward.code=0;access.movement(0,0);
        check(!releasing.gameSettings.keyBindForward.pressed,"速度变未知时仍可立即释放已拥有输入，不等待速度重认证");
    }
    private static final class FakePlayer {
        int sprintToggleTimer,forwardEdges;boolean sprinting,previousForward,speedFailure;float speed=0.1f;
        public boolean isSprinting(){return sprinting;}
        public float getAIMoveSpeed(){if(speedFailure){throw new IllegalStateException("模拟未知有效移动速度");}return speed;}
        void gameStep(boolean forward){
            // 精确原版EntityPlayerSP双击分支模型：正常地面、足够饥饿时，第二个前进边沿使疾跑开始。
            if(sprintToggleTimer>0){sprintToggleTimer--;}
            if(forward && !previousForward && !sprinting){forwardEdges++;if(sprintToggleTimer>0){sprinting=true;}else{sprintToggleTimer=7;}}
            previousForward=forward;
        }
    }
    private static final class WrongSprintCounter {
        final String sprintToggleTimer="7";
        public boolean isSprinting(){return false;}
        public float getAIMoveSpeed(){return 0.1f;}
    }
    private static final class MissingSpeedPlayer {
        int sprintToggleTimer=6;
        public boolean isSprinting(){return false;}
    }
    private static final class WrongSpeedShape {
        int sprintToggleTimer=6,reads;
        public boolean isSprinting(){return false;}
        public double getAIMoveSpeed(){reads++;return 0.1;}
    }
    private static final class SrgSpeedPlayer {
        int field_71156_d=6;
        public boolean func_70051_ag(){return false;}
        public float func_70689_ay(){return 0.1f;}
    }
    private static final class FakeMinecraft { final FakeSettings gameSettings=new FakeSettings();final FakePlayer thePlayer=new FakePlayer(); }
    private static final class FakeSettings {
        final FakeBinding keyBindForward=new FakeBinding(17),keyBindBack=new FakeBinding(31),keyBindLeft=new FakeBinding(30),keyBindRight=new FakeBinding(32),
                keyBindJump=new FakeBinding(57),keyBindSneak=new FakeBinding(42);
    }
    private static final class FakeBinding {
        int code;boolean pressed,failure;FakeBinding(int code){this.code=code;}
        public int getKeyCode(){if(failure){throw new IllegalStateException("模拟单绑定读取失败");}return code;}
    }
    private static BoundedWalkingNavigator walking(Fake fake) {
        BoundedWalkingNavigator nav = new BoundedWalkingNavigator(fake); nav.request(0, 5, 4, 0, "walking");
        for (int i = 0; i < 50 && !fake.forward; i++) { nav.tick(); }
        check(fake.forward, "测试前置已发前进输入"); return nav;
    }
    private static void nearArrival(BoundedWalkingNavigator nav,Fake fake){
        for(int i=0;i<150 && Math.hypot(fake.x-5.5,fake.z-0.5)>0.3;i++){nav.tick();fake.move();}
        check("WALKING".equals(nav.status().get("phase")) && fake.forward,"测试前置已真实接近到站，仍拥有移动输入");
    }
    private static void run(BoundedWalkingNavigator nav, Fake fake, int limit) {
        for (int i = 0; i < limit && ("SEARCHING".equals(nav.status().get("phase")) || "WALKING".equals(nav.status().get("phase"))); i++) {
            boolean moving="WALKING".equals(nav.status().get("phase"));int probes=fake.probes,releases=fake.releaseCalls;
            nav.tick();fake.maximumReleaseCalls=Math.max(fake.maximumReleaseCalls,fake.releaseCalls-releases);
            if(moving){fake.maximumMovementProbes=Math.max(fake.maximumMovementProbes,fake.probes-probes);}fake.move();
        }
    }
    private static void check(boolean value, String message) { if (!value) { throw new AssertionError(message); } checks++; }
    private static final class Fake implements BoundedWalkingNavigator.Access {
        Object player = new Object(), world = new Object(); double x = 0.5, z = 0.5, velocityX,velocityZ,furthestZ; float yaw,pitch; int viewWrites,inputForward,inputStrafe;
        boolean usable = true, manual, forward, closed, unsafeMove, blankReleaseFailure,enforceRange,outOfRange;
        boolean failSafeBodyOnceWhenMoving,grounded=true;
        long sequence=-1;
        @Override public long observationSequence(){return sequence;}
        int doorX=Integer.MIN_VALUE;
        double rangeOriginX=0.5,rangeOriginZ=0.5;
        int probes, releaseFailures, presses,maximumMovementProbes,releaseCalls,maximumReleaseCalls; Exception contextFailure;
        final Set<String> blocked = new HashSet<String>();
        final Set<String> allowed = new HashSet<String>();
        String floor;
        @Override public BoundedWalkingNavigator.Context context() throws Exception {
            if (contextFailure != null) { throw contextFailure; }
            return new BoundedWalkingNavigator.Context(player, world, 0, x, 4, z, usable, manual,yaw,pitch,grounded);
        }
        @Override public boolean safe(int x, int y, int z) {
            probes++;
            if(failSafeBodyOnceWhenMoving&&forward){
                failSafeBodyOnceWhenMoving=false;
                throw new IllegalStateException("当前移动方向缺少安全实体空间");
            }
            return (floor == null || y == 4 && BoundedWalkingNavigator.isKnownWalkingSurface(floor))
                    && !blocked.contains(x + ":" + z) && (allowed.isEmpty() || allowed.contains(x+":"+z))
                    && (!closed || x == 0 && z == 0 || x == 4 && z == 0);
        }
        @Override public BoundedWalkingNavigator.Doorway doorAt(int x,int y,int z){
            return x==doorX&&y==4&&z==0?new FakeDoorway(this):null;
        }
        @Override public boolean doorFloor(int x,int y,int z){return true;}
        @Override public void movement(int requestedForward,int requestedStrafe) throws Exception {
            boolean value=requestedForward!=0 || requestedStrafe!=0;
            if(!value){releaseCalls++;}
            if (!value && releaseFailures > 0) {
                releaseFailures--; if (blankReleaseFailure) { throw new Exception(); }
                throw new IllegalStateException("模拟瞬时释放失败");
            }
            if (value) { presses++; } forward = value;inputForward=requestedForward;inputStrafe=requestedStrafe;
        }
        void move() {
            double radians=Math.toRadians(yaw),length=Math.sqrt(inputForward*inputForward+inputStrafe*inputStrafe);
            double dx=length==0?0:(inputStrafe*Math.cos(radians)-inputForward*Math.sin(radians))/length;
            double dz=length==0?0:(inputForward*Math.cos(radians)+inputStrafe*Math.sin(radians))/length;
            double acceleration=length>1?0.1:length==0?0:0.098;
            velocityX=velocityX*0.546+dx*acceleration;velocityZ=velocityZ*0.546+dz*acceleration;
            x+=velocityX;z+=velocityZ;
            if(enforceRange&&Math.hypot(x-rangeOriginX,z-rangeOriginZ)>24){outOfRange=true;}
            furthestZ = Math.max(furthestZ, Math.abs(z - 0.5)); if (blocked.contains((int)Math.floor(x) + ":" + (int)Math.floor(z))) { unsafeMove = true; }
            if(!allowed.isEmpty()){for(double ox:new double[]{-0.3,0.3}){for(double oz:new double[]{-0.3,0.3}){
                if(!allowed.contains((int)Math.floor(x+ox)+":"+(int)Math.floor(z+oz))){unsafeMove=true;}
            }}}
        }
    }
    private static final class FakeDoorway implements BoundedWalkingNavigator.Doorway {
        final Fake owner;FakeDoorway(Fake owner){this.owner=owner;}
        @Override public boolean isOpen(){return false;}
        @Override public boolean canOpen(){return true;}
        @Override public boolean blocks(int dx,int dz){return dx!=0;}
        @Override public boolean sameLayout(BoundedWalkingNavigator.Doorway other){return other instanceof FakeDoorway&&((FakeDoorway)other).owner==owner;}
    }
}
