package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class CommonWorkspaceTest {
    private static int assertions;
    public static void main(String[] args) throws Exception {
        List<TaskConfiguration.Endpoint> nearby = Arrays.asList(block(0, 8, 4, 0), block(0, 8, 4, 1));
        int[] selected = CommonWorkspace.select(nearby, 0, 0.5, 4, 0.5, (x,y,z) -> true);
        check(selected[0] == 5 && selected[1] == 4 && selected[2] == 0, "一步余量内优先选择还能触及相邻端口的站位");
        check(CommonWorkspace.withinReach(nearby,0,selected[0]+0.5,selected[1],selected[2]+0.5), "共同点通过真实到达距离复核");
        check(!CommonWorkspace.withinReach(nearby,0,0.5,4,0.5), "远处角色不能授权操作");
        check(!CommonWorkspace.withinReach(nearby,1,8.5,4,0.5), "跨维度拒绝");
        check(!CommonWorkspace.withinReach(nearby,0,Double.NaN,4,0), "NaN位置拒绝");
        check(!CommonWorkspace.withinReach(nearby,0,0,Double.POSITIVE_INFINITY,0), "无限位置拒绝");
        check(!CommonWorkspace.withinReach(Collections.<TaskConfiguration.Endpoint>emptyList(),0,0,4,0), "空配置不产生到达授权");
        List<TaskConfiguration.Endpoint> one=Collections.singletonList(block(0,0,4,0));
        check(CommonWorkspace.withinReach(one,0,5.5,3,0.5), "眼睛到近面正好4.5格可触及");
        check(!CommonWorkspace.withinReach(one,0,5.50001,3,0.5), "超过可触及距离拒绝");
        check(CommonWorkspace.candidates(one,0,6.5,3,.5,5.5,1.62,true).get(0)[0]==6,
                "扩展原生范围可以选择原先被排除的最近站位");
        check(CommonWorkspace.candidates(one,0,6.5,3,.5,2.5,1.62,true).get(0)[0]==3,
                "缩短原生范围时不沿用旧站位");
        rejected(()->CommonWorkspace.candidates(one,0,6.5,3,.5,Double.NaN,1.62,true),"范围未知不授权");
        rejected(()->CommonWorkspace.candidates(one,0,6.5,3,.5,4.5,Double.NaN,true),"眼高未知不授权");
        check(!CommonWorkspace.withinReach(Arrays.asList(one.get(0),TaskConfiguration.Endpoint.block("other",0,0,4,0,"minecraft-chest",1,0,-1)),0,0,4,0), "混合世界无到达授权");
        rejected(() -> CommonWorkspace.select(nearby,0,Double.NaN,4,0,(x,y,z)->true), "非有限起点拒绝");
        rejected(() -> CommonWorkspace.select(nearby,0,0,4,0,(x,y,z)->false), "未知或不安全地形拒绝");
        rejected(() -> CommonWorkspace.select(Arrays.asList(block(0,0,4,0),block(0,11,4,0)),0,0,4,0,(x,y,z)->true), "分离站点拒绝");
        rejected(() -> CommonWorkspace.select(Arrays.asList(block(0,8,4,0),block(1,8,4,0)),0,0,4,0,(x,y,z)->true), "混合维度拒绝");
        int[] upstairs=CommonWorkspace.select(Collections.singletonList(block(0,0,12,0)),0,0.5,4,0.5,(x,y,z)->y==12);
        check(upstairs[1]==12,"目标楼层共同点不再强制玩家当前高度，导航另确认电梯通路");
        int[] highMachine=CommonWorkspace.select(Collections.singletonList(block(0,0,14,0)),0,0.5,4,0.5,(x,y,z)->y==12);
        check(highMachine[1]==12,"跨层高两格机器仍可选择实际可触及的楼层");
        rejected(() -> CommonWorkspace.select(Arrays.asList(block(0,0,4,0),block(0,0,15,0)),0,0.5,4,0.5,(x,y,z)->true),"不同楼层无法同处触及的多站点仍拒绝");
        rejected(() -> CommonWorkspace.select(Arrays.asList(block(0,40,4,0)),0,0,4,0,(x,y,z)->true), "工作区范围外拒绝");
        rejected(() -> CommonWorkspace.select(nearby,0,0,4,0,(x,y,z)->{throw new Exception("unknown");}), "地形读取失败不当作空气");
        int[] alias = CommonWorkspace.select(Arrays.asList(nearby.get(0),nearby.get(1),nearby.get(0)),0,0.5,4,0.5,(x,y,z)->true);
        check(Arrays.equals(selected,alias), "同箱别名不改变共同点");
        final int[] calls = {0};
        CommonWorkspace.select(nearby,0,0.5,4,0.5,(x,y,z)->{calls[0]++;return true;});
        check(calls[0] <= 49,"近邻站位查询不遍历全部候选");
        int[] edge=CommonWorkspace.select(Collections.singletonList(block(0,24,4,0)),0,0.5,4,0.5,(x,y,z)->true);
        check(edge[0] <= 24,"边界候选保持起点24格工作区内");
        rejected(() -> CommonWorkspace.select(one,0,Double.MAX_VALUE,4,0,(x,y,z)->true), "有限但整数范围外位置拒绝");
        rejected(() -> CommonWorkspace.select(Collections.singletonList(block(0,24,4,24)),0,0.5,4,0.5,(x,y,z)->true), "对角候选不能超出真实起点水平24格导航半径");
        CommonWorkspace.validateTour(Arrays.asList(block(0,25,1,0),block(0,24,253,24)),0,0.5,4,0.5);
        rejected(() -> CommonWorkspace.validateTour(one,0,Double.NaN,4,0.5),"巡回起点非有限拒绝");
        rejected(() -> CommonWorkspace.validateTour(Arrays.asList(block(0,5000,0,0)),0,0.5,4,0.5),"巡回站点过低拒绝");
        rejected(() -> CommonWorkspace.validateTour(Arrays.asList(block(0,5000,254,0)),0,0.5,4,0.5),"巡回站点过高拒绝");
        check(!CommonWorkspace.withinReach(Collections.singletonList(block(0,5000,254,0)),0,5000.5,253,0.5),
                "近距快路径不能放行无效楼层");
        rejected(() -> CommonWorkspace.validateTour(Arrays.asList(block(0,Integer.MAX_VALUE,4,0)),0,0.5,4,0.5),"巡回坐标溢出风险拒绝");
        rejected(() -> CommonWorkspace.validateTour(Arrays.asList(one.get(0),TaskConfiguration.Endpoint.block(
                "other",0,8000,4,0,"minecraft-chest",1,0,-1)),0,0.5,4,0.5),"巡回混合世界拒绝");
        rejected(() -> CommonWorkspace.validateTour(Arrays.asList(block(1,0,4,0)),0,0.5,4,0.5),"巡回跨维度拒绝");
        List<TaskConfiguration.Endpoint> crossing=Arrays.asList(block(0,8000,4,9000),
                TaskConfiguration.Endpoint.doubleChest("world",0,-8000,14,-9000,1,0));
        CommonWorkspace.validateTour(crossing,0,0.5,4,0.5);
        List<TaskConfiguration.Endpoint> chest=Collections.singletonList(crossing.get(1));
        List<int[]> returnGoals=CommonWorkspace.candidates(chest,0,8000.5,4,9000.5,0.5,0.5);
        check(!returnGoals.isEmpty()&&returnGoals.size()<=11*11*11&&returnGoals.stream().allMatch(point->
                CommonWorkspace.withinReach(chest,0,point[0]+0.5,point[1],point[2]+0.5)),
                "跨越远处两站时只枚举目标附近且能触及双箱的站位");
        check(CommonWorkspace.withinReach(chest,0,-8003.5,14,-8999.5),"触及双箱任一半即可到站");
        check(!CommonWorkspace.withinReach(chest,0,-8005.5,14,-8999.5),"两半均不可触及时不能到站");
        rejected(() -> CommonWorkspace.candidates(crossing,0,0,4,0,0,0),"一次操作仍需同时触及全部站点");
        rejected(() -> CommonWorkspace.candidates(chest,0,0,4,0,Double.NaN,0),"非法任务原点拒绝");
        rejected(() -> CommonWorkspace.candidates(chest,0,Double.POSITIVE_INFINITY,4,0,0,0),"非法当前位置拒绝");
        System.out.println("CommonWorkspaceTest: "+assertions+" assertions passed");
    }
    private static TaskConfiguration.Endpoint block(int dim,int x,int y,int z) {
        return TaskConfiguration.Endpoint.block("world",dim,x,y,z,"minecraft-chest",1,0,-1);
    }
    private interface Checked { void run() throws Exception; }
    private static void rejected(Checked action,String text) throws Exception {
        try { action.run(); throw new AssertionError(text); }
        catch (Exception expected) { assertions++; }
    }
    private static void check(boolean ok,String text) { if(!ok){throw new AssertionError(text);} assertions++; }
}
