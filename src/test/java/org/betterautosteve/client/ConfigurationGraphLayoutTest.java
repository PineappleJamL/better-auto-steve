package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Collections;

public final class ConfigurationGraphLayoutTest {
    private static int checks;
    public static void main(String[] args){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.singletonMap("input",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        StationBindings value=StationBindings.empty(ExecutionPlan.compile("tree",Collections.singletonList(recipe),Collections.singletonList(0)),"world","episode","00000000-0000-0000-0000-000000000001",0);
        value=value.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(value.plan,0),
                org.betterautosteve.task.TaskConfiguration.Endpoint.inventory("world",0,7,4,2,3,0,2),3,
                java.util.Arrays.asList(0,2),org.betterautosteve.task.MachineInputConfiguration.empty(value.plan,0).assign(0,"input"),
                java.util.Collections.singleton(2));
        LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from(value.putStorageContainer(Endpoint.inventory("world",0,1,4,2,27,0,5),27));
        for(int factor:new int[]{1,2}){
            ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(graph,factor==1?1920:960,factor==1?1080:540,factor);
            check(layout.uiScale==1&&layout.addRect.width==64,"GUI缩放交给原生界面坐标");
            LogisticsConfigurationGraph.Node node=graph.node("recipe:0");
            ConfigurationGraphLayout.Rect rect=layout.nodeRect(node);
            check(layout.available&&layout.visible(node),"常用GUI缩放下节点可见");
            hit(layout,rect.x+rect.width/2,rect.y+rect.height/2,ConfigurationGraphLayout.HitKind.NODE,node.id);
            check(layout.deleteRect(node)!=null,"真实节点允许单独删除");
            hit(layout,layout.detailRect.x+10,layout.detailRect.y+10,ConfigurationGraphLayout.HitKind.NONE,"");
            hit(layout,layout.returnRect.x+10,layout.returnRect.y+10,ConfigurationGraphLayout.HitKind.NONE,"");
            hit(layout,Double.NaN,rect.y,ConfigurationGraphLayout.HitKind.NONE,"");
            hit(layout,rect.x,Double.POSITIVE_INFINITY,ConfigurationGraphLayout.HitKind.NONE,"");
            double cx=rect.x+rect.width/2,cy=rect.y+rect.height/2;
            layout.zoomAt(cx,cy,120);
            ConfigurationGraphLayout.Rect zoomed=layout.nodeRect(node);
            close(cx,zoomed.x+zoomed.width/2,"缩放锚点X不漂移");close(cy,zoomed.y+zoomed.height/2,"缩放锚点Y不漂移");
            hit(layout,cx,cy,ConfigurationGraphLayout.HitKind.NODE,node.id);
            layout.pan(12,-7);ConfigurationGraphLayout.Rect moved=layout.nodeRect(node);
            close(zoomed.x+12,moved.x,"平移X与绘制共用坐标");close(zoomed.y-7,moved.y,"平移Y与绘制共用坐标");
            layout.pan(Double.NaN,1);layout.pan(1,Double.NEGATIVE_INFINITY);
            close(moved.x,layout.nodeRect(node).x,"非有限拖动不污染状态");
            for(LogisticsConfigurationGraph.Edge edge:graph.edges){
                for(ConfigurationGraphLayout.Segment segment:layout.edgeSegments(edge)){
                    check(segment.x1>=layout.graphRect.x&&segment.x2<=layout.graphRect.x+layout.graphRect.width
                            &&segment.y1>=layout.graphRect.y&&segment.y2<=layout.graphRect.y+layout.graphRect.height,"连线裁剪不越入详情或返回");
                }
            }
            double old=layout.zoom();layout.zoomAt(layout.detailRect.x+5,layout.detailRect.y+5,120);close(old,layout.zoom(),"详情滚轮不缩放图");
            for(int i=0;i<100;i++){layout.zoomAt(layout.graphRect.x+20,layout.graphRect.y+20,120);}close(2.5,layout.zoom(),"缩放有上限");
            for(int i=0;i<100;i++){layout.zoomAt(layout.graphRect.x+20,layout.graphRect.y+20,-120);}close(.4,layout.zoom(),"缩放有下限");
            layout.pan(1000000000,1000000000);
            check(!layout.visible(node),"移出视口节点不绘制");
            hit(layout,layout.graphRect.x+20,layout.graphRect.y+20,ConfigurationGraphLayout.HitKind.NONE,"");
        }
        Endpoint box=Endpoint.inventory("world",0,1,4,2,27,0,5);
        LogisticsConfigurationGraph populated=LogisticsConfigurationGraph.from(value.putStorageContainer(box,27));
        ConfigurationGraphLayout withSource=ConfigurationGraphLayout.create(populated,960,540,2);
        LogisticsConfigurationGraph.Node source=populated.nodes.get(0);
        ConfigurationGraphLayout.Rect remove=withSource.deleteRect(source),icon=withSource.iconRect(source);
        hit(withSource,remove.x+1,remove.y+1,ConfigurationGraphLayout.HitKind.DELETE,source.id);
        hit(withSource,icon.x+1,icon.y+icon.height-1,ConfigurationGraphLayout.HitKind.NODE,source.id);
        ConfigurationGraphLayout.Rect sourceRect=withSource.nodeRect(source);
        withSource.pan(-sourceRect.width/2,0);
        check(withSource.visible(source),"卡片露在画布内的部分仍然可见");
        hit(withSource,withSource.graphRect.x+1,sourceRect.y+sourceRect.height/2,ConfigurationGraphLayout.HitKind.NODE,source.id);
        hit(withSource,withSource.graphRect.x-1,sourceRect.y+sourceRect.height/2,ConfigurationGraphLayout.HitKind.NONE,"");
        check(java.util.Arrays.equals(ConfigurationGraphLayout.scissorBox(new ConfigurationGraphLayout.Rect(8,34,304,120),2,640,360),
                new int[]{16,52,608,240}),"物理裁剪框按原生缩放和左下原点换算");
        for(int[] size:new int[][]{{320,240},{240,150},{640,160}}){
            ConfigurationGraphLayout narrow=ConfigurationGraphLayout.create(graph,size[0],size[1],1);
            check(narrow.available&&narrow.graphRect==narrow.detailRect,"小窗口图与详情轮流使用全宽");
            check(narrow.graphRect.width==size[0]-16&&narrow.addRect.y+narrow.addRect.height<=narrow.graphRect.y
                    &&narrow.graphRect.y+narrow.graphRect.height<=narrow.returnRect.y,"标题、内容和返回区在小窗口内互不重叠");
            LogisticsConfigurationGraph.Node node=graph.node("recipe:0");
            ConfigurationGraphLayout.Rect rect=narrow.nodeRect(node);
            check(narrow.visible(node),"小窗口首次打开时可看到第一列机器");
            hit(narrow,rect.x+rect.width/2,rect.y+rect.height/2,ConfigurationGraphLayout.HitKind.NODE,node.id);
        }
        ConfigurationGraphLayout normal=ConfigurationGraphLayout.create(graph,960,540,2);
        normal.pan(-30,0);
        ConfigurationGraphLayout.Rect second=normal.nodeRect(graph.nodes.get(1));
        ConfigurationGraphLayout shrunk=ConfigurationGraphLayout.create(graph,320,240,2);
        shrunk.retainViewport(normal);
        close(second.x-normal.graphRect.x,shrunk.nodeRect(graph.nodes.get(1)).x-shrunk.graphRect.x,"缩放窗口保留画布的水平位置");
        close(normal.zoom(),shrunk.zoom(),"缩放窗口保留当前画布缩放倍率");
        check(normal.dropColumn(second.x+second.width/2,second.y+1)==1,"平移后的拖放以当前卡片的位置为准");
        check(normal.dropColumn(normal.graphRect.x-1,second.y+1)==-1,"松手在画布外不会改序");
        LogisticsConfigurationGraph.Edge line=graph.edges.get(0);
        ConfigurationGraphLayout.Segment segment=normal.edgeSegments(line).get(0);
        hit(normal,(segment.x1+segment.x2)/2,segment.y1,ConfigurationGraphLayout.HitKind.EDGE,line.id);
        System.out.println("ConfigurationGraphLayoutTest: "+checks+" checks");
    }
    private static void hit(ConfigurationGraphLayout layout,double x,double y,ConfigurationGraphLayout.HitKind kind,String id){
        ConfigurationGraphLayout.Hit hit=layout.hit(x,y);check(hit.kind==kind&&hit.id.equals(id),"命中必须对应绘制对象："+kind+" "+id+"，实际"+hit.kind+" "+hit.id);
    }
    private static void close(double expected,double actual,String reason){check(Math.abs(expected-actual)<.00001,reason);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
