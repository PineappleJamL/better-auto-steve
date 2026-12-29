package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 合并绘制不能丢线、扩线或改变重叠边的原归属；视口只保留一份缓存。 */
public final class ConfigurationGraphGeometryCacheTest {
    private static int checks;
    public static void main(String[] args)throws ReflectiveOperationException {
        List<ExecutionPlan.Node> recipes=new ArrayList<ExecutionPlan.Node>();List<Integer> roots=new ArrayList<Integer>();
        for(int i=0;i<32;i++){
            recipes.add(new ExecutionPlan.Node(i,"recipe:"+i,"product:"+i,1,1,Collections.singletonMap("input",1L),
                    Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true));roots.add(i);
        }
        StationBindings bindings=StationBindings.empty(ExecutionPlan.compile("geometry",recipes,roots),"world","episode","00000000-0000-0000-0000-000000000001",0);
        for(int i=0;i<16;i++){bindings=bindings.putStorageContainer(Endpoint.inventory("world",0,i,4,2,27,0,5),27);}
        for(int i=0;i<32;i++){
            bindings=bindings.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(bindings.plan,i),
                    Endpoint.inventory("world",0,32+i,4,2,3,0,2),3,java.util.Arrays.asList(0,2),
                    org.betterautosteve.task.MachineInputConfiguration.empty(bindings.plan,i).assign(0,"input"),Collections.singleton(2));
        }
        LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from(bindings);
        ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(graph,1200,4000,2);
        Method visible=ConfigurationGraphLayout.class.getDeclaredMethod("visibleEdgeSegments");
        List<ConfigurationGraphLayout.Segment> first=segments(visible,layout);
        check(first==segments(visible,layout),"静止帧复用同一裁剪几何，不重新分配全部连线");
        List<ConfigurationGraphLayout.Segment> original=original(graph,layout);
        check(first.size()<original.size()/4,"密集仓储连线合并同轴重叠，绘制调用量不随重复边放大");
        sameCoverage(original,first);sameCoverage(first,original);
        hitMatches(graph,layout);
        try{first.clear();throw new AssertionError("mutable geometry");}catch(UnsupportedOperationException expected){checks++;}
        layout.pan(0,0);layout.pan(Double.NaN,2);layout.zoomAt(layout.detailRect.x,layout.detailRect.y,120);
        check(first==segments(visible,layout),"无效操作和视口外滚轮不丢有效缓存");
        layout.pan(-140,-100);
        List<ConfigurationGraphLayout.Segment> moved=segments(visible,layout);
        check(moved!=first&&moved==segments(visible,layout),"有效平移只替换当前视口缓存");
        sameCoverage(original(graph,layout),moved);sameCoverage(moved,original(graph,layout));hitMatches(graph,layout);
        layout.zoomAt(layout.graphRect.x+100,layout.graphRect.y+100,120);
        List<ConfigurationGraphLayout.Segment> zoomed=segments(visible,layout);
        check(zoomed!=moved&&zoomed==segments(visible,layout),"锚点缩放替换缓存后静止帧复用");
        sameCoverage(original(graph,layout),zoomed);sameCoverage(zoomed,original(graph,layout));hitMatches(graph,layout);
        layout.pan(1000000,1000000);
        check(segments(visible,layout).isEmpty(),"完全离屏不提交绘制线段");
        ConfigurationGraphLayout tiny=ConfigurationGraphLayout.create(graph,200,100,2);
        check(segments(visible,tiny).isEmpty(),"不可用视口不提交绘制线段");
        System.out.println("ConfigurationGraphGeometryCacheTest: "+checks+" checks; dense edges="+graph.edges.size()+", original segments="+original.size()+", merged segments="+first.size());
    }
    @SuppressWarnings("unchecked")
    private static List<ConfigurationGraphLayout.Segment> segments(Method method,ConfigurationGraphLayout layout)throws ReflectiveOperationException {
        return (List<ConfigurationGraphLayout.Segment>)method.invoke(layout);
    }
    private static List<ConfigurationGraphLayout.Segment> original(LogisticsConfigurationGraph graph,ConfigurationGraphLayout layout){
        List<ConfigurationGraphLayout.Segment> result=new ArrayList<ConfigurationGraphLayout.Segment>();
        for(LogisticsConfigurationGraph.Edge edge:graph.edges){result.addAll(layout.edgeSegments(edge));}return result;
    }
    private static void sameCoverage(List<ConfigurationGraphLayout.Segment> expected,List<ConfigurationGraphLayout.Segment> actual){
        for(ConfigurationGraphLayout.Segment segment:expected){
            for(int sample=0;sample<=4;sample++){
                double x=segment.x1+(segment.x2-segment.x1)*sample/4,y=segment.y1+(segment.y2-segment.y1)*sample/4;boolean covered=false;
                for(ConfigurationGraphLayout.Segment candidate:actual){if(candidate.near(x,y,.000001)){covered=true;break;}}
                check(covered,"合并前后线段覆盖完全相同："+x+","+y);
            }
        }
    }
    private static void hitMatches(LogisticsConfigurationGraph graph,ConfigurationGraphLayout layout){
        for(int x=(int)layout.graphRect.x+1;x<layout.graphRect.x+layout.graphRect.width;x+=19){
            for(int y=(int)layout.graphRect.y+1;y<layout.graphRect.y+700;y+=23){
                ConfigurationGraphLayout.Hit expected=legacyHit(graph,layout,x,y),actual=layout.hit(x,y);
                check(expected.kind==actual.kind&&expected.id.equals(actual.id),"缓存命中保节点/红叉优先与原边顺序归属");
            }
        }
    }
    private static ConfigurationGraphLayout.Hit legacyHit(LogisticsConfigurationGraph graph,ConfigurationGraphLayout layout,double x,double y){
        if(!layout.available||!layout.graphRect.contains(x,y)){return new ConfigurationGraphLayout.Hit(ConfigurationGraphLayout.HitKind.NONE,"");}
        for(LogisticsConfigurationGraph.Node node:graph.nodes){
            if(!layout.visible(node)){continue;}
            ConfigurationGraphLayout.Rect remove=layout.deleteRect(node);
            if(remove!=null&&remove.contains(x,y)){return new ConfigurationGraphLayout.Hit(ConfigurationGraphLayout.HitKind.DELETE,node.id);}
            if(layout.nodeRect(node).contains(x,y)){return new ConfigurationGraphLayout.Hit(ConfigurationGraphLayout.HitKind.NODE,node.id);}
        }
        for(LogisticsConfigurationGraph.Edge edge:graph.edges){
            for(ConfigurationGraphLayout.Segment segment:layout.edgeSegments(edge)){
                if(segment.near(x,y,3*layout.uiScale)){return new ConfigurationGraphLayout.Hit(ConfigurationGraphLayout.HitKind.EDGE,edge.id);}
            }
        }
        return new ConfigurationGraphLayout.Hit(ConfigurationGraphLayout.HitKind.NONE,"");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
