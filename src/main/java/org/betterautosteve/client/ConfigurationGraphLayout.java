package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 图配置绘制和命中共享实际GUI坐标。 */
final class ConfigurationGraphLayout {
    private static final int CANVAS_INSET=16,COLUMN_WIDTH=168,NODE_WIDTH=128,NODE_HEIGHT=56;
    static final int SERIAL_RETURN_X=8,SERIAL_RETURN_Y=8,SERIAL_RETURN_WIDTH=124,SERIAL_RETURN_HEIGHT=20;
    enum HitKind { NONE, NODE, DRAG, DELETE, MOVE_UP, MOVE_DOWN, EDGE }
    static final class Hit {final HitKind kind;final String id;Hit(HitKind kind,String id){this.kind=kind;this.id=id;}}
    static final class Rect {
        final double x,y,width,height;
        Rect(double x,double y,double width,double height){this.x=x;this.y=y;this.width=width;this.height=height;}
        boolean contains(double px,double py){return finite(px)&&finite(py)&&px>=x&&py>=y&&px<x+width&&py<y+height;}
        boolean overlaps(Rect other){
            return x<other.x+other.width&&other.x<x+width&&y<other.y+other.height&&other.y<y+height;
        }
        boolean encloses(Rect other){return other.x>=x&&other.y>=y&&other.x+other.width<=x+width&&other.y+other.height<=y+height;}
    }
    static final class Segment {
        final double x1,y1,x2,y2;
        Segment(double x1,double y1,double x2,double y2){this.x1=x1;this.y1=y1;this.x2=x2;this.y2=y2;}
        boolean near(double x,double y,double radius){
            return x>=Math.min(x1,x2)-radius&&x<=Math.max(x1,x2)+radius
                    &&y>=Math.min(y1,y2)-radius&&y<=Math.max(y1,y2)+radius;
        }
    }
    static final class Arrow {
        final double x,y;
        final boolean right;
        Arrow(double x,double y,boolean right){this.x=x;this.y=y;this.right=right;}
    }
    final Rect panelRect,graphRect,detailRect,addRect,returnRect,receiverRect,routeTabRect,detailTabRect,routeTargetRect,routeFooterRect;
    final boolean available,compact,serial;
    final int screenWidth,screenHeight,operationCount;
    final int uiScale=1;
    private final LogisticsConfigurationGraph graph;
    private final Map<String,List<Segment>> edgeGeometry;
    private final List<Segment> drawGeometry;
    private final List<Arrow> edgeArrows;
    private List<Segment> visibleGeometry;
    private List<Arrow> visibleArrows;
    private double panX,panY,zoom=1;

