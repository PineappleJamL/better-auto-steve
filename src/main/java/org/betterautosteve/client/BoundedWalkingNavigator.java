package org.betterautosteve.client;

import org.betterautosteve.inventory.InteractionReach;
import org.betterautosteve.task.TaskConfiguration;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 客户端有界步行与原生电梯按键；不改视角、实体位置或远处库存。 */
public final class BoundedWalkingNavigator {
    // 原版 0.42F 起跳、每刻 (vy-0.08)*0.98F，脚底峰值约为起跳面上方 1.2522 格。
    private static final double JUMP_RISE_LIMIT=1.26;
    private static final int FLAT_DETOUR_LIMIT=4;
    private static final double GROUND_FRICTION=0.6*0.91;
    private static final double COAST_FACTOR=GROUND_FRICTION/(1-GROUND_FRICTION);
    private static final int[][] DIRECTIONS={{1,0},{-1,0},{0,1},{0,-1}};
    private final Access access;
    private final Thread owner = Thread.currentThread();
    private final java.util.PriorityQueue<Cell> frontier=new java.util.PriorityQueue<>(
            java.util.Comparator.comparingInt((Cell cell)->cell.pressures)
                    .thenComparingInt(cell->cell.doors).thenComparingInt(cell->cell.cost()+cell.remaining)
                    .thenComparingInt(cell->cell.uneven?1:0)
                    .thenComparingInt(cell->cell.remaining)
                    .thenComparingLong(cell->cell.order));
    private final Map<String, Cell> visited = new HashMap<String, Cell>();
    private final java.util.Set<String> goals = new java.util.HashSet<>();
    private int minGoalX,maxGoalX,minGoalY,maxGoalY,minGoalZ,maxGoalZ;
    // 任务按实际落脚点滚动搜索，配置接近仍局限在最初的窗口。
    private boolean segmented,intermediate;
    private Cell boundary;
    private final List<int[]> unloaded=new ArrayList<>(4);
    private boolean searchLimit;
    private int loadTicks;
    private final List<int[]> detours=new ArrayList<>();
    private double bestGap;
    private int[] closest;
    private int detourNodes,goalCheck;
    private List<int[]> goalPoints=Collections.emptyList();
    private List<TaskConfiguration.Endpoint> blockTargets=Collections.emptyList();
    private boolean requireGoalArrival;
    private double reach,eyeHeight;
    private List<Cell> path = Collections.emptyList();
    private Context initial;
    private Cell start;
    private double rangeOriginX,rangeOriginZ;
    private int dimension, x, y, z, pathIndex, ticks, stalled, releaseAttempts;
    private double targetFeet;
    private double previousX, previousZ;
    private String episode, phase = "IDLE", reason = "尚未请求";
    // 旧桥字段名保留兼容性；现在表示任意自动移动绑定的所有权，不仅是前进。
    private boolean ownsForward;
    private int lastForward, lastStrafe, inputChanges;
    private ElevatorScan elevatorScan;
    private Cell elevatorTarget;
    private Integer elevatorColor;
    private int elevatorTicks;
    private boolean elevatorPressed;
    private Cell stepTarget;
    private boolean stepInputPressed;
    private long serverSequence=-1,elevatorServerSequence=-1;
    private double serverX,serverY,serverZ;
    private double clientX,clientY,clientZ;
    private boolean clientObserved,clientGrounded;
    private int[] lastElevatorTarget;
    private long observationSequence=-1,progressSequence;
    private String progressTarget="";
    private double bestDistance=Double.POSITIVE_INFINITY;
    private long elevatorObservedSequence=-1;
    private double elevatorBestLocal,elevatorBestServer;
    private boolean elevatorGrounded;
    private final Map<String,Boolean> movementTerrain=new HashMap<String,Boolean>();
    private long searchOrder;
    private Doorway crossedDoor;
    private Cell doorExit;
    private boolean blockedDoor;
    private int doorTicks;
    private boolean doorOpenConfirmed;
    private int rerouteAttempts;
    private boolean movementRetry,movedSinceProgress;
    private String pendingRouteFailure;
    private boolean routeExhausted;
    boolean routeExhausted(){return routeExhausted&&!ownsForward&&"BLOCKED".equals(phase);}

    public BoundedWalkingNavigator() throws ReflectiveOperationException { this(new ReflectiveAccess()); }
    BoundedWalkingNavigator(DoorControl doorControl)throws ReflectiveOperationException {
        this(new ReflectiveAccess());
        ((ReflectiveAccess)access).doorControl=doorControl;
    }
    /** 配置导航只在租约仍有效且当前没有原生界面时借用电梯输入。 */
    static BoundedWalkingNavigator forConfiguration(java.util.function.BooleanSupplier active,DoorControl doors)throws ReflectiveOperationException {
        ReflectiveAccess access=new ReflectiveAccess();
        access.configurationApproach=active;
        access.doorControl=doors;
        return new BoundedWalkingNavigator(access);
    }
    BoundedWalkingNavigator(Access access) { this.access = access; }

    public void request(int dimension, int x, int y, int z, String episode) {
        request(dimension,Collections.singletonList(new int[]{x,y,z}),episode);
    }

    void request(int dimension,List<int[]> candidates,String episode) {
        request(dimension,candidates,episode,Double.NaN,Double.NaN);
    }

    void request(int dimension,List<int[]> candidates,String episode,double rangeOriginX,double rangeOriginZ) {
        requestForBlocks(dimension,candidates,episode,null,0,0,rangeOriginX,rangeOriginZ);
    }

    void requestForBlocks(int dimension,List<int[]> candidates,String episode,List<TaskConfiguration.Endpoint> targets,
            double range,double eyes) {
        requestForBlocks(dimension,candidates,episode,targets,range,eyes,Double.NaN,Double.NaN);
    }

    void requestForBlocks(int dimension,List<int[]> candidates,String episode,List<TaskConfiguration.Endpoint> targets,
            double range,double eyes,double rangeOriginX,double rangeOriginZ) {
        requestForBlocks(dimension,candidates,episode,targets,range,eyes,rangeOriginX,rangeOriginZ,false);
    }

    void requestForBlocks(int dimension,List<int[]> candidates,String episode,List<TaskConfiguration.Endpoint> targets,
            double range,double eyes,double rangeOriginX,double rangeOriginZ,boolean requireGoalArrival) {
        requestForBlocks(dimension,candidates,episode,targets,range,eyes,rangeOriginX,rangeOriginZ,requireGoalArrival,63);
    }

    private int openingFaces;
    void requestForBlocks(int dimension,List<int[]> candidates,String episode,List<TaskConfiguration.Endpoint> targets,
            double range,double eyes,double rangeOriginX,double rangeOriginZ,boolean requireGoalArrival,int openingFaces) {
        checkThread(); cancel("替换导航请求");
        if (ownsForward) { reason = "前次自动输入尚未释放，不接受新导航"; return; }
        routeExhausted=false;movementRetry=false;pendingRouteFailure=null;movedSinceProgress=false;
        this.openingFaces=openingFaces;
        this.requireGoalArrival=requireGoalArrival;
        this.dimension = dimension; this.episode = episode;
        goals.clear();
        int[] nearest=candidates.get(0);
        x=nearest[0];y=nearest[1];z=nearest[2];
        serverSequence=-1;
        clientObserved=false;lastElevatorTarget=null;
        try {
            if (episode == null || episode.isEmpty()) { throw new IllegalStateException("缺少世界代次"); }
            blockTargets=CommonWorkspace.blocks(targets,dimension);
            if(targets!=null&&(blockTargets.isEmpty()||!Double.isFinite(range)||range<=0||!Double.isFinite(eyes)||eyes<=0)){
                throw new IllegalStateException("缺少有效的交互站点、触及范围或眼高");
            }
            reach=range;eyeHeight=eyes;
            initial = access.context(); observeClient(initial); validate(initial);
            segmented=!(Double.isNaN(rangeOriginX)&&Double.isNaN(rangeOriginZ));
            if(segmented&&(!Double.isFinite(rangeOriginX)||!Double.isFinite(rangeOriginZ))){
                throw new IllegalStateException("任务起点无效");
            }
            this.rangeOriginX=initial.x;this.rangeOriginZ=initial.z;
            List<int[]> local=new ArrayList<>();
            for(int[] point:candidates){
                if(point[1]>=1&&point[1]<=253
                        &&(segmented||CommonWorkspace.withinRange(point[0]+0.5,point[2]+0.5,initial.x,initial.z))){
                    local.add(point);
                }
            }
            if(local.isEmpty()){throw new IllegalStateException(segmented?"目标超出有效楼层范围":"目标超出24格有界工作区");}
            if(!segmented&&candidates.size()==1&&!Double.isFinite(access.standingHeight(x,y,z))){
                throw new IllegalStateException("站立目标未加载或不安全 "+x+":"+y+":"+z);
            }
            minGoalY=maxGoalY=local.get(0)[1];
            minGoalX=maxGoalX=local.get(0)[0];minGoalZ=maxGoalZ=local.get(0)[2];
            for(int[] point:local){
                goals.add(new Cell(point[0],point[1],point[2],null).key());
                minGoalY=Math.min(minGoalY,point[1]);maxGoalY=Math.max(maxGoalY,point[1]);
                minGoalX=Math.min(minGoalX,point[0]);maxGoalX=Math.max(maxGoalX,point[0]);
                minGoalZ=Math.min(minGoalZ,point[2]);maxGoalZ=Math.max(maxGoalZ,point[2]);
            }
            goalPoints=local;
            ticks = 0; stalled = 0; previousX = initial.x; previousZ = initial.z;
            observationSequence=-1;progressSequence=0;progressTarget="";bestDistance=Double.POSITIVE_INFINITY;
            lastForward = 0; lastStrafe = 0; inputChanges = 0;
            rerouteAttempts = 0;
            phase = "SEARCHING"; reason = "寻找安全通路和可用电梯";
            if(!initial.grounded){displaced(initial,"起点未落地");return;}
            if(segmented){observationSequence=access.observationSequence();}
            beginSearch(initial);
            if(arrivedInRange(initial)){return;}
            markClosest(start);
        } catch (RouteObstacle obstacle) {
            if(!segmented){stop("BLOCKED",obstacle.getMessage());return;}
            // 起步时尚无速度证据。下一次真实玩家更新区分被推离和静态不安全地面。
            pendingRouteFailure=obstacle.getMessage();
            reason="等待确认当前落脚点";
        } catch (Exception | LinkageError error) { stop("BLOCKED", diagnostic(error)); }
    }

