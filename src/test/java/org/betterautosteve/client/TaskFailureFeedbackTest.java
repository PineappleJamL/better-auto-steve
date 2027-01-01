package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 受阻摘要只显示本轮证据，缺少信息时不引导玩家盲目重试。 */
public final class TaskFailureFeedbackTest {
    private TaskFailureFeedbackTest() { }

    public static void main(String[] args)throws Exception {
        backpackReceiptPriority();
        returnMoldFeedback();
        mixedFeedFeedback();
        circuitBatchFeedback();
        machineChecks();
        contextualSummary();
        Map<String,Object> route=new LinkedHashMap<>();
        route.put("reviewIndex",0);
        route.put("failureTarget","(8,64,19)");
        route.put("failureMachine","gt.recipe.fluidsolidifier");
        route.put("failureAction","前往仓储取模具");
        route.put("failureRecipe",27);
        route.put("failureProduct","钢板、润滑油");
        route.put("reason","节点 1：导航许可属于其它物理站点");
        route.put("feedState","NONE");
        TaskFailureFeedback conflict=TaskFailureFeedback.from(route,key->"流体固化机");
        check(conflict.reason.contains("导航目标冲突"),"正式冲突被通用提示吞掉");
        check(conflict.lines.equals(Arrays.asList("定位：主树 · 配方 28 · 钢板、润滑油","当前步骤：第 1 步 · 流体固化机",
                "当前动作：前往仓储取模具 (8,64,19)","失败原因：导航目标冲突","投料状态：本轮尚未投料","处理建议：请重新启动任务。")),"弹窗缺少现场信息");
        check(TaskFailureFeedback.from(route,key->key).lines.get(1).equals("当前步骤：第 1 步")
                &&TaskFailureFeedback.from(route,key->"").lines.get(2).endsWith("(8,64,19)"),
                "翻译缺失保留操作坐标，不显示未翻译键");
        route.remove("failureRecipe");route.remove("failureProduct");
        nodeFailureNamesProducts();
        route.put("supplyFailure",true);
        check(TaskFailureFeedback.from(route).lines.get(2).equals("当前动作：补料·前往仓储取模具 (8,64,19)"),
                "补料子任务的操作站点须标明来源");
        route.remove("supplyFailure");
        route.put("feedState","CONFIRMED");
        List<String> confirmed=TaskFailureFeedback.from(route).lines;
        check(confirmed.get(4).contains("本轮已确认投料")&&confirmed.get(5).contains("避免重复投料")
                &&!confirmed.toString().contains("重新启动"),"已投料不能照搬未投料的建议");
        route.put("reason","节点 2：真实步行停止：门需手动打开");
        String advice=TaskFailureFeedback.from(route).lines.get(5);
        check(advice.contains("手动打开")&&advice.contains("避免重复投料"),"已有投料不应吞掉门挡路的修复办法");
        route.put("reason","节点 2：门口有实体");
        advice=TaskFailureFeedback.from(route).lines.get(5);
        check(advice.contains("清空门口")&&!advice.contains("重试"),"已投料不直接引导重试");
        route.put("feedState","UNKNOWN");
        route.put("reason","导航目标冲突");
        check(!TaskFailureFeedback.from(route).lines.get(5).contains("重新启动"),"未知动作不能建议重新启动");
        route.put("reason","节点 2：java.lang.IllegalStateException: 现场库存已变化");
        List<String> unknown=TaskFailureFeedback.from(route).lines;
        check(unknown.get(4).contains("待核对")&&unknown.get(5).contains("核对")
                &&!unknown.toString().contains("重试")&&!unknown.toString().contains("Exception"),"未知动作需核对且不暴露异常类名");
        route.clear();
        route.put("reason","催化剂操作结果未确认");
        List<String> legacy=TaskFailureFeedback.from(route).lines;
        check(legacy.get(4).contains("待核对")&&!legacy.toString().contains("null")&&!legacy.toString().contains("尚未投料"),
                "旧记录不能推断未投料");
        route.put("reason","节点 28：通用物流已尝试，结果待确认；不得回滚或重发");
        List<String> pendingFeed=TaskFailureFeedback.from(route).lines;
        check(pendingFeed.get(3).contains("投料回执未确认")&&pendingFeed.get(3).contains("禁止回滚或重发")
                        &&pendingFeed.get(5).contains("核对机器输入槽")&&!pendingFeed.toString().contains("暂时无法确定受阻原因"),
                "WAL待确认投料必须显示精确原因，不能泛化为未知阻断");
        route.put("failureAction","收货（物品）");route.put("feedState","CONFIRMED");
        List<String> pendingCollect=TaskFailureFeedback.from(route).lines;
        check(pendingCollect.get(3).contains("收货回执未确认")&&pendingCollect.get(4).contains("本轮已确认投料")
                        &&pendingCollect.get(5).contains("机器输出槽")&&!pendingCollect.toString().contains("投料回执未确认"),
                "已确认投料后的收货未知必须保留投料状态，不能误称投料失败");
        route.put("reason","本轮流体动作结果待核对，保留原请求");
        List<String> pendingFluid=TaskFailureFeedback.from(route).lines;
        check(pendingFluid.get(3).contains("流体动作回执未确认")&&pendingFluid.get(5).contains("流体容器")
                        &&!pendingFluid.toString().contains("暂时无法确定受阻原因"),
                "流体待确认回执必须保留原请求并显示核对方向");
        route.put("reason","物流动作已尝试，结果待确认；不得重发或盲回滚");
        route.put("failureAction","前往仓储取料");
        List<String> pendingSource=TaskFailureFeedback.from(route).lines;
        check(pendingSource.get(3).contains("取料回执未确认")&&pendingSource.get(5).contains("仓储")
                        &&!pendingSource.toString().contains("暂时无法确定受阻原因"),
                "普通物流未知变体必须显示取料核对方向");
        route.put("reason","熔炉投料已尝试，完整结果待核对；不得重发或盲回滚");
        route.put("failureAction","投料");
        List<String> pendingFurnaceFeed=TaskFailureFeedback.from(route).lines;
        check(pendingFurnaceFeed.get(3).contains("投料回执未确认")&&pendingFurnaceFeed.get(5).contains("机器输入槽"),
                "熔炉投料未知变体必须显示投料核对方向");
        List<String> narrow=conflict.wrap(36,s->s.codePointCount(0,s.length())*9);
        check(narrow.stream().allMatch(s->s.length()<=4)&&String.join("",narrow).equals(String.join("",conflict.lines)),
                "窄屏分行保留完整动作、投料状态和建议");
        check(TaskRunInputLock.failureItemIndex(0,0,4,2)==-1&&TaskRunInputLock.failureItemIndex(2,2,4,2)==0
                &&TaskRunInputLock.failureItemIndex(1,4,4,2)==1&&TaskRunInputLock.failureItemIndex(-1,5,4,2)==-1,
                "滚动后文本、图标、行间留白的命中应与绘制一致");
        route.put("feedState","NONE");
        problem(route,"节点 110：机器 180:35,9,5 留有编程电路，本配方未配置切换","旧编程电路未清空","虚拟电路槽");
        problem(route,"节点 110：旧编程电路未清空：编程电路结果未确认，停止且禁止重发","电路回执未确认","虚拟电路槽");
        problem(route,"节点 105：编程电路结果未确认，停止且禁止重发","编程电路回执未确认","虚拟电路槽");
        problem(route,"节点 110：机器正在加工或尚有待交付产物","机器仍在加工或等待出料","输出仓");
        problem(route,"背包空间不足，无法退回合成站九宫格全部物品，已保留原物","九宫格原物已保留","腾出背包空间");
        problem(route,"合成站退回结果未知，请核对九宫格和背包，禁止重发","合成站退回结果未知","九宫格和背包");
        problem(route,"巡回站点超出有效楼层范围","站点高度","1–253");
        problem(route,"真实步行停止：前方区块尚未加载，导航暂停；站点=5","区块尚未加载","等待");
        problem(route,"输入液格 2 仍有 water 1000 mB，无法注入 lava","输入液格 2","旧液");
        problem(route,"输入槽 4 已有不同物品（2 件），无法投入当前材料","输入槽 4","原物品");
        problem(route,"同一物品槽同时绑定输入和收货，无法安全清理","同一槽","分开设置");
        problem(route,"催化剂槽物品没有本轮归还记录","催化剂","槽内物品");
        problem(route,"指定流体入口拒绝当前材料","流体入口","允许注入");
        problem(route,"指定输入槽拒绝投入当前材料","输入槽","允许放入");
        problem(route,"绑定输出位置拒绝取出匹配产物，请检查访问面","输出位置","取出权限");
        problem(route,"收货步骤尚未配置完整","收货","收货位置");
        problem(route,"催化剂节点没有有效绑定","催化剂","绑定");
        problem(route,"已完成其它授权收货槽；以下输出槽因未配置物阻塞并保留原物","输出槽","槽内物品");
        problem(route,"当前树有未绑定的实体催化剂配方","催化剂","绑定");
        problem(route,"保底产物未绑定原生输出槽","输出槽","收货位置");
        problem(route,"背包内流体足量，但载体不能按当前数量投料","流体足量","容器");
        route.put("failureAction","清理机器输入罐");
        route.put("failureTarget","(8,64,19)");
        check(TaskFailureFeedback.from(route).lines.get(2).equals("当前动作：核对流体投料"),
                "旧记录不得沿用上一次清罐动作及其可能过期的坐标");
        route.remove("failureAction");route.remove("failureTarget");
        problem(route,"来源有流体，但当前载体无法取出","无法取液","空容器");
        itemSourceBlocked();
        problem(route,"流体容器组合超过核对预算，本次尚未准备搬运","核对达到上限","日志");
        problem(route,"流体入口容量不足，无法投入设置的数量","流体入口容量","输入罐");
        fluidInput(true,"SPACE","CONFIRMED");
        fluidInput(false,"QUANTITY","NONE");
        fluidInput(false,"UNKNOWN","UNKNOWN");
        fluidInput(true,"LIMIT","NONE");
        fluidInput(true,"SOURCE","NONE");
        dependencyDetails();
        dependencyRun(false);
        dependencyRun(true);
        System.out.println("TaskFailureFeedbackTest passed");
    }

