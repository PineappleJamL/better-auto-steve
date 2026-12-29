package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskRuntimeStore;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

public final class TaskRecoveryHostTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    public static void main(String[] args)throws Exception {
        TaskRuntimeHost.class.getMethod("enqueueTaskRecovery",Map.class);
        TaskRuntimeHost.class.getMethod("enqueueConfiguredContinuation",StationBindings.class,Map.class);
        Path instance=Files.createTempDirectory(java.nio.file.Paths.get("build"),"recovery-host-").resolve("test-instance-recovery");
        Files.createDirectories(instance);Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
        try(Fixture f=new Fixture(instance)){
            check(f.summary().isEmpty(),"没有任务时不从配置候选伪造恢复摘要");
            reject(()->recover(f.host,Collections.<String,Object>emptyMap()),"无任务摘要不创建新任务");
            f.active();Map<String,Object> expected=f.summary();
            check("ACTIVE".equals(expected.get("source"))&&"task".equals(expected.get("taskId")),"内存任务摘要来自原Runtime");
            check(recover(f.host,expected)!=null,"暂停任务可显式提交重新核对");
            check(f.runtime.phase()==TaskRuntime.Phase.PAUSED&&f.port.reads>0,"入队不在客户端读取库存或恢复任务");
            check(recover(f.host,expected)==null,"重复恢复共享单命令队列");
            executeQueued(f.host);
            check(f.runtime.phase()==TaskRuntime.Phase.SCANNING&&!Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench")),"恢复只新扫，不继承加工权限");
            f.publish();reject(()->continuation(f.host,f.saved,f.summary()),"完整扫描前不能继续自动执行");
            f.scan();f.publish();Map<String,Object> ready=f.summary();
            check(continuation(f.host,f.saved,ready)!=null,"完整扫描后显式继续接受匹配候选");
            check(!Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench")),"继续排队不提前授权");
            executeQueued(f.host);
            check(Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench")),"服务端一致性复验后才重新授权");
            check("task".equals(f.runtime.status().get("taskId")),"继续不创建新任务");
            continuation(f.host,f.saved,ready);reject(()->executeQueued(f.host),"旧READY菜单不能对已经运行的自动链重复授权");
        }
        try(Fixture f=new Fixture(instance)){
            f.persisted();Map<String,Object> expected=f.summary();
            check("PERSISTED".equals(expected.get("source"))&&"task".equals(expected.get("taskId")),"跨进程摘要取持久任务而非站点候选");
            check(((Number)expected.get("generation")).longValue()==1,"持久摘要保留原文件代次，不取空Runtime");
            check(recover(f.host,expected)!=null,"持久任务可显式提交恢复");executeQueued(f.host);
            check("task".equals(f.runtime.status().get("taskId"))&&f.runtime.phase()==TaskRuntime.Phase.SCANNING,"恢复原任务并从新扫描开始");
            check(!Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench")),"持久恢复不自动加工");
            f.scan();f.publish();reject(()->recover(f.host,expected),"PERSISTED旧菜单不能作用于新ACTIVE来源");
        }
        try(Fixture f=new Fixture(instance)){
            TaskSession session=new TaskSession(f.saved.plan,"task","world");session.start();
            session.approvePrecheck(session.generation(),"task","snapshot","world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR);
            session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
            TaskSession.Pending pending=session.begin(TaskSession.Kind.TAKE,"input",1,0);
            TaskConfiguration.Endpoint source=f.configuration.bindingsFor(7,TaskConfiguration.Role.SOURCE).get(0);
            TaskConfiguration.Endpoint target=f.configuration.bindingsFor(7,TaskConfiguration.Role.BACKPACK).get(0);
            TransferIntent intent=new TransferIntent("task","snapshot",session.generation(),pending.actionId,f.configuration.bindingRevision,"episode",1,
                    TaskSession.Kind.TAKE,"input",1,source,target,45,0,64,64,0,0);
            TaskRuntimeStore.Envelope original=new TaskRuntimeStore.Envelope(session.checkpoint(),f.configuration,intent,Collections.<TransferReceipt>emptyList());
            Map<String,Object> before=original.toData();set(get(f.host,"ready"),"saved",original);f.publish();
            check(!"NEEDS_CONFIRMATION".equals(f.summary().get("sessionState")),"原始保存状态不能替代独立pending证明");
            check(Boolean.TRUE.equals(f.host.snapshot().get("unconfirmedTaskAction")),"READY存档的独立pending在开始前发布阻断");
            check(TaskControlClient.directReason(f.saved,f.saved.plan,f.host.snapshot(),true,"").contains("未知搬运"),"当前树在点击前显示未知动作原因");
            check(before.equals(original.toData())&&f.runtime.status().get("taskId")==null&&f.port.reads==0&&queue(f.host).get()==null,
                    "发布阻断不恢复任务、不读库存、不改WAL或排队");
            f.runtime.restore(original,"world","episode",ExecutionPlan.Mode.ONE_RECIPE);f.publish();
            check(Boolean.TRUE.equals(f.host.snapshot().get("unconfirmedTaskAction"))&&f.runtime.phase()==TaskRuntime.Phase.BLOCKED,
                    "附着旧任务后仍发布原pending阻断");
            check(TaskControlClient.directReason(f.saved,f.saved.plan,f.host.snapshot(),true,"").contains("未知搬运"),"活动但阻断的旧任务不能误显开始可用");
        }
        try(Fixture f=new Fixture(instance)){
            f.active();Map<String,Object> expected=f.summary();
            check(f.host.enqueueTaskRecovery(f.saved,expected)!=null,"树内恢复核对完整原树与scope");executeQueued(f.host);f.scan();f.publish();
            Map<String,Object> previous=f.summary();Map<String,Object> moved=new LinkedHashMap<String,Object>(previous);
            moved.put("confirmedRuns",99L);moved.put("phase","APPROACHING");Map<String,Object> progressed=new LinkedHashMap<String,Object>(f.host.snapshot());progressed.put("taskRecovery",moved);set(f.host,"published",Collections.unmodifiableMap(progressed));
            check(f.host.enqueueConfiguredPause(f.saved,previous)!=null,"同任务正常进度推进不使暂停失效");executeQueued(f.host);
            check(f.runtime.phase()==TaskRuntime.Phase.PAUSED,"固定身份暂停在服务端生效");
        }
        try(Fixture f=new Fixture(instance)){
            f.persisted();Map<String,Object> expected=f.summary();
            ExecutionPlan.Node original=f.saved.plan.steps.get(0).node;
            ExecutionPlan wrong=ExecutionPlan.compile("other",Collections.singletonList(new ExecutionPlan.Node(original.id,original.recipeKey,
                    original.output,original.target+1,original.outputPerRun,original.inputsPerRun,original.returnsPerRun,original.dependencies,true)),f.saved.plan.roots);
            java.util.List<String> grid=f.saved.workbenchChoices().get(0).grid;
            WorkbenchSelection changed=WorkbenchSelection.select(wrong.steps.get(0).node,grid,Collections.singletonList(new WorkbenchSelection.Material("input",Collections.singletonList("input"),"input")));
            // 使用原binding端点和修订构造另一目标的合法配置，摘要不能替代完整树核验。
            StationBindings other=StationBindings.empty(wrong,"world","episode",PLAYER,0);
            for(TaskConfiguration.Binding binding:f.saved.bindings){other=other.replaceSlots(binding.stepNodeId,binding.role,
                    new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,binding.endpoint.x,binding.endpoint.y,binding.endpoint.z,5),Collections.singletonList(binding.endpoint.slot));}
            other=other.putWorkbench(changed,f.saved.workbenches.get(original.id));
            check(f.host.enqueueTaskRecovery(other,expected)!=null,"错树只排队不读取库存");
            reject(()->executeQueued(f.host),"树内持久恢复拒绝同摘要下不同原目标");
            check(f.runtime.status().get("taskId")==null&&f.port.reads==0,"错树恢复零新任务零读库存");
        }
        try(Fixture f=new Fixture(instance)){
            f.active();Map<String,Object> expected=f.summary();
            StationBindings incomplete=StationBindings.empty(f.saved.plan,"world","episode",PLAYER,0)
                    .replaceSlots(7,TaskConfiguration.Role.DEPOSIT,new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,0,4,0,5),Collections.singletonList(0));
            check(f.host.enqueueConfiguredPause(incomplete,expected)!=null,"暂停不要求补齐机器或来源配置");executeQueued(f.host);
            check(f.runtime.phase()==TaskRuntime.Phase.PAUSED,"不完整编辑仍可安全暂停原范围任务");
        }
        try(Fixture f=new Fixture(instance)){
            f.active();Map<String,Object> expected=f.summary();
            int reads=f.port.reads;
            check(f.host.enqueueAutomaticTask(f.saved,expected)!=null,"开始请求在服务端重新核对旧任务的现场兼容性");
            reject(()->executeQueued(f.host),"旧式手动任务不能作为当前自动任务的在途凭证");
            check(f.runtime.phase()==TaskRuntime.Phase.PAUSED&&f.port.reads==reads,"未核实的范围不继续旧任务或提前执行");
        }
        try(Fixture f=new Fixture(instance)){
            f.active();Map<String,Object> expected=f.summary();
            check(f.host.enqueueTreePause(f.saved.plan,expected)!=null,"原树暂停无需加载或修复保存配置");executeQueued(f.host);
            check(f.runtime.phase()==TaskRuntime.Phase.PAUSED,"仅凭原树与冻结活动任务身份安全暂停");
            reject(()->f.host.enqueueTreePause(ExecutionPlan.compile("changed",Collections.singletonList(new ExecutionPlan.Node(7,"recipe","output",6,1,
                    Collections.singletonMap("input",9L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(7)),f.summary()),"无配置暂停仍拒绝改变原目标");
        }
        for(String name:Arrays.asList("taskId","generation","snapshotId","bindingRevision","stepIndex","phase","sessionState","source","episode","worldKey","playerUuid","dimension")){
            try(Fixture f=new Fixture(instance)){
                f.active();Map<String,Object> changed=new LinkedHashMap<String,Object>(f.summary());
                Object old=changed.get(name);changed.put(name,old instanceof Number?((Number)old).longValue()+1:"stale");
                reject(()->recover(f.host,changed),"拒绝陈旧菜单字段："+name);
                check(queue(f.host).get()==null,"陈旧菜单不留下命令："+name);
            }
        }
        for(String change:Arrays.asList("dimension","player","episode","lease","active-source","task-generation")){
            try(Fixture f=new Fixture(instance)){
                f.persisted();Map<String,Object> expected=f.summary();recover(f.host,expected);
                if("dimension".equals(change)){f.player.dimension=1;}
                if("player".equals(change)){f.player.uuid=UUID.randomUUID();}
                if("episode".equals(change)){set(f.host,"episode","different");}
                if("lease".equals(change)){check(f.host.beginConfiguration()!=null,"在途恢复仍可被配置接管");}
                if("active-source".equals(change)){f.runtime.start(f.saved.plan,f.configuration,"other","episode",ExecutionPlan.Mode.ONE_RECIPE);}
                if("task-generation".equals(change)){TaskSession session=new TaskSession(f.saved.plan,"task","world");session.start();session.pause();session.resume();f.persist(session);}
                reject(()->executeQueued(f.host),"服务端执行时重新检查："+change);
                check(!Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench")),"服务端拒绝不产生自动权限："+change);
            }
        }
        try(Fixture f=new Fixture(instance)){
            f.active();recover(f.host,f.summary());executeQueued(f.host);f.scan();f.publish();
            StationBindings changed=f.saved.replaceSlots(7,TaskConfiguration.Role.SOURCE,new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,0,4,0,5),Arrays.asList(0,1));
            continuation(f.host,changed,f.summary());reject(()->executeQueued(f.host),"候选修订或槽位不同不能替换任务");
            check("task".equals(f.runtime.status().get("taskId"))&&!Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench")),"配置不匹配保留原任务且不自动执行");
        }
        try(Fixture f=new Fixture(instance)){
            TaskSession session=new TaskSession(f.saved.plan,"task","world");session.start();
            check(session.approvePrecheck(session.generation(),"task","snapshot","world",true,true,true,
                    ExecutionPlan.Mode.ALL_REMAINING,5,TaskSession.Processing.CLEAR),"整批持久夹具按完整预检建立");
            session.beginBatch(ExecutionPlan.Mode.ALL_REMAINING);f.persist(session);f.publish();
            Map<String,Object> expected=new LinkedHashMap<String,Object>(f.summary());
            recover(f.host,expected);expected.put("taskId","mutated-after-enqueue");executeQueued(f.host);f.scan();f.publish();
            check("task".equals(f.runtime.status().get("taskId")),"入队复制冻结摘要，不持有调用方可变Map");
            continuation(f.host,f.saved,f.summary());reject(()->executeQueued(f.host),"整批恢复保留原模式，不借逐份候选升级自动许可");
        }
        try(Fixture f=new Fixture(instance)){
            f.persisted();Object files=get(f.host,"ready");TaskRuntimeStore.Envelope original=(TaskRuntimeStore.Envelope)get(files,"saved");
            java.util.List<TaskConfiguration.Binding> changed=new java.util.ArrayList<TaskConfiguration.Binding>();
            for(TaskConfiguration.Binding binding:f.configuration.bindings){
                TaskConfiguration.Endpoint endpoint=binding.endpoint;
                if(endpoint.location==TaskConfiguration.Location.PLAYER){endpoint=TaskConfiguration.Endpoint.player("world",0,
                        "00000000-0000-0000-0000-000000000002",endpoint.adapter,endpoint.adapterVersion,endpoint.slot);}
                changed.add(new TaskConfiguration.Binding(binding.stepNodeId,binding.role,endpoint));
            }
            set(files,"saved",new TaskRuntimeStore.Envelope(original.session,new TaskConfiguration("world",f.configuration.bindingRevision,changed),null,Collections.<TransferReceipt>emptyList()));
            f.publish();recover(f.host,f.summary());reject(()->executeQueued(f.host),"持久端点绑定其他玩家时在任何真实扫描前拒绝");
            check(f.runtime.status().get("taskId")==null&&f.port.reads==0,"错误持久玩家不领取活动任务或读取库存");
        }
        for(String change:Arrays.asList("pause","dimension","player","lease")){
            try(Fixture f=new Fixture(instance)){
                f.active();recover(f.host,f.summary());executeQueued(f.host);f.scan();f.publish();
                continuation(f.host,f.saved,f.summary());
                if("pause".equals(change)){f.runtime.pause();}
                if("dimension".equals(change)){f.player.dimension=1;}
                if("player".equals(change)){f.player.uuid=UUID.randomUUID();}
                if("lease".equals(change)){check(f.host.beginConfiguration()!=null,"在途继续也服从配置接管");}
                reject(()->executeQueued(f.host),"继续实际执行前再次检查："+change);
                check(!Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench")),"迟到继续拒绝不启用："+change);
            }
        }
        try(Fixture f=new Fixture(instance)){
            TaskRuntimeStore.Envelope completed=completedEnvelope();set(get(f.host,"ready"),"saved",completed);f.publish();
            Map<String,Object> summary=f.summary();
            check("plate".equals(summary.get("output"))&&((Number)summary.get("target")).longValue()==2
                    &&((Number)summary.get("totalRuns")).longValue()==2&&((Number)summary.get("confirmedRuns")).longValue()==2,
                    "已完成持久摘要保留真实末步产物和2/2份，不误显空0/0");
            check("COMPLETED".equals(summary.get("sessionState")),"已完成来源继续保留真实完成状态");
            reject(()->recover(f.host,summary),"已完成持久任务不允许再次恢复扫描");
            reject(()->continuation(f.host,f.saved,summary),"已完成持久任务不允许继续执行");
            check(queue(f.host).get()==null&&f.runtime.status().get("taskId")==null,"已完成任务拒绝不写新记录或附着Runtime");
        }
        System.out.println("TaskRecoveryHostTest: "+checks+" checks");
    }
    private static TaskRuntimeStore.Envelope completedEnvelope()throws Exception {
        // 复用真实自动工作台端口流程完成两批，避免靠伪造COMPLETED字段构造摘要用例。
        Class<?> type=Class.forName("org.betterautosteve.task.TaskRuntimeAutomaticWorkbenchTest$Fixture");
        java.lang.reflect.Constructor<?> constructor=type.getDeclaredConstructor(int.class,int.class);constructor.setAccessible(true);
        Object fixture=constructor.newInstance(2,4);
        for(String action:Arrays.asList("enable","drive")){Method method=type.getDeclaredMethod(action);method.setAccessible(true);method.invoke(fixture);}
        Object port=get(fixture,"port");java.util.List<?> writes=(java.util.List<?>)get(port,"writes");
        return (TaskRuntimeStore.Envelope)writes.get(writes.size()-1);
    }
    private static final class Fixture implements AutoCloseable {
        final TaskRuntimeHost host;final StationBindings saved;final TaskConfiguration configuration;
        final Port port;final TaskRuntime runtime;final Player player=new Player();
        Fixture(Path instance)throws Exception {
            host=new TaskRuntimeHost(instance);
            ExecutionPlan.Node node=new ExecutionPlan.Node(7,"recipe","output",5,1,Collections.singletonMap("input",9L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
            WorkbenchSelection choice=WorkbenchSelection.select(node,Collections.nCopies(9,"original"),Collections.singletonList(new WorkbenchSelection.Material("input",Collections.singletonList("original"),"original")));
            saved=StationBindings.empty(ExecutionPlan.compile("snapshot",Collections.singletonList(node),Collections.singletonList(7)),"world","episode",PLAYER,0)
                    .replaceSlots(7,TaskConfiguration.Role.SOURCE,new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,0,4,0,5),Collections.singletonList(0))
                    .replaceSlots(7,TaskConfiguration.Role.DEPOSIT,new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,0,4,0,5),Arrays.asList(0,1))
                    .putWorkbench(choice,TaskConfiguration.Endpoint.block("world",0,1,4,0,"minecraft-workbench",1,0,-1));
            configuration=saved.executionConfiguration();port=new Port(configuration);runtime=new TaskRuntime(port);
            set(host,"runtime",runtime);set(host,"owner",Thread.currentThread());set(host,"episode","episode");set(host,"publishedEpisode","episode");set(host,"hostState","READY");
            set(host,"player",player);set(host,"world",player.worldObj);
            Class<?> files=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");
            java.lang.reflect.Constructor<?> create=files.getDeclaredConstructor(Path.class,String.class);create.setAccessible(true);set(host,"ready",create.newInstance(instance,"world"));publish();
        }
        void active()throws Exception {runtime.start(saved.plan,configuration,"task","episode",ExecutionPlan.Mode.ONE_RECIPE);scan();runtime.pause();publish();}
        void persisted()throws Exception {TaskSession session=new TaskSession(saved.plan,"task","world");session.start();persist(session);publish();}
        void persist(TaskSession session)throws Exception {set(get(host,"ready"),"saved",new TaskRuntimeStore.Envelope(session.checkpoint(),configuration,null,Collections.<TransferReceipt>emptyList()));}
        void scan(){for(int i=0;i<20&&runtime.phase()==TaskRuntime.Phase.SCANNING;i++){runtime.tick();}check(runtime.phase()==TaskRuntime.Phase.READY,"真实Runtime完成全部新读");}
        void publish()throws Exception {Method method=TaskRuntimeHost.class.getDeclaredMethod("publish",Object.class);method.setAccessible(true);method.invoke(host,player);}
        @SuppressWarnings("unchecked") Map<String,Object> summary(){return (Map<String,Object>)host.snapshot().get("taskRecovery");}
        @Override public void close(){host.close();}
    }
    public static final class Player {
        public int dimension;public final Object worldObj=new Object();public double posX,posY,posZ,rotationYaw,rotationPitch;UUID uuid=UUID.fromString(PLAYER);
        public UUID getUniqueID(){return uuid;}
    }
    private static final class Port implements TaskRuntime.Ports {
        final Map<String,TaskRuntime.Slot> slots=new LinkedHashMap<String,TaskRuntime.Slot>();int reads;
        Port(TaskConfiguration configuration){for(TaskConfiguration.Endpoint endpoint:configuration.endpoints()){
            boolean source=endpoint.location==TaskConfiguration.Location.BLOCK&&endpoint.x==0&&endpoint.slot==0;
            slots.put(endpoint.physicalSlotId(),new TaskRuntime.Slot(endpoint,source?"input":null,source?45:0,64,64));}}
        public TaskRuntime.Slot read(TaskConfiguration.Endpoint endpoint){reads++;return slots.get(endpoint.physicalSlotId());}
        public void validateWorkbench(TaskConfiguration.Endpoint endpoint){}
        public Future<Void> write(TaskRuntimeStore.Envelope envelope){return CompletableFuture.completedFuture(null);}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("本测试不执行物流");}
    }
    private interface Action {void run()throws Exception;}
    private static String recover(TaskRuntimeHost host,Map<String,Object> expected)throws Exception {return (String)invoke(TaskRuntimeHost.class.getMethod("enqueueTaskRecovery",Map.class),host,expected);}
    private static String continuation(TaskRuntimeHost host,StationBindings candidate,Map<String,Object> expected)throws Exception {return (String)invoke(TaskRuntimeHost.class.getMethod("enqueueConfiguredContinuation",StationBindings.class,Map.class),host,candidate,expected);}
    private static AtomicReference<?> queue(TaskRuntimeHost host)throws Exception {return (AtomicReference<?>)get(host,"commands");}
    private static void executeQueued(TaskRuntimeHost host)throws Exception {Object command=queue(host).getAndSet(null);Method method=command.getClass().getDeclaredMethod("execute");method.setAccessible(true);invoke(method,command);}
    private static Object invoke(Method method,Object target,Object...args)throws Exception {try{return method.invoke(target,args);}catch(InvocationTargetException error){if(error.getCause() instanceof Exception){throw (Exception)error.getCause();}throw error;}}
    private static Object get(Object value,String name)throws Exception {java.lang.reflect.Field field=value.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(value);}
    private static void set(Object value,String name,Object replacement)throws Exception {java.lang.reflect.Field field=value.getClass().getDeclaredField(name);field.setAccessible(true);field.set(value,replacement);}
    private static void reject(Action action,String message)throws Exception {try{action.run();throw new AssertionError(message);}catch(IllegalStateException expected){checks++;}}
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
}