    public void tick() {
        checkThread();
        if (!"SEARCHING".equals(phase) && !"WALKING".equals(phase) && !"ELEVATOR_WAIT".equals(phase)
                && !"STEPPING".equals(phase)) {
            // 释放接口瞬时失败后仍保留所有权；每tick只重试一次，不再发送任何按下动作。
            if (ownsForward) { stop("BLOCKED", reason); }
            return;
        }
        boolean releasingInput=false,moved=false;
        Context current = null;
        try {
            current = access.context();
            moved=current.x!=clientX||current.y!=clientY||current.z!=clientZ;
            movedSinceProgress|=moved;
            observeClient(current); validate(current);
            if (current.player != initial.player || current.world != initial.world) {
                throw new IllegalStateException("玩家或世界改变");
            }
            if(!segmented&&!CommonWorkspace.withinRange(current.x,current.z,rangeOriginX,rangeOriginZ)){
                throw new IllegalStateException("实际位置已离开冻结24格工作区");
            }
            if(!"ELEVATOR_WAIT".equals(phase)&&(Math.abs(wrap(current.yaw-initial.yaw))>3||Math.abs(current.pitch-initial.pitch)>3)){
                throw new IllegalStateException("玩家手动改变视角，停止自动移动");
            }
            long observed=access.observationSequence();
            // 同一个原生玩家tick可被重复消费；仍核接管条件，但不能重复发键或累计停滞。
            if(observed>=0&&observed==observationSequence){return;}
            observationSequence=observed;
            if("ELEVATOR_WAIT".equals(phase)){waitElevator(current);return;}
            if(ticks<Integer.MAX_VALUE){ticks++;}
            if ("STEPPING".equals(phase)) { moveAcrossStep(current,false); return; }
            // 每次新观察都检查入距。门、电梯和台阶先完成各自的到达确认。
            if(arrivedInRange(current)){return;}
            if ("SEARCHING".equals(phase)) {
                if(!current.grounded){displaced(current,"角色尚未落地，停止自动移动");return;}
                if(pendingRouteFailure!=null){
                    if(movedSinceProgress){displaced(current,pendingRouteFailure);}
                    else{stop("BLOCKED",pendingRouteFailure);}
                    return;
                }
                if(segmented&&distance(current.x,current.z,start.x+.5,start.z+.5)>1.5*1.5){
                    displaced(current,"角色已离开寻路起点");return;
                }
                previousX=current.x;previousZ=current.z;search(current);progressSequence++;return;
            }
            double velocityX = current.x-previousX, velocityZ = current.z-previousZ;
            if(crossedDoor!=null&&doorExit!=null&&current.grounded&&stepCentered(current,doorExit)
                    &&Math.abs(current.y-doorExit.feet)<=0.05){
                previousX=current.x;previousZ=current.z;
                if(holdForDoor(current,velocityX,velocityZ,false)||!access.doorClosed(crossedDoor)){return;}
                crossedDoor=null;doorExit=null;doorTicks=0;
                reason="通过门后继续行走";
                if(arrivedInRange(current)){return;}
            }
            boolean approachEdge=false;
            if (current.grounded&&Math.abs(current.y-targetFeet)<=0.05&&distance(current.x,current.z,x+0.5,z+0.5)<=0.15*0.15
                    && (segmented&&!intermediate&&!blockTargets.isEmpty()&&crossedDoor==null
                        ||distance(current.x+velocityX*1.21,current.z+velocityZ*1.21,x+0.5,z+0.5)<=0.15*0.15)) {
                if(access.standingHeight(x,y,z)!=targetFeet){throw new IllegalStateException("到达时站位已改变或未加载");}
                if(intermediate){
                    stop("SEARCHING","已走完一段，继续寻找安全通路");
                    if("SEARCHING".equals(phase)){
                        beginSearch(current);
                        rerouteAttempts=0;
                        progressSequence++;
                    }
                    return;
                }
                if(reachable(current.world,current.x,current.y,current.z)){
                    stop("ARRIVED","真实角色已到站立目标");return;
                }
                // 站位容差不等于触及容差。格心仍有效时继续靠近，不能排除唯一的临界站位。
                if(!segmented||!reachable(current.world,x+.5,targetFeet,z+.5)){
                    goals.remove(new Cell(x,y,z,null).key());
                    throw new RouteObstacle(segmented?"到站后无法触及目标":"到站后无法触及目标或视线受阻");
                }
                approachEdge=true;
            }
            previousX = current.x; previousZ = current.z;
            while (current.grounded&&pathIndex < path.size()-1 && Math.abs(current.y-path.get(pathIndex).feet)<=0.05
                    && distance(current.x,current.z,path.get(pathIndex).x+0.5,path.get(pathIndex).z+0.5)<=0.15*0.15) { pathIndex++; }
            if (pathIndex >= path.size()) { throw new IllegalStateException("路径结束但尚未到达"); }
            Cell next = path.get(pathIndex);
            if(segmented&&(distance(current.x,current.z,next.x+.5,next.z+.5)>1.5*1.5
                    ||!next.natural&&Math.abs(current.y-next.feet)>.05
                    &&(next.parent==null||Math.abs(current.y-next.parent.feet)>.05))){
                displaced(current,"角色已偏离当前通路");return;
            }
            if(next.opensDoor!=null&&crossedDoor==null){
                crossedDoor=next.opensDoor;
                doorExit=path.get(pathIndex+1);
                doorTicks=0;
                doorOpenConfirmed=false;
            }
            if(next.opensDoor!=null){
                Doorway actual=access.doorAt(next.x,next.y,next.z);
                if(actual==null||!next.opensDoor.sameLayout(actual)){
                    throw new IllegalStateException("通路上的门已变化");
                }
                if(!doorOpenConfirmed){
                    if(holdForDoor(current,velocityX,velocityZ,true)){return;}
                    if(!access.doorOpened(crossedDoor)||!actual.isOpen()){return;}
                    doorOpenConfirmed=true;
                }
                if(!actual.isOpen()){throw new IllegalStateException("通行时门已关闭");}
                doorTicks=0;
                reason="通过原生已打开的门";
            }
            if(!current.grounded){
                if(!next.natural||!Double.isFinite(access.naturalHeight(current.x,current.z,current.y-0.55,current.y))){
                    displaced(current,"角色尚未落地，停止自动移动");return;
                }
                observeProgress(current,next,40);
                releasingInput=true;
                access.movement(0,0);
                ownsForward=false;lastForward=0;lastStrafe=0;
                return;
            }
            if(!next.natural&&Math.abs(next.feet-current.y)>0.05){
                if (next.x == next.parent.x && next.z == next.parent.z) {
                    observeProgress(current,next.parent,40);
                    beginElevator(current,next,velocityX,velocityZ);
                    return;
                }
                if (stepCentered(current,next.parent) && Math.abs(velocityX)+Math.abs(velocityZ)<=0.025) {
                    stepTarget=next;
                    phase="STEPPING";
                    reason="通过一级台阶，确认角色落地";
                    moveAcrossStep(current,true);
                    return;
                }
                // 起跳前先在起点站稳，防止前一次平移的惯性把角色带离台阶。
                next=next.parent;
            }
            if(access.standingHeight(next.x,next.y,next.z)!=next.feet) {
                throw new IllegalStateException("通路已改变或未加载");
            }
            if(!next.natural&&!access.safe(floor(current.x),next.y,floor(current.z))){
                throw new RouteObstacle("通路已改变或未加载");
            }
            observeProgress(current,next,40);
            int input = chooseInput(current,next,velocityX,velocityZ,approachEdge),forward=input/3-1,strafe=input%3-1;
            releasingInput=forward==0 && strafe==0;
            if(releasingInput && releaseAttempts<Integer.MAX_VALUE){releaseAttempts++;}
            // 先领取输入所有权，部分绑定写入失败时stop仍会逐项释放，而不是遗漏半个按键组合。
            ownsForward = true; access.movement(forward,strafe);
            if(forward!=lastForward || strafe!=lastStrafe){inputChanges++;}
            lastForward=forward;lastStrafe=strafe;
            ownsForward=forward!=0 || strafe!=0;
        } catch (Exception | LinkageError error) {
            if(error instanceof RouteObstacle&&segmented&&(moved||movedSinceProgress)){
                displaced(current,error.getMessage());return;
            }
            if(current!=null&&tryReroute(current,error)){return;}
            if(error instanceof RouteObstacle){
                boolean exhausted=error instanceof NoRoute;
                stop("BLOCKED",error.getMessage());
                routeExhausted=exhausted&&!ownsForward;
                return;
            }
            boolean releaseFailed=releasingInput || error instanceof MovementReleaseFailure;
            if(!releasingInput && releaseFailed && releaseAttempts<Integer.MAX_VALUE){releaseAttempts++;}
            stop("BLOCKED",diagnostic(error),releaseFailed);
        }
    }

    // 只有导航自身识别出的路径问题才可按位移处理，不能吞掉接管、接口、门或电梯回执错误。
    private static final class NoRoute extends RouteObstacle {
        private static final long serialVersionUID=1L;
        NoRoute(){super("有界工作区内没有安全通路或可用电梯");}
    }
    private static class RouteObstacle extends IllegalStateException {
        private static final long serialVersionUID=1L;
        RouteObstacle(String message){super(message);}
    }
    private void displaced(Context current,String message){
        stop("BLOCKED",message);
        movementRetry=segmented&&!ownsForward;
    }
    private boolean arrivedInRange(Context current)throws Exception {
        // 服务端拒绝原站位后的请求必须实际走到替代目标，不能在途中再次报告原格已可交互。
        if(!segmented||requireGoalArrival||crossedDoor!=null||!current.grounded||blockTargets.isEmpty()
                ||!reachable(current.world,current.x,current.y,current.z)){return false;}
        // 初始站位已由 beginSearch 核实，途中受外力位移时也不能在不安全的地面结束。
        if(current!=initial){startingCell(current);}
        stop("ARRIVED","当前位置已可触及全部站点，等待服务端确认");return true;
    }
    private boolean tryReroute(Context current,Throwable error){
        if(rerouteAttempts>=1||(!"WALKING".equals(phase)&&!"STEPPING".equals(phase))){return false;}
        String text=String.valueOf(error.getMessage());
        if(!text.contains("当前移动方向缺少安全实体空间")&&!text.contains("台阶两格内没有安全移动方向")
                &&!text.contains("到站后无法触及目标")){return false;}
        try{
            if(ownsForward){access.movement(0,0);ownsForward=false;lastForward=0;lastStrafe=0;}
            stepTarget=null;stepInputPressed=false;crossedDoor=null;doorExit=null;doorOpenConfirmed=false;
            beginSearch(current);
            phase="SEARCHING";reason="当前站位方向失败，重新寻找其它安全通路";
            rerouteAttempts++;
            return true;
        }catch(Exception|LinkageError ignored){return false;}
    }
    private boolean holdForDoor(Context current,double vx,double vz,boolean opening)throws Exception {
        if(!current.grounded){displaced(current,"角色尚未落地，无法操作通道门");return true;}
        if(++doorTicks>80){
            if(Math.abs(vx)+Math.abs(vz)>0.025){displaced(current,"角色移动中，无法操作通道门");return true;}
            throw new IllegalStateException(opening?"通道门未确认打开":"通道门还不能安全关闭");
        }
        if(ownsForward){
            access.movement(0,0);ownsForward=false;lastForward=0;lastStrafe=0;
        }
        previousX=current.x;previousZ=current.z;
        reason=opening?"等待通道门打开":"等待门区无人后关门";
        return Math.abs(vx)+Math.abs(vz)>0.025;
    }