    private static void contextualSummary(){
        Map<String,Object> route=new LinkedHashMap<>();
        route.put("phase","BLOCKED");
        route.put("failureTree","补料树 · 玻璃板");
        route.put("failureRecipe",2);
        route.put("failureProduct","盖板");
        route.put("reviewIndex",4);
        route.put("reviewNodeId","input-3");
        route.put("failureStage","核对配方批次");
        route.put("failureMachine","gt.recipe.assembler");
        route.put("failureAction","复核投入");
        route.put("failureTarget","(25,7,9)");
        route.put("failureSlot","输入槽 6");
        route.put("feedState","NONE");
        route.put("batchFeedState","NONE");
        route.put("reason","无法确认本配方是否需要编程电路，已保留原设置并停止投料");
        List<String> lines=TaskFailureFeedback.from(route,key->"组装机").lines;
        check(lines.get(0).equals("定位：补料树 · 玻璃板 · 配方 3 · 盖板")
                &&lines.get(1).equals("当前步骤：第 5 步 · 核对配方批次 · 组装机"),
                "先显示所属树、配方和产物，步骤编号与实际配置一致 "+lines);
        check(lines.get(2).equals("当前动作：复核投入 (25,7,9) · 输入槽 6")
                &&lines.get(3).contains("编程电路")&&lines.contains("投料状态：本批尚未投料"),"保留现场与投料状态 "+lines);

        route.clear();
        route.put("phase","BLOCKED");
        route.put("failureStage","核对主任务和补料链接");
        route.put("failureSlot","输入槽 6");
        route.put("index",42);
        route.put("reason","服务端未确认本轮盘点范围");
        lines=TaskFailureFeedback.from(route).lines;
        check(lines.get(0).equals("定位：整轮任务")&&lines.contains("当前阶段：核对主任务和补料链接")
                &&lines.contains("失败原因：服务端未确认本轮盘点范围")
                &&!lines.toString().contains("第 43 步")&&!lines.toString().contains("输入槽 6"),
                "全局受阻显示实际阶段，未定位时不使用进度计数或孤立槽号 "+lines);
    }

