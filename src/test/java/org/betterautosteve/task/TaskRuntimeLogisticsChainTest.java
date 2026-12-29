package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 同一Runtime的两节点仓储交接；假库存端口只证明物流，不推演机器内部加工。 */
public final class TaskRuntimeLogisticsChainTest {
    private static int checks;
    private TaskRuntimeLogisticsChainTest() { }
    public static void main(String[] args)throws Exception {
        completeChainAndFinishBarrier();
        restoreBetweenSteps();
        restoreKnownFeed();
        unknownPendingAtSecondStep();
        knownShortageStopsAtSecondStep();
        sameMachineAcrossNodes();
        crossStepStoreGuards();
        configuredScope();
        stockAwareScope();
        stockGoalCannotBecomeInput();
        stockWorkbenchOnly();
        backpackMachineWorkbenchChain();
        System.out.println("TaskRuntimeLogisticsChainTest: "+checks+" checks passed");
    }

    private static void completeChainAndFinishBarrier()throws Exception {
        Fixture f=new Fixture(1);f.start();f.enable();f.until(FinishPoint.FIRST_FINISH_PENDING);
        check(f.port.moves.size()==2&&f.port.moves.get(0).kind==TaskSession.Kind.COLLECT&&f.port.moves.get(1).kind==TaskSession.Kind.DEPOSIT,
                "A先收已有mid2并存共享仓储，不因为actual2而额外取投");
        check(f.port.moves.get(0).step==0&&f.port.moves.get(1).step==0&&f.port.count(sharedMid())==3,"A目标2加原共享mid1成为B真实来源3");
        check(f.port.pending!=null&&!f.port.pending.isDone()&&f.runtime.phase()==TaskRuntime.Phase.WRITE_CONFIRMED,"A完成事实等待自己的持久文件确认");
        for(int i=0;i<30;i++){f.runtime.tick();}
        check(f.port.moves.size()==2&&f.port.count(input(1))==0,"A finish未落盘之前B零动作，不能先消费中间物");
        check(number(f.port.last.session,"stepIndex")==1&&f.port.last.pendingIntent==null,"已提交的跨step游标与未闭合搬运区分");
        TaskRuntimeStore.Envelope firstFinished=f.port.last;
        f.port.ack();f.runtime.tick();f.until(FinishPoint.SECOND_FEED_CONFIRMED);
        check(f.port.moves.size()==4&&f.port.moves.get(2).kind==TaskSession.Kind.TAKE&&f.port.moves.get(3).kind==TaskSession.Kind.FEED,"B只从已存共享仓储实际取投");
        Move take=f.port.moves.get(2),feed=f.port.moves.get(3);
        check(take.source.physicalSlotId().equals(f.port.moves.get(1).target.physicalSlotId())&&take.count==3&&feed.count==3,"A的DEPOSIT与B的SOURCE同一物理槽，B实际3不按树2裁剪");
        check(feed.sourceReserved==3&&f.port.count(bag(0))==3&&f.port.count(bag(4))==1,"跨节点私人mid3和任务书1不重归类或消费");
        check(f.plan.steps.get(0).node.target==2&&f.plan.steps.get(1).node.target==1&&f.plan.steps.get(1).node.inputsPerRun.get("mid")==2,
                "实际3不改变原树A目标2/B目标1/每份投入2");
        check(f.port.last.initialBackpack.get(0).count==3&&f.port.last.privateReserved.get(0)==3,"runtime5跨step保留整任务初始private基线");
        check(TaskRuntimeStore.Envelope.fromData(firstFinished.toData()).toData().equals(firstFinished.toData()),"A finish不可变前缀不被B新动作修改");
        f.port.put(input(1),null,0);f.port.ack();f.runtime.tick();
        int sourceReads=f.port.sourceReads;f.advance(65);
        check(f.port.moves.size()==4&&f.port.sourceReads==sourceReads&&f.runtime.reason().contains("等待产物"),"B已投后输入自然变空只等产物，不再巡回共享来源或重投");
        f.port.put(output(1),"final",1);f.until(FinishPoint.COMPLETED);
        check(f.port.moves.size()==6&&f.port.moves.get(4).kind==TaskSession.Kind.COLLECT&&f.port.moves.get(5).kind==TaskSession.Kind.DEPOSIT,"外部final1经真实双端收存完成两步");
        check(f.port.count(sharedRaw())==2&&f.port.count(sharedMid())==0&&f.port.count(sharedFinal())==1,"全链普通仓储数目与实际取放守恒");
        check(f.port.count(bag(0))==3&&f.port.count(bag(4))==1&&f.port.internalCalls==0&&f.port.legacyCalls==0,"完成后私人和原书不变，零内部机器状态/旧执行口");
        TaskRuntimeStore.Envelope finished=TaskRuntimeStore.Envelope.fromData(f.port.last.toData());
        check(finished.receipts.size()==6&&number(finished.toData(),"runtimeSchema")==5&&finished.furnaceFacts==null,"六条真实搬运同一runtime5，不造机器过程记录");
        Path file=Files.createTempDirectory("logistics-chain").resolve("task.json");TaskRuntimeStore.write(file,finished);
        check(TaskRuntimeStore.read(file).toData().equals(finished.toData()),"真实文件严格往返完整跨节点物理链");
    }

