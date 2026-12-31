package org.betterautosteve.client;

import org.betterautosteve.inventory.InteractionReach;
import org.betterautosteve.task.TaskConfiguration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 共同操作区只使用冻结坐标；地形接口不得读取远处库存或强加载区块。 */
public final class CommonWorkspace {
    public interface Terrain { boolean safe(int x, int y, int z) throws Exception; }
    private CommonWorkspace() { }

    /** 只核冻结站点坐标，不因水平距离拒绝任务，也不在远处读取地形或库存。 */
    public static void validateTour(List<TaskConfiguration.Endpoint> endpoints, int dimension,
            double px, double py, double pz) {
        if (!validPosition(px,py,pz)) { throw new IllegalArgumentException("巡回起点无效"); }
        List<TaskConfiguration.Endpoint> stations = blocks(endpoints,dimension);
        if (stations.isEmpty()) { throw new IllegalArgumentException("巡回缺少同世界同维度站点"); }
        for (TaskConfiguration.Endpoint station : stations) { validateStation(station); }
    }

    private static void validateStation(TaskConfiguration.Endpoint station) {
        if (!validHeight(station.y)) { throw new IllegalArgumentException("巡回站点超出有效楼层范围"); }
        if (!coordinate(station.x)||!coordinate(station.z)) { throw new IllegalArgumentException("巡回站点坐标无效"); }
    }

    public static int[] select(List<TaskConfiguration.Endpoint> endpoints, int dimension,
            double px, double py, double pz, Terrain terrain) throws Exception {
        if(terrain==null){throw new IllegalArgumentException("共同操作区缺少地形接口");}
        List<TaskConfiguration.Endpoint> targets=blocks(endpoints,dimension);
        int[] edge=null;
        double budget=Double.POSITIVE_INFINITY;
        for(int[] point:candidates(endpoints,dimension,px,py,pz)){
            double distance=Math.sqrt(squared(point[0]+.5-px,point[1]-py,point[2]+.5-pz));
            if(distance>budget){break;}
            if(!terrain.safe(point[0],point[1],point[2])){continue;}
            if(spareReach(targets,point[0]+.5,point[1]+1.62,point[2]+.5,4.5)){return point;}
            if(edge==null){edge=point;budget=distance+1;}
        }
        if(edge!=null){return edge;}
        throw new IllegalStateException("无共同操作区：未找到安全且全部站点可触及的站立点");
    }

    static List<int[]> candidates(List<TaskConfiguration.Endpoint> endpoints,int dimension,
            double px,double py,double pz) {
        return candidates(endpoints,dimension,px,py,pz,4.5,1.62,true);
    }

    static List<int[]> candidates(List<TaskConfiguration.Endpoint> endpoints,int dimension,
            double px,double py,double pz,double rangeOriginX,double rangeOriginZ) {
        if (!coordinate(rangeOriginX)||!coordinate(rangeOriginZ)) {
            throw new IllegalArgumentException("巡回起点无效");
        }
        return candidates(endpoints,dimension,px,py,pz,4.5,1.62,false);
    }

    // 配置时仍按当前玩家附近的范围选点。自动任务可分段接近任意已绑定站点。
    static List<int[]> candidates(List<TaskConfiguration.Endpoint> endpoints,int dimension,
            double px,double py,double pz,double reach,double eyeHeight,boolean localOnly) {
        if(!Double.isFinite(reach)||reach<=0||!Double.isFinite(eyeHeight)||eyeHeight<=0||eyeHeight>256){
            throw new IllegalArgumentException("无法取得玩家实际触及距离或眼高");
        }
        if (!validPosition(px,py,pz)) {
            throw new IllegalArgumentException("共同操作区缺少有效真实玩家位置");
        }
        List<TaskConfiguration.Endpoint> blocks = blocks(endpoints, dimension);
        if (blocks.isEmpty()) { throw new IllegalArgumentException("无共同操作区：缺少同世界同维度方块站点"); }
        for (TaskConfiguration.Endpoint endpoint : blocks) {
            validateStation(endpoint);
            if (localOnly&&!withinRange(endpoint.x+0.5,endpoint.z+0.5,px,pz)) {
                throw new IllegalArgumentException("无共同操作区：站点超出本轮冻结24格工作区");
            }
        }
        TaskConfiguration.Endpoint first=blocks.get(0);
        List<int[]> points=new ArrayList<>();
        // 仅用眼睛到方块包围盒初筛。限制离线枚举量，自动任务到站核实际距离和加载状态，配置接近还需核实射线。
        int radius=(int)Math.min(8,Math.floor(reach+.5));
        int lowest=(int)Math.ceil(first.y-eyeHeight-Math.min(8,reach));
        int highest=(int)Math.floor(first.y+1-eyeHeight+Math.min(8,reach));
        for (int height=lowest;height<=highest;height++) {
            if(!validHeight(height)){continue;}
            for (int dx=-radius;dx<=radius+(first.doubleChestAxis==1?1:0);dx++) {
                for (int dz=-radius;dz<=radius+(first.doubleChestAxis==2?1:0);dz++) {
                    long cx=(long)first.x+dx, cz=(long)first.z+dz;
                    if (cx<Integer.MIN_VALUE || cx>Integer.MAX_VALUE || cz<Integer.MIN_VALUE || cz>Integer.MAX_VALUE) { continue; }
                    int x=(int)cx,z=(int)cz;
                    if (localOnly&&!withinRange(x+0.5,z+0.5,px,pz)) { continue; }
                    if (reaches(blocks,x+0.5,height+eyeHeight,z+0.5,reach*reach)) { points.add(new int[]{x,height,z}); }
                }
            }
        }
        if (points.isEmpty()) { throw new IllegalStateException("无共同操作区：没有同时触及全部站点的位置"); }
        points.sort(java.util.Comparator.comparingDouble(point->squared(point[0]+0.5-px,point[1]-py,point[2]+0.5-pz)));
        return points;
    }