    private static void backpackReceiptPriority(){
        Map<String,Object> route=new LinkedHashMap<>();
        for(String[] pair:new String[][]{
                {"背包换装结果未知，禁止重发","背包换装"},
                {"空载体合堆结果未知，请核对背包，禁止重发","空载体合堆"},
                {"工作台加工已经尝试，结果待核对；不得重发","工作台加工"},
                {"工作台上次加工结果未知，禁止重发","工作台加工"},
                {"催化剂搬运结果待核对，禁止重发","催化剂操作"}}){
            for(String feed:new String[]{"NONE","UNKNOWN","CONFIRMED"}){
                route.put("feedState",feed);
                route.put("reason","节点 48："+pair[0]+"：主背包内容已变化，需要重新检索：private-tag");
                String shown=TaskFailureFeedback.from(route).lines.toString();
                check(shown.contains(pair[1])&&shown.contains("禁止重发")&&shown.contains("背包")
                        &&!shown.contains("重新检索")&&!shown.contains("private-tag")&&!shown.contains("重试"),
                        "写后结果未知优先于背包变化附文 "+shown);
            }
        }
    }

    private static void returnMoldFeedback(){
        Map<String,Object> route=new LinkedHashMap<>();
        route.put("supplyFailure",true);
        route.put("reviewIndex",47);
        route.put("failureTarget","(25,7,9)");
        route.put("failureAction","已收货，正在取回模具");
        route.put("batchFeedState","COLLECTED");
        route.put("feedState","CONFIRMED");
        route.put("feedConfirmed","true");
        String limit="取回模具前背包持续变化，复核三次仍未稳定，尚未取回模具";
        route.put("reason",limit+"：private-tag");
        String shown=TaskFailureFeedback.from(route).lines.toString();
        check(shown.contains("第 48 步")&&shown.contains("补料·取回模具 (25,7,9)")&&shown.contains(limit)
                &&shown.contains("本批已收货，模具待取回")&&shown.contains("本轮已确认投料")&&shown.contains("避免重复投料")
                &&!shown.contains("本批尚未投料")&&!shown.contains("投料结果待")&&!shown.contains("private-tag")
                &&!shown.contains("现场已变化"),"第 48 步已收货，取回前重查耗尽不能抹除进度 "+shown);
        route.put("feedState","NONE");
        shown=TaskFailureFeedback.from(route).lines.toString();
        check(shown.contains("本批已收货，模具待取回")&&!shown.contains("本轮已确认投料")&&!shown.contains("投料结果待")
                &&!shown.contains("尚未投料"),"使用预装材料也可能收齐，不能编造投料回执 "+shown);
        route.put("failureAction","取回模具");
        route.put("feedState","UNKNOWN");
        shown=TaskFailureFeedback.from(route).lines.toString();
        check(shown.contains("本批已收货，模具待取回")&&shown.contains("本轮已确认投料")&&shown.contains("仍有回执待核实")
                &&shown.contains("避免重复投料"),"并行分支的未知回执须独立保留 "+shown);
        for(String unknown:new String[]{"催化剂操作结果未确认","催化剂搬运结果待核对，禁止重发；请检查原生窗口及光标","原生输入槽结果未知，禁止重发"}){
            route.put("reason",unknown);
            shown=TaskFailureFeedback.from(route).lines.toString();
            check(shown.contains("本批已收货，模具归还结果待核实")&&shown.contains("禁止重发")
                    &&!shown.contains("模具待取回")&&!shown.contains("尚未取回模具")&&!shown.contains("重试"),
                    "已操作但结果未知时不能声称模具仍在机器 "+shown);
        }
        route.put("failureAction","清理输入槽");
        route.put("batchFeedState","NONE");
        route.put("feedState","CONFIRMED");
        shown=TaskFailureFeedback.from(route).lines.toString();
        check(shown.contains("原生输入槽")&&shown.contains("禁止重发")&&!shown.contains("催化剂"),
                "共用原生入口的普通输入清理不能误报催化剂故障 "+shown);
        route.put("failureAction","取回模具");
        route.put("reason","主背包内容已变化，需要重新检索");
        shown=TaskFailureFeedback.from(route).lines.toString();
        check(shown.contains("主背包内容已变化")&&shown.contains("本轮已确认投料")&&!shown.contains("现场已变化")
                &&!shown.contains("尚未投料")&&!shown.contains("已收货"),"旧版归还记录只显示可证实的进度 "+shown);
    }

