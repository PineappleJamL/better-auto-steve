package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 来源装液日志只证明mB归属；正规容器和真实接口仍须联合回执核验。 */
public final class BackpackFluidSourceSessionTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null";
    private static int checks;
    private BackpackFluidSourceSessionTest() { }
    public static void main(String[] args){
        TaskSession session=fresh(2000);
        check(session.backpackFluidSources()&&version(session)==12,"来源会话显式独立版本");
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_TAKE,"wrong",STEAM,1000,0));
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_TAKE,"excess",WATER,2001,0));
        TaskSession.Pending take=session.beginFluid(TaskSession.Kind.FLUID_TAKE,"take",WATER,1000,0);
        check(session.sourcedFluidCarriers().isEmpty(),"pending不制造已取流体");
        TaskSession uncertain=TaskSession.restore(session.checkpoint(),"world");
        check(uncertain.pending().kind==TaskSession.Kind.FLUID_TAKE&&uncertain.state()==TaskSession.State.NEEDS_CONFIRMATION,"来源pending恢复不重发");
        check(!session.confirmFluid(take.actionId,take.generation+1,1000),"错误代次不登记取液");
        check(session.confirmFluid(take.actionId,take.generation,1000),"精确取液确认");
        check(session.sourcedFluidCarriers().get(0).amountMb==1000&&session.ownedCarriers().isEmpty(),"只记录背包源液，不借桶");
        reject(()->session.sourcedFluidCarriers().clear());
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_TAKE,"reuse",WATER,1000,0));
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_TAKE,"over-reserve",WATER,1001,1));
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_FEED,"consume-reserve",WATER,1001,1));
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_FEED,"partial",WATER,999,0));
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_FEED,"identity",STEAM,1000,0));
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_COLLECT,"overwrite",STEAM,500,0));
        TaskSession restored=TaskSession.restore(session.checkpoint(),"world");
        check(restored.sourcedFluidCarriers().size()==1,"完整日志恢复源液归属");
        feed(session,"prefilled",1000,1);
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_TAKE,"quota",WATER,1,2));
        feed(session,"sourced",1000,0);
        check(session.sourcedFluidCarriers().isEmpty(),"源液卸载后原槽释放供空桶复用");
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_FEED,"repeat",WATER,1,2));
        collect(session,"product",1000,0);
        session.finishBatch();
        check(session.state()==TaskSession.State.COMPLETED&&session.productCarriers().containsKey(0),"空桶复用收货且最终满载保留");
        check(TaskSession.restore(session.checkpoint(),"world").stepIndex()==1,"来源全链完成日志严格恢复");
        Map<String,Object> old=new LinkedHashMap<String,Object>(session.checkpoint());old.put("schemaVersion",11L);final Map<String,Object> oldEleven=old;
        reject(()->TaskSession.restore(oldEleven,"world"));
        old=new LinkedHashMap<String,Object>(session.checkpoint());old.put("schemaVersion",10L);final Map<String,Object> oldTen=old;
        reject(()->TaskSession.restore(oldTen,"world"));
        finishOutstanding();
        unknownSource();
        TaskSession legacy=TaskSession.backpackFluidLogistics(plan(1000),"legacy","world",Collections.emptyList());
        check(!legacy.backpackFluidSources()&&version(legacy)==11&&legacy.sourcedFluidCarriers().isEmpty(),"旧背包材料模式不获得来源权限");
        reject(()->TaskSession.backpackFluidSourceLogistics(plan(0),"invalid","world",Collections.emptyList()));
        System.out.println("BackpackFluidSourceSessionTest: "+checks+" checks passed");
    }
    private static void finishOutstanding(){
        TaskSession session=fresh(1000);TaskSession.Pending take=session.beginFluid(TaskSession.Kind.FLUID_TAKE,"taken",WATER,1000,0);
        session.confirmFluid(take.actionId,take.generation,1000);collect(session,"already-produced",1000,1);
        reject(session::finishBatch);
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_TAKE,"new-after-output",WATER,1,2));
        feed(session,"finish-existing",1000,0);session.finishBatch();
        check(session.state()==TaskSession.State.COMPLETED,"目标已收齐仍可闭合原在途源液再完成");
    }
    private static void unknownSource(){
        TaskSession session=fresh(1000);TaskSession.Pending take=session.beginFluid(TaskSession.Kind.FLUID_TAKE,"unknown",WATER,1000,0);
        session.confirmUnknown(take.actionId);
        check(TaskSession.restore(session.checkpoint(),"world").pending()!=null,"未知取液保留同一pending");
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_TAKE,"retry",WATER,1000,0));
    }
    private static void feed(TaskSession session,String id,int amount,int slot){TaskSession.Pending action=session.beginFluid(TaskSession.Kind.FLUID_FEED,id,WATER,amount,slot);check(session.confirmFluid(id,action.generation,amount),"精确投液确认："+id);}
    private static void collect(TaskSession session,String id,int amount,int slot){TaskSession.Pending action=session.beginFluid(TaskSession.Kind.FLUID_COLLECT,id,STEAM,amount,slot);check(session.confirmFluid(id,action.generation,amount),"精确产物确认："+id);}
    private static TaskSession fresh(long amount){TaskSession session=TaskSession.backpackFluidSourceLogistics(plan(amount),"source","world",Collections.emptyList());session.start();check(session.approvePrecheck(session.generation(),session.taskId,session.plan.snapshotId,"world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR),"来源预检");session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);return session;}
    private static ExecutionPlan plan(long amount){return ExecutionPlan.compile("source-plan",Collections.singletonList(new ExecutionPlan.Node(0,"recipe",STEAM,1000,1000,Collections.emptyMap(),Collections.emptyMap(),amount==0?Collections.emptyMap():Collections.singletonMap(WATER,amount),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB)),Collections.singletonList(0));}
    private static long version(TaskSession session){return ((Number)session.checkpoint().get("schemaVersion")).longValue();}
    private static void reject(Runnable run){try{run.run();}catch(IllegalArgumentException|IllegalStateException|UnsupportedOperationException expected){checks++;return;}throw new AssertionError("必须拒绝源液越界或旧格式改释");}
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
}