    private static void restoreBetweenSteps()throws Exception {
        Fixture f=new Fixture(1);f.start();f.enable();f.until(FinishPoint.FIRST_FINISH_PENDING);f.port.ack();
        Fixture resumed=f.copyInventory();resumed.runtime.restore(TaskRuntimeStore.Envelope.fromData(f.port.durable.toData()),"world","episode-restored-step",ExecutionPlan.Mode.ONE_RECIPE);resumed.scan();
        check(resumed.runtime.phase()==TaskRuntime.Phase.READY&&number(resumed.runtime.status(),"stepIndex")==1&&resumed.port.moves.isEmpty(),"跨step已知完成恢复先新扫，不自动执行B");
        resumed.enable();resumed.until(FinishPoint.SECOND_FEED_CONFIRMED);
        check(resumed.port.moves.size()==2&&resumed.port.moves.get(0).kind==TaskSession.Kind.TAKE&&resumed.port.moves.get(0).count==3,"A已完成恢复不再收A，也不把B额度重置为树2");
        check(resumed.port.count(bag(0))==3&&resumed.port.last.privateReserved.get(0)==3,"跨step恢复不会把任务取入的mid重新当私人");
        resumed.port.ack();resumed.runtime.tick();resumed.port.put(output(1),"final",1);resumed.until(FinishPoint.COMPLETED);
        check(resumed.port.count(input(1))==3&&resumed.port.count(sharedFinal())==1,"物流完成不要求机器input空，不追其内部余料");
    }

    private static void restoreKnownFeed()throws Exception {
        Fixture f=new Fixture(1);f.start();f.enable();f.until(FinishPoint.SECOND_FEED_CONFIRMED);f.port.ack();
        Fixture resumed=f.copyInventory();resumed.port.put(input(1),null,0);
        resumed.runtime.restore(TaskRuntimeStore.Envelope.fromData(f.port.durable.toData()),"world","episode-restored-feed",ExecutionPlan.Mode.ONE_RECIPE);resumed.scan();resumed.enable();resumed.advance(65);
        check(resumed.port.moves.isEmpty()&&resumed.runtime.phase()==TaskRuntime.Phase.READY&&resumed.runtime.reason().contains("等待产物"),"已知B FEED跨进程恢复只等外部库存，不重放TAKE/FEED");
        check(resumed.port.count(bag(0))==3&&resumed.port.count(sharedMid())==0,"已投恢复保持全链私人及来源真实余额");
        resumed.port.put(output(1),"final",1);resumed.until(FinishPoint.COMPLETED);
        check(resumed.port.moves.size()==2&&resumed.port.moves.get(0).kind==TaskSession.Kind.COLLECT&&resumed.port.count(sharedFinal())==1,"恢复只新增收货/存货，不造A或B旧回执");
    }

    private static void unknownPendingAtSecondStep()throws Exception {
        Fixture f=new Fixture(1);f.start();f.enable();f.until(FinishPoint.SECOND_TAKE_PENDING);f.port.ack();
        check(f.port.moves.size()==2&&f.port.count(sharedMid())==3&&f.port.last.pendingIntent!=null,"B TAKE pending已持久但尚未派发，仅A两次真实动作");
        Fixture resumed=f.copyInventory();resumed.runtime.restore(TaskRuntimeStore.Envelope.fromData(f.port.durable.toData()),"world","episode-unknown",ExecutionPlan.Mode.ONE_RECIPE);resumed.advance(35);
        check(resumed.runtime.phase()==TaskRuntime.Phase.BLOCKED&&resumed.port.moves.isEmpty()&&resumed.port.count(sharedMid())==3,"未知pending恢复不能因现场似未动就重发B TAKE");
        resumed.runtime.resume("world");resumed.advance(20);
        check(resumed.runtime.phase()==TaskRuntime.Phase.BLOCKED&&resumed.port.moves.isEmpty(),"显式恢复不能洗掉未知搬运pending");
    }

    private static void knownShortageStopsAtSecondStep()throws Exception {
        Fixture f=new Fixture(0);f.start();f.enable();f.until(FinishPoint.BLOCKED);
        check(f.port.moves.size()==2&&f.port.count(sharedMid())==2,"A完成后B实际需3缺1，不能先部分取树建议2");
        check(f.runtime.reason().contains("不足")&&((Number)((Map<?,?>)f.runtime.status().get("missingMaterials")).get("mid")).longValue()==1,"缺料明确按B actual3而非树2显示差1");
        int reads=f.port.sourceReads;f.advance(40);check(f.port.moves.size()==2&&f.port.sourceReads==reads,"可靠缺料后停止冗余来源巡回和新动作");
        Fixture outputFirst=new Fixture(0);outputFirst.port.put(output(1),"final",1);outputFirst.start();outputFirst.enable();outputFirst.until(FinishPoint.COMPLETED);
        check(outputFirst.port.moves.size()==4&&outputFirst.port.count(sharedMid())==2&&outputFirst.port.count(sharedFinal())==1,"B已有匹配final时来源不足仍先收货，不预先缺料阻断");
    }

    private static void sameMachineAcrossNodes()throws Exception {
        Fixture f=new Fixture(1,true);f.start();f.enable();f.until(FinishPoint.SECOND_FEED_CONFIRMED);
        check(f.port.moves.get(0).source.physicalInventoryId().equals(f.port.moves.get(3).target.physicalInventoryId()),"两个独立节点可绑定同一机器，不强制搭两台");
        check(f.port.count(input(0))==3&&f.port.count(output(0))==0,"同机A旧输出收走后B真实投3，实际配额按节点独立");
        f.port.ack();f.runtime.tick();f.port.put(output(0),"final",1);f.until(FinishPoint.COMPLETED);
        check(f.port.count(input(0))==3&&f.port.count(sharedFinal())==1&&f.port.count(bag(0))==3,"同机B外部匹配产物存储完成，不追input余料或消费私人");
    }

