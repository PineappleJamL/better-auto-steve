package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import java.util.Collections;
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
            exerciseRemoteTicks(host);
            System.out.println("TaskRuntimeHostRemoteLifecycleTest: "+checks+" checks passed");
        }finally{host.close();}
    }

    private static void exerciseRemoteTicks(TaskRuntimeHost host)throws Exception{
        Client client=new Client();
        Method tick=TaskRuntimeHost.class.getDeclaredMethod("serviceRemoteClient",Object.class);
        tick.setAccessible(true);
        tick.invoke(host,client);
        Map<String,Object> snapshot=host.snapshot();
        String episode=(String)snapshot.get("episode");
        check(host.remoteSession()&&episode!=null&&Boolean.TRUE.equals(snapshot.get("defaultContainerReady")),"通过发行版别名识别远程会话与默认容器");
        String world=(String)snapshot.get("worldKey"),uuid=client.field_71439_g.id.toString();
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","plate",1,1,Collections.singletonMap("iron",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("plan",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute route=new SerialRoute(world,uuid,0,Collections.emptyList()).withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
        check(RemoteProtocolClient.waiting()
                &&RemoteProtocolClient.status().equals(TaskControlClient.serialStartReason(route,snapshot,null,plan)),
                "握手未完成时，开始入口应显示等待原因");
        String token=host.beginTreeConfiguration();
        tick.invoke(host,client);
        check(token!=null&&host.configurationReady(token),"远程 tick 应确认配置接管");
        check(host.endConfiguration(token),"配置可退出");
        tick.invoke(host,client);
        check(host.snapshot().get("configurationToken")==null,"配置结束应释放租约");
        for(int i=0;i<101;i++){tick.invoke(host,client);}
        check(!RemoteProtocolClient.ready()&&!RemoteProtocolClient.waiting()&&!RemoteProtocolClient.status().isEmpty(),
                "联机未装服务端时握手应结束并说明原因");
        String key=(String)snapshot.get("worldKey");
        Player player=client.field_71439_g;
        Field protocol=RemoteProtocolClient.class.getDeclaredField("state");protocol.setAccessible(true);
        for(boolean dual:new boolean[]{false,true}){
            protocol.setInt(null,dual?1:2);
            if(!dual){
                check(RemoteProtocolClient.status().equals(TaskControlClient.directReason(null,null,snapshot,true,"")),
                        "未安装服务端时，未配置的合成树同样提示联机限制");
            }
            for(boolean task:new boolean[]{false,true}){
                Object placeholder=new Object();
                player.openContainer=placeholder;
                String entry=host.requestTreeEntry(key,episode,player.id.toString(),0,null,placeholder,task);
                if(task&&!dual){
                    check(entry==null&&player.openContainer==placeholder,"未握手不得为启动任务交还占位容器");
                    player.openContainer=player.inventoryContainer;
                    continue;
                }
                tick.invoke(host,client);
                check("CLIENT_CLOSE".equals(host.treeContainerCloseStatus(entry).get("state"))
                        &&Boolean.FALSE.equals(host.snapshot().get("defaultContainerReady")),"本树占位可交接，不能提前执行");
                player.openContainer=player.inventoryContainer;
                if(task){
                    tick.invoke(host,client);
                    check("READY".equals(host.treeContainerCloseStatus(entry).get("state")),"后续联机 tick 确认真实默认容器");
                    host.cancelTreeContainerClose(entry);
                }else{
                    String lease=host.beginTreeConfiguration();tick.invoke(host,client);
                    check(host.configurationReady(lease),"归还占位后联机配置可用");
                    host.endConfiguration(lease);tick.invoke(host,client);
                }
            }
        }
        player.openContainer=new Object();
        String stale=host.requestTreeEntry(key,episode,player.id.toString(),0,null,player.openContainer,false);
        player.openContainer=new Object();tick.invoke(host,client);
        check("REJECTED".equals(host.treeContainerCloseStatus(stale).get("state")),"外来占位不可借用关闭请求");
        player.openContainer=player.inventoryContainer;
        String handoff=host.requestTreeContainerClose((String)snapshot.get("worldKey"),episode,client.field_71439_g.id.toString(),0);
        client.field_71439_g.openContainer=new Object();
        tick.invoke(host,client);
        check(handoff!=null&&"WAITING".equals(host.treeContainerCloseStatus(handoff).get("state")),"远程原窗口未关不能启动");
        client.field_71439_g.openContainer=client.field_71439_g.inventoryContainer;
        tick.invoke(host,client);
        check("READY".equals(host.treeContainerCloseStatus(handoff).get("state")),"远程默认窗口确认后才允许交接");
        StationBindings wrong=StationBindings.empty(plan,world,episode,uuid,1);
        protocol.setInt(null,2);
        try{
            host.enqueueSerialStartAfterHandoff(plan,route,wrong,episode,Collections.emptyList());
            throw new AssertionError("失去双端协议后仍准许排队");
        }catch(IllegalStateException rejected){
            check(rejected.getMessage().equals(RemoteProtocolClient.status()),"旧窗口许可不能跳过双端握手");
        }
        protocol.setInt(null,1);
        check(host.requestTreeContainerClose(world,episode,uuid,0)!=null,"协议失效后不能继续借用旧许可");
        tick.invoke(host,client);
        String delayed=host.enqueueSerialStartAfterHandoff(plan,route,wrong,episode,Collections.emptyList());
        protocol.setInt(null,2);
        tick.invoke(host,client);
        check(delayed!=null&&delayed.equals(host.snapshot().get("completedCommandId"))
                &&!Boolean.TRUE.equals(host.snapshot().get("serialRouteRunning"))
                &&String.valueOf(host.snapshot().get("commandError")).endsWith(RemoteProtocolClient.status()),
                "已排队的启动命令执行前须重新核实双端能力");
        protocol.setInt(null,1);
        check(host.requestTreeContainerClose(world,episode,uuid,0)!=null,"重新授权后确认窗口");
        tick.invoke(host,client);
        String start=host.enqueueSerialStartAfterHandoff(plan,route,wrong,episode,Collections.emptyList());
        tick.invoke(host,client);
        check(start!=null&&start.equals(host.snapshot().get("completedCommandId"))&&Boolean.TRUE.equals(host.snapshot().get("serialRouteRunning")),
                "交接后必须消费联机启动命令，输入许可前不做链核验");
        Object runId=host.snapshot().get("serialSupplyRunId");
        host.confirmSerialInputLock(episode,"过期的运行号",true);
        tick.invoke(host,client);
        check(Boolean.TRUE.equals(host.snapshot().get("serialRouteRunning")),"旧轮输入许可不可推进新任务");
        host.confirmSerialInputLock(episode,runId,true);
        for(int i=0;i<8&&Boolean.TRUE.equals(host.snapshot().get("serialRouteRunning"));i++){tick.invoke(host,client);}
        Object summary=host.snapshot().get("serialRoute");
        check(summary instanceof Map<?,?>&&"BLOCKED".equals(((Map<?,?>)summary).get("phase"))&&host.remoteSession(),
                "获授权后错误维度的仓储应终止本轮，服务器入口仍可用");
        tick.invoke(host,client);
        check(summary.equals(host.snapshot().get("serialRoute")),"失败后不重发");
        check(host.enqueueResume()==null,"联机不消费单人运行器的旧命令");
        String pause=host.enqueuePause();
        tick.invoke(host,client);
        check(pause!=null&&pause.equals(host.snapshot().get("completedCommandId"))&&"".equals(host.snapshot().get("commandError")),"正常队列的暂停也必须执行");
        String again=host.requestTreeContainerClose(world,episode,uuid,0);
        tick.invoke(host,client);
        check("READY".equals(host.treeContainerCloseStatus(again).get("state")),"重试时原容器交接就绪");
        host.enqueueSerialStartAfterHandoff(plan,route,null,episode,Collections.emptyList());
        tick.invoke(host,client);
        check(Boolean.TRUE.equals(host.snapshot().get("serialRouteRunning")),"双端协议就绪可启用新任务");
        Object remote=get(host,"remoteRun");
        Object catalog=get(get(remote,"chain"),"catalog");
        Path stations=host.stationDirectory(world);
        check(stations.equals(get(catalog,"folder")),"联机实际启动必须使用当前世界与单人共用的站点目录");
        check(stations.resolveSibling("remote-"+((RemoteRun)remote).id+".jsonl").equals(get(remote,"journal")),
                "审计日志仍留在运行目录，不能混入配置或误读旧任务");
        protocol.setInt(null,2);
        tick.invoke(host,client);
        check(!Boolean.TRUE.equals(host.snapshot().get("serialRouteRunning"))&&host.remoteSession(),
                "等待输入许可期间握手失效也要暂停，配置入口仍可用");
        protocol.setInt(null,1);
        tick.invoke(host,client);
        check(!Boolean.TRUE.equals(host.snapshot().get("serialRouteRunning")),"协议恢复不得自动续跑");
        token=host.beginConfiguration();
        client.field_71439_g.dimension=1;
        tick.invoke(host,client);
        check(!episode.equals(host.snapshot().get("episode"))&&!host.endConfiguration(token),"切维度不得继承旧授权");
        episode=(String)host.snapshot().get("episode");
        client.field_71441_e=null;
        tick.invoke(host,client);
        check(!host.remoteSession()&&"WAITING_WORLD".equals(host.snapshot().get("hostState")),"断线后撤销远程上下文");
        client.field_71441_e=client.field_71439_g.worldObj;
        tick.invoke(host,client);
        check(host.remoteSession()&&!episode.equals(host.snapshot().get("episode")),"同服重连也要新建代次");
        client.single=true;
        tick.invoke(host,client);
        check(!host.remoteSession()&&host.snapshot().get("episode")==null,"返回单人时撤销远程会话");
        Server integrated=new Server();
        set(host,"server",integrated);
        Object retained=get(host,"runtime");
        client.single=false;client.field_71441_e=null;
        tick.invoke(host,client);
        check(get(host,"server")==integrated&&get(host,"runtime")==retained,"菜单过渡期不得释放单人世界引用");
        client.field_71441_e=client.field_71439_g.worldObj;
        tick.invoke(host,client);
        check(get(host,"server")==integrated&&get(host,"runtime")==retained&&!host.remoteSession(),"单人服务端未停时禁止远程接管");
        integrated.stopped=true;
        tick.invoke(host,client);
        check(host.remoteSession()&&get(host,"runtime")!=retained,"单人服务端停止排空后启用新远程运行器");
    }
    public static final class Server{
        boolean stopped;
        public boolean func_71241_aa(){return stopped;}
    }
    public static final class Client{
        final Player field_71439_g=new Player();
        Object field_71441_e=field_71439_g.worldObj;
        String field_78845_b="127.0.0.1:25565";
        boolean single;
        public boolean func_71356_B(){return single;}
        public Object func_147114_u(){return this;}
        public Object func_147104_D(){return this;}
    }
    public static final class Player{
        final java.util.UUID id=java.util.UUID.randomUUID();
        final Object worldObj=new Object(),inventoryContainer=this,inventory=this;
        Object openContainer=inventoryContainer,itemStack;
        final java.util.Set<Object> dragSlots=java.util.Collections.emptySet();
        int dragEvent,dimension;
        double posX,posY,posZ,rotationYaw,rotationPitch;
        public java.util.UUID func_110124_au(){return id;}
    }
    private static Object get(Object target,String name)throws Exception{
        Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);
    }
    private static void set(Object target,String name,Object value)throws Exception{
        Field field=TaskRuntimeHost.class.getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
