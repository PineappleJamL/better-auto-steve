package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 图的范围与来源权限独立冻结；实际容器身份仍由联合回执证明。 */
public final class FluidGraphSessionTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null";
    private static int checks;
    private FluidGraphSessionTest() { }
    public static void main(String[] args){
        chain();join();scopeAndSources();validation();
        System.out.println("FluidGraphSessionTest: "+checks+" checks passed");
    }
    private static void chain(){
        ExecutionPlan plan=plan(Arrays.asList(node(0,WATER,1000,Collections.emptyMap(),Collections.emptyList()),
                node(1,STEAM,1000,Collections.singletonMap(WATER,1000L),Collections.singletonList(0)),
                node(2,"result",1,Collections.singletonMap(STEAM,1000L),Collections.singletonList(1))),Collections.singletonList(2));
        TaskSession s=fresh(plan,false);ready(s);collect(s,"water",WATER,1000,0);s.finishBatch();
        s=TaskSession.restore(s.checkpoint(),"world");ready(s);feed(s,"water-feed",WATER,1000,0);collect(s,"steam",STEAM,1000,0);s.finishBatch();
        s=TaskSession.restore(s.checkpoint(),"world");ready(s);check(s.backpackItemOutput(),"末节点动态按件收货");feed(s,"steam-feed",STEAM,1000,0);
        TaskSession.Pending p=s.begin(TaskSession.Kind.COLLECT,"result",1,0);check(s.confirm(p.actionId,p.generation,1),"末节点实际收货");s.finishBatch();
        TaskSession restored=TaskSession.restore(s.checkpoint(),"world");
        check(s.state()==TaskSession.State.COMPLETED&&restored.stepIndex()==3&&restored.batch()==null
                &&restored.state()==TaskSession.State.PRECHECK,"三节点完成进度重放后仍须新鲜预检，不沿用旧权限");
    }
    private static void join(){
        Map<String,Long> fluids=new LinkedHashMap<String,Long>();fluids.put(WATER,1000L);fluids.put(STEAM,1000L);
        TaskSession s=fresh(plan(Arrays.asList(node(0,WATER,1000,Collections.emptyMap(),Collections.emptyList()),node(1,STEAM,1000,Collections.emptyMap(),Collections.emptyList()),node(2,"result",1,fluids,Arrays.asList(0,1))),Collections.singletonList(2)),false);
        ready(s);collect(s,"water",WATER,1000,0);s.finishBatch();ready(s);collect(s,"steam",STEAM,1000,1);s.finishBatch();ready(s);
        feed(s,"join-water",WATER,1000,0);feed(s,"join-steam",STEAM,1000,1);
        check(s.productCarriers().isEmpty(),"汇合节点可按各原依赖消费两种完整产物");
        check(TaskSession.restore(s.checkpoint(),"world").productCarriers().isEmpty(),"汇合耗用恢复不复活产品槽");
    }
    private static void scopeAndSources(){
        ExecutionPlan tree=plan(Arrays.asList(node(0,WATER,1000,Collections.emptyMap(),Collections.emptyList()),node(1,"result",1,Collections.singletonMap(WATER,1000L),Collections.singletonList(0))),Collections.singletonList(1));
        ExecutionPlan selected=tree.selectConfiguredNodes(Collections.singletonList(1));
        TaskSession s=fresh(selected,true);check(s.plan.scoped()&&s.backpackFluidSources(),"范围外依赖保留且来源权限独立");ready(s);
        TaskSession.Pending p=s.beginFluid(TaskSession.Kind.FLUID_TAKE,"take",WATER,1000,0);check(s.confirmFluid(p.actionId,p.generation,1000),"来源联合取液确认");
        check(TaskSession.restore(s.checkpoint(),"world").sourcedFluidCarriers().containsKey(0),"范围来源满载恢复保护");
        reject(()->s.beginFluid(TaskSession.Kind.FLUID_FEED,"steal-reserved",WATER,1000,1));
        feed(s,"feed-source",WATER,1000,0);check(s.sourcedFluidCarriers().isEmpty(),"原来源整件卸液释放原槽");
        TaskSession r=TaskSession.restore(s.checkpoint(),"world");check(r.backpackFluidGraph()&&r.backpackFluidSources()&&r.plan.sameTreeAndScope(selected),"新图保留完整树范围与来源开关");
        Map<String,Object> cp=new LinkedHashMap<String,Object>(s.checkpoint());cp.remove("graphSources");final Map<String,Object> missing=cp;reject(()->TaskSession.restore(missing,"world"));
        cp=new LinkedHashMap<String,Object>(s.checkpoint());cp.put("graphSources","true");final Map<String,Object> malformed=cp;reject(()->TaskSession.restore(malformed,"world"));
        cp=new LinkedHashMap<String,Object>(s.checkpoint());cp.put("schemaVersion",15L);final Map<String,Object> downgraded=cp;reject(()->TaskSession.restore(downgraded,"world"));
        TaskSession noSource=fresh(selected,false);ready(noSource);reject(()->noSource.beginFluid(TaskSession.Kind.FLUID_TAKE,"no-source",WATER,1000,0));
    }
    private static void validation(){
        ExecutionPlan fork=plan(Arrays.asList(node(0,WATER,2000,Collections.emptyMap(),Collections.emptyList()),node(1,"one",1,Collections.singletonMap(WATER,1000L),Collections.singletonList(0)),node(2,"two",1,Collections.singletonMap(WATER,1000L),Collections.singletonList(0))),Arrays.asList(1,2));
        check(fresh(fork,false).backpackFluidGraph(),"分支需求合计在上游额度内可执行");
        ExecutionPlan oversold=plan(Arrays.asList(node(0,WATER,1000,Collections.emptyMap(),Collections.emptyList()),node(1,"one",1,Collections.singletonMap(WATER,1000L),Collections.singletonList(0)),node(2,"two",1,Collections.singletonMap(WATER,1000L),Collections.singletonList(0))),Arrays.asList(1,2));
        reject(()->fresh(oversold,false));
        ExecutionPlan ambiguous=plan(Arrays.asList(node(0,WATER,1000,Collections.emptyMap(),Collections.emptyList()),node(1,WATER,1000,Collections.emptyMap(),Collections.emptyList()),node(2,"result",1,Collections.singletonMap(WATER,1000L),Arrays.asList(0,1))),Collections.singletonList(2));reject(()->fresh(ambiguous,false));
        ExecutionPlan plain=plan(Collections.singletonList(node(0,"item",1,Collections.emptyMap(),Collections.emptyList())),Collections.singletonList(0));reject(()->fresh(plain,false));
        reject(()->TaskSession.backpackFluidChainLogistics(fork,"old","world",Collections.emptyList()));
        TaskSession outputOnly=fresh(plan(Collections.singletonList(node(0,WATER,1000,Collections.emptyMap(),Collections.emptyList())),Collections.singletonList(0)),false);
        check(TaskSession.restore(outputOnly.checkpoint(),"world").backpackFluidGraph(),"仅流体输出图不伪造投入存在");
    }
    private static TaskSession fresh(ExecutionPlan plan,boolean sources){TaskSession s=TaskSession.backpackFluidGraphLogistics(plan,"graph","world",Collections.emptyList(),sources);s.start();check(((Number)s.checkpoint().get("schemaVersion")).longValue()==16&&Boolean.valueOf(sources).equals(s.checkpoint().get("graphSources")),"独立格式显式记录来源权限");return s;}
    private static void ready(TaskSession s){check(s.approvePrecheck(s.generation(),s.taskId,s.plan.snapshotId,"world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR),"完整批次预检");s.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);}
    private static void collect(TaskSession s,String id,String identity,int amount,int slot){TaskSession.Pending p=s.beginFluid(TaskSession.Kind.FLUID_COLLECT,id,identity,amount,slot);check(s.confirmFluid(p.actionId,p.generation,amount),"真实流体收货确认");}
    private static void feed(TaskSession s,String id,String identity,int amount,int slot){TaskSession.Pending p=s.beginFluid(TaskSession.Kind.FLUID_FEED,id,identity,amount,slot);check(s.confirmFluid(p.actionId,p.generation,amount),"依赖完整产物卸液确认");}
    private static ExecutionPlan plan(List<ExecutionPlan.Node> nodes,List<Integer> roots){return ExecutionPlan.compile("graph",nodes,roots);}
    private static ExecutionPlan.Node node(int id,String output,long target,Map<String,Long> fluids,List<Integer> deps){return new ExecutionPlan.Node(id,"recipe"+id,output,target,target,Collections.emptyMap(),Collections.emptyMap(),fluids,deps,true,output.equals(WATER)||output.equals(STEAM)?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT);}
    private static void check(boolean value,String why){if(!value){throw new AssertionError(why);}checks++;}
    private static void reject(Runnable action){try{action.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError("必须拒绝不符图权限或额度");}
}
