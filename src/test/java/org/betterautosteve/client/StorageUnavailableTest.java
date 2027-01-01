package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.InvalidStorageException;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.inventory.ReadBudgetExceededException;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 区分确定失效与暂时无法核实的来源，不能当作库存，更不能掩盖接管、权限或写入异常。 */
public final class StorageUnavailableTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001",WATER="5:water:null";
    private static final Endpoint A=Endpoint.inventory("world",0,5,4,0,2,0,1);
    private static final Endpoint B=Endpoint.inventory("world",0,8,4,0,2,0,1);
    private final SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
    private int reads,release;
    private StorageUnavailableTest()throws Exception { }
    public static void main(String[] args)throws Exception {
        for(String mode:Arrays.asList("blocked-step","blocked-space","guard-manual","guard-budget","guard-world","guard-permission",
                "guard-recheck","guard-release","guard-owned","guard-machine","guard-stale","guard-config",
                "absent","walk","invalid-height","blocked-unloaded","tank","tank-walk","tank-take","tank-unloaded",
                "double","machine","take","prepare","short","manual","budget","permission","write","preflight","remote","remote-short","remote-unknown",
                "tank-survey","tank-survey-short","tank-survey-unknown","tank-remote")){
            new StorageUnavailableTest().run(mode);
        }
        System.out.println("StorageUnavailableTest passed");
    }

    private void run(String mode)throws Exception {
        boolean tank=mode.startsWith("tank");
        boolean survey=mode.startsWith("tank-survey");
        boolean remote=mode.startsWith("remote")||mode.equals("tank-remote")||survey;
        boolean unknown=mode.endsWith("-unknown");
        boolean shortage=mode.endsWith("-short")||unknown;
        boolean child=mode.equals("take")||mode.equals("write")||mode.equals("prepare");
        ExecutionPlan.Node root=new ExecutionPlan.Node(0,"press","plate",tank?1:2,1,
                tank?Collections.emptyMap():Collections.singletonMap("ore",1L),
                Collections.emptyMap(),tank?Collections.singletonMap(WATER,1000L):Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("plate",Collections.singletonList(root),Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.emptyList())
                .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0);
        if(tank){
            saved=saved.putFluidPort(0,Role.SOURCE,WATER,new Address("world",0,A.x,4,0,1))
                    .putFluidPort(0,Role.SOURCE,WATER,new Address("world",0,B.x,4,0,1));
            access.realFluid=true;access.fluidTotals=Collections.emptyMap();access.fluidByPort=new LinkedHashMap<>();
            access.fluidByPort.put(A.x,2000);access.fluidByPort.put(B.x,2000);
            access.combinationCarriers=true;
            access.bag.set(2,new Stack("empty",1,64,64));access.carrierCapacities.put(2,1000);
        }
        if(tank||mode.equals("machine")){
            Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
            Address input=new Address("world",0,11,4,0,1);
            Endpoint output=Endpoint.inventory("world",0,12,4,0,2,1,1);
            limits.put(SerialRecipeConfiguration.itemKey(output,"plate"),SerialRecipeConfiguration.Capacity.item(64,64));
            if(tank){limits.put(SerialRecipeConfiguration.fluidKey(input,WATER),SerialRecipeConfiguration.Capacity.fluid(4000));}
            else{limits.put(SerialRecipeConfiguration.itemKey(B,"ore"),SerialRecipeConfiguration.Capacity.item(64,64));}
            route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                    tank?new SerialRoute.Node("in",SerialRoute.Kind.FLUID_INPUT,WATER,1000,null,input):
                            new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"ore",1,B,null),
                    new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,output,null)))
                    .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                            new SerialRecipeConfiguration.Group(0,"press",Arrays.asList("in","out"),limits))));
        }else{
            saved=saved.putStorageContainer(A,2).putStorageContainer(B,2);
            // 本组验证到站失败后的处理。若 B 可以远读且已满足目标，本来就不应前往 A。
            access.deniedStores.addAll(Arrays.asList(A.x,B.x));
            if(!mode.equals("short")){access.values.put(B.physicalSlotId(),new Stack("plate",2,64,64));}
            if(child||mode.equals("guard-recheck")){access.values.put(A.physicalSlotId(),new Stack("plate",2,64,64));}
        }
        if(remote){
            access.remoteMachines=true;
            access.deniedStores.clear();
            if(shortage){access.values.clear();access.fluidByPort=Collections.emptyMap();}
            if(survey&&!shortage){access.storedLiquids.put(B.x,WATER);}
        }
        access.autoProduce=false;access.delayWalk=true;
        SerialRouteWorldPort.Access wrapped=(SerialRouteWorldPort.Access)Proxy.newProxyInstance(
                getClass().getClassLoader(),new Class<?>[]{SerialRouteWorldPort.Access.class},(proxy,method,args)->{
                    String name=method.getName();
                    if(remote&&!unknown&&"reach".equals(name)&&((Endpoint)args[0]).x==A.x){
                        throw new AssertionError("已确定失效的位置不应再前往 "+mode);
                    }
                    if(remote&&"pollRemoteSourceSlots".equals(name)&&((Endpoint)((List<?>)args[0]).get(0)).x==A.x){
                        reads++;
                        if(unknown){throw new org.betterautosteve.inventory.InventoryLogisticsAdapter.RemoteStockUnavailableException("未加载");}
                        throw new InvalidStorageException("原位置已无库存方块");
                    }
                    if(survey&&"remoteStoredFluids".equals(name)&&((Address)args[0]).x==A.x){
                        reads++;
                        if(unknown){throw new ReflectiveOperationException("流体站点未加载");}
                        return null;
                    }
                    if(mode.equals("tank-remote")&&"remoteFluid".equals(name)&&((Address)args[0]).x==A.x){
                        reads++;throw new InvalidStorageException("站点没有正规IFluidHandler能力");
                    }
                    if("releaseStorageWalk".equals(name)){
                        if(mode.equals("guard-release")){throw new IllegalStateException("仓储导航未确认释放，停止本轮");}
                        release++;access.walk=null;return null;
                    }
                    if("reach".equals(name)&&((Endpoint)args[0]).x==A.x){
                        if(mode.equals("invalid-height")){throw new IllegalArgumentException("巡回站点超出有效楼层范围");}
                        if(access.walk!=null&&access.sequence>=access.arrivalTick){
                            if(mode.equals("blocked-unloaded")){throw new IllegalStateException("真实步行停止：前方区块尚未加载，导航暂停；站点=5");}
                            if(mode.equals("blocked-step")){throw new IllegalStateException("真实步行停止：台阶两格内没有安全移动方向；站点=5");}
                            if(mode.equals("blocked-space")){throw new IllegalStateException("真实步行停止：当前移动方向缺少安全实体空间；站点=5");}
                            if(mode.equals("guard-world")){throw new IllegalStateException("导航世界代次变化");}
                            if(mode.equals("guard-config")){throw new IllegalArgumentException("配方节点 0：缺少绑定");}
                            if(mode.equals("walk")||mode.equals("tank-walk")||mode.equals("guard-release")
                                    ||mode.equals("guard-machine")||mode.equals("guard-stale")||mode.equals("guard-owned")){throw new IllegalStateException("真实步行停止：java.lang.IllegalStateException: 有界工作区内没有安全通路或可用电梯；站点=5");}
                            if(mode.equals("manual")||mode.equals("guard-manual")){throw new IllegalStateException("真实步行停止：玩家手动改变视角，停止自动移动");}
                        }
                    }
                    if(mode.equals("machine")&&"reach".equals(name)&&((Endpoint)args[0]).x==12){
                        throw new IllegalStateException("真实步行停止：未接近下一站点");
                    }
                    if(mode.equals("guard-recheck")&&"pollCraftStockAllowed".equals(name)){
                        throw new InvalidStorageException("站点没有正规IInventory能力");
                    }
                    if(!mode.equals("guard-recheck")&&"pollSourceSlots".equals(name)&&((Endpoint)((List<?>)args[0]).get(0)).x==A.x){
                        reads++;
                        if(unknown){throw new ReflectiveOperationException("通用库存站点未加载");}
                        if(mode.equals("double")){throw new InvalidStorageException("原版双箱已拆除或连接已改变");}
                        if(mode.equals("budget")||mode.equals("guard-budget")){throw new ReadBudgetExceededException("读取预算已用尽");}
                        if(mode.equals("permission")||mode.equals("guard-permission")){throw new ReflectiveOperationException("分片库存上下文或权限变化");}
                        if(!child||mode.equals("take")&&args[1]!=null){throw new InvalidStorageException("站点没有正规IInventory能力");}
                    }
                    if("pollFluid".equals(name)&&((Address)args[0]).x==A.x){
                        reads++;
                        if(mode.equals("tank-unloaded")){throw new ReflectiveOperationException("流体站点未加载");}
                        if(!mode.equals("tank-take")||reads>1){throw new InvalidStorageException("站点没有正规IFluidHandler能力");}
                    }
                    if("pollAllowed".equals(name)&&mode.equals("prepare")&&((TransferIntent)args[0]).source.x==A.x){
                        throw new ReflectiveOperationException("站点没有正规IInventory能力");
                    }
                    if("pollTransfer".equals(name)&&mode.equals("write")){throw new ReflectiveOperationException("站点没有正规IInventory能力");}
                    try{return method.invoke(access,args);}catch(InvocationTargetException error){throw error.getCause();}
                });
        SerialRouteWorldPort port=new SerialRouteWorldPort(wrapped,()->access.sequence,route,plan,"episode",saved,
                child?SerialRouteRun.Missing.preflight("plate",false,2,2):null);
        ChainStorage storage=new ChainStorage(Collections.singletonList(saved),survey);
        if(!mode.equals("guard-machine")&&!mode.equals("guard-stale")&&!mode.equals("guard-owned")){port.useStorage(storage);}
        if(mode.startsWith("guard-")){
            checkChainGuard(mode,port,route,plan,saved);
            return;
        }
        if(remote){
            ChainStock ledger=new ChainStock();
            SerialRecipePlan.Result result=null;
            for(int i=0;i<150&&result==null;i++){
                access.sequence++;
                try{result=port.pollPreflight(ledger,Collections.emptyMap());}
                catch(ReflectiveOperationException failure){if(!port.skipUnavailablePreflight(failure)){throw failure;}}
            }
            if(result==null){throw new AssertionError("未结束预检 "+mode);}
            ChainPreflight.Scan scan=ChainPreflight.Scan.read(new ChainPreflight.Job("main",plan,route,null,saved,null),port,result);
            if(unknown){
                if(scan.problems.isEmpty()||!scan.skippedStores.isEmpty()||!scan.needs.isEmpty()){
                    throw new AssertionError("未知读数被误报为失效或缺料 "+mode);
                }
            }else{
                if(!scan.problems.isEmpty()||scan.needs.isEmpty()==shortage||reads!=1||scan.skippedStores.size()!=1
                        ||!scan.skippedStores.iterator().next().contains("(5,4,0)")||!access.actions.isEmpty()){
                    throw new AssertionError(mode+" needs="+scan.needs.size()+" problems="+scan.problems.size()
                            +" reads="+reads+" skipped="+scan.skippedStores);
                }
                storage.retryStorage(A);
                if(!tank&&!storage.skipped(A)){throw new AssertionError("腾位重试不应重新访问失效仓储");}
                ChainStorage next=new ChainStorage(Collections.singletonList(saved),survey);
                if(!next.skippedStores().isEmpty()||next.skipped(A)||survey&&next.nextTank()==null){
                    throw new AssertionError("新任务应重新核验原配置");
                }
            }
            return;
        }
        if(mode.equals("preflight")){
            port.monitor.observed("plate",false,10);
            ChainStock ledger=new ChainStock();
            for(int i=0;i<100;i++){
                access.sequence++;
                if(port.pollPreflight(ledger,Collections.emptyMap())!=null){break;}
            }
            if(!storage.skipped(A)||reads!=1){throw new AssertionError("预检未记录失效仓储");}
            if(!port.preflightProblems().isEmpty()||port.uncertainPreflight("plate",false)){
                throw new AssertionError("失效仓储不应阻断其余库存或隐藏缺料 "+port.preflightProblems());
            }
            if(port.monitor.snapshot().rows.get(0).stock!=10){throw new AssertionError("跳过未知仓，不能覆盖原全量盘点");}
            port.resetPreflight();
        }
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int i=0;i<300&&run.running()&&run.missing()==null&&access.filledSlots.isEmpty();i++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;run.tick();
        }
        String phase=String.valueOf(run.status().get("phase"));
        if(Arrays.asList("manual","permission","budget","write","machine").contains(mode)){
            check("BLOCKED".equals(phase)&&release==0&&access.actions.isEmpty(),mode,run);
        }else if(mode.equals("short")){
            check(run.missing()!=null&&access.actions.isEmpty()&&reads==1&&storage.skipped(A),mode,run);
        }else if(tank){
            check(access.fluidAmount==1000&&access.fluidByPort.get(A.x)==2000&&access.fluidByPort.get(B.x)==1000
                    &&storage.skipped(saved.fluidBindings.get(0)),mode+" reads="+reads+" "+access.fluidByPort,run);
        }else{
            check("COMPLETED".equals(phase),mode,run);
            if(mode.equals("walk")||mode.startsWith("blocked-")){check(release==1&&reads==0,mode,run);}
            if(mode.equals("preflight")){check(reads==1,mode,run);}
            if(mode.equals("take")||mode.equals("prepare")){check(access.actions.equals(Collections.singletonList("TAKE"))
                    &&access.values.get(A.physicalSlotId()).count==2&&access.values.get(B.physicalSlotId()).count==0,mode,run);}
        }
    }
    private void checkChainGuard(String mode,SerialRouteWorldPort port,SerialRoute route,ExecutionPlan plan,StationBindings saved)throws Exception {
        Path base=Files.createTempDirectory(java.nio.file.Paths.get("build"),"storage-guard-");
        Path instance=Files.createDirectory(base.resolve("test-instance-host"));
        Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
        try(TaskRuntimeHost host=new TaskRuntimeHost(instance)){
            field(host,"serialMainRoute").set(host,route);
            field(host,"serialMainPlan").set(host,plan);
            field(host,"serialPort").set(host,port);
            field(host,"episode").set(host,"episode");
            field(host,"clientMovementOwned").set(host,mode.equals("guard-owned"));
            if(mode.equals("guard-machine")||mode.equals("guard-stale")){
                Field walk=field(host,"walkRequest"),feedback=field(host,"walkFeedback");
                // 带工作区原点和仅含站点范围的两版请求共用同一套导航释放断言。
                java.lang.reflect.Constructor<?> request;
                List<int[]> goals=Collections.singletonList(new int[]{0,4,0});
                try{
                    request=walk.getType().getDeclaredConstructor(
                            String.class,int.class,List.class,String.class,double.class,double.class);
                }catch(NoSuchMethodException legacy){
                    request=walk.getType().getDeclaredConstructor(String.class,int.class,List.class,String.class);
                }
                request.setAccessible(true);
                Object current=request.getParameterCount()==4?request.newInstance("episode",0,goals,"station")
                        :request.newInstance("episode",0,goals,"station",0.0,0.0);
                walk.set(host,current);
                ((java.util.concurrent.atomic.AtomicBoolean)field(host,"clientInputRevoked").get(host)).set(false);
                Map<String,Object> status=new LinkedHashMap<>();
                status.put("phase","BLOCKED");status.put("ownsForward",false);
                java.lang.reflect.Constructor<?> reply=feedback.getType().getDeclaredConstructor(String.class,Map.class);
                reply.setAccessible(true);
                feedback.set(host,reply.newInstance(mode.equals("guard-stale")?"other":field(current,"id").get(current),status));
            }
            java.lang.reflect.Method start=TaskRuntimeHost.class.getDeclaredMethod("startChain",String.class,StationBindings.class);
            start.setAccessible(true);
            start.invoke(host,"nei-group:"+PLAYER,saved);
            Object session=field(host,"chain").get(host);
            ChainPreflight check=(ChainPreflight)field(session,"check").get(session);
            boolean local=mode.equals("guard-machine")||mode.equals("guard-config");
            try{
                for(int i=0;i<100&&!check.done();i++){access.sequence++;check.tick();}
            }catch(ChainStock.Changed stopped){
                if(local||stopped.getCause()==null||!access.actions.isEmpty()||field(host,"walkRequest").get(host)!=null){throw new AssertionError(mode,stopped);}
                return;
            }
            if(!local||!check.done()||check.ready()||check.report().problems.isEmpty()||field(host,"walkRequest").get(host)!=null){
                throw new AssertionError("应区分整轮中止和单条路线不可用 "+mode);
            }
        }
    }
    private static Field field(Object target,String name)throws Exception {
        Field value=target.getClass().getDeclaredField(name);value.setAccessible(true);return value;
    }
    private static void check(boolean pass,String mode,SerialRouteRun run){
        if(!pass){throw new AssertionError(mode+" "+run.status());}
    }
}
