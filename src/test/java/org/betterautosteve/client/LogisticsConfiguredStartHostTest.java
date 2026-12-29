package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskRuntimeStore;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import org.betterautosteve.task.WorkbenchTransaction;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/** 正式保存配置经Host进入同一物流Runtime；没有原生游戏或机器状态读取。 */
public final class LogisticsConfiguredStartHostTest {
    private static int checks;
    private LogisticsConfiguredStartHostTest() { }
    public static void main(String[] args)throws Exception {
        Path instance=Files.createTempDirectory(Paths.get("build"),"test-instance-logistics-host-");Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
        List<StationBindings> candidates=new ArrayList<StationBindings>();
        candidates.add(StationLogisticsEntryTest.bindings(0,true));candidates.add(StationLogisticsEntryTest.bindings(2,true));
        candidates.add(StationLogisticsChainTest.configuredForHost());
        candidates.add(StationGtSteamFurnaceTest.configuredForHost(0));
        candidates.add(StationGtSteamFurnaceTest.configuredForHost(3));
        for(StationBindings saved:candidates) {
            TaskConfiguration config=expand(saved);Port port=new Port(config,saved);
            TaskRuntime runtime=new TaskRuntime((TaskRuntime.Ports)Proxy.newProxyInstance(TaskRuntime.Ports.class.getClassLoader(),new Class<?>[]{TaskRuntime.Ports.class},
                    (proxy,method,values)->port.invoke(method.getName(),values)));
            try(TaskRuntimeHost host=new TaskRuntimeHost(instance)) {
                install(host,runtime,saved,instance);
                String request=host.enqueueConfiguredStart(saved);
                check(request!=null&&runtime.status().get("taskId")==null&&port.reads==0,"客户端仅排队，不先读库存或造任务");
                Object command=((AtomicReference<?>)get(host,"commands")).getAndSet(null);
                invoke(command,"execute");
                check(runtime.phase()==TaskRuntime.Phase.SCANNING,"服务端才创建新扫描");
                check(Boolean.TRUE.equals(runtime.status().get("inventoryLogistics")),"使用显式库存物流模式，不借旧工作台或炉状态路径");
                invoke(host,"serviceConfiguredStart");
                check(!Boolean.TRUE.equals(runtime.status().get("automaticLogistics")),"扫描未完成不授权自动动作");
                for(int i=0;i<20&&runtime.phase()==TaskRuntime.Phase.SCANNING;i++){runtime.tick();}
                check(runtime.phase()==TaskRuntime.Phase.READY,"已有产物不被当作不明机器状态拒绝");
                invoke(host,"serviceConfiguredStart");
                check(Boolean.TRUE.equals(runtime.status().get("automaticLogistics"))&&get(host,"configuredStartPending")==null,"新鲜扫描后消费一次启动授权");
                for(int i=0;i<80&&runtime.phase()!=TaskRuntime.Phase.COMPLETED;i++){runtime.tick();}
                check(runtime.phase()==TaskRuntime.Phase.COMPLETED,"旧输出经同一Runtime收货、存放并完成："+runtime.phase()+" "+runtime.reason());
                check(port.collects==saved.plan.steps.size()&&port.deposits==saved.plan.steps.size()&&port.feeds==0&&port.takes==0,"完整各节点旧货已够时不取投，不截断计划且实际量不改目标");
                check(port.depositChecks>=port.deposits,"Host完整链必须先经过真实候选只读存放许可");
                check(port.machineQueries==0&&port.generic==0,"新模式不走采样、加工或旧通用端口");
            }
        }
        StationBindings inventoryReady=StationLogisticsChainTest.configuredForHost().executionBindings();
        TaskConfiguration readyConfig=inventoryReady.backpackExecutionBindings().backpackConfiguration();
        Port availablePort=new Port(readyConfig,inventoryReady);
        int root=inventoryReady.plan.roots.get(0);
        org.betterautosteve.plan.ExecutionPlan.Node target=inventoryReady.plan.steps.stream().filter(step->step.node.id==root).findFirst().get().node;
        availablePort.put(readyConfig.bindingsFor(root,TaskConfiguration.Role.BACKPACK).get(1),target.output,(int)target.target);
        TaskRuntime stockRuntime=new TaskRuntime((TaskRuntime.Ports)Proxy.newProxyInstance(TaskRuntime.Ports.class.getClassLoader(),new Class<?>[]{TaskRuntime.Ports.class},
                (proxy,method,values)->availablePort.invoke(method.getName(),values)));
        try(TaskRuntimeHost host=new TaskRuntimeHost(instance)){
            install(host,stockRuntime,inventoryReady,instance);
            check(host.enqueueAutomaticTask(inventoryReady,java.util.Collections.<String,Object>emptyMap())!=null,"树直接开始使用现货感知入口");
            Object command=((AtomicReference<?>)get(host,"commands")).getAndSet(null);invoke(command,"execute");
            for(int tick=0;tick<160&&stockRuntime.phase()!=TaskRuntime.Phase.COMPLETED&&stockRuntime.phase()!=TaskRuntime.Phase.BLOCKED;tick++){stockRuntime.tick();invoke(host,"serviceConfiguredStart");}
            check(stockRuntime.phase()==TaskRuntime.Phase.COMPLETED&&stockRuntime.reason().contains("目标已满足"),"终端现货足够一键提示目标已满足");
            check(availablePort.collects+availablePort.deposits+availablePort.feeds+availablePort.takes==0,"目标足够不重复制作或搬运");
        }
        StationBindings stockSaved=StationLogisticsEntryTest.bindings(1,true).executionBindings();TaskConfiguration stockConfig=stockSaved.backpackExecutionBindings().backpackConfiguration();
        Port stockPort=new Port(stockConfig,stockSaved);for(TaskConfiguration.Endpoint output:stockConfig.bindingsFor(stockSaved.plan.steps.get(0).node.id,TaskConfiguration.Role.OUTPUT)){stockPort.put(output,null,0);}
        TaskRuntime progressing=new TaskRuntime((TaskRuntime.Ports)Proxy.newProxyInstance(TaskRuntime.Ports.class.getClassLoader(),new Class<?>[]{TaskRuntime.Ports.class},(proxy,method,values)->stockPort.invoke(method.getName(),values)));
        try(TaskRuntimeHost host=new TaskRuntimeHost(instance)){
            install(host,progressing,stockSaved,instance);host.enqueueAutomaticTask(stockSaved,java.util.Collections.<String,Object>emptyMap());Object command=((AtomicReference<?>)get(host,"commands")).getAndSet(null);invoke(command,"execute");
            for(int tick=0;tick<160&&progressing.phase()!=TaskRuntime.Phase.READY&&progressing.phase()!=TaskRuntime.Phase.BLOCKED;tick++){progressing.tick();invoke(host,"serviceConfiguredStart");}
            check(Boolean.TRUE.equals(progressing.status().get("automaticLogistics")),"首次现货决定落盘屏障后同一次开始许可仍自动执行");
        }
        System.out.println("LogisticsConfiguredStartHostTest: "+checks+" checks passed");
    }
    private static TaskConfiguration expand(StationBindings saved)throws Exception {
        try{return (TaskConfiguration)StationBindings.class.getMethod("logisticsConfiguration").invoke(saved);}
        catch(NoSuchMethodException old){return saved.actualFurnacePermit().configuration();}
    }
    private static final class Port {
        final Map<String,TaskRuntime.Slot> slots=new LinkedHashMap<String,TaskRuntime.Slot>();
        int reads,collects,deposits,feeds,takes,machineQueries,generic,depositChecks;
        Port(TaskConfiguration config,StationBindings saved){for(TaskConfiguration.Endpoint e:config.endpoints()) {
            String item=null;int count=0;
            if(e.location==TaskConfiguration.Location.BLOCK){
                for(org.betterautosteve.plan.ExecutionPlan.Step step:saved.plan.steps){
                    if(config.bindingsFor(step.node.id,TaskConfiguration.Role.OUTPUT).get(0).physicalSlotId().equals(e.physicalSlotId())){
                        item=step.node.output;count=(int)step.node.target;break;
                    }
                }
            }
            if(e.location==TaskConfiguration.Location.PLAYER&&e.slot==0){item="private-book";count=1;}
            put(e,item,count);
        }}
        void put(TaskConfiguration.Endpoint e,String item,int count){slots.put(e.physicalSlotId(),new TaskRuntime.Slot(e,count==0?null:item,count,64,64));}
        TaskRuntime.Slot read(TaskConfiguration.Endpoint e){reads++;TaskRuntime.Slot slot=slots.get(e.physicalSlotId());return new TaskRuntime.Slot(e,slot.item,slot.count,64,64);}
        Object invoke(String name,Object[] args) {
            switch(name) {
                case "read":return read((TaskConfiguration.Endpoint)args[0]);
                case "prepareWorkspace":return true;
                case "validateWorkspace":case "cancelMovement":return null;
                case "write":TaskRuntimeStore.Envelope.fromData(((TaskRuntimeStore.Envelope)args[0]).toData());return CompletableFuture.completedFuture(null);
                case "depositAllowed": {
                    TransferIntent candidate=(TransferIntent)args[0];TaskRuntime.Slot from=read(candidate.source),to=read(candidate.target);
                    if(candidate.kind!=org.betterautosteve.task.TaskSession.Kind.DEPOSIT||from.count!=candidate.sourceBefore||to.count!=candidate.targetBefore
                            ||!candidate.item.equals(from.item)||!(args[2] instanceof List<?>)||((List<?>)args[2]).size()!=36
                            ||!(args[3] instanceof List<?>)||((List<?>)args[3]).size()!=36){throw new AssertionError("候选许可必须检查当前双端与完整私人基线");}
                    depositChecks++;return to.item==null||candidate.item.equals(to.item);
                }
                case "executeLogistics": {
                    TransferIntent intent=(TransferIntent)args[0];
                    if(!(args[2] instanceof List<?>)||((List<?>)args[2]).size()!=36||((List<?>)args[3]).size()!=36){throw new AssertionError("缺完整私人基线");}
                    WorkbenchTransaction.Stack privateSlot=(WorkbenchTransaction.Stack)((List<?>)args[2]).get(0);
                    boolean backpack=((TaskConfiguration)args[1]).backpackOutput;
                    if(!"private-book".equals(privateSlot.item)||!Integer.valueOf(backpack?0:1).equals(((List<?>)args[3]).get(0))){throw new AssertionError("背包基线与任务策略不符");}
                    TaskRuntime.Slot from=read(intent.source),to=read(intent.target);put(intent.source,from.item,from.count-(int)intent.count);put(intent.target,intent.item,to.count+(int)intent.count);
                    switch(intent.kind){case COLLECT:collects++;break;case DEPOSIT:deposits++;break;case FEED:feeds++;break;case TAKE:takes++;break;default:throw new AssertionError();}
                    return new TransferReceipt(intent,(String)args[4],(Long)args[5],read(intent.source).item,read(intent.source).count,read(intent.target).item,read(intent.target).count);
                }
                case "sampleFurnace":case "craft":case "validateWorkbench":case "feedFurnace":machineQueries++;throw new AssertionError("不应读取或模拟机器状态");
                case "execute":generic++;throw new AssertionError("物流必须使用专用库存守恒口");
                default:throw new UnsupportedOperationException(name);
            }
        }
    }
    public static final class Player {public int dimension;public final Object worldObj=new Object();public UUID getUniqueID(){return UUID.fromString("00000000-0000-0000-0000-000000000001");}}
    private static void install(TaskRuntimeHost host,TaskRuntime runtime,StationBindings saved,Path instance)throws Exception {
        set(host,"runtime",runtime);set(host,"owner",Thread.currentThread());set(host,"episode","episode");set(host,"publishedEpisode","episode");set(host,"hostState","READY");
        Player player=new Player();set(host,"player",player);set(host,"world",player.worldObj);
        Class<?> type=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");Constructor<?> constructor=type.getDeclaredConstructor(Path.class,String.class);constructor.setAccessible(true);set(host,"ready",constructor.newInstance(instance,"world"));
        Map<String,Object> state=new LinkedHashMap<String,Object>();state.put("hostState","READY");state.put("worldKey","world");state.put("episode","episode");state.put("playerUuid",saved.playerUuid);state.put("dimension",0);
        state.put("configurationToken",null);state.put("savedTaskPresent",false);state.put("runtime",runtime.status());set(host,"published",state);
    }
    private static void invoke(Object target,String name)throws Exception {Method method=target.getClass().getDeclaredMethod(name);method.setAccessible(true);try{method.invoke(target);}catch(InvocationTargetException error){if(error.getCause() instanceof Exception){throw (Exception)error.getCause();}throw error;}}
    private static Object get(Object target,String name)throws Exception {Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);}
    private static void set(Object target,String name,Object value)throws Exception {Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