    private ConfigurationGraphLayout(LogisticsConfigurationGraph graph,int width,int height,boolean serial,boolean footer){
        if(graph==null){throw new IllegalArgumentException("缺少配置关系图");}
        this.graph=graph;this.serial=serial;screenWidth=width;screenHeight=height;
        int operations=0;
        if(serial){for(LogisticsConfigurationGraph.Node node:graph.nodes){if(node.kind.operation()){operations++;}}}
        operationCount=operations;
        // Minecraft 已提供逻辑像素。仅约束助手面板，原生槽页和裁剪仍使用真实窗口。
        int detailWidth=serial?264:240,gap=8;
        int splitWidth=(serial?304:280)+detailWidth+3*gap;
        compact=width<splitWidth||height<(serial?228:200);
        if(serial){
            width=Math.min(width,Math.min(compact?480:640,Math.max(compact?320:splitWidth,width-24)));
            height=Math.min(height,Math.min(360,Math.max(240,height-24)));
        }else{
            width=Math.min(width,640);height=Math.min(height,360);
        }
        int left=(screenWidth-width)/2,originY=(screenHeight-height)/2;
        panelRect=new Rect(left+3,originY+3,Math.max(0,width-6),Math.max(0,height-6));
        int splitGraphWidth=width-detailWidth-3*gap;
        int top=serial?88:(compact?34:42);
        int footerY=Math.max(0,height-28);
        int graphWidth=Math.max(0,compact?width-2*gap:splitGraphWidth);
        int bodyHeight=Math.max(0,footerY-top-gap);
        int statusHeight=serial&&footer?20:0,statusGap=statusHeight==0?0:4;
        int graphHeight=serial?Math.max(0,height-top-gap-statusHeight-statusGap):bodyHeight;
        graphRect=new Rect(left+gap,originY+top,graphWidth,graphHeight);
        // 右栏从工具栏同一高度开始。窄窗切换详情时复用整个内容区。
        int extra=serial?26:0;
        double graphRight=graphRect.x+graphWidth;
        detailRect=compact&&!serial?graphRect:new Rect(compact?graphRect.x:graphRight+gap,graphRect.y-extra,
                compact?graphWidth:detailWidth,graphRect.height+extra);
        routeTargetRect=new Rect(left+gap,originY+34,Math.max(0,width-2*gap),20);
        routeFooterRect=new Rect(left+gap,graphRect.y+graphRect.height+statusGap,routeTargetRect.width,statusHeight);
        addRect=new Rect(serial?Math.max(graphRect.x,graphRight-172):graphRect.x,graphRect.y-26,serial?80:64,20);
        receiverRect=new Rect(Math.max(graphRect.x,graphRight-(serial?84:64)),graphRect.y-26,serial?84:64,20);
        returnRect=serial?new Rect(left+SERIAL_RETURN_X,originY+SERIAL_RETURN_Y,
                Math.max(0,Math.min(SERIAL_RETURN_WIDTH,width-2*gap)),SERIAL_RETURN_HEIGHT):new Rect(left+gap,originY+footerY,124,20);
        routeTabRect=new Rect(left+gap,originY+34,Math.max(0,(width-24)/2),20);
        detailTabRect=new Rect(routeTabRect.x+routeTabRect.width+gap,routeTabRect.y,routeTabRect.width,20);
        available=graphWidth>=(serial?304:160)&&bodyHeight>=(serial?104:80);
        if(available){
            // 初开图时至少让仓储和第一列机器一同进入视口。
            zoom=serial?1:Math.min(1, (graphWidth-2.0*CANVAS_INSET)/(COLUMN_WIDTH+NODE_WIDTH));
        }
        edgeGeometry=new LinkedHashMap<String,List<Segment>>();
        Map<String,Arrow> arrows=new LinkedHashMap<String,Arrow>();
        List<Segment> all=new ArrayList<Segment>();
        for(LogisticsConfigurationGraph.Edge edge:graph.edges){
            LogisticsConfigurationGraph.Node from=graph.node(edge.from),to=graph.node(edge.to);
            if(from==null||to==null){continue;}
            boolean forward=from.column<to.column;
            double ax=from.column*(double)COLUMN_WIDTH+(forward?NODE_WIDTH:0),ay=from.row*88.0+NODE_HEIGHT/2.0;
            double bx=to.column*(double)COLUMN_WIDTH+(forward?0:NODE_WIDTH),by=to.row*88.0+NODE_HEIGHT/2.0,middle=(ax+bx)/2;
            List<Segment> segments=new ArrayList<Segment>(3);
            segments.add(new Segment(ax,ay,middle,ay));segments.add(new Segment(middle,ay,middle,by));segments.add(new Segment(middle,by,bx,by));
            edgeGeometry.put(edge.id,Collections.unmodifiableList(segments));all.addAll(segments);
            double arrowX=(middle+bx)/2;
            arrows.put(arrowX+":"+by+":"+forward,new Arrow(arrowX,by,forward));
        }
        drawGeometry=merge(all);
        edgeArrows=Collections.unmodifiableList(new ArrayList<Arrow>(arrows.values()));
    }
    static ConfigurationGraphLayout create(LogisticsConfigurationGraph graph,int width,int height,int scaleFactor){
        boolean serial=false;for(LogisticsConfigurationGraph.Node node:graph.nodes){if(node.kind.operation()){serial=true;break;}}
        return create(graph,width,height,scaleFactor,serial);
    }
    static ConfigurationGraphLayout create(LogisticsConfigurationGraph graph,int width,int height,int scaleFactor,boolean serial){
        return create(graph,width,height,scaleFactor,serial,true);
    }
    static ConfigurationGraphLayout create(LogisticsConfigurationGraph graph,int width,int height,int scaleFactor,boolean serial,boolean footer){
        return new ConfigurationGraphLayout(graph,width,height,serial,footer);
    }
    /** OpenGL 裁剪框使用左下原点和帧缓冲像素。 */
    static int[] scissorBox(Rect rect,int factor,int framebufferWidth,int framebufferHeight){
        int left=Math.min(framebufferWidth,(int)rect.x*factor);
        int right=Math.min(framebufferWidth,(int)(rect.x+rect.width)*factor);
        int top=Math.min(framebufferHeight,(int)rect.y*factor);
        int bottom=Math.min(framebufferHeight,(int)(rect.y+rect.height)*factor);
        return new int[]{left,framebufferHeight-bottom,right-left,bottom-top};
    }
    void retainViewport(ConfigurationGraphLayout previous){
        panX=serial?0:previous.panX;panY=previous.panY;zoom=serial?1:previous.zoom;
        if(serial){panY=clampScroll(panY);}
        visibleGeometry=null;visibleArrows=null;
    }
    int dropColumn(double x,double y){
        if(!available||!graphRect.contains(x,y)||graph.nodes.isEmpty()){return -1;}
        if(serial){
            LogisticsConfigurationGraph.Node nearest=null;double distance=Double.POSITIVE_INFINITY;
            for(LogisticsConfigurationGraph.Node node:graph.nodes){
                Rect rect=nodeRect(node);double next=Math.abs(y-rect.y-rect.height/2);
                if(next<distance){nearest=node;distance=next;}
            }
            return nearest==null?-1:nearest.column;
        }
        Rect first=nodeRect(graph.nodes.get(0));
        long nearest=Math.round((x-first.x-first.width/2)/(COLUMN_WIDTH*zoom));
        return (int)Math.max(0,Math.min(graph.nodes.size()-1L,nearest));
    }
    int dropColumn(String moving,double x,double y){
        int column=dropColumn(x,y);
        LogisticsConfigurationGraph.Node node=graph.node(moving);
        if(column<0||node==null){return -1;}
        // 两种路线各自保存顺序；画面上的落点与实际可保存的组内顺序一致。
        int bound=column;
        while(graph.nodes.get(bound).kind.operation()!=node.kind.operation()){
            bound+=bound<node.column?1:-1;
        }
        return bound;
    }
    Rect nodeRect(LogisticsConfigurationGraph.Node node){
        if(serial){
            int rank=0;
            for(LogisticsConfigurationGraph.Node other:graph.nodes){
                if(other==node){break;}
                if(other.kind.operation()==node.kind.operation()){rank++;}
            }
            if(!node.kind.operation()){rank+=operationCount;}
            double section=!node.kind.operation()?18:0;
            return new Rect(graphRect.x+8,graphRect.y+8+panY+rank*54+section,Math.max(0,graphRect.width-16),48);
        }
        double factor=uiScale*zoom;
        return new Rect(graphRect.x+CANVAS_INSET+panX+node.column*COLUMN_WIDTH*factor,
                graphRect.y+CANVAS_INSET+panY+node.row*88*factor,NODE_WIDTH*factor,NODE_HEIGHT*factor);
    }
    Rect iconRect(LogisticsConfigurationGraph.Node node){
        if(serial){Rect card=nodeRect(node);return new Rect(card.x+card.width-100,card.y+16,16,16);}
        return nodePart(node,node.kind.operation()?(inputOperation(node)?80:32):56,23,16,16);
    }
    Rect resourceRect(LogisticsConfigurationGraph.Node node){
        if(serial){Rect card=nodeRect(node);return new Rect(card.x+34,card.y+23,16,16);}
        return nodePart(node,inputOperation(node)?32:80,23,16,16);
    }
    Arrow operationArrow(LogisticsConfigurationGraph.Node node){
        Rect card=nodeRect(node);
        if(serial){return new Arrow(card.x+card.width/2,card.y+31,true);}
        return new Arrow(card.x+64*zoom,card.y+31*zoom,true);
    }
    private static boolean inputOperation(LogisticsConfigurationGraph.Node node){
        return node.kind==LogisticsConfigurationGraph.Kind.ITEM_INPUT||node.kind==LogisticsConfigurationGraph.Kind.FLUID_INPUT;
    }
    /** 步骤和仓储卡片的操作从右向左排列，绘制和命中共用同一行。 */
    private Rect routeButton(LogisticsConfigurationGraph.Node node,int columnFromRight){
        Rect card=nodeRect(node);
        int size=22,gap=4;
        return new Rect(card.x+card.width-(columnFromRight+1)*(size+gap),card.y+(card.height-size)/2,size,size);
    }
    Rect deleteRect(LogisticsConfigurationGraph.Node node){
        return serial?routeButton(node,0):nodePart(node,112,4,12,12);
    }
    Rect moveUpRect(LogisticsConfigurationGraph.Node node){return routeButton(node,2);}
    Rect moveDownRect(LogisticsConfigurationGraph.Node node){return routeButton(node,1);}
    /** 路线卡片用相邻箭头即时排序，避免额外的整行操作区。 */
    Rect dragRect(LogisticsConfigurationGraph.Node node){
        return null;
    }
    int operationNumber(LogisticsConfigurationGraph.Node node){
        if(!node.kind.operation()){return 0;}
        int number=0;for(LogisticsConfigurationGraph.Node current:graph.nodes){
            if(current.kind.operation()){number++;}if(current==node){return number;}
        }return 0;
    }
    private int routeHeight(){
        // 卡片高 48，间距 6。末行只留外边距，避免完整可见的列表误报溢出。
        int count=graph.nodes.size();
        return count==0?0:16+(count-1)*54+48+(count>operationCount?18:0);
    }
    boolean routeOverflows(){return serial&&graphRect.height<routeHeight();}
    private double clampScroll(double value){
        return Math.max(Math.min(0,graphRect.height-routeHeight()),Math.min(0,value));
    }
    private Rect nodePart(LogisticsConfigurationGraph.Node node,int x,int y,int width,int height){
        Rect rect=nodeRect(node);double factor=uiScale*zoom;
        return new Rect(rect.x+x*factor,rect.y+y*factor,width*factor,height*factor);
    }
    boolean visible(LogisticsConfigurationGraph.Node node){return available&&graphRect.overlaps(nodeRect(node));}
    double zoom(){return zoom;}
    void pan(double dx,double dy){
        if(!available||!finite(dx)||!finite(dy)){return;}
        if(serial){panX=0;panY=clampScroll(panY+dy);return;}
        double nextX=bounded(panX+dx),nextY=bounded(panY+dy);
        if(nextX!=panX||nextY!=panY){panX=nextX;panY=nextY;visibleGeometry=null;visibleArrows=null;}
    }
    void zoomAt(double x,double y,int wheel){
        if(!available||!graphRect.contains(x,y)||wheel==0){return;}
        if(serial){pan(0,wheel>0?32:-32);return;}
        double next=Math.max(0.4,Math.min(2.5,zoom*(wheel>0?1.15:1/1.15)));
        if(next==zoom){return;}
        double ratio=next/zoom;
        panX=bounded(x-graphRect.x-CANVAS_INSET-(x-graphRect.x-CANVAS_INSET-panX)*ratio);
        panY=bounded(y-graphRect.y-CANVAS_INSET-(y-graphRect.y-CANVAS_INSET-panY)*ratio);
        zoom=next;visibleGeometry=null;visibleArrows=null;
    }
    Hit hit(double x,double y){
        if(!available||!graphRect.contains(x,y)){return new Hit(HitKind.NONE,"");}
        for(LogisticsConfigurationGraph.Node node:graph.nodes){
            if(!visible(node)){continue;}
            if(serial&&node.kind.operation()){
                if(moveUpRect(node).contains(x,y)){return operationNumber(node)>1?new Hit(HitKind.MOVE_UP,node.id):new Hit(HitKind.NONE,"");}
                if(moveDownRect(node).contains(x,y)){return operationNumber(node)<operationCount?new Hit(HitKind.MOVE_DOWN,node.id):new Hit(HitKind.NONE,"");}
            }
            Rect remove=deleteRect(node);
            if(remove!=null&&remove.contains(x,y)){return new Hit(HitKind.DELETE,node.id);}
            Rect drag=dragRect(node);
            if(drag!=null&&drag.contains(x,y)){return new Hit(HitKind.DRAG,node.id);}
            if(nodeRect(node).contains(x,y)){return new Hit(HitKind.NODE,node.id);}
        }
        boolean nearEdge=false;
        for(Segment segment:visibleEdgeSegments()){if(segment.near(x,y,3*uiScale)){nearEdge=true;break;}}
        if(!nearEdge){return new Hit(HitKind.NONE,"");}
        double factor=uiScale*zoom,offsetX=graphRect.x+CANVAS_INSET+panX,offsetY=graphRect.y+CANVAS_INSET+panY;
        for(LogisticsConfigurationGraph.Edge edge:graph.edges){
            List<Segment> segments=edgeGeometry.get(edge.id);
            if(segments==null){continue;}
            for(Segment segment:segments){
                if(nearClipped(segment,x,y,3*uiScale,factor,offsetX,offsetY)){return new Hit(HitKind.EDGE,edge.id);}
            }
        }
        return new Hit(HitKind.NONE,"");
    }
    /** 正交连线先裁剪到左图区域；绘制和命中消费完全相同的线段。 */
    List<Segment> edgeSegments(LogisticsConfigurationGraph.Edge edge){
        if(!available||serial){return Collections.emptyList();}
        List<Segment> original=edgeGeometry.get(edge.id);if(original==null){return Collections.emptyList();}
        List<Segment> segments=new ArrayList<Segment>(3);
        transformAndClip(segments,original);
        return Collections.unmodifiableList(segments);
    }
    /** 同色重叠线只绘制一次；只保留当前视口，静止帧不再遍历原边或创建线段。 */
    List<Segment> visibleEdgeSegments(){
        if(!available||serial){return Collections.emptyList();}
        if(visibleGeometry==null){
            List<Segment> result=new ArrayList<Segment>();transformAndClip(result,drawGeometry);
            visibleGeometry=Collections.unmodifiableList(result);
        }
        return visibleGeometry;
    }
    List<Arrow> visibleEdgeArrows(){
        if(!available||serial){return Collections.emptyList();}
        if(visibleArrows==null){
            List<Arrow> result=new ArrayList<Arrow>();
            double factor=uiScale*zoom,offsetX=graphRect.x+CANVAS_INSET+panX,offsetY=graphRect.y+CANVAS_INSET+panY;
            Rect buffered=new Rect(graphRect.x-8*factor,graphRect.y-8*factor,graphRect.width+16*factor,graphRect.height+16*factor);
            for(Arrow arrow:edgeArrows){
                double x=offsetX+arrow.x*factor,y=offsetY+arrow.y*factor;
                if(buffered.contains(x,y)){result.add(new Arrow(x,y,arrow.right));}
            }
            visibleArrows=Collections.unmodifiableList(result);
        }
        return visibleArrows;
    }
    private void transformAndClip(List<Segment> result,List<Segment> original){
        double factor=uiScale*zoom,offsetX=graphRect.x+CANVAS_INSET+panX,offsetY=graphRect.y+CANVAS_INSET+panY;
        for(Segment segment:original){clip(result,offsetX+segment.x1*factor,offsetY+segment.y1*factor,offsetX+segment.x2*factor,offsetY+segment.y2*factor);}
    }
    private boolean nearClipped(Segment segment,double x,double y,double radius,double factor,double offsetX,double offsetY){
        double x1=offsetX+segment.x1*factor,y1=offsetY+segment.y1*factor,x2=offsetX+segment.x2*factor,y2=offsetY+segment.y2*factor;
        if(x1==x2){
            if(x1<graphRect.x||x1>=graphRect.x+graphRect.width||x<x1-radius||x>x1+radius){return false;}
            double low=Math.max(Math.min(y1,y2),graphRect.y),high=Math.min(Math.max(y1,y2),graphRect.y+graphRect.height);
            return low<=high&&y>=low-radius&&y<=high+radius;
        }
        if(y1<graphRect.y||y1>=graphRect.y+graphRect.height||y<y1-radius||y>y1+radius){return false;}
        double low=Math.max(Math.min(x1,x2),graphRect.x),high=Math.min(Math.max(x1,x2),graphRect.x+graphRect.width);
        return low<=high&&x>=low-radius&&x<=high+radius;
    }
    private static List<Segment> merge(List<Segment> segments){
        Map<Double,List<Segment>> horizontal=new LinkedHashMap<Double,List<Segment>>(),vertical=new LinkedHashMap<Double,List<Segment>>();
        for(Segment segment:segments){
            boolean upright=segment.x1==segment.x2;Map<Double,List<Segment>> groups=upright?vertical:horizontal;
            Double coordinate=upright?segment.x1:segment.y1;List<Segment> group=groups.get(coordinate);
            if(group==null){group=new ArrayList<Segment>();groups.put(coordinate,group);}group.add(segment);
        }
        List<Segment> result=new ArrayList<Segment>();mergeGroups(horizontal,false,result);mergeGroups(vertical,true,result);
        return Collections.unmodifiableList(result);
    }
    private static void mergeGroups(Map<Double,List<Segment>> groups,final boolean upright,List<Segment> result){
        for(Map.Entry<Double,List<Segment>> entry:groups.entrySet()){
            List<Segment> group=entry.getValue();Collections.sort(group,new Comparator<Segment>(){
                @Override public int compare(Segment a,Segment b){return Double.compare(low(a,upright),low(b,upright));}
            });
            double start=low(group.get(0),upright),end=high(group.get(0),upright),coordinate=entry.getKey();
            for(int i=1;i<group.size();i++){
                Segment next=group.get(i);double nextLow=low(next,upright),nextHigh=high(next,upright);
                if(nextLow<=end){end=Math.max(end,nextHigh);}
                else{result.add(upright?new Segment(coordinate,start,coordinate,end):new Segment(start,coordinate,end,coordinate));start=nextLow;end=nextHigh;}
            }
            result.add(upright?new Segment(coordinate,start,coordinate,end):new Segment(start,coordinate,end,coordinate));
        }
    }
    private static double low(Segment segment,boolean upright){return upright?Math.min(segment.y1,segment.y2):Math.min(segment.x1,segment.x2);}
    private static double high(Segment segment,boolean upright){return upright?Math.max(segment.y1,segment.y2):Math.max(segment.x1,segment.x2);}
    private void clip(List<Segment> segments,double x1,double y1,double x2,double y2){
        if(x1==x2){
            if(x1<graphRect.x||x1>=graphRect.x+graphRect.width){return;}
            double low=Math.max(Math.min(y1,y2),graphRect.y),high=Math.min(Math.max(y1,y2),graphRect.y+graphRect.height);
            if(low<=high){segments.add(new Segment(x1,low,x1,high));}
        }else{
            if(y1<graphRect.y||y1>=graphRect.y+graphRect.height){return;}
            double low=Math.max(Math.min(x1,x2),graphRect.x),high=Math.min(Math.max(x1,x2),graphRect.x+graphRect.width);
            if(low<=high){segments.add(new Segment(low,y1,high,y1));}
        }
    }
    private static boolean finite(double value){return !Double.isNaN(value)&&!Double.isInfinite(value);}
    private static double bounded(double value){return Math.max(-1000000,Math.min(1000000,value));}
}
