package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 当前树与任务范围必须在用户动作时重新核验，不能沿用另一棵树的按钮。 */
public final class TreeTaskControlTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        ExecutionPlan original=plan(3),equivalent=plan(3),changed=plan(4);
        check(TaskControlClient.treeContextReason(original,equivalent).isEmpty(),"相同原路线与数量可打开树任务");
        check(!TaskControlClient.treeContextReason(original,changed).isEmpty(),"数量变更拒绝旧上下文");
        check(!TaskControlClient.treeContextReason(original,null).isEmpty(),"没有当前树不能操作任务");
        String scope=TaskControlClient.scopeSummary(original,Arrays.asList(1),false);
        check(scope.contains("1 步")&&scope.contains("步骤 1")&&!scope.contains("步骤 2"),"悬停范围只列明确配置的步骤");
        check(TaskControlClient.scopeSummary(original,Collections.<Integer>emptyList(),false).contains("尚未配置"),"空范围给出配置提示");
        check(TaskControlClient.scopeSummary(original,Arrays.asList(1,2),true).contains("2 步"),"活动任务显示实际步骤数");
        ExecutionPlan execution=original.selectConfiguredNodes(Arrays.asList(1));
        check(TaskControlClient.originalTaskReason(execution,execution.toData()).isEmpty(),"相同原树和范围可核对原任务");
        check(!TaskControlClient.originalTaskReason(execution,original.toData()).isEmpty(),"同树整树WAL不能作为局部范围恢复");
        check(!TaskControlClient.originalTaskReason(execution,changed.selectConfiguredNodes(Arrays.asList(1)).toData()).isEmpty(),"原数量变化不能继续旧任务");
        check(!TaskControlClient.originalTaskReason(execution,null).isEmpty(),"没有原任务完整范围不开放按钮");
        java.util.Map<String,Object> previous=new java.util.LinkedHashMap<String,Object>();
        previous.put("taskId","task");previous.put("generation",2L);previous.put("worldKey","world");previous.put("episode","episode");previous.put("playerUuid","player");previous.put("dimension",0);
        previous.put("source","ACTIVE");previous.put("phase","READY");previous.put("sessionState","READY");previous.put("stepIndex",0);previous.put("confirmedRuns",0L);
        java.util.Map<String,Object> progressed=new java.util.LinkedHashMap<String,Object>(previous);progressed.put("stepIndex",1);progressed.put("confirmedRuns",1L);progressed.put("phase","SCANNING");
        java.util.Map<String,Object> state=new java.util.LinkedHashMap<String,Object>();state.put("hostState","READY");state.put("taskRecovery",progressed);
        check(TaskControlClient.pauseReason(state,previous,true).isEmpty(),"同任务正常推进进度仍可暂停");
        progressed.put("generation",3L);check(TaskControlClient.pauseReason(state,previous,true).isEmpty(),"完成批次导致代次递增仍可暂停同任务");
        progressed.put("taskId","other");check(!TaskControlClient.pauseReason(state,previous,true).isEmpty(),"旧菜单不得暂停新任务");progressed.put("taskId","task");
        progressed.put("generation",2L);progressed.put("sessionState","COMPLETED");check(!TaskControlClient.pauseReason(state,previous,true).isEmpty(),"已完成不开放暂停");
        java.util.Map<String,Object> active=new java.util.HashMap<String,Object>(previous);
        active.put("serialRouteRunning",true);active.put("hostState","READY");
        List<Object> context=Arrays.<Object>asList("world","episode","player",0);
        List<String> sent=new java.util.ArrayList<String>();
        TaskControlClient.TreeAccess unreadable=(screen,id)->{throw new IllegalArgumentException("原树无法读取");};
        check(TaskControlClient.captureForAction(true,active,context,true,unreadable,null,null,()->"stop",sent::add)==null
                &&sent.equals(Collections.singletonList("stop")),"无法读取配方树时仍能提交停止");
        active.put("serialRouteRunning",false);
        try{TaskControlClient.captureForAction(true,active,context,true,unreadable,null,null,()->"again",sent::add);
            throw new AssertionError("过时停止按钮不能开始任务");}catch(IllegalStateException expected){}
        check(sent.size()==1,"运行状态变化不发第二条指令");
        String refused=TaskControlClient.treeCaptureFailure(new java.lang.reflect.InvocationTargetException(new IllegalArgumentException("库存快照抵扣尚未适配")));
        check(refused.contains("库存快照抵扣尚未适配")&&refused.contains("关闭")&&refused.contains("未启动任务"),"入口拒绝显示实际根因及解除路径，保留原树");
        check(!TaskControlClient.treeCaptureFailure(new IllegalArgumentException("原生配方格位不唯一")).contains("库存快照"),"格位失败不建议关闭库存快照");
        java.util.ArrayList<ExecutionPlan.Node> chain=new java.util.ArrayList<ExecutionPlan.Node>();
        java.util.ArrayList<Integer> ids=new java.util.ArrayList<Integer>();
        for(int i=0;i<7;i++) {ids.add(i);chain.add(new ExecutionPlan.Node(i,"recipe"+i,identity("minecraft:iron_ingot"),i+1,1,Collections.singletonMap(identity("minecraft:iron_ore"),1L),Collections.<String,Long>emptyMap(),i==0?Collections.<Integer>emptyList():Arrays.asList(i-1),true));}
        ExecutionPlan longPlan=ExecutionPlan.compile("long",chain,Arrays.asList(6));
        String summary=TaskControlClient.scopeSummary(longPlan,ids,false);
        check(summary.contains("7 步")&&!summary.contains("下页"),"长路线只概括范围，不出现翻页入口");
        List<String> targets=Arrays.asList("目标：铁锭 ×9223372036854775807 件","目标：水 ×1000 mB");
        List<String> tip=TaskControlClient.entryTip(targets,summary,"缺少机器绑定");
        check(tip.containsAll(targets)&&tip.contains(summary)&&tip.toString().contains("缺少机器绑定"),"悬停保留目标、数量、范围及禁用原因");
        check(tip.get(0).equals(targets.get(0))&&tip.get(1).equals(summary)&&tip.get(2).equals("缺少机器绑定"),
                "首个目标和范围置于禁用原因前，长报错不能挤掉目标");
        check(!tip.toString().contains("查看")&&!tip.toString().contains("搬运"),"提示不包含旧操作入口");
        check(TaskControlClient.entryTip(targets,summary,"").size()==3,"可启动时不显示禁用提示");
        check(TaskControlClient.entryHovered(30,8,80,16,30,8)&&TaskControlClient.entryHovered(30,8,80,16,109,23),"按钮内沿可悬停");
        check(!TaskControlClient.entryHovered(30,8,80,16,30,24)&&!TaskControlClient.entryHovered(30,8,80,16,110,8)
                &&!TaskControlClient.entryHovered(30,8,80,16,40,38),"移出按钮和旧范围栏坐标均不绘制提示");
        java.util.Map<String,Object> directState=new java.util.LinkedHashMap<String,Object>();directState.put("hostState","READY");
        check(TaskControlClient.directReason(null,original,directState,true,"").contains("配置"),"直接入口无配置就地指向配置路径");
        check(TaskControlClient.directReason(null,original,directState,false,"").contains("编辑"),"直接入口配置镜头未释放时拒动作");
        check(!TaskControlClient.directReason(null,original,directState,true,"捕获失败").isEmpty(),"真实树捕获失败不开放按钮");
        progressed.put("sessionState","READY");progressed.put("phase","SCANNING");
        directState.put("taskRecovery",progressed);directState.put("taskPlan",execution.toData());
        for(String key:Arrays.asList("worldKey","episode","playerUuid","dimension")){directState.put(key,progressed.get(key));}
        check(TaskControlClient.directReason(null,original,directState,true,"").isEmpty(),"活动任务保存配置失效仍可从原树暂停，不先修配置");
        directState.put("unconfirmedTaskAction",true);
        check(TaskControlClient.directReason(null,original,directState,true,"").isEmpty(),"进行中的pending仍可暂停，不能用开始屏障阻止暂停");
        progressed.put("phase","BLOCKED");
        check(TaskControlClient.directReason(null,original,directState,true,"").contains("未知搬运"),"非运行旧任务的pending先说明阻断，不诱导重配");
        progressed.put("phase","SCANNING");directState.remove("unconfirmedTaskAction");
        check(!TaskControlClient.directReason(null,changed,directState,true,"").isEmpty(),"无保存配置暂停仍拒绝改树");
        directState.put("hostState","BLOCKED");directState.put("hostError","已绑定服务端/玩家暂离");
        String lifecycle=TaskControlClient.directReason(null,original,directState,true,"");
        check(lifecycle.contains("已绑定服务端/玩家暂离")&&lifecycle.contains("原处")&&!lifecycle.contains("退出客户端")&&!lifecycle.contains("返回标题"),"树内给实际原因及原处恢复反馈，不要求退标题或重启");
        directState.put("hostState","READY");directState.put("hostError","");
        check(TaskControlClient.directReason(null,original,directState,true,"").isEmpty(),"同世界原处恢复后暂停入口重新可用，不需恢复按钮");
        directState.remove("taskRecovery");directState.put("retiredTaskUnconfirmed",true);
        check(TaskControlClient.directReason(null,original,directState,true,"").contains("尚未持久确认"),"旧确认事实未落盘时直接说明只可配置，不拿重启或新任务清掉未知证据");
        System.out.println("TreeTaskControlTest: "+checks+" checks");
    }
    private static ExecutionPlan plan(long target) {
        ExecutionPlan.Node ingot=new ExecutionPlan.Node(1,"smelt",identity("minecraft:iron_ingot"),target,1,Collections.singletonMap(identity("minecraft:iron_ore"),1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan.Node pickaxe=new ExecutionPlan.Node(2,"craft",identity("minecraft:iron_pickaxe"),1,1,Collections.singletonMap(identity("minecraft:iron_ingot"),3L),Collections.<String,Long>emptyMap(),Arrays.asList(1),true);
        return ExecutionPlan.compile("tree",Arrays.asList(ingot,pickaxe),Arrays.asList(2));
    }
    private static String identity(String registry){return registry.length()+":"+registry+":0:null";}
    private static void check(boolean value,String message) { checks++;if(!value){throw new AssertionError(message);} }
}