    private static void mixedFeedFeedback(){
        Map<String,Object> route=new LinkedHashMap<>();
        route.put("feedState","UNKNOWN");
        route.put("feedConfirmed","true");
        route.put("reason","节点 6：通用物流已尝试，结果待确认；不得回滚或重发");
        for(String batch:new String[]{"UNKNOWN","NONE","CONFIRMED"}){
            route.put("batchFeedState",batch);
            String shown=TaskFailureFeedback.from(route).lines.toString();
            String current="UNKNOWN".equals(batch)?"本批投料结果待核实":"NONE".equals(batch)?"本批尚未投料":"本批已投料";
            check(shown.contains(current)&&shown.contains("本轮已确认投料")&&shown.contains("避免重复投料")
                    &&shown.contains("待核实")&&shown.contains("禁止回滚或重发")&&!shown.contains("重试"),
                    "同轮已有投料和未知回执不能相互覆盖 "+shown);
        }
        route.put("feedConfirmed","false");
        route.put("batchFeedState","UNKNOWN");
        check(!TaskFailureFeedback.from(route).lines.toString().contains("本轮已确认投料"),"未知动作不能推定本轮曾经投料");
        route.put("feedState","CONFIRMED");
        route.put("batchFeedState","NONE");
        String limit="写入前背包或候选槽持续变化，复核三次仍未稳定，本次动作未执行";
        route.put("reason","节点 12："+limit+"：private-tag");
        String shown=TaskFailureFeedback.from(route).lines.toString();
        check(shown.contains(limit)&&shown.contains("本批尚未投料")&&shown.contains("避免重复投料")
                &&!shown.contains("private-tag")&&!shown.contains("重试"),"重查用尽必须准确指明本次未执行 "+shown);
    }