    private static void crossStepStoreGuards()throws Exception {
        Fixture f=new Fixture(1);f.start();f.enable();f.until(FinishPoint.SECOND_FEED_CONFIRMED);
        Map<String,Object> baseline=f.port.last.toData();
        Map<String,Object> sourceJump=new LinkedHashMap<String,Object>(baseline);
        List<Object> receipts=new ArrayList<Object>((List<?>)baseline.get("receipts"));
        Map<String,Object> take=new LinkedHashMap<String,Object>(map(receipts.get(2)));
        Map<String,Object> intent=new LinkedHashMap<String,Object>(map(take.get("intent")));intent.put("sourceBefore",4L);
        take.put("intent",intent);take.put("sourceAfter",1L);take.put("sourceItemAfter","mid");receipts.set(2,take);sourceJump.put("receipts",receipts);
        reject(()->TaskRuntimeStore.Envelope.fromData(sourceJump),"B来源before不能凭角色跨节点跳过A已存共享槽3的物理链");

        Map<String,Object> targetJump=new LinkedHashMap<String,Object>(baseline);
        receipts=new ArrayList<Object>((List<?>)baseline.get("receipts"));
        Map<String,Object> deposit=new LinkedHashMap<String,Object>(map(receipts.get(1)));
        intent=new LinkedHashMap<String,Object>(map(deposit.get("intent")));intent.put("targetBefore",2L);
        deposit.put("intent",intent);deposit.put("targetAfter",4L);receipts.set(1,deposit);targetJump.put("receipts",receipts);
        reject(()->TaskRuntimeStore.Envelope.fromData(targetJump),"A去向伪增1也不能让B真实SOURCE3在跨步重放中通过");

        Map<String,Object> changedActual=new LinkedHashMap<String,Object>(baseline);
        Map<String,Object> session=new LinkedHashMap<String,Object>(map(baseline.get("session")));
        List<Object> edits=new ArrayList<Object>((List<?>)session.get("machineInputs"));
        Map<String,Object> edit=new LinkedHashMap<String,Object>(map(edits.get(1)));
        List<Object> slots=new ArrayList<Object>((List<?>)edit.get("slots"));
        Map<String,Object> slot=new LinkedHashMap<String,Object>(map(slots.get(0)));slot.put("manualQuantity",2L);slots.set(0,slot);
        edit.put("slots",slots);edits.set(1,edit);session.put("machineInputs",edits);changedActual.put("session",session);
        reject(()->TaskRuntimeStore.Envelope.fromData(changedActual),"已记录B实际TAKE/FEED3不能篡改为树建议2恢复");

        Map<String,Object> privateLoss=new LinkedHashMap<String,Object>(baseline);
        List<Object> initial=new ArrayList<Object>((List<?>)baseline.get("initialBackpack"));
        Map<String,Object> first=new LinkedHashMap<String,Object>(map(initial.get(0)));first.put("count",2L);initial.set(0,first);
        List<Object> reserved=new ArrayList<Object>((List<?>)baseline.get("privateReserved"));reserved.set(0,2L);
        privateLoss.put("initialBackpack",initial);privateLoss.put("privateReserved",reserved);
        reject(()->TaskRuntimeStore.Envelope.fromData(privateLoss),"跨步私人初始3不能连同reserved降成2窃取货物额度");
    }