    public void cancel(String message) {
        checkThread();
        // Host撤销请求只是撤销输入；不能把已经阻断的原始错误变成无原因的IDLE。
        if ("BLOCKED".equals(phase)) { stop("BLOCKED", reason); }
        else { stop("IDLE", message); }
    }
    /** 只接收Host已发布的服务端纯数据，不在客户端跨线程读取游戏对象。 */
    public void observeServerPosition(String observedEpisode,int observedDimension,long sequence,double px,double py,double pz){
        checkThread();
        if(episode==null||!episode.equals(observedEpisode)||dimension!=observedDimension||sequence<=serverSequence
                ||!Double.isFinite(px)||!Double.isFinite(py)||!Double.isFinite(pz)){return;}
        serverSequence=sequence;serverX=px;serverY=py;serverZ=pz;
    }
    /** 原生玩家更新消费按键后的END收尾，不等待服务端事务锁，避免一次沿跨帧重复触发。 */
    public boolean hasElevatorPulse(){checkThread();return elevatorPressed;}
    public void prepareLegacyElevatorInput(){
        checkThread();
        if(!elevatorPressed||!"ELEVATOR_WAIT".equals(phase)){return;}
        try{
            Context current=access.context();observeClient(current);validate(current);
            if(current.player!=initial.player||current.world!=initial.world){throw new IllegalStateException("电梯输入前玩家或世界改变");}
            access.prepareElevatorInput();
        }catch(Exception | LinkageError error){stop("BLOCKED",diagnostic(error));}
    }
    public void releaseElevatorPulse(){
        checkThread();
        if(!elevatorPressed&&!stepInputPressed){return;}
        try{
            if(stepInputPressed){access.movement(0,0);stepInputPressed=false;}
            if(elevatorPressed){access.elevator(0);elevatorPressed=false;}
            ownsForward=false;
        }
        catch(Exception | LinkageError error){stop("BLOCKED",diagnostic(error),true);}
    }
    public Map<String, Object> status() {
        checkThread(); Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("phase", phase); result.put("reason", reason); result.put("episode", episode);
        result.put("movementRetry",movementRetry);
        result.put("dimension", dimension); result.put("x", x); result.put("y", y); result.put("z", z);
        result.put("expanded", visited.size()); result.put("ticks", ticks); result.put("ownsForward", ownsForward);
        result.put("progressSequence",progressSequence);result.put("observationSequence",observationSequence);
        result.put("releaseAttempts", releaseAttempts);
        result.put("ownsMovement",ownsForward);result.put("inputChanges",inputChanges);
        result.put("viewPolicy","PRESERVE");
        result.put("clientPosition",clientObserved?java.util.Arrays.asList(clientX,clientY,clientZ):null);
        result.put("clientGrounded",clientObserved?Boolean.valueOf(clientGrounded):null);
        result.put("serverPosition",serverSequence<0?null:java.util.Arrays.asList(serverX,serverY,serverZ));
        result.put("serverSequence",serverSequence);result.put("elevatorServerSequence",elevatorServerSequence);
        result.put("elevatorTarget",lastElevatorTarget==null?null:java.util.Arrays.asList(lastElevatorTarget[0],lastElevatorTarget[1],lastElevatorTarget[2]));
        return Collections.unmodifiableMap(result);
    }
    private void observeClient(Context current){
        clientObserved=true;clientX=current.x;clientY=current.y;clientZ=current.z;clientGrounded=current.grounded;
    }
    private Cell startingCell(Context current)throws Exception {
        int cx=floor(current.x),cy=floor(current.y),cz=floor(current.z);
        double feet=access.standingHeight(cx,cy,cz);
        if(feet==current.y&&CommonWorkspace.withinRange(cx+.5,cz+.5,rangeOriginX,rangeOriginZ)
                &&!access.partialAt(cx,cy,cz)&&safeBody(current.x,cy,current.z,new HashMap<>())){
            return new Cell(cx,cy,cz,null,feet,false,access.pressurePlate(cx,cy,cz),false);
        }
        // 脚底跨棱时，中心可能已经越过上层，实际仍由脚印内的另一列支撑。
        // 只允许从真实脚底连续走到脚印内的站位，首段仍用原生输入走到中心。
        if(Double.isFinite(access.groundAt(current.x,current.z,current.y))){
            Cell best=null;
            double nearest=Double.POSITIVE_INFINITY;
            for(int bx=floor(current.x-WalkingCollision.HALF_WIDTH);bx<=floor(current.x+WalkingCollision.HALF_WIDTH);bx++){
                for(int bz=floor(current.z-WalkingCollision.HALF_WIDTH);bz<=floor(current.z+WalkingCollision.HALF_WIDTH);bz++){
                    double d=distance(current.x,current.z,bx+.5,bz+.5);
                    if(d>=nearest||!CommonWorkspace.withinRange(bx+.5,bz+.5,rangeOriginX,rangeOriginZ)){continue;}
                    double level=bx==cx&&bz==cz?feet:access.standingHeight(bx,cy,bz);
                    if(!Double.isFinite(level)&&access.partialAt(bx,cy,bz)){level=access.standingHeight(bx,cy+1,bz);}
                    if(!Double.isFinite(level)||Math.abs(level-current.y)>.5
                            ||!naturalConnection(current.x,current.z,current.y,bx,bz,level)){continue;}
                    best=new Cell(bx,floor(level),bz,null,level,true,access.pressurePlate(bx,floor(level),bz),false);
                    nearest=d;
                }
            }
            if(best!=null){return best;}
        }
        throw new RouteObstacle("步行起点未加载或不安全 "+cx+":"+cy+":"+cz);
    }
    private void observeProgress(Context current,Cell target,int maximum){
        String key=phase+":"+target.key();
        double remaining=distance(current.x,current.z,target.x+.5,target.z+.5)+(current.y-target.feet)*(current.y-target.feet);
        if(!key.equals(progressTarget)||remaining<bestDistance-0.000001){
            progressTarget=key;bestDistance=remaining;stalled=0;progressSequence++;movedSinceProgress=false;
        }else if(++stalled>maximum){throw new RouteObstacle("真实角色连续"+maximum+"次新观察未接近下一站点");}
    }
    private void validate(Context current) {
        if (current.player == null || current.world == null || current.dimension != dimension || !current.usable || current.manual
                || !Double.isFinite(current.x) || !Double.isFinite(current.y) || !Double.isFinite(current.z)
                || !Double.isFinite(current.yaw) || !Double.isFinite(current.pitch)) {
            throw new IllegalStateException("界面、暂停、失焦、手动接管或真实玩家状态不允许自动输入");
        }
    }
    private int chooseInput(Context current,Cell next,double velocityX,double velocityZ,boolean approachEdge)throws Exception {
        double radians=Math.toRadians(current.yaw),sin=Math.sin(radians),cos=Math.cos(radians);
        int bestForward=0,bestStrafe=0;double best=Double.POSITIVE_INFINITY;
        double switchingCost=distance(current.x,current.z,next.x+0.5,next.z+0.5)<0.25*0.25?0.003:0.02;
        movementTerrain.clear();
        // 普通草地等已认证支撑采用原版地面惯性估计，只用于选键；真实碰撞、加速和位置由游戏处理。
        for(int forward=-1;forward<=1;forward++){for(int strafe=-1;strafe<=1;strafe++){
            double length=Math.sqrt(forward*forward+strafe*strafe);
            // 仅在临界格近乎静止时排除原地等待，所有方向仍要通过脚印与碰撞检查。
            if(approachEdge&&length==0&&Math.abs(velocityX)+Math.abs(velocityZ)<.025){continue;}
            double ux=length==0?0:(strafe*cos-forward*sin)/length;
            double uz=length==0?0:(forward*cos+strafe*sin)/length;
            // 原版moveFlying会把双轴0.98输入归一化；单轴加速度0.098，双轴归一后为0.1。
            double acceleration=length>1?0.1:length==0?0:0.098;
            double predictedX=current.x+velocityX*GROUND_FRICTION+ux*acceleration;
            double predictedZ=current.z+velocityZ*GROUND_FRICTION+uz*acceleration;
            if(!respectsPressurePlates(predictedX,floor(current.y),predictedZ,next)){continue;}
            if(next.natural){
                if(next.parent!=null&&!insideStep(predictedX,predictedZ,next.parent,next)){continue;}
                if(!Double.isFinite(access.naturalHeight(predictedX,predictedZ,current.y-0.5,current.y+0.5))){continue;}
            }else if(!safeBody(predictedX,floor(current.y),predictedZ,movementTerrain)){continue;}
            double dx=next.x+0.5-current.x-velocityX*COAST_FACTOR-ux*acceleration/(1-GROUND_FRICTION);
            double dz=next.z+0.5-current.z-velocityZ*COAST_FACTOR-uz*acceleration/(1-GROUND_FRICTION);
            double cost=dx*dx+dz*dz+(forward==lastForward && strafe==lastStrafe?0:switchingCost);
            if(cost<best){best=cost;bestForward=forward;bestStrafe=strafe;}
        }}
        if(!Double.isFinite(best)){throw new RouteObstacle("当前移动方向缺少安全实体空间");}
        return (bestForward+1)*3+bestStrafe+1;
    }
    private boolean respectsPressurePlates(double x,int y,double z,Cell next)throws Exception {
        for(int px=floor(x-WalkingCollision.FOOTPRINT);px<=floor(x+WalkingCollision.FOOTPRINT);px++){
            for(int pz=floor(z-WalkingCollision.FOOTPRINT);pz<=floor(z+WalkingCollision.FOOTPRINT);pz++){
                if(access.pressurePlate(px,y,pz)&&!next.allowsPressure(px,y,pz)
                        &&(next.parent==null||!next.parent.allowsPressure(px,y,pz))){return false;}
            }
        }
        return true;
    }
    private boolean safeBody(double px,int height,double pz,Map<String,Boolean> terrain)throws Exception {
        // 一次选键最多检查九个候选，每个候选四个脚印角；缓存仅活到本tick，不缓存未知区块。
        for(int dx=-1;dx<=1;dx+=2){for(int dz=-1;dz<=1;dz+=2){
            int bx=floor(px+dx*0.305),bz=floor(pz+dz*0.305);String key=bx+":"+bz;
            Boolean safe=terrain.get(key);if(safe==null){safe=access.safe(bx,height,bz);terrain.put(key,safe);}
            if(!safe){return false;}
        }}return true;
    }
    private void moveAcrossStep(Context current,boolean first)throws Exception {
        Cell to=stepTarget,from=to.parent;
        double velocityX=first?0:current.x-previousX;
        double velocityZ=first?0:current.z-previousZ;
        previousX=current.x;
        previousZ=current.z;
        // 矮于整格的支撑面不会降低原生跳跃峰值。只在上跳腾空期间补足正常轨迹的空间。
        double upper=Math.max(from.feet,to.feet)+0.5;
        if(to.feet>from.feet&&!current.grounded){upper=Math.max(upper,from.feet+JUMP_RISE_LIMIT);}
        if (!canStep(from,to)){throw new IllegalStateException("台阶通路改变或未安全落地");}
        if (!insideStep(current.x,current.z,from,to)||current.y<Math.min(from.feet,to.feet)-0.05||current.y>upper) {
            displaced(current,"台阶通路改变或未安全落地");return;
        }
        observeProgress(current,to,45);
        if (current.grounded && Math.abs(current.y-to.feet)<=0.05 && stepCentered(current,to)
                && Math.abs(velocityX)+Math.abs(velocityZ)<=0.025) {
            stepTarget=null;
            if (pathIndex<path.size()-1) {pathIndex++;}
            stalled=0;
            lastForward=0;
            lastStrafe=0;
            phase="WALKING";
            reason="台阶已实际落地，继续行走";
            return;
        }
        double radians=Math.toRadians(current.yaw),sin=Math.sin(radians),cos=Math.cos(radians);
        int bestForward=0,bestStrafe=0;
        double best=Double.POSITIVE_INFINITY;
        double friction=current.grounded?GROUND_FRICTION:0.91;
        double coast=current.grounded?COAST_FACTOR:2.8;
        double steer=current.grounded?1/(1-GROUND_FRICTION):3.6;
        for(int forward=-1;forward<=1;forward++){
            for(int strafe=-1;strafe<=1;strafe++){
                double length=Math.hypot(forward,strafe);
                double acceleration=length==0?0:(length>1?1:0.98)*(current.grounded?0.1:0.02);
                double ax=length==0?0:(strafe*cos-forward*sin)*acceleration/length;
                double az=length==0?0:(forward*cos+strafe*sin)*acceleration/length;
                if(!insideStep(current.x+velocityX*friction+ax,current.z+velocityZ*friction+az,from,to)){continue;}
                double dx=to.x+0.5-current.x-velocityX*coast-ax*steer;
                double dz=to.z+0.5-current.z-velocityZ*coast-az*steer;
                double cost=dx*dx+dz*dz+(forward==lastForward&&strafe==lastStrafe?0:0.002);
                if(cost<best){best=cost;bestForward=forward;bestStrafe=strafe;}
            }
        }
        if(!Double.isFinite(best)){throw new RouteObstacle("台阶两格内没有安全移动方向");}
        // 台阶期间每帧只借用一次移动键，跳跃只在第一帧；下一START跳过也不会持续输入。
        ownsForward=true;
        stepInputPressed=true;
        access.stepMovement(bestForward,bestStrafe,first&&to.feet>from.feet);
        lastForward=bestForward;
        lastStrafe=bestStrafe;
    }
    private boolean canStep(Cell from,Cell to)throws Exception {
        return (to.feet<=from.feet||from.feet!=from.y||access.elevatorColor(from.x,from.y,from.z)==null)
                &&access.standingHeight(from.x,from.y,from.z)==from.feet
                &&access.standingHeight(to.x,to.y,to.z)==to.feet
                &&clearStep(from,to.x,to.z,to.feet);
    }
    private boolean clearStep(Cell from,int x,int z,double feet)throws Exception {
        return access.stepClear(from.x,from.feet,from.z,x,feet,z);
    }
    static int stepTop(double from,double to){
        int high=(int)Math.ceil(Math.max(from,to));
        // 同一格内的两个碰撞面也可能需要起跳。按真实脚底高度和头顶轨迹核对两列净空。
        return to>from?Math.max(high+2,floor(from+JUMP_RISE_LIMIT+1.8)):high+1;
    }
    private static boolean stepCentered(Context current,Cell cell) {
        return Math.abs(current.x-cell.x-0.5)<=0.17 && Math.abs(current.z-cell.z-0.5)<=0.17;
    }
    private static boolean insideStep(double px,double pz,Cell from,Cell to){
        return px>=Math.min(from.x,to.x)+0.305 && px<=Math.max(from.x,to.x)+0.695
                && pz>=Math.min(from.z,to.z)+0.305 && pz<=Math.max(from.z,to.z)+0.695;
    }
    private void beginSearch(Context current)throws Exception {
        if(segmented){rangeOriginX=current.x;rangeOriginZ=current.z;}
        start=startingCell(current);
        movedSinceProgress=false;
        path=Collections.emptyList();pathIndex=0;intermediate=false;
        frontier.clear();visited.clear();searchOrder=0;blockedDoor=false;elevatorScan=null;
        boundary=null;unloaded.clear();loadTicks=0;searchLimit=false;goalCheck=0;
        stalled=0;progressTarget="";bestDistance=Double.POSITIVE_INFINITY;
        enqueueCell(start);
    }
    private int floorGap(Cell cell){
        return Math.max(0,Math.max(minGoalY-cell.y,cell.y-maxGoalY));
    }
    private double gap(Cell cell){
        double dx=Math.max(0,Math.max((double)minGoalX-cell.x,(double)cell.x-maxGoalX));
        double dz=Math.max(0,Math.max((double)minGoalZ-cell.z,(double)cell.z-maxGoalZ));
        int dy=floorGap(cell);
        return dx*dx+dy*dy+dz*dz;
    }
    private void markClosest(Cell cell){
        bestGap=gap(cell);closest=new int[]{cell.x,cell.y,cell.z};
        detours.clear();detourNodes=0;
    }
    private void follow(Cell cell,boolean waypoint){
        intermediate=waypoint;
        if(waypoint){
            double remaining=gap(cell);
            if(remaining<bestGap){markClosest(cell);}
            else{
                // 限制无进展时的探索工作量；朝目标推进不累计总路程或总段数。
                detourNodes+=visited.size();
                if(detourNodes>65536){throw new IllegalStateException("反复绕行未找到安全通路");}
                if(!atClosest(start)){
                    for(Cell item=cell;item!=null;item=item.parent){
                        if(atClosest(item)){throw new IllegalStateException("反复绕行未找到安全通路");}
                    }
                }
            }
            // 只记坐标，不把上段路径或地形当作下一段仍然有效的证据。
            if(detours.size()==32){detours.remove(0);}
            detours.add(new int[]{start.x,start.y,start.z});
        }
        x=cell.x;y=cell.y;z=cell.z;targetFeet=cell.feet;
        List<Cell> route=new ArrayList<>();
        for(Cell item=cell;item!=null;item=item.parent){route.add(item);}
        Collections.reverse(route);path=route;pathIndex=0;phase="WALKING";
        reason=waypoint?"沿已加载的安全通路分段行走":"真实角色沿安全通路行走";
    }
    private boolean atClosest(Cell cell){
        return cell.x==closest[0]&&cell.y==closest[1]&&cell.z==closest[2];
    }
    private void rememberBoundary(Cell cell){
        if(cell==start){return;}
        double remaining=gap(cell);
        if(remaining>=bestGap){
            // 长墙可先侧向绕行，但不在相邻窗口间反复折返。
            double stride=distance(cell.x,cell.z,start.x,start.z);
            for(int[] old:detours){
                if(old[1]==cell.y&&distance(cell.x,cell.z,old[0],old[2])<=stride*.8){return;}
            }
        }
        if(boundary==null||remaining<gap(boundary)
                ||remaining==gap(boundary)&&cell.betterThan(boundary)){boundary=cell;}
    }
    private boolean canProbe(Cell from,int bx,int bz)throws Exception {
        if(!CommonWorkspace.withinRange(bx+.5,bz+.5,rangeOriginX,rangeOriginZ)){
            if(segmented){rememberBoundary(from);}
            return false;
        }
        if(segmented&&!access.loaded(bx,from.y,bz)){
            rememberBoundary(from);
            if(from==start){unloaded.add(new int[]{bx,from.y,bz});}
            return false;
        }
        return true;
    }
    private boolean reachable(Object world,double px,double feet,double pz){
        for(TaskConfiguration.Endpoint target:blockTargets){
            if(canReachBlock(world,px,feet+eyeHeight,pz,target.x,target.y,target.z)){continue;}
            if(target.doubleChestAxis==0||!canReachBlock(world,px,feet+eyeHeight,pz,
                    target.x+(target.doubleChestAxis==1?1:0),target.y,target.z+(target.doubleChestAxis==2?1:0))){return false;}
        }
        return true;
    }
    private boolean canReachBlock(Object world,double px,double eye,double pz,int bx,int by,int bz){
        return segmented?InteractionReach.canReachFrom(world,px,eye,pz,reach,bx,by,bz,openingFaces)
                :InteractionReach.visibleFrom(world,px,eye,pz,reach,bx,by,bz);
    }
    private boolean usableGoal(Object world,int[] point)throws Exception {
        if(!goals.contains(new Cell(point[0],point[1],point[2],null).key())){return false;}
        double feet=access.standingHeight(point[0],point[1],point[2]);
        return Double.isFinite(feet)&&reachable(world,point[0]+.5,feet,point[2]+.5);
    }
    private void search(Context current) throws Exception {
        if(loadTicks>0){
            for(int[] point:unloaded){
                if(access.loaded(point[0],point[1],point[2])){beginSearch(current);return;}
            }
            if(++loadTicks>100){throw new IllegalStateException("前方区块尚未加载，导航暂停");}
            return;
        }
        if(elevatorScan!=null){scanElevator();return;}
        // 同一客户端刻内重用同一格的探测；真正迈步或下一刻扩展时重新读取世界。
        Map<String,Double> terrain=new HashMap<>();
        long began = System.nanoTime();
        for (int count = 0; count < 40 && System.nanoTime() - began < 2000000L; count++) {
            if(frontier.isEmpty()){
                // 只在本段已穷尽时逐格核实。若所有授权站位都在眼前且不可站，不再向外漫游。
                if(boundary!=null&&goalCheck<goalPoints.size()){
                    int[] point=goalPoints.get(goalCheck++);
                    if(CommonWorkspace.withinRange(point[0]+.5,point[2]+.5,rangeOriginX,rangeOriginZ)
                            &&access.loaded(point[0],point[1],point[2])
                            &&!usableGoal(current.world,point)){
                        if(goalCheck==goalPoints.size()){
                            throw new NoRoute();
                        }
                        continue;
                    }
                    goalCheck=goalPoints.size();
                }
                if(!unloaded.isEmpty()&&(boundary==null||gap(boundary)>=gap(start))){
                    loadTicks=1;reason="等待前方区块自然加载";return;
                }
                if(boundary!=null){follow(boundary,true);return;}
                if(searchLimit){throw new IllegalStateException("寻路达到4096节点上限");}
                if(blockedDoor){throw new IllegalStateException("有界工作区内没有安全通路，部分门需手动打开");}
                throw new NoRoute();
            }
            Cell cell=frontier.remove();
            if(visited.get(cell.visitKey())!=cell){continue;}
            if(segmented&&!access.loaded(cell.x,cell.y,cell.z)){continue;}
            if(goals.contains(cell.key())&&access.standingHeight(cell.x,cell.y,cell.z)==cell.feet
                    &&reachable(current.world,cell.x+.5,cell.feet,cell.z+.5)){
                follow(cell,false);return;
            }
            // 远处目标只用于指引方向。转层时先保留本窗口内电梯和台阶的搜索机会。
            if(segmented&&gap(start)>24*24&&floorGap(cell)==0&&!cell.pressure
                    &&distance(cell.x,cell.z,start.x,start.z)>=14*14&&gap(cell)<bestGap){
                follow(cell,true);return;
            }
            Integer color=cell.feet==cell.y?access.elevatorColor(cell.x,cell.y,cell.z):null;
            for (int[] offset : DIRECTIONS) {
                int nextX=cell.x+offset[0], nextZ=cell.z+offset[1];
                if(!canProbe(cell,nextX,nextZ)){continue;}
                for(int dy=-1;dy<=1;dy++){
                    int nextY=cell.y+dy;
                    String key=nextX+":"+nextY+":"+nextZ;
                    if(nextY<1||nextY>253){continue;}
                    if(dy==0&&cell.feet==cell.y){
                        Doorway door=access.doorAt(nextX,nextY,nextZ);
                        if(door!=null&&!door.isOpen()&&door.blocks(offset[0],offset[1])){
                            addDoorEdge(cell,nextX,nextZ,offset,door);
                            continue;
                        }
                    }
                    Double feet=terrain.get(key);
                    if(feet==null){feet=access.standingHeight(nextX,nextY,nextZ);terrain.put(key,feet);}
                    if(!Double.isFinite(feet)){continue;}
                    boolean nextPartial=access.partialAt(nextX,nextY,nextZ);
                    boolean partial=nextPartial||access.partialAt(cell.x,cell.y,cell.z);
                    boolean natural=partial&&naturalConnection(cell,nextX,nextZ,feet);
                    if(!natural){
                        double rise=feet-cell.feet;
                        if(rise==0&&partial||Math.abs(rise)>1.0){continue;}
                        if(rise!=0&&(rise>0&&color!=null||!clearStep(cell,nextX,nextZ,feet))){continue;}
                    }
                    boolean pressure=access.pressurePlate(nextX,nextY,nextZ);
                    enqueueCell(new Cell(nextX,nextY,nextZ,cell,feet,natural,pressure,false,
                            nextPartial||feet!=cell.feet));
                }
            }
            if(color!=null&&access.elevatorRange()>0){elevatorScan=new ElevatorScan(cell,color,access.elevatorRange());return;}
        }
    }
    private void addDoorEdge(Cell from,int x,int z,int[] direction,Doorway door)throws Exception {
        if(!door.canOpen()){blockedDoor=true;return;}
        int beyondX=x+direction[0],beyondZ=z+direction[1];
        if(!canProbe(from,beyondX,beyondZ)
                ||!access.doorFloor(x,from.y,z)
                ||access.standingHeight(beyondX,from.y,beyondZ)!=from.feet){return;}
        Cell opening=new Cell(x,from.y,z,from,from.feet,true,access.pressurePlate(x,from.y,z),true);
        opening.opensDoor=door;
        enqueueCell(new Cell(beyondX,from.y,beyondZ,opening,from.feet,true,
                access.pressurePlate(beyondX,from.y,beyondZ),false,access.partialAt(beyondX,from.y,beyondZ)));
    }
    private void enqueueCell(Cell candidate) {
        // 同一落点须保留两种来路。后面若必须登上异形面，较短的已登过路线仍可能胜出。
        if(candidate.uneven){
            Cell flat=visited.get(candidate.key());
            if(flat!=null&&flat.distance<=candidate.distance&&flat.betterThan(candidate)){return;}
        }
        String key=candidate.visitKey();
        Cell prior=visited.get(key);
        if(prior!=null&&!candidate.betterThan(prior)){return;}
        if(prior==null&&visited.size()>=4096){
            if(!segmented){throw new IllegalStateException("寻路达到4096节点上限");}
            // 本段不再增加新节点，仍检查已入队的目标和可达边缘。
            searchLimit=true;return;
        }
        // 水平步只走四邻，门占两步，电梯不改变水平位置。目标外接矩形给出不高估的剩余步数。
        candidate.remaining=Math.max(0,Math.max(minGoalX-candidate.x,candidate.x-maxGoalX))
                +Math.max(0,Math.max(minGoalZ-candidate.z,candidate.z-maxGoalZ));
        candidate.order=searchOrder++;
        visited.put(key,candidate);
        frontier.add(candidate);
    }
    private boolean naturalConnection(Cell from,int toX,int toZ,double toFeet)throws Exception {
        return naturalConnection(from.x+.5,from.z+.5,from.feet,toX,toZ,toFeet);
    }
    private boolean naturalConnection(double x,double z,double feet,int toX,int toZ,double toFeet)throws Exception {
        // 原生上阶只跨每次半格的台面。端点高一格的楼梯仍须经过可站的中间半阶。
        for(int part=1;part<=8;part++){
            double fraction=part/8.0;
            double px=x+(toX+.5-x)*fraction;
            double pz=z+(toZ+.5-z)*fraction;
            feet=access.naturalHeight(px,pz,feet-0.5,feet+0.5);
            if(!Double.isFinite(feet)){return false;}
        }
        return feet==toFeet;
    }
    private void scanElevator()throws Exception {
        // 每tick最多16个高度；遇未知区块、原生禁穿规则或穿块上限即终止该方向。
        for(int count=0;count<16&&elevatorScan!=null;count++){
            ElevatorScan scan=elevatorScan;int height=scan.from.y+scan.direction*scan.offset;
            if(scan.offset>scan.range||height<1||height>253){nextElevatorDirection();continue;}
            scan.offset++;
            Integer color=access.elevatorColor(scan.from.x,height,scan.from.z);
            if(color!=null&&color.equals(scan.color)&&access.safe(scan.from.x,height,scan.from.z)){
                enqueueCell(new Cell(scan.from.x,height,scan.from.z,scan.from,height,false,
                        access.pressurePlate(scan.from.x,height,scan.from.z),false));
                nextElevatorDirection();
            }else{
                int obstruction=access.elevatorObstruction(scan.from.x,height,scan.from.z);
                if(obstruction<0||obstruction>0&&++scan.blocks>access.elevatorMaxBlocks()){nextElevatorDirection();}
            }
        }
    }
    private void nextElevatorDirection(){
        if(elevatorScan.direction>0){elevatorScan.direction=-1;elevatorScan.offset=1;elevatorScan.blocks=0;}
        else{elevatorScan=null;}
    }
    private void beginElevator(Context current,Cell next,double vx,double vz)throws Exception {
        if(!stepCentered(current,next)){
            displaced(current,"尚未站稳电梯中心");return;
        }
        if(Math.abs(vx)+Math.abs(vz)>0.025){ownsForward=true;access.movement(0,0);ownsForward=false;return;}
        Integer source=access.elevatorColor(next.x,floor(current.y),next.z),target=access.elevatorColor(next.x,next.y,next.z);
        if(source==null||!source.equals(target)||!access.safe(next.x,next.y,next.z)){throw new IllegalStateException("电梯颜色、楼层或落点已变化");}
        ownsForward=true;access.movement(0,0);elevatorPressed=true;access.elevator(next.y>current.y?1:-1);
        elevatorTarget=next;elevatorColor=source;elevatorTicks=0;
        lastElevatorTarget=new int[]{next.x,next.y,next.z};
        elevatorServerSequence=serverSequence;
        elevatorObservedSequence=serverSequence;elevatorBestLocal=Math.abs(current.y-next.y);
        elevatorBestServer=serverSequence<0?Double.POSITIVE_INFINITY:Math.abs(serverY-next.y);elevatorGrounded=false;
        phase="ELEVATOR_WAIT";reason=next.y>current.y?"跳跃触发电梯上楼，等待真实到达":"潜行触发电梯下楼，等待真实到达";
    }
    private void waitElevator(Context current)throws Exception {
        if(elevatorPressed){access.elevator(0);elevatorPressed=false;ownsForward=false;}
        double local=Math.abs(current.y-elevatorTarget.y);
        boolean grounded=local<=.25&&current.grounded;
        boolean advanced=local<elevatorBestLocal-.000001||grounded&&!elevatorGrounded;
        if(advanced){elevatorBestLocal=Math.min(local,elevatorBestLocal);elevatorGrounded|=grounded;elevatorTicks=0;progressSequence++;}
        // 没有新服务端样本只表示尚未确认；不能把客户端重复等待当作原生拒绝。
        if(serverSequence>elevatorObservedSequence){
            elevatorObservedSequence=serverSequence;
            double server=Math.abs(serverY-elevatorTarget.y);
            if(server<elevatorBestServer-.000001){elevatorBestServer=server;elevatorTicks=0;progressSequence++;}
            else if(!advanced&&++elevatorTicks>80){throw new IllegalStateException(elevatorTimeout(current));}
        }
        if(Math.abs(current.y-elevatorTarget.y)<=0.25&&current.grounded){
            if(distance(current.x,current.z,elevatorTarget.x+0.5,elevatorTarget.z+0.5)>0.4*0.4
                    ||!elevatorColor.equals(access.elevatorColor(elevatorTarget.x,elevatorTarget.y,elevatorTarget.z))
                    ||!access.safe(elevatorTarget.x,elevatorTarget.y,elevatorTarget.z)){
                throw new IllegalStateException("电梯实际落点不符合已发现楼层");
            }
            // 本地位置可能先于服务端确认；必须见到按键后的同代次新观察，才可走下一段。
            if(serverSequence<=elevatorServerSequence||Math.abs(serverY-elevatorTarget.y)>0.25
                    ||distance(serverX,serverZ,elevatorTarget.x+0.5,elevatorTarget.z+0.5)>0.4*0.4){
                reason="角色已到电梯楼层，等待服务端位置确认";return;
            }
            // 旋转电梯可能由模组改变朝向；助手不写视角，后续按实际朝向选键。
            initial=current;previousX=current.x;previousZ=current.z;stalled=0;
            pathIndex++;phase="WALKING";reason="电梯已真实到达，继续行走";elevatorTarget=null;
        }
    }
    private String elevatorTimeout(Context current){
        String condition=Math.abs(current.y-elevatorTarget.y)>0.25?"本地未到目标层"
                :!current.grounded?"本地尚未落地":"服务端未出现按键后的目标位置";
        // 原生拒绝和确认缺失不可混为一谈；只在终止时格式化最后观测，不重按或放宽到达条件。
        return "电梯未确认到达："+condition+"；目标=("+elevatorTarget.x+","+elevatorTarget.y+","+elevatorTarget.z+")"
                +"；本地="+position(current.x,current.y,current.z)+"/落地="+current.grounded
                +"；服务端="+(serverSequence<0?"未观察":position(serverX,serverY,serverZ))
                +"；服务端序号="+serverSequence+"/"+elevatorServerSequence;
    }
    private static String position(double px,double py,double pz){
        return String.format(java.util.Locale.ROOT,"(%.3f,%.3f,%.3f)",px,py,pz);
    }
    private void stop(String next, String message) {
        stop(next,message,false);
    }
    private void stop(String next,String message,boolean releaseAlreadyFailed) {
        boolean alreadyBlocked = "BLOCKED".equals(phase);
        boolean releaseFailed = releaseAlreadyFailed; String releaseFailure = releaseAlreadyFailed?message:"";
        if (ownsForward && !releaseAlreadyFailed) {
            if (releaseAttempts < Integer.MAX_VALUE) { releaseAttempts++; }
            Throwable failure=null;
            try { access.movement(0,0); }catch(Exception | LinkageError error){failure=error;}
            try { access.elevator(0); }catch(Exception | LinkageError error){if(failure==null){failure=error;}}
            if(failure==null){ownsForward = false;lastForward=0;lastStrafe=0;}
            else {
                // 反射包装异常常没有message；是否失败必须与诊断文本独立判断。
                releaseFailed = true; releaseFailure = diagnostic(failure);
            }
        }
        phase = releaseFailed ? "BLOCKED" : next;
        reason = releaseFailed ? (alreadyBlocked ? reason : "自动前进输入释放失败：" + releaseFailure) : message;
        frontier.clear(); path = Collections.emptyList();elevatorScan=null;elevatorTarget=null;elevatorPressed=elevatorPressed&&ownsForward;
        if(crossedDoor!=null){access.abandonDoor();}
        crossedDoor=null;doorExit=null;doorOpenConfirmed=false;
        stepTarget=null;
        stepInputPressed=stepInputPressed&&ownsForward;
    }
    static String diagnostic(Throwable error) {
        StringBuilder text = new StringBuilder(); Throwable current = error;
        // 最多八层且总长固定上限；损坏或循环cause链也不能拖累每tick。
        for (int depth = 0; depth < 8 && current != null && text.length() < 2048; depth++) {
            if (depth > 0) { appendDiagnostic(text, " <- "); }
            appendDiagnostic(text, current.getClass().getName()); appendDiagnostic(text, ": ");
            appendDiagnostic(text, String.valueOf(current.getMessage())); current = current.getCause();
        }
        return text.toString();
    }
    private static void appendDiagnostic(StringBuilder text, String value) {
        int remaining = 2048 - text.length();
        if (remaining > 0) { text.append(value, 0, Math.min(remaining, value.length())); }
    }
    private void checkThread() { if (Thread.currentThread() != owner) { throw new IllegalStateException("导航只能由创建它的客户端线程访问"); } }
    private static int floor(double value) { return (int)Math.floor(value); }
    private static double distance(double ax, double az, double bx, double bz) { double dx = ax - bx, dz = az - bz; return dx * dx + dz * dz; }
    private static double wrap(double angle){double wrapped=angle%360;return wrapped>180?wrapped-360:wrapped<-180?wrapped+360:wrapped;}
    private static void prepareWalkingInput(Object player)throws ReflectiveOperationException {
        Object sprinting=call(player,new Class<?>[0],new Object[0],"isSprinting","func_70051_ag");
        if(!(sprinting instanceof Boolean)){throw new IllegalStateException("当前疾跑状态无法认证");}
        if(Boolean.TRUE.equals(sprinting)){throw new IllegalStateException("角色正在疾跑，先由玩家停止后再开始普通步行");}
        requireSupportedSpeed(player);
        Field timer=field(player.getClass(),"sprintToggleTimer","field_71156_d");
        if(timer.getType()!=Integer.TYPE || java.lang.reflect.Modifier.isStatic(timer.getModifiers()) || java.lang.reflect.Modifier.isFinal(timer.getModifiers())){
            throw new IllegalStateException("原生双击疾跑计时器字段形状不符");
        }
        // 只在助手即将发移动输入时抑制原版双击计时；不修改速度、motion或玩家已有疾跑状态。
        timer.setInt(player,0);
    }
    private static void requireSupportedSpeed(Object player)throws ReflectiveOperationException {
        Method speed=method(player.getClass(),new Class<?>[0],"getAIMoveSpeed","func_70689_ay");
        if(speed.getReturnType()!=Float.TYPE){throw new IllegalStateException("当前有效步行速度接口形状无法认证");}
        // 本地精确EntityPlayer实现直接读取movementSpeed属性的getAttributeValue，包含药水和装备修饰。
        // 只接受原版0.1f；不把未知接口、修改后的速度或读取失败猜成普通速度，也不改属性来适应模型。
        Object value=speed.invoke(player);
        if(!(value instanceof Float) || Float.compare(((Float)value).floatValue(),0.1f)!=0){
            throw new IllegalStateException("当前移动速度不是已认证的普通步行速度，自动行走已停止");
        }
    }
    private static final class Cell {
        final int x,y,z; final Cell parent;
        final double feet;
        final boolean natural;
        final boolean pressure,uneven;
        final int pressures,doors,distance;
        int remaining;
        Doorway opensDoor;
        long order;
        Cell(int x,int y,int z,Cell parent) { this(x,y,z,parent,y,false); }
        Cell(int x,int y,int z,Cell parent,double feet,boolean natural) {this(x,y,z,parent,feet,natural,false,false);}
        Cell(int x,int y,int z,Cell parent,double feet,boolean natural,boolean pressure,boolean door) {
            this(x,y,z,parent,feet,natural,pressure,door,false);
        }
        Cell(int x,int y,int z,Cell parent,double feet,boolean natural,boolean pressure,boolean door,boolean unevenStep) {
            uneven=unevenStep||parent!=null&&parent.uneven;
            this.x=x;this.y=y;this.z=z;this.parent=parent;this.feet=feet;this.natural=natural;this.pressure=pressure;
            pressures=parent==null?0:parent.pressures+(pressure?1:0);
            doors=parent==null?0:parent.doors+(door?1:0);
            distance=parent==null?0:parent.distance+1;
        }
        // 每段只折算一次，恰好多四步时优先平路。门和压力板仍按原有优先级判断。
        int cost(){return distance+(uneven?FLAT_DETOUR_LIMIT:0);}
        String visitKey(){return uneven?key()+":step":key();}
        boolean betterThan(Cell other){
            if(pressures!=other.pressures){return pressures<other.pressures;}
            if(doors!=other.doors){return doors<other.doors;}
            return cost()!=other.cost()?cost()<other.cost():!uneven&&other.uneven;
        }
        boolean allowsPressure(int px,int py,int pz){return pressure&&px==x&&py==y&&pz==z;}
        String key() { return x+":"+y+":"+z; }
    }
    private static final class ElevatorScan {
        final Cell from;final Integer color;final int range;int direction=1,offset=1,blocks;
        ElevatorScan(Cell from,Integer color,int range){this.from=from;this.color=color;this.range=Math.max(0,Math.min(256,range));}
    }
    static final class Context {
        final Object player, world; final int dimension; final double x, y, z,yaw,pitch; final boolean usable, manual,grounded;
        Context(Object player, Object world, int dimension, double x, double y, double z, boolean usable, boolean manual) {
            this(player,world,dimension,x,y,z,usable,manual,0,0);
        }
        Context(Object player, Object world, int dimension, double x, double y, double z, boolean usable, boolean manual,double yaw,double pitch) {
            this(player,world,dimension,x,y,z,usable,manual,yaw,pitch,true);
        }
        Context(Object player,Object world,int dimension,double x,double y,double z,boolean usable,boolean manual,double yaw,double pitch,boolean grounded){
            this.player = player; this.world = world; this.dimension = dimension; this.x = x; this.y = y; this.z = z; this.usable = usable; this.manual = manual;
            this.yaw=yaw;this.pitch=pitch;this.grounded=grounded;
        }
    }
    interface Access {
        Context context() throws Exception;
        default boolean loaded(int x,int y,int z)throws Exception{return true;}
        default long observationSequence()throws Exception{return -1;}
        boolean safe(int x, int y, int z) throws Exception;
        default double standingHeight(int x,int y,int z)throws Exception{return safe(x,y,z)?y:Double.NaN;}
        default boolean partialAt(int x,int y,int z)throws Exception{return false;}
        default double groundAt(double x,double z,double feet)throws Exception{return naturalHeight(x,z,feet-.01,feet+.01);}
        default double naturalHeight(double x,double z,double low,double high)throws Exception{return Double.NaN;}
        default boolean pressurePlate(int x,int y,int z)throws Exception{return false;}
        default Doorway doorAt(int x,int y,int z)throws Exception{return null;}
        default boolean doorFloor(int x,int y,int z)throws Exception{return false;}
        default boolean doorOpened(Doorway door)throws Exception{return false;}
        default boolean doorClosed(Doorway door)throws Exception{return false;}
        default void abandonDoor(){ }
        void movement(int forward,int strafe) throws Exception;
        default boolean stepClear(int x,double y,int z,int nextX,double nextY,int nextZ)throws Exception{return false;}
        default void stepMovement(int forward,int strafe,boolean jump)throws Exception {
            if(jump){throw new IllegalStateException("当前没有可用的台阶跳跃绑定");}
            movement(forward,strafe);
        }
        default Integer elevatorColor(int x,int y,int z)throws Exception{return null;}
        default int elevatorRange(){return 0;}
        default int elevatorObstruction(int x,int feetY,int z)throws Exception{return 0;}
        default int elevatorMaxBlocks(){return 0;}
        default void elevator(int direction)throws Exception{if(direction!=0){throw new IllegalStateException("未安装可用电梯输入接口");}}
        default void prepareElevatorInput()throws Exception{ }
    }
    interface Doorway {
        boolean isOpen();
        boolean canOpen();
        boolean blocks(int dx,int dz);
        boolean sameLayout(Doorway other);
    }
    interface DoorControl {
        boolean open(NativeWalkingDoor.Door door)throws Exception;
        boolean close(NativeWalkingDoor.Door door)throws Exception;
        void cancel();
    }

