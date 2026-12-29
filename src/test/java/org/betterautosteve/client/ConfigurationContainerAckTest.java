package org.betterautosteve.client;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 客户端关闭包延迟时，暂停ACK不能冒充原箱窗口关闭ACK。 */
public final class ConfigurationContainerAckTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Path instance=Files.createTempDirectory(Paths.get("build"),"test-instance-container-ack-");Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
        try(TaskRuntimeHost host=new TaskRuntimeHost(instance)){
            Actor actor=new Actor();set(host,"player",actor);set(host,"world",actor.worldObj);set(host,"owner",Thread.currentThread());
            set(host,"episode","episode");set(host,"publishedEpisode","episode");set(host,"hostState","READY");
            Class<?> files=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");Constructor<?> constructor=files.getDeclaredConstructor(Path.class,String.class);constructor.setAccessible(true);set(host,"ready",constructor.newInstance(instance,"world"));
            Map<String,Object> state=new LinkedHashMap<String,Object>();state.put("hostState","READY");state.put("episode","episode");state.put("worldKey","world");set(host,"published",state);
            String token=(String)TaskRuntimeHost.class.getMethod("beginTreeConfiguration").invoke(host);
            service(host);check(!host.configurationReady(token),"原箱非默认窗口时不发布配置ACK，也不自动close");
            check(actor.openContainer!=actor.inventoryContainer,"Host等待关闭包，不代用户关任意容器");
            actor.openContainer=actor.inventoryContainer;actor.inventory.itemStack=new Object();service(host);
            check(!host.configurationReady(token),"光标物品未归位不发布ACK");
            actor.inventory.itemStack=null;actor.inventoryContainer.dragEvent=1;service(host);
            check(!host.configurationReady(token),"原生拖拽未结束不发布ACK");
            actor.inventoryContainer.dragEvent=0;service(host);check(host.configurationReady(token),"默认窗口、空光标、无拖拽同tick确认后才配置就绪");
            check(host.endConfiguration(token),"可正常退出等待或已确认配置");service(host);
            actor.openContainer=new Container();String canceled=(String)TaskRuntimeHost.class.getMethod("beginTreeConfiguration").invoke(host);
            service(host);check(!host.configurationReady(canceled),"未收到关闭包仍在等待");
            check(host.endConfiguration(canceled),"等待原容器ACK期间可取消");service(host);
            Field lease=TaskRuntimeHost.class.getDeclaredField("configurationLease");lease.setAccessible(true);check(lease.get(host)==null,"取消等待可释放租约，不因缺默认ACK卡死");
            StationBindings saved=StationLogisticsEntryTest.bindings(1,true).executionBindings();
            state.put("playerUuid",saved.playerUuid);state.put("dimension",0);state.put("savedTaskPresent",false);state.put("runtime",Collections.emptyMap());
            state.put("defaultContainerReady",false);
            reject(()->host.enqueueAutomaticTaskAfterHandoff(saved,Collections.<String,Object>emptyMap()),"开始前缺服务端默认确认不入队");
            state.put("defaultContainerReady",true);actor.openContainer=actor.inventoryContainer;
            check(host.enqueueAutomaticTaskAfterHandoff(saved,Collections.<String,Object>emptyMap())!=null,"确认后只提交任务命令");
            actor.openContainer=new Container();Field queue=TaskRuntimeHost.class.getDeclaredField("commands");queue.setAccessible(true);
            Object command=((java.util.concurrent.atomic.AtomicReference<?>)queue.get(host)).getAndSet(null);Method execute=command.getClass().getDeclaredMethod("execute");execute.setAccessible(true);
            try{execute.invoke(command);throw new AssertionError("服务端执行前又开外来窗口必须拒绝");}
            catch(java.lang.reflect.InvocationTargetException expected){check(expected.getCause() instanceof IllegalStateException,"服务端执行时再次核默认容器，拒绝陈旧ACK");}
        }
        System.out.println("ConfigurationContainerAckTest: "+checks+" checks passed");
    }
    public static final class Actor {
        public final Object worldObj=new Object();public int dimension;public final Bag inventory=new Bag();
        public final Container inventoryContainer=new Container();public Container openContainer=new Container();
        public UUID getUniqueID(){return UUID.fromString("00000000-0000-0000-0000-000000000001");}
    }
    public static final class Bag {public Object itemStack;}
    public static final class Container {public int dragEvent;public final java.util.Set<Object> dragSlots=Collections.emptySet();}
    private static void set(Object target,String name,Object value)throws Exception{Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
    private static void service(TaskRuntimeHost host)throws Exception{Method method=TaskRuntimeHost.class.getDeclaredMethod("serviceConfiguration");method.setAccessible(true);method.invoke(host);}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action,String message)throws Exception{try{action.run();throw new AssertionError(message);}catch(IllegalStateException expected){checks++;}}
}
