package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.Field;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

/** 首次载体资格检查也可能失败；先持久原任务，不能靠再次start补回身份。 */
public final class FluidInitialCheckpointTest {
    private static int checks;
    private FluidInitialCheckpointTest() {}
    public static void main(String[] arguments)throws Exception {
        waitingAndRecovery();
        completedWriteAfterLongPause();
        waitingProcessRecovery();
        for(int mode=1;mode<=4;mode++){failure(mode);}
        for(int mode=0;mode<2;mode++){cancelled(mode);}
        System.out.println("FluidInitialCheckpointTest: "+checks+" checks");
    }
    private static void completedWriteAfterLongPause()throws Exception {
        Port p=new Port();TaskRuntime r=FluidCarrierRuntimeTest.start(p.f,p);p.holdNext=true;
        r.enableAutomaticLogistics();p.completeWrite();
        Field started=TaskRuntime.class.getDeclaredField("writeStarted");started.setAccessible(true);
        started.setLong(r,System.nanoTime()-10000000001L);r.tick();
        check(r.phase()==TaskRuntime.Phase.READY&&p.inspections==0&&p.moves==0,
                "已完成的原检查点即使迟消费也确认成功，不因总等待时间误判失败");
    }
    private static void waitingProcessRecovery()throws Exception {
        FluidCarrierRuntimeTest.Fixture f=new FluidCarrierRuntimeTest.Fixture(null);
        FluidCarrierRuntimeTest.Port p=new FluidCarrierRuntimeTest.Port(f);TaskRuntime r=FluidCarrierRuntimeTest.start(f,p);
        r.acquireFluidCarrier(f.empty,2,"5:water:null",1000);ticks(r,20);
        r.transferFluid(f.fluidSource,2,1000);ticks(r,20);r.transferFluid(f.fluidInput,2,1000);ticks(r,20);
        check(p.last.fluidReceipts.size()==2&&p.moves==1,"已确认完整取液投液前缀，原空载体仍待归还");
        TaskRuntime recovered=new TaskRuntime(p);recovered.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","resumed",ExecutionPlan.Mode.ONE_RECIPE);ticks(recovered,100);
        check("WAITING_PROCESS".equals(recovered.status().get("sessionState")),"已投料恢复保留合法等待产物状态");
        p.holdNext=true;recovered.enableAutomaticLogistics();ticks(recovered,20);
        check(p.moves==1&&p.fluidMoves==2,"恢复等待检查点时也不重复投料或提前返桶");
        p.completeWrite();ticks(recovered,150);
        check(p.count(f.empty)==2&&p.fluidMoves==2&&p.moves==2,"检查点成功后只归还原载体，等待产物不重投");
        p.put(f.output,"product",1);ticks(recovered,100);
        check(recovered.phase()==TaskRuntime.Phase.COMPLETED&&p.count(f.deposit)==1,"等待状态安全收尾后仍可收存完成原任务");
    }
    private static void waitingAndRecovery()throws Exception {
        Port p=new Port();TaskRuntime r=FluidCarrierRuntimeTest.start(p.f,p);p.holdNext=true;
        r.enableAutomaticLogistics();ticks(r,20);
        check("WRITE_CHECKPOINT".equals(r.status().get("phase")),"首动作前等待专用持久检查点");
        check(p.writes==1&&p.inspections==0&&p.moves==0&&p.fluidMoves==0,"Future未成功不得查载体或执行任何转移");
        check(p.last.pendingIntent==null&&p.last.pendingFluid==null&&p.last.receipts.isEmpty()&&p.last.fluidReceipts.isEmpty(),"检查点不伪造pending或回执");
        check(p.last.initialBackpack.size()==36&&p.last.privateReserved.get(0)==1&&p.last.privateReserved.get(1)==1,"检查点保留完整36槽私人基线");
        p.completeWrite();r.tick();
        check(r.phase()==TaskRuntime.Phase.READY&&p.inspections==0,"写成功只回READY，不在确认tick运行首动作");
        ticks(r,80);
        check(r.phase()==TaskRuntime.Phase.BLOCKED&&p.inspections==1&&p.moves==0,"首载体检查异常安全停止");
        java.nio.file.Path file=java.nio.file.Files.createTempFile("fluid-initial-checkpoint-",".json");
        TaskRuntimeStore.Envelope durable;
        try{TaskRuntimeStore.write(file,p.last);durable=TaskRuntimeStore.read(file);}
        finally{java.nio.file.Files.deleteIfExists(file);}
        TaskRuntime recovered=new TaskRuntime(p);recovered.restore(durable,"world","new-episode",ExecutionPlan.Mode.ONE_RECIPE);ticks(recovered,100);
        check(recovered.phase()==TaskRuntime.Phase.READY&&p.moves==0&&p.inspections==1,"原任务恢复只重扫，不自动重查载体或启动");
        check("carrier-task".equals(recovered.status().get("taskId"))&&"carrier-snapshot".equals(recovered.status().get("snapshotId")),"恢复保持原task与snapshot");
        check(((Number)recovered.status().get("receiptCount")).intValue()==0,"恢复不增加回执");
    }
    private static void failure(int mode)throws Exception {
        Port p=new Port();TaskRuntime r=FluidCarrierRuntimeTest.start(p.f,p);p.writeMode=mode;p.holdNext=mode==3;
        try{r.enableAutomaticLogistics();}catch(IllegalStateException expected){/* 同步缺少Future也必须阻断。 */}
        if(mode==3){Field started=TaskRuntime.class.getDeclaredField("writeStarted");started.setAccessible(true);started.setLong(r,System.nanoTime()-10000000001L);}
        ticks(r,20);
        if(mode==3){
            check(r.phase()==TaskRuntime.Phase.WRITE_CHECKPOINT&&p.inspections==0&&p.moves==0&&p.fluidMoves==0&&p.writes==1,
                    "检查点长等待保留同一Future，未确认前不查载体或搬运");
            r.pause();p.completeWrite();ticks(r,20);
            check(r.phase()==TaskRuntime.Phase.PAUSED&&p.inspections==0&&p.moves==0&&p.writes==1,
                    "长等待时停止，后来成功仅收妥事实，不重新启动");
            return;
        }
        check(r.phase()==TaskRuntime.Phase.BLOCKED,"检查点异常或null必须阻断："+mode);
        check(p.inspections==0&&p.moves==0&&p.fluidMoves==0&&p.writes==1,"失败不查载体、不搬运、不自动重试："+mode);
    }
    private static void cancelled(int mode)throws Exception {
        Port p=new Port();TaskRuntime r=FluidCarrierRuntimeTest.start(p.f,p);p.holdNext=true;r.enableAutomaticLogistics();
        if(mode==0){r.pause();}else{r.worldChanged("different-world");}
        p.completeWrite();ticks(r,50);
        check(r.phase()==TaskRuntime.Phase.PAUSED&&p.inspections==0&&p.moves==0,"暂停或世界变化后晚到成功不恢复自动执行："+mode);
        check(Boolean.FALSE.equals(r.status().get("automaticLogistics")),"接管取消原自动许可："+mode);
    }
    private static final class Port extends FluidCarrierRuntimeTest.Port {
        int inspections,writes,writeMode;
        Port(){super(new FluidCarrierRuntimeTest.Fixture(null));}
        @Override public Future<Void> write(TaskRuntimeStore.Envelope envelope){
            writes++;
            if(writeMode==4){throw new IllegalStateException("synchronous checkpoint failure");}
            if(writeMode==1){last=TaskRuntimeStore.Envelope.fromData(envelope.toData());CompletableFuture<Void> result=new CompletableFuture<Void>();result.completeExceptionally(new IllegalStateException("checkpoint write failed"));return result;}
            if(writeMode==2){last=TaskRuntimeStore.Envelope.fromData(envelope.toData());return null;}
            return super.write(envelope);
        }
        @Override public TaskRuntime.FluidCarrierSelection inspectFluidCarrierAmount(TaskConfiguration.Endpoint source,String identity,int maximum,String episode){
            inspections++;throw new IllegalStateException("native carrier shape rejected");
        }
    }
    private static void ticks(TaskRuntime runtime,int count){for(int i=0;i<count;i++){runtime.tick();}}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