    private static void circuitBatchFeedback(){
        Map<String,Object> route=new LinkedHashMap<>();
        route.put("reviewIndex",22);
        route.put("supplyFailure",true);
        route.put("failureAction","前往机器投料");
        route.put("failureTarget","(8,64,19)");
        route.put("reason","节点 23：旧编程电路未清空：编程电路写入前复核失败，未写入：分片背包原始物品或槽位变化 private-tag");
        route.put("feedState","CONFIRMED");
        route.put("batchFeedState","NONE");
        String shown=TaskFailureFeedback.from(route).lines.toString();
        check(shown.contains("第 23 步")&&shown.contains("补料·自动清空编程电路 (8,64,19)")
                &&shown.contains("写入前复核失败，未写入")&&shown.contains("背包")&&!shown.contains("private-tag")
                &&shown.contains("本批尚未投料")&&shown.contains("本轮已确认投料")&&shown.contains("避免重复投料")
                &&!shown.contains("回执未确认")&&!shown.contains("缺少材料"),"写前失败和全轮已投必须分开 "+shown);
        route.put("reason","节点 23：编程电路写入前复核失败，未写入");
        route.put("feedState","NONE");
        route.remove("supplyFailure");
        shown=TaskFailureFeedback.from(route).lines.toString();
        check(shown.contains("设置编程电路")&&shown.contains("写入前复核失败，未写入")&&shown.contains("本批尚未投料")&&!shown.contains("背包"),
                "手动设置没有背包变化证据时不能猜测原因 "+shown);
        route.put("reason","编程电路写入前复核失败，未写入：分片背包上下文或权限变化");
        shown=TaskFailureFeedback.from(route).lines.toString();
        check(shown.contains("权限")&&!shown.contains("背包物品或槽位发生变化"),"权限变化不能误报物品变化 "+shown);
        route.put("reason","节点 23：旧编程电路未清空：编程电路结果未确认，停止且禁止重发");
        route.put("batchFeedState","UNKNOWN");
        route.put("feedState","CONFIRMED");
        shown=TaskFailureFeedback.from(route).lines.toString();
        check(shown.contains("本批投料结果待核实")&&shown.contains("本轮已确认投料")
                &&shown.contains("禁止重发")&&!shown.contains("未写入")&&!shown.contains("重试"),"写后未知不得误判未投 "+shown);
        route.put("batchFeedState","CONFIRMED");
        shown=TaskFailureFeedback.from(route).lines.toString();
        check(shown.contains("本批已投料")&&shown.contains("避免重复投料"),"本批投料已确认 "+shown);
        route.put("feedState","UNKNOWN");
        shown=TaskFailureFeedback.from(route).lines.toString();
        check(shown.contains("本批已投料")&&shown.contains("本轮投料结果待核对")&&shown.contains("避免重复投料"),
                "本批已投不能替代本轮其他待核对的回执 "+shown);
        route.put("reason","节点 23：无法核实缺料候选：private-tag");
        shown=TaskFailureFeedback.from(route).lines.toString();
        check(!shown.contains("缺少材料")&&shown.contains("无法核实缺料候选")&&!shown.contains("private-tag"),
                "核实失败不是材料短缺 "+shown);
    }

