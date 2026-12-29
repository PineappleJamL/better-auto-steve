package org.betterautosteve.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public final class NativeConfigurationWindowHostTest {
    private static int checks;
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    public static void main(String[] args)throws Exception {
        Path instance=Files.createTempDirectory(java.nio.file.Paths.get("build"),"test-instance-native-host-");
        Files.createFile(instance.resolve(".gtnhwalking-test-instance"));TaskRuntimeHost host=new TaskRuntimeHost(instance);
        try {
            check(!host.requestNativeConfigurationWindow(request("none"),1),"无租约不能开窗");
            Map<String,Object> state=new LinkedHashMap<String,Object>();state.put("hostState","READY");state.put("episode","episode");state.put("worldKey","world");state.put("playerUuid",PLAYER);state.put("dimension",0);
            set(host,"published",state);set(host,"publishedEpisode","episode");
            String token=host.beginConfiguration();check(token!=null,"配置租约建立");
            check(!host.requestNativeConfigurationWindow(request(token),1),"暂停ACK前不开窗");
            set(host,"configurationAcknowledged",token);
            check(!host.requestNativeConfigurationWindow(request(token),-1),"无效编辑代次拒绝");
            ConfigurationRead.Request accepted=request(token);
            check(host.requestNativeConfigurationWindow(accepted,7),"ACK后只排不可变请求");
            check(!host.requestNativeConfigurationWindow(request(token),8),"窗口请求不重叠");
            check(!host.requestConfigurationRead(request(token)),"窗口pending禁止另一读取");
            host.closeNativeConfigurationWindow("other");check(host.nativeConfigurationWindow("other")==null,"别的token不能取票据或关闭");
            host.closeNativeConfigurationWindow(token);service(host);
            NativeConfigurationWindow.Ticket ticket=host.nativeConfigurationWindow(token);
            check(ticket!=null&&ticket.request==accepted&&ticket.generation==7&&ticket.state==NativeConfigurationWindow.State.CLOSED&&ticket.windowId==0,"未open即取消不接触原生并确认同请求关闭");
            check(host.requestNativeConfigurationWindow(request(token),8),"关闭确认后可接受新显式窗口请求");
            host.endConfiguration(token);service(host);
            check(host.nativeConfigurationWindow(token).state==NativeConfigurationWindow.State.CLOSED,"结束租约取消未派发开窗");
            check(host.snapshot().get("runtime")==null,"测试没有执行运行任务或取放");
        }finally{host.close();}
        System.out.println("NativeConfigurationWindowHostTest: "+checks+" checks");
    }
    private static ConfigurationRead.Request request(String token){return new ConfigurationRead.Request(token,"world","episode",PLAYER,"snapshot",0,25,4,425,0,ConfigurationRead.Kind.FURNACE);}
    private static void service(Object host)throws Exception{Method method=host.getClass().getDeclaredMethod("serviceNativeConfigurationWindow");method.setAccessible(true);method.invoke(host);}
    private static void set(Object host,String name,Object value)throws Exception{Field field=host.getClass().getDeclaredField(name);field.setAccessible(true);field.set(host,value);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
