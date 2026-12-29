package org.betterautosteve.client;

import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.inventory.WorkbenchAdapter;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public final class ConfigurationReadHostTest {
    private static int checks;
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    public static void main(String[] args)throws Exception {
        Path base=Files.createTempDirectory(java.nio.file.Paths.get("build"),"configuration-read-host-");
        Path instance=Files.createDirectory(base.resolve("test-instance-read"));Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
        TaskRuntimeHost host=new TaskRuntimeHost(instance);
        try {
            check(!host.requestConfigurationRead(request("old",false)),"没有配置租约不能读取");
            check(host.configurationRead("old")==null,"未授权请求不能读任何结果");
            Actor actor=new Actor();Object world=new Object();actor.worldObj=world;
            set(host,"player",actor);set(host,"world",world);set(host,"owner",Thread.currentThread());set(host,"episode","episode");
            set(host,"publishedEpisode","episode");set(host,"hostState","READY");
            Class<?> files=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");
            Constructor<?> create=files.getDeclaredConstructor(Path.class,String.class);create.setAccessible(true);set(host,"ready",create.newInstance(instance,"world"));
            Map<String,Object> published=new LinkedHashMap<String,Object>();published.put("hostState","READY");published.put("episode","episode");
            published.put("worldKey","world");published.put("playerUuid",PLAYER);published.put("dimension",0);set(host,"published",published);
            final int[] reads={0},tables={0},mutations={0};final boolean[] changeDuringRead={false};final Object inventory=new Object();
            Class<?> access=Class.forName("org.betterautosteve.inventory.NearbyInventoryAdapter$Access");
            Constructor<?> item=NearbyInventoryAdapter.Item.class.getDeclaredConstructor(String.class,long.class,int.class);item.setAccessible(true);
            Object accessProxy=Proxy.newProxyInstance(access.getClassLoader(),new Class<?>[]{access},(proxy,method,values)->{
                switch(method.getName()){
                    case "inventory":return inventory;
                    case "stack":reads[0]++;if(changeDuringRead[0]&&reads[0]%27==14){actor.dimension=1;}return null;
                    case "item":return item.newInstance(null,0L,64);
                    case "limit":return 64;
                    default:mutations[0]++;throw new AssertionError("配置读取不能调用库存变更接口");
                }
            });
            Constructor<NearbyInventoryAdapter> adapter=NearbyInventoryAdapter.class.getDeclaredConstructor(access,String.class);adapter.setAccessible(true);
            set(host,"adapter",adapter.newInstance(accessProxy,"world"));
            Class<?> workAccess=Class.forName("org.betterautosteve.inventory.WorkbenchAdapter$Access");
            Object workProxy=Proxy.newProxyInstance(workAccess.getClassLoader(),new Class<?>[]{workAccess},(proxy,method,values)->{
                if(method.getName().equals("validate")){tables[0]++;return null;}mutations[0]++;throw new AssertionError("工作台配置只认证，不加工");
            });
            Constructor<WorkbenchAdapter> workbench=WorkbenchAdapter.class.getDeclaredConstructor(workAccess,String.class);workbench.setAccessible(true);
            set(host,"workbench",workbench.newInstance(workProxy,"world"));
            String token=host.beginConfiguration();check(token!=null,"有效世界创建配置租约");
            check(!host.requestConfigurationRead(request(token,false)),"暂停ACK前不能读取");
            check(host.configurationRead(token).error.contains("尚未确认"),"未就绪拒绝有明确反馈");
            service(host);check(host.configurationReady(token),"服务端暂停确认后可排队读取");
            ConfigurationRead.Request first=request(token,false);check(host.requestConfigurationRead(first),"配置专用读取受理");
            check(host.enqueueResume()==null,"配置读取不会放行普通任务命令");
            check(!host.requestConfigurationRead(request(token,false)),"专用单槽拒绝第二个请求");
            check(host.configurationRead(token).error.contains("已有配置读取"),"队列忙有明确错误");
            check(reads[0]==0&&tables[0]==0,"客户端排队不读取世界");
            service(host);
            ConfigurationRead.Result result=host.configurationRead(token);
            check(result.request==first&&result.error.isEmpty()&&result.slots.size()==27&&!result.workbenchValidated,"服务端完成只读单箱完整结果");
            check(reads[0]==27&&mutations[0]==0,"读取没有任何取放或加工动作");
            ConfigurationRead.Request table=request(token,true);check(host.requestConfigurationRead(table),"工作台认证可排队");service(host);
            result=host.configurationRead(token);check(result.request==table&&result.workbenchValidated&&result.slots.isEmpty()&&tables[0]==1,"工作台只认证站点，不伪造持久九格");
            set(table,"completedNanos",System.nanoTime()-6000000000L);result=host.configurationRead(token);
            check(result!=null&&result.error.contains("5秒")&&result.slots.isEmpty()&&!result.workbenchValidated,"客户端迟到消费时成功结果转为明确过期失败");
            published.put("dimension",1);check(host.configurationRead(token)==null,"当前发布身份改变时旧观察不继续展示");published.put("dimension",0);
            ConfigurationRead.Request expired=request(token,false);set(expired,"createdNanos",System.nanoTime()-6000000000L);
            check(!host.requestConfigurationRead(expired)&&host.configurationRead(token).error.contains("5秒"),"超时请求在排队前明确拒绝");
            ConfigurationRead.Request pending=request(token,false);check(host.requestConfigurationRead(pending),"可排队新请求");set(pending,"createdNanos",System.nanoTime()-6000000000L);service(host);
            check(host.configurationRead(token).error.isEmpty()&&reads[0]==54,"已受理队列长等待仍执行原请求，不按创建总时长拒绝");
            check(host.requestConfigurationRead(request(token,false)),"身份变化场景排队");actor.dimension=1;service(host);
            check(host.configurationRead(token).error.contains("真实玩家")&&reads[0]==54,"实际玩家维度变化不能借旧发布身份读取");actor.dimension=0;
            check(host.requestConfigurationRead(request(token,false)),"读取中变化场景排队");changeDuringRead[0]=true;service(host);
            result=host.configurationRead(token);check(result.error.contains("真实玩家")&&result.slots.isEmpty()&&reads[0]==81,"读取过程中真实玩家变化，丢弃全部槽位而非发布部分成功");
            changeDuringRead[0]=false;actor.dimension=0;
            check(host.requestConfigurationRead(request(token,false)),"退出场景排队");check(host.endConfiguration(token),"正常退出受理");
            check(host.configurationRead(token)==null&&get(host,"configurationReadPending")==null,"退出立即清未执行读取和结果");service(host);
            check(reads[0]==81&&mutations[0]==0,"退出后不再执行已清读取");
            String next=host.beginConfiguration();service(host);check(next!=null&&!next.equals(token),"新配置租约独立");
            check(host.configurationRead(token)==null&&!host.requestConfigurationRead(request(token,false)),"旧token不能读取或覆盖新租约结果");
            check(host.requestConfigurationRead(request(next,false)),"关闭场景读取排队");host.close();
            check(host.configurationRead(next)==null&&get(host,"configurationReadPending")==null,"关闭清专用队列及结果");
        }finally{host.close();}
        capabilityReplacement(false);
        capabilityReplacement(true);
        System.out.println("ConfigurationReadHostTest: "+checks+" checks");
    }
    private static void capabilityReplacement(boolean replaceBlock)throws Exception {
        Path base=Files.createTempDirectory(java.nio.file.Paths.get("build"),"configuration-capability-host-");
        Path instance=Files.createDirectory(base.resolve("test-instance-read"));Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
        try(TaskRuntimeHost host=new TaskRuntimeHost(instance)){
            Actor actor=new Actor();CapabilityWorld world=new CapabilityWorld();actor.worldObj=world;
            set(host,"player",actor);set(host,"world",world);set(host,"owner",Thread.currentThread());set(host,"episode","episode");
            set(host,"publishedEpisode","episode");set(host,"hostState","READY");
            Class<?> files=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");
            Constructor<?> create=files.getDeclaredConstructor(Path.class,String.class);create.setAccessible(true);set(host,"ready",create.newInstance(instance,"world"));
            Map<String,Object> published=new LinkedHashMap<>();published.put("hostState","READY");published.put("episode","episode");
            published.put("worldKey","world");published.put("playerUuid",PLAYER);published.put("dimension",0);set(host,"published",published);
            Class<?> inventoryAccess=Class.forName("org.betterautosteve.inventory.NearbyInventoryAdapter$Access");
            Object unused=Proxy.newProxyInstance(inventoryAccess.getClassLoader(),new Class<?>[]{inventoryAccess},(proxy,method,values)->{throw new AssertionError("能力替身不调用物流适配器");});
            Constructor<NearbyInventoryAdapter> inventoryAdapter=NearbyInventoryAdapter.class.getDeclaredConstructor(inventoryAccess,String.class);inventoryAdapter.setAccessible(true);
            set(host,"adapter",inventoryAdapter.newInstance(unused,"world"));
            String token=host.beginConfiguration();service(host);
            ConfigurationRead.Request request=new ConfigurationRead.Request(token,"world","episode",PLAYER,"snapshot",0,1,4,2,0,ConfigurationRead.Kind.CAPABILITIES,0);
            check(host.requestConfigurationRead(request),"能力分片受理当前对象");
            final int[] calls={0};
            ConfigurationRead.Access access=new ConfigurationRead.Access(){
                public java.util.List<NearbyInventoryAdapter.Observation> chest(org.betterautosteve.task.TaskConfiguration.Endpoint endpoint){throw new AssertionError("能力检查不搬运");}
                public void workbench(org.betterautosteve.task.TaskConfiguration.Endpoint endpoint){calls[0]++;}
                public org.betterautosteve.inventory.FurnaceReader.Observation furnace(org.betterautosteve.task.TaskConfiguration.Endpoint endpoint){throw new AssertionError("能力检查不读熔炉事实");}
                public ConfigurationRead.InventoryLayout inventory(org.betterautosteve.task.TaskConfiguration.Endpoint endpoint){
                    calls[0]++;return new ConfigurationRead.InventoryLayout(java.util.Collections.emptyList(),java.util.Collections.emptyList());
                }
                public org.betterautosteve.inventory.GenericFluidPort.Observation fluid(org.betterautosteve.inventory.GenericFluidPort.Address address){calls[0]++;return null;}
            };
            // 使用真实Host发布流程，替身仅提供能力回调，以便精确控制两片间的物理对象替换。
            set(host,"configurationReader",ConfigurationRead.beginRead(request,access));
            set(host,"configurationReaderPlayer",actor);set(host,"configurationReaderWorld",world);
            set(host,"configurationReaderTile",world.tile);set(host,"configurationReaderBlock",world.block);
            service(host);
            ConfigurationRead.Result first=host.configurationRead(token);
            check(first==null&&calls[0]==1,"首片能力结果保留在途，完整前不发布："+(first==null?"null":first.error)+" calls="+calls[0]);
            if(replaceBlock){world.block=new Object();}else{world.tile=new Object();}
            service(host);ConfigurationRead.Result result=host.configurationRead(token);
            check(result!=null&&result.request==request&&result.error.contains("目标方块已变化")&&result.capabilities.isEmpty()
                    &&result.inventorySlots.isEmpty()&&result.fluid==null,"物理对象替换后丢弃整份能力，不能拼接新旧结果");
            check(calls[0]==1&&get(host,"configurationReadPending")==null&&get(host,"configurationReader")==null,
                    "替换在下一能力调用前停止并清除在途读取");
        }
    }
    public static final class CapabilityWorld {
        Object tile=new Object(),block=new Object();
        public boolean blockExists(int x,int y,int z){return true;}
        public Object getTileEntity(int x,int y,int z){return tile;}
        public Object getBlock(int x,int y,int z){return block;}
    }
    public static final class Actor { public Object worldObj;public int dimension;public UUID getUniqueID(){return UUID.fromString(PLAYER);} }
    private static ConfigurationRead.Request request(String token,boolean table){return new ConfigurationRead.Request(token,"world","episode",PLAYER,"snapshot",0,1,4,2,0,table);}
    private static void service(TaskRuntimeHost host)throws Exception{Method method=TaskRuntimeHost.class.getDeclaredMethod("serviceConfiguration");method.setAccessible(true);method.invoke(host);}
    private static Object get(Object owner,String name)throws Exception{Field field=owner.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(owner);}
    private static void set(Object owner,String name,Object value)throws Exception{Field field=owner.getClass().getDeclaredField(name);field.setAccessible(true);field.set(owner,value);}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