    private static void machineChecks(){
        Map<String,Object> route=new LinkedHashMap<>();
        route.put("reviewIndex",24);
        route.put("failureAction","核对当前配方步骤，本批执行已停止");
        route.put("failureTarget","(6,9,20)");
        route.put("reason","节点 25：切换配方前须清理已配置输入并复核");
        for(String state:Arrays.asList("NONE","CONFIRMED")){
            route.put("feedState",state);
            String shown=TaskFailureFeedback.from(route).lines.toString();
            check(shown.contains("第 25 步")&&shown.contains("(6,9,20)")&&shown.contains("已配置输入")
                    &&shown.contains("催化剂槽")&&!shown.contains("暂时无法确定")&&!shown.contains("缺少材料")
                    &&shown.contains("NONE".equals(state)?"尚未投料":"避免重复投料"),"切换前复核失败须保留位置和投料状态 "+shown);
        }
        route.put("feedState","NONE");
        route.put("reason","节点 25：切换配方前须清理已配置输入并复核；输入槽 5 现有 gregtech:gt.metaitem.01@24502 ×1");
        TaskFailureFeedback detail=TaskFailureFeedback.from(route);
        check(detail.lines.toString().contains("输入槽 5")&&detail.items.size()==1
                &&detail.items.get(0).identity.equals("23:gregtech:gt.metaitem.01:24502:null"),"真实占槽实物和原生槽号");
        problem(route,"催化剂已变化，停止投料；催化剂槽 6 已空","催化剂槽 6 已空","催化剂槽");
        problem(route,"催化剂已变化，停止投料；催化剂槽 6 现有 gregtech:gt.metaitem.01@24502#nbt-1234567890abcdef ×1",
                "@24502","催化剂槽");
        problem(route,"机器存在未授权清理的残留输入","不能自动清理","输入");
        problem(route,"机器归属发生变化或与在途配方冲突，已停止操作","机器归属","并行");
        problem(route,"机器或关联接口区块尚未加载","区块尚未加载","加载");
        problem(route,"输入槽中有未授权材料，催化剂保留原位；输入槽 5 现有 gregtech:gt.metaitem.01@24502 ×1","输入槽 5","绑定输入槽");
        problem(route,"原生目标槽拒绝该催化剂","拒绝放入","催化剂");
        problem(route,"当前玩家无权使用催化剂机器","无权","权限");
        problem(route,"首次投料前输入罐现货已变化，请重新核对","输入罐","流体");
        problem(route,"补液准备期间输入罐现货已变化，未发送新投料","输入罐","流体");
        problem(route,"无权检查机器或关联接口","无权检查","权限");
        problem(route,"多方块结构尚未稳定","多方块结构","控制器");
        problem(route,"接口未绑定有效的多方块控制器","未绑定","控制器");
        problem(route,"普通机器无法确认可安全切换配方","无法确认","共用");
        problem(route,"已核对的输入罐流体或数量发生变化，请重新核对","输入罐流体或数量","输入罐");
        problem(route,"输入罐预装液量已改变，请重新核对","输入罐流体或数量","输入罐");
        problem(route,"无法确认本配方是否需要编程电路，已保留原设置并停止投料","是否需要编程电路","配方");
        problem(route,"本配方需要编程电路，另有输入仓残留电路，请核对各仓设置","另有输入仓","电路");
        problem(route,"本配方需要编程电路，请在首次投入前配置“设置编程电路”及编号","需要编程电路","设置编程电路");
        problem(route,"输入罐异液已被其它配方预留，不能抽出","其他配方预留","预留");
        problem(route,"催化剂路线的物品回执未确认","物品回执未确认","背包");
        problem(route,"催化剂已变化，停止投料","催化剂","催化剂槽");
        route.put("feedState","UNKNOWN");
        problem(route,"催化剂操作结果未确认","禁止重发","机器和背包");
        problem(route,"催化剂路线的物品回执未确认","禁止重发","机器和背包");
    }

    private static void itemSourceBlocked()throws Exception{
        Map<String,Object> route=new LinkedHashMap<>();
        route.put("reviewIndex",102);
        route.put("failureMachine","gt.recipe.assembler");
        route.put("failureAction","前往仓储取料");
        route.put("failureTarget","(15,64,20)");
        route.put("reason","节点 103：来源有材料，但当前无法取到背包");
        route.put("supplyFailure",true);
        route.put("feedState","CONFIRMED");
        TaskFailureFeedback note=TaskFailureFeedback.from(route,key->"组装机");
        String shown=String.join("",note.lines);
        check(note.lines.get(1).contains("第 103 步 · 组装机")&&note.lines.get(2).contains("补料·取料到背包")
                &&!shown.contains("(15,64,20)"),"末站不一定是找到材料却无法取出的来源 "+shown);
        check(note.lines.get(3).contains("来源有材料，但无法取到背包")&&!shown.contains("暂时无法确定")
                &&!shown.contains("背包空间不足")&&!shown.contains("缺少材料"),"不能把取料失败定性为满包或缺料 "+shown);
        check(shown.contains("来源槽是否允许取出")&&shown.contains("可取的共享仓")&&shown.contains("本轮已确认投料")
                &&shown.contains("避免重复投料")&&!shown.contains("重试"),"受阻建议应保留投料提醒 "+shown);
        List<String> narrow=note.wrap(108,s->s.codePointCount(0,s.length())*9);
        check(narrow.stream().allMatch(s->s.length()<=12)&&String.join("",narrow).equals(shown),"窄屏丢失取料建议");
        route.put("feedState","NONE");
        route.remove("supplyFailure");
        route.put("failureAction","前往仓储取模具");
        List<String> catalyst=TaskFailureFeedback.from(route).lines;
        check(catalyst.get(2).contains("取模具")&&!catalyst.get(2).contains("补料")
                &&catalyst.get(4).contains("尚未投料")&&catalyst.get(5).contains("允许取出"),"普通任务保留催化剂动作");
        route.put("feedState","UNKNOWN");
        List<String> unknown=TaskFailureFeedback.from(route).lines;
        check(unknown.get(4).contains("待核对")&&unknown.get(5).contains("先核对")&&!unknown.toString().contains("重试"),
                "取料受阻不能覆盖未知回执保护");
    }

