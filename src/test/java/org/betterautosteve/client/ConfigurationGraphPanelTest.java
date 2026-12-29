package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 内容超出短窗口时，末尾取消按钮仍能滚动到达，详情不会吞左图点击。 */
public final class ConfigurationGraphPanelTest {
    private static int checks;
    public static void main(String[] args){
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"recipe","item",1,1,Collections.singletonMap("input",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(node),Collections.singletonList(0));
        LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from(StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0));
        List<String> lines=new ArrayList<String>();for(int i=0;i<10;i++){lines.add("详情 "+i);}
        List<ConfigurationGraphPanel.Control> controls=new ArrayList<ConfigurationGraphPanel.Control>();
        for(int i=0;i<8;i++){controls.add(new ConfigurationGraphPanel.Control(i,"操作 "+i,i!=2));}
        ConfigurationGraphPanel.Control add=new ConfigurationGraphPanel.Control(42,"添加物品",false)
                .disabledReason("最多选择 32 种资源").onLine(0);
        ConfigurationGraphPanel.Control save=ConfigurationGraphPanel.Control.footer(43,"保存节点",false);
        ConfigurationGraphPanel.Control cancelEdit=ConfigurationGraphPanel.Control.footer(44,"取消编辑",true);
        ConfigurationGraphPanel.View blocked=new ConfigurationGraphPanel.View(lines,java.util.Arrays.asList(add,cancelEdit,save),
                null,0,true,Collections.emptyMap(),Collections.emptyMap(),"","请先绑定工作台");
        check(add.lineAnchor==0&&"最多选择 32 种资源".equals(add.disabledReason(blocked)),"行内按钮保留自己的禁用原因");
        check("请先绑定工作台".equals(save.disabledReason(blocked)),"禁用保存显示当前实际缺项");
        check(cancelEdit.disabledReason(blocked).isEmpty(),"可用按钮不显示禁用提示");
        check(!controls.get(2).disabledReason(blocked).isEmpty(),"读写期间禁用控件有提示");
        for(int scale:new int[]{1,2}){
            ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(graph,scale==1?1200:700,scale==1?260:205,scale);
            check(layout.available,"短窗口仍可使用");
            ConfigurationGraphPanel.View rows=new ConfigurationGraphPanel.View(lines,java.util.Arrays.asList(
                    new ConfigurationGraphPanel.Control(8300,"移除",true).onLine(0),
                    new ConfigurationGraphPanel.Control(8301,"移除",false).onLine(1)),null,0,true);
            ConfigurationGraphLayout.Rect row=ConfigurationGraphPanel.controlRect(layout,rows,0);
            check(ConfigurationGraphPanel.inlineActionAt(layout,rows,layout.detailRect.x+10*layout.uiScale,row.y+3)==8300,
                    "右键命中同一移除行的图标或文字");
            check(ConfigurationGraphPanel.inlineActionAt(layout,rows,layout.detailRect.x+10*layout.uiScale,row.y+26*layout.uiScale)==-1,
                    "禁用行不响应右键");
            LogisticsConfigurationGraph.Kind[] kinds={LogisticsConfigurationGraph.Kind.STORAGE,
                    LogisticsConfigurationGraph.Kind.CRAFTING,LogisticsConfigurationGraph.Kind.ITEM_INPUT,LogisticsConfigurationGraph.Kind.ITEM_OUTPUT,
                    LogisticsConfigurationGraph.Kind.FLUID_INPUT,LogisticsConfigurationGraph.Kind.FLUID_OUTPUT,LogisticsConfigurationGraph.Kind.SET_CIRCUIT,
                    LogisticsConfigurationGraph.Kind.COLLECT_OUTPUT};
            for(int i=0;i<kinds.length;i++){
                ConfigurationGraphLayout.Rect choice=ConfigurationGraphPanel.addChoice(layout,i);
                check(ConfigurationGraphPanel.addKindAt(layout,choice.x+1,choice.y+1)==kinds[i],"新增菜单命中实际显示用途");
                check(ConfigurationGraphPanel.popup(layout).encloses(choice),"七个用途都在弹出面板内");
            }
            ConfigurationGraphLayout.Rect removedChoice=ConfigurationGraphPanel.addChoice(layout,kinds.length);
            check(ConfigurationGraphPanel.addKindAt(layout,removedChoice.x+1,removedChoice.y+1)==null,"菜单外的下一行不响应");
            ConfigurationGraphPanel.View first=new ConfigurationGraphPanel.View(lines,controls,null);
            int max=ConfigurationGraphPanel.scrollMax(layout,first);check(max>0,"内容溢出可滚动");
            ConfigurationGraphPanel.View last=new ConfigurationGraphPanel.View(lines,controls,null,max);
            ConfigurationGraphLayout.Rect cancel=ConfigurationGraphPanel.controlRect(layout,last,7);
            check(layout.detailRect.encloses(cancel),"最后取消控件可完整到达");
            check(ConfigurationGraphPanel.controlAt(layout,last,cancel.x+1,cancel.y+1)==7,"滚动后命中使用同一坐标");
            check(ConfigurationGraphPanel.controlAt(layout,last,layout.graphRect.x+2,layout.graphRect.y+2)==-1,"详情控件不进入左图");
            ConfigurationGraphPanel.View small=new ConfigurationGraphPanel.View(Collections.<String>emptyList(),controls,null);
            ConfigurationGraphLayout.Rect disabled=ConfigurationGraphPanel.controlRect(layout,small,2);
            check(ConfigurationGraphPanel.controlAt(layout,small,disabled.x+1,disabled.y+1)==-1,"禁用控件无点击授权");
            check(ConfigurationGraphPanel.controlAt(layout,last,cancel.x+cancel.width,cancel.y+1)==-1,"右边界排除");
            ConfigurationGraphLayout.Rect failure=ConfigurationGraphPanel.failureRect(layout),close=ConfigurationGraphPanel.failureCloseRect(layout);
            check(failure.width>0&&failure.height>0&&failure.encloses(close),"短窗口失败提示与关闭按钮均保持可见");
            check(failure.y>=layout.graphRect.y&&failure.y+failure.height<=layout.graphRect.y+layout.graphRect.height,"失败提示不超出图主体上下界");
        LogisticsConfigurationGraph serialGraph=graph.withSerialOperations(new org.betterautosteve.task.SerialRoute("world",
                "00000000-0000-0000-0000-000000000001",0,Collections.singletonList(
                new org.betterautosteve.task.SerialRoute.Node("a",org.betterautosteve.task.SerialRoute.Kind.ITEM_INPUT,"input",1,null,null))));
        for(int[] size:new int[][]{{320,240},{960,540}}){
            ConfigurationGraphLayout serialLayout=ConfigurationGraphLayout.create(serialGraph,size[0],size[1],1,true);
            ConfigurationGraphLayout.Rect popup=ConfigurationGraphPanel.popup(serialLayout);
            check(serialLayout.graphRect.encloses(popup)&&!popup.overlaps(serialLayout.routeFooterRect),
                    "串行新增菜单适配可用高度且不盖住路线状态页脚");
            ConfigurationGraphLayout.Rect error=ConfigurationGraphPanel.failureRect(serialLayout);
            check(serialLayout.detailRect.encloses(error)&&!error.overlaps(serialLayout.routeFooterRect),
                    "步骤页错误提示与底部状态栏互不遮挡");
        }
        ConfigurationGraphPanel.View recovering=new ConfigurationGraphPanel.View(Collections.<String>emptyList(),
                Collections.singletonList(ConfigurationGraphPanel.Control.route(88,"重试删除",true)),null,0,false);
        ConfigurationGraphLayout serialLayout=ConfigurationGraphLayout.create(serialGraph,320,240,1,true);
        ConfigurationGraphLayout.Rect retry=ConfigurationGraphPanel.controlRect(serialLayout,recovering,0);
        ConfigurationGraphLayout.Rect message=ConfigurationGraphPanel.routeNoticeRect(serialLayout,recovering);
        check(message.width>=180&&message.x+message.width<=retry.x&&retry.y<=message.y
                &&retry.y+retry.height>=message.y+message.height,"窄窗内失败提示与重试按钮同行，保留可读提示宽度");
        check(ConfigurationGraphPanel.controlAt(serialLayout,recovering,retry.x+1,retry.y+1)==88
                &&ConfigurationGraphPanel.controlAt(serialLayout,recovering,message.x+1,message.y+1)==-1,
                "仅点击重试按钮才执行恢复");
        }
        ConfigurationGraphLayout compact=ConfigurationGraphLayout.create(graph,240,180,3);
        ConfigurationGraphPanel.View graphView=new ConfigurationGraphPanel.View(lines,controls,null);
        ConfigurationGraphPanel.View detailView=new ConfigurationGraphPanel.View(lines,controls,null,0,true,
                Collections.emptyMap(),Collections.singletonMap(2,"材料身份"));
        check(compact.available&&compact.compact,"小窗口进入单栏界面");
        check(!compact.addRect.overlaps(compact.returnRect),"小窗口新增与返回按钮均可见");
        check(ConfigurationGraphPanel.showsGraph(compact,graphView)&&!ConfigurationGraphPanel.showsDetail(compact,graphView),"配置图仅显示当前页");
        check(!ConfigurationGraphPanel.showsGraph(compact,detailView)&&ConfigurationGraphPanel.showsDetail(compact,detailView),"详情独占内容区域");
        check(ConfigurationGraphPanel.controlRect(compact,detailView,0).y==ConfigurationGraphPanel.controlRect(compact,graphView,0).y+8*compact.uiScale,
                "有物品图标的详情行预留原生槽位高度");
        int compactMax=ConfigurationGraphPanel.scrollMax(compact,detailView);
        ConfigurationGraphPanel.View end=new ConfigurationGraphPanel.View(lines,controls,null,compactMax,true,
                Collections.emptyMap(),detailView.lineIcons);
        ConfigurationGraphLayout.Rect endButton=ConfigurationGraphPanel.controlRect(compact,end,7);
        check(ConfigurationGraphPanel.controlAt(compact,end,endButton.x+1,endButton.y+1)==7,"小窗口可滚动到最后一项操作");
        ConfigurationGraphPanel.View hidden=new ConfigurationGraphPanel.View(lines,controls,null,compactMax,false,
                Collections.emptyMap(),detailView.lineIcons);
        check(ConfigurationGraphPanel.controlAt(compact,hidden,endButton.x+1,endButton.y+1)==-1,"配置图页屏蔽同坐标的详情命中");
        check(compact.graphRect.encloses(ConfigurationGraphPanel.failureRect(compact)),"小窗口的错误提示留在可见范围");
        List<String> manyLines=Collections.nCopies(ConfigurationGraphPanel.MAX_DETAIL_LINES,"材料");
        ConfigurationGraphPanel.View many=new ConfigurationGraphPanel.View(manyLines,controls,null,0,true);
        ConfigurationGraphPanel.View manyEnd=new ConfigurationGraphPanel.View(manyLines,controls,null,
                ConfigurationGraphPanel.scrollMax(compact,many),true);
        ConfigurationGraphLayout.Rect lastAction=ConfigurationGraphPanel.controlRect(compact,manyEnd,7);
        check(ConfigurationGraphPanel.controlAt(compact,manyEnd,lastAction.x+1,lastAction.y+1)==7,"材料列表到达上限也能滚到最后一个按钮");
        try{
            new ConfigurationGraphPanel.View(Collections.nCopies(ConfigurationGraphPanel.MAX_DETAIL_LINES+1,"材料"),controls,null);
            throw new AssertionError("超长详情应明确拒绝");
        }catch(IllegalArgumentException expected){checks++;}
        check(ConfigurationGraphPanel.failureScroll(100,3,1000)==97,"长失败提示能滚动到末三行，不用超屏tooltip");
        check(ConfigurationGraphPanel.failureScroll(100,3,-1)==0&&ConfigurationGraphPanel.failureScroll(2,3,1)==0,"短文本和负滚动不会越界");
        System.out.println("ConfigurationGraphPanelTest: "+checks+" checks");
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
