package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 验证串行列表的真实点击边界、窄窗切页和固定保存区。 */
public final class SerialRouteLayoutTest {
    private static int checks;
    public static void main(String[] args){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.singletonMap("input",1L),
                Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        String player="00000000-0000-0000-0000-000000000001";
        StationBindings bindings=StationBindings.empty(ExecutionPlan.compile("tree",Collections.singletonList(recipe),Collections.singletonList(0)),"world","episode",player,0);
        LogisticsConfigurationGraph base=LogisticsConfigurationGraph.from(bindings);
        SerialRoute route=new SerialRoute("world",player,0,Arrays.asList(
                new SerialRoute.Node("a",SerialRoute.Kind.ITEM_INPUT,"input",1,null,null),
                new SerialRoute.Node("b",SerialRoute.Kind.ITEM_OUTPUT,"product",1,null,null)));
        LogisticsConfigurationGraph graph=base.withSerialOperations(route);
        for(int[] size:new int[][]{{1921,1081},{960,540},{640,360},{592,240},{591,240},{544,240},{543,240},{320,240}}){
            ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(graph,size[0],size[1],1,true);
            check(layout.serial&&layout.available,"常用逻辑尺寸均可使用串行配置");
            check(!layout.routeOverflows(),"最小常用窗口也可完整显示两步和提示，无须滚动");
            check(layout.compact==(size[0]<592),"宽窗步骤和详情同屏，窄窗仍可切换");
            check(layout.screenWidth==size[0]&&layout.screenHeight==size[1],"居中布局保留真实逻辑窗口供原生裁剪");
            check(Math.abs(2*layout.routeTargetRect.x+layout.routeTargetRect.width-size[0])<=1
                    &&Math.abs(layout.returnRect.y+layout.routeFooterRect.y+layout.routeFooterRect.height-size[1])<=3,
                    "界面按逻辑像素水平、垂直居中");
            check(layout.routeTargetRect.width<=624&&layout.panelRect.height<=354,
                    "大窗口限制配置面板尺寸");
            if(!layout.compact){
                check(layout.graphRect.x+layout.graphRect.width<layout.detailRect.x
                        &&layout.graphRect.width>=304&&layout.detailRect.width>=264,"双栏不挤压卡片和行内操作");
                check(!layout.detailRect.overlaps(layout.addRect)&&!layout.detailRect.overlaps(layout.receiverRect)
                        &&!layout.detailRect.overlaps(layout.routeFooterRect),"右栏不覆盖下拉或状态");
            }
            ConfigurationGraphLayout.Rect canvas=ConfigurationGraphPanel.recipeTreeCanvasRect(layout);
            check(Math.abs(2*canvas.x+canvas.width-size[0])<=1&&canvas.width<=660&&canvas.height<=330,
                    "配方树居中限宽限高");
            check(!canvas.overlaps(ConfigurationGraphPanel.recipeTreeSearchRect(layout))
                    &&!canvas.overlaps(ConfigurationGraphPanel.recipeTreeReturnRect(layout))
                    &&!canvas.overlaps(ConfigurationGraphPanel.recipeLinksRect(layout)),"搜索、返回与链接入口不遮盖原生树");
            check(!layout.returnRect.overlaps(layout.addRect),"新增与返回互不覆盖");
            check(!layout.addRect.overlaps(layout.receiverRect)&&(!layout.compact||!layout.routeTabRect.overlaps(layout.receiverRect)),
                    "新增步骤、添加仓储和窄窗路线标签保留各自入口");
            check(!layout.graphRect.overlaps(layout.routeFooterRect),"固定状态页脚不与卡片命中区域重叠");
            check(layout.routeFooterRect.height==20,"状态与失败恢复共用单行，不预留重复说明区");
            ConfigurationGraphLayout plain=ConfigurationGraphLayout.create(graph,size[0],size[1],1,true,false);
            check(plain.routeFooterRect.height==0&&plain.graphRect.height==layout.graphRect.height+24
                    &&plain.detailRect.height==layout.detailRect.height+24,"无提示时整行及间距归还给步骤与详情");
            check(!plain.routeOverflows()&&plain.graphRect.encloses(plain.nodeRect(graph.nodes.get(1))),
                    "无提示时最小可用窗口也可完整展示两步");
            ConfigurationGraphLayout.Rect first=layout.nodeRect(graph.nodes.get(0)),second=layout.nodeRect(graph.nodes.get(1));
            check(second.y>first.y&&first.x==second.x,"执行顺序纵排");
            check(first.width==layout.graphRect.width-16&&layout.routeTargetRect.width==layout.routeFooterRect.width,
                    "路线卡片使用左栏宽度，目标摘要和状态对齐");
            ConfigurationGraphLayout.Rect remove=layout.deleteRect(graph.nodes.get(0));
            check(first.encloses(remove)&&remove.x>first.x+first.width/2&&remove.y*2+remove.height==first.y*2+first.height,
                    "红叉在步骤卡片右侧垂直居中");
            check(layout.hit(remove.x+1,first.y+4).kind==ConfigurationGraphLayout.HitKind.NODE,"原右上角只选中步骤，不删除");
            check(layout.hit(remove.x+1,remove.y+remove.height-1).kind==ConfigurationGraphLayout.HitKind.DELETE,"红叉下缘命中删除");
            ConfigurationGraphLayout.Rect firstUp=layout.moveUpRect(graph.nodes.get(0)),firstDown=layout.moveDownRect(graph.nodes.get(0));
            ConfigurationGraphLayout.Rect secondUp=layout.moveUpRect(graph.nodes.get(1)),secondDown=layout.moveDownRect(graph.nodes.get(1));
            check(firstUp.y==remove.y&&firstDown.y==remove.y&&firstUp.width==remove.width&&firstDown.width==remove.width
                    &&firstUp.height==remove.height&&firstDown.height==remove.height&&firstUp.x+firstUp.width+4==firstDown.x
                    &&firstDown.x+firstDown.width+4==remove.x,"上移、下移、删除同高同宽同排，间距四像素");
            check(first.encloses(firstUp)&&first.encloses(firstDown)&&second.encloses(secondUp)&&second.encloses(secondDown),
                    "每张路线卡片都承载自己的排序按钮");
            check(layout.hit(firstUp.x+1,firstUp.y+1).kind==ConfigurationGraphLayout.HitKind.NONE
                    &&layout.hit(firstDown.x+1,firstDown.y+1).kind==ConfigurationGraphLayout.HitKind.MOVE_DOWN,
                    "首步上移禁用且下移即时命中本卡片");
            check(layout.hit(secondUp.x+1,secondUp.y+1).kind==ConfigurationGraphLayout.HitKind.MOVE_UP
                    &&layout.hit(secondDown.x+1,secondDown.y+1).kind==ConfigurationGraphLayout.HitKind.NONE,
                    "末步下移禁用且上移即时命中本卡片");
            if(layout.visible(graph.nodes.get(1))){
                ConfigurationGraphLayout.Rect secondRemove=layout.deleteRect(graph.nodes.get(1));
                check(!remove.overlaps(secondRemove),"相邻卡片各有独立红叉");
            }
            check(layout.hit(first.x+first.width/2,first.y+6).kind==ConfigurationGraphLayout.HitKind.NODE,"卡片主体仅选择");
            check(layout.dropColumn(first.x+5,first.y+5)==0,"首行落点对应首步");
            check(layout.dropColumn(layout.routeFooterRect.x+5,layout.routeFooterRect.y+5)==-1,"排序按钮区不可接受拖放");
            List<ConfigurationGraphPanel.Control> controls=Arrays.asList(
                    new ConfigurationGraphPanel.Control(1,"数量",true,true),
                    ConfigurationGraphPanel.Control.footer(2,"取消编辑",true),
                    ConfigurationGraphPanel.Control.footer(3,"保存节点",true),
                    ConfigurationGraphPanel.Control.route(4,"上移",false),
                    ConfigurationGraphPanel.Control.route(5,"下移",true));
            List<String> lines=Collections.nCopies(30,"详情");
            ConfigurationGraphPanel.View start=new ConfigurationGraphPanel.View(lines,controls,null,0,true);
            ConfigurationGraphPanel.View end=new ConfigurationGraphPanel.View(lines,controls,null,ConfigurationGraphPanel.scrollMax(layout,start),true);
            ConfigurationGraphLayout.Rect save=ConfigurationGraphPanel.controlRect(layout,start,2),saveEnd=ConfigurationGraphPanel.controlRect(layout,end,2);
            check(save.y==saveEnd.y&&layout.detailRect.encloses(save),"内容滚动不移动保存按钮");
            ConfigurationGraphLayout.Rect scrollTrack=ConfigurationGraphPanel.detailScrollTrack(layout,start);
            ConfigurationGraphLayout.Rect startThumb=ConfigurationGraphPanel.detailScrollThumb(layout,start);
            ConfigurationGraphLayout.Rect endThumb=ConfigurationGraphPanel.detailScrollThumb(layout,end);
            check(scrollTrack.height>0&&layout.detailRect.encloses(startThumb)&&startThumb.y<endThumb.y
                    &&scrollTrack.encloses(startThumb)&&scrollTrack.encloses(endThumb),"详情溢出显示可见滚动提示并随滚动移动");
            check(ConfigurationGraphPanel.detailScrollAt(layout,start,scrollTrack.y,0)==0
                    &&ConfigurationGraphPanel.detailScrollAt(layout,start,scrollTrack.y+scrollTrack.height,startThumb.height/2)
                    ==ConfigurationGraphPanel.scrollMax(layout,start),
                    "拖动详情滑块从顶部到轨道底部可改变滚动位置");
            check(ConfigurationGraphPanel.controlAt(layout,start,save.x+1,save.y+1)==3,"未滚到底也可保存");
            ConfigurationGraphPanel.View list=new ConfigurationGraphPanel.View(lines,controls,null,0,false);
            ConfigurationGraphLayout.Rect down=ConfigurationGraphPanel.controlRect(layout,list,4),up=ConfigurationGraphPanel.controlRect(layout,list,3);
            ConfigurationGraphLayout.Rect notice=ConfigurationGraphPanel.routeNoticeRect(layout,list);
            check(layout.routeFooterRect.encloses(down)&&layout.routeFooterRect.encloses(up)&&!down.overlaps(up)
                    &&notice.width>0&&notice.x+notice.width<=up.x&&up.x<down.x,"提示与两个恢复入口同排且不重叠");
            check(ConfigurationGraphPanel.controlAt(layout,list,down.x+1,down.y+1)==5,"冲突恢复入口可从页脚命中");
            check(ConfigurationGraphPanel.showsGraph(layout,list)&&ConfigurationGraphPanel.showsDetail(layout,list)!=layout.compact,"路线页仅在窄窗隐藏详情");
            ConfigurationGraphPanel.View details=new ConfigurationGraphPanel.View(lines,controls,null,0,true);
            check(ConfigurationGraphPanel.showsGraph(layout,details)!=layout.compact&&ConfigurationGraphPanel.showsDetail(layout,details),"编辑页仅在窄窗隐藏步骤");
            if(layout.compact){
                check(ConfigurationGraphPanel.controlAt(layout,list,save.x+1,save.y+1)==-1,"路线页不命中隐藏详情保存");
                check(!layout.routeTabRect.overlaps(layout.detailTabRect)&&!layout.routeTabRect.overlaps(layout.addRect),"窄窗标签和新增分行");
            }
            layout.pan(10000,-10000);
            ConfigurationGraphLayout resized=ConfigurationGraphLayout.create(graph,320,240,1,true);resized.retainViewport(layout);
            check(resized.zoom()==1,"F11或窗口重建不缩小原生按钮与文字");
        }
        LogisticsConfigurationGraph longer=base.withSerialOperations(new SerialRoute("world",player,0,Arrays.asList(
                route.nodes.get(0),route.nodes.get(1),new SerialRoute.Node("c",SerialRoute.Kind.ITEM_OUTPUT,"product",1,null,null))));
        ConfigurationGraphLayout scrolling=ConfigurationGraphLayout.create(longer,320,240,1,true);
        check(scrolling.routeOverflows(),"三步在矮窗口仍显示滚动提示");
        scrolling.pan(0,-1000);
        ConfigurationGraphLayout.Rect last=scrolling.nodeRect(longer.nodes.get(2));
        check(last.y+last.height+8==scrolling.graphRect.y+scrolling.graphRect.height,"滚到底部完整展示末行并保留边距");
        ConfigurationGraphLayout empty=ConfigurationGraphLayout.create(base,320,240,1,true);
        check(empty.serial&&empty.compact&&empty.available,"保存空路线仍保留串行布局和入口");
        ConfigurationGraphLayout tiny=ConfigurationGraphLayout.create(graph,160,140,1,true);
        check(!tiny.available&&tiny.returnRect.width>0,"极小窗仍保留返回入口而拒绝不可用编辑");
        ConfigurationGraphLayout narrow=ConfigurationGraphLayout.create(graph,224,240,1,true);
        check(!narrow.available&&narrow.returnRect.width>0,"卡片内容不足以保留正文与三项操作时提示放宽窗口");
        ConfigurationGraphLayout smallest=ConfigurationGraphLayout.create(graph,240,240,1,true);
        check(!smallest.available,"240逻辑像素宽无法同时显示卡片文字、状态与操作时不挤压画面");
        LogisticsConfigurationGraph stored=LogisticsConfigurationGraph.from(bindings.putStorageContainer(
                org.betterautosteve.task.TaskConfiguration.Endpoint.inventory("world",0,4,64,1,27,0,-1),27)).withSerialOperations(route);
        for(int width:new int[]{320,640}){
            ConfigurationGraphLayout storageLayout=ConfigurationGraphLayout.create(stored,width,240,2,true);
            storageLayout.pan(0,-1000);
            LogisticsConfigurationGraph.Node storage=stored.nodes.get(0);
            ConfigurationGraphLayout.Rect card=storageLayout.nodeRect(storage),remove=storageLayout.deleteRect(storage);
            ConfigurationGraphLayout.Rect arrow=storageLayout.moveDownRect(stored.node("operation:b"));
            check(storage.kind==LogisticsConfigurationGraph.Kind.STORAGE&&storageLayout.graphRect.encloses(card)
                    &&remove.y*2+remove.height==card.y*2+card.height&&remove.height==arrow.height&&remove.width==arrow.width
                    &&remove.x==arrow.x+arrow.width+4,"滚动后仓储行红叉与步骤按钮对齐");
            ConfigurationGraphLayout.Hit hit=storageLayout.hit(remove.x+1,remove.y+remove.height-1);
            check(hit.kind==ConfigurationGraphLayout.HitKind.DELETE&&hit.id.equals(storage.id)
                    &&storageLayout.hit(remove.x+1,card.y+4).kind==ConfigurationGraphLayout.HitKind.NODE,"仓储删除只命中新红叉");
        }
        inlineFields(graph);
        System.out.println("SerialRouteLayoutTest: "+checks+" checks");
    }
    private static void inlineFields(LogisticsConfigurationGraph graph){
        List<ConfigurationGraphPanel.Control> controls=Arrays.asList(
                new ConfigurationGraphPanel.Control(10,"更换资源",true).onLine(1),
                new ConfigurationGraphPanel.Control(11,"2147483647",true,true).onLine(2),
                new ConfigurationGraphPanel.Control(12,"选择方块",true).onLine(3),
                new ConfigurationGraphPanel.Control(13,"重新选槽",true).onLine(3),
                new ConfigurationGraphPanel.Control(14,"其它操作",true),
                ConfigurationGraphPanel.Control.footer(15,"保存节点",true));
        ConfigurationGraphPanel.View view=new ConfigurationGraphPanel.View(Arrays.asList("标题","资源","投入量","绑定位置"),controls,null,0,true);
        for(int width:new int[]{320,427,960}){
            ConfigurationGraphLayout compact=ConfigurationGraphLayout.create(graph,width,240,1,true);
            ConfigurationGraphLayout.Rect field=ConfigurationGraphPanel.controlRect(compact,view,1);
            ConfigurationGraphLayout.Rect slot=ConfigurationGraphPanel.controlRect(compact,view,3);
            check(compact.detailRect.y<compact.graphRect.y&&field.width==84&&field.x>compact.detailRect.x+100,
                    "详情使用工具栏下方空间，数量框限宽且为标签留空间");
            check(ConfigurationGraphPanel.controlAt(compact,view,slot.x+1,slot.y+1)==13,
                    "窄窗口首屏可直接点到原生重新选槽");
        }
        ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(graph,960,540,1,true);
        double previousBottom=layout.detailRect.y;
        for(int index=0;index<3;index++){
            ConfigurationGraphLayout.Rect rect=ConfigurationGraphPanel.controlRect(layout,view,index);
            check(rect.y>=previousBottom,"资源、数量、方块与槽字段同行排列且不重叠");
            check(ConfigurationGraphPanel.controlAt(layout,view,rect.x+1,rect.y+1)==10+index,"行内字段点击使用绘制位置");
            previousBottom=rect.y+rect.height;
        }
        ConfigurationGraphLayout.Rect slot=ConfigurationGraphPanel.controlRect(layout,view,3);
        ConfigurationGraphLayout.Rect block=ConfigurationGraphPanel.controlRect(layout,view,2);
        check(slot.y==block.y&&slot.x>block.x,
                "同一端点行的重新选槽与资源操作并排");
        check(ConfigurationGraphPanel.controlAt(layout,view,slot.x+1,slot.y+1)==13,"并排端点动作使用各自命中区");
        ConfigurationGraphLayout.Rect finalAction=ConfigurationGraphPanel.controlRect(layout,view,4);
        check(finalAction.y>=slot.y+slot.height,"其它详情动作排在锚定的端点按钮之后");
        ConfigurationGraphPanel.View scrolled=new ConfigurationGraphPanel.View(view.lines,controls,null,24,true);
        ConfigurationGraphLayout.Rect old=ConfigurationGraphPanel.controlRect(layout,view,1),moved=ConfigurationGraphPanel.controlRect(layout,scrolled,1);
        check(old.y-moved.y==24,"混排字段仍服从详情滚动");
        check(ConfigurationGraphPanel.controlRect(layout,view,5).y==ConfigurationGraphPanel.controlRect(layout,scrolled,5).y,"固定保存不随混排内容滚动");
        ConfigurationGraphPanel.View clipped=new ConfigurationGraphPanel.View(view.lines,controls,null,23,true);
        ConfigurationGraphLayout.Rect clippedAction=ConfigurationGraphPanel.controlRect(layout,clipped,0);
        check(clippedAction.y==layout.detailRect.y+1
                &&ConfigurationGraphPanel.controlAt(layout,clipped,clippedAction.x+1,clippedAction.y+1)==-1,
                "滚动裁掉行标题时不允许点击该行按钮");
    }
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
}