    private static void nodeFailureNamesProducts(){
        Map<String,Object> route=new LinkedHashMap<>();
        route.put("reviewIndex",27);
        route.put("failureRecipe",17);
        route.put("failureProduct","合成树 → 钢板 → 高级电路板");
        route.put("feedState","UNKNOWN");
        route.put("reason","节点 28：分片库存回调改变原始物品");
        List<String> shown=TaskFailureFeedback.from(route).lines;
        check(shown.get(0).contains("配方 18 · 合成树 → 钢板 → 高级电路板")&&shown.get(3).contains("库存期间")
                        &&shown.get(4).contains("待核对"),
                "节点报错需显示产物路径并说明库存变化，保持待核对状态 "+shown);
    }

    private static void fluidInput(boolean preflight,String cause,String feed){
        String oxygen="6:oxygen:compound{private-tag}";
        boolean unknown="UNKNOWN".equals(cause);
        long available=unknown?-1:"SOURCE".equals(cause)?4000:138000;
        SerialRouteRun.Progress obstacle=SerialRouteRun.Progress.blockedFluidInput(
                oxygen,6000,available,unknown?-1:5,cause);
        GenericFluidPort.Address tank=new GenericFluidPort.Address("world",0,25,66,26,0);
        SerialRoute.Node before=new SerialRoute.Node("first",SerialRoute.Kind.FLUID_INPUT,oxygen,3000,null,tank);
        SerialRoute.Node input=new SerialRoute.Node("second",SerialRoute.Kind.FLUID_INPUT,oxygen,3000,null,tank);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,
                preflight?Arrays.asList(before,input):Collections.singletonList(input));
        if(preflight){
            SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(7,"chemical",
                    Arrays.asList(before.id,input.id),Collections.emptyMap());
            route=route.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        }
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteRun.Ports(){
            public Boolean goalMet()throws Exception{
                if(preflight){throw new SerialRouteRun.FluidInputFailure(input.id,obstacle);}
                return false;
            }
            public SerialRoute.Node plannedNode(SerialRoute.Node node){return preflight?null:node;}
            public SerialRouteRun.Progress step(SerialRoute.Node n,long remaining){return obstacle;}
            public SerialRouteRun.Progress finishRound(){throw new AssertionError("受阻不应派发下一批");}
            public Map<String,String> failureDetails(){
                Map<String,String> details=new LinkedHashMap<>();
                details.put("feedState",feed);
                details.put("failureAction",preflight?"清理机器输入罐":"流体投料");
                details.put("failureTarget",preflight?"(8,64,19)":"(25,66,26)");
                return details;
            }
            public Map<String,String> batchFailureDetails(int recipe,SerialRoute.Node node){
                check(node==input&&recipe==(preflight?7:-1),"同一流体的多个节点应按实际受阻的配方与节点定位");
                Map<String,String> details=failureDetails();
                details.put("failureTarget","(25,66,26)");
                return details;
            }
        });
        run.tick();run.tick();
        Map<String,Object> status=new LinkedHashMap<>(run.status());
        status.put("supplyFailure",preflight);
        TaskFailureFeedback note=TaskFailureFeedback.from(status);
        String shown=note.lines.toString(),log=TaskFailureFeedback.fluidInputLog(status.get("reasonItems"));
        check("BLOCKED".equals(status.get("phase"))&&run.missing()==null&&input.id.equals(status.get("reviewNodeId"))
                &&Integer.valueOf(preflight?1:0).equals(status.get("reviewIndex")),"流体阻断必须定位当前输入且不能触发补料");
        check(note.items.size()==1&&note.items.get(0).fluid&&note.items.get(0).identity.equals(oxygen)
                &&note.items.get(0).amount==6000&&shown.contains("需 6000 mB")&&shown.contains("(25,66,26)")
                &&!shown.contains("清理机器输入罐")&&!shown.contains("缺少材料")&&!shown.contains("暂时无法确定受阻原因")
                &&!shown.contains("private-tag")&&!log.contains("private-tag")&&!status.get("reason").toString().contains("private-tag")
                &&log.contains("material=oxygen")&&log.contains("required=6000")&&log.contains("fluidInput="+cause),
                "界面与日志应展示所需流体和数量，禁止泄露标签 "+shown+log);
        check(preflight==shown.contains("本批尚未派发")&&preflight==shown.contains("补料·"),"本批与本轮应区分 "+shown);
        if(preflight){check(shown.contains("配方 8")&&Integer.valueOf(7).equals(status.get("failureRecipe")),"玩家编号与原始配方编号 "+shown);}
        if(!unknown){check(shown.contains("可用 "+available+" mB")&&shown.contains("空位 5")&&log.contains("emptySlots=5"),"可用量与空间 "+shown);}
        if("SOURCE".equals(cause)){check(shown.contains("取液容量")&&shown.contains("兼容的空容器")&&shown.contains("腾出"),"取液容量 "+shown);}
        if("SPACE".equals(cause)){check(shown.contains("返还")&&shown.contains("腾出")&&shown.contains("避免重复投料"),"返还空间 "+shown);}
        if("QUANTITY".equals(cause)){check(shown.contains("按量")&&!shown.contains("空间不足"),"数量不匹配不能归因于空间 "+shown);}
        if("LIMIT".equals(cause)){check(shown.contains("上限")&&shown.contains("日志"),"核对受限不能归因于空间 "+shown);}
        if(unknown){check(!shown.contains("-1")&&!shown.contains("空间不足")&&shown.contains("待核对")&&!shown.contains("重试"),
                "未知证据与回执不得冒充已确认 "+shown);}
    }

    private static void dependencyRun(boolean limited){
        String material="23:gregtech:gt.metaitem.01:2856:compound{private-tag}";
        SerialRecipePlan.DependencyFailure failure=limited
                ?new SerialRecipePlan.DependencyFailure(-1,null,false,0,0,true)
                :new SerialRecipePlan.DependencyFailure(51,material,false,32,28,false);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Collections.emptyList());
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteRun.Ports(){
            public Boolean goalMet()throws Exception{
                if(limited){throw new SerialRouteRun.NodeFailure(-1,failure);}
                throw failure;
            }
            public SerialRouteRun.Progress step(SerialRoute.Node n,long remaining){throw new AssertionError("不能投料");}
            public SerialRouteRun.Progress finishRound(){throw new AssertionError("不能推进");}
            public Map<String,String> failureDetails(){return Collections.singletonMap("feedState","CONFIRMED");}
        });
        run.tick();
        Map<String,Object> status=run.status();
        TaskFailureFeedback note=TaskFailureFeedback.from(status);
        String shown=note.lines.toString(),log=TaskFailureFeedback.dependencyLog(status.get("dependency"));
        check("BLOCKED".equals(status.get("phase"))&&run.missing()==null&&shown.contains("避免重复投料")
                &&!shown.contains("private-tag")&&!log.contains("private-tag")&&!shown.contains("缺少材料"),"不得生成补料或泄露标签 "+shown);
        if(limited){
            check(shown.contains("上限")&&!shown.contains("配方 0")&&note.items.isEmpty()
                    &&log.contains("searchLimited=true"),"未定位时不能假定第一个配方 "+shown);
        }else{
            check(note.items.size()==1&&note.items.get(0).identity.equals(material)&&note.items.get(0).amount==32
                    &&shown.contains("配方 52")&&shown.contains("需 32 件")&&shown.contains("可用 28 件")
                    &&log.contains("dependencyRecipe=51")&&log.contains("gt.metaitem.01@2856")&&log.contains("available=28"),
                    "执行终态完整保留所需材料、用量和诊断 "+shown+log);
        }
    }

    private static void dependencyDetails(){
        Map<String,Object> route=new LinkedHashMap<>();
        route.put("reason","已规划配方之间的实物依赖无法按完整配方顺序满足");
        route.put("feedState","CONFIRMED");
        route.put("supplyFailure",true);
        route.put("failureRecipe",51);
        Map<String,Object> proof=new LinkedHashMap<>();
        proof.put("recipeId",51);proof.put("identity","5:water:null");proof.put("fluid",true);
        proof.put("required",1000L);proof.put("available",250L);proof.put("searchLimited",false);
        route.put("dependency",proof);
        TaskFailureFeedback seen=TaskFailureFeedback.from(route);
        String shown=seen.lines.toString();
        check(shown.contains("配方 52")&&shown.contains("顺序")&&shown.contains("需 1000 mB")
                &&shown.contains("可用 250 mB")&&shown.contains("避免重复投料")&&!shown.contains("water")
                &&!shown.contains("补料后重试")&&!shown.contains("模组异常"),"配方与首批实物核对依据 "+shown);
        proof.put("searchLimited",true);proof.put("identity",null);proof.put("required",0L);proof.put("available",0L);
        shown=TaskFailureFeedback.from(route).lines.toString();
        check(shown.contains("上限")&&!shown.contains("需 0")&&!shown.contains("缺少材料"),"超预算不能虚构材料缺口 "+shown);
        route.remove("dependency");
        check(TaskFailureFeedback.from(route).reason.contains("顺序"),"旧版日志的排序受阻需有明确提示");
    }

    private static void problem(Map<String,Object> route,String reason,String cause,String advice){
        route.put("reason","节点 1："+reason);
        List<String> lines=TaskFailureFeedback.from(route).lines;
        check(lines.get(3).contains(cause)&&lines.get(5).contains(advice),"缺少具体修复建议 "+lines);
    }

    private static void check(boolean passed,String message){
        if(!passed){throw new AssertionError(message);}
    }
}
