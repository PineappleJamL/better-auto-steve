package org.betterautosteve.client;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 原生窗口借用期间仍由本轮控制。未知回执必须保留原始位置和动作。 */
public final class TaskRunInputLockRemoteTest {
    private static int checks;
    private TaskRunInputLockRemoteTest(){}
    private static void check(boolean ok,String message){
        if(!ok){throw new AssertionError(message);}
        checks++;
    }
    public static void main(String[] args)throws Exception {
        Object overlay=new Object(),machine=new Object();
        check(TaskRunInputLock.remoteInputTarget(true,overlay,machine),"已请求的机器窗口拦截误操作");
        check(!TaskRunInputLock.remoteInputTarget(false,overlay,machine),"不拦截第三方自开窗口");
        check(!TaskRunInputLock.remoteInputTarget(true,overlay,overlay),"原任务界面仍由原输入处理");
        check(!TaskRunInputLock.remoteInputTarget(true,overlay,null),"关窗后恢复导航界面");
        check(!TaskRunInputLock.remoteInputTarget(true,null,machine),"不拦截未持有运行界面的事件");
        Map<String,Object> route=new LinkedHashMap<>();
        String direct="双端 · 仅已加载配置端口",fallback="仅客户端 · 原生窗口（握手超时）";
        check(TaskMonitorView.protocolHint(true,direct).equals(direct),"联机待命和监控显示已加载限制");
        check(TaskMonitorView.protocolHint(true,fallback).equals(fallback),"回退原因不被通用联机提示替换");
        check(TaskMonitorView.protocolHint(false,direct).isEmpty(),"切回单人不显示上次联机能力");
        check(!TaskMonitorView.protocolHint(true,"").contains("双端"),"握手前不冒称已获得服务端能力");
        route.put("phase","NODE");route.put("index",2);route.put("nodeCount",6);
        route.put("reason","前往核对仓库 (25,7,9)");
        check(TaskMonitorView.remoteProgress(route).equals("第 3 / 6 步"),"步骤按玩家编号显示");
        route.put("index",-1);
        check(TaskMonitorView.remoteProgress(route).isEmpty(),"盘点无节点时不虚构进度");
        route.put("phase","BLOCKED");route.put("unknown",true);
        String reason="组装机 (25,7,9) 槽 6 投料回执未知，已暂停整轮";
        route.put("reason",reason);
        List<String> lines=TaskFailureFeedback.remoteLines(route);
        route.put("failureTree","主树");
        route.put("failureRecipe",2);
        route.put("failureProduct","绝缘板");
        route.put("failureAction","投料");
        route.put("failureTarget","(25,7,9)");
        route.put("failureSlot","输入槽 6");
        route.put("failureReason","投料回执未知");
        TaskFailureFeedback pending=TaskRunInputLock.routeFailure(true,route);
        check(pending!=null&&pending.lines.get(0).equals("定位：主树 · 配方 3 · 绝缘板"),
                "联机未知结果仍需显示原配方位置");
        check(pending.lines.contains("当前动作：投料 (25,7,9) · 输入槽 6")
                &&pending.lines.toString().contains("不自动重发")
                &&!pending.lines.toString().contains("尚未投料"),"未知结果保留已知位置，不能推断未投料");
        route.put("feedState","NONE");
        route.put("batchFeedState","NONE");
        route.put("failureAction","取料");
        route.put("failureReason","导航目标冲突，请重新启动任务。");
        TaskFailureFeedback source=TaskRunInputLock.routeFailure(true,route);
        check(source.lines.contains("投料状态：本批尚未投料")&&source.lines.toString().contains("不自动重发")
                &&!source.lines.toString().contains("重新启动"),"已确认未投料也不能建议重发未知的取料动作");
        route.remove("batchFeedState");
        route.remove("feedState");
        route.remove("failureReason");
        check(TaskRunInputLock.routeFailure(false,route)!=null,"单人受阻保留原有失败详情");
        check(TaskRunInputLock.routeDetails(true,route).equals(lines),"实际监控沿用联机原因和未知警告");
        check(TaskMonitorView.status(route,true,false,false).equals("结果待核实，已暂停"),
                "未知回执优先标明已暂停，不能把未核实的结果判定为缺料");
        check(lines.get(0).equals(reason)&&lines.toString().contains("不自动重发"),"原始动作及未知警告");
        check(!lines.toString().contains("尚未投料")&&!lines.toString().contains("请重新开始"),"禁止推断投料状态");
        List<String> wrapped=TaskFailureFeedback.wrapLines(lines,10,String::length);
        check(String.join("",wrapped).equals(String.join("",lines)),"窄窗口完整展示动作和坐标");
        route.put("unknown",false);route.put("reason","仓库 (4,5,6) 无法核实");
        check(TaskFailureFeedback.remoteLines(route).size()==1,"未查仓库不能误报已投料或缺料");
        route.put("reason","缺少材料，请补料后重试。");
        Map<String,Object> row=new LinkedHashMap<>();
        row.put("identity","iron");row.put("amount",7L);row.put("fluid",false);
        route.put("reasonItems",java.util.Collections.singletonList(row));
        route.put("feedState","CONFIRMED");
        TaskFailureFeedback shortage=TaskRunInputLock.routeFailure(true,route);
        check(shortage!=null&&shortage.items.size()==1&&shortage.items.get(0).amount==7,"执行中缺料保留单人物品明细");
        route.put("unknown",true);
        pending=TaskRunInputLock.routeFailure(true,route);
        check(pending!=null&&pending.items.isEmpty()&&pending.lines.toString().contains("不自动重发")
                &&pending.lines.toString().contains("本轮已确认投料")&&!pending.lines.toString().contains("补料后重试"),
                "未知回执优先于过期缺料数据，同时保留已确认投料");
        route.put("unknown",false);
        route.put("phase","PAUSED");
        check(TaskRunInputLock.routeDetails(true,route).equals(java.util.Collections.singletonList(route.get("reason"))),
                "玩家暂停保留现场原因且不误报未知回执");
        System.out.println("TaskRunInputLockRemoteTest: "+checks+" checks passed");
    }
}
