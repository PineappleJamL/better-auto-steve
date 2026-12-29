package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskRuntimeStore;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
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

/** Host归档使用真实临时WAL与history文件；没有原生游戏、库存搬运或封存现场操作。 */
public final class StockEpochArchiveHostTest {
    private static int checks;
    private StockEpochArchiveHostTest(){ }
    public static void main(String[] args)throws Exception {
        archiveBeforeSwap();
        persistedSatisfiedGoalTakenAway();
        interruptedFirstScanCanStart();
        completedTaskCanStartAnotherTree(false);
        completedTaskCanStartAnotherTree(true);
        changedWalDoesNotSwap();
        escDuringArchiveRevokesStart();
        revokedAuthorityDoesNotSwap(false);
        revokedAuthorityDoesNotSwap(true);
        System.out.println("StockEpochArchiveHostTest: "+checks+" checks passed");
    }
    static StationBindings nextWorkbenchTask()throws Exception {
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"casing-recipe","machine-casing",1,1,
                Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("casing-tree",Collections.singletonList(node),Collections.singletonList(0));
        WorkbenchSelection selection=WorkbenchSelection.select(node,Arrays.asList("raw",null,null,null,null,null,null,null,null),
                Collections.singletonList(new WorkbenchSelection.Material("raw",Collections.singletonList("raw"),"raw")));
        return StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0)
                .putWorkbench(selection,TaskConfiguration.Endpoint.block("world",0,3,4,3,"minecraft-workbench",1,0,-1));
    }
    private static void completedTaskCanStartAnotherTree(boolean persisted)throws Exception {
        try(Fixture fixture=new Fixture(true);Gate gate=new Gate(fixture.host)){
            TaskRuntimeStore.Envelope previous=fixture.saved();
            if(persisted){set(fixture.host,"runtime",fixture.newRuntime());}
            else {fixture.runtime.pause();}
            fixture.publish();StationBindings next=nextWorkbenchTask().backpackExecutionBindings();
            check(!next.plan.sameTreeAndScope(fixture.bindings.plan),"本回归确实使用另一个产品和工作台路线");
            Map<String,Object> state=map(get(fixture.host,"published"));
            check(TaskControlClient.directReason(next,next.plan,state,true,"").isEmpty(),
                    "已完成旧任务不应禁用新树的开始按钮");
            fixture.host.enqueueAutomaticTask(next,map(state.get("taskRecovery")));
            Object command=((AtomicReference<?>)get(fixture.host,"commands")).getAndSet(null);invoke(command,"execute");
            Object pending=get(fixture.host,"epochArchive");check(pending!=null,"换树前必须先保留已完成任务的真实归档");
            gate.release();waitFile(pending);invoke(fixture.host,"serviceEpochArchive");
            TaskRuntime fresh=(TaskRuntime)get(fixture.host,"runtime");
            check(fresh.recoveryPlan().sameTreeAndScope(next.plan)&&fresh.phase()==TaskRuntime.Phase.SCANNING,
                    "旧完成任务归档后新运行器开始检查新树");
            List<Path> archived=history(fixture.taskPath);
            check(archived.size()==1&&"COMPLETED".equals(TaskRuntimeStore.read(archived.get(0)).session.get("state")),
                    "历史中保留完成事实");
            check(TaskRuntimeStore.read(fixture.taskPath).toData().equals(previous.toData())&&fixture.port.moves==0,
                    "新扫描未保存前旧WAL保持且没有搬运");
        }
        try(Fixture fixture=new Fixture()){
            StationBindings next=nextWorkbenchTask();
            fixture.runtime.pause();fixture.publish();
            Map<String,Object> state=map(get(fixture.host,"published"));
            check(TaskControlClient.directReason(next,next.plan,state,true,"").isEmpty(),"暂停旧任务的安全边界允许开始当前树");
            fixture.host.enqueueAutomaticTask(next,map(state.get("taskRecovery")));
            Object command=((AtomicReference<?>)get(fixture.host,"commands")).getAndSet(null);invoke(command,"execute");
            check(get(fixture.host,"epochArchive")!=null&&fixture.port.moves==0,"先保留安全边界才按当前树重算");
        }
    }
    private static void interruptedFirstScanCanStart()throws Exception {
        try(Fixture fixture=new Fixture();Gate gate=new Gate(fixture.host)){
            Object archive=fixture.begin();gate.release();waitFile(archive);invoke(fixture.host,"serviceEpochArchive");
            TaskRuntime fresh=(TaskRuntime)get(fixture.host,"runtime");
            fresh.pause();set(fixture.host,"configuredStartPending",null);fixture.publish();
            int originalHistory=history(fixture.taskPath).size();
            Map<String,Object> expected=map(((Map<?,?>)get(fixture.host,"published")).get("taskRecovery"));
            hostStart(fixture,expected);
            TaskRuntime restarted=(TaskRuntime)get(fixture.host,"runtime");
            check(restarted!=fresh,"中断还未持久的初扫也从当前配置重新建扫");
            check(get(fixture.host,"epochArchive")==null,"首次扫描中断后的开始不生成缺少库存决定的归档");
            // 新19协议授权后仍先等起始检查点落盘；READY才表示可实际调度，而非仅许可已设。
            for(int tick=0;tick<120&&!(Boolean.TRUE.equals(restarted.status().get("automaticLogistics"))&&restarted.phase()==TaskRuntime.Phase.READY)
                    &&restarted.phase()!=TaskRuntime.Phase.BLOCKED;tick++){
                restarted.tick();invoke(fixture.host,"serviceConfiguredStart");
            }
            check(restarted.phase()==TaskRuntime.Phase.READY&&Boolean.TRUE.equals(restarted.status().get("automaticLogistics")),
                    "首次扫描中断后同次开始可重新核对、保存并授权自动执行："+restarted.status());
            check(history(fixture.taskPath).size()==originalHistory&&fixture.port.moves==0,
                    "重新完成扫描保留先前归档，授权前没有物品动作");
        }
    }
    private static void hostStart(Fixture fixture,Map<String,Object> expected)throws Exception {
        fixture.host.enqueueAutomaticTask(fixture.bindings,expected);
        Object command=((AtomicReference<?>)get(fixture.host,"commands")).getAndSet(null);
        invoke(command,"execute");
    }
    private static void archiveBeforeSwap()throws Exception {
        try(Fixture fixture=new Fixture();Gate gate=new Gate(fixture.host)){
            TaskRuntime original=fixture.runtime;String oldTask=(String)original.status().get("taskId");
            TaskRuntimeStore.Envelope durable=fixture.saved();byte[] before=Files.readAllBytes(fixture.taskPath);
            check(durable!=null&&TaskRuntimeStore.read(fixture.taskPath).toData().equals(durable.toData()),"ready.saved对应真实task-runtime文件，不能只有内存确认");
            Object pending=fixture.begin();
            TaskRuntimeStore.Envelope archived=(TaskRuntimeStore.Envelope)get(pending,"envelope");
            set(pending,"created",System.nanoTime()-60000000000L);
            invoke(fixture.host,"serviceEpochArchive");
            check(get(fixture.host,"runtime")==original&&get(fixture.host,"configuredStartPending")==null,"归档Future未完成之前不换运行器、不授权新任务");
            check(Arrays.equals(before,Files.readAllBytes(fixture.taskPath))&&history(fixture.taskPath).isEmpty(),"等待文件线程期间不覆盖原WAL，也不伪造history成功");
            gate.release();waitFile(pending);invoke(fixture.host,"serviceEpochArchive");
            TaskRuntime fresh=(TaskRuntime)get(fixture.host,"runtime");
            check(fresh!=original&&fresh.phase()==TaskRuntime.Phase.SCANNING,"归档完成并读回后才切换fresh运行器，重新近距扫描");
            check(!oldTask.equals(fresh.status().get("taskId"))&&fresh.recoveryPlan().sameTreeAndScope(fixture.bindings.executionPlan()),"新taskId保持原树、原节点范围、原数量，不扩大执行授权");
            check(get(fixture.host,"configuredStartPending")!=null,"文件屏障后只保留本次开始许可，尚未执行物资动作");
            List<Path> records=history(fixture.taskPath);
            check(records.size()==1&&TaskRuntimeStore.read(records.get(0)).toData().equals(archived.toData()),"history真实文件完整保留原Envelope，可严格读回");
            check(original.archivedBoundaryEnvelope().toData().equals(archived.toData())&&oldTask.equals(original.status().get("taskId")),"归档未删原对象、任务身份或原记录");
            check(TaskRuntimeStore.read(fixture.taskPath).toData().equals(durable.toData())&&Arrays.equals(before,Files.readAllBytes(fixture.taskPath)),"新扫描尚未写入前原WAL字节与ready.saved保持，history不会替代原记录");
            check(fixture.port.moves==0,"归档与fresh启动不读取机器状态、不执行库存搬运");
        }
    }
    private static void persistedSatisfiedGoalTakenAway()throws Exception {
        try(Fixture fixture=new Fixture(true);Gate gate=new Gate(fixture.host)){
            TaskRuntimeStore.Envelope completed=fixture.saved();String oldTask=(String)fixture.runtime.status().get("taskId");
            check(fixture.runtime.phase()==TaskRuntime.Phase.COMPLETED&&completed.restore("world").stockPlan().targets.get(0)==0L,"原现货目标0决定已真实持久完成");
            fixture.port.finalStock=0;TaskRuntime restarted=fixture.newRuntime();set(fixture.host,"runtime",restarted);fixture.publish();
            Object pending=fixture.begin();
            check(get(fixture.host,"runtime")==restarted&&!Boolean.TRUE.equals(restarted.status().get("automaticLogistics")),"重启持久已完成0目标也先保原任务，不带旧决定自动执行");
            gate.release();waitFile(pending);invoke(fixture.host,"serviceEpochArchive");
            TaskRuntime fresh=(TaskRuntime)get(fixture.host,"runtime");
            check(fresh!=restarted&&!oldTask.equals(fresh.status().get("taskId")),"持久0目标现货被取走后，归档屏障允许同范围新task重新决策");
            for(int tick=0;tick<120&&fresh.phase()!=TaskRuntime.Phase.WRITE_CONFIRMED&&fresh.phase()!=TaskRuntime.Phase.BLOCKED;tick++){fresh.tick();invoke(fixture.host,"serviceConfiguredStart");}
            check(fresh.phase()==TaskRuntime.Phase.WRITE_CONFIRMED&&!Boolean.TRUE.equals(fresh.status().get("automaticLogistics")),"fresh现货决定先到WRITE_CONFIRMED，不提前执行动作");
            TaskRuntimeStore.Envelope durable=fixture.saved();TaskRuntimeStore.Envelope onDisk=TaskRuntimeStore.read(fixture.taskPath);
            check(onDisk.toData().equals(durable.toData())&&fresh.status().get("taskId").equals(durable.session.get("taskId")),"真实Host.WriteFile写回fresh决定并更新ready.saved");
            check(durable.restore("world").stockPlan().targets.get(0)==1L&&completed.restore("world").stockPlan().targets.get(0)==0L,"重新核对后只补现缺1，不复用持久0目标，不改旧决定");
            invoke(fixture.host,"serviceConfiguredStart");check(get(fixture.host,"configuredStartPending")!=null,"fresh决定确认屏障前保本次开始许可");
            for(int tick=0;tick<120&&fresh.phase()!=TaskRuntime.Phase.READY&&fresh.phase()!=TaskRuntime.Phase.BLOCKED;tick++){fresh.tick();invoke(fixture.host,"serviceConfiguredStart");}
            check(fresh.phase()==TaskRuntime.Phase.READY&&Boolean.TRUE.equals(fresh.status().get("automaticLogistics")),"fresh文件确认后同一次点击继续授权，既不丢许可也不自动重发："+fresh.status()+"；pending="+get(fixture.host,"configuredStartPending")+"；error="+get(fixture.host,"commandError"));
            List<Path> records=history(fixture.taskPath);check(records.size()==1&&TaskRuntimeStore.read(records.get(0)).toData().equals(completed.toData()),"原已完成0目标Envelope历史原样读回，不被新决定覆盖");
            check(fixture.port.moves==0,"直到新文件确认与授权完成均无物品副作用");
        }
    }
    private static void changedWalDoesNotSwap()throws Exception {
        try(Fixture fixture=new Fixture();Gate gate=new Gate(fixture.host)){
            TaskRuntime original=fixture.runtime;Object pending=fixture.begin();
            byte[] changed="{}".getBytes(StandardCharsets.UTF_8);Files.write(fixture.taskPath,changed);
            gate.release();
            try{waitFile(pending);throw new AssertionError("坏原WAL不能通过归档核验");}catch(ExecutionException expected){checks++;}
            invoke(fixture.host,"serviceEpochArchive");
            check(get(fixture.host,"runtime")==original&&get(fixture.host,"configuredStartPending")==null,"坏原文件归档失败不换运行器、不新建任务");
            check(history(fixture.taskPath).isEmpty()&&Arrays.equals(changed,Files.readAllBytes(fixture.taskPath)),"坏原WAL保留，不清理、不覆盖、不造历史成功");
            check(String.valueOf(get(fixture.host,"commandError")).contains("新轮次未开始"),"文件拒绝给真实失败状态");
        }
    }
    private static void escDuringArchiveRevokesStart()throws Exception {
        try(Fixture fixture=new Fixture();Gate gate=new Gate(fixture.host)){
            Object archive=fixture.begin();
            check(fixture.host.enqueuePause()!=null&&get(fixture.host,"epochArchive")==null,"归档期间Esc可撤销本次开始许可");
            Object command=((AtomicReference<?>)get(fixture.host,"commands")).getAndSet(null);invoke(command,"execute");
            gate.release();waitFile(archive);invoke(fixture.host,"serviceEpochArchive");
            check(get(fixture.host,"runtime")==fixture.runtime&&get(fixture.host,"configuredStartPending")==null,"后台归档完成也不能重获启动许可");
            check(fixture.runtime.phase()==TaskRuntime.Phase.PAUSED&&fixture.port.moves==0,"Esc确认后旧任务暂停，未产生动作");
        }
    }
    private static void revokedAuthorityDoesNotSwap(boolean episodeChanged)throws Exception {
        try(Fixture fixture=new Fixture();Gate gate=new Gate(fixture.host)){
            TaskRuntime original=fixture.runtime;Object pending=fixture.begin();
            TaskRuntimeStore.Envelope archived=(TaskRuntimeStore.Envelope)get(pending,"envelope");
            if(episodeChanged){set(fixture.host,"episode","other-episode");}
            else{
                String token=fixture.host.beginConfiguration();check(token!=null,"真实配置入口取得接管租约");
                check(get(fixture.host,"epochArchive")==null,"beginConfiguration立即撤销待归档许可，不依赖后续serverTick处理");
                check(fixture.host.endConfiguration(token),"真实结束配置租约");invoke(fixture.host,"serviceConfiguration");
                check(get(fixture.host,"configurationLease")==null,"配置正常结束，原归档许可仍不得复活");
            }
            invoke(fixture.host,"serviceEpochArchive");
            check(get(fixture.host,"runtime")==original&&get(fixture.host,"epochArchive")==null,"配置或epoch接管立即撤销待归档启动许可");
            gate.release();waitFile(pending);invoke(fixture.host,"serviceEpochArchive");
            check(get(fixture.host,"runtime")==original&&get(fixture.host,"configuredStartPending")==null,"后台文件完成后也不能复活已撤销的新轮次许可");
            List<Path> records=history(fixture.taskPath);
            check(records.size()==1&&TaskRuntimeStore.read(records.get(0)).toData().equals(archived.toData()),"撤销启动不删除已归档原任务，后台只有纯文件副作用");
            check(fixture.port.moves==0,"接管期间无物品动作");
        }
    }
    private static final class Fixture implements AutoCloseable {
        final Path instance,taskPath;final TaskRuntimeHost host;final StationBindings bindings;final TaskConfiguration configuration;final Port port;final TaskRuntime runtime;final Object ready;
        Fixture()throws Exception {this(false);}
        Fixture(boolean satisfied)throws Exception {
            Path parent=Files.createDirectories(Paths.get("build/reports/stock-epoch-archive-host/files")).toRealPath();
            instance=Files.createTempDirectory(parent,"test-instance-").toRealPath();Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
            Files.createDirectories(instance.resolve("data/gtnhwalking"));taskPath=instance.resolve("data/gtnhwalking/task-runtime.json");
            bindings=StationLogisticsEntryTest.bindings(1,true).executionBindings();configuration=bindings.logisticsConfiguration();
            host=new TaskRuntimeHost(instance);port=new Port(this);port.finalStock=satisfied?1:0;
            runtime=newRuntime();
            set(host,"runtime",runtime);set(host,"owner",Thread.currentThread());set(host,"episode","episode");set(host,"publishedEpisode","episode");set(host,"hostState","READY");
            Player player=new Player();set(host,"player",player);set(host,"world",player.worldObj);
            Class<?> type=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");Constructor<?> constructor=type.getDeclaredConstructor(Path.class,String.class);constructor.setAccessible(true);
            ready=constructor.newInstance(instance,"world");set(host,"ready",ready);
            runtime.startStockAwareLogistics(bindings.plan,configuration,"original-task-"+UUID.randomUUID().toString(),"episode",ExecutionPlan.Mode.ONE_RECIPE,bindings.logisticsInputs(),Collections.<TaskRuntime.WorkbenchPermit>emptyList());
            for(int tick=0;tick<120&&runtime.phase()!=TaskRuntime.Phase.READY&&runtime.phase()!=TaskRuntime.Phase.COMPLETED&&runtime.phase()!=TaskRuntime.Phase.BLOCKED;tick++){runtime.tick();}
            check((satisfied?runtime.phase()==TaskRuntime.Phase.COMPLETED:runtime.phase()==TaskRuntime.Phase.READY)&&runtime.canReplanAtBoundary(),"fixture到达已持久无动作批边界，不伪造session或回执："+runtime.status());
            publish();
        }
        TaskRuntime newRuntime(){return new TaskRuntime((TaskRuntime.Ports)Proxy.newProxyInstance(TaskRuntime.Ports.class.getClassLoader(),new Class<?>[]{TaskRuntime.Ports.class},(proxy,method,values)->{try{return port.invoke(method.getName(),values);}catch(Exception failure){throw new AssertionError("fixture port "+method.getName(),failure);}}));}
        void publish()throws Exception {
            TaskRuntime current=(TaskRuntime)get(host,"runtime");
            Map<String,Object> state=new LinkedHashMap<String,Object>();state.put("hostState","READY");state.put("worldKey","world");state.put("episode","episode");state.put("playerUuid",bindings.playerUuid);state.put("dimension",0);state.put("configurationToken",null);state.put("savedTaskPresent",saved()!=null);state.put("runtime",current.status());
            Object recovery=invoke(host,"recoverySummary",new Class<?>[]{Map.class,Map.class},current.recoverySummary(),state);state.put("taskRecovery",recovery);set(host,"published",state);
        }
        Object begin()throws Exception {
            Map<String,Object> expected=map(((Map<?,?>)get(host,"published")).get("taskRecovery"));
            check(host.enqueueAutomaticTask(bindings,expected)!=null,"真实同树开始入口接受原任务安全边界");
            Object command=((AtomicReference<?>)get(host,"commands")).getAndSet(null);invoke(command,"execute");
            Object pending=get(host,"epochArchive");check(pending!=null,"原任务先进入独立归档Future，不直接start覆盖");return pending;
        }
        TaskRuntimeStore.Envelope saved()throws Exception{return (TaskRuntimeStore.Envelope)get(ready,"saved");}
        @Override public void close(){host.close();}
    }
    private static final class Port {
        final Fixture fixture;int moves,finalStock;
        Port(Fixture fixture){this.fixture=fixture;}
        Object invoke(String name,Object[] args)throws Exception {
            switch(name){
                case "read":{
                    TaskConfiguration.Endpoint endpoint=(TaskConfiguration.Endpoint)args[0];String item=null;int count=0;
                    if(endpoint.location==TaskConfiguration.Location.PLAYER&&endpoint.slot==0){item="private-book";count=1;}
                    for(TaskConfiguration.Endpoint source:fixture.configuration.bindingsFor(0,TaskConfiguration.Role.SOURCE)){
                        if(source.physicalSlotId().equals(endpoint.physicalSlotId())){item="raw";count=1;break;}
                    }
                    for(TaskConfiguration.Endpoint deposit:fixture.configuration.bindingsFor(0,TaskConfiguration.Role.DEPOSIT)){
                        if(deposit.physicalSlotId().equals(endpoint.physicalSlotId())&&finalStock>0){item="cooked";count=finalStock;break;}
                    }
                    return new TaskRuntime.Slot(endpoint,item,count,64,64);
                }
                case "prepareWorkspace":return true;
                case "validateWorkspace":case "cancelMovement":return null;
                case "write":{
                    TaskRuntimeStore.Envelope envelope=(TaskRuntimeStore.Envelope)args[0];
                    Class<?> writer=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WriteFile");Constructor<?> constructor=writer.getDeclaredConstructor(fixture.ready.getClass(),TaskRuntimeStore.Envelope.class);constructor.setAccessible(true);
                    StockEpochArchiveHostTest.invoke(constructor.newInstance(fixture.ready,envelope),"call");
                    TaskRuntimeStore.Envelope actual=TaskRuntimeStore.read(fixture.taskPath);if(!actual.toData().equals(envelope.toData())||fixture.saved()!=envelope){throw new AssertionError("真实Host.WriteFile只在写成功后发布同Envelope");}
                    return CompletableFuture.completedFuture(null);
                }
                case "executeLogistics":case "execute":case "feedFurnace":case "craft":moves++;throw new AssertionError("本回归不授权物品动作");
                case "sampleFurnace":throw new AssertionError("禁止读取机器进度、燃料或能源状态");
                default:throw new UnsupportedOperationException(name);
            }
        }
    }
    private static final class Gate implements AutoCloseable {
        final CountDownLatch entered=new CountDownLatch(1),released=new CountDownLatch(1);final Future<?> file;
        Gate(TaskRuntimeHost host)throws Exception {
            ThreadPoolExecutor executor=(ThreadPoolExecutor)get(host,"files");
            file=executor.submit(()->{entered.countDown();try{if(!released.await(5,TimeUnit.SECONDS)){throw new AssertionError("文件测试门超时");}}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new AssertionError(interrupted);}});
            if(!entered.await(2,TimeUnit.SECONDS)){throw new AssertionError("文件测试门未启动");}
        }
        void release()throws Exception{released.countDown();file.get(2,TimeUnit.SECONDS);}
        @Override public void close(){released.countDown();}
    }
    public static final class Player {public int dimension;public final Object worldObj=new Object();public UUID getUniqueID(){return UUID.fromString("00000000-0000-0000-0000-000000000001");}}
    private static void waitFile(Object pending)throws Exception{((Future<?>)get(pending,"file")).get(2,TimeUnit.SECONDS);}
    private static List<Path> history(Path taskPath)throws Exception{
        List<Path> result=new ArrayList<Path>();Path folder=taskPath.getParent().resolve("history");if(!Files.exists(folder)){return result;}
        try(DirectoryStream<Path> files=Files.newDirectoryStream(folder,"task-*.json")){for(Path file:files){result.add(file);}}return result;
    }
    @SuppressWarnings("unchecked") private static Map<String,Object> map(Object value){return (Map<String,Object>)value;}
    private static Object invoke(Object target,String name)throws Exception{return invoke(target,name,new Class<?>[0]);}
    private static Object invoke(Object target,String name,Class<?>[] types,Object...args)throws Exception{
        Method method=target.getClass().getDeclaredMethod(name,types);method.setAccessible(true);
        try{return method.invoke(target,args);}catch(InvocationTargetException failure){Throwable cause=failure.getCause();if(cause instanceof Exception){throw (Exception)cause;}if(cause instanceof Error){throw (Error)cause;}throw failure;}
    }
    private static Object get(Object target,String name)throws Exception{Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);}
    private static void set(Object target,String name,Object value)throws Exception{Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
