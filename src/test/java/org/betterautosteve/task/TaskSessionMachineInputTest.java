package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class TaskSessionMachineInputTest {
    private static int checks;
    private TaskSessionMachineInputTest() {}
    public static void main(String[] args) throws Exception {
        ExecutionPlan plan=plan(10,3);
        MachineInputConfiguration edit=MachineInputConfiguration.empty(plan,0).assign(0,"ore").assign(2,"ore").quantity(0,3).quantity(2,4);
        TaskSession session=create(plan,edit);ready(session,ExecutionPlan.Mode.ONE_RECIPE);
        check(requirements(session).equals(Collections.singletonMap("ore",7L)),"少量7不补齐树10");
        check(session.batch().inputs.get("ore")==10&&plan.steps.get(0).node.target==3,"树投入和目标不被修改");
        reject(()->session.begin(TaskSession.Kind.TAKE,"ore",8,0));
        act(session,TaskSession.Kind.TAKE,7,0,7);
        reject(()->session.begin(TaskSession.Kind.FEED,"ore",7,7));
        feed(session,0,3,7,4);
        reject(()->feed(session,0,1,4,3));
        check(session.state()==TaskSession.State.READY,"同料不能借用另一槽额度");
        feed(session,2,4,4,0);
        check(session.state()==TaskSession.State.WAITING_PROCESS,"按实际两槽完整投料而非树10");
        for(TaskSession.Kind kind:Arrays.asList(TaskSession.Kind.COLLECT,TaskSession.Kind.RETURN,TaskSession.Kind.DEPOSIT,TaskSession.Kind.CRAFT)){
            reject(()->session.begin(kind,kind==TaskSession.Kind.RETURN?"ore":"ingot",1,1));
        }
        reject(session::finishBatch);
        TaskSession restored=TaskSession.restore(session.checkpoint(),"world");
        check(restored.records().size()==3&&requirements(restored).equals(Collections.singletonMap("ore",7L)),"schema2重放保留实际逐槽账本");
        check(((Number)session.checkpoint().get("schemaVersion")).intValue()==2,"实际预算明确新版本");
        Map<String,Object> downgraded=new LinkedHashMap<String,Object>(session.checkpoint());downgraded.put("schemaVersion",1L);
        reject(()->TaskSession.restore(downgraded,"world"));
        Map<String,Object> wrongSlot=new LinkedHashMap<String,Object>(session.checkpoint());
        List<Object> changedRecords=new java.util.ArrayList<Object>();
        for(Object raw:(List<?>)wrongSlot.get("records")){
            Map<String,Object> record=new LinkedHashMap<String,Object>(TaskConfiguration.map(raw));
            if("FEED".equals(record.get("kind"))){record.put("inputSlot",0L);}
            changedRecords.add(record);
        }
        wrongSlot.put("records",changedRecords);reject(()->TaskSession.restore(wrongSlot,"world"));
        TaskSession zero=create(plan,edit.quantity(0,0).quantity(2,0));ready(zero,ExecutionPlan.Mode.ONE_RECIPE);
        check(requirements(zero).isEmpty(),"零设置无取料预算");
        reject(()->zero.begin(TaskSession.Kind.TAKE,"ore",1,0));reject(()->feed(zero,0,1,1,0));reject(zero::finishBatch);
        check(zero.state()==TaskSession.State.READY&&zero.records().isEmpty()&&zero.confirmedRuns()==0,"零预算不造回执或目标进度");
        TaskSession over=create(plan,edit.quantity(0,6).quantity(2,6));ready(over,ExecutionPlan.Mode.ALL_REMAINING);
        check(requirements(over).equals(Collections.singletonMap("ore",36L)),"超量按三份36而非裁剪为30");
        act(over,TaskSession.Kind.TAKE,36,0,36);feed(over,0,18,36,18);feed(over,2,18,18,0);
        reject(over::finishBatch);check(over.confirmedRuns()==0,"超额已投入不能凭树产率结束");
        TaskSession notTaken=create(plan,edit);ready(notTaken,ExecutionPlan.Mode.ONE_RECIPE);reject(()->feed(notTaken,0,1,1,0));
        TaskSession pending=create(plan,edit);ready(pending,ExecutionPlan.Mode.ONE_RECIPE);act(pending,TaskSession.Kind.TAKE,7,0,7);
        beginFeed(pending,0,3,7);TaskSession unknown=TaskSession.restore(pending.checkpoint(),"world");
        check(unknown.pending()!=null&&unknown.state()==TaskSession.State.NEEDS_CONFIRMATION,"逐槽pending恢复不重发");
        reject(()->create(plan,MachineInputConfiguration.empty(plan(10,3),0).assign(0,"ore")));
        TaskSession overflow=create(plan,edit.quantity(0,Long.MAX_VALUE-4).quantity(2,4));
        overflow.start();check(overflow.approvePrecheck(overflow.generation(),"task","snapshot","world",true,true,true,
                ExecutionPlan.Mode.ALL_REMAINING,3,TaskSession.Processing.CLEAR),"纯预检不预设数量运算成功");
        reject(()->overflow.beginBatch(ExecutionPlan.Mode.ALL_REMAINING));
        check(overflow.batch()==null&&overflow.records().isEmpty(),"实际乘法溢出不半创建批次");
        System.out.println("TaskSessionMachineInputTest: "+checks+" checks");
    }
    private static TaskSession create(ExecutionPlan plan,MachineInputConfiguration input)throws Exception {
        Constructor<TaskSession> constructor;
        try{constructor=TaskSession.class.getConstructor(ExecutionPlan.class,String.class,String.class,List.class);}
        catch(NoSuchMethodException error){throw new AssertionError("缺少冻结实际逐槽输入的会话契约",error);}
        try{return constructor.newInstance(plan,"task","world",Collections.singletonList(input));}
        catch(InvocationTargetException error){Throwable cause=error.getCause();if(cause instanceof RuntimeException){throw (RuntimeException)cause;}throw error;}
    }
    @SuppressWarnings("unchecked")
    private static Map<String,Long> requirements(TaskSession session)throws Exception {
        return (Map<String,Long>)TaskSession.class.getMethod("inputRequirements",ExecutionPlan.Batch.class).invoke(session,session.batch());
    }
    private static TaskSession.Pending beginFeed(TaskSession session,int slot,long count,long before)throws Exception {
        try{return (TaskSession.Pending)TaskSession.class.getMethod("beginFeed",int.class,String.class,long.class,long.class).invoke(session,slot,"ore",count,before);}
        catch(InvocationTargetException error){Throwable cause=error.getCause();if(cause instanceof RuntimeException){throw (RuntimeException)cause;}throw error;}
    }
    private static void feed(TaskSession session,int slot,long count,long before,long after)throws Exception {
        TaskSession.Pending action=beginFeed(session,slot,count,before);check(session.confirm(action.actionId,session.generation(),after),"逐槽投料确认");
    }
    private static void act(TaskSession session,TaskSession.Kind kind,long count,long before,long after){TaskSession.Pending action=session.begin(kind,"ore",count,before);check(session.confirm(action.actionId,session.generation(),after),"取料确认");}
    private static void ready(TaskSession session,ExecutionPlan.Mode mode){session.start();long runs=mode==ExecutionPlan.Mode.ONE_RECIPE?1:3;check(session.approvePrecheck(session.generation(),"task","snapshot","world",true,true,true,mode,runs,TaskSession.Processing.CLEAR),"预检通过");session.beginBatch(mode);}
    private static ExecutionPlan plan(long input,long target){return ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","ingot",target,1,Collections.singletonMap("ore",input),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception{try{action.run();throw new AssertionError("应拒绝未证明动作");}catch(IllegalArgumentException|IllegalStateException expected){checks++;}}
    private static void check(boolean condition,String message){if(!condition){throw new AssertionError(message);}checks++;}
}
