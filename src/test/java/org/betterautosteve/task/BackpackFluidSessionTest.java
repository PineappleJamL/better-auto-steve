package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 会话只登记已确认mB收货；真实容器/权限/联合守恒仍须由运行存档和适配器证明。 */
public final class BackpackFluidSessionTest {
    private static final String WATER="5:water:null";
    private static int checks;
    private BackpackFluidSessionTest() { }
    public static void main(String[] args) {
        ExecutionPlan plan=plan(2000);
        TaskSession session=fresh(plan);
        TaskSession.Pending first=session.beginFluid(TaskSession.Kind.FLUID_COLLECT,"first",WATER,1000,2);
        check(session.collected()==0&&session.productCarriers().isEmpty(),"pending不增加收货或产物载体事实");
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_COLLECT,"second",WATER,1000,3));
        TaskSession pending=TaskSession.restore(session.checkpoint(),"world");
        check(pending.state()==TaskSession.State.NEEDS_CONFIRMATION&&pending.pending().kind==TaskSession.Kind.FLUID_COLLECT,
                "未确认收货恢复须待核对，不能重发");
        rejectEnvelope(session);
        check(!session.confirmFluid(first.actionId,first.generation+1,1000),"错代次不确认");
        check(session.confirmFluid(first.actionId,first.generation,1000),"精确mB确认收货");
        check(session.collected()==1000&&session.productCarriers().get(2).amountMb==1000,"满载产物事实留背包");
        rejectEnvelope(session);
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_COLLECT,"occupied",WATER,1000,2));
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_COLLECT,"too-much",WATER,1001,3));
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_COLLECT,"wrong-fluid","4:lava:null",1000,3));
        reject(()->session.begin(TaskSession.Kind.COLLECT,WATER,1000,0));
        reject(()->session.beginFluid(TaskSession.Kind.FLUID_TAKE,"material",WATER,1000,3));
        TaskSession mid=TaskSession.restore(session.checkpoint(),"world");
        check(mid.productCarriers().size()==1&&mid.collected()==1000,"confirmed恢复保留满载事实及mB");
        TaskSession.Pending second=session.beginFluid(TaskSession.Kind.FLUID_COLLECT,"second",WATER,1000,3);
        check(session.confirmFluid(second.actionId,second.generation,1000),"第二容器独立收货");
        session.finishBatch();
        check(session.state()==TaskSession.State.COMPLETED&&session.productCarriers().size()==2,"完成允许满载产物留背包，无归还或存放动作");
        TaskSession completed=TaskSession.restore(session.checkpoint(),"world");
        check(completed.stepIndex()==1&&completed.productCarriers().size()==2&&completed.pending()==null,"完成日志严格恢复，不清除满桶事实");
        check(TaskSession.restore(completed.checkpoint(),"world").productCarriers().size()==2,"恢复后再次保存不丢产物");
        Map<String,Object> bad=new LinkedHashMap<String,Object>(session.checkpoint());
        bad.put("schemaVersion",3L);reject(()->TaskSession.restore(bad,"world"));
        Map<String,Object> unknown=new LinkedHashMap<String,Object>(session.checkpoint());unknown.put("unknown",true);
        reject(()->TaskSession.restore(unknown,"world"));
        TaskSession mismatch=fresh(plan);TaskSession.Pending action=mismatch.beginFluid(TaskSession.Kind.FLUID_COLLECT,"partial",WATER,1000,2);
        check(!mismatch.confirmFluid(action.actionId,action.generation,999)&&mismatch.productCarriers().isEmpty()
                &&mismatch.state()==TaskSession.State.NEEDS_CONFIRMATION,"部分量不核账且停止重发");
        reject(()->TaskSession.logistics(plan,"old","world",Collections.emptyList()));
        reject(()->TaskSession.carrierLogistics(plan,"old","world",Collections.emptyList()));
        rejectEnvelope(fresh(plan));
        Map<String,Object> tampered=new LinkedHashMap<String,Object>(session.checkpoint());
        Map<String,Object> record=new LinkedHashMap<String,Object>();
        for(Map.Entry<?,?> entry:((Map<?,?>)((List<?>)tampered.get("records")).get(0)).entrySet()){
            record.put((String)entry.getKey(),entry.getValue());
        }
        record.put("appliedMb",999L);tampered.put("records",Collections.singletonList(record));
        reject(()->TaskSession.restore(tampered,"world"));
        separateBatches();
        System.out.println("BackpackFluidSessionTest: "+checks+" checks passed");
    }
    private static void separateBatches(){
        ExecutionPlan plan=plan(1500);
        TaskSession session=TaskSession.backpackFluidLogistics(plan,"separate","world",Collections.emptyList());session.start();
        for(int index=0;index<2;index++){
            check(session.approvePrecheck(session.generation(),session.taskId,plan.snapshotId,"world",true,true,true,
                    ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR),"逐份批次须独立容量预检");
            session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
            if(index==1){TaskSession current=session;reject(()->current.beginFluid(TaskSession.Kind.FLUID_COLLECT,"reuse",WATER,500,2));}
            TaskSession.Pending action=session.beginFluid(TaskSession.Kind.FLUID_COLLECT,"batch-"+index,WATER,index==0?1000:500,index+2);
            check(session.confirmFluid(action.actionId,action.generation,action.amountMb),"逐份确认按剩余目标mB核账");
            session.finishBatch();
            session=TaskSession.restore(session.checkpoint(),"world");
        }
        check(session.stepIndex()==1&&session.productCarriers().size()==2
                &&session.productCarriers().get(2).amountMb==1000&&session.productCarriers().get(3).amountMb==500,
                "跨批次恢复保留前批满桶且末批不超原1500mB目标");
    }
    private static void rejectEnvelope(TaskSession session){
        List<WorkbenchTransaction.Stack> bag=Collections.nCopies(36,new WorkbenchTransaction.Stack(null,0,64,64));
        List<Integer> reserved=Collections.nCopies(36,0);
        reject(()->new TaskRuntimeStore.Envelope(session.checkpoint(),new TaskConfiguration("world",0,Collections.emptyList()),
                null,Collections.emptyList(),null,Collections.emptyList(),null,bag,reserved));
    }
    private static TaskSession fresh(ExecutionPlan plan) {
        TaskSession session=TaskSession.backpackFluidLogistics(plan,"task","world",Collections.emptyList());session.start();
        check(session.approvePrecheck(session.generation(),session.taskId,plan.snapshotId,"world",true,true,true,
                ExecutionPlan.Mode.ALL_REMAINING,2,TaskSession.Processing.CLEAR),"完整预检可建立产物批次");
        session.beginBatch(ExecutionPlan.Mode.ALL_REMAINING);return session;
    }
    private static ExecutionPlan plan(long target) {
        return ExecutionPlan.compile("fluid",Collections.singletonList(new ExecutionPlan.Node(0,"recipe",WATER,target,1000,
                Collections.<String,Long>emptyMap(),Collections.<String,Long>emptyMap(),Collections.<String,Long>emptyMap(),
                Collections.<Integer>emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB)),Collections.singletonList(0));
    }
    private static void reject(Runnable run) {try{run.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError("必须拒绝不匹配或越界收货");}
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
}