    private static final class NativeDoorway implements Doorway {
        final NativeWalkingDoor.Door door;
        final boolean authorized;
        NativeDoorway(NativeWalkingDoor.Door door,boolean authorized){this.door=door;this.authorized=authorized;}
        @Override public boolean isOpen(){return door.isOpen();}
        @Override public boolean canOpen(){return authorized&&door.canOpen();}
        @Override public boolean blocks(int dx,int dz){return door.blocks(dx,dz);}
        @Override public boolean sameLayout(Doorway other){
            return other instanceof NativeDoorway&&door.sameLayout(((NativeDoorway)other).door);
        }
    }
    private static final class MovementReleaseFailure extends ReflectiveOperationException {
        private static final long serialVersionUID=1L;
        MovementReleaseFailure(Throwable cause){super("移动输入尚未全部释放",cause);}
    }
    // 1.7.10 客户端的 chunkExists 可能恒为真。只在客户端查现有映射，拒绝缺块时返回的 EmptyChunk。
    static final class ClientChunks {
        private final Field remote;
        private final Method chunkAt,empty;
        ClientChunks(Class<?> world)throws ReflectiveOperationException {
            remote=field(world,"isRemote","field_72995_K");
            chunkAt=method(world,new Class<?>[]{int.class,int.class},"getChunkFromChunkCoords","func_72964_e");
            empty=method(chunkAt.getReturnType(),new Class<?>[0],"isEmpty","func_76621_g");
        }
        boolean loaded(Object world,int x,int z)throws ReflectiveOperationException {
            if(!remote.getBoolean(world)){return false;}
            Object chunk=chunkAt.invoke(world,x>>4,z>>4);
            return chunk!=null&&Boolean.FALSE.equals(empty.invoke(chunk));
        }
    }
    private static final ClassValue<StandingMethods> TERRAIN_METHODS=new ClassValue<StandingMethods>() {
        @Override protected StandingMethods computeValue(Class<?> world){
            try{return new StandingMethods(world);}
            catch(ReflectiveOperationException error){throw new IllegalStateException("无法识别地形接口",error);}
        }
    };
    private static final class StandingMethods {
        final ClientChunks chunks;
        final Field air,registry,slipperiness,minX,minY,minZ,maxX,maxY,maxZ;
        final Field stairModel,chiselSlabModel;
        final Method loaded,blockAt,name,normal,collision,addCollision,createBox,stateBounds,material,liquid,tileAt;
        final Class<?> blockType,stairs,slab,chiselSlab,falling,plateType,doorType,gtBlock,gtTile,gtBase;
        final List<Method> motionHooks;
        private final ClassValue<Boolean> unsafeBlocks=new ClassValue<Boolean>() {
            @Override protected Boolean computeValue(Class<?> type) {
                for(Class<?> current=type;current!=null;current=current.getSuperclass()){
                    String name=current.getName();
                    if(hasExternalSpeedEffect(name)||unsafeTerrainType(name)){return true;}
                }
                return false;
            }
        };
        private final ClassValue<Class<?>> floorClasses=new ClassValue<Class<?>>() {
            @Override protected Class<?> computeValue(Class<?> type) {
                try {
                    if(falling.isAssignableFrom(type)||unsafeBlocks.get(type)){return Void.class;}
                    Class<?> shape=stairs.isAssignableFrom(type)?stairs:slab.isAssignableFrom(type)?slab
                            :type==chiselSlab?chiselSlab:blockType;
                    if(owner(type,addCollision)!=shape||owner(type,collision)!=blockType){return Void.class;}
                    Class<?> boundsOwner=owner(type,stateBounds);
                    if(boundsOwner!=blockType&&boundsOwner!=shape){return Void.class;}
                    for(Method hook:motionHooks){
                        Class<?> declared=owner(type,hook);
                        if(declared!=blockType&&declared!=shape){return Void.class;}
                    }
                    return shape;
                }catch(NoSuchMethodException missing){return Void.class;}
            }
        };
        StandingMethods(Class<?> world)throws ReflectiveOperationException {
            ClassLoader loader=world.getClassLoader();
            Class<?> block=Class.forName("net.minecraft.block.Block",false,loader);
            blockType=block;
            stairs=Class.forName("net.minecraft.block.BlockStairs",false,loader);
            slab=Class.forName("net.minecraft.block.BlockSlab",false,loader);
            chiselSlab=optionalClass(loader,"team.chisel.block.BlockCarvableSlab");
            falling=Class.forName("net.minecraft.block.BlockFalling",false,loader);
            plateType=Class.forName("net.minecraft.block.BlockBasePressurePlate",false,loader);
            doorType=Class.forName("net.minecraft.block.BlockDoor",false,loader);
            gtBlock=optionalClass(loader,"gregtech.common.blocks.BlockMachines");
            gtTile=optionalClass(loader,"gregtech.api.interfaces.tileentity.IGregTechTileEntity");
            gtBase=optionalClass(loader,"gregtech.api.metatileentity.CommonMetaTileEntity");
            stairModel=field(stairs,"modelBlock","field_150149_b");
            chiselSlabModel=chiselSlab==null?null:field(chiselSlab,"master");
            Class<?>[] xyz={int.class,int.class,int.class};
            chunks=new ClientChunks(world);
            loaded=method(world,xyz,"blockExists","func_72899_e");
            blockAt=method(world,xyz,"getBlock","func_147439_a");
            tileAt=method(world,xyz,"getTileEntity","func_147438_o");
            air=field(Class.forName("net.minecraft.init.Blocks",false,loader),"air","field_150350_a");
            registry=field(block,"blockRegistry","field_149771_c");
            name=method(registry.getType(),new Class<?>[]{Object.class},"getNameForObject","func_148750_c");
            normal=method(block,new Class<?>[0],"isNormalCube","func_149721_r");
            slipperiness=field(block,"slipperiness","field_149765_K");
            material=method(block,new Class<?>[0],"getMaterial","func_149688_o");
            liquid=method(material.getReturnType(),new Class<?>[0],"isLiquid","func_76224_d");
            Class<?> worldType=Class.forName("net.minecraft.world.World",false,loader);
            collision=method(block,new Class<?>[]{worldType,int.class,int.class,int.class},
                    "getCollisionBoundingBoxFromPool","func_149668_a");
            Class<?> box=collision.getReturnType();
            Class<?> entity=Class.forName("net.minecraft.entity.Entity",false,loader);
            Class<?> vec=Class.forName("net.minecraft.util.Vec3",false,loader);
            Class<?> blockAccess=Class.forName("net.minecraft.world.IBlockAccess",false,loader);
            stateBounds=method(block,new Class<?>[]{blockAccess,int.class,int.class,int.class},
                    "setBlockBoundsBasedOnState","func_149719_a");
            addCollision=method(block,new Class<?>[]{worldType,int.class,int.class,int.class,box,List.class,entity},
                    "addCollisionBoxesToList","func_149743_a");
            createBox=method(box,new Class<?>[]{double.class,double.class,double.class,double.class,double.class,double.class},
                    "getBoundingBox","func_72330_a");
            Class<?>[] atEntity={worldType,int.class,int.class,int.class,entity};
            motionHooks=java.util.Arrays.asList(method(block,atEntity,"onEntityWalking","func_149724_b"),
                    method(block,atEntity,"onEntityCollidedWithBlock","func_149670_a"),
                    method(block,new Class<?>[]{worldType,int.class,int.class,int.class,entity,vec},
                            "velocityToAddToEntity","func_149640_a"),
                    method(block,new Class<?>[]{worldType,int.class,int.class,int.class,entity,float.class},
                            "onFallenUpon","func_149746_a"));
            minX=field(box,"minX","field_72340_a");minY=field(box,"minY","field_72338_b");minZ=field(box,"minZ","field_72339_c");
            maxX=field(box,"maxX","field_72336_d");maxY=field(box,"maxY","field_72337_e");maxZ=field(box,"maxZ","field_72334_f");
        }

