package org.betterautosteve.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** 远程会话退出时必须撤销全部旧控制状态，避免污染后续单人/新服务器会话。 */
public final class TaskRuntimeHostRemoteLifecycleTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        Path instance=Files.createTempDirectory(java.nio.file.Paths.get("build"),"remote-lifecycle-");
        Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
        TaskRuntimeHost host=new TaskRuntimeHost(instance);
        try{
            set(host,"remoteServerKey","old.example:25565/player");
            set(host,"owner",Thread.currentThread());
            set(host,"player",new Object());set(host,"world",new Object());
            set(host,"hostState","READY");set(host,"episode","old-episode");set(host,"publishedEpisode","old-episode");
            set(host,"serialMode",true);set(host,"serialInputEpisode","old-episode");
            set(host,"configurationAcknowledged","stale-token");
            Method stop=TaskRuntimeHost.class.getDeclaredMethod("stopRemoteContext",String.class);stop.setAccessible(true);
            stop.invoke(host,"远程服务器连接已断开");
            check(get(host,"remoteServerKey")==null,"远程服务器键已清理");
            check(get(host,"remoteRun")==null&&get(host,"remoteConfiguration")==null,"远程运行器和窗口配置已清理");
            check(get(host,"owner")==null&&get(host,"player")==null&&get(host,"world")==null,"旧owner、玩家、世界引用已清理");
            check(get(host,"serialMode")==Boolean.FALSE&&get(host,"serialInputEpisode")==null,"串行模式和旧输入代次已清理");
            check(get(host,"configurationAcknowledged")==null&&get(host,"walkRequest")==null,"配置确认和导航请求已撤销");
            check(get(host,"configurationReadPending")==null&&get(host,"nativeWindowTicket")==null,"配置读取和窗口票据已撤销");
            check(get(host,"catalystTransfer")==null,"催化剂窗口交接已撤销");
            check(Boolean.TRUE.equals(((java.util.concurrent.atomic.AtomicBoolean)get(host,"clientInputRevoked")).get()),"客户端输入许可已撤销");
            check(!host.remoteSession(),"退出后不再报告远程会话");
            check(get(host,"runtime")!=null,"后续集成服务端仍有全新运行器入口");
            Method publish=TaskRuntimeHost.class.getDeclaredMethod("publish",Object.class);publish.setAccessible(true);publish.invoke(host,new Object[]{null});
            Map<?,?> snapshot=host.snapshot();
            check("WAITING_WORLD".equals(snapshot.get("hostState")),"退出后发布WAITING_WORLD");
            check(Boolean.FALSE.equals(snapshot.get("remote")),"退出后状态不暴露远程能力");
            check(Boolean.FALSE.equals(snapshot.get("serialRouteRunning")),"退出后状态不暴露旧串行任务");
            System.out.println("TaskRuntimeHostRemoteLifecycleTest: "+checks+" checks passed");
        }finally{host.close();}
    }

    private static Object get(Object target,String name)throws Exception{
        Field field=TaskRuntimeHost.class.getDeclaredField(name);field.setAccessible(true);return field.get(target);
    }
    private static void set(Object target,String name,Object value)throws Exception{
        Field field=TaskRuntimeHost.class.getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
