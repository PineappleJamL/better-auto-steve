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
        route.put("phase","NODE");route.put("index",2);route.put("nodeCount",6);
        route.put("reason","前往核对仓库 (25,7,9)");
        check(TaskMonitorView.remoteProgress(route).equals("第 3 / 6 步"),"步骤按玩家编号显示");
        route.put("index",-1);
        check(TaskMonitorView.remoteProgress(route).isEmpty(),"盘点无节点时不虚构进度");
        route.put("phase","BLOCKED");route.put("unknown",true);
        String reason="组装机 (25,7,9) 槽 6 投料回执未知，已暂停整轮";
        route.put("reason",reason);
        List<String> lines=TaskFailureFeedback.remoteLines(route);
        check(lines.get(0).equals(reason)&&lines.toString().contains("不自动重发"),"原始动作及未知警告");
        check(!lines.toString().contains("尚未投料")&&!lines.toString().contains("请重新开始"),"禁止推断投料状态");
        List<String> wrapped=TaskFailureFeedback.wrapLines(lines,10,String::length);
        check(String.join("",wrapped).equals(String.join("",lines)),"窄窗口完整展示动作和坐标");
        route.put("unknown",false);route.put("reason","仓库 (4,5,6) 无法核实");
        check(TaskFailureFeedback.remoteLines(route).size()==1,"未查仓库不能误报已投料或缺料");
        System.out.println("TaskRunInputLockRemoteTest: "+checks+" checks passed");
    }
}
