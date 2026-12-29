package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 只验证材料mB日志；满容器身份、空容器返还与真实注液由联合物理回执证明。 */
public final class BackpackFluidMaterialSessionTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null";
    private static int checks;
    private BackpackFluidMaterialSessionTest() { }
    public static void main(String[] args){
        TaskSession session=fresh();
        check(((Number)session.checkpoint().get("schemaVersion")).intValue()==11,"背包流体材料有独立会话版本");
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_TAKE,"take",WATER,1000,0));
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_FEED,"wrong",STEAM,1000,0));
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_FEED,"too-much",WATER,2001,0));
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_FEED,"zero",WATER,0,0));
        TaskSession.Pending first=session.beginFluid(TaskSession.Kind.FLUID_FEED,"first",WATER,1000,0);
        check(session.records().isEmpty()&&session.productCarriers().isEmpty(),"pending不登记材料投入或产物");
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_FEED,"parallel",WATER,1000,1));
        TaskSession pending=TaskSession.restore(session.checkpoint(),"world");
        check(pending.pending().kind==TaskSession.Kind.FLUID_FEED&&pending.state()==TaskSession.State.NEEDS_CONFIRMATION,"材料pending恢复只待核对");
        check(!session.confirmFluid(first.actionId,first.generation+1,1000),"错代次不消费额度");
        check(session.confirmFluid(first.actionId,first.generation,1000),"直接消费背包已满容器，无需先登记取液");
        check(session.records().size()==1&&!session.carrierFilled(0)&&session.ownedCarriers().isEmpty(),"材料确认不制造旧借桶所有权或满载记录");
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_FEED,"repeat-id",WATER,1001,0));
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_FEED,"first",WATER,1000,0));
        TaskSession confirmed=TaskSession.restore(session.checkpoint(),"world");
        check(confirmed.records().size()==1&&confirmed.pending()==null,"材料确认严格重放一次");
        TaskSession.Pending second=session.beginFluid(TaskSession.Kind.FLUID_FEED,"second",WATER,1000,0);
        check(session.confirmFluid(second.actionId,second.generation,1000),"同槽空容器在物理再次装液后可继续注入剩余额度");
        check(session.state()==TaskSession.State.WAITING_PROCESS,"全部材料投入后等待加工");
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_FEED,"extra",WATER,1,1));
        TaskSession.Pending output=session.beginFluid(TaskSession.Kind.FLUID_COLLECT,"output",STEAM,1000,2);
        check(session.confirmFluid(output.actionId,output.generation,1000),"材料后收货沿完整流体产物语义");
        session.finishBatch();
        check(session.state()==TaskSession.State.COMPLETED&&session.productCarriers().containsKey(2),"最终流体产物保留且空材料容器不需归还");
        check(TaskSession.restore(session.checkpoint(),"world").stepIndex()==1,"有材料投入的完成日志可恢复");
        Map<String,Object> downgrade=new LinkedHashMap<String,Object>(session.checkpoint());downgrade.put("schemaVersion",10L);
        reject(()->TaskSession.restore(downgrade,"world"));
        Map<String,Object> old=new LinkedHashMap<String,Object>(withoutInput().checkpoint());old.put("schemaVersion",11L);
        reject(()->TaskSession.restore(old,"world"));
        TaskSession unknown=fresh();TaskSession.Pending uncertain=unknown.beginFluid(TaskSession.Kind.FLUID_FEED,"unknown",WATER,1000,0);
        unknown.confirmUnknown(uncertain.actionId);
        check(TaskSession.restore(unknown.checkpoint(),"world").state()==TaskSession.State.NEEDS_CONFIRMATION,"未知材料投入恢复不假定消费或清pending");
        reject(()->unknown.beginFluid(TaskSession.Kind.FLUID_FEED,"retry",WATER,1000,1));
        TaskSession partial=fresh();TaskSession.Pending partialAction=partial.beginFluid(TaskSession.Kind.FLUID_FEED,"partial",WATER,1000,0);
        check(!partial.confirmFluid(partialAction.actionId,partialAction.generation,999)&&partial.records().isEmpty(),"部分mB不登记完整投入");
        tamperedRecord(session);
        protectedProduct();
        check(((Number)withoutInput().checkpoint().get("schemaVersion")).intValue()==10,"无流体投入的旧背包产物格式仍是10");
        System.out.println("BackpackFluidMaterialSessionTest: "+checks+" checks passed");
    }
    private static void tamperedRecord(TaskSession session){
        Map<String,Object> cp=new LinkedHashMap<String,Object>(session.checkpoint());
        List<?> records=(List<?>)cp.get("records");Map<String,Object> changed=new LinkedHashMap<String,Object>();
        for(Map.Entry<?,?> entry:((Map<?,?>)records.get(0)).entrySet()){changed.put((String)entry.getKey(),entry.getValue());}
        changed.put("appliedMb",999L);java.util.ArrayList<Object> copy=new java.util.ArrayList<Object>(records);copy.set(0,changed);cp.put("records",copy);
        reject(()->TaskSession.restore(cp,"world"));
    }
    private static void protectedProduct(){
        TaskSession session=fresh();TaskSession.Pending output=session.beginFluid(TaskSession.Kind.FLUID_COLLECT,"output-first",STEAM,500,2);
        check(session.confirmFluid(output.actionId,output.generation,500),"现有机器产物可先收，不推断新生产");
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_FEED,"consume-product",WATER,1000,2));
    }
    private static TaskSession fresh(){
        TaskSession session=TaskSession.backpackFluidLogistics(plan(true),"material","world",Collections.emptyList());session.start();
        check(session.approvePrecheck(session.generation(),session.taskId,session.plan.snapshotId,"world",true,true,true,
                ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR),"独立材料批次预检");
        session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);return session;
    }
    private static TaskSession withoutInput(){return TaskSession.backpackFluidLogistics(plan(false),"output","world",Collections.emptyList());}
    private static ExecutionPlan plan(boolean inputs){return ExecutionPlan.compile("material",Collections.singletonList(new ExecutionPlan.Node(0,"recipe",STEAM,1000,1000,
            Collections.<String,Long>emptyMap(),Collections.<String,Long>emptyMap(),inputs?Collections.singletonMap(WATER,2000L):Collections.<String,Long>emptyMap(),
            Collections.<Integer>emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB)),Collections.singletonList(0));}
    private static void reject(Runnable run){try{run.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError("必须拒绝越界或不匹配材料投入");}
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
}
