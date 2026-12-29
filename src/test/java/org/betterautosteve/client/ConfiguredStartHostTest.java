package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskRuntimeStore;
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

public final class ConfiguredStartHostTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    public static void main(String[] args)throws Exception {
        // 缺接口的RED同样走真实测试入口；实现后继续验证真实Runtime状态而非伪造READY。
        TaskRuntimeHost.class.getMethod("enqueueConfiguredStart",StationBindings.class);
        Path instance=Files.createTempDirectory(java.nio.file.Paths.get("build"),"configured-host-").resolve("test-instance-start");
        Files.createDirectories(instance);Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
        try(Fixture f=new Fixture(instance)){
            String id=start(f.host,f.saved);
            check(id!=null&&f.runtime.status().get("taskId")==null&&f.port.reads==0,"排队只冻结配置，不在客户端创建任务或读取库存");
            check(start(f.host,f.saved)==null,"单命令队列不接受重复点击");
            executeQueued(f.host);
            check(f.runtime.phase()==TaskRuntime.Phase.SCANNING&&f.port.reads==0,"服务端启动创建全新扫描但没有复用配置观察");
            service(f.host);
            check(!Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench")),"扫描未完成不能启用工作台自动链");
            f.scan();service(f.host);
            check(Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench")),"同任务完整扫描READY后才一次启用");
            check(get(f.host,"configuredStartPending")==null,"授权已消费，不为下一次READY保留自动恢复凭证");
            f.runtime.pause();f.runtime.resume("world");f.scan();service(f.host);
            check(!Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench")),"暂停恢复后的READY不复活已消费启动授权");
            f.state.put("runtime",f.runtime.status());
            reject(()->start(f.host,f.saved),"已有活动任务不能新建覆盖");
        }
        try(Fixture f=new Fixture(instance,true)){
            StationBindings incomplete=f.saved.replaceSlots(8,TaskConfiguration.Role.SOURCE,
                    new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,0,4,0,5),Collections.<Integer>emptyList());
            reject(()->start(f.host,incomplete),"B缺来源在排队前拒绝整计划，不能先启动A");
            check(queue(f.host).get()==null&&f.runtime.status().get("taskId")==null,"多节点配置拒绝不产生任务或命令");
            start(f.host,f.saved);executeQueued(f.host);service(f.host);
            check(!Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench")),"多节点同样等待完整新扫描");
            f.scan();service(f.host);
            check(Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench"))&&get(f.host,"configuredStartPending")==null,
                    "Host完整传递两步骤许可且只消费一次，不能暗取首节点");
            f.runtime.pause();f.runtime.resume("world");f.scan();service(f.host);
            check(!Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench")),"多节点暂停恢复不继承已消费许可");
        }
        for(String field:Arrays.asList("worldKey","episode","playerUuid","dimension","hostState","savedTaskPresent")){
            try(Fixture f=new Fixture(instance)){
                Map<String,Object> changed=new LinkedHashMap<String,Object>(f.state);
                changed.put(field,"dimension".equals(field)?1:"savedTaskPresent".equals(field)?Boolean.TRUE:"changed");
                set(f.host,"published",changed);
                reject(()->start(f.host,f.saved),"客户端身份或持久状态变化拒绝："+field);
                check(f.runtime.status().get("taskId")==null&&queue(f.host).get()==null,"客户端拒绝没有创建任务或遗留命令");
            }
        }
        for(String changed:Arrays.asList("episode","dimension","player","saved","active","lease")){
            try(Fixture f=new Fixture(instance)){
                start(f.host,f.saved);
                if("episode".equals(changed)){set(f.host,"episode","other");}
                if("dimension".equals(changed)){f.player.dimension=1;}
                if("player".equals(changed)){f.player.uuid=UUID.fromString("00000000-0000-0000-0000-000000000002");}
                if("saved".equals(changed)){set(get(f.host,"ready"),"saved",new TaskRuntimeStore.Envelope(
                        new org.betterautosteve.task.TaskSession(f.saved.plan,"old","world").checkpoint(),f.configuration,null,Collections.<TransferReceipt>emptyList()));}
                if("active".equals(changed)){f.runtime.start(f.saved.plan,f.configuration,"other-task","episode",ExecutionPlan.Mode.ONE_RECIPE);}
                if("lease".equals(changed)){check(f.host.beginConfiguration()!=null,"排队后新配置租约可接管");}
                reject(()->executeQueued(f.host),"服务端执行前重新核身份/记录/租约："+changed);
                check(get(f.host,"configuredStartPending")==null,"服务端拒绝不留迟到授权");
            }
        }
        for(String cancellation:Arrays.asList("pause","configuration","feedback","world","blocked","other-task","command")){
            try(Fixture f=new Fixture(instance)){
                start(f.host,f.saved);executeQueued(f.host);
                if("pause".equals(cancellation)){f.runtime.pause();}
                if("configuration".equals(cancellation)){check(f.host.beginConfiguration()!=null,"启动扫描中允许配置接管");}
                if("feedback".equals(cancellation)){f.host.stopForMissingFeedback();}
                if("world".equals(cancellation)){set(f.host,"publishedEpisode","different");}
                if("blocked".equals(cancellation)){f.port.fail=true;f.runtime.tick();}
                if("other-task".equals(cancellation)){
                    TaskRuntime other=new TaskRuntime(f.port);other.start(f.saved.plan,f.configuration,"different","episode",ExecutionPlan.Mode.ONE_RECIPE);
                    set(f.host,"runtime",other);
                }
                if("command".equals(cancellation)){check(f.host.enqueuePause()!=null,"其他命令正常入队");}
                service(f.host);
                check(get(f.host,"configuredStartPending")==null,"边界撤销待授权："+cancellation);
                if("pause".equals(cancellation)){f.runtime.resume("world");f.scan();service(f.host);}
                check(!Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench")),"边界后不能暗中授权："+cancellation);
            }
        }
        try(Fixture f=new Fixture(instance)){
            start(f.host,f.saved);executeQueued(f.host);
            Object pending=get(f.host,"configuredStartPending");
            check(f.host.enqueuePause()!=null&&get(f.host,"configuredStartPending")==null,"已受理其他命令立即清掉在途启动授权");
            set(f.host,"configuredStartPending",pending);
            check(f.host.enqueuePause()==null&&get(f.host,"configuredStartPending")==pending,"队列满拒绝不误消费原待授权");
        }
        try(Fixture f=new Fixture(instance)){
            String token=f.host.beginConfiguration();f.host.endConfiguration(token);
            reject(()->start(f.host,f.saved),"closing租约仍阻止显式启动");
        }
        try(Fixture f=new Fixture(instance)){
            start(f.host,f.saved);executeQueued(f.host);f.scan();f.player.dimension=1;
            reject(()->service(f.host),"扫描刚完成后仍重核真实玩家维度");
            check(get(f.host,"configuredStartPending")==null&&!Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench")),"迟到身份变化先消费旧许可且不启用自动链");
        }
        try(Fixture f=new Fixture(instance)){
            for(Map.Entry<String,TaskRuntime.Slot> entry:f.port.slots.entrySet()){
                TaskRuntime.Slot slot=entry.getValue();
                if("input".equals(slot.item)){entry.setValue(new TaskRuntime.Slot(slot.endpoint,null,0,64,64));}
            }
            start(f.host,f.saved);executeQueued(f.host);
            for(int tick=0;tick<20&&f.runtime.phase()==TaskRuntime.Phase.SCANNING;tick++){f.runtime.tick();service(f.host);}
            check(f.runtime.phase()==TaskRuntime.Phase.BLOCKED&&get(f.host,"configuredStartPending")==null,"新扫描确认缺料立即停止并撤销授权");
            check(!Boolean.TRUE.equals(f.runtime.status().get("automaticWorkbench"))&&!((Map<?,?>)f.runtime.status().get("missingMaterials")).isEmpty(),"缺料原因可见且没有开启多余动作");
        }
        System.out.println("ConfiguredStartHostTest: "+checks+" checks");
    }
    private static final class Fixture implements AutoCloseable {
        final TaskRuntimeHost host;final StationBindings saved;final TaskConfiguration configuration;
        final Port port;final TaskRuntime runtime;final Player player=new Player();
        final Map<String,Object> state=new LinkedHashMap<String,Object>();
        Fixture(Path instance)throws Exception {this(instance,false);}
        Fixture(Path instance,boolean multi)throws Exception {
            host=new TaskRuntimeHost(instance);
            ExecutionPlan.Node node=new ExecutionPlan.Node(7,"recipe","output",5,1,Collections.singletonMap("input",9L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
            WorkbenchSelection choice=WorkbenchSelection.select(node,Collections.nCopies(9,"original"),Collections.singletonList(new WorkbenchSelection.Material("input",Collections.singletonList("original"),"original")));
            ExecutionPlan.Node second=new ExecutionPlan.Node(8,"second-recipe","second-output",7,1,Collections.singletonMap("input",9L),Collections.<String,Long>emptyMap(),Collections.singletonList(7),true);
            StationBindings configured=StationBindings.empty(ExecutionPlan.compile("snapshot",multi?Arrays.asList(node,second):Collections.singletonList(node),Collections.singletonList(multi?8:7)),"world","episode",PLAYER,0)
                    .replaceSlots(7,TaskConfiguration.Role.SOURCE,new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,0,4,0,5),Collections.singletonList(0))
                    .replaceSlots(7,TaskConfiguration.Role.DEPOSIT,new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,0,4,0,5),Arrays.asList(0,1))
                    .putWorkbench(choice,TaskConfiguration.Endpoint.block("world",0,1,4,0,"minecraft-workbench",1,0,-1));
            if(multi){configured=configured.replaceSlots(8,TaskConfiguration.Role.SOURCE,new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,0,4,0,5),Collections.singletonList(0))
                    .replaceSlots(8,TaskConfiguration.Role.DEPOSIT,new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,0,4,0,5),Arrays.asList(0,1))
                    .putWorkbench(WorkbenchSelection.select(second,Collections.nCopies(9,"original"),Collections.singletonList(new WorkbenchSelection.Material("input",Collections.singletonList("original"),"original"))),
                            TaskConfiguration.Endpoint.block("world",0,2,4,0,"minecraft-workbench",1,0,-1));}
            saved=configured;
            configuration=(TaskConfiguration)StationBindings.class.getMethod("executionConfiguration").invoke(saved);
            port=new Port(configuration);runtime=new TaskRuntime(port);set(host,"runtime",runtime);set(host,"owner",Thread.currentThread());
            set(host,"episode","episode");set(host,"publishedEpisode","episode");set(host,"hostState","READY");
            set(host,"player",player);set(host,"world",player.worldObj);
            Class<?> files=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");
            java.lang.reflect.Constructor<?> create=files.getDeclaredConstructor(Path.class,String.class);create.setAccessible(true);set(host,"ready",create.newInstance(instance,"world"));
            state.put("hostState","READY");state.put("worldKey","world");state.put("episode","episode");state.put("playerUuid",PLAYER);state.put("dimension",0);
            state.put("configurationToken",null);state.put("savedTaskPresent",false);state.put("runtime",runtime.status());set(host,"published",state);
        }
        void scan(){for(int tick=0;tick<20&&runtime.phase()==TaskRuntime.Phase.SCANNING;tick++){runtime.tick();}check(runtime.phase()==TaskRuntime.Phase.READY,"真实Runtime完成全部配置新读后达到READY");}
        @Override public void close(){host.close();}
    }
    public static final class Player {
        public int dimension;public final Object worldObj=new Object();UUID uuid=UUID.fromString(PLAYER);
        public UUID getUniqueID(){return uuid;}
    }
    private static final class Port implements TaskRuntime.Ports {
        final Map<String,TaskRuntime.Slot> slots=new LinkedHashMap<String,TaskRuntime.Slot>();int reads;boolean fail;
        Port(TaskConfiguration configuration){for(TaskConfiguration.Endpoint endpoint:configuration.endpoints()){
            boolean source=endpoint.location==TaskConfiguration.Location.BLOCK&&endpoint.x==0&&endpoint.slot==0;
            slots.put(endpoint.physicalSlotId(),new TaskRuntime.Slot(endpoint,source?"input":null,source?45:0,64,64));}}
        public TaskRuntime.Slot read(TaskConfiguration.Endpoint endpoint){reads++;if(fail){throw new IllegalStateException("read failed");}return slots.get(endpoint.physicalSlotId());}
        public void validateWorkbench(TaskConfiguration.Endpoint endpoint){if(fail){throw new IllegalStateException("station failed");}}
        public Future<Void> write(TaskRuntimeStore.Envelope envelope){return CompletableFuture.completedFuture(null);}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("本测试不得进入真实物流");}
    }
    private interface Action {void run()throws Exception;}
    private static String start(TaskRuntimeHost host,StationBindings saved)throws Exception {return (String)invoke(TaskRuntimeHost.class.getMethod("enqueueConfiguredStart",StationBindings.class),host,saved);}
    private static void service(TaskRuntimeHost host)throws Exception {Method method=TaskRuntimeHost.class.getDeclaredMethod("serviceConfiguredStart");method.setAccessible(true);invoke(method,host);}
    private static AtomicReference<?> queue(TaskRuntimeHost host)throws Exception {return (AtomicReference<?>)get(host,"commands");}
    private static void executeQueued(TaskRuntimeHost host)throws Exception {Object command=queue(host).getAndSet(null);Method method=command.getClass().getDeclaredMethod("execute");method.setAccessible(true);invoke(method,command);}
    private static Object invoke(Method method,Object target,Object...args)throws Exception {try{return method.invoke(target,args);}catch(InvocationTargetException error){if(error.getCause() instanceof Exception){throw (Exception)error.getCause();}throw error;}}
    private static Object get(Object value,String name)throws Exception {java.lang.reflect.Field field=value.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(value);}
    private static void set(Object value,String name,Object replacement)throws Exception {java.lang.reflect.Field field=value.getClass().getDeclaredField(name);field.setAccessible(true);field.set(value,replacement);}
    private static void reject(Action action,String message)throws Exception {try{action.run();throw new AssertionError(message);}catch(IllegalStateException|IllegalArgumentException expected){checks++;}}
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
}