    static boolean withinRange(double x,double z,double originX,double originZ){
        return Double.isFinite(x)&&Double.isFinite(z)&&Double.isFinite(originX)&&Double.isFinite(originZ)
                &&squared(x-originX,0,z-originZ)<=576.0;
    }

    static boolean canReach(Object player,List<TaskConfiguration.Endpoint> endpoints,int dimension) {
        List<TaskConfiguration.Endpoint> targets=blocks(endpoints,dimension);
        if(targets.isEmpty()){return false;}
        for(TaskConfiguration.Endpoint target:targets){
            if(!validHeight(target.y)||!InteractionReach.canReach(player,target)){return false;}
        }
        return true;
    }

    /** 离线地形模拟使用的普通站姿几何初筛。运行时按当前玩家的实际眼高和触及范围重新检查。 */
    static boolean withinReach(List<TaskConfiguration.Endpoint> endpoints, int dimension,
            double x, double y, double z) {
        if (!validPosition(x,y,z)) { return false; }
        List<TaskConfiguration.Endpoint> blocks=blocks(endpoints,dimension);
        return !blocks.isEmpty() && reaches(blocks,x,y+1.62,z,4.5*4.5);
    }

    static List<TaskConfiguration.Endpoint> blocks(List<TaskConfiguration.Endpoint> endpoints,int dimension) {
        Map<String,TaskConfiguration.Endpoint> unique=new LinkedHashMap<String,TaskConfiguration.Endpoint>();
        if (endpoints==null || endpoints.isEmpty() || endpoints.size()>TaskConfiguration.MAX_BINDINGS) { return new ArrayList<TaskConfiguration.Endpoint>(); }
        String world=null;
        for (TaskConfiguration.Endpoint endpoint : endpoints) {
            if (endpoint==null || endpoint.dimension!=dimension) { return new ArrayList<TaskConfiguration.Endpoint>(); }
            if (world==null) { world=endpoint.worldKey; }
            if (!world.equals(endpoint.worldKey)) { return new ArrayList<TaskConfiguration.Endpoint>(); }
            if (endpoint.location==TaskConfiguration.Location.BLOCK) {
                unique.put(endpoint.physicalInventoryId(),endpoint);
            }
        }
        return new ArrayList<TaskConfiguration.Endpoint>(unique.values());
    }
    // 连续端口共用站位时尽量给相邻一格留余量。仅用于选点排序，不能拒绝真实可达站位。
    static boolean spareReach(List<TaskConfiguration.Endpoint> targets,double x,double eye,double z,double reach){
        return reach<=1||reaches(targets,x,eye,z,(reach-1)*(reach-1));
    }
    private static boolean reaches(List<TaskConfiguration.Endpoint> endpoints,double x,double y,double z,double limit) {
        for (TaskConfiguration.Endpoint endpoint : endpoints) {
            // 双箱两个方块相邻，按整个箱体到眼睛的最短距离初筛，到站另核触及的箱体是否已加载。
            double dx=gap(x,endpoint.x),dz=gap(z,endpoint.z);
            if(endpoint.doubleChestAxis==1){dx=Math.min(dx,gap(x,endpoint.x+1));}
            if(endpoint.doubleChestAxis==2){dz=Math.min(dz,gap(z,endpoint.z+1));}
            if(!validHeight(endpoint.y)||squared(dx,gap(y,endpoint.y),dz)>limit){return false;}
        }
        return true;
    }
    private static double gap(double at,int block){return Math.max(0,Math.abs(at-(block+.5))-.5);}
    static boolean validPosition(double x,double y,double z) { return coordinate(x)&&coordinate(y)&&coordinate(z); }
    private static boolean validHeight(int y) { return y>=1&&y<=253; }
    private static boolean coordinate(double value) { return value>=Integer.MIN_VALUE+32.0 && value<=Integer.MAX_VALUE-32.0; }
    private static double squared(double x,double y,double z) { return x*x+y*y+z*z; }
}