    private static void stockAwareScope()throws Exception {
        Fixture existing=new Fixture(3,false,Arrays.asList(0,1));
        stockStart(existing,existing.config);
        check(existing.runtime.canReplanAtBoundary()&&existing.runtime.archivedBoundaryEnvelope().restore("world").records().isEmpty(),"无动作批边界可严格归档原库存决定后重算，不捏造回执");
        check(((Number)existing.runtime.status().get("stepIndex")).intValue()==1,"现成mid3使原上游零生产，不先收旧上游输出");
        check(number(existing.runtime.status(),"targetBatches")==1&&number(existing.runtime.status(),"completedBatches")==0,"HUD份数只计缺口实际计划，不把现货跳过的上游虚算已执行份数");
        existing.enable();
        for(int i=0;i<100&&existing.port.moves.size()<2;i++){existing.port.ack();existing.runtime.tick();}
        check(existing.port.moves.size()==2&&existing.port.moves.get(0).kind==TaskSession.Kind.TAKE&&existing.port.moves.get(1).kind==TaskSession.Kind.FEED,"现货直接用于下游，只取投mid不做上游");
        check(existing.port.count(output(0))==2&&existing.port.count(sharedRaw())==2,"未需要的上游原料和输出都保持");
        existing.port.ack();existing.runtime.tick();existing.port.put(output(1),"final",1);existing.until(FinishPoint.COMPLETED);
        check(existing.port.count(sharedFinal())==1&&existing.port.last.restore("world").stockPlan()!=null,"新缺口生产完成，原stock决定同WAL往返");
        Path stockFile=Files.createTempDirectory("stock-logistics-chain").resolve("task.json");TaskRuntimeStore.write(stockFile,existing.port.last);
        check(TaskRuntimeStore.read(stockFile).toData().equals(existing.port.last.toData()),"现货Runtime10通过真实JSON文件严格写读，不依赖内存Integer和Long相同类型");
        Fixture safeRestore=existing.copyInventory();safeRestore.port.put(sharedFinal(),null,0);
        check(safeRestore.runtime.restoreBoundaryForReplan(existing.port.last,"world","safe-boundary",ExecutionPlan.Mode.ONE_RECIPE)
                &&safeRestore.runtime.canReplanAtBoundary()&&safeRestore.port.sourceReads==0,"安全持久边界先附着原账本，未扫描已变仓储便可归档并建立新轮");
        check(safeRestore.runtime.archivedBoundaryEnvelope().toData().equals(existing.port.last.toData()),"安全恢复归档原Envelope完全相同，不由新库存反推或重写历史");
        reject(()->safeRestore.runtime.resume("world"),"归档专用恢复器不能绕过归档直接继续旧额度");

        Fixture satisfied=new Fixture(0,false,Arrays.asList(0,1));satisfied.port.put(sharedFinal(),"final",1);stockStart(satisfied,satisfied.config);
        check(satisfied.runtime.phase()==TaskRuntime.Phase.COMPLETED&&satisfied.port.moves.isEmpty()&&satisfied.runtime.reason().contains("目标已满足"),"最终目标已有时零搬运零投料直接提示满足");
        check(((Number)satisfied.port.last.toData().get("runtimeSchema")).longValue()==11,"独立现货决定用runtime11，不假造回执");
        Map<String,Object> downgrade=new LinkedHashMap<String,Object>(satisfied.port.last.toData());downgrade.put("runtimeSchema",9L);
        reject(()->TaskRuntimeStore.Envelope.fromData(downgrade),"现货会话不能降成仅范围runtime9回放");
        Map<String,Object> missingDecision=new LinkedHashMap<String,Object>(satisfied.port.last.toData());Map<String,Object> malformed=new LinkedHashMap<String,Object>(map(missingDecision.get("session")));malformed.remove("stockPlan");missingDecision.put("session",malformed);
        reject(()->TaskRuntimeStore.Envelope.fromData(missingDecision),"runtime10缺独立现货决定必须拒绝");
        satisfied.runtime.recheckConfiguredTask("world");for(int i=0;i<80&&satisfied.runtime.phase()==TaskRuntime.Phase.SCANNING;i++){satisfied.runtime.tick();}
        check(satisfied.runtime.phase()==TaskRuntime.Phase.COMPLETED&&satisfied.runtime.reason().contains("目标已满足")&&satisfied.port.moves.isEmpty(),"已完成再次点击重新扫描仍提示满足且不重做");

        Fixture missing=new Fixture(0,false,Collections.singletonList(1));stockStart(missing,missing.config);missing.enable();missing.until(FinishPoint.BLOCKED);
        check(missing.port.moves.isEmpty()&&missing.runtime.reason().contains("不足"),"未配置生产者缺料仍停止，不借完整树补做");

        Fixture partial=new Fixture(0,false,Arrays.asList(0,1));
        List<Binding> bindings=new ArrayList<Binding>(partial.config.bindings);bindings.add(new Binding(1,Role.SOURCE,output(0)));
        TaskConfiguration connected=new TaskConfiguration("world",1,bindings);stockStart(partial,connected);partial.enable();
        for(int i=0;i<160&&partial.port.moves.size()<2;i++){partial.port.ack();partial.runtime.tick();}
        check(partial.port.moves.size()==2&&partial.port.moves.get(0).kind==TaskSession.Kind.TAKE&&partial.port.moves.get(0).count==2
                &&partial.port.moves.get(1).kind==TaskSession.Kind.FEED,"已有输出mid2保留，实际只启动补缺批次而不重复收现货");
        check(partial.port.count(output(0))==2,"已分配给下游的输出库存不能再算本轮新产出");
        partial.port.ack();partial.runtime.tick();partial.port.put(output(0),"mid",3);
        for(int i=0;i<250&&partial.port.moves.size()<6;i++){partial.port.ack();partial.runtime.tick();}
        check(partial.port.moves.size()>=4&&partial.port.moves.get(2).kind==TaskSession.Kind.COLLECT&&partial.port.moves.get(2).count==1,"仅收缺口1，原Node目标2和yield2仍不改");
        check(partial.plan.steps.get(0).node.target==2&&partial.plan.steps.get(0).node.outputPerRun==2,"现货规划不修改NEI原目标或产率");

        Fixture fed=new Fixture(3,false,Arrays.asList(0,1));stockStart(fed,fed.config);fed.enable();
        for(int i=0;i<150&&fed.port.moves.size()<2;i++){fed.port.ack();fed.runtime.tick();}fed.port.ack();fed.runtime.tick();
        check(!fed.runtime.canReplanAtBoundary(),"已有TAKE/FEED的当前批不得归档重投");
        Fixture unsafeRestore=fed.copyInventory();check(!unsafeRestore.runtime.restoreBoundaryForReplan(fed.port.last,"world","unsafe-boundary",ExecutionPlan.Mode.ONE_RECIPE)
                &&unsafeRestore.runtime.status().get("taskId")==null,"已投批持久任务拒绝安全重算入口且不占用新运行器");
        fed.runtime.pause();fed.port.put(sharedFinal(),"final",1);fed.port.put(input(1),null,0);fed.runtime.recheckConfiguredTask("world");fed.advance(60);
        check(fed.runtime.phase()==TaskRuntime.Phase.PAUSED&&fed.runtime.reason().contains("目标已满足")&&fed.runtime.reason().contains("收尾")&&fed.port.moves.size()==2,"已有投料后新终端现货满足时保留原批并停止新动作，不误报缺料或伪完成");
        reject(()->fed.runtime.enableAutomaticLogistics(),"目标满足待收尾时不能绕过状态重新派发");

        satisfied.port.put(sharedFinal(),null,0);satisfied.runtime.recheckConfiguredTask("world");
        for(int i=0;i<80&&satisfied.runtime.phase()==TaskRuntime.Phase.SCANNING;i++){satisfied.runtime.tick();}
        check(Boolean.TRUE.equals(satisfied.runtime.status().get("needsNewEpoch"))&&satisfied.port.moves.isEmpty(),"已完成目标被拿走后只请求归档新一轮，不重用旧账本");

        Fixture pending=new Fixture(3,false,Arrays.asList(0,1));stockStart(pending,pending.config);pending.enable();
        for(int i=0;i<100&&(pending.port.last==null||pending.port.last.pendingIntent==null);i++){pending.port.ack();pending.runtime.tick();}
        pending.port.ack();Fixture restored=pending.copyInventory();restored.runtime.restore(TaskRuntimeStore.Envelope.fromData(pending.port.durable.toData()),"world","stock-unknown",ExecutionPlan.Mode.ONE_RECIPE);
        restored.advance(30);reject(()->restored.runtime.recheckConfiguredTask("world"),"现货重核不得清除未知pending");
        check(restored.runtime.phase()==TaskRuntime.Phase.BLOCKED&&restored.port.moves.isEmpty(),"现货格式unknown pending恢复零重发");
        Fixture pendingBoundary=pending.copyInventory();check(!pendingBoundary.runtime.restoreBoundaryForReplan(pending.port.durable,"world","pending-boundary",ExecutionPlan.Mode.ONE_RECIPE)
                &&pendingBoundary.runtime.status().get("taskId")==null,"未知pending不可走归档专用恢复器洗白");
    }
    private static void stockStart(Fixture f,TaskConfiguration config){
        f.runtime.startStockAwareLogistics(f.plan,config,"stock-task","episode",ExecutionPlan.Mode.ONE_RECIPE,f.edits,Collections.<TaskRuntime.WorkbenchPermit>emptyList());
        for(int i=0;i<100&&(f.runtime.phase()==TaskRuntime.Phase.SCANNING||f.runtime.phase()==TaskRuntime.Phase.WRITE_CONFIRMED);i++){f.port.ack();f.runtime.tick();}
        if(f.runtime.phase()!=TaskRuntime.Phase.READY&&f.runtime.phase()!=TaskRuntime.Phase.COMPLETED){throw new AssertionError("stock scan failed: "+f.runtime.reason());}
    }
    private static void stockGoalCannotBecomeInput(){
        ExecutionPlan.Node node=new ExecutionPlan.Node(1,"same-identity","mid",2,1,Collections.singletonMap("mid",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("same-identity",Collections.singletonList(node),Collections.singletonList(1)).selectConfiguredNodes(Collections.singletonList(1));
        List<Binding> bindings=new ArrayList<Binding>();for(int slot=0;slot<3;slot++){bindings.add(new Binding(1,Role.SOURCE,shared(slot)));}
        bindings.add(new Binding(1,Role.DEPOSIT,sharedMid()));bindings.add(new Binding(1,Role.INPUT,input(1)));bindings.add(new Binding(1,Role.OUTPUT,output(1)));
        for(int slot=0;slot<36;slot++){bindings.add(new Binding(1,Role.BACKPACK,bag(slot)));}
        Fake port=new Fake(1);TaskRuntime runtime=new TaskRuntime(port);port.runtime=runtime;
        runtime.startStockAwareLogistics(plan,new TaskConfiguration("world",1,bindings),"same-item","episode",ExecutionPlan.Mode.ONE_RECIPE,
                Collections.singletonList(MachineInputConfiguration.empty(plan,1).assign(0,"mid").quantity(0,1)),Collections.<TaskRuntime.WorkbenchPermit>emptyList());
        for(int i=0;i<100&&(runtime.phase()==TaskRuntime.Phase.SCANNING||runtime.phase()==TaskRuntime.Phase.WRITE_CONFIRMED);i++){port.ack();runtime.tick();}
        runtime.enableAutomaticLogistics();for(int i=0;i<100&&runtime.phase()!=TaskRuntime.Phase.BLOCKED;i++){port.ack();runtime.tick();}
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.moves.isEmpty()&&port.count(sharedMid())==1,"本节点已有终端现货不能再作为同身份投入消费，缺料时零动作");
    }
    private static void backpackMachineWorkbenchChain(){
        ExecutionPlan.Node first = new ExecutionPlan.Node(0,"machine","mid",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        Map<String,Long> ingredients = new LinkedHashMap<String,Long>();
        ingredients.put("mid",1L); ingredients.put("plank-oak",1L);
        ExecutionPlan.Node second = new ExecutionPlan.Node(1,"bench","final",1,1,ingredients,
                Collections.emptyMap(),Collections.singletonList(0),true);
        ExecutionPlan plan = ExecutionPlan.compile("backpack-mixed",Arrays.asList(first,second),Collections.singletonList(1))
                .selectConfiguredNodes(Arrays.asList(0,1));
        List<Binding> bindings = new ArrayList<Binding>();
        bindings.add(new Binding(0,Role.INPUT,input(0)));
        bindings.add(new Binding(0,Role.OUTPUT,output(0)));
        bindings.add(new Binding(1,Role.INPUT,bench()));
        bindings.add(new Binding(1,Role.OUTPUT,bench()));
        for(int node=0;node<2;node++) {
            for(int slot=0;slot<36;slot++) { bindings.add(new Binding(node,Role.BACKPACK,bag(slot))); }
        }
        List<java.util.Set<String>> candidates = new ArrayList<java.util.Set<String>>(Collections.nCopies(9,Collections.emptySet()));
        candidates.set(1,Collections.singleton("plank-spruce"));
        TaskRuntime.WorkbenchPermit permit = new TaskRuntime.WorkbenchPermit(1,second.recipeKey,second.output,second.target,second.outputPerRun,
                ingredients,Arrays.asList("mid","plank-oak",null,null,null,null,null,null,null),bench(),candidates,Collections.emptySet());
        for (boolean existingIntermediate : new boolean[]{false,true}) {
            Fake port = new Fake(0); port.allowWorkbench=true;
            port.put(bag(0),existingIntermediate?"mid":null,existingIntermediate?1:0);
            port.put(bag(1),"plank-spruce",1);
            TaskRuntime runtime = new TaskRuntime(port); port.runtime=runtime;
            MachineInputConfiguration input = MachineInputConfiguration.empty(plan,0).assign(0,"raw");
            runtime.startStockAwareLogistics(plan,new TaskConfiguration("world",1,bindings).withBackpackOutput(),
                    "task-"+existingIntermediate,"episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.singletonList(input),Collections.singletonList(permit));
            for (int tick=0;tick<120&&runtime.phase()!=TaskRuntime.Phase.READY;tick++) { port.ack();runtime.tick(); }
            runtime.enableAutomaticLogistics(Collections.singletonList(permit));
            for (int tick=0;tick<120&&runtime.phase()!=TaskRuntime.Phase.COMPLETED;tick++) { port.ack();runtime.tick(); }
            check(runtime.phase()==TaskRuntime.Phase.COMPLETED&&port.crafts==1&&port.count(bag(0))==1&&"final".equals(port.read(bag(0)).item),
                    "机器与工作台只通过背包交接，材质候选按原工作台匹配："+runtime.status());
            check(port.moves.size()==(existingIntermediate?0:1)&&(!existingIntermediate||port.count(output(0))==2),
                    "有背包中间物时跳过整个机器步骤，无现货时收取机器产物");
        }
    }
    private static void stockWorkbenchOnly(){
        ExecutionPlan.Node node=new ExecutionPlan.Node(1,"bench-only","final",3,2,Collections.singletonMap("raw",2L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("bench-tree",Collections.singletonList(node),Collections.singletonList(1)).selectConfiguredNodes(Collections.singletonList(1));
        List<Binding> bindings=new ArrayList<Binding>();for(int slot=0;slot<3;slot++){bindings.add(new Binding(1,Role.SOURCE,shared(slot)));}
        bindings.add(new Binding(1,Role.INPUT,bench()));bindings.add(new Binding(1,Role.OUTPUT,bench()));bindings.add(new Binding(1,Role.DEPOSIT,sharedFinal()));
        for(int slot=0;slot<36;slot++){bindings.add(new Binding(1,Role.BACKPACK,bag(slot)));}
        Fake port=new Fake(0);port.allowWorkbench=true;port.put(sharedFinal(),"final",2);TaskRuntime runtime=new TaskRuntime(port);port.runtime=runtime;
        TaskRuntime.WorkbenchPermit permit=new TaskRuntime.WorkbenchPermit(1,node.recipeKey,node.output,node.target,node.outputPerRun,node.inputsPerRun,
                Arrays.asList("raw","raw",null,null,null,null,null,null,null),bench());
        runtime.startStockAwareLogistics(plan,new TaskConfiguration("world",1,bindings),"bench-task","episode",ExecutionPlan.Mode.ONE_RECIPE,
                Collections.<MachineInputConfiguration>emptyList(),Collections.singletonList(permit));
        for(int i=0;i<100&&(runtime.phase()==TaskRuntime.Phase.SCANNING||runtime.phase()==TaskRuntime.Phase.WRITE_CONFIRMED);i++){port.ack();runtime.tick();}
        runtime.enableAutomaticLogistics(Collections.singletonList(permit));for(int i=0;i<180&&runtime.phase()!=TaskRuntime.Phase.COMPLETED;i++){port.ack();runtime.tick();}
        check(runtime.phase()==TaskRuntime.Phase.COMPLETED&&port.crafts==1&&port.count(sharedFinal())==4,"纯工作台scope只补缺口1，原yield2整批真实入库，现货2保持");
        check(port.moves.size()==2&&port.moves.get(0).kind==TaskSession.Kind.TAKE&&port.moves.get(0).count==2&&port.moves.get(1).kind==TaskSession.Kind.DEPOSIT&&port.moves.get(1).count==2,"纯工作台仍原投入2/产率2，不裁剪产物或捏造既有库存动作");
        check(TaskRuntimeStore.Envelope.fromData(port.last.toData()).restore("world").stockPlan()!=null,"纯工作台现货决定与真实craft严格恢复");
    }

    private enum FinishPoint { FIRST_FINISH_PENDING, SECOND_TAKE_PENDING, SECOND_FEED_CONFIRMED, COMPLETED, BLOCKED }
    private static void configuredScope()throws Exception {
        Fixture middle=new Fixture(0,false,Collections.singletonList(0));middle.start();middle.enable();middle.until(FinishPoint.COMPLETED);
        check(middle.port.moves.size()==2&&middle.port.count(sharedMid())==2&&middle.port.count(sharedFinal())==0,"仅配中间产物node按原目标2收存，不执行最终node");
        check(middle.port.last.restore("world").plan.treeSteps.size()==2&&middle.port.last.restore("world").plan.steps.size()==1,"完成WAL保完整树和单节点范围");
        check(middle.port.count(bag(0))==3&&middle.port.count(bag(4))==1,"scope不消耗私人同名中间物和书");

        Fixture downstream=new Fixture(0,false,Collections.singletonList(1));downstream.start();downstream.enable();downstream.until(FinishPoint.BLOCKED);
        check(downstream.port.moves.isEmpty()&&downstream.port.count(output(0))==2,"未配置上游即使有产物也不得调度收取");
        check(((Number)((Map<?,?>)downstream.runtime.status().get("missingMaterials")).get("mid")).longValue()==3,"仅配置下游缺实际mid3时明确缺料");
        int reads=downstream.port.sourceReads;downstream.advance(40);
        check(downstream.port.moves.isEmpty()&&downstream.port.sourceReads==reads,"scope缺料停止新动作与重复来源巡回");

        Fixture both=new Fixture(1,false,Arrays.asList(1,0));both.start();both.enable();both.until(FinishPoint.SECOND_FEED_CONFIRMED);
        check(both.plan.steps.get(0).node.id==0&&both.plan.steps.get(1).node.id==1,"多配置输入次序不改变树步骤次序");
        check(both.port.moves.get(0).kind==TaskSession.Kind.COLLECT&&both.port.moves.get(0).count==2
                &&both.port.moves.get(2).kind==TaskSession.Kind.TAKE&&both.port.moves.get(2).count==3,"多node保原目标2和显式实际投入3");
        both.port.ack();both.runtime.tick();both.port.put(output(1),"final",1);both.until(FinishPoint.COMPLETED);
        check(both.port.count(sharedFinal())==1&&both.port.last.restore("world").plan.steps.size()==2,"多配置节点完成不改最终目标1");

        Fixture pending=new Fixture(3,false,Collections.singletonList(1));pending.start();pending.enable();
        for(int tick=0;tick<100&&(pending.port.last==null||pending.port.last.pendingIntent==null);tick++){pending.port.ack();pending.runtime.tick();}
        check(pending.port.last!=null&&pending.port.last.pendingIntent!=null&&pending.port.moves.isEmpty(),"scope先落pending尚未真实派发");
        pending.port.ack();Fixture recovered=pending.copyInventory();
        recovered.runtime.restore(TaskRuntimeStore.Envelope.fromData(pending.port.durable.toData()),"world","scoped-recovery",ExecutionPlan.Mode.ONE_RECIPE);
        recovered.advance(40);
        check(recovered.runtime.phase()==TaskRuntime.Phase.BLOCKED&&recovered.port.moves.isEmpty(),"scope未知pending恢复0重发");
        recovered.runtime.resume("world");recovered.advance(20);
        check(recovered.port.moves.isEmpty(),"scope显式继续不能洗掉未知pending");
    }
    private static final class Fixture {
        final ExecutionPlan plan;final TaskConfiguration config;final List<MachineInputConfiguration> edits;
        final Fake port;final TaskRuntime runtime;
        Fixture(int initialMid) {this(initialMid,false);}
        Fixture(int initialMid,boolean sharedMachine) {
            this(initialMid,sharedMachine,null);
        }
        Fixture(int initialMid,boolean sharedMachine,List<Integer> selected) {
            ExecutionPlan.Node a=new ExecutionPlan.Node(0,"machine-a","mid",2,2,Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
            ExecutionPlan.Node b=new ExecutionPlan.Node(1,"machine-b","final",1,1,Collections.singletonMap("mid",2L),Collections.<String,Long>emptyMap(),Collections.singletonList(0),true);
            ExecutionPlan tree=ExecutionPlan.compile("chain-snapshot",Arrays.asList(a,b),Collections.singletonList(1));
            plan=selected==null?tree:tree.selectConfiguredNodes(selected);
            List<Binding> bindings=new ArrayList<Binding>();
            for(int node=0;node<2;node++) {
                if(selected!=null&&!selected.contains(node)){continue;}
                for(int slot=0;slot<3;slot++){bindings.add(new Binding(node,Role.SOURCE,shared(slot)));}
                bindings.add(new Binding(node,Role.DEPOSIT,node==0?sharedMid():sharedFinal()));
                bindings.add(new Binding(node,Role.INPUT,input(sharedMachine?0:node)));bindings.add(new Binding(node,Role.OUTPUT,output(sharedMachine?0:node)));
                for(int slot=0;slot<36;slot++){bindings.add(new Binding(node,Role.BACKPACK,bag(slot)));}
            }
            config=new TaskConfiguration("world",1,bindings);
            edits=new ArrayList<MachineInputConfiguration>();
            for(ExecutionPlan.Step step:plan.steps){int node=step.node.id;edits.add(MachineInputConfiguration.empty(plan,node).assign(0,node==0?"raw":"mid").quantity(0,node==0?2:3));}
            port=new Fake(initialMid);runtime=new TaskRuntime(port);port.runtime=runtime;
        }
        void start(){runtime.startLogistics(plan,config,"chain-task","episode",ExecutionPlan.Mode.ONE_RECIPE,edits);scan();}
        void scan(){for(int tick=0;tick<40&&runtime.phase()==TaskRuntime.Phase.SCANNING;tick++){runtime.tick();}}
        void enable(){runtime.enableAutomaticLogistics();}
        void advance(int ticks){for(int tick=0;tick<ticks;tick++){port.ack();runtime.tick();}}
        Fixture copyInventory(){Fixture copy=new Fixture(0);copy.port.slots.clear();copy.port.slots.putAll(port.slots);return copy;}
        void until(FinishPoint point) {
            for(int ticks=0;ticks<500;ticks++) {
                if(at(point)){return;}
                if(runtime.phase()==TaskRuntime.Phase.BLOCKED){throw new AssertionError("unexpected blocked before "+point+": "+runtime.reason());}
                port.ack();runtime.tick();
            }
            throw new AssertionError("no progress to "+point+": "+runtime.phase()+" / "+runtime.reason());
        }
        private boolean at(FinishPoint point) {
            TaskRuntimeStore.Envelope last=port.last;
            switch(point) {
                case FIRST_FINISH_PENDING:return last!=null&&port.pending!=null&&!port.pending.isDone()&&number(last.session,"stepIndex")==1&&last.pendingIntent==null&&last.receipts.size()==2&&runtime.phase()==TaskRuntime.Phase.WRITE_CONFIRMED;
                case SECOND_TAKE_PENDING:return last!=null&&last.pendingIntent!=null&&last.pendingIntent.kind==TaskSession.Kind.TAKE&&number(last.session,"stepIndex")==1&&runtime.phase()==TaskRuntime.Phase.WRITE_PENDING;
                case SECOND_FEED_CONFIRMED:return last!=null&&last.pendingIntent==null&&last.receipts.size()==4&&last.receipts.get(3).intent.kind==TaskSession.Kind.FEED&&runtime.phase()==TaskRuntime.Phase.WRITE_CONFIRMED;
                case COMPLETED:return runtime.phase()==TaskRuntime.Phase.COMPLETED;
                case BLOCKED:return runtime.phase()==TaskRuntime.Phase.BLOCKED;
                default:throw new AssertionError();
            }
        }
    }
    private static final class Move {
        final TaskSession.Kind kind;final Endpoint source,target;final int step;final long count,sourceReserved;
        Move(TransferIntent intent,int step){kind=intent.kind;source=intent.source;target=intent.target;count=intent.count;sourceReserved=intent.sourceReserved;this.step=step;}
    }
    private static final class Fake implements TaskRuntime.Ports {
        final Map<String,TaskRuntime.Slot> slots=new LinkedHashMap<String,TaskRuntime.Slot>();final List<Move> moves=new ArrayList<Move>();
        TaskRuntime runtime;TaskRuntimeStore.Envelope last,durable;CompletableFuture<Void> pending;int sourceReads,internalCalls,legacyCalls,crafts;boolean allowWorkbench;
        Fake(int initialMid) {
            put(sharedRaw(),"raw",2);put(sharedMid(),initialMid==0?null:"mid",initialMid);put(sharedFinal(),null,0);
            for(int node=0;node<2;node++){put(input(node),null,0);put(output(node),node==0?"mid":null,node==0?2:0);}
            for(int slot=0;slot<36;slot++){put(bag(slot),slot==0?"mid":slot==4?"task-book":null,slot==0?3:slot==4?1:0);}
        }
        void put(Endpoint endpoint,String item,long count){slots.put(endpoint.physicalSlotId(),new TaskRuntime.Slot(endpoint,item,count,64,64));}
        int count(Endpoint endpoint){return slots.get(endpoint.physicalSlotId()).count;}
        void ack(){if(pending!=null&&!pending.isDone()){durable=last;pending.complete(null);}}
        @Override public TaskRuntime.Slot read(Endpoint endpoint) {
            if(endpoint.physicalInventoryId().equals(sharedRaw().physicalInventoryId())){sourceReads++;}
            TaskRuntime.Slot actual=slots.get(endpoint.physicalSlotId());return new TaskRuntime.Slot(endpoint,actual.item,actual.count,actual.slotLimit,actual.stackLimit);
        }
        @Override public Future<Void> write(TaskRuntimeStore.Envelope envelope){
            if(pending!=null&&!pending.isDone()){throw new AssertionError("concurrent writes");}
            last=TaskRuntimeStore.Envelope.fromData(envelope.toData());pending=new CompletableFuture<Void>();return pending;
        }
        @Override public TransferReceipt execute(TransferIntent intent,String episode,long sequence){legacyCalls++;throw new AssertionError("legacy executor");}
        // 此假端口明确允许只读存放候选；原真实执行断言与故障注入保持。
        public boolean depositAllowed(org.betterautosteve.task.TransferIntent candidate,org.betterautosteve.task.TaskConfiguration configuration,
                java.util.List<org.betterautosteve.task.WorkbenchTransaction.Stack> before,java.util.List<Integer> reserved,String episode){return true;}
        @Override public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration configuration,List<WorkbenchTransaction.Stack> before,
                List<Integer> reserved,String episode,long sequence) {
            if(durable==null||durable.pendingIntent==null||!durable.pendingIntent.toData().equals(intent.toData())){throw new AssertionError("own pending was not durably confirmed");}
            if(before.size()!=36||reserved.size()!=36){throw new AssertionError("partial bag");}
            for(int slot=0;slot<36;slot++) {
                TaskRuntime.Slot actual=slots.get(bag(slot).physicalSlotId());WorkbenchTransaction.Stack observed=before.get(slot);
                if(!observed.toData().equals(new WorkbenchTransaction.Stack(actual.item,actual.count,actual.stackLimit,actual.slotLimit).toData())){throw new AssertionError("stale full bag");}
                if(reserved.get(slot)!=(configuration.backpackOutput?0:slot==0?3:slot==4?1:0)){throw new AssertionError("private baseline changed across steps");}
            }
            TaskRuntime.Slot source=slots.get(intent.source.physicalSlotId()),target=slots.get(intent.target.physicalSlotId());
            if(!intent.item.equals(source.item)||source.count!=intent.sourceBefore||target.count!=intent.targetBefore
                    ||target.item!=null&&!intent.item.equals(target.item)){throw new AssertionError("stale transfer endpoints");}
            put(intent.source,intent.sourceExpectedAfter==0?null:intent.item,intent.sourceExpectedAfter);put(intent.target,intent.item,intent.targetExpectedAfter);
            moves.add(new Move(intent,((Number)runtime.status().get("stepIndex")).intValue()));
            return new TransferReceipt(intent,episode,sequence,intent.sourceExpectedAfter==0?null:intent.item,intent.sourceExpectedAfter,intent.item,intent.targetExpectedAfter);
        }
        @Override public FurnaceProcessFacts.Frame sampleFurnace(Endpoint station,long serverTick,long worldTick,long nanos){internalCalls++;throw new AssertionError("no machine state");}
        @Override public void validateWorkbench(Endpoint station){if(!allowWorkbench||!station.toData().equals(bench().toData())){internalCalls++;throw new AssertionError("no workbench processing");}}
        @Override public WorkbenchTransaction.Receipt craft(WorkbenchTransaction.Intent intent,String episode,long sequence){
            if(!allowWorkbench||durable==null||durable.pendingWorkbench==null||!durable.pendingWorkbench.actionId.equals(intent.actionId)){throw new AssertionError("craft without durable pending");}
            int[] used=new int[36];for(int source:intent.grid){if(source>=0){used[source]++;}}
            List<WorkbenchTransaction.Stack> after=new ArrayList<WorkbenchTransaction.Stack>();
            for(int slot=0;slot<36;slot++){WorkbenchTransaction.Stack value=intent.before.get(slot);int remaining=value.count-used[slot];after.add(new WorkbenchTransaction.Stack(remaining==0?null:value.item,remaining,64,64));}
            int destination=-1;for(int slot=0;slot<36;slot++){if(after.get(slot).count==0){destination=slot;break;}}
            if(destination<0){throw new AssertionError("no output capacity");}after.set(destination,new WorkbenchTransaction.Stack(intent.output,Math.toIntExact(intent.outputCount),64,64));
            for(int slot=0;slot<36;slot++){WorkbenchTransaction.Stack value=after.get(slot);put(bag(slot),value.item,value.count);}crafts++;
            return new WorkbenchTransaction.Receipt(intent,episode,sequence,after,Collections.nCopies(9,new WorkbenchTransaction.Stack(null,0,64,64)),
                    new WorkbenchTransaction.Stack(intent.output,Math.toIntExact(intent.outputCount),64,64),"net.minecraft.inventory.SlotCrafting");
        }
    }
    private static Endpoint shared(int slot){return Endpoint.block("world",0,0,4,0,"minecraft-chest",1,slot,-1);}
    private static Endpoint sharedRaw(){return shared(0);}
    private static Endpoint sharedMid(){return shared(1);}
    private static Endpoint sharedFinal(){return shared(2);}
    private static Endpoint input(int node){return Endpoint.block("world",0,node+1,4,0,"machine-inventory",1,0,1);}
    private static Endpoint output(int node){return Endpoint.block("world",0,node+1,4,0,"machine-inventory",1,2,0);}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot);}
    private static Endpoint bench(){return Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static void reject(Runnable operation,String reason){checks++;try{operation.run();}catch(IllegalArgumentException|IllegalStateException expected){return;}throw new AssertionError(reason);}
}
