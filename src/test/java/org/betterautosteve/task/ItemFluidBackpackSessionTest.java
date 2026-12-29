package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 物品产物与流体材料分单位核账，容器资格由联合物理回执另证。 */
public final class ItemFluidBackpackSessionTest {
    private static final String WATER="5:water:null";
    private static int checks;
    private ItemFluidBackpackSessionTest() { }
    public static void main(String[] args){
        TaskSession s=fresh(false);
        check(s.backpackItemOutput()&&version(s)==13,"预装流体材料物品产物独立格式");
        reject(()->s.beginFluid(TaskSession.Kind.FLUID_COLLECT,"wrong-output",WATER,1,0));
        reject(()->s.beginFluid(TaskSession.Kind.FLUID_TAKE,"source",WATER,1000,0));
        TaskSession.Pending feed=s.beginFluid(TaskSession.Kind.FLUID_FEED,"feed",WATER,1000,0);
        check(TaskSession.restore(s.checkpoint(),"world").state()==TaskSession.State.NEEDS_CONFIRMATION,"投入pending恢复不重发");
        check(!s.confirmFluid(feed.actionId,feed.generation+1,1000),"错误代次不确认");
        check(s.confirmFluid(feed.actionId,feed.generation,1000),"整件材料确认");
        reject(()->s.beginFluid(TaskSession.Kind.FLUID_FEED,"extra",WATER,1,0));
        TaskSession.Pending collected=s.begin(TaskSession.Kind.COLLECT,"product",1,0);
        check(s.confirm(collected.actionId,collected.generation,1),"物品产物按件确认");
        reject(()->s.begin(TaskSession.Kind.DEPOSIT,"product",1,1));
        s.finishBatch();check(s.state()==TaskSession.State.COMPLETED&&s.productCarriers().isEmpty(),"物品产物留背包不制造流体产物槽");
        check(TaskSession.restore(s.checkpoint(),"world").stepIndex()==1,"完成日志完整重放");
        for(long old:new long[]{10,11,12}){Map<String,Object> cp=new LinkedHashMap<String,Object>(s.checkpoint());cp.put("schemaVersion",old);reject(()->TaskSession.restore(cp,"world"));}
        reject(()->TaskSession.backpackFluidLogistics(plan(),"old","world",Collections.emptyList()));
        reject(()->TaskSession.backpackFluidSourceLogistics(plan(),"old","world",Collections.emptyList()));
        sourceFlow();unknownFlow();
        TaskSession fluid=TaskSession.backpackFluidLogistics(fluidPlan(),"fluid","world",Collections.emptyList());
        Map<String,Object> wrong=new LinkedHashMap<String,Object>(fluid.checkpoint());wrong.put("schemaVersion",13L);reject(()->TaskSession.restore(wrong,"world"));
        System.out.println("ItemFluidBackpackSessionTest: "+checks+" checks passed");
    }
    private static void sourceFlow(){
        TaskSession s=fresh(true);check(version(s)==14&&s.backpackFluidSources(),"来源物品路线独立格式");
        TaskSession.Pending take=s.beginFluid(TaskSession.Kind.FLUID_TAKE,"take",WATER,1000,0);s.confirmFluid(take.actionId,take.generation,1000);
        check(TaskSession.restore(s.checkpoint(),"world").sourcedFluidCarriers().containsKey(0),"来源未投槽恢复");
        reject(()->s.beginFluid(TaskSession.Kind.FLUID_FEED,"steal",WATER,1,1));
        TaskSession.Pending output=s.begin(TaskSession.Kind.COLLECT,"product",1,0);s.confirm(output.actionId,output.generation,1);
        reject(s::finishBatch);
        TaskSession.Pending feed=s.beginFluid(TaskSession.Kind.FLUID_FEED,"finish",WATER,1000,0);check(s.confirmFluid(feed.actionId,feed.generation,1000),"物品目标已满足仍闭合来源材料");
        s.finishBatch();check(TaskSession.restore(s.checkpoint(),"world").stepIndex()==1,"来源物品全链恢复");
        Map<String,Object> old=new LinkedHashMap<String,Object>(s.checkpoint());old.put("schemaVersion",13L);reject(()->TaskSession.restore(old,"world"));
    }
    private static void unknownFlow(){TaskSession s=fresh(false);TaskSession.Pending p=s.beginFluid(TaskSession.Kind.FLUID_FEED,"unknown",WATER,1000,0);s.confirmUnknown(p.actionId);check(TaskSession.restore(s.checkpoint(),"world").pending()!=null,"未知投入保留原pending");reject(()->s.beginFluid(TaskSession.Kind.FLUID_FEED,"retry",WATER,1000,1));}
    private static TaskSession fresh(boolean sources){TaskSession s=TaskSession.backpackItemFluidLogistics(plan(),"task","world",Collections.emptyList(),sources);s.start();check(s.approvePrecheck(s.generation(),s.taskId,s.plan.snapshotId,"world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR),"完整预检");s.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);return s;}
    private static ExecutionPlan plan(){return ExecutionPlan.compile("plan",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(WATER,1000L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT)),Collections.singletonList(0));}
    private static ExecutionPlan fluidPlan(){return ExecutionPlan.compile("plan",Collections.singletonList(new ExecutionPlan.Node(0,"recipe",WATER,1000,1000,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB)),Collections.singletonList(0));}
    private static long version(TaskSession s){return ((Number)s.checkpoint().get("schemaVersion")).longValue();}
    private static void check(boolean value,String why){if(!value){throw new AssertionError(why);}checks++;}
    private static void reject(Runnable action){try{action.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError("必须拒绝不符格式或额度");}
}