        private static Class<?> owner(Class<?> type,Method base)throws NoSuchMethodException {
            return method(type,base.getParameterTypes(),base.getName()).getDeclaringClass();
        }
        private static Class<?> optionalClass(ClassLoader loader,String name){
            try{return Class.forName(name,false,loader);}
            catch(ClassNotFoundException|LinkageError unavailable){return null;}
        }
        boolean partial(Object support)throws ReflectiveOperationException {
            if(support==null||slipperiness.getFloat(support)!=0.6f){return false;}
            Class<?> shape=floorClasses.get(support.getClass());
            if(shape==slab){return true;}
            Field modelField=shape==stairs?stairModel:shape==chiselSlab?chiselSlabModel:null;
            if(modelField==null){return false;}
            Object model=modelField.get(support);
            return model!=null&&slipperiness.getFloat(model)==0.6f
                    &&floorClasses.get(model.getClass())==blockType;
        }
        boolean pressurePlate(Object block){
            if(block==null){return false;}
            if(plateType.isInstance(block)){return true;}
            for(Class<?> type=block.getClass();type!=null;type=type.getSuperclass()){
                if(isPackPressurePlate(type.getName())){return true;}
            }
            return false;
        }
        boolean blocksWalking(Object block)throws ReflectiveOperationException {
            return unsafeBlocks.get(block.getClass())||Boolean.TRUE.equals(liquid.invoke(material.invoke(block)));
        }
        boolean fullFloor(Object world,Object block,int x,int y,int z)throws ReflectiveOperationException {
            if(block==null||block==air.get(null)||slipperiness.getFloat(block)!=0.6f){return false;}
            String id=String.valueOf(name.invoke(registry.get(null),block));
            if(isKnownWalkingSurface(id)||OpenBlocksElevatorAccess.isElevatorSupport(block)){
                return Boolean.TRUE.equals(normal.invoke(block));
            }
            if(floorClasses.get(block.getClass())!=blockType){return false;}
            Object box=collision.invoke(block,world,x,y,z);
            return box!=null&&fullFloorBounds(x,y,z,minX.getDouble(box),minY.getDouble(box),minZ.getDouble(box),
                    maxX.getDouble(box),maxY.getDouble(box),maxZ.getDouble(box));
        }
        List<WalkingCollision.Box> shapeBoxes(Object world,Object block,int x,int y,int z,Object player)
                throws ReflectiveOperationException {
            // 原生楼梯拐角、机器面板等可查询邻格。边界未加载时不调用方块的几何回调。
            for(int dx=-1;dx<=1;dx++){
                for(int dz=-1;dz<=1;dz++){
                    if(!Boolean.TRUE.equals(loaded.invoke(world,x+dx,y,z+dz))||!chunks.loaded(world,x+dx,z+dz)){return null;}
                }
            }
            List<Object> raw=new ArrayList<>();
            Object bounds=createBox.invoke(null,x-0.01,y-0.01,z-0.01,x+1.01,y+2.01,z+1.01);
            addCollision.invoke(block,world,x,y,z,bounds,raw,player);
            if(raw.size()>16){return null;}
            boolean knownPartial=partial(block);
            boolean topSafe=knownPartial||ordinaryFooting(block.getClass());
            boolean support=slipperiness.getFloat(block)==0.6f&&topSafe;
            boolean clearContact=knownPartial||topSafe&&ordinaryContact(world,block,x,y,z);
            List<WalkingCollision.Box> result=new ArrayList<>();
            for(Object box:raw){
                double top=maxY.getDouble(box);
                // 身体仍处在功能方块所在格时，未知的实体接触回调可能改变速度或造成伤害。
                boolean stableTop=support&&(top==y+1.0||clearContact);
                WalkingCollision.Box piece=new WalkingCollision.Box(minX.getDouble(box),minY.getDouble(box),minZ.getDouble(box),
                        maxX.getDouble(box),top,maxZ.getDouble(box),stableTop&&top<=y+1.0);
                if(!piece.insideColumn(x,y,z)){return null;}
                result.add(piece);
            }
            // 原生实体接触按占用方块格触发，有些细管的伤害范围超过碰撞盒。
            if(!clearContact){result.add(new WalkingCollision.Box(x,y,z,x+1.0,y+1.0,z+1.0,false));}
            return result;
        }
        private boolean ordinaryFooting(Class<?> type)throws NoSuchMethodException {
            for(int index=0;index<motionHooks.size();index++){
                if(index!=1&&owner(type,motionHooks.get(index))!=blockType){return false;}
            }
            return true;
        }
        private boolean ordinaryContact(Object world,Object block,int x,int y,int z)throws ReflectiveOperationException {
            Class<?> type=block.getClass();
            Method contact=motionHooks.get(1);
            Class<?> declaration=owner(type,contact);
            if(declaration==blockType){return true;}
            if(declaration!=gtBlock||gtTile==null||gtBase==null){return false;}
            Object tile=tileAt.invoke(world,x,y,z);
            if(!gtTile.isInstance(tile)||!Boolean.TRUE.equals(gtTile.getMethod("canAccessData").invoke(tile))){return false;}
            Object meta=gtTile.getMethod("getMetaTileEntity").invoke(tile);
            if(meta==null){return false;}
            // 普通 GT 元实体共用空接触回调。电缆和温度管覆写该回调，保持整格避让。
            return meta.getClass().getMethod("onEntityCollidedWithBlock",contact.getParameterTypes()).getDeclaringClass()==gtBase;
        }
    }
    static boolean fullFloorBounds(int x,int y,int z,double minX,double minY,double minZ,double maxX,double maxY,double maxZ) {
        return minX==x&&minY==y&&minZ==z&&maxX==x+1.0&&maxY==y+1.0&&maxZ==z+1.0;
    }

