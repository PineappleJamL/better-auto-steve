package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 物流额度只由已确认搬运推进；旧输出无需加工归属或先投料。 */
public final class TaskSessionLogisticsTest {
    private static int checks;
    private TaskSessionLogisticsTest() { }
    public static void main(String[] args) throws Exception {
        exactDemand();oldOutputCompletes();partialOutputReducesDelivery();startedDeliveryFreezes();partialFeedRestores();
        zeroActual();unknownPending();codecIsolation();sameIdentityCargo();strictAmounts();multiBatch();replayGuards();
        System.out.println("TaskSessionLogisticsTest: "+checks+" checks passed");
    }
    private static void exactDemand() {
        TaskSession one=ready(1,3,1,true);
        check(one.batch().outputCount==3&&one.remainingOutput()==1,"树单份产率3保持，但物流只需目标1");
        done(one,TaskSession.Kind.COLLECT,"out",1,0);done(one,TaskSession.Kind.DEPOSIT,"out",1,1);one.finishBatch();
        check(one.state()==TaskSession.State.COMPLETED,"匹配旧输出1满足目标1，无需收额外2");
        TaskSession all=ready(5,3,1,true);
        check(all.batch().outputCount==6&&all.remainingOutput()==5,"ALL只收实际需求5而非整份6");
        done(all,TaskSession.Kind.COLLECT,"out",5,0);done(all,TaskSession.Kind.DEPOSIT,"out",5,5);all.finishBatch();
        check(all.state()==TaskSession.State.COMPLETED,"ALL目标5完成");
        ExecutionPlan p=plan(5,3,"raw","out",Collections.<String,Long>emptyMap());
        TaskSession serial=TaskSession.logistics(p,"exact","world",Collections.singletonList(MachineInputConfiguration.empty(p,0).assign(0,"raw").quantity(0,1)));
        serial.start();approve(serial,ExecutionPlan.Mode.ONE_RECIPE);serial.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        check(serial.remainingOutput()==3,"ONE第一批需3");done(serial,TaskSession.Kind.COLLECT,"out",3,0);done(serial,TaskSession.Kind.DEPOSIT,"out",3,3);serial.finishBatch();
        approve(serial,ExecutionPlan.Mode.ONE_RECIPE);serial.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        check(serial.batch().outputCount==3&&serial.remainingOutput()==2,"ONE第二批只需2，树batch产率不变");
        done(serial,TaskSession.Kind.COLLECT,"out",2,0);done(serial,TaskSession.Kind.DEPOSIT,"out",2,2);serial.finishBatch();
        check(TaskSession.restore(serial.checkpoint(),"world").stepIndex()==1,"按需3加2两批严格重放");
        TaskSession partial=ready(2,3,4,true);done(partial,TaskSession.Kind.COLLECT,"out",1,0);
        check(partial.remainingOutput()==1&&partial.deliveryRuns()==1&&amount(partial.inputRequirements(partial.batch()),"raw")==4,"部分旧输出1后仍完整actual4单次量，不按剩余件数裁原料");
        done(partial,TaskSession.Kind.TAKE,"raw",4,0);doneFeed(partial,0,"raw",4,4);
        done(partial,TaskSession.Kind.COLLECT,"out",1,1);done(partial,TaskSession.Kind.DEPOSIT,"out",2,2);partial.finishBatch();
        check(partial.state()==TaskSession.State.COMPLETED,"超量投入不强制多收配方余产");
        TaskSession huge=ready(Long.MAX_VALUE,Long.MAX_VALUE,0,true);
        check(huge.remainingOutput()==Long.MAX_VALUE&&huge.deliveryRuns()==1,"Long.MAX目标与产率计算不使用加yield减1溢出公式");
        done(huge,TaskSession.Kind.COLLECT,"out",Long.MAX_VALUE,0);done(huge,TaskSession.Kind.DEPOSIT,"out",Long.MAX_VALUE,Long.MAX_VALUE);huge.finishBatch();
        check(TaskSession.restore(huge.checkpoint(),"world").stepIndex()==1,"最大整数目标收尾可严格重放");
        reject(()->ready(Long.MAX_VALUE,2,1,true),"不接受产率metadata造成总产量乘法溢出");
    }
    private static void oldOutputCompletes() {
        TaskSession s=ready(2,1,1,true);
        check(s.inventoryLogistics(),"显式物流模式");check(s.remainingOutput()==2,"初始输出需求");
        done(s,TaskSession.Kind.COLLECT,"out",2,0);
        check(s.remainingOutput()==0,"只有真实收货抵目标");check(s.deliveryRuns()==0,"旧输出全够不再投料");
        reject(()->s.begin(TaskSession.Kind.TAKE,"raw",1,0),"旧输出够后不再取料");
        reject(()->s.beginFeed(0,"raw",1,1),"旧输出够后不再投料");
        reject(s::finishBatch,"未存完不得完成");
        done(s,TaskSession.Kind.DEPOSIT,"out",2,2);s.finishBatch();
        check(s.state()==TaskSession.State.COMPLETED,"未投料也可由旧输出完成");
        TaskSession restored=TaskSession.restore(s.checkpoint(),"world");
        check(restored.inventoryLogistics()&&restored.stepIndex()==1,"完成日志严格重放");
        TaskSession empty=ready(1,1,0,false);done(empty,TaskSession.Kind.COLLECT,"out",1,0);done(empty,TaskSession.Kind.DEPOSIT,"out",1,1);empty.finishBatch();
        check(empty.state()==TaskSession.State.COMPLETED,"无机器输入配置也可收旧输出");
    }
    private static void partialOutputReducesDelivery() {
        TaskSession s=ready(5,2,3,true);
        check(s.batch().runs==3&&s.batch().outputCount==6&&s.remainingOutput()==5,"树批次预计6保留、实际目标5独立");
        done(s,TaskSession.Kind.COLLECT,"out",3,0);
        check(s.deliveryRuns()==1&&amount(s.inputRequirements(s.batch()),"raw")==3,"先收货后按剩余目标向上取整物流份数");
        done(s,TaskSession.Kind.TAKE,"raw",3,0);
        check(s.deliveryRuns()==1,"首TAKE冻结份数");
        doneFeed(s,0,"raw",3,3);
        check(s.collected()==3&&s.remainingOutput()==2,"投料不造产物进度");
        done(s,TaskSession.Kind.DEPOSIT,"out",3,3);
        check(s.remainingDeposits().isEmpty(),"未收齐目标也能存已收产物");
    }
    private static void startedDeliveryFreezes() {
        TaskSession s=ready(2,1,2,true);done(s,TaskSession.Kind.TAKE,"raw",4,0);
        done(s,TaskSession.Kind.COLLECT,"out",2,0);
        check(s.deliveryRuns()==2&&amount(s.inputRequirements(s.batch()),"raw")==4,"TAKE后新输出不缩已启动实际预算");
        check(amount(s.remainingDeposits(),"raw")==4&&amount(s.remainingDeposits(),"out")==2,"任务原料及实收产物均须存回");
        reject(s::finishBatch,"背包余料不能遗忘");
        done(s,TaskSession.Kind.DEPOSIT,"raw",4,4);done(s,TaskSession.Kind.DEPOSIT,"out",2,2);s.finishBatch();
        check(s.state()==TaskSession.State.COMPLETED,"旧产物抵目标并真实收尾已取未投材料");
        TaskSession before=ready(2,1,2,true);done(before,TaskSession.Kind.TAKE,"raw",4,0);
        reject(()->before.begin(TaskSession.Kind.DEPOSIT,"raw",1,4),"目标未足不能提前存待投原料");
    }
    private static void partialFeedRestores() {
        TaskSession s=ready(1,1,2,true);done(s,TaskSession.Kind.TAKE,"raw",2,0);doneFeed(s,0,"raw",1,2);
        s.pause();s.resume();approve(s,ExecutionPlan.Mode.ALL_REMAINING);
        check(s.state()!=TaskSession.State.NEEDS_CONFIRMATION,"已知partial FEED暂停可继续剩余额度");
        TaskSession restored=TaskSession.restore(s.checkpoint(),"world");approve(restored,ExecutionPlan.Mode.ALL_REMAINING);
        doneFeed(restored,0,"raw",1,1);
        reject(()->restored.beginFeed(0,"raw",1,1),"恢复后原槽不重投已确认额度");
        check(restored.collected()==0,"完全投料后仍无产物进度");
        done(restored,TaskSession.Kind.COLLECT,"out",1,0);done(restored,TaskSession.Kind.DEPOSIT,"out",1,1);restored.finishBatch();
        check(restored.state()==TaskSession.State.COMPLETED,"实际超投不强迫收超额产物");
        TaskSession multi=multiSlot();done(multi,TaskSession.Kind.TAKE,"raw",3,0);doneFeed(multi,0,"raw",1,3);
        reject(()->multi.beginFeed(0,"raw",1,2),"逐槽额度不能借同料别槽");doneFeed(multi,1,"raw",2,2);
        check(multi.state()==TaskSession.State.WAITING_PROCESS,"多槽完整投入只等待输出");
    }
    private static void zeroActual() {
        TaskSession s=ready(1,1,0,true);
        check(s.inputRequirements(s.batch()).isEmpty(),"实际0没有虚构原料需求");
        reject(()->s.beginFeed(0,"raw",0,0),"不造0动作");
        reject(()->s.begin(TaskSession.Kind.TAKE,"raw",1,0),"0实际不自动补齐");
        reject(s::finishBatch,"零投料无产物不能完成");
        done(s,TaskSession.Kind.COLLECT,"out",1,0);done(s,TaskSession.Kind.DEPOSIT,"out",1,1);s.finishBatch();checks++;
    }
    private static void unknownPending() {
        TaskSession s=ready(1,1,1,true);done(s,TaskSession.Kind.TAKE,"raw",1,0);
        TaskSession.Pending p=s.beginFeed(0,"raw",1,1);TaskSession restored=TaskSession.restore(s.checkpoint(),"world");
        check(restored.pending()!=null&&restored.state()==TaskSession.State.NEEDS_CONFIRMATION,"未知pending恢复仍待确认");
        check(!restored.confirm(p.actionId,p.generation,0),"新代次不能借旧pending重确认");
        reject(()->restored.beginFeed(0,"raw",1,1),"未知pending不重发");
    }
    private static void codecIsolation() {
        TaskSession s=ready(1,1,1,true);done(s,TaskSession.Kind.COLLECT,"out",1,0);
        Map<String,Object> cp=s.checkpoint();check(cp.get("schemaVersion").equals(3L)&&Boolean.TRUE.equals(cp.get("inventoryLogistics")),"schema3显式物流标志");
        for(int kind=0;kind<6;kind++) {
            Map<String,Object> bad=new LinkedHashMap<String,Object>(cp);
            switch(kind) {
                case 0:bad.put("schemaVersion",2L);break;
                case 1:bad.put("inventoryLogistics",false);break;
                case 2:bad.remove("inventoryLogistics");break;
                case 3:bad.put("schemaVersion",1L);break;
                case 4:bad.remove("machineInputs");break;
                case 5:bad.put("schemaVersion",3.0);break;
                default:throw new AssertionError();
            }
            reject(()->TaskSession.restore(bad,"world"),"新旧语义严格隔离："+kind);
        }
        Map<String,Object> badRecord=new LinkedHashMap<String,Object>(cp);List<Object> records=new ArrayList<Object>((List<?>)cp.get("records"));
        Map<String,Object> record=copy(records.get(0));record.put("inputSlot",0L);records.set(0,record);badRecord.put("records",records);
        reject(()->TaskSession.restore(badRecord,"world"),"非FEED不能借inputSlot");
        ExecutionPlan plan=plan(1,1,"raw","out",Collections.<String,Long>emptyMap());TaskSession old=new TaskSession(plan,"old","world");
        old.start();approve(old,ExecutionPlan.Mode.ALL_REMAINING);old.beginBatch(ExecutionPlan.Mode.ALL_REMAINING);
        check(!old.inventoryLogistics()&&old.checkpoint().get("schemaVersion").equals(1L),"旧构造器仍schema1");
        reject(()->old.begin(TaskSession.Kind.COLLECT,"out",1,0),"旧语义仍拒未投料收货");
        reject(()->TaskSession.logistics(plan(1,1,"raw","out",Collections.singletonMap("bucket",1L)),"returns","world",Collections.<MachineInputConfiguration>emptyList()),"首片不预测返还");
    }
    private static void sameIdentityCargo() {
        ExecutionPlan plan=plan(2,1,"same","same",Collections.<String,Long>emptyMap());
        TaskSession s=TaskSession.logistics(plan,"same","world",Collections.singletonList(MachineInputConfiguration.empty(plan,0).assign(0,"same").quantity(0,1)));
        s.start();approve(s,ExecutionPlan.Mode.ALL_REMAINING);s.beginBatch(ExecutionPlan.Mode.ALL_REMAINING);
        done(s,TaskSession.Kind.TAKE,"same",2,0);done(s,TaskSession.Kind.COLLECT,"same",1,2);done(s,TaskSession.Kind.DEPOSIT,"same",1,3);
        check(amount(s.remainingDeposits(),"same")==2,"同身份产物存走后原料任务余额仍在");doneFeed(s,0,"same",2,2);
        done(s,TaskSession.Kind.COLLECT,"same",1,0);done(s,TaskSession.Kind.DEPOSIT,"same",1,1);s.finishBatch();checks++;
    }
    private static void strictAmounts() {
        TaskSession s=ready(1,1,1,true);
        reject(()->s.begin(TaskSession.Kind.COLLECT,"out:wrong-nbt",1,0),"完整输出身份");
        reject(()->s.begin(TaskSession.Kind.COLLECT,"out",2,0),"不能多收目标");
        reject(()->s.begin(TaskSession.Kind.COLLECT,"out",1,Long.MAX_VALUE),"计数溢出在pending前拒");
        check(s.pending()==null&&s.deliveryRuns()==1,"失败不冻结新pending");
        reject(()->s.begin(TaskSession.Kind.CRAFT,"out",1,0),"物流不授工作台加工");
        reject(()->s.begin(TaskSession.Kind.RETURN,"bucket",1,0),"没有真实返还预算不造return");
        TaskSession inputPending=ready(2,1,2,true);done(inputPending,TaskSession.Kind.COLLECT,"out",1,0);
        inputPending.begin(TaskSession.Kind.TAKE,"raw",2,0);
        check(inputPending.deliveryRuns()==1,"首TAKE的pending建成即冻结份数");
        TaskSession restored=TaskSession.restore(inputPending.checkpoint(),"world");
        check(restored.deliveryRuns()==1&&restored.state()==TaskSession.State.NEEDS_CONFIRMATION,"未知pending重放仍保留冻结额度但不授权");
        ExecutionPlan plan=plan(Long.MAX_VALUE,1,"raw","out",Collections.<String,Long>emptyMap());
        TaskSession overflow=TaskSession.logistics(plan,"overflow","world",Collections.singletonList(MachineInputConfiguration.empty(plan,0).assign(0,"raw").quantity(0,2)));
        overflow.start();approve(overflow,ExecutionPlan.Mode.ALL_REMAINING);
        reject(()->overflow.beginBatch(ExecutionPlan.Mode.ALL_REMAINING),"实际量乘法溢出不创建批次");
        check(overflow.batch()==null&&overflow.pending()==null,"溢出无半批次");
    }
    private static void multiBatch() {
        ExecutionPlan p=plan(2,1,"raw","out",Collections.<String,Long>emptyMap());
        TaskSession s=TaskSession.logistics(p,"batches","world",Collections.singletonList(MachineInputConfiguration.empty(p,0).assign(0,"raw").quantity(0,3)));
        s.start();approve(s,ExecutionPlan.Mode.ONE_RECIPE);s.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        done(s,TaskSession.Kind.TAKE,"raw",3,0);done(s,TaskSession.Kind.COLLECT,"out",1,0);
        done(s,TaskSession.Kind.DEPOSIT,"out",1,1);done(s,TaskSession.Kind.DEPOSIT,"raw",3,3);s.finishBatch();
        check(s.confirmedRuns()==1&&s.deliveryRuns()==0,"结束当前批清实际份数及货物");
        approve(s,ExecutionPlan.Mode.ONE_RECIPE);s.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        check(s.deliveryRuns()==1&&s.remainingOutput()==1&&s.remainingDeposits().isEmpty(),"下一批用新quota不借上批货物");
        done(s,TaskSession.Kind.COLLECT,"out",1,0);done(s,TaskSession.Kind.DEPOSIT,"out",1,1);s.finishBatch();
        TaskSession r=TaskSession.restore(s.checkpoint(),"world");check(r.stepIndex()==1&&r.records().size()==6,"两批混合有取料与旧输出严格重放");
    }
    private static void replayGuards() {
        TaskSession s=ready(1,1,2,true);done(s,TaskSession.Kind.TAKE,"raw",2,0);doneFeed(s,0,"raw",1,2);
        Map<String,Object> cp=s.checkpoint();
        for(int kind=0;kind<6;kind++) {
            Map<String,Object> bad=new LinkedHashMap<String,Object>(cp);List<Object> records=new ArrayList<Object>((List<?>)cp.get("records"));
            Map<String,Object> record=copy(records.get(1));
            switch(kind) {
                case 0:record.put("inputSlot",1L);break;
                case 1:record.put("generation",0L);break;
                case 2:record.put("stepIndex",1L);break;
                case 3:record.put("actionId",copy(records.get(0)).get("actionId"));break;
                case 4:record.put("afterCount",0L);break;
                case 5:record.put("count",3L);break;
                default:throw new AssertionError();
            }
            records.set(1,record);bad.put("records",records);reject(()->TaskSession.restore(bad,"world"),"物流确认重放严格检查："+kind);
        }
        TaskSession r=TaskSession.restore(cp,"world");approve(r,ExecutionPlan.Mode.ALL_REMAINING);
        check(r.deliveryRuns()==1&&amount(r.remainingDeposits(),"raw")==1,"恢复已知partialFEED只剩未投原料货物");
        done(r,TaskSession.Kind.COLLECT,"out",1,0);done(r,TaskSession.Kind.DEPOSIT,"raw",1,1);done(r,TaskSession.Kind.DEPOSIT,"out",1,1);r.finishBatch();
        check(r.state()==TaskSession.State.COMPLETED,"部分投料也可由匹配输出满足并收尾");
    }
    private static TaskSession ready(long target,long yield,long actual,boolean configured) {
        ExecutionPlan plan=plan(target,yield,"raw","out",Collections.<String,Long>emptyMap());
        List<MachineInputConfiguration> inputs=configured?Collections.singletonList(MachineInputConfiguration.empty(plan,0).assign(0,"raw").quantity(0,actual)):Collections.<MachineInputConfiguration>emptyList();
        TaskSession s=TaskSession.logistics(plan,"task","world",inputs);s.start();approve(s,ExecutionPlan.Mode.ALL_REMAINING);s.beginBatch(ExecutionPlan.Mode.ALL_REMAINING);return s;
    }
    private static TaskSession multiSlot() {
        ExecutionPlan p=plan(1,1,"raw","out",Collections.<String,Long>emptyMap());
        MachineInputConfiguration edit=MachineInputConfiguration.empty(p,0).assign(0,"raw").assign(1,"raw").quantity(0,1).quantity(1,2);
        TaskSession s=TaskSession.logistics(p,"multi","world",Collections.singletonList(edit));s.start();approve(s,ExecutionPlan.Mode.ALL_REMAINING);s.beginBatch(ExecutionPlan.Mode.ALL_REMAINING);return s;
    }
    private static ExecutionPlan plan(long target,long yield,String input,String output,Map<String,Long> returns) {return ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"recipe",output,target,yield,Collections.singletonMap(input,1L),returns,Collections.<Integer>emptyList(),true)),Collections.singletonList(0));}
    private static void approve(TaskSession s,ExecutionPlan.Mode mode){long runs=s.batch()==null?s.plan.steps.get(s.stepIndex()).batch(s.confirmedRuns(),mode).runs:s.batch().runs;check(s.approvePrecheck(s.generation(),s.taskId,s.plan.snapshotId,s.worldKey,true,true,true,mode,runs,TaskSession.Processing.CLEAR),"新鲜库存预检");}
    private static void done(TaskSession s,TaskSession.Kind kind,String item,long count,long before){TaskSession.Pending p=s.begin(kind,item,count,before);check(s.confirm(p.actionId,p.generation,kind==TaskSession.Kind.DEPOSIT?before-count:before+count),"真实差量确认："+kind);}
    private static void doneFeed(TaskSession s,int slot,String item,long count,long before){TaskSession.Pending p=s.beginFeed(slot,item,count,before);check(s.confirm(p.actionId,p.generation,before-count),"真实逐槽FEED确认");}
    private static long amount(Map<String,Long> map,String key){Long value=map.get(key);return value==null?0:value;}
    @SuppressWarnings("unchecked") private static Map<String,Object> copy(Object value){return new LinkedHashMap<String,Object>((Map<String,Object>)value);}
    private interface Action {void run();}
    private static void reject(Action action,String message){checks++;try{action.run();}catch(IllegalArgumentException|IllegalStateException expected){return;}throw new AssertionError(message);}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
