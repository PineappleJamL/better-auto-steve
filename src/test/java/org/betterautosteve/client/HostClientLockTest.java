package org.betterautosteve.client;

import cpw.mods.fml.common.gameevent.TickEvent;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;

/** 模拟服务端联合搬运持锁，客户端正常帧、遮罩确认和Esc不能等待该事务。 */
public final class HostClientLockTest {
    private static int checks;
    private HostClientLockTest() { }
    public static void main(String[] args)throws Exception {
        List<String> failures=new ArrayList<String>();
        for(String operation:new String[]{"clientTick","confirm","revoke","pause"}){
            Path parent=Files.createTempDirectory(Paths.get("build"),"host-client-lock-");
            Path instance=Files.createDirectory(parent.resolve("test-instance-client-lock"));
            Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
            try(TaskRuntimeHost host=new TaskRuntimeHost(instance)){
                set(host,"publishedEpisode","episode");
                set(host,"serialSupplyRunId","run");
                set(host,"published",java.util.Collections.singletonMap("serialRouteRunning",true));
                TickEvent.ClientTickEvent tick=new TickEvent.ClientTickEvent(TickEvent.Phase.START);
                // 首次构造会初始化Forge事件元数据，不计作服务端锁等待。
                host.clientTick(tick);
                Object lock=get(host,"walkLock");CountDownLatch held=new CountDownLatch(1),release=new CountDownLatch(1),done=new CountDownLatch(1);
                AtomicReference<Throwable> error=new AtomicReference<Throwable>();
                AtomicLong operationNs=new AtomicLong();
                Thread server=new Thread(()->hold(lock,held,release),"test-transfer-owner");server.start();
                if(!held.await(2,TimeUnit.SECONDS)){throw new AssertionError("测试服务端未持锁");}
                Thread client=new Thread(()->{
                    long started=System.nanoTime();
                    try{
                        if("clientTick".equals(operation)){host.clientTick(tick);}
                        if("confirm".equals(operation)){host.confirmSerialInputLock("episode","run",true);}
                        if("revoke".equals(operation)){host.confirmSerialInputLock("episode","run",false);host.confirmSerialInputLock("episode","run",true);}
                        if("pause".equals(operation)){if(host.enqueuePause()==null){throw new AssertionError("忙碌时Esc仍须受理");}}
                    }catch(Throwable failure){error.set(failure);}finally{operationNs.set(System.nanoTime()-started);done.countDown();}
                },"test-client-frame");client.start();
                boolean nonblocking=done.await(500,TimeUnit.MILLISECONDS);
                release.countDown();server.join(2000);client.join(2000);
                System.out.println("Host client lock operation="+operation+"; clientOperationNs="+operationNs.get()+"; returnedWhileServerHeld="+nonblocking);
                if(error.get()!=null){throw new AssertionError(error.get());}
                if(!nonblocking){failures.add(operation+" 等待服务端事务锁");}checks++;
                if("revoke".equals(operation)){
                    if(!"episode".equals(((AtomicReference<?>)get(host,"serialInputRevoked")).get())){throw new AssertionError("active不能覆盖先前停止");}checks++;
                }
            }
        }
        if(!failures.isEmpty()){throw new AssertionError(String.join("; ",failures));}
        System.out.println("HostClientLockTest: "+checks+" checks passed (synthetic lock contention only)");
    }
    private static void hold(Object lock,CountDownLatch held,CountDownLatch release){
        if(lock instanceof Lock){((Lock)lock).lock();try{held.countDown();await(release);}finally{((Lock)lock).unlock();}}
        else{synchronized(lock){held.countDown();await(release);}}
    }
    private static void await(CountDownLatch release){try{release.await(2,TimeUnit.SECONDS);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}}
    private static Object get(Object target,String name)throws Exception{Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);}
    private static void set(Object target,String name,Object value)throws Exception{Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
}