    static boolean hasExternalSpeedEffect(String type) {
        // 这些 Chisel 类型通过玩家刻事件改变速度，普通方块摩擦和踩踏回调检测不到。
        switch(type){
            case "team.chisel.block.BlockConcrete":
            case "team.chisel.block.BlockCarvableConcreteStairs":
            case "team.chisel.block.BlockCarvableConcreteSlab":
                return true;
            default:
                return false;
        }
    }

    static boolean unsafeTerrainType(String type) {
        switch(type){
            case "net.minecraft.block.BlockFire":
            case "net.minecraft.block.BlockCactus":
            case "net.minecraft.block.BlockWeb":
            case "net.minecraft.block.BlockSoulSand":
            case "net.minecraft.block.BlockPortal":
            case "net.minecraft.block.BlockEndPortal":
                return true;
            default:
                return false;
        }
    }

    static boolean isPackPressurePlate(String type) {
        return "com.carpentersblocks.block.BlockCarpentersPressurePlate".equals(type)
                ||"com.emoniph.witchery.brewing.BlockPressurePlateBase".equals(type);
    }

    // 选操作点和逐步导航共用支撑判定。混凝土沿用原版完整碰撞与普通摩擦。
    static boolean isKnownWalkingSurface(String blockName) {
        switch (blockName) {
            case "minecraft:grass":
            case "minecraft:dirt":
            case "minecraft:stone":
            case "minecraft:cobblestone":
            case "minecraft:planks":
            case "minecraft:iron_block":
            case "minecraft:quartz_block":
            case "minecraft:stonebrick":
            case "minecraft:brick_block":
            case "minecraft:sandstone":
            case "minecraft:bedrock":
            case "etfuturum:concrete":
                return true;
            default:
                return false;
        }
    }

