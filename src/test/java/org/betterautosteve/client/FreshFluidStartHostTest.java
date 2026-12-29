package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskRuntimeStore;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 真实临时WAL和Host归档屏障；纯端口回执不背书机器加工或游戏验收。 */
public final class FreshFluidStartHostTest {
    private static final String WATER="5:water:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private FreshFluidStartHostTest() { }
    public static void main(String[] args)throws Exception {
        for(boolean persisted:new boolean[]{false,true}){for(boolean discard:new boolean[]{false,true}){restart(persisted,discard);}}
        changedWal();revoked();unclosed(true);freshStart(false);freshStart(true);sourceGoal();inFlightRecheck();satisfiedDuringWaiting();rebindFailedUnpersistedScan();explicitRestartReplacesMissingInitialGoal();
        changedBookmarkTargetUsesCurrentStock();
        incompleteBatchNeedsObservedOutput();
        System.out.println("FreshFluidStartHostTest: "+checks+" checks passed");
    }
    private static void restart(boolean persisted,boolean discard)throws Exception {
        try(Fixture f=new Fixture(true);Gate gate=new Gate(f.host)){
            TaskRuntimeStore.Envelope old=f.saved();String task=(String)f.runtime.status().get("taskId");
            check("COMPLETED".equals(old.session.get("state"))&&old.fluidReceipts.size()==1&&old.receipts.size()==1,"旧任务包含真实投液和收货确认");
            if(discard){f.port.bag.set(1,stack(null,0));f.port.bag.set(0,stack("water-cell",1));}
            if(persisted){set(f.host,"runtime",new TaskRuntime(f.port));}else{f.runtime.pause();}
            f.publish();TaskRuntime before=(TaskRuntime)get(f.host,"runtime");int moves=f.port.moves;
            Object pending=f.begin();invoke(f.host,"serviceEpochArchive");
            check(get(f.host,"runtime")==before&&f.port.moves==moves&&get(f.host,"configuredStartPending")==null,"归档尚未完成，不替换运行器或重投");
            check(history(f.path).isEmpty()&&TaskRuntimeStore.read(f.path).toData().equals(old.toData()),"归档等待时旧WAL原样保留");
            gate.release();waitFile(pending);invoke(f.host,"serviceEpochArchive");
            TaskRuntime fresh=(TaskRuntime)get(f.host,"runtime");
            check(fresh!=before&&fresh.phase()==TaskRuntime.Phase.SCANNING&&!task.equals(fresh.status().get("taskId")),"完成任务归档后新task从现场重新扫描");
            check(fresh.recoveryPlan().sameTreeAndScope(f.bindings.plan)&&Boolean.TRUE.equals(fresh.status().get("stockAware")),"新轮保原树目标和范围，流体材料采用物品产物现货目标");
            for(int n=0;n<200&&fresh.phase()!=TaskRuntime.Phase.WRITE_CONFIRMED&&fresh.phase()!=TaskRuntime.Phase.BLOCKED;n++){fresh.tick();invoke(f.host,"serviceConfiguredStart");}
            check(fresh.phase()==TaskRuntime.Phase.WRITE_CONFIRMED&&f.port.moves==moves,"新现货决定先落盘，不提前重投："+fresh.reason());
            TaskRuntimeStore.Envelope decided=f.saved();
            check(((Number)decided.toData().get("runtimeSchema")).intValue()==22,"新现货来源决定使用独立runtime22");
            check(decided.restore("world").stockPlan().targets.get(0)==(discard?2L:0L),"丢弃产物补缺2；保有2则目标满足");
            check(history(f.path).size()==1&&TaskRuntimeStore.read(history(f.path).get(0)).toData().equals(old.toData()),"旧完成回执不因当前丢弃产物被覆写");
            check(TaskRuntimeStore.read(f.path).toData().equals(decided.toData()),"新决定真实写回并可严格恢复");
            if(!discard){for(int n=0;n<80&&fresh.phase()!=TaskRuntime.Phase.COMPLETED;n++){fresh.tick();invoke(f.host,"serviceConfiguredStart");}check(fresh.phase()==TaskRuntime.Phase.COMPLETED&&f.port.moves==moves,"现货足够则完成，不重复投液");}
            else{
                boolean produced=false;
                for(int n=0;n<300&&fresh.phase()!=TaskRuntime.Phase.COMPLETED&&fresh.phase()!=TaskRuntime.Phase.BLOCKED;n++){
                    fresh.tick();invoke(f.host,"serviceConfiguredStart");
                    TaskRuntimeStore.Envelope live=f.saved();
                    if(!produced&&live!=null&&fresh.status().get("taskId").equals(live.session.get("taskId"))&&!live.fluidReceipts.isEmpty()){
                        // 只有新投液确认后才向真实输出端口放匹配产物，不能靠预置产物跳过投液。
                        check(f.port.moves==moves+1&&live.fluidReceipts.get(0).actualMb==1000,"新现货决定落盘授权后实际投液一次");
                        f.port.output=2;produced=true;
                    }
                }
                check(produced&&fresh.phase()==TaskRuntime.Phase.COMPLETED,"同次开始许可驱动第二轮投液、收货并完成："+fresh.status());
                check(f.port.moves==moves+2&&f.port.bag.get(1).count==2&&"empty".equals(f.port.bag.get(0).item),"第二轮只新增一次1000mB投液和一次2件收货");
                TaskRuntimeStore.Envelope second=f.saved();
                check(second.fluidReceipts.size()==1&&second.receipts.size()==1&&!task.equals(second.session.get("taskId")),"新任务不重放或混入旧回执");
                check(TaskRuntimeStore.read(history(f.path).get(0)).toData().equals(old.toData()),"第二轮完成后原WAL历史仍原样可恢复");
            }
        }
    }
    private static void explicitRestartReplacesMissingInitialGoal()throws Exception {
        try(Fixture f=new Fixture(false)){
            f.port.bag.set(1,stack("dough",1));TaskRuntime old=new TaskRuntime(f.port);
            old.startStockAwareLogistics(f.bindings.plan,f.configuration,"partial-initial-goal","episode",ExecutionPlan.Mode.ONE_RECIPE,f.bindings.backpackMachineInputs(),Collections.emptyList());
            for(int n=0;n<200&&old.phase()!=TaskRuntime.Phase.READY&&old.phase()!=TaskRuntime.Phase.BLOCKED;n++){old.tick();}
            old.transferFluid(f.configuration.fluidBindings.get(0),0,1000);settle(old);old.pause();
            f.port.bag.set(1,stack(null,0));f.port.bag.set(0,stack("water-cell",1));f.port.output=1;set(f.host,"runtime",old);f.publish();
            Map<String,Object> state=map(get(f.host,"published"));f.host.enqueueAutomaticTask(f.bindings,map(state.get("taskRecovery")));
            Object command=((AtomicReference<?>)get(f.host,"commands")).getAndSet(null);invoke(command,"execute");
            boolean supplied=false,sawArchive=false;
            for(int n=0;n<600;n++){
                TaskRuntime current=(TaskRuntime)get(f.host,"runtime");current.tick();invoke(f.host,"serviceConfiguredStart");
                Object archive=get(f.host,"epochArchive");if(archive!=null){sawArchive=true;waitFile(archive);invoke(f.host,"serviceEpochArchive");}
                current=(TaskRuntime)get(f.host,"runtime");TaskRuntimeStore.Envelope saved=f.saved();
                if(current!=old&&saved!=null&&current.status().get("taskId").equals(saved.session.get("taskId"))&&!saved.fluidReceipts.isEmpty()&&!supplied){f.port.output=1;supplied=true;}
                if(current!=old&&(current.phase()==TaskRuntime.Phase.COMPLETED||current.phase()==TaskRuntime.Phase.BLOCKED)){break;}
            }
            TaskRuntime done=(TaskRuntime)get(f.host,"runtime");
            check(sawArchive&&supplied&&done!=old&&done.phase()==TaskRuntime.Phase.COMPLETED,"同一次显式开始在旧批收尾后归档补当前缺口："+done.reason());
            check(f.port.moves==4&&f.port.input==2000&&f.port.bag.get(1).count==2,"旧投液不重放；旧收1、新投1份再收1，背包最终2");
            TaskRuntimeStore.Envelope archived=TaskRuntimeStore.read(history(f.path).get(0));
            check(archived.fluidReceipts.size()==1&&f.saved().fluidReceipts.size()==1&&!archived.session.get("taskId").equals(f.saved().session.get("taskId")),"两轮投液各一次且WAL身份与历史完整分开");
        }
    }
    private static void changedBookmarkTargetUsesCurrentStock()throws Exception {
        try(Fixture f=new Fixture(true);Gate gate=new Gate(f.host)){
            f.runtime.pause();f.publish();
            ExecutionPlan.Step step=f.bindings.plan.steps.get(0);
            ExecutionPlan.Node node=new ExecutionPlan.Node(step.node.id,step.node.recipeKey,step.node.output,5,step.node.outputPerRun,
                    step.node.inputsPerRun,step.node.returnsPerRun,step.node.fluidInputsMbPerRun,step.node.dependencies,true);
            ExecutionPlan current=ExecutionPlan.compile("changed-count",Collections.singletonList(node),Collections.singletonList(node.id))
                    .selectConfiguredNodes(Collections.singletonList(node.id));
            StationBindings updated=f.bindings.forCurrentTarget(current);
            check(updated.genericMachines.equals(f.bindings.genericMachines)&&updated.revision==f.bindings.revision,
                    "滚轮改目标不需要重绑机器或重存配置");
            Map<String,Object> state=map(get(f.host,"published"));
            f.host.enqueueAutomaticTask(updated,map(state.get("taskRecovery")));
            Object command=((AtomicReference<?>)get(f.host,"commands")).getAndSet(null);invoke(command,"execute");
            Object archive=get(f.host,"epochArchive");
            gate.release();waitFile(archive);invoke(f.host,"serviceEpochArchive");
            TaskRuntime fresh=(TaskRuntime)get(f.host,"runtime");
            for(int n=0;n<200&&fresh.phase()!=TaskRuntime.Phase.WRITE_CONFIRMED&&fresh.phase()!=TaskRuntime.Phase.BLOCKED;n++){
                fresh.tick();invoke(f.host,"serviceConfiguredStart");
            }
            check(fresh.recoveryPlan().steps.get(0).node.target==5&&f.saved().restore("world").stockPlan().targets.get(0)==3L,
                    "开始按当前目标5和实际背包2重算缺口3");
            check(f.port.moves==2&&history(f.path).size()==1,"新缺口保存前无新增动作，旧完成事实真实归档");
        }
    }
    private static void incompleteBatchNeedsObservedOutput()throws Exception {
        try(Fixture f=new Fixture(false)){
            TaskRuntime current=new TaskRuntime(f.port);
            current.startStockAwareLogistics(f.bindings.plan,f.configuration,"unconfirmed-output","episode",ExecutionPlan.Mode.ONE_RECIPE,
                    f.bindings.backpackMachineInputs(),Collections.emptyList());
            for(int n=0;n<200&&current.phase()!=TaskRuntime.Phase.READY;n++){current.tick();}
            current.transferFluid(f.configuration.fluidBindings.get(0),0,1000);settle(current);current.pause();
            set(f.host,"runtime",current);f.publish();Map<String,Object> state=map(get(f.host,"published"));
            f.host.enqueueAutomaticTask(f.bindings,map(state.get("taskRecovery")));
            Object command=((AtomicReference<?>)get(f.host,"commands")).getAndSet(null);invoke(command,"execute");
            for(int n=0;n<200&&current.phase()!=TaskRuntime.Phase.BLOCKED;n++){current.tick();invoke(f.host,"serviceConfiguredStart");}
            check(current.phase()==TaskRuntime.Phase.BLOCKED&&current.reason().contains("步骤 1")&&current.reason().contains("检查机器"),
                    "旧批未观察到相同现场产物时提示核查节点");
            check(f.port.moves==1&&f.port.input==1000&&history(f.path).isEmpty(),"未知在制品不会触发重投或归档新开");
        }
    }
    private static void rebindFailedUnpersistedScan()throws Exception {
        try(Fixture f=new Fixture(true);Gate gate=new Gate(f.host)){
            TaskRuntimeStore.Envelope durable=f.saved();f.runtime.pause();f.publish();Object pending=f.begin();
            gate.release();waitFile(pending);invoke(f.host,"serviceEpochArchive");
            TaskRuntime failed=(TaskRuntime)get(f.host,"runtime");
            f.port.failOldMachine=true;for(int n=0;n<100&&failed.phase()!=TaskRuntime.Phase.BLOCKED;n++){failed.tick();invoke(f.host,"serviceConfiguredStart");}
            check(failed.phase()==TaskRuntime.Phase.BLOCKED&&failed.canRestartUnpersistedInitialScan("world"),"新轮旧机器初扫失败仍无持久事实或完整基线");
            check(TaskRuntimeStore.read(f.path).toData().equals(durable.toData()),"失败初扫未覆盖上一完成任务WAL");
            StationBindings updated=f.bindings.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(f.bindings.plan,0),
                    Endpoint.inventory("world",0,7,4,2,1,0,1),1,Collections.singletonList(0),MachineInputConfiguration.empty(f.bindings.plan,0),Collections.singleton(0))
                    .putFluidPort(0,Role.INPUT,WATER,new GenericFluidPort.Address("world",0,7,4,2,1)).backpackExecutionBindings();
            f.publish();int oldReads=f.port.oldMachineReads,moves=f.port.moves;Map<String,Object> state=map(get(f.host,"published"));
            f.host.enqueueAutomaticTask(updated,map(state.get("taskRecovery")));Object command=((AtomicReference<?>)get(f.host,"commands")).getAndSet(null);invoke(command,"execute");
            TaskRuntime fresh=(TaskRuntime)get(f.host,"runtime");
            check(fresh!=failed&&fresh.phase()==TaskRuntime.Phase.SCANNING&&get(f.host,"epochArchive")==null,"新绑定只重建无事实初扫，不伪造不完整归档");
            check(TaskRuntimeStore.read(f.path).toData().equals(durable.toData())&&history(f.path).size()==1,"重建时旧完成WAL与既有历史保持完整");
            for(int n=0;n<100&&fresh.phase()!=TaskRuntime.Phase.WRITE_CONFIRMED&&fresh.phase()!=TaskRuntime.Phase.BLOCKED;n++){fresh.tick();}
            check(fresh.phase()==TaskRuntime.Phase.WRITE_CONFIRMED&&f.port.oldMachineReads==oldReads&&f.port.newMachineReads>0&&f.port.moves==moves,
                    "新决定保存前仅扫描新机器且零搬运："+fresh.reason());
            check(!fresh.canRestartUnpersistedInitialScan("world")&&!durable.session.get("taskId").equals(f.saved().session.get("taskId")),"一旦保存新决定，纯初扫替换资格即撤销");
        }
    }
    private static void freshStart(boolean persisted)throws Exception {
        try(Fixture f=new Fixture(false);Gate gate=new Gate(f.host)){
            // 先保存一个零动作的现货决定，复现重进配置后revision改变而旧决定仍冻结的现场。
            TaskRuntime old=new TaskRuntime(f.port);
            old.startStockAwareLogistics(f.bindings.plan,f.configuration,"old-stock","episode",ExecutionPlan.Mode.ONE_RECIPE,f.bindings.backpackMachineInputs(),Collections.emptyList());
            for(int n=0;n<200&&old.phase()!=TaskRuntime.Phase.READY&&old.phase()!=TaskRuntime.Phase.BLOCKED;n++){old.tick();}
            check(old.phase()==TaskRuntime.Phase.READY&&f.saved().restore("world").stockPlan()!=null,"零动作原现货决定已持久");
            old.pause();set(f.host,"runtime",persisted?new TaskRuntime(f.port):old);
            TaskRuntimeStore.Envelope before=f.saved();int moves=f.port.moves;
            StationBindings updated=f.bindings.putFluidPort(0,Role.INPUT,WATER,new GenericFluidPort.Address("world",0,1,4,2,2));
            check(updated.revision>f.bindings.revision,"重新确认配置有新修订");
            // 玩家把产物放入背包，新开始必须使用新现场而非原target2决定。
            f.port.bag.set(1,stack("dough",2));f.publish();
            Map<String,Object> state=map(get(f.host,"published"));f.host.enqueueAutomaticTask(updated,map(state.get("taskRecovery")));
            Object command=((AtomicReference<?>)get(f.host,"commands")).getAndSet(null);invoke(command,"execute");
            Object pending=get(f.host,"epochArchive");check(pending!=null,"零动作旧决定先归档而非改写配置");
            TaskRuntime held=(TaskRuntime)get(f.host,"runtime");invoke(f.host,"serviceEpochArchive");
            check(get(f.host,"runtime")==held&&f.port.moves==moves,"归档Future前不新建不投液");
            gate.release();waitFile(pending);invoke(f.host,"serviceEpochArchive");
            TaskRuntime fresh=(TaskRuntime)get(f.host,"runtime");
            check(fresh!=held&&fresh.phase()==TaskRuntime.Phase.SCANNING,"重新确认从新现场扫描");
            for(int n=0;n<200&&fresh.phase()!=TaskRuntime.Phase.COMPLETED&&fresh.phase()!=TaskRuntime.Phase.BLOCKED;n++){fresh.tick();invoke(f.host,"serviceConfiguredStart");}
            check(fresh.phase()==TaskRuntime.Phase.COMPLETED&&f.port.moves==moves,"原决定缺2但新现场有2，零新投料完成："+fresh.reason());
            check(f.saved().restore("world").stockPlan().targets.get(0)==0L,"持久的是新现场目标0决定");
            check(history(f.path).size()==1&&TaskRuntimeStore.read(history(f.path).get(0)).session.get("stockPlan").equals(before.session.get("stockPlan"))&&TaskRuntimeStore.read(history(f.path).get(0)).session.get("records").equals(before.session.get("records")),"旧检查决定完整保留于历史");
        }
    }
    private static void sourceGoal()throws Exception {
        for(boolean storage:new boolean[]{false,true}){
            try(Fixture f=new Fixture(false)){
                StationBindings saved=f.bindings.putStorageContainer(Endpoint.inventory("world",0,3,4,2,1,0,1),1).backpackExecutionBindings();
                if(storage){f.port.chest=2;}else{f.port.output=2;}
                TaskRuntime runtime=new TaskRuntime(f.port);
                runtime.startStockAwareLogistics(saved.plan,saved.backpackConfiguration(),"existing-goal","episode",ExecutionPlan.Mode.ONE_RECIPE,saved.backpackMachineInputs(),Collections.emptyList());
                for(int n=0;n<200&&runtime.phase()!=TaskRuntime.Phase.READY&&runtime.phase()!=TaskRuntime.Phase.BLOCKED;n++){runtime.tick();}
                check(runtime.phase()==TaskRuntime.Phase.READY,"现货目标完成扫描："+runtime.reason());runtime.enableAutomaticLogistics();
                for(int n=0;n<300&&runtime.phase()!=TaskRuntime.Phase.COMPLETED&&runtime.phase()!=TaskRuntime.Phase.BLOCKED;n++){runtime.tick();}
                check(runtime.phase()==TaskRuntime.Phase.COMPLETED&&f.port.moves==1&&f.port.input==0,"存储或机器已有目标直接收取且不投水："+runtime.reason());
                check(f.port.bag.get(1).count==2&&"water-cell".equals(f.port.bag.get(0).item),"产物实际进入背包且原水不消耗");
                check(f.saved().receipts.get(0).intent.kind==(storage?TaskSession.Kind.SOURCE_COLLECT:TaskSession.Kind.COLLECT),"目标严格使用对应SOURCE或OUTPUT角色");
            }
        }
    }
    private static void inFlightRecheck()throws Exception {
        try(Fixture f=new Fixture(false)){
            TaskRuntime runtime=new TaskRuntime(f.port);
            runtime.startStockAwareLogistics(f.bindings.plan,f.configuration,"waiting-task","episode",ExecutionPlan.Mode.ONE_RECIPE,f.bindings.backpackMachineInputs(),Collections.emptyList());
            for(int n=0;n<200&&runtime.phase()!=TaskRuntime.Phase.READY&&runtime.phase()!=TaskRuntime.Phase.BLOCKED;n++){runtime.tick();}
            check(runtime.phase()==TaskRuntime.Phase.READY,"新协议READY");runtime.transferFluid(f.configuration.fluidBindings.get(0),0,1000);settle(runtime);
            TaskRuntimeStore.Envelope fed=f.saved();check(fed.fluidReceipts.size()==1&&f.port.input==1000,"真实已投水原回执存在");
            runtime.pause();f.port.bag.set(2,stack("changed-book",2));
            TaskRuntime recovered=new TaskRuntime(f.port);recovered.restore(fed,"world","new-episode",ExecutionPlan.Mode.ONE_RECIPE);
            recovered.prepareFreshConfiguredRecheck();
            for(int n=0;n<200&&recovered.phase()!=TaskRuntime.Phase.READY&&recovered.phase()!=TaskRuntime.Phase.BLOCKED;n++){recovered.tick();}
            check(recovered.phase()==TaskRuntime.Phase.READY,"有真实投液仍可重新读取非在途背包："+recovered.reason());
            recovered.enableAutomaticLogistics();for(int n=0;n<80;n++){recovered.tick();}
            check(f.port.moves==1&&f.port.input==1000&&recovered.phase()==TaskRuntime.Phase.READY,"无输出时等原投料而不再投水："+recovered.reason());
            f.port.output=2;for(int n=0;n<200&&recovered.phase()!=TaskRuntime.Phase.COMPLETED&&recovered.phase()!=TaskRuntime.Phase.BLOCKED;n++){recovered.tick();}
            check(recovered.phase()==TaskRuntime.Phase.COMPLETED&&f.port.moves==2,"稍后产物出现可正常收货完成："+recovered.reason());
            TaskRuntimeStore.Envelope result=f.saved();check(result.fluidReceipts.size()==1&&!result.backpackRechecks.isEmpty(),"新基线与旧投液回执联合持久");
            TaskRuntimeStore.Envelope.fromData(result.toData());
        }
    }
    private static void satisfiedDuringWaiting()throws Exception {
        try(Fixture f=new Fixture(false)){
            TaskRuntime runtime=new TaskRuntime(f.port);runtime.startStockAwareLogistics(f.bindings.plan,f.configuration,"goal-waiting","episode",ExecutionPlan.Mode.ONE_RECIPE,f.bindings.backpackMachineInputs(),Collections.emptyList());
            for(int n=0;n<200&&runtime.phase()!=TaskRuntime.Phase.READY&&runtime.phase()!=TaskRuntime.Phase.BLOCKED;n++){runtime.tick();}
            runtime.transferFluid(f.configuration.fluidBindings.get(0),0,1000);settle(runtime);runtime.pause();
            f.port.bag.set(1,stack("dough",2));
            TaskRuntime recovered=new TaskRuntime(f.port);recovered.restore(f.saved(),"world","goal-recheck",ExecutionPlan.Mode.ONE_RECIPE);recovered.prepareFreshConfiguredRecheck();
            for(int n=0;n<200&&recovered.phase()!=TaskRuntime.Phase.PAUSED&&recovered.phase()!=TaskRuntime.Phase.BLOCKED;n++){recovered.tick();}
            check(recovered.phase()==TaskRuntime.Phase.PAUSED&&recovered.reason().contains("目标已满足")&&f.port.moves==1,"已有目标时保存重检并暂停原批，不追加投入："+recovered.reason());
            check(f.saved().fluidReceipts.size()==1&&f.saved().session.get("state").equals("PAUSED"),"原已投日志不伪造完成/收货");
            f.port.bag.set(1,stack(null,0));
            TaskRuntime again=new TaskRuntime(f.port);again.restore(f.saved(),"world","goal-gone",ExecutionPlan.Mode.ONE_RECIPE);again.prepareFreshConfiguredRecheck();
            for(int n=0;n<200&&again.phase()!=TaskRuntime.Phase.READY&&again.phase()!=TaskRuntime.Phase.BLOCKED;n++){again.tick();}
            check(again.phase()==TaskRuntime.Phase.READY,"目标再次移除后仍可检查原已投批："+again.reason());again.enableAutomaticLogistics();
            for(int n=0;n<80;n++){again.tick();}check(f.port.moves==1&&again.phase()==TaskRuntime.Phase.READY,"原已投额度继续等待而不重投");
        }
    }
    private static void changedWal()throws Exception {
        try(Fixture f=new Fixture(true);Gate gate=new Gate(f.host)){
            f.publish();TaskRuntime before=(TaskRuntime)get(f.host,"runtime");Object pending=f.begin();Files.write(f.path,"{}".getBytes(StandardCharsets.UTF_8));
            gate.release();try{waitFile(pending);throw new AssertionError("变更WAL应拒绝归档");}catch(ExecutionException expected){checks++;}
            invoke(f.host,"serviceEpochArchive");
            check(get(f.host,"runtime")==before&&get(f.host,"configuredStartPending")==null,"坏WAL不建立新任务");
            check(history(f.path).isEmpty()&&"{}".equals(new String(Files.readAllBytes(f.path),StandardCharsets.UTF_8)),"坏WAL保留，不伪造归档成功");
        }
    }
    private static void revoked()throws Exception {
        try(Fixture f=new Fixture(true);Gate gate=new Gate(f.host)){
            f.publish();TaskRuntime before=(TaskRuntime)get(f.host,"runtime");Object pending=f.begin();set(f.host,"episode","other");
            invoke(f.host,"serviceEpochArchive");gate.release();waitFile(pending);invoke(f.host,"serviceEpochArchive");
            check(get(f.host,"runtime")==before&&get(f.host,"configuredStartPending")==null,"归档期间上下文变化撤销本次启动，后台完成不复活");
        }
    }
    private static void unclosed(boolean unknown)throws Exception {
        try(Fixture f=new Fixture(false)){
            if(unknown){f.port.unknown=true;f.runtime.transferFluid(f.configuration.fluidBindings.get(0),0,1000);for(int n=0;n<50&&f.runtime.phase()!=TaskRuntime.Phase.BLOCKED;n++){f.runtime.tick();}}
            f.publish();int moves=f.port.moves;TaskRuntime before=(TaskRuntime)get(f.host,"runtime");
            try{f.begin();}catch(IllegalArgumentException|IllegalStateException expected){checks++;}
            check(get(f.host,"runtime")==before&&get(f.host,"epochArchive")==null&&f.port.moves==moves,"未完成或UNKNOWN任务不得通过归档重开");
            if(unknown){check(f.saved().pendingFluid!=null&&f.saved().pendingFluidResult!=null,"UNKNOWN完整证据保持原WAL");}
        }
    }
    private static final class Fixture implements AutoCloseable {
        final Path instance,path;final TaskRuntimeHost host;final StationBindings bindings;final TaskConfiguration configuration;final Object ready;final Port port;final TaskRuntime runtime;
        Fixture(boolean complete)throws Exception {
            Path parent=Files.createDirectories(Paths.get("build/reports/fluid-repeat-host/files")).toRealPath();instance=Files.createTempDirectory(parent,"test-instance-").toRealPath();Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
            Files.createDirectories(instance.resolve("data/gtnhwalking"));path=instance.resolve("data/gtnhwalking/task-runtime.json");
            ExecutionPlan.Node node=new ExecutionPlan.Node(0,"dough-recipe","dough",2,2,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(WATER,1000L),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("dough-tree",Collections.singletonList(node),Collections.singletonList(0));
            Endpoint machine=Endpoint.inventory("world",0,1,4,2,1,0,1);
            bindings=StationBindings.empty(plan,"world","episode",PLAYER,0)
                    .putMachineConfiguration(GenericMachineSelection.fromCapturedNode(plan,0),machine,1,Collections.singletonList(0),MachineInputConfiguration.empty(plan,0),Collections.singleton(0))
                    .putFluidPort(0,Role.INPUT,WATER,new GenericFluidPort.Address("world",0,1,4,2,1)).backpackExecutionBindings();
            configuration=bindings.backpackConfiguration();host=new TaskRuntimeHost(instance);
            Class<?> type=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");Constructor<?> ctor=type.getDeclaredConstructor(Path.class,String.class);ctor.setAccessible(true);ready=ctor.newInstance(instance,"world");
            set(host,"ready",ready);set(host,"owner",Thread.currentThread());set(host,"episode","episode");set(host,"publishedEpisode","episode");set(host,"hostState","READY");Player player=new Player();set(host,"player",player);set(host,"world",player.worldObj);
            port=new Port(this);runtime=new TaskRuntime(port);set(host,"runtime",runtime);
            runtime.startLogistics(bindings.plan,configuration,"old-fluid-"+UUID.randomUUID().toString(),"episode",ExecutionPlan.Mode.ONE_RECIPE,bindings.backpackMachineInputs());scan(runtime);
            if(complete){runtime.transferFluid(configuration.fluidBindings.get(0),0,1000);settle(runtime);port.output=2;runtime.transfer(TaskSession.Kind.COLLECT,"dough",2,configuration.bindingsFor(0,Role.OUTPUT).get(0),bag(1));settle(runtime);runtime.finishBatch();settle(runtime);check(runtime.phase()==TaskRuntime.Phase.COMPLETED,"fixture通过真实流体与收货回执完成："+runtime.reason());}
            publish();
        }
        TaskRuntimeStore.Envelope saved()throws Exception{return (TaskRuntimeStore.Envelope)get(ready,"saved");}
        void publish()throws Exception {
            TaskRuntime current=(TaskRuntime)get(host,"runtime");Map<String,Object> state=data("hostState","READY","worldKey","world","episode","episode","playerUuid",PLAYER,"dimension",0,"configurationToken",null,"savedTaskPresent",saved()!=null,"runtime",current.status());
            state.put("taskRecovery",invoke(host,"recoverySummary",new Class<?>[]{Map.class,Map.class},current.recoverySummary(),state));set(host,"published",state);
        }
        Object begin()throws Exception {Map<String,Object> state=map(get(host,"published"));host.enqueueAutomaticTask(bindings,map(state.get("taskRecovery")));Object command=((AtomicReference<?>)get(host,"commands")).getAndSet(null);invoke(command,"execute");return get(host,"epochArchive");}
        @Override public void close(){host.close();}
    }
    private static final class Port implements TaskRuntime.Ports {
        final Fixture f;final List<Stack> bag=new ArrayList<Stack>();int output,input,moves,chest;boolean unknown;
        boolean failOldMachine;int oldMachineReads,newMachineReads;
        Port(Fixture f){this.f=f;for(int n=0;n<36;n++){bag.add(stack(n==0?"water-cell":n==2?"book":null,n==0||n==2?1:0));}}
        public TaskRuntime.Slot read(Endpoint e){if(e.location==Location.BLOCK){if(e.x==1){oldMachineReads++;if(failOldMachine){throw new IllegalStateException("原机器已不存在IInventory");}}if(e.x==7){newMachineReads++;}}int amount=e.x==3?chest:output;Stack value=e.location==Location.PLAYER?bag.get(e.slot):stack(amount>0?"dough":null,amount);return new TaskRuntime.Slot(e,value.item,value.count,value.slotLimit,value.stackLimit);}
        public boolean prepareWorkspace(List<Endpoint> endpoints,String episode){return true;}
        public TaskRuntime.FluidCarrierSelection inspectFilledFluidCarrierAmount(Endpoint endpoint,String identity,int maximum,String episode){Stack value=bag.get(endpoint.slot);return WATER.equals(identity)&&maximum>=1000&&value.count==1&&"water-cell".equals(value.item)?new TaskRuntime.FluidCarrierSelection(stack(value.item,1),1000):null;}
        public Future<Void> write(TaskRuntimeStore.Envelope envelope){try{Class<?> type=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WriteFile");Constructor<?> ctor=type.getDeclaredConstructor(f.ready.getClass(),TaskRuntimeStore.Envelope.class);ctor.setAccessible(true);invoke(ctor.newInstance(f.ready,envelope),"call");return CompletableFuture.completedFuture(null);}catch(Exception failure){throw new AssertionError(failure);}}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("只走库存物流转移");}
        public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration config,List<Stack> before,List<Integer> reserved,String episode,long sequence){moves++;if(intent.source.x==3){chest-=Math.toIntExact(intent.count);}else{output-=Math.toIntExact(intent.count);}int amount=intent.source.x==3?chest:output;bag.set(intent.target.slot,stack("dough",(int)intent.targetExpectedAfter));return new TransferReceipt(intent,episode,Math.max(sequence,intent.serverSequence+1),amount==0?null:"dough",amount,"dough",intent.targetExpectedAfter);}
        public GenericFluidTransfer.Request prepareFluid(String task,String snapshot,String action,String episode,long generation,long revision,long sequence,FluidBinding binding,GenericFluidTransfer.Direction direction,int slot,int mb,List<Integer> reserved){return GenericFluidTransfer.Request.fromData(data("schemaVersion",1,"kind","fluid-carrier-joint-request","taskId",task,"snapshotId",snapshot,"actionId",action,"episode",episode,"generation",generation,"bindingRevision",revision,"sequence",sequence,"node",0,"address",binding.address.toData(),"direction",direction.name(),"carrierSlot",slot,"fluidIdentity",WATER,"amountMb",mb,"backpackBefore",bagData(),"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(input)),"carrierAfter",stack("empty",1).toData()));}
        public GenericFluidTransfer.Result executeFluid(GenericFluidTransfer.Request request,GenericFluidTransfer.PendingScope scope)throws Exception {scope.requireDurablePending(request.toData());moves++;input+=unknown?500:request.amountMb;if(!unknown){bag.set(request.carrierSlot,stack("empty",1));}return GenericFluidTransfer.Result.fromData(data("kind","fluid-carrier-joint-result","schemaVersion",1,"request",request.toData(),"status",unknown?"UNKNOWN":"CONFIRMED","actualMb",unknown?500:request.amountMb,"reason",unknown?"partial":"","backpackAfter",bagData(),"tanksAfter",Collections.singletonList(tank(input))));}
        List<Object> bagData(){List<Object> result=new ArrayList<Object>();for(Stack value:bag){result.add(value.toData());}return result;}
    }
    private static final class Gate implements AutoCloseable {
        final CountDownLatch entered=new CountDownLatch(1),released=new CountDownLatch(1);final Future<?> file;
        Gate(TaskRuntimeHost host)throws Exception {ThreadPoolExecutor executor=(ThreadPoolExecutor)get(host,"files");file=executor.submit(()->{entered.countDown();try{if(!released.await(10,TimeUnit.SECONDS)){throw new AssertionError("文件门超时");}}catch(InterruptedException failure){Thread.currentThread().interrupt();throw new AssertionError(failure);}});if(!entered.await(2,TimeUnit.SECONDS)){throw new AssertionError("文件门未进入");}}
        void release()throws Exception {released.countDown();file.get(2,TimeUnit.SECONDS);}
        @Override public void close(){released.countDown();}
    }
    public static final class Player {public int dimension;public final Object worldObj=new Object();public UUID getUniqueID(){return UUID.fromString(PLAYER);}}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,PLAYER,"player-main",1,slot);}
    private static Stack stack(String item,int count){return new Stack(item,count,64,64);}
    private static Map<String,Object> tank(int amount){return data("registryName",amount==0?null:"water","nbt",amount==0?null:"null","identity",amount==0?null:WATER,"amountMb",amount,"capacityMb",4000);}
    private static void scan(TaskRuntime runtime){for(int n=0;n<100&&runtime.phase()==TaskRuntime.Phase.SCANNING;n++){runtime.tick();}check(runtime.phase()==TaskRuntime.Phase.READY,"fixture完整扫描READY："+runtime.reason());}
    private static void settle(TaskRuntime runtime){for(int n=0;n<200;n++){runtime.tick();if(runtime.phase()==TaskRuntime.Phase.READY||runtime.phase()==TaskRuntime.Phase.COMPLETED){return;}if(runtime.phase()==TaskRuntime.Phase.BLOCKED){throw new AssertionError(runtime.reason());}}throw new AssertionError("fixture动作未完成");}
    private static void waitFile(Object pending)throws Exception{check(pending!=null,"完成任务应先进入归档Future");((Future<?>)get(pending,"file")).get(2,TimeUnit.SECONDS);}
    private static List<Path> history(Path taskPath)throws Exception {List<Path> paths=new ArrayList<Path>();Path folder=taskPath.getParent().resolve("history");if(Files.exists(folder)){try(DirectoryStream<Path> entries=Files.newDirectoryStream(folder,"task-*.json")){for(Path entry:entries){paths.add(entry);}}}return paths;}
    private static Map<String,Object> data(Object... pairs){Map<String,Object> value=new LinkedHashMap<String,Object>();for(int n=0;n<pairs.length;n+=2){value.put((String)pairs[n],pairs[n+1]);}return value;}
    @SuppressWarnings("unchecked") private static Map<String,Object> map(Object value){return (Map<String,Object>)value;}
    private static Object invoke(Object target,String name)throws Exception{return invoke(target,name,new Class<?>[0]);}
    private static Object invoke(Object target,String name,Class<?>[] types,Object... args)throws Exception {Method method=target.getClass().getDeclaredMethod(name,types);method.setAccessible(true);try{return method.invoke(target,args);}catch(InvocationTargetException error){Throwable cause=error.getCause();if(cause instanceof Exception){throw (Exception)cause;}if(cause instanceof Error){throw (Error)cause;}throw error;}}
    private static Object get(Object target,String name)throws Exception {Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);}
    private static void set(Object target,String name,Object value)throws Exception {Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
