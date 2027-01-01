package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 带催化剂的树中，普通配方首条检查点异步失败仍须能定位本批，不能误导玩家补料。 */
public final class SerialBatchFailureFeedbackTest {
    private SerialBatchFailureFeedbackTest(){}

    public static void main(String[] args)throws Exception {
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.bag.set(0,new Stack("other",1,64,64));
        access.bag.set(1,new Stack("material",8,64,64));
        Endpoint slot=Endpoint.inventory("world",0,12,64,20,12,6,1);
        Endpoint output=slot.inventorySlot(12,9,1);
        Endpoint mold=Endpoint.inventory("world",0,22,64,20,12,6,1);
        String key="{\"handlerName\":\"gt.recipe.alloysmelter\"}";
        ExecutionPlan.Node press=new ExecutionPlan.Node(19,"press","other",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap("mold",1L));
        ExecutionPlan.Node alloy=new ExecutionPlan.Node(20,key,"product",2,1,Collections.singletonMap("material",4L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("batch",Arrays.asList(press,alloy),Arrays.asList(19,20));
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Arrays.asList(
                new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null),
                new SerialRoute.Node("press",SerialRoute.Kind.ITEM_INPUT,"raw",1,mold.inventorySlot(12,5,1),null),
                new SerialRoute.Node("other",SerialRoute.Kind.ITEM_OUTPUT,"other",1,mold.inventorySlot(12,9,1),null),
                new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"material",4,slot,null),
                new SerialRoute.Node("finish",SerialRoute.Kind.ITEM_OUTPUT,"product",1,output,null)))
                .withCatalystBindings(Collections.singletonList(CatalystRouteBindings.Binding.forSlots(19,"press",
                        Collections.singletonMap("mold",mold),"setup")));
        Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
        for(SerialRoute.Node node:route.nodes){
            if(node.item!=null){limits.put(SerialRecipeConfiguration.itemKey(node.item,node.identity),SerialRecipeConfiguration.Capacity.item(64,64));}
        }
        route=route.withRecipes(new SerialRecipeConfiguration(Arrays.asList(
                new SerialRecipeConfiguration.Group(19,"press",Arrays.asList("setup","press","other"),limits),
                new SerialRecipeConfiguration.Group(20,key,Arrays.asList("feed","finish"),limits))));
        CatalystLedger ledger=new CatalystLedger(access.file.getParent(),route,plan);
        access.catalystLedger=ledger;
        CatalystRunFile checkpoint=new CatalystRunFile(ledger,Runnable::run,()->{
            throw new IllegalArgumentException("逐槽候选批次尚未接入槽级搬运与 WAL 确认");
        });
        SerialRouteWorldPort.CatalystOperations operations=new SerialRouteWorldPort.CatalystOperations(){
            public SerialRouteRun.Progress prepare(CatalystRouteBindings.Stage stage,CatalystRunFile file,
                    SerialRouteWorldPort.CatalystSupply supply){throw new AssertionError();}
            public void requireInPlace(CatalystRouteBindings.Stage stage){throw new AssertionError();}
            public SerialRouteRun.Progress returnCatalysts(CatalystLedger.Snapshot snapshot,CatalystRunFile file,
                    SerialRouteWorldPort.CatalystSupply supply){throw new AssertionError();}
        };
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null,
                Collections.emptyList(),checkpoint,operations);
        SerialRouteRun run=SerialRouteRun.withCatalysts(route,port);
        for(int i=0;i<80&&run.running();i++){access.sequence++;run.tick();}
        Map<String,Object> report=new LinkedHashMap<>(run.status());
        check("BLOCKED".equals(report.get("phase"))&&String.valueOf(report.get("reason")).contains("逐槽候选批次")
                &&access.actions.isEmpty()&&ledger.read().revision==0,"首批写前校验应在实物动作前失败 "+report);
        check("feed".equals(report.get("reviewNodeId"))&&Integer.valueOf(3).equals(report.get("reviewIndex"))
                &&"(12,64,20)".equals(report.get("failureTarget")),"不能丢失待派发的节点和坐标 "+report);
        TaskFailureFeedback feedback=TaskFailureFeedback.from(report,k->"合金炉");
        String shown=feedback.lines.toString();
        check(shown.contains("合金炉")&&Integer.valueOf(20).equals(report.get("failureRecipe"))&&shown.contains("本批尚未派发")
                &&shown.contains("模组异常")&&shown.contains("逐槽")&&shown.contains("日志")
                &&!shown.contains("Exception")&&!shown.contains("缺料"),"显示具体失败阶段和建议 "+shown);
        check(feedback.items.size()==1&&"material".equals(feedback.items.get(0).identity)
                &&feedback.items.get(0).amount==8,"只展示该批实际材料及数量");
        report.put("feedState","CONFIRMED");
        report.put("supplyFailure",true);
        shown=TaskFailureFeedback.from(report).lines.toString();
        check(shown.contains("补料·")&&shown.contains("避免重复投料")&&shown.contains("本批尚未派发"),"区分此前已投和本批未派发");
        report.put("feedState","UNKNOWN");
        shown=TaskFailureFeedback.from(report).lines.toString();
        check(shown.contains("待核对")&&!shown.contains("重试"),"未知回执不引导重试");
        report.clear();
        report.put("reason","java.lang.IllegalStateException: 指定输入槽拒绝投入当前材料");
        check(!TaskFailureFeedback.from(report).reason.contains("模组异常"),"原生拒绝仍是现场受阻");
        for(boolean known:new boolean[]{true,false}){
            checkPreflight(route,port,known);
        }
        checkShortage(route,port,true);
        checkShortage(route,port,false);
        checkRound(route,port,true);
        checkRound(route,port,false);
        checkAllocationFailure(false);
        checkAllocationFailure(true);
        report.put("reason","java.lang.IllegalArgumentException: 冻结批次数量超出已保存容量或缺少保底收货上限");
        feedback=TaskFailureFeedback.from(report);
        check(feedback.reason.contains("模组异常")&&!feedback.reason.contains("检查槽位"),"批次记录异常不能提示机器空间不足");
        System.out.println("SerialBatchFailureFeedbackTest: batch, preflight and allocation checks passed");
    }

    private static void checkShortage(SerialRoute route,SerialRouteWorldPort port,boolean identified){
        SerialRouteRun.Missing missing=SerialRouteRun.Missing.preflight("material",false,1,4,identified?3:-1,
                Collections.emptyList());
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteRun.Ports(){
            public Boolean goalMet(){return false;}
            public SerialRouteRun.Missing preflightMissing(){return missing;}
            public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){throw new AssertionError();}
            public SerialRouteRun.Progress finishRound(){throw new AssertionError();}
            public Map<String,String> failureDetails(){return Collections.singletonMap("failureTarget","(99,64,99)");}
            public Map<String,String> batchFailureDetails(int recipe,SerialRoute.Node node){return port.batchFailureDetails(recipe,node);}
        });
        run.tick();
        run.stopForMissing("缺少材料");
        Map<String,Object> state=run.status();
        check("BLOCKED".equals(state.get("phase"))&&"核对材料".equals(state.get("failureStage"))
                &&"material".equals(state.get("failureMaterial")),"补料无解仍保留缺口身份 "+state);
        check(identified
                ? Integer.valueOf(20).equals(state.get("failureRecipe"))&&"feed".equals(state.get("reviewNodeId"))
                    &&"(12,64,20)".equals(state.get("failureTarget"))&&"输入槽 6".equals(state.get("failureSlot"))
                : state.get("failureRecipe")==null&&state.get("reviewNodeId")==null
                    &&state.get("failureTarget")==null&&state.get("failureSlot")==null,
                "缺料只使用唯一已确认的计划端点，不能借用上一次核对位置 "+state);
    }

    private static void checkRound(SerialRoute route,SerialRouteWorldPort port,boolean identified){
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteRun.Ports(){
            public Boolean goalMet(){return false;}
            public SerialRoute.Node plannedNode(SerialRoute.Node node){return "finish".equals(node.id)?node:null;}
            public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){return SerialRouteRun.Progress.done();}
            public SerialRouteRun.Progress finishRound(){return identified
                    ?SerialRouteRun.Progress.blockedAt("未确认收货","finish"):SerialRouteRun.Progress.blocked("未确认收货");}
            public int failureBatchRecipe(){return 20;}
            public Map<String,String> batchFailureDetails(int recipe,SerialRoute.Node node){return port.batchFailureDetails(recipe,node);}
        });
        for(int i=0;i<6&&run.running();i++){run.tick();}
        Map<String,Object> state=run.status();
        check("BLOCKED".equals(state.get("phase"))&&Integer.valueOf(20).equals(state.get("failureRecipe"))
                &&"核对本批完成情况".equals(state.get("failureStage")),"收货确认失败保留本批配方 "+state);
        check(identified
                ? "finish".equals(state.get("reviewNodeId"))&&"输出槽 9".equals(state.get("failureSlot"))
                : state.get("reviewNodeId")==null&&state.get("failureTarget")==null&&state.get("failureSlot")==null,
                "只有已知收货步骤才报告其坐标和槽位 "+state);
    }

    private static void checkAllocationFailure(boolean split)throws Exception {
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.bag.set(0,new Stack("iron",2,64,64));
        access.bag.set(1,new Stack("alternate",1,64,64));
        Endpoint first=Endpoint.inventory("world",0,10,64,22,12,5,1);
        Endpoint second=Endpoint.inventory("world",0,11,64,22,12,6,1);
        Endpoint output=Endpoint.inventory("world",0,12,64,22,12,9,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(20,"alloy","product",1,1,
                Collections.singletonMap("iron",2L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("allocation",Collections.singletonList(recipe),Collections.singletonList(20));
        SerialRoute.Node one=new SerialRoute.Node("one",SerialRoute.Kind.ITEM_INPUT,"iron",split?1:2,first,null);
        SerialRoute.Node two=new SerialRoute.Node("two",SerialRoute.Kind.ITEM_INPUT,"iron",1,second,null);
        SerialRoute.Node out=new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"product",1,output,null);
        Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
        SerialRecipeConfiguration.Capacity cap=SerialRecipeConfiguration.Capacity.item(64,64);
        limits.put(SerialRecipeConfiguration.itemKey(first,"iron"),cap);
        if(split){limits.put(SerialRecipeConfiguration.itemKey(output,"product"),cap);}
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(20,"alloy",
                split?Arrays.asList("one","two","out"):Arrays.asList("one","out"),limits);
        SerialRecipeConfiguration config=new SerialRecipeConfiguration(Collections.singletonList(group));
        if(split){
            config=config.withSlotCandidates(Arrays.asList(
                    new SerialRecipeConfiguration.SlotCandidates(20,"one",true,false,first,null,Collections.singletonList(
                            new SerialRecipeConfiguration.Candidate(false,"iron",1,"PLAYER",true))),
                    new SerialRecipeConfiguration.SlotCandidates(20,"two",true,false,second,null,Collections.singletonList(
                            new SerialRecipeConfiguration.Candidate(false,"alternate",1,"PLAYER",true)))));
        }
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,
                split?Arrays.asList(one,two,out):Arrays.asList(one,out)).withRecipes(config);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"allocation",null);
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int i=0;i<80&&run.running();i++){access.sequence++;run.tick();}
        Map<String,Object> state=run.status();
        check("BLOCKED".equals(state.get("phase"))&&access.actions.isEmpty()&&String.valueOf(state.get("reason")).contains("容量"),
                "核对容量应在派发前失败 "+state);
        check((split?"two":"out").equals(state.get("reviewNodeId"))&&Integer.valueOf(20).equals(state.get("failureRecipe"))
                &&(split?"(11,64,22)":"(12,64,22)").equals(state.get("failureTarget")),"实际分配错误应定位到原端点 "+state);
        TaskFailureFeedback feedback=TaskFailureFeedback.from(state);
        check(feedback.items.size()==1&&(split?"alternate":"product").equals(feedback.items.get(0).identity)
                &&feedback.lines.toString().contains("本批尚未派发"),"配置量必须指向相关候选 "+state);
        if(split){check(port.reviewNodeId(20,"iron",true)==null,"仅知材料不得猜测同料的第一个输入槽");}
    }
    private static void checkPreflight(SerialRoute route,SerialRouteWorldPort port,boolean known){
        SerialRouteRun preflight=new SerialRouteRun(route,new SerialRouteRun.Ports(){
            public Boolean goalMet()throws Exception{
                if(!known){throw new SerialRouteRun.NodeFailure(20,new IllegalArgumentException("逐槽批次缺少冻结候选分配"));}
                throw new SerialRouteRun.NodeFailure(20,"material",true,
                        new IllegalArgumentException("逐槽候选缺少该物理端点的容量授权：feed / private-material"));
            }
            public SerialRoute.Node plannedNode(SerialRoute.Node node){return null;}
            public int reviewNodeIndex(int recipe,String identity,boolean input){return port.reviewNodeIndex(recipe,identity,input);}
            public String reviewNodeId(int recipe,String identity,boolean input){return port.reviewNodeId(recipe,identity,input);}
            public Map<String,String> batchFailureDetails(int recipe,SerialRoute.Node node){return port.batchFailureDetails(recipe,node);}
            public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){throw new AssertionError();}
            public SerialRouteRun.Progress finishRound(){throw new AssertionError();}
        });
        preflight.tick();
        TaskFailureFeedback feedback=TaskFailureFeedback.from(preflight.status(),k->"合金炉");
        String shown=feedback.lines.toString();
        check(shown.contains("第 4 步")==known&&shown.contains("本批尚未派发")&&shown.contains("(12,64,20)")
                &&Integer.valueOf(20).equals(preflight.status().get("failureRecipe"))&&shown.contains(String.valueOf(preflight.status().get("failureProduct")))
                &&shown.contains("模组异常")!=known&&!shown.contains("private-material"),"预检反馈 "+shown);
        check(shown.contains("配置量")&&feedback.items.size()==1&&feedback.items.get(0).amount==4,
                "未生成批次时只显示原配置材料及配置量");
    }
    private static void check(boolean pass,String message){if(!pass){throw new AssertionError(message);}}
}
