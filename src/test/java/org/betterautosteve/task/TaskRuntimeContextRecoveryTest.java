package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

/** 瞬时上下文故障只撤销调度和收文件结果，不借恢复入口重放库存动作。 */
public final class TaskRuntimeContextRecoveryTest {
    private static int checks;
    private TaskRuntimeContextRecoveryTest(){ }
    public static void main(String[] args)throws Exception{
        noTaskAndScan();pendingNeverExecutes();confirmedWriteResumesOnlyOnClick();knownFeedNeverRepeats();stockDecisionDrains();failedWriteStaysBlocked();lateWriteDoesNotRevive();durableReplacementProof();
        System.out.println("TaskRuntimeContextRecoveryTest: "+checks+" checks passed");
    }
    private static TaskRuntimeLogisticsTest.Fixture ready(){
        TaskRuntimeLogisticsTest.Fixture fixture=new TaskRuntimeLogisticsTest.Fixture(1,1);
        fixture.runtime.startLogistics(fixture.plan,fixture.config,"context-task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.singletonList(fixture.edit));fixture.scan();
        check(fixture.runtime.phase()==TaskRuntime.Phase.READY,"fixture完整新扫就绪");return fixture;
    }
    private static void noTaskAndScan(){
        TaskRuntimeLogisticsTest.Fixture empty=new TaskRuntimeLogisticsTest.Fixture(1,1);empty.runtime.suspendForContextRecovery();
        check(empty.runtime.serviceContextRecovery()&&empty.runtime.status().get("taskId")==null,"无任务可恢复配置入口，不创建任务");
        check(empty.runtime.contextDurableForReplacement(null),"无任务且无WAL可安全换上下文，不要求退出标题");
        TaskRuntimeLogisticsTest.Fixture scanning=new TaskRuntimeLogisticsTest.Fixture(1,1);
        scanning.runtime.startLogistics(scanning.plan,scanning.config,"scan-task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.singletonList(scanning.edit));
        scanning.runtime.suspendForContextRecovery();int reads=scanning.port.sourceReads;for(int i=0;i<30;i++){scanning.runtime.tick();}
        check(scanning.runtime.serviceContextRecovery()&&scanning.runtime.phase()==TaskRuntime.Phase.PAUSED&&scanning.port.sourceReads==reads&&scanning.port.moves==0,"巡回故障立即暂停，恢复服务不读库存或派发动作");
        check(!scanning.runtime.contextDurableForReplacement(null),"未持久的活动任务不能当作无任务丢弃");
    }
    private static void pendingNeverExecutes(){
        TaskRuntimeLogisticsTest.Fixture fixture=ready();fixture.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,TaskRuntimeLogisticsTest.source(),TaskRuntimeLogisticsTest.bag(0));
        String pending=(String)fixture.runtime.status().get("pendingActionId");fixture.runtime.suspendForContextRecovery();
        check(!fixture.runtime.serviceContextRecovery()&&fixture.port.moves==0,"pending文件未确认只等待，不执行");
        fixture.port.pending.complete(null);check(fixture.runtime.serviceContextRecovery(),"pending文件确认后配置入口可恢复");
        for(int i=0;i<25;i++){fixture.runtime.tick();fixture.runtime.serviceContextRecovery();}
        check(fixture.port.moves==0&&pending.equals(fixture.runtime.status().get("pendingActionId"))&&fixture.runtime.phase()==TaskRuntime.Phase.PAUSED,"已落盘pending仍原样未知且零重发");
        reject(()->fixture.runtime.recheckConfiguredTask("world"),"再次开始不能洗掉未执行pending");
    }
    private static void confirmedWriteResumesOnlyOnClick(){
        TaskRuntimeLogisticsTest.Fixture fixture=ready();fixture.runtime.enableAutomaticLogistics();
        fixture.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,TaskRuntimeLogisticsTest.source(),TaskRuntimeLogisticsTest.bag(0));fixture.port.pending.complete(null);fixture.runtime.tick();
        check(fixture.port.moves==1&&fixture.runtime.phase()==TaskRuntime.Phase.WRITE_CONFIRMED,"真实TAKE已发生，确认文件尚未完成");
        fixture.runtime.suspendForContextRecovery();check(!fixture.runtime.serviceContextRecovery(),"真实动作确认文件未完成继续等待");fixture.port.pending.complete(null);
        check(fixture.runtime.serviceContextRecovery()&&fixture.runtime.phase()==TaskRuntime.Phase.PAUSED&&!Boolean.TRUE.equals(fixture.runtime.status().get("automaticLogistics")),"确认文件收妥后仍暂停且无自动许可");
        int reads=fixture.port.sourceReads;for(int i=0;i<30;i++){fixture.runtime.tick();fixture.runtime.serviceContextRecovery();}
        check(fixture.port.moves==1&&fixture.port.sourceReads==reads&&fixture.runtime.reason().contains("点击"),"入口恢复后不扫描、不自动投料，提示用户再点开始");
        fixture.runtime.recheckConfiguredTask("world");fixture.scan();fixture.runtime.enableAutomaticLogistics();fixture.run(40);
        check(fixture.port.takes==1&&fixture.port.feeds==1&&fixture.runtime.reason().contains("等待产物"),"用户再开始先新扫，已取不重取，恰好投一次");
    }
    private static void stockDecisionDrains(){
        TaskRuntimeLogisticsTest.Fixture fixture=new TaskRuntimeLogisticsTest.Fixture(1,1);ExecutionPlan scope=fixture.plan.selectConfiguredNodes(Collections.singletonList(0));
        fixture.runtime.startStockAwareLogistics(scope,fixture.config,"stock-context","episode",ExecutionPlan.Mode.ONE_RECIPE,
                Collections.singletonList(MachineInputConfiguration.empty(scope,0).assign(0,"ore").quantity(0,1)),Collections.<TaskRuntime.WorkbenchPermit>emptyList());
        fixture.scan();check(fixture.runtime.stockDecisionPending(),"库存决定独立文件屏障已建立");fixture.runtime.pause();fixture.runtime.suspendForContextRecovery();fixture.runtime.suspendForContextRecovery();fixture.port.pending.complete(null);
        check(fixture.runtime.serviceContextRecovery()&&!fixture.runtime.stockDecisionPending()&&fixture.runtime.phase()==TaskRuntime.Phase.PAUSED,"库存决定文件确认不会卡死或回到扫描");
        fixture.runtime.recheckConfiguredTask("world");fixture.scan();fixture.runtime.enableAutomaticLogistics();fixture.run(50);
        check(fixture.port.takes==1&&fixture.port.feeds==1,"恢复库存决定后用户可再次开始，零重复取投");
    }
    private static void knownFeedNeverRepeats(){
        TaskRuntimeLogisticsTest.Fixture fixture=ready();fixture.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,TaskRuntimeLogisticsTest.source(),TaskRuntimeLogisticsTest.bag(0));fixture.settle();
        fixture.runtime.transfer(TaskSession.Kind.FEED,"ore",1,TaskRuntimeLogisticsTest.bag(0),TaskRuntimeLogisticsTest.input());fixture.port.pending.complete(null);fixture.runtime.tick();
        check(fixture.port.feeds==1&&fixture.runtime.phase()==TaskRuntime.Phase.WRITE_CONFIRMED,"已投料事实已发生，确认尚待保存");
        fixture.runtime.pause();fixture.runtime.suspendForContextRecovery();fixture.port.pending.complete(null);check(fixture.runtime.serviceContextRecovery(),"已暂停后的已投文件确认仍可安全收妥");
        fixture.port.put(TaskRuntimeLogisticsTest.input(),null,0);fixture.runtime.recheckConfiguredTask("world");fixture.scan();fixture.runtime.enableAutomaticLogistics();fixture.run(45);
        check(fixture.port.takes==1&&fixture.port.feeds==1&&fixture.runtime.reason().contains("等待产物"),"同世界恢复后已投批仅等待，输入变空不重投");
    }
    private static void failedWriteStaysBlocked(){
        TaskRuntimeLogisticsTest.Fixture fixture=ready();fixture.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,TaskRuntimeLogisticsTest.source(),TaskRuntimeLogisticsTest.bag(0));
        fixture.runtime.suspendForContextRecovery();fixture.port.pending.completeExceptionally(new IllegalStateException("disk failure"));
        check(fixture.runtime.serviceContextRecovery()&&fixture.runtime.reason().contains("写入失败")&&fixture.port.moves==0,"文件失败解除配置入口，但任务保留失败和pending");
        reject(()->fixture.runtime.recheckConfiguredTask("world"),"文件失败不能重试或放行任务");
        check(!fixture.runtime.contextDurableForReplacement(fixture.port.last),"文件Future失败时不能凭同内存Envelope宣称已持久");
    }
    private static void lateWriteDoesNotRevive()throws Exception{
        TaskRuntimeLogisticsTest.Fixture fixture=ready();fixture.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,TaskRuntimeLogisticsTest.source(),TaskRuntimeLogisticsTest.bag(0));
        fixture.port.pending.complete(null);fixture.runtime.tick();fixture.runtime.suspendForContextRecovery();
        Field started=TaskRuntime.class.getDeclaredField("writeStarted");started.setAccessible(true);started.setLong(fixture.runtime,System.nanoTime()-11000000000L);
        check(!fixture.runtime.serviceContextRecovery()&&fixture.port.moves==1,"文件长等待保留原Future及动作事实，不误判失败");
        fixture.port.pending.complete(null);for(int i=0;i<25;i++){fixture.runtime.tick();fixture.runtime.serviceContextRecovery();}
        check(fixture.port.moves==1&&fixture.runtime.phase()==TaskRuntime.Phase.PAUSED,"迟到确认只收妥原动作事实，不自动投料");
        check(fixture.runtime.contextDurableForReplacement(fixture.port.last),"同一Future已完成后原事实可证明持久，停止许可仍撤销");
    }
    private static void durableReplacementProof()throws Exception{
        TaskRuntimeLogisticsTest.Fixture pending=ready();pending.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,TaskRuntimeLogisticsTest.source(),TaskRuntimeLogisticsTest.bag(0));
        TaskRuntimeStore.Envelope pendingWal=pending.port.last;pending.runtime.suspendForContextRecovery();
        check(!pending.runtime.contextDurableForReplacement(pendingWal),"pending Future未确认不得换运行器");pending.port.pending.complete(null);pending.runtime.serviceContextRecovery();
        Path file=Files.createTempDirectory("context-durable-pending").resolve("task.json");TaskRuntimeStore.write(file,pendingWal);TaskRuntimeStore.Envelope read=TaskRuntimeStore.read(file);
        check(pending.runtime.contextDurableForReplacement(read)&&pending.port.moves==0,"已确认真实WAL未知pending可完整保留后换上下文，暂停代次变化不误拒");
        TaskRuntimeLogisticsTest.Fixture confirmed=ready();confirmed.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,TaskRuntimeLogisticsTest.source(),TaskRuntimeLogisticsTest.bag(0));
        TaskRuntimeStore.Envelope older=confirmed.port.last;confirmed.port.pending.complete(null);confirmed.runtime.tick();TaskRuntimeStore.Envelope newer=confirmed.port.last;
        confirmed.runtime.suspendForContextRecovery();check(!confirmed.runtime.contextDurableForReplacement(newer),"已发生动作确认Future尚未完成不能替换");
        confirmed.port.pending.complete(null);confirmed.runtime.serviceContextRecovery();
        check(!confirmed.runtime.contextDurableForReplacement(older),"旧pending WAL缺最新真实TAKE确认，不能丢记忆后回退恢复");
        check(confirmed.runtime.contextDurableForReplacement(newer),"完整确认WAL含原TAKE回执/任务货物/私人基线，准许暂停后替换");
        check(!pending.runtime.contextDurableForReplacement(newer)&&!confirmed.runtime.contextDurableForReplacement(pendingWal),"pending和已确认回执互换均不能冒认完整持久状态");
        TaskRuntimeLogisticsTest.Fixture other=new TaskRuntimeLogisticsTest.Fixture(1,1,2);other.runtime.startLogistics(other.plan,other.config,"context-task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.singletonList(other.edit));other.scan();
        other.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,TaskRuntimeLogisticsTest.source(),TaskRuntimeLogisticsTest.bag(0));other.port.pending.complete(null);other.runtime.tick();other.runtime.suspendForContextRecovery();other.port.pending.complete(null);other.runtime.serviceContextRecovery();
        check(!confirmed.runtime.contextDurableForReplacement(other.port.last),"同taskId和数量回执但原树目标不同仍拒替换");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static void reject(Runnable operation,String reason){checks++;try{operation.run();}catch(IllegalStateException expected){return;}throw new AssertionError(reason);}
}
