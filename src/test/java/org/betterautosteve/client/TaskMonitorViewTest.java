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
                    if(failure){
                        check(frame.detailY+frame.details*20<=frame.gridY-13,"定位在材料格前，说明不覆盖盘点标题");
                        check(frame.gridY+frame.rows*TaskMonitorView.SLOT<=frame.buttonY,"材料不覆盖按钮");
                    }else{
                        check(frame.gridY+frame.rows*TaskMonitorView.SLOT<=frame.detailY,"材料行与说明重叠");
                        check(frame.detailY+frame.details*14<=frame.buttonY,"说明覆盖按钮");
                    }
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
        state.put("index",7);state.put("nodeCount",8);
        TaskMonitor monitor=new TaskMonitor();
        check(TaskMonitorView.progressLabel(true,state,monitor.snapshot()).isEmpty(),"联机盘点次数不能充当合成进度");
        monitor.batch(2);
        check(TaskMonitorView.progressLabel(true,state,monitor.snapshot()).equals("合成 2 / 2"),"双端使用同一批次进度");
        check(TaskMonitorView.progressLabel(false,state,monitor.snapshot()).equals("合成 2 / 2"),"单人进度格式不变");
        check(TaskMonitorView.progressLabel(true,state,null).equals("第 8 / 8 步"),"无回执的旧上下文保留步骤提示");
        state.put("phase","BLOCKED");
        state.put("reason","节点 23：旧编程电路未清空：编程电路写入前复核失败，未写入");
        check(TaskMonitorView.status(state,true,false,true).equals("任务受阻"),"其他材料的缺口不能覆盖电路阻断");
        state.put("batchFeedState","COLLECTED");
        state.put("reason","取回模具前背包持续变化，复核三次仍未稳定，尚未取回模具");
        check(TaskMonitorView.status(state,true,false,true).equals("任务受阻"),"其他分支的缺口不能覆盖取回模具的实际停因");
        state.remove("batchFeedState");
        state.put("reason","逐槽批次缺少已冻结候选身份");
        check(TaskMonitorView.status(state,true,false,true).equals("模组异常"),"内部异常优先于残留缺口");
        state.put("reason","无法核实缺料候选：权限变化");
        check(TaskMonitorView.status(state,true,false,true).equals("任务受阻"),"无法核实不能当作缺料");
        state.put("failureReason","缺少材料");
        check(TaskMonitorView.status(state,true,false,true).equals("缺少材料"),"标题使用实际停因，不用外层摘要");
        state.remove("failureReason");
        state.put("reviewIndex",3);
        check(TaskMonitorView.reviewLabel(state).equals("查看路线"),"无可靠步骤身份时只显示查看路线");
        state.put("reviewNodeId","input-node");
        check(TaskMonitorView.reviewLabel(state).equals("查看第 4 步配置"),"已知步骤保留原按钮");
        state.remove("reviewNodeId");
        state.remove("reviewIndex");
        for(String reason:new String[]{"节点 3：仅从现货供应，缺少 3 件","缺少材料，当前缺口未选择补料任务","工作台合成缺料：铁锭"}){
            state.put("reason",reason);
            check(TaskMonitorView.status(state,true,false,true).equals("缺少材料"),"真实缺料仍要显示 "+reason);
        }
        state.put("phase","COMPLETED");
        check(TaskMonitorView.status(state,true,false,true).equals("任务已完成"),"完成优先于历史缺口");
        state.put("phase","PAUSED");
        check(TaskMonitorView.status(state,true,false,true).equals("本轮已停止"),"主动停止不等于缺料");
        check(TaskMonitorView.status(state,false,false,true).equals("执行中")
                &&TaskMonitorView.status(state,false,true,true).equals("正在停止…"),"运行中状态不变");
        state.clear();
        java.util.Map<String,Object> supply=new java.util.LinkedHashMap<>();
        supply.put("token","request");supply.put("identity","dust");supply.put("amount",1);
        state.put("serialSupply",supply);state.put("serialRoute",java.util.Collections.emptyMap());
        state.put("taskMonitor",new TaskMonitor().snapshot());
        supply.put("phase","CHOOSE");
        check(TaskRunInputLock.activePrompt(state)==supply,"保留需要玩家选择的补料界面");
        supply.put("phase","UNAVAILABLE");
        state.put("serialRouteRunning",false);
        check(TaskRunInputLock.activePrompt(state)==null,"无法补料后保留完整监控和原因");
        state.put("chainReviewToken","token");
        state.put("hostState","READY");
        state.put("episode","world");
        state.put("problemTreeScope","bookmark-group");
        state.put("problemRecipeId",null);
        check(TaskRunInputLock.reviewReady("token","world",state),"已终止且树归属明确，允许打开总览");
        state.remove("problemRecipeId");
        check(!TaskRunInputLock.reviewReady("token","world",state),"缺少定位字段的旧结果不能进入编辑");
        java.util.Map<String,Object> terminal=new java.util.LinkedHashMap<>();
        terminal.put("phase","BLOCKED");
        terminal.put("failureReviewToken","new-result");
        state.put("serialRoute",terminal);
        check("new-result".equals(TaskRunInputLock.terminalFailure(state,state,null,null,null)),
                "首刻已受阻且没有打开过监控，仍应显示摘要");
        check(TaskRunInputLock.terminalFailure(state,state,null,null,"new-result")==null,"关闭后不反复打开旧终态");
        check(TaskRunInputLock.terminalFailure(state,state,new Object(),null,null)==null,"不抢现有界面");
        java.util.Map<String,Object> stale=new java.util.LinkedHashMap<>(state);
        stale.put("episode","old-world");
        check(TaskRunInputLock.terminalFailure(stale,state,null,null,null)==null,"不同世界的快照不打开摘要");
        state.put("serialRouteRunning",true);
        check(TaskRunInputLock.terminalFailure(state,state,null,null,null)==null,"执行权未释放不打开终态");
        System.out.println("TaskMonitorViewTest: 32 layouts and quantity checks passed");
    }
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}}
}