    private static final class ReflectiveAccess implements Access {
        private final Object minecraft;
        private final Class<?> displayClass;
        private Object currentPlayer, currentWorld;
        private OpenBlocksElevatorAccess elevators;
        private Object elevatorWorld;
        private final Map<Object,Boolean> ownedBindings=new java.util.IdentityHashMap<Object,Boolean>();
        private Object verticalPulseBinding,legacyInput;
        private Field legacyInputField;
        private Field nativeStepHeight;
        private boolean legacyInputOwned;
        private java.util.function.BooleanSupplier configurationApproach;
        private DoorControl doorControl;
        private int verticalPulseDirection,verticalPulseCode;
        private final Map<Long,Boolean> liveChunks=new HashMap<>();
        private final Map<String,Object> liveBlocks=new HashMap<>();
        private final Map<String,List<WalkingCollision.Box>> liveShapes=new HashMap<>();
        ReflectiveAccess() throws ReflectiveOperationException {
            this(method(Class.forName("net.minecraft.client.Minecraft"),new Class<?>[0],"getMinecraft","func_71410_x").invoke(null),displayType());
        }
        private ReflectiveAccess(Object minecraft,Class<?> displayClass){this.minecraft=minecraft;this.displayClass=displayClass;}
        private static Class<?> displayType()throws ClassNotFoundException {
            // 当前lwjgl3ify的旧Display反射入口只会抛UnsupportedOperationException；真实焦点状态在lwjglx实现。
            try { return Class.forName("org.lwjglx.opengl.Display"); }
            catch (ClassNotFoundException absent) { return Class.forName("org.lwjgl.opengl.Display"); }
        }
        @Override public Context context() throws ReflectiveOperationException {
            liveChunks.clear();liveBlocks.clear();
            liveShapes.clear();
            currentPlayer = get(minecraft, "thePlayer", "field_71439_g"); currentWorld = get(minecraft, "theWorld", "field_71441_e");
            if (currentPlayer == null || currentWorld == null) { return new Context(null, null, 0, 0, 0, 0, false, false); }
            if(nativeStepHeight==null||!nativeStepHeight.getDeclaringClass().isInstance(currentPlayer)){
                nativeStepHeight=field(currentPlayer.getClass(),"stepHeight","field_70138_W");
            }
            Object screen=get(minecraft,"currentScreen","field_71462_r");
            boolean taskScreen=TaskRunInputLock.owns(screen);
            Object settings = get(minecraft, "gameSettings", "field_71474_y"); boolean manual = false;
            for (String[] names : new String[][] {{"keyBindForward", "field_74351_w"}, {"keyBindBack", "field_74368_y"}, {"keyBindLeft", "field_74370_x"}, {"keyBindRight", "field_74366_z"}, {"keyBindJump", "field_74314_A"}, {"keyBindSneak", "field_74311_E"}, {"keyBindSprint", "field_151444_V"}, {"keyBindAttack", "field_74312_F"}, {"keyBindUseItem", "field_74313_G"}}) {
                if (!taskScreen&&physical(get(settings, names))) { manual = true; }
            }
            float yaw = ((Number)get(currentPlayer, "rotationYaw", "field_70177_z")).floatValue();
            float pitch = ((Number)get(currentPlayer, "rotationPitch", "field_70125_A")).floatValue();
            if(!manual){
                if(Boolean.TRUE.equals(call(currentPlayer,new Class<?>[0],new Object[0],"isSprinting","func_70051_ag"))){
                    throw new IllegalStateException("角色正在疾跑，先由玩家停止后再开始普通步行");
                }
                requireSupportedSpeed(currentPlayer);
            }
            // 仅授权运行遮罩可以在后台步行。配置导航仍要求原生鼠标捕获和前台焦点。
            boolean worldView=screen==null&&Boolean.TRUE.equals(get(minecraft,"inGameHasFocus","field_71415_G"));
            boolean foreground=!taskScreen&&worldView&&Boolean.TRUE.equals(displayClass.getMethod("isActive").invoke(null));
            boolean paused=Boolean.TRUE.equals(method(minecraft.getClass(),new Class<?>[0],"isGamePaused","func_147113_T").invoke(minecraft));
            boolean usable=BackgroundTaskFocus.mayWalk(taskScreen,TaskRunInputLock.automaticInputAllowed(),
                    configurationApproach!=null,worldView,foreground,paused)
                    && get(currentPlayer, "ridingEntity", "field_70154_o") == null
                    && !Boolean.TRUE.equals(get(currentPlayer, "isDead", "field_70128_L"));
            return new Context(currentPlayer, currentWorld, ((Number)get(currentPlayer, "dimension", "field_71093_bK")).intValue(),
                    number(currentPlayer, "posX", "field_70165_t"), number(get(currentPlayer, "boundingBox", "field_70121_D"), "minY", "field_72338_b"), number(currentPlayer, "posZ", "field_70161_v"), usable, manual,yaw,pitch,
                    Boolean.TRUE.equals(get(currentPlayer,"onGround","field_70122_E")));
        }
        @Override public long observationSequence()throws ReflectiveOperationException {
            return ((Number)get(currentPlayer,"ticksExisted","field_70173_aa")).longValue();
        }
        @Override public boolean loaded(int x,int y,int z)throws ReflectiveOperationException {
            StandingMethods terrain=TERRAIN_METHODS.get(currentWorld.getClass());
            if(y<0||y>255||!Boolean.TRUE.equals(terrain.loaded.invoke(currentWorld,x,y,z))){return false;}
            long key=((long)(x>>4)<<32)|((z>>4)&0xffffffffL);
            Boolean result=liveChunks.get(key);
            if(result==null){result=terrain.chunks.loaded(currentWorld,x,z);liveChunks.put(key,result);}
            return result;
        }
        @Override public boolean safe(int x, int y, int z) throws ReflectiveOperationException {
            if(y<1||y>253){return false;}
            StandingMethods terrain=TERRAIN_METHODS.get(currentWorld.getClass());
            Object air=terrain.air.get(null);
            Object feet=block(terrain,x,y,z);
            return (feet==air||terrain.pressurePlate(feet))&&block(terrain,x,y+1,z)==air
                    &&fullSupport(terrain,x,y-1,z);
        }
        @Override public double standingHeight(int x,int y,int z)throws ReflectiveOperationException {
            if(safe(x,y,z)){return y;}
            return partialAt(x,y,z)?naturalHeight(x+0.5,z+0.5,y,Math.nextDown(y+1.0)):Double.NaN;
        }
        @Override public boolean partialAt(int x,int y,int z)throws ReflectiveOperationException {
            StandingMethods terrain=TERRAIN_METHODS.get(currentWorld.getClass());
            Object feet=block(terrain,x,y,z),floor=block(terrain,x,y-1,z),air=terrain.air.get(null);
            return feet!=null&&feet!=air&&!terrain.pressurePlate(feet)
                    ||floor!=null&&floor!=air&&!fullSupport(terrain,x,y-1,z);
        }
        @Override public boolean pressurePlate(int x,int y,int z)throws ReflectiveOperationException {
            StandingMethods terrain=TERRAIN_METHODS.get(currentWorld.getClass());
            return terrain.pressurePlate(block(terrain,x,y,z));
        }
        @Override public Doorway doorAt(int x,int y,int z)throws ReflectiveOperationException {
            StandingMethods terrain=TERRAIN_METHODS.get(currentWorld.getClass());
            Object block=block(terrain,x,y,z);
            if(block==null||!terrain.doorType.isInstance(block)){return null;}
            NativeWalkingDoor.Door door=NativeWalkingDoor.inspect(currentWorld,x,y,z);
            return door==null?null:new NativeDoorway(door,doorControl!=null);
        }
        @Override public boolean doorFloor(int x,int y,int z)throws ReflectiveOperationException {
            StandingMethods terrain=TERRAIN_METHODS.get(currentWorld.getClass());
            return fullSupport(terrain,x,y-1,z);
        }
        @Override public boolean doorOpened(Doorway door)throws Exception {
            return doorControl!=null&&doorControl.open(((NativeDoorway)door).door);
        }
        @Override public boolean doorClosed(Doorway door)throws Exception {
            return doorControl!=null&&doorControl.close(((NativeDoorway)door).door);
        }
        @Override public void abandonDoor(){if(doorControl!=null){doorControl.cancel();}}
        @Override public double naturalHeight(double x,double z,double low,double high)throws ReflectiveOperationException {
            return heightAt(x,z,low,high,WalkingCollision.FOOTPRINT);
        }
        @Override public double groundAt(double x,double z,double feet)throws ReflectiveOperationException {
            return heightAt(x,z,feet-.01,feet+.01,WalkingCollision.HALF_WIDTH);
        }
        private double heightAt(double x,double z,double low,double high,double radius)throws ReflectiveOperationException {
            float step=nativeStepHeight.getFloat(currentPlayer);
            if(!(step>=0.5f&&step<=0.6f)){return Double.NaN;}
            low=Math.max(1,low);high=Math.min(253,high);
            if(low>high){return Double.NaN;}
            StandingMethods terrain=TERRAIN_METHODS.get(currentWorld.getClass());
            List<WalkingCollision.Box> area=new ArrayList<>();
            for(int bx=floor(x-radius);bx<=floor(x+radius);bx++){
                for(int bz=floor(z-radius);bz<=floor(z+radius);bz++){
                    for(int by=Math.max(0,floor(low)-2);by<=Math.min(255,floor(high+1.8));by++){
                        List<WalkingCollision.Box> boxes=boxes(terrain,bx,by,bz);
                        if(boxes==null){return Double.NaN;}
                        area.addAll(boxes);
                    }
                }
            }
            return WalkingCollision.feet(area,x,z,low,high,radius);
        }
        private Object block(StandingMethods terrain,int x,int y,int z)throws ReflectiveOperationException {
            String key=x+":"+y+":"+z;
            if(!liveBlocks.containsKey(key)){
                Object value=loaded(x,y,z)
                        ?terrain.blockAt.invoke(currentWorld,x,y,z):null;
                liveBlocks.put(key,value);
            }
            return liveBlocks.get(key);
        }
        private List<WalkingCollision.Box> boxes(StandingMethods terrain,int x,int y,int z)throws ReflectiveOperationException {
            String key=x+":"+y+":"+z;
            if(liveShapes.containsKey(key)){return liveShapes.get(key);}
            Object value=block(terrain,x,y,z);
            List<WalkingCollision.Box> result=null;
            if(value==terrain.air.get(null)||terrain.pressurePlate(value)){
                result=Collections.emptyList();
            }else if(value!=null){
                boolean support=terrain.fullFloor(currentWorld,value,x,y,z);
                if(support||terrain.blocksWalking(value)){
                    result=Collections.singletonList(new WalkingCollision.Box(x,y,z,x+1.0,y+1.0,z+1.0,support));
                }else{
                    try{result=terrain.shapeBoxes(currentWorld,value,x,y,z,currentPlayer);}
                    catch(ReflectiveOperationException|RuntimeException|LinkageError unknown){result=null;}
                }
            }
            liveShapes.put(key,result);
            return result;
        }
        private boolean fullSupport(StandingMethods terrain,int x,int y,int z)throws ReflectiveOperationException {
            List<WalkingCollision.Box> found=boxes(terrain,x,y,z);
            if(found==null){return false;}
            for(WalkingCollision.Box box:found){
                if(box.support&&fullFloorBounds(x,y,z,box.minX,box.minY,box.minZ,box.maxX,box.maxY,box.maxZ)){return true;}
            }
            return false;
        }
        @Override public boolean stepClear(int x,double y,int z,int nextX,double nextY,int nextZ)throws ReflectiveOperationException {
            // 起跳和落差时头部会经过比平走更高的格，前后两列均须已加载且净空。
            int high=(int)Math.ceil(Math.max(y,nextY));
            int top=stepTop(y,nextY);
            for(int h=high;h<=top;h++){
                if(!air(x,h,z)||!air(nextX,h,nextZ)){return false;}
            }
            return true;
        }
        private boolean air(int x,int y,int z)throws ReflectiveOperationException {
            StandingMethods terrain=TERRAIN_METHODS.get(currentWorld.getClass());
            return block(terrain,x,y,z)==terrain.air.get(null);
        }
        private OpenBlocksElevatorAccess elevators()throws ReflectiveOperationException {
            if(elevators==null||elevatorWorld!=currentWorld){elevators=new OpenBlocksElevatorAccess(currentWorld);elevatorWorld=currentWorld;}
            return elevators;
        }
        @Override public Integer elevatorColor(int x,int y,int z)throws ReflectiveOperationException{return loaded(x,y,z)?elevators().color(x,y,z):null;}
        @Override public int elevatorRange(){try{return elevators().range();}catch(ReflectiveOperationException error){return 0;}}
        @Override public int elevatorObstruction(int x,int y,int z)throws ReflectiveOperationException{return loaded(x,y,z)?elevators().obstruction(x,y,z):-1;}
        @Override public int elevatorMaxBlocks(){try{return elevators().maxBlocks();}catch(ReflectiveOperationException error){return 0;}}
        @Override public void elevator(int direction)throws ReflectiveOperationException {
            if(direction==0){release();return;}
            Object binding=verticalBinding(direction);
            release();
            press(binding);
            verticalPulseBinding=binding;verticalPulseDirection=direction;
            verticalPulseCode=((Number)call(binding,new Class<?>[0],new Object[0],"getKeyCode","func_151463_i")).intValue();
        }
        @Override public void prepareElevatorInput()throws ReflectiveOperationException {
            Object binding=verticalPulseBinding;
            if(binding==null||legacyInputOwned){return;}
            ClassLoader loader=binding.getClass().getClassLoader();Class<?> combo,manager,modifier;
            try{
                combo=Class.forName("com.blamejared.controlling.keybinding.ComboKeyBinding",false,loader);
                manager=Class.forName("openmods.movement.PlayerMovementManager",false,loader);
                modifier=Class.forName("com.blamejared.controlling.keybinding.KeyModifier",false,loader);
            }catch(ClassNotFoundException absent){return;}
            if(!combo.isInstance(binding)||!Boolean.FALSE.equals(manager.getMethod("isCallbackInjected").invoke(null))){return;}
            Object configured=combo.getMethod("controlling$getKeyModifier").invoke(binding);
            int code=((Number)call(binding,new Class<?>[0],new Object[0],"getKeyCode","func_151463_i")).intValue();
            if(code!=verticalPulseCode){throw new IllegalStateException("电梯按键在本帧内改变");}
            if(!(configured instanceof Enum<?>)||!"NONE".equals(((Enum<?>)configured).name())
                    ||!Boolean.TRUE.equals(modifier.getMethod("isKeyCodeModifier",int.class).invoke(null,code))){return;}
            if(Boolean.TRUE.equals(call(binding,new Class<?>[0],new Object[0],"getIsKeyPressed","func_151470_d"))){return;}
            if(get(minecraft,"thePlayer","field_71439_g")!=currentPlayer
                    ||get(minecraft,"theWorld","field_71441_e")!=currentWorld
                    ||verticalBinding(verticalPulseDirection)!=binding){throw new IllegalStateException("电梯输入对象或绑定已变化");}
            Object screen=get(minecraft,"currentScreen","field_71462_r");
            if(!(configurationApproach==null?TaskRunInputLock.owns(screen):screen==null&&configurationApproach.getAsBoolean())){
                throw new IllegalStateException("电梯原生输入缺少当前运行遮罩或有效的选机租约");
            }
            Object input=get(currentPlayer,"movementInput","field_71158_b");
            Field flag=field(input.getClass(),verticalPulseDirection>0?"jump":"sneak",verticalPulseDirection>0?"field_78901_c":"field_78899_d");
            if(flag.getType()!=Boolean.TYPE||java.lang.reflect.Modifier.isStatic(flag.getModifiers())||java.lang.reflect.Modifier.isFinal(flag.getModifiers())){
                throw new IllegalStateException("原生电梯输入字段形状不符");
            }
            // 精确Controlling主键为Shift等修饰键时会忽略pressed；仅向已启用的原生legacy消费点借一次输入。
            // 原值为true时不取得所有权，避免释放或复原玩家/其它模组的既有输入。
            if(flag.getBoolean(input)){return;}
            legacyInput=input;legacyInputField=flag;legacyInputOwned=true;
            flag.setBoolean(input,true);
        }
        @Override public void stepMovement(int forward,int strafe,boolean jump)throws ReflectiveOperationException {
            Object binding=jump?verticalBinding(1):null;
            movement(forward,strafe);
            if(jump){press(binding);}
        }
        private Object verticalBinding(int direction)throws ReflectiveOperationException {
            Object settings=get(minecraft,"gameSettings","field_71474_y");
            Object binding=get(settings,direction>0?"keyBindJump":"keyBindSneak",direction>0?"field_74314_A":"field_74311_E");
            int code=((Number)call(binding,new Class<?>[0],new Object[0],"getKeyCode","func_151463_i")).intValue();
            if(code==0){throw new IllegalStateException("电梯所需跳跃或潜行键未绑定");}
            for(String[] names:new String[][]{{"keyBindForward","field_74351_w"},{"keyBindBack","field_74368_y"},{"keyBindLeft","field_74370_x"},{"keyBindRight","field_74366_z"},
                    {direction>0?"keyBindSneak":"keyBindJump",direction>0?"field_74311_E":"field_74314_A"}}){
                Object other=get(settings,names);
                if(code==((Number)call(other,new Class<?>[0],new Object[0],"getKeyCode","func_151463_i")).intValue()){
                    throw new IllegalStateException("电梯按键与其它移动绑定冲突");
                }
            }
            return binding;
        }
        private void press(Object binding)throws ReflectiveOperationException {
            ownedBindings.put(binding,Boolean.TRUE);
            field(binding.getClass(),"pressed","field_74513_e").setBoolean(binding,true);
        }
        @Override public void movement(int forward,int strafe) throws ReflectiveOperationException {
            if(forward==0 && strafe==0){release();return;}
            Object settings=get(minecraft,"gameSettings","field_71474_y");
            Object[] bindings={get(settings,"keyBindForward","field_74351_w"),get(settings,"keyBindBack","field_74368_y"),
                    get(settings,"keyBindLeft","field_74370_x"),get(settings,"keyBindRight","field_74366_z")};
            boolean[] pressed={forward>0,forward<0,strafe>0,strafe<0};
            for(int index=0;index<bindings.length;index++){
                Object binding=bindings[index];int code=((Number)call(binding,new Class<?>[0],new Object[0],"getKeyCode","func_151463_i")).intValue();
                if(code==0){throw new IllegalStateException("普通移动键尚未完整绑定");}
                for(int previous=0;previous<index;previous++){
                    int old=((Number)call(bindings[previous],new Class<?>[0],new Object[0],"getKeyCode","func_151463_i")).intValue();
                    if(code==old){throw new IllegalStateException("普通移动键存在重复绑定");}
                }
            }
            prepareWalkingInput(currentPlayer);
            // 组合改变时先完整释放上一组；任一释放失败则不按下新组，下一tick只重试剩余所有权。
            boolean same=true;int requested=0;
            for(int i=0;i<bindings.length;i++){if(pressed[i]){requested++;if(!ownedBindings.containsKey(bindings[i])){same=false;}}}
            if(ownedBindings.size()!=requested){same=false;}
            if(!same){release();}
            for(int i=0;i<bindings.length;i++){if(pressed[i]){
                ownedBindings.put(bindings[i],Boolean.TRUE);
                field(bindings[i].getClass(),"pressed","field_74513_e").setBoolean(bindings[i],true);
            }}
        }
        private void release() throws ReflectiveOperationException {
            Throwable failure=null;
            if(legacyInputOwned){
                try{legacyInputField.setBoolean(legacyInput,false);legacyInputOwned=false;legacyInput=null;legacyInputField=null;}
                catch(ReflectiveOperationException | RuntimeException | LinkageError error){failure=error;}
            }
            for(Object binding:new ArrayList<Object>(ownedBindings.keySet())){
                try{release(binding);}catch(ReflectiveOperationException | RuntimeException | LinkageError error){if(failure==null){failure=error;}}
            }
            if(failure!=null){throw new MovementReleaseFailure(failure);}
            verticalPulseBinding=null;verticalPulseDirection=0;
        }
        private void release(Object binding)throws ReflectiveOperationException {
            // 即使某个绑定释放失败，也保留该所有权，后续tick重试，同时继续释放其它已持有绑定。
            field(binding.getClass(),"pressed","field_74513_e").setBoolean(binding,!TaskRunInputLock.active()&&physical(binding));ownedBindings.remove(binding);
        }
        private static boolean physical(Object binding) throws ReflectiveOperationException {
            int code = ((Number)call(binding, new Class<?>[0], new Object[0], "getKeyCode", "func_151463_i")).intValue();
            if (code > 0 && code < 256) { return Boolean.TRUE.equals(Class.forName("org.lwjgl.input.Keyboard").getMethod("isKeyDown", int.class).invoke(null, code)); }
            if (code >= -100 && code < 0) { return Boolean.TRUE.equals(Class.forName("org.lwjglx.input.Mouse").getMethod("isButtonDown", int.class).invoke(null, code + 100)); }
            return false;
        }
    }
    private static double number(Object target, String... names) throws ReflectiveOperationException { return ((Number)get(target, names)).doubleValue(); }
    private static Object get(Object target, String... names) throws ReflectiveOperationException { return field(target.getClass(), names).get(target); }
    private static Object call(Object target, Class<?>[] types, Object[] args, String... names) throws ReflectiveOperationException { return method(target.getClass(), types, names).invoke(target, args); }
    private static Field field(Class<?> type, String... names) throws NoSuchFieldException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (String name : names) { try { Field result = current.getDeclaredField(name); result.setAccessible(true); return result; } catch (NoSuchFieldException ignored) { /* 继续兼容映射。 */ } }
        }
        throw new NoSuchFieldException(type.getName() + ":" + names[0]);
    }
    private static Method method(Class<?> type, Class<?>[] types, String... names) throws NoSuchMethodException {
        for (String name : names) { try { return type.getMethod(name, types); } catch (NoSuchMethodException ignored) { /* 继续兼容映射。 */ } }
        throw new NoSuchMethodException(type.getName() + ":" + names[0]);
    }
}
