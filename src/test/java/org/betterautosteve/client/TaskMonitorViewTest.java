package org.betterautosteve.client;

/** 绘制与鼠标必须使用同一份已显示的布局，窗口缩放不应把滚轮变成停止操作。 */
public final class TaskMonitorViewTest {
    private TaskMonitorViewTest(){}
    public static void main(String[] args){
        for(int width:new int[]{240,320,427,854}){
            for(int height:new int[]{180,240,300,480}){
                for(boolean failure:new boolean[]{false,true}){
                    TaskMonitorView.Layout frame=new TaskMonitorView.Layout(width,height,85,15,failure);
                    check(frame.x>=0&&frame.y>=0&&frame.x+frame.width<=width&&frame.buttonY+20<=height,"面板超出屏幕");
                    check(frame.rows>0&&frame.columns>=2&&frame.details>0,"材料和说明同时保留");
                    check(frame.gridY+frame.rows*TaskMonitorView.SLOT<=frame.detailY,"材料行与说明重叠");
                    check(frame.detailY+frame.details*(failure?20:14)<=frame.buttonY,"说明覆盖按钮");
                    check(frame.index(frame.gridX,frame.gridY,0)==0,"首格");
                    check(frame.index(frame.gridX,frame.gridY,1)==frame.columns,"滚动一整行");
                    check(frame.index(frame.gridX,frame.detailY,1)<0,"说明区不是材料");
                    check(frame.index(frame.gridX-1,frame.gridY,0)<0,"边界之外不能命中");
                    check(frame.index(frame.gridX+(frame.columns-1)*frame.cell,frame.gridY+(frame.rows-1)*TaskMonitorView.SLOT,frame.maxScroll)<85,"最后一页空位不可操作");
                    check(frame.action(frame.x+frame.width-18,frame.buttonY+6,false)==TaskMonitorView.STOP,"停止按钮");
                    check(frame.action(frame.x+frame.width-18,frame.buttonY+6,true)==TaskMonitorView.CLOSE,"关闭按钮");
                    check(frame.action(frame.x+14,frame.buttonY+6,true)==TaskMonitorView.REVIEW,"查看路线");
                    check(frame.action(frame.x+14,frame.buttonY+6,false)==0,"运行时禁止查看路线");
                    check(frame.action(frame.x+14,frame.buttonY+20,true)==0,"底边不属于按钮");
                }
            }
        }
        TaskMonitorView.Layout tiny=new TaskMonitorView.Layout(320,240,1,1,false);
        check(tiny.rows==1,"单项材料不留第二行空槽");
        check(tiny.maxScroll==0&&tiny.index(tiny.gridX+tiny.cell,tiny.gridY,0)<0,"最后一个图标后没有操作");
        check(TaskMonitorView.progress(2,3,100)==66&&TaskMonitorView.progress(0,0,100)==0,"未知总量不虚报进度");
        check(TaskMonitorView.progress(Integer.MAX_VALUE,Integer.MAX_VALUE,300)==300,"大目标不溢出");
        check(TaskMonitorView.amount(-1).equals("—")&&TaskMonitorView.amount(0).equals("0"),"未知库存不能写成零");
        check(TaskMonitorView.sameRun("a","1","a","1"),"本轮正常操作");
        check(!TaskMonitorView.sameRun("a","1","a","2"),"上轮按钮不能操作新任务");
        check(!TaskMonitorView.sameRun("a",null,"b",null),"失去轮次的终态仍按世界隔离");
        check(TaskMonitorView.sameRun("a",null,"a",null),"已结束的窗口仍允许查看");
        java.util.Map<String,Object> state=new java.util.LinkedHashMap<>();
        java.util.Map<String,Object> supply=new java.util.LinkedHashMap<>();
        supply.put("token","request");supply.put("identity","dust");supply.put("amount",1);
        state.put("serialSupply",supply);state.put("serialRoute",java.util.Collections.emptyMap());
        state.put("taskMonitor",new TaskMonitor().snapshot());
        supply.put("phase","CHOOSE");
        check(TaskRunInputLock.activePrompt(state)==supply,"保留需要玩家选择的补料界面");
        supply.put("phase","UNAVAILABLE");
        state.put("serialRouteRunning",false);
        check(TaskRunInputLock.activePrompt(state)==null,"无法补料后保留完整监控和原因");
        System.out.println("TaskMonitorViewTest: 32 layouts and quantity checks passed");
    }
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}}
}
