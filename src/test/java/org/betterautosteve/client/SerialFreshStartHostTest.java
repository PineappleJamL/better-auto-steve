package org.betterautosteve.client;

import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.inventory.InventoryLogisticsAdapter;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.inventory.WorkbenchAdapter;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRouteStore;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskRuntimeStore;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 新开始只用本次树和路线；旧记录保留为证据，不能成为执行状态来源。 */
public final class SerialFreshStartHostTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private SerialFreshStartHostTest() { }

    public static void main(String[] args)throws Exception {
        List<String> failures=new ArrayList<String>();
        run(failures,"补料选择后重建共享仓储",SerialFreshStartHostTest::refreshSharedStorage);
        run(failures,"旧串行记录",()->oldSerialJournal());
        run(failures,"旧磨粉记录下同机新动作",()->oldChanceJournal());
        run(failures,"真实动作后结果写入失败重进",()->failedResultWriteDoesNotReplay());
        run(failures,"旧持久机器任务",()->oldMachineTask(false));
        run(failures,"旧内存机器任务",()->oldMachineTask(true));
        run(failures,"旧已投/产物状态",()->replacesOldPort(false));
        run(failures,"旧待执行动作",()->replacesOldPort(true));
        run(failures,"Esc取消待执行动作",()->pauseDiscardsAction());
        run(failures,"非阻塞撤销不恢复旧动作",()->asyncInputRevocation());
        run(failures,"忙碌Esc由owner确认",()->asyncPauseCommand());
        run(failures,"旧代次输入消息不停止新轮",()->staleInputSignal());
        run(failures,"旧代次停止消息不清新命令",()->staleStopSignal());
        run(failures,"串行启动提示",()->serialEntryIgnoresHistory());
        run(failures,"损坏旧日志",()->damagedHistoryDoesNotPreventLoad());
        run(failures,"历史归档/退役任务",()->serialEnqueueIgnoresRetiredAndArchive());
        run(failures,"每次开始隔离库存内核",()->isolatesAccessKernels());
        run(failures,"串行实体替换",()->serialEntityReplacementIgnoresOldDurability());
        run(failures,"补料确认与取消仅属于本轮",()->supplyCancellation());
        run(failures,"仅列匹配且非循环的已配置补料路线",()->supplyRouteValidation());
        run(failures,"单条补料结果必须等待选卡",()->singleSupplyChoiceWaitsForClick());
        run(failures,"缺口自动检索和链接隔离",()->supplyLinks());
        run(failures,"失效列表撤销执行权，保存后仅复查，重开拒收旧结果",()->bindingGate());
        run(failures,"整链预检阻塞时禁止投料，拒绝迟到定位",()->chainGate());
        run(failures,"主机真实盘点后才放行或报告",()->chainStockGate());
        run(failures,"临时选择后重查整链",()->chainSelection());
        run(failures,"首次预检缺料优先切换已授权来源",()->retryAuthorizedSource());
        run(failures,"重开取消未开始的链接保存",()->cancelPendingSave());
        run(failures,"选择补料后的实物复核",()->stockAfterSelection());
        run(failures,"两层补料按顺序恢复原节点",()->nestedSupplyCompletesInOrder(false));
        run(failures,"两层补料受阻保留失败子步骤及投料事实",()->nestedSupplyCompletesInOrder(true));
        run(failures,"开门回执失败优先于同刻推离",SerialFreshStartHostTest::failedDoorDuringMovement);
        run(failures,"到站后被推离仅间隔重新寻路",SerialFreshStartHostTest::movementRetry);
        run(failures,"到站后等待真实位置同步且不重派",SerialFreshStartHostTest::arrivalLag);
        run(failures,"服务端拒绝到站后换站位且有界",SerialFreshStartHostTest::rejectedArrival);
        if(!failures.isEmpty()){throw new AssertionError(String.join("\n",failures));}
        System.out.println("SerialFreshStartHostTest: "+checks+" checks passed");
    }

    private static void supplyCancellation()throws Exception {
        try(Fixture fixture=new Fixture()){
            fixture.start();
            Object oldRunId=get(fixture.host,"serialSupplyRunId");
            Map<String,Object> oldView=data("serialSupplyRunId",oldRunId,
                    "serialSupply",data("phase","SEARCH","token","accepted","choiceCount",0));
            // 服务端已把请求切成子任务，但客户端还可在上一帧的弹窗取消本轮。
            set(fixture.host,"published",oldView);
            check(fixture.host.respondToSerialSupply("accepted","cancel",-1),"当前补料弹窗取消已受理");
            invoke(fixture.host,"serviceSupplyRequest",new Class<?>[0]);
            SerialRouteRun stopped=(SerialRouteRun)get(fixture.host,"serialRun");
            check(!stopped.running()&&"PAUSED".equals(stopped.status().get("phase")),"上一个弹窗已关闭也要暂停同一轮");
            fixture.start();
            Object newRunId=get(fixture.host,"serialSupplyRunId");
            check(!oldRunId.equals(newRunId),"重新开始必须创建全新的补料代次");
            set(fixture.host,"published",oldView);
            check(!fixture.host.respondToSerialSupply("accepted","cancel",-1),"旧轮弹窗不能把动作排进新轮");
            invoke(fixture.host,"serviceSupplyRequest",new Class<?>[0]);
            check(((SerialRouteRun)get(fixture.host,"serialRun")).running(),"旧轮迟到的取消不能影响新轮");
        }
    }

    private static void refreshSharedStorage()throws Exception {
        try(Fixture f=new Fixture()){
            f.start();
            SerialRouteRun run=firstShortage(f,"input");
            SupplyLink old=new SupplyLink(false,"input","input","nei-group:"+UUID.randomUUID(),"producer");
            SerialRoute route=recipeRoute(f.plan,f.route).withSupplyLinks(Collections.singletonList(old));
            set(f.host,"serialRun",run);
            set(f.host,"serialMainScope","nei-group:"+PLAYER);
            set(f.host,"serialMainRoute",route);
            StationBindings extra=StationBindings.empty(f.plan,"world","episode",PLAYER,0)
                    .putStorageContainer(Endpoint.inventory("world",0,8,4,0,2,0,1),2);
            ChainStorage storage=new ChainStorage(Collections.singletonList(extra));
            set(f.host,"chainStorage",storage);
            ((SerialRouteWorldPort)get(f.host,"serialPort")).useStorage(storage);
            invoke(f.host,"openSupplyRequest",new Class<?>[]{SerialRouteRun.class},run);
            Object request=get(f.host,"supplyRequest");
            set(request,"selected",Collections.emptyList());
            invoke(f.host,"recheckSupply",new Class<?>[]{request.getClass()},request);
            invoke(f.host,"serviceSupplyRequest",new Class<?>[0]);
            ChainStorage changed=(ChainStorage)get(f.host,"chainStorage");
            check(changed!=null&&changed.items.isEmpty()&&get(get(f.host,"serialPort"),"storage")==changed,
                    "取消补料选择后不得继续使用已撤销链接的仓储");
            check(f.mutations==0&&get(f.host,"serialRun")==run,"更新链接不得重启或投料");
        }
    }

    private static void stockAfterSelection()throws Exception {
        try(Fixture f=new Fixture()){
            f.start();
            List<String> actions=new ArrayList<>();
            SerialRouteRun partial=needsSupply(f,"primary","input",actions);
            set(f.host,"serialRun",partial);
            partial.tick();partial.tick();partial.tick();
            invoke(f.host,"openSupplyRequest",new Class<?>[]{SerialRouteRun.class},partial);
            Object request=get(f.host,"supplyRequest");
            invoke(f.host,"recheckSupply",new Class<?>[]{request.getClass()},request);
            partial.tick();
            check(!partial.running()&&actions.isEmpty(),"半途缺料未选来源不得重试已执行步骤");
        }
        for(boolean selected:new boolean[]{true,false})for(boolean supplied:new boolean[]{true,false}){
            try(Fixture fixture=new Fixture()){
                fixture.start();
                final class Ports implements SerialRouteRun.Ports {
                    int count;
                    public Boolean goalMet(){return ++count>1&&supplied;}
                    public SerialRouteRun.Missing preflightMissing(){
                        return SerialRouteRun.Missing.preflightDetails("input",false,count==1?6:2,6,0,Collections.emptyList());
                    }
                    public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){throw new AssertionError("不得提前投料");}
                    public SerialRouteRun.Progress finishRound(){throw new AssertionError("不应进入执行轮");}
                }
                Ports ports=new Ports();
                SerialRouteRun root=new SerialRouteRun(fixture.route,ports);
                set(fixture.host,"serialRun",root);root.tick();
                invoke(fixture.host,"openSupplyRequest",new Class<?>[]{SerialRouteRun.class},root);
                Object request=get(fixture.host,"supplyRequest");
                SupplyLink choice=new SupplyLink(false,"input","input","nei-group:"+PLAYER,"producer");
                if(selected){set(request,"selected",Collections.singletonList(choice));}
                invoke(fixture.host,"recheckSupply",new Class<?>[]{request.getClass()},request);
                check(get(fixture.host,"supplyRequest")==null&&root.missing()==null,"选择后先回到预检，不能沿用六件缺口");
                root.tick();
                check(ports.count==2&&(supplied?!root.running():root.missing().amount==2),"弹窗期间到货后按最新实物重算");
                if(!selected&&!supplied){
                    invoke(fixture.host,"openSupplyRequest",new Class<?>[]{SerialRouteRun.class},root);
                    check(!root.running()&&get(fixture.host,"supplyRequest")==null,"未选择的一项仍缺时只提示一次，不再重复弹窗");
                }
            }
        }
    }

    private static SerialRouteRun firstShortage(Fixture fixture,String identity){
        SerialRouteRun run=new SerialRouteRun(fixture.route,new SerialRouteRun.Ports(){
            public Boolean goalMet(){return false;}
            public SerialRouteRun.Missing preflightMissing(){return SerialRouteRun.Missing.preflight(identity,false,2,2);}
            public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){throw new AssertionError("不得投料");}
            public SerialRouteRun.Progress finishRound(){throw new AssertionError("不得结束生产轮");}
        });
        run.tick();return run;
    }

    private static void retryAuthorizedSource()throws Exception {
        try(Fixture f=new Fixture()){
            f.start();
            SerialRouteRun root=firstShortage(f,"input"),child=firstShortage(f,"water");
            set(f.host,"serialRun",root);
            Class<?> type=Class.forName(TaskRuntimeHost.class.getName()+"$SupplyFrame");
            Constructor<?> create=type.getDeclaredConstructor(SerialRouteRun.class,SerialRouteRun.Missing.class,
                    NeiSupplyCatalog.Candidate.class,SerialRouteRun.class,SerialRouteWorldPort.class);
            create.setAccessible(true);
            SerialRouteWorldPort.Access access=(SerialRouteWorldPort.Access)Proxy.newProxyInstance(type.getClassLoader(),
                    new Class<?>[]{SerialRouteWorldPort.Access.class},(p,m,a)->{
                        if("discardReads".equals(m.getName())){return null;}
                        throw new AssertionError("重选不能触碰世界");
                    });
            Object frame=create.newInstance(root,root.missing(),null,child,
                    new SerialRouteWorldPort(access,()->0,f.route,f.plan,"episode",null));
            SupplyLink tried=new SupplyLink(false,"input","input","nei-group:"+PLAYER,"first");
            set(frame,"attempted",Collections.singleton(tried));set(frame,"saved",f.route);
            Object frames=get(f.host,"supplyFrames");
            frames.getClass().getMethod("push",Object.class).invoke(frames,frame);
            check(Boolean.FALSE.equals(invoke(f.host,"retryAvailableSupply",new Class<?>[0])),"无备用时保留当前子任务");
            set(frame,"alternative",true);set(frame,"started",true);
            check(Boolean.FALSE.equals(invoke(f.host,"retryAvailableSupply",new Class<?>[0])),"已执行不可换源");
            set(frame,"started",false);set(f.host,"supplyMutation",1L);
            check(Boolean.FALSE.equals(invoke(f.host,"retryAvailableSupply",new Class<?>[0])),"下层已投不可换源");
            set(f.host,"supplyMutation",0L);
            check(Boolean.TRUE.equals(invoke(f.host,"retryAvailableSupply",new Class<?>[0])),"纯预检缺料应尝试已授权备用");
            Object retry=get(f.host,"supplyRequest");
            check(root.missing()!=null&&get(retry,"parent")==root&&Collections.singleton(tried).equals(get(retry,"attempted"))
                    &&"SEARCH".equals(get(retry,"phase")),"回到原缺口，重新检索且不重复失败的来源");
        }
    }

    private static void cancelPendingSave()throws Exception {
        try(Fixture f=new Fixture()){
            f.start();
            java.util.concurrent.CountDownLatch release=new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.ExecutorService files=(java.util.concurrent.ExecutorService)get(f.host,"files");
            Future<?> gate=files.submit(()->{release.await();return null;});
            try{
                SerialRouteRun root=firstShortage(f,"input");
                set(f.host,"serialRun",root);set(f.host,"serialMainScope","nei-group:"+PLAYER);
                invoke(f.host,"openSupplyRequest",new Class<?>[]{SerialRouteRun.class},root);
                Object request=get(f.host,"supplyRequest");
                SupplyLink link=new SupplyLink(false,"input","input","nei-group:"+PLAYER,"first");
                set(request,"phase","CHOOSE");set(request,"available",Collections.singletonMap(link,null));
                String token=(String)get(request,"token");
                set(f.host,"published",data("serialSupplyRunId",get(f.host,"serialSupplyRunId"),"serialSupply",
                        data("token",token,"phase","CHOOSE","choiceCount",1)));
                check(f.host.respondToSupplyLinks(token,true,Collections.singletonList(link))
                        &&!f.host.respondToSupplyLinks(token,false,Collections.emptyList()),"一次仅受理一个选择");
                invoke(f.host,"serviceSupplyRequest",new Class<?>[0]);
                check("SAVING".equals(get(request,"phase")),"等待排队保存时不得启动");
                Future<?> saving=(Future<?>)get(request,"saving");
                f.start();
                check(saving.isCancelled()&&get(f.host,"supplyRequest")==null,"新一轮撤销旧轮尚未开始的保存");
            }finally{release.countDown();gate.get();}
        }
    }

    private static void chainStockGate()throws Exception {
        for(boolean enough:new boolean[]{false,true}){
            try(Fixture f=new Fixture()){
                f.start();
                SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
                access.autoProduce=false;
                access.bag.set(0,new Stack(enough?"product":"input",enough?2:1,64,64));
                Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
                capacities.put(SerialRecipeConfiguration.itemKey(f.route.nodes.get(0).item,"input"),SerialRecipeConfiguration.Capacity.item(64,64));
                Endpoint output=Endpoint.inventory("world",0,7,4,0,8,0,1);
                capacities.put(SerialRecipeConfiguration.itemKey(output,"product"),SerialRecipeConfiguration.Capacity.item(64,1));
                SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"recipe",Arrays.asList("first","second"),capacities);
                SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(f.route.nodes.get(0),
                        new SerialRoute.Node("second",SerialRoute.Kind.ITEM_OUTPUT,"product",2,output,null))).withRecipes(
                        new SerialRecipeConfiguration(Collections.singletonList(group)));
                SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,f.plan,"episode",null);
                set(f.host,"serialMainRoute",route);set(f.host,"serialPort",port);set(f.host,"serialRun",new SerialRouteRun(route,port));
                set(f.host,"serialInputEpisode","episode");
                invoke(f.host,"startChain",new Class<?>[]{String.class,StationBindings.class},"nei-group:"+PLAYER,null);
                for(int tick=0;tick<30&&get(f.host,"chain")!=null&&get(get(f.host,"chain"),"report")==null;tick++){
                    access.sequence++;invoke(f.host,"serviceSerialRoute",new Class<?>[0]);
                }
                invoke(f.host,"publish",new Class<?>[]{Object.class},f.player);
                Map<?,?> prompt=(Map<?,?>)f.host.supplyUiSnapshot().get("serialSupply");
                if(enough){
                    check(prompt==null&&get(f.host,"chain")==null&&"COMPLETED".equals(((Map<?,?>)f.host.snapshot().get("serialRoute")).get("phase")),"成品足够不被容量阻断");
                }else{
                    ChainReport report=(ChainReport)prompt.get("chainReport");
                    check(report.problems.size()==1&&report.problems.get(0).issues.size()==1
                            &&"second".equals(report.problems.get(0).nodeId),"缺产物时精确报告输出位置");
                    check(f.host.respondToSerialSupply((String)prompt.get("token"),"cancel",-1),"关闭报告");
                    invoke(f.host,"serviceSerialRoute",new Class<?>[0]);
                    check(get(f.host,"chain")==null&&get(f.host,"serialPort")==null,"关闭后结束本轮");
                }
                check(access.actions.isEmpty()&&access.transferAttempts==0&&!Files.exists(access.file),"预检无搬运或写前记录");
            }
        }
    }

    private static void chainSelection()throws Exception {
        try(Fixture f=new Fixture()){
            // 旧弹窗已读取快照，客户端线程被挂起。等服务端发布新轮选择后再让旧取消入队。
            f.start();
            CompletableFuture<Void> captured=new CompletableFuture<>(),published=new CompletableFuture<>();
            Map<String,Object> old=new LinkedHashMap<String,Object>(){
                private static final long serialVersionUID=1L;
                @Override public Object get(Object key){
                    if("serialSupplyRunId".equals(key)){
                        captured.complete(null);
                        try{published.get(10,java.util.concurrent.TimeUnit.SECONDS);}
                        catch(Exception error){throw new AssertionError(error);}
                    }
                    return super.get(key);
                }
            };
            old.put("serialSupplyRunId",get(f.host,"serialSupplyRunId"));
            old.put("serialSupply",data("token","old","phase","SEARCH"));
            set(f.host,"published",old);
            CompletableFuture<Boolean> late=CompletableFuture.supplyAsync(()->f.host.respondToSerialSupply("old","cancel",-1));
            captured.get(10,java.util.concurrent.TimeUnit.SECONDS);
            f.start();
            String scope="nei-group:"+PLAYER;
            set(f.host,"serialMainRoute",recipeRoute(f.plan,f.route));
            invoke(f.host,"startChain",new Class<?>[]{String.class,StationBindings.class},scope,null);
            Object chain=get(f.host,"chain");
            String token=(String)get(chain,"token");
            SupplyLink choice=new SupplyLink(false,"input","input","nei-group:"+UUID.randomUUID(),"other");
            SupplyMaterial need=new SupplyMaterial("input",false,-1,1,Collections.singletonMap("input",1L),false);
            ChainReport.Group group=new ChainReport.Group(scope,"主任务",false,Collections.singletonList(need),
                    Collections.emptyList(),Collections.singletonMap(choice,null));
            set(chain,"report",new ChainReport(Collections.singletonList(need),Collections.singletonList(group),Collections.emptyList()));
            set(f.host,"serialInputEpisode","episode");
            invoke(f.host,"publish",new Class<?>[]{Object.class},f.player);
            published.complete(null);
            boolean accepted=late.get(10,java.util.concurrent.TimeUnit.SECONDS);
            Map<String,List<SupplyLink>> draft=Collections.singletonMap(scope,Collections.singletonList(choice));
            check(f.host.respondToChainLinks(token,false,draft),"新轮提示已发布，旧取消不得占用信箱吞掉当前草稿");
            check(!accepted,"旧轮取消不能入队");
            invoke(f.host,"serviceSerialRoute",new Class<?>[0]);
            Object fresh=get(f.host,"chain");
            check(fresh!=null&&fresh!=chain&&!token.equals(get(fresh,"token"))&&get(fresh,"report")==null
                    &&draft.equals(get(f.host,"supplySelections")),"同一轮重新盘点，替换报告令牌");
            invoke(f.host,"publish",new Class<?>[]{Object.class},f.player);
            check(f.mutations==0&&!f.host.respondToChainLinks(token,true,draft)
                    &&((SerialRoute)get(f.host,"serialMainRoute")).supplyLinks.isEmpty(),"旧报告不能补发保存或投料");
            f.start();
            check(((Map<?,?>)get(f.host,"supplySelections")).isEmpty(),"重开清除临时选择");
        }
    }

    private static void bindingGate()throws Exception {
        try(Fixture f=new Fixture()){
            f.start();
            SerialRoute route=recipeRoute(f.plan,f.route);
            set(f.host,"serialMainRoute",route);
            String scope="nei-group:"+PLAYER;
            invoke(f.host,"startChain",new Class<?>[]{String.class,StationBindings.class},scope,null);
            Object chain=get(f.host,"chain");
            ChainPreflight.Job root=new ChainPreflight.Job(scope,f.plan,route,null,null,null);
            set(chain,"bindingCheck",new BindingReview.Check("episode",Collections.singletonList(root)));
            BindingScan.Probe unknown=target->BindingScan.Finding.unknown("未加载");
            check(Boolean.FALSE.equals(invoke(chain,"pollBindings",new Class<?>[]{BindingScan.Probe.class},unknown)),
                    "仅有未加载端口时交给既有逻辑按需复核");
            invoke(f.host,"publish",new Class<?>[]{Object.class},f.player);
            check(!f.host.supplyUiSnapshot().containsKey("bindingReview")
                    &&((List<?>)f.host.supplyUiSnapshot().get("bindingNotes")).size()==4,"两处未加载均在任务详情保留原因");
            set(chain,"bindingCheck",new BindingReview.Check("episode",Collections.singletonList(root)));
            BindingScan.Probe probe=target->BindingScan.Finding.invalid("已拆除");
            check(Boolean.TRUE.equals(invoke(chain,"pollBindings",new Class<?>[]{BindingScan.Probe.class},probe)),"失效后阻止预检继续");
            invoke(f.host,"publish",new Class<?>[]{Object.class},f.player);
            Map<String,Object> view=f.host.supplyUiSnapshot();
            BindingReview report=(BindingReview)view.get("bindingReview");
            check(report!=null&&report.issues.size()==2&&report.selection(0,view)!=null,"两处均应可定位");
            check(!f.host.snapshot().containsKey("bindingReview")&&get(f.host,"chain")==null
                    &&get(f.host,"serialPort")==null&&!((SerialRouteRun)get(f.host,"serialRun")).running(),"只读报告撤销投料权");
            check(f.host.recheckBindings(report,0,scope,route)&&!f.host.recheckBindings(report,0,scope,route),"保存后只复核一次");
            invoke(f.host,"pollBindingRefresh",new Class<?>[0]);
            invoke(f.host,"publish",new Class<?>[]{Object.class},f.player);
            BindingReview refreshed=(BindingReview)f.host.supplyUiSnapshot().get("bindingReview");
            check(refreshed!=null&&refreshed!=report&&get(f.host,"chain")==null&&f.mutations==0,"更新报告不得启动或写入");
            f.start();
            invoke(f.host,"publish",new Class<?>[]{Object.class},f.player);
            check(!f.host.supplyUiSnapshot().containsKey("bindingReview")&&!f.host.recheckBindings(refreshed,0,scope,route),
                    "新任务不能接收旧复查");
        }
    }

    private static void chainGate()throws Exception {
        try(Fixture f=new Fixture()){
            f.start();
            set(f.host,"serialMainRoute",recipeRoute(f.plan,f.route));
            String scope="nei-group:"+PLAYER;
            invoke(f.host,"startChain",new Class<?>[]{String.class,StationBindings.class},scope,null);
            Object chain=get(f.host,"chain");
            check(chain!=null,"正式书签入口先进入只读预检");
            String token=(String)get(chain,"token");
            ChainReport.Problem issue=new ChainReport.Problem(scope,"主任务","配方 1","7","first","容量不足",0,false,
                    Collections.emptyList());
            ChainReport report=new ChainReport(Collections.emptyList(),Collections.emptyList(),Collections.singletonList(issue));
            set(chain,"report",report);
            set(f.host,"serialInputEpisode","episode");
            invoke(f.host,"publish",new Class<?>[]{Object.class},f.player);
            Map<?,?> prompt=(Map<?,?>)f.host.supplyUiSnapshot().get("serialSupply");
            check(prompt.get("chainReport")==report&&"CHOOSE".equals(prompt.get("phase")),"报告在本机可见");
            check(!((Map<?,?>)f.host.snapshot().get("serialSupply")).containsKey("chainReport"),"通用状态没有原生树引用");
            invoke(f.host,"serviceSerialRoute",new Class<?>[0]);
            check(f.mutations==0&&get(f.host,"chain")==chain,"报告未处理不得执行");
            check(!f.host.requestChainReview("old",0)&&!f.host.requestChainReview(token,4),"拒绝过期或越界定位");
            check(f.host.requestChainReview(token,0)&&!f.host.requestChainReview(token,0),"同一定位只接收一次");
            invoke(f.host,"serviceSerialRoute",new Class<?>[0]);
            invoke(f.host,"publish",new Class<?>[]{Object.class},f.player);
            Map<String,Object> stopped=f.host.supplyUiSnapshot();
            check(Boolean.FALSE.equals(stopped.get("serialRouteRunning"))&&token.equals(stopped.get("chainReviewToken"))
                    &&scope.equals(stopped.get("problemTreeScope"))&&"first".equals(stopped.get("problemNodeId")),
                    "先撤销运行权，再发布精确定位");
            f.start();
            invoke(f.host,"publish",new Class<?>[]{Object.class},f.player);
            check(!f.host.supplyUiSnapshot().containsKey("chainReviewToken")&&!f.host.requestChainReview(token,0),
                    "重开不能引用旧轮定位");
        }
    }

    private static void supplyLinks()throws Exception {
        try(Fixture fixture=new Fixture()){
            fixture.start();
            List<String> actions=new ArrayList<>();
            SerialRouteRun root=needsSupply(fixture,"primary","input",actions);
            set(fixture.host,"serialRun",root);
            root.tick();root.tick();root.tick();
            invoke(fixture.host,"openSupplyRequest",new Class<?>[]{SerialRouteRun.class},root);
            Object request=get(fixture.host,"supplyRequest");
            check("SEARCH".equals(get(request,"phase"))&&root.missing()!=null&&actions.isEmpty(),
                    "缺料自动开始检索，但未授权不得执行");
            String token=(String)get(request,"token");
            String runId=(String)get(fixture.host,"serialSupplyRunId");
            set(fixture.host,"published",data("serialSupplyRunId",runId,"serialSupply",
                    data("token",token,"phase","CHOOSE","choiceCount",1)));
            Method answer=TaskRuntimeHost.class.getDeclaredMethod("respondToSupplyLinks",String.class,boolean.class,List.class);
            answer.setAccessible(true);
            check(!(Boolean)answer.invoke(fixture.host,"stale",true,Collections.emptyList()),"迟到选择不得提交");
            check((Boolean)answer.invoke(fixture.host,token,false,Collections.emptyList()),"本轮可交回临时选择");
            fixture.start();
            invoke(fixture.host,"serviceSupplyRequest",new Class<?>[0]);
            check(get(fixture.host,"supplyRequest")==null&&actions.isEmpty(),"新任务清空待提交的旧选择");
        }
    }

    private static void singleSupplyChoiceWaitsForClick()throws Exception {
        try(Fixture fixture=new Fixture()){
            fixture.start();
            List<String> actions=new ArrayList<>();
            SerialRouteRun root=needsSupply(fixture,"main","product",actions);
            set(fixture.host,"serialRun",root);
            root.tick();root.tick();root.tick();
            invoke(fixture.host,"openSupplyRequest",new Class<?>[]{SerialRouteRun.class},root);
            Object request=get(fixture.host,"supplyRequest");
            set(request,"phase","SEARCH");
            Class<?> routeType=Class.forName(TaskRuntimeHost.class.getName()+"$StoredSupplyRoute");
            Constructor<?> route=routeType.getDeclaredConstructor(int.class,SerialRoute.class,StationBindings.class);
            route.setAccessible(true);
            Class<?> matchesType=Class.forName(TaskRuntimeHost.class.getName()+"$SupplyMatches");
            Constructor<?> matches=matchesType.getDeclaredConstructor(List.class,boolean.class);
            matches.setAccessible(true);
            Object result=matches.newInstance(Collections.singletonList(route.newInstance(0,fixture.route,null)),false);
            // 这里用占位预览，只验证服务端进入结果页，不能在玩家点卡之前读取或执行这条路线。
            set(request,"candidates",Collections.singletonList(null));
            set(request,"reading",CompletableFuture.completedFuture(result));
            invoke(fixture.host,"serviceSupplyRequest",new Class<?>[0]);
            check("CHOOSE".equals(get(request,"phase"))&&request==get(fixture.host,"supplyRequest")
                            &&((java.util.Deque<?>)get(fixture.host,"supplyFrames")).isEmpty()&&root.missing()!=null&&actions.isEmpty(),
                    "只找到一条路线时仍等待玩家选择，子任务未启动");
        }
    }

    private static void supplyRouteValidation()throws Exception {
        try(Fixture fixture=new Fixture()){
            Path folder=Files.createDirectories(fixture.instance.resolve("data/gtnhwalking/stations"));
            SerialRoute.Node input=new SerialRoute.Node("parent",SerialRoute.Kind.ITEM_INPUT,"product",2,fixture.route.nodes.get(0).item,null);
            SerialRouteRun original=new SerialRouteRun(fixture.route.withNodes(Collections.singletonList(input)),new SerialRouteRun.Ports(){
                public Boolean goalMet(){return false;}
                public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){return SerialRouteRun.Progress.shortage(2);}
                public SerialRouteRun.Progress finishRound(){throw new AssertionError("等待缺料时没有结束本轮");}
            });
            original.tick();original.tick();
            Constructor<?> selections=NeiPlanAdapter.RouteSelections.class.getDeclaredConstructor(
                    ExecutionPlan.class,List.class,Set.class,Map.class,Map.class);
            selections.setAccessible(true);
            ExecutionPlan alternative=ExecutionPlan.compile("alternative",Collections.singletonList(new ExecutionPlan.Node(0,
                    "alternative-recipe","product",12,3,Collections.singletonMap("input",1L),Collections.emptyMap(),Collections.emptyList(),true)),
                    Collections.singletonList(0));
            Object parentTree=selections.newInstance(fixture.plan,Collections.emptyList(),Collections.emptySet(),Collections.emptyMap(),Collections.emptyMap());
            Object otherTree=selections.newInstance(alternative,Collections.emptyList(),Collections.emptySet(),Collections.emptyMap(),Collections.emptyMap());
            Class<?>[] signature={Path.class,List.class,SerialRouteRun.Missing.class,List.class,String.class,String.class,String.class,int.class,Set.class,List.class};
            String mainScope="nei-group:00000000-0000-0000-0000-000000000001";
            String otherScope="nei-group:00000000-0000-0000-0000-000000000002";
            SerialRouteStore.write(folder,fixture.plan,recipeRoute(fixture.plan,fixture.route),mainScope);
            SerialRoute otherGroup=recipeRoute(fixture.plan,fixture.route);
            check(SerialRouteWorldPort.hasGoalOutput(otherGroup,"product",false,fixture.plan)
                    &&!SerialRouteWorldPort.hasGoalOutput(otherGroup,"product",false,fixture.plan,1),
                    "同名收货只属于原分组，不能证明另一根节点已经配置");
            Object results=invokeStatic(TaskRuntimeHost.class,"readSupplyRoutes",signature,folder,
                    Arrays.asList(parentTree,otherTree),original.missing(),Collections.singletonList(fixture.plan),"world","episode",PLAYER,0,
                    new java.util.HashSet<>(),Arrays.asList(mainScope,otherScope));
            check(Boolean.TRUE.equals(get(results,"onlyCyclic"))&&((List<?>)get(results,"routes")).isEmpty(),
                    "主产物回到当前主路线时必须说明循环，未配置的备选不能成为结果");
            SerialRouteStore.write(folder,alternative,recipeRoute(alternative,fixture.route),otherScope);
            String copyScope="nei-group:00000000-0000-0000-0000-000000000003";
            SerialRouteStore.write(folder,alternative,recipeRoute(alternative,fixture.route),copyScope);
            StationBindings firstSources=StationBindings.empty(alternative,"world","episode",PLAYER,0)
                    .addStorageContainer(new ConfigurationDraft.Marker(ConfigurationDraft.Role.SOURCE,0,0,10,64,0,1));
            StationBindings copySources=StationBindings.empty(alternative,"world","episode",PLAYER,0)
                    .addStorageContainer(new ConfigurationDraft.Marker(ConfigurationDraft.Role.SOURCE,0,0,20,64,0,1));
            StationBindings.write(folder,firstSources,otherScope);
            StationBindings.write(folder,copySources,copyScope);
            Object sameShape=invokeStatic(TaskRuntimeHost.class,"readSupplyRoutes",signature,folder,
                    Arrays.asList(otherTree,otherTree),original.missing(),Collections.singletonList(fixture.plan),"world","episode",PLAYER,0,
                    new java.util.HashSet<>(),Arrays.asList(otherScope,copyScope));
            List<?> separate=(List<?>)get(sameShape,"routes");
            check(separate.size()==2
                            &&((StationBindings)get(separate.get(0),"stations")).storageContainers.get(0).x==10
                            &&((StationBindings)get(separate.get(1),"stations")).storageContainers.get(0).x==20,
                    "同形补料候选各自读取本组的授权仓储");
            // 书签命中数量跨越旧64条门槛，连续八个空批都不能提前报没有可执行任务。
            Set<Map<String,Object>> confirmed=new java.util.HashSet<>();
            List<Object> unconfigured=new ArrayList<>();
            for(int i=0;i<64;i++){
                ExecutionPlan unavailable=ExecutionPlan.compile("unsaved"+i,Collections.singletonList(new ExecutionPlan.Node(0,
                        "unconfigured-"+i,"product",12,3,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true)),
                        Collections.singletonList(0));
                unconfigured.add(selections.newInstance(unavailable,Collections.emptyList(),Collections.emptySet(),Collections.emptyMap(),Collections.emptyMap()));
            }
            for(int offset=0;offset<64;offset+=8){
                Object batch=invokeStatic(TaskRuntimeHost.class,"readSupplyRoutes",signature,folder,unconfigured.subList(offset,offset+8),
                        original.missing(),Collections.singletonList(fixture.plan),"world","episode",PLAYER,0,confirmed,Collections.nCopies(8,otherScope));
                check(((List<?>)get(batch,"routes")).isEmpty(),"每个未配置的批次释放临时候选");
            }
            Object valid=invokeStatic(TaskRuntimeHost.class,"readSupplyRoutes",signature,folder,Collections.singletonList(otherTree),
                    original.missing(),Collections.singletonList(fixture.plan),"world","episode",PLAYER,0,confirmed,Collections.singletonList(otherScope));
            Object duplicate=invokeStatic(TaskRuntimeHost.class,"readSupplyRoutes",signature,folder,Collections.singletonList(otherTree),
                    original.missing(),Collections.singletonList(fixture.plan),"world","episode",PLAYER,0,confirmed,Collections.singletonList(otherScope));
            check(((List<?>)get(valid,"routes")).size()==1&&((List<?>)get(duplicate,"routes")).isEmpty(),
                    "第65个匹配树可执行，后面重复的配置不增加另一张卡");

            results=invokeStatic(TaskRuntimeHost.class,"readSupplyRoutes",signature,folder,
                    Arrays.asList(parentTree,otherTree),original.missing(),Collections.singletonList(fixture.plan),"world","episode",PLAYER,0,
                    new java.util.HashSet<>(),Arrays.asList(mainScope,otherScope));
            List<?> routes=(List<?>)get(results,"routes");
            check(Boolean.FALSE.equals(get(results,"onlyCyclic"))&&routes.size()==1&&Integer.valueOf(1).equals(get(routes.get(0),"index")),
                    "有已配置的无环路线时只发布该候选");
        }
    }

    private static void failedDoorDuringMovement()throws Exception {
        try(Fixture f=new Fixture()){
            f.player.posY=4;
            List<Endpoint> target=Collections.singletonList(Endpoint.inventory("world",0,9,4,0,8,0,1));
            Class<?>[] signature={List.class,String.class};
            invoke(f.host,"approachWorkspace",signature,target,"episode");
            Object request=get(f.host,"walkRequest");
            String id=(String)get(request,"id");
            WalkingDoorRequests doors=(WalkingDoorRequests)get(f.host,"walkingDoors");
            doors.open(id,new NativeWalkingDoor.Door(1,4,0,0,"minecraft:wooden_door",false,false,true,NativeWalkingDoor.State.CLOSED));
            doors.serverTick(id,null);
            set(f.host,"clientWalkId",id);
            set(f.host,"navigator",new BoundedWalkingNavigator(new BoundedWalkingNavigator.Access(){
                public BoundedWalkingNavigator.Context context(){throw new AssertionError("门失败后禁止新动作");}
                public boolean safe(int x,int y,int z){return true;}
                public void movement(int forward,int strafe){check(forward==0&&strafe==0,"只允许松键");}
            }));
            invoke(f.host,"walkingClientTick",new Class<?>[]{});
            doors.cancel(id);
            f.player.posX=8.75;
            try{
                invoke(f.host,"approachWorkspace",signature,target,"episode");
                throw new AssertionError("原门操作失败不能被推离后重新到站覆盖");
            }catch(IllegalStateException failure){
                check(failure.getMessage().contains("缺少服务端玩家"),"保留开门失败原因 "+failure.getMessage());
            }
        }
    }

    private static void movementRetry()throws Exception {
        for(boolean arrived:new boolean[]{false,true}){
            try(Fixture f=new Fixture()){
                f.player.posY=4;
                f.start();
                List<Endpoint> target=Collections.singletonList(Endpoint.inventory("world",0,9,4,0,8,0,1));
                Class<?>[] signature={List.class,String.class};
                invoke(f.host,"approachWorkspace",signature,target,"episode");
                Object request=get(f.host,"walkRequest");
                Constructor<?> feedback=Class.forName(TaskRuntimeHost.class.getName()+"$WalkFeedback")
                        .getDeclaredConstructor(String.class,Map.class);
                feedback.setAccessible(true);
                set(f.host,"walkFeedback",feedback.newInstance(get(request,"id"),
                        data("phase",arrived?"ARRIVED":"BLOCKED","ownsForward",false,"movementRetry",!arrived)));
                for(long tick=1;tick<=6;tick++){
                    set(f.host,"serverObservationSequence",tick);
                    f.player.posX=2-.01*tick;
                    check(Boolean.FALSE.equals(invoke(f.host,"approachWorkspace",signature,target,"episode"))
                            &&get(f.host,"walkRequest")==request,"外力推离只等待，不读写、不每刻重算寻路");
                }
                invoke(f.host,"publish",new Class<?>[]{Object.class},f.player);
                TaskMonitor.Snapshot wait=(TaskMonitor.Snapshot)f.host.supplyUiSnapshot().get("taskMonitor");
                check(wait.target.contains(arrived?"服务端未确认触及":"站位变化"),"任务遮罩显示重新靠近原因");
                set(f.host,"serverObservationSequence",30L);
                check(Boolean.FALSE.equals(invoke(f.host,"approachWorkspace",signature,target,"episode"))
                        &&get(f.host,"walkRequest")!=request,"仅到期才重新申请同站点");
                request=get(f.host,"walkRequest");
                set(f.host,"walkFeedback",feedback.newInstance(get(request,"id"),
                        data("phase","BLOCKED","ownsForward",false,"movementRetry",true)));
                f.player.posX=8.75;
                check(Boolean.TRUE.equals(invoke(f.host,"approachWorkspace",signature,target,"episode"))
                        &&get(f.host,"walkRequest")==null,"恢复可触及时已释放输入，直接继续");
                invoke(f.host,"publish",new Class<?>[]{Object.class},f.player);
                check(!f.host.supplyUiSnapshot().containsKey("movementWait"),"恢复后不显示旧等待");
            }
        }
    }

    private static void arrivalLag()throws Exception {
        for(boolean catchesUp:new boolean[]{true,false}){
            try(Fixture f=new Fixture()){
                f.player.posY=4;
                List<Endpoint> target=Collections.singletonList(Endpoint.inventory("world",0,9,4,0,8,0,1));
                Class<?>[] signature={List.class,String.class};
                check(Boolean.FALSE.equals(invoke(f.host,"approachWorkspace",signature,target,"episode")),"先申请步行");
                Object request=get(f.host,"walkRequest");
                Constructor<?> feedback=Class.forName(TaskRuntimeHost.class.getName()+"$WalkFeedback")
                        .getDeclaredConstructor(String.class,Map.class);
                feedback.setAccessible(true);
                set(f.host,"walkFeedback",feedback.newInstance(get(request,"id"),data("phase","ARRIVED","ownsForward",false)));
                for(long tick=1;tick<=3;tick++){
                    set(f.host,"serverObservationSequence",tick);
                    check(Boolean.FALSE.equals(invoke(f.host,"approachWorkspace",signature,target,"episode"))
                            &&get(f.host,"walkRequest")==request,"位置未同步，保留同一许可，不能操作或重发");
                }
                set(f.host,"serverObservationSequence",4L);
                if(catchesUp){f.player.posX=9;}
                Object reached=invoke(f.host,"approachWorkspace",signature,target,"episode");
                check(catchesUp?Boolean.TRUE.equals(reached)&&get(f.host,"walkRequest")==null
                        :Boolean.FALSE.equals(reached)&&get(f.host,"walkRequest")==request,
                        "真实到站自动继续，持续不符时保持许可并准备替代站位");
            }
        }
    }

    private static void rejectedArrival()throws Exception {
        for(int scenario=0;scenario<3;scenario++){
            boolean recovers=scenario==0, moving=scenario==2;
            try(Fixture f=new Fixture()){
                f.player.posX=.5;f.player.posY=4;f.player.posZ=.5;
                f.player.worldObj.blocked=true;
                List<Endpoint> target=Collections.singletonList(Endpoint.inventory("world",0,9,4,0,8,0,1));
                Class<?>[] signature={List.class,String.class};
                Constructor<?> feedback=Class.forName(TaskRuntimeHost.class.getName()+"$WalkFeedback")
                        .getDeclaredConstructor(String.class,Map.class);
                feedback.setAccessible(true);
                check(!Boolean.TRUE.equals(invoke(f.host,"approachWorkspace",signature,target,"episode")),"服务端仍在范围外时不放行");
                for(int retry=0;retry<4;retry++){
                    Object request=get(f.host,"walkRequest");
                    double rejectedX=6.5+retry;
                    // 客户端已报到，服务端仍在远处。
                    f.player.posX=.5;
                    set(f.host,"walkFeedback",feedback.newInstance(get(request,"id"),data("phase","ARRIVED","ownsForward",false,
                            "clientPosition",Arrays.asList(rejectedX,4D,.5))));
                    long now=20L*retry+1;
                    for(long tick=now;tick<now+3;tick++){
                        set(f.host,"serverObservationSequence",tick);
                        if(moving){f.player.posX=.5+.01*(tick-now);}
                        check(Boolean.FALSE.equals(invoke(f.host,"approachWorkspace",signature,target,"episode"))
                                &&get(f.host,"walkRequest")==request,"前三刻只确认同一请求的服务端位置");
                    }
                    set(f.host,"serverObservationSequence",now+3);
                    if(retry==3){
                        try{invoke(f.host,"approachWorkspace",signature,target,"episode");
                            throw new AssertionError("不得无限更换站位");}
                        catch(IllegalStateException stopped){
                            check(stopped.getMessage().contains("服务端未确认到站距离")&&stopped.getMessage().contains("9:4:0"),
                                    "耗尽后报告实际站点和原服务端核验原因");
                        }
                        break;
                    }
                    check(Boolean.FALSE.equals(invoke(f.host,"approachWorkspace",signature,target,"episode"))
                            &&get(f.host,"walkRequest")==request,"有界退避期间不重派或读写");
                    set(f.host,"serverObservationSequence",now+13);
                    check(Boolean.FALSE.equals(invoke(f.host,"approachWorkspace",signature,target,"episode")),
                            "只申请新站位，未到达不可放行库存");
                    Object next=get(f.host,"walkRequest");
                    check(next!=request&&get(request,"scope").equals(get(next,"scope"))&&get(request,"targets").equals(get(next,"targets")),
                            "替换的请求只能接近同一授权站点");
                    for(Object raw:(List<?>)get(next,"goals")){
                        int[] point=(int[])raw;
                        if(point[1]==4&&point[2]==0){check(point[0]<6||point[0]>6+retry,"不重选任何已拒绝站位");}
                    }
                    if(recovers){
                        check(Boolean.FALSE.equals(invoke(f.host,"approachWorkspace",signature,target,"episode")),
                                "上一请求ARRIVED回执不能放行");
                        f.player.posX=7.5;
                        set(f.host,"walkFeedback",feedback.newInstance(get(next,"id"),data("phase","ARRIVED","ownsForward",false)));
                        check(Boolean.TRUE.equals(invoke(f.host,"approachWorkspace",signature,target,"episode")),
                                "隔墙的替代站位经服务端核验后自动恢复");
                        break;
                    }
                }
            }
        }
        try(Fixture f=new Fixture()){
            f.player.posX=.5;f.player.posY=4;f.player.posZ=.5;
            f.player.worldObj.blocked=true;
            List<Endpoint> target=Collections.singletonList(Endpoint.inventory("world",0,9,4,0,8,0,1));
            Class<?>[] signature={List.class,String.class};
            invoke(f.host,"approachWorkspace",signature,target,"episode");
            Object request=get(f.host,"walkRequest");
            Constructor<?> feedback=Class.forName(TaskRuntimeHost.class.getName()+"$WalkFeedback").getDeclaredConstructor(String.class,Map.class);
            feedback.setAccessible(true);
            set(f.host,"walkFeedback",feedback.newInstance(get(request,"id"),data("phase","ARRIVED","ownsForward",false)));
            for(long tick=1;tick<=4;tick++){
                f.player.posX+=.125;
                set(f.host,"serverObservationSequence",tick);
                check(Boolean.FALSE.equals(invoke(f.host,"approachWorkspace",signature,target,"episode")),"位移期间仍须服务端触及");
            }
            check(((List<?>)get(request,"rejectedStances")).isEmpty()&&(long)get(request,"retryAt")==14,
                    "退避未到期，原站位仍可由服务端确认");
        }
    }

    private static void nestedSupplyCompletesInOrder(boolean blocked)throws Exception {
        try(Fixture fixture=new Fixture()){
            fixture.start();
            List<String> actions=new ArrayList<>();
            SerialRouteRun root=needsSupply(fixture,"main","hydrogen",actions);
            SerialRouteRun hydrogen=needsSupply(fixture,"hydrogen","water",actions);
            SerialRouteRun water=new SerialRouteRun(fixture.route,new SerialRouteRun.Ports(){
                public Boolean goalMet(){actions.add("water");return !blocked;}
                public Map<String,String> failureDetails(){return Collections.singletonMap("feedState","UNKNOWN");}
                public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){
                    if(blocked){return SerialRouteRun.Progress.blocked("导航许可属于其它物理站点");}
                    throw new AssertionError("水已足够，无需再生产");
                }
                public SerialRouteRun.Progress finishRound(){throw new AssertionError("水已足够，无需再生产");}
            });
            set(fixture.host,"serialRun",root);
            root.tick();root.tick();root.tick();
            hydrogen.tick();hydrogen.tick();hydrogen.tick();
            Class<?> frameType=Class.forName(TaskRuntimeHost.class.getName()+"$SupplyFrame");
            Constructor<?> frame=frameType.getDeclaredConstructor(SerialRouteRun.class,SerialRouteRun.Missing.class,
                    NeiSupplyCatalog.Candidate.class,SerialRouteRun.class,SerialRouteWorldPort.class);
            frame.setAccessible(true);
            SerialRouteWorldPort.Access noWorld=(SerialRouteWorldPort.Access)Proxy.newProxyInstance(frameType.getClassLoader(),
                    new Class<?>[]{SerialRouteWorldPort.Access.class},(proxy,method,arguments)->{
                        if("discardReads".equals(method.getName())){return null;}
                        throw new AssertionError("子任务切换不能执行真实搬运："+method.getName());
                    });
            SerialRouteWorldPort hydrogenPort=new SerialRouteWorldPort(noWorld,()->0,fixture.route,fixture.plan,"episode",null);
            SerialRouteWorldPort waterPort=new SerialRouteWorldPort(noWorld,()->0,fixture.route,fixture.plan,"episode",null);
            Object hydrogenFrame=frame.newInstance(root,root.missing(),null,hydrogen,hydrogenPort);
            Object waterFrame=frame.newInstance(hydrogen,hydrogen.missing(),null,water,waterPort);
            Object frames=get(fixture.host,"supplyFrames");
            Method push=frames.getClass().getMethod("push",Object.class);
            push.invoke(frames,hydrogenFrame);push.invoke(frames,waterFrame);
            water.tick();
            if(blocked){water.tick();}
            invoke(fixture.host,"finishSupply",new Class<?>[]{frameType,Map.class},waterFrame,water.status());
            if(blocked){
                invoke(fixture.host,"publish",new Class<?>[]{Object.class},fixture.player);
                Map<String,Object> snapshot=fixture.host.snapshot();
                Map<?,?> report=(Map<?,?>)snapshot.get("serialRoute");
                check(!snapshot.containsKey("serialSupply")&&Boolean.TRUE.equals(report.get("supplyFailure"))
                        &&"BLOCKED".equals(report.get("phase"))&&"UNKNOWN".equals(report.get("feedState"))
                        &&"first".equals(report.get("reviewNodeId"))&&!root.running()&&!hydrogen.running(),
                        "补料受阻后显示实际失败步骤且旧弹窗不遮挡 "+report);
                fixture.start();
                invoke(fixture.host,"publish",new Class<?>[]{Object.class},fixture.player);
                check(!((Map<?,?>)fixture.host.snapshot().get("serialRoute")).containsKey("supplyFailure"),
                        "重新开始不继承旧补料故障");
                return;
            }
            check(root.missing()!=null&&hydrogen.missing()==null,"制水完成只恢复制氢，不提前恢复主任务");
            for(int tick=0;tick<3;tick++){hydrogen.tick();}
            invoke(fixture.host,"finishSupply",new Class<?>[]{frameType,Map.class},hydrogenFrame,hydrogen.status());
            root.tick();
            check(actions.equals(Arrays.asList("water","hydrogen:1","main:1")),
                    "补料顺序按水、氢、主任务推进，两个暂停节点都只投剩余量");
        }
    }

    private static SerialRouteRun needsSupply(Fixture fixture,String nodeId,String identity,List<String> actions){
        SerialRoute.Node input=new SerialRoute.Node(nodeId,SerialRoute.Kind.ITEM_INPUT,identity,2,fixture.route.nodes.get(0).item,null);
        return new SerialRouteRun(fixture.route.withNodes(Collections.singletonList(input)),new SerialRouteRun.Ports(){
            private int step;
            public Boolean goalMet(){return step>=3;}
            public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){
                step++;
                if(step==1){return SerialRouteRun.Progress.verified(1);}
                if(step==2){return SerialRouteRun.Progress.shortage(1);}
                actions.add(nodeId+":"+remaining);
                return SerialRouteRun.Progress.verified(remaining);
            }
            public SerialRouteRun.Progress finishRound(){return SerialRouteRun.Progress.done();}
        });
    }
    private static SerialRoute recipeRoute(ExecutionPlan plan,SerialRoute route){
        List<String> ids=new ArrayList<>();for(SerialRoute.Node node:route.nodes){ids.add(node.id);}
        org.betterautosteve.task.SerialRecipeConfiguration.Group group=new org.betterautosteve.task.SerialRecipeConfiguration.Group(
                plan.treeSteps.get(0).node.id,plan.treeSteps.get(0).node.recipeKey,ids,Collections.emptyMap());
        return route.withRecipes(new org.betterautosteve.task.SerialRecipeConfiguration(Collections.singletonList(group)));
    }

    private static void oldSerialJournal()throws Exception {
        try(Fixture fixture=new Fixture()){
            Map<String,Object> record=data("worldKey","world","player",PLAYER,"dimension",0,"task","old-task",
                    "node","old-node","action",Collections.singletonMap("old",true),"receipt",null,"fed",true,"cargo",Collections.emptyList());
            Path journal=(Path)get(fixture.ready,"serialPath");
            SerialRuntimeJournal.write(journal,"world",record);set(fixture.ready,"serialNeedsReview",true);
            byte[] before=Files.readAllBytes(journal);
            fixture.start();
            check(((SerialRouteRun)get(fixture.host,"serialRun")).running(),"旧串行记录不阻止新开始");
            check(Arrays.equals(before,Files.readAllBytes(journal)),"新开始保留旧串行记录原字节");
        }
    }

    private static void oldChanceJournal()throws Exception {
        try(Fixture fixture=new Fixture()){
            Endpoint input=fixture.route.nodes.get(0).item;
            Endpoint output=input.inventorySlot(8,1,1);
            Endpoint bag=fixture.configuration.bindingsFor(0,Role.BACKPACK).get(0);
            TransferIntent feed=new TransferIntent("old-task","snapshot",1,"prior-feed",1,"episode",1,TaskSession.Kind.FEED,
                    "input",1,bag,input,1,0,64,64,0,0);
            Map<String,Object> record=data("worldKey","world","player",PLAYER,"dimension",0,"task","old-task",
                    "node","old-node","action",feed.toData(),"receipt",null,"fed",false,"cargo",Collections.emptyList(),
                    "chanceStation",output.toData());
            Path journal=((Path)get(fixture.ready,"serialPath")).resolveSibling("serial-route-run-prior.json");
            SerialRuntimeJournal.write(journal,"world",record);
            byte[] before=Files.readAllBytes(journal);
            invoke(fixture.ready,"loadSerialEvidence",new Class<?>[0]);
            fixture.start();set(fixture.host,"serialInputEpisode","episode");
            SerialRouteWorldPort.Access access=(SerialRouteWorldPort.Access)get(get(fixture.host,"serialPort"),"access");
            access.requireStationMutation(input);
            check(Boolean.TRUE.equals(get(fixture.ready,"serialNeedsReview"))&&Arrays.equals(before,Files.readAllBytes(journal)),
                    "同机新动作可执行，上一轮原始记录继续可查");
        }
    }

    private static void failedResultWriteDoesNotReplay()throws Exception {
        try(Fixture fixture=new Fixture()){
            fixture.start();SerialRouteWorldPort original=(SerialRouteWorldPort)get(fixture.host,"serialPort");
            Object access=get(original,"access");Path journal=null;
            for(Field field:access.getClass().getDeclaredFields()){
                if(field.getType()==Path.class){field.setAccessible(true);journal=(Path)field.get(access);break;}
            }
            check(journal!=null,"本轮有独立日志，故障不能回退到旧轮文件");
            Map<String,Object> request=data("actionId","crash-action","item","input","count",1,
                    "source",fixture.configuration.bindingsFor(0,Role.BACKPACK).get(0).toData(),
                    "target",fixture.route.nodes.get(0).item.toData());
            Map<String,Object> pending=data("worldKey","world","player",PLAYER,"dimension",0,"task","crash-round",
                    "node","second","action",request,"receipt",null,"fed",false,"cargo",Collections.emptyList());
            SerialRuntimeJournal.write(journal,"world",pending);byte[] durable=Files.readAllBytes(journal);
            Class<?> mutation=Class.forName(SerialRouteWorldPort.class.getName()+"$Mutation");
            final int[] physicalCount={1};
            Object move=Proxy.newProxyInstance(mutation.getClassLoader(),new Class<?>[]{mutation},(proxy,method,args)->{
                if("station".equals(method.getName())){return null;}
                if("request".equals(method.getName())){return request;}
                if("execute".equals(method.getName())){
                    fixture.mutations++;physicalCount[0]--;
                    return data("intent",request,"actualCount",1);
                }
                throw new AssertionError(method.getName());
            });
            Class<?> type=Class.forName(SerialRouteWorldPort.class.getName()+"$Pending");
            Constructor<?> create=type.getDeclaredConstructor(mutation,long.class,boolean.class);create.setAccessible(true);
            Object inFlight=create.newInstance(move,1L,true);set(inFlight,"file",CompletableFuture.completedFuture(null));
            set(original,"pending",inFlight);set(original,"nodeId","second");
            // 只关闭测试文件队列，物理动作仍成功；模拟结果保存入口在真实动作之后失败。
            ((java.util.concurrent.ThreadPoolExecutor)get(fixture.host,"files")).shutdown();
            boolean failed=false;
            try{original.servicePending(false);}catch(java.util.concurrent.RejectedExecutionException expected){failed=true;}
            check(failed&&fixture.mutations==1&&physicalCount[0]==0,"物理动作已发生一次，结果写入在其后失败");
            check(Arrays.equals(durable,Files.readAllBytes(journal)),"失败保留原持久pending，不伪造成功回执");
            invoke(fixture.host,"pauseSerialRoute",new Class<?>[0]);
            for(int tick=0;tick<30;tick++){original.servicePending(false);invoke(fixture.host,"serviceSerialRoute",new Class<?>[0]);}
            check(fixture.mutations==1&&physicalCount[0]==0,"停止原端口及后续tick不能重发已发生的动作");

            Constructor<?> files=fixture.ready.getClass().getDeclaredConstructor(Path.class,String.class);files.setAccessible(true);
            Object reloaded=files.newInstance(fixture.instance,"world");invoke(reloaded,"loadSerialEvidence",new Class<?>[0]);
            check(Boolean.TRUE.equals(get(reloaded,"serialNeedsReview")),"重进从持久pending恢复待核对提示，而非执行资格");
            set(fixture.host,"ready",reloaded);set(fixture.host,"serialRun",null);set(fixture.host,"serialPort",null);
            for(int tick=0;tick<30;tick++){invoke(fixture.host,"serviceSerialRoute",new Class<?>[0]);}
            check(fixture.mutations==1&&get(fixture.host,"serialRun")==null&&get(fixture.host,"serialPort")==null,
                    "加载旧轮后不自动创建运行器、端口或重发动作");
            fixture.start();SerialRouteRun fresh=(SerialRouteRun)get(fixture.host,"serialRun");
            check(get(fixture.host,"serialPort")!=original&&"GOAL".equals(fresh.status().get("phase"))
                    &&Integer.valueOf(0).equals(fresh.status().get("index")),"显式新开始创建新运行器，从目标核对与首步配置开始");
            SerialRoute current=(SerialRoute)get(fresh,"route");
            check("first".equals(current.nodes.get(0).id)&&fresh.status().get("reviewNodeId")==null,
                    "新轮不采用旧记录second节点及旧进度");
            check(fixture.mutations==1&&Arrays.equals(durable,Files.readAllBytes(journal)),"显式新开始本身不重放、清除或改写未知旧事务");
        }
    }

    private static void oldMachineTask(boolean active)throws Exception {
        try(Fixture fixture=new Fixture()){
            TaskSession session=new TaskSession(fixture.plan,"old-machine","world");session.start();
            check(session.approvePrecheck(session.generation(),"old-machine","snapshot","world",true,true,true,
                    ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR),"旧机器任务夹具通过预检");
            session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
            TaskSession.Pending pending=session.begin(TaskSession.Kind.TAKE,"input",1,0);
            Endpoint source=fixture.configuration.bindingsFor(0,Role.SOURCE).get(0);
            Endpoint bag=fixture.configuration.bindingsFor(0,Role.BACKPACK).get(0);
            TransferIntent intent=new TransferIntent("old-machine","snapshot",session.generation(),pending.actionId,1,
                    "episode",1,TaskSession.Kind.TAKE,"input",1,source,bag,4,0,64,64,0,0);
            TaskRuntimeStore.Envelope saved=new TaskRuntimeStore.Envelope(session.checkpoint(),fixture.configuration,intent,
                    Collections.<TransferReceipt>emptyList());
            Path wal=(Path)get(fixture.ready,"taskPath");TaskRuntimeStore.write(wal,saved);
            set(fixture.ready,"saved",saved);byte[] before=Files.readAllBytes(wal);
            if(active){fixture.runtime.restore(saved,"world","episode",ExecutionPlan.Mode.ONE_RECIPE);}
            fixture.start();
            check(((SerialRouteRun)get(fixture.host,"serialRun")).running(),"旧未闭合机器任务不阻止当前串行开始");
            check(Arrays.equals(before,Files.readAllBytes(wal)),"新开始不清除/重写旧机器任务记录");
            check(fixture.port.reads==0,"新开始不回放或扫描旧机器任务");
        }
    }

    private static void replacesOldPort(boolean pending)throws Exception {
        try(Fixture fixture=new Fixture()){
            fixture.start();Object oldPort=get(fixture.host,"serialPort"),oldRun=get(fixture.host,"serialRun");
            if(pending){fixture.pending(oldPort);}else{
                set(oldRun,"index",1);set(oldRun,"rounds",4L);set(oldRun,"remaining",27L);
            }
            fixture.start();
            check(get(fixture.host,"serialPort")!=oldPort&&get(fixture.host,"serialRun")!=oldRun,"每次开始新建端口和执行器");
            Map<?,?> status=((SerialRouteRun)get(fixture.host,"serialRun")).status();
            check(((Number)status.get("index")).intValue()==0&&((Number)status.get("rounds")).longValue()==0
                    &&((Number)status.get("remaining")).longValue()==0,"新开始不续跑旧节点或剩余批次");
            check(fixture.mutations==0,"旧待执行动作绝不被新任务回放");
        }
    }

    private static void pauseDiscardsAction()throws Exception {
        try(Fixture fixture=new Fixture()){
            fixture.start();Object oldPort=get(fixture.host,"serialPort");fixture.pending(oldPort);
            invoke(fixture.host,"pauseSerialRoute",new Class<?>[0]);
            invoke(fixture.host,"serviceSerialRoute",new Class<?>[0]);
            check(fixture.mutations==0,"Esc后不派发尚未执行的旧动作");
            Object stopped=get(fixture.host,"serialPort");
            check(stopped==null||!((SerialRouteWorldPort)stopped).hasPending(),"Esc清除待执行动作");
            fixture.start();
            check(get(fixture.host,"serialPort")!=oldPort&&((SerialRouteRun)get(fixture.host,"serialRun")).running(),
                    "Esc后再次开始不受旧动作阻挡");
        }
    }

    private static void staleInputSignal()throws Exception {
        try(Fixture fixture=new Fixture()){
            fixture.start();Object previous=get(fixture.host,"serialSupplyRunId");
            fixture.start();Object current=get(fixture.host,"serialSupplyRunId");
            fixture.host.confirmSerialInputLock("episode",previous,true);
            check(((java.util.concurrent.atomic.AtomicReference<?>)get(fixture.host,"serialInputSignal")).get()==null,
                    "同一世界的旧轮确认不能授予新轮输入权");
            fixture.host.confirmSerialInputLock("episode",current,true);
            fixture.host.confirmSerialInputLock("episode",previous,false);
            fixture.host.confirmSerialInputLock("old-episode",current,false);
            check(fixture.host.enqueuePause("episode",previous)==null,"同一世界的旧轮暂停不能排进新任务");
            check(((java.util.concurrent.atomic.AtomicReference<?>)get(fixture.host,"serialInputRevoked")).get()==null
                    &&"episode".equals(((java.util.concurrent.atomic.AtomicReference<?>)get(fixture.host,"serialInputSignal")).get()),
                    "旧代次迟到active和inactive都不能撤销当前输入许可");
        }
    }
    private static void staleStopSignal()throws Exception {
        try(Fixture fixture=new Fixture()){
            fixture.start();java.util.concurrent.locks.ReentrantLock lock=(java.util.concurrent.locks.ReentrantLock)get(fixture.host,"walkLock");
            java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
            lock.lock();try{
                Thread client=new Thread(()->{fixture.host.enqueuePause();done.countDown();});client.start();
                check(done.await(500,java.util.concurrent.TimeUnit.MILLISECONDS),"旧停止请求已进入独立队列");
            }finally{lock.unlock();}
            @SuppressWarnings("unchecked") java.util.concurrent.atomic.AtomicReference<Object> queued=(java.util.concurrent.atomic.AtomicReference<Object>)get(fixture.host,"commands");
            Object marker=((java.util.concurrent.atomic.AtomicReference<?>)get(fixture.host,"stopRequest")).get();
            queued.set(marker);set(fixture.host,"episode","new-episode");
            check(Boolean.FALSE.equals(invoke(fixture.host,"stopRequestedFor",new Class<?>[]{String.class},"new-episode")),
                    "旧代次待停止消息也不能成为新轮次中途访问屏障");
            invoke(fixture.host,"serviceStopRequest",new Class<?>[0]);
            check(queued.get()==marker&&((SerialRouteRun)get(fixture.host,"serialRun")).running(),
                    "旧代次停止只拒绝旧请求，不清当前队列或停止当前运行器");
            queued.set(null);
        }
    }

    private static void asyncInputRevocation()throws Exception {
        try(Fixture fixture=new Fixture()){
            fixture.start();Object port=get(fixture.host,"serialPort");fixture.pending(port);
            set(fixture.host,"published",Collections.singletonMap("serialRouteRunning",true));
            Object runId=get(fixture.host,"serialSupplyRunId");
            fixture.host.confirmSerialInputLock("episode",runId,true);
            check(get(fixture.host,"serialInputEpisode")==null,
                    "客户端active只发布纯消息，不直接改服务端执行许可");
            fixture.host.confirmSerialInputLock("episode",runId,false);
            fixture.host.confirmSerialInputLock("episode",runId,true);
            try{invoke(fixture.host,"requireSerialAccess",new Class<?>[]{String.class},"episode");throw new AssertionError("撤销后新动作不可通过");}
            catch(IllegalStateException rejected){checks++;}
            invoke(fixture.host,"serviceSerialRoute",new Class<?>[0]);
            check(!((SerialRouteRun)get(fixture.host,"serialRun")).running()&&fixture.mutations==0,
                    "迟到active确认不能取消本轮粘性撤销或派发旧pending");
            fixture.start();
            check(((java.util.concurrent.atomic.AtomicReference<?>)get(fixture.host,"serialInputRevoked")).get()==null,
                    "显式新开始清除旧轮撤销消息，但仍等待新遮罩确认");
            fixture.host.confirmSerialInputLock("stale-episode",get(fixture.host,"serialSupplyRunId"),true);
            check(((java.util.concurrent.atomic.AtomicReference<?>)get(fixture.host,"serialInputSignal")).get()==null,
                    "旧世界active不能成为新执行许可");
        }
    }
    private static void asyncPauseCommand()throws Exception {
        try(Fixture fixture=new Fixture()){
            fixture.start();Object port=get(fixture.host,"serialPort");fixture.pending(port);
            java.util.concurrent.locks.ReentrantLock lock=(java.util.concurrent.locks.ReentrantLock)get(fixture.host,"walkLock");
            java.util.concurrent.atomic.AtomicReference<String> command=new java.util.concurrent.atomic.AtomicReference<String>();
            java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
            lock.lock();
            try{
                Thread client=new Thread(()->{command.set(fixture.host.enqueuePause());done.countDown();});client.start();
                check(done.await(500,java.util.concurrent.TimeUnit.MILLISECONDS)&&command.get()!=null,
                        "事务持锁期间Esc通过独立有界停止队列返回");
                invoke(fixture.host,"serviceStopRequest",new Class<?>[0]);
                check(command.get().equals(get(fixture.host,"completedCommandId"))&&fixture.mutations==0
                        &&!((SerialRouteRun)get(fixture.host,"serialRun")).running(),"服务端确认同commandId且取消待动作，不重发");
                check(((java.util.concurrent.atomic.AtomicReference<?>)get(fixture.host,"stopRequest")).get()==null,
                        "服务端消费停止请求后不在下一轮回放");
            }finally{lock.unlock();}
        }
    }

    private static void serialEntryIgnoresHistory()throws Exception {
        try(Fixture fixture=new Fixture()){
            Map<String,Object> state=new LinkedHashMap<String,Object>();state.put("hostState","READY");
            state.put("serialRouteNeedsReview",true);state.put("unconfirmedTaskAction",true);state.put("retiredTaskUnconfirmed",true);
            state.put("taskRecovery",data("source","ACTIVE","phase","WAITING_PROCESS","taskId","other-task"));
            // 不带receiver；旧receiver及旧任务不参与本次串行入口判定。
            SerialRoute route=new SerialRoute("world",PLAYER,0,fixture.route.nodes);
            String reason=(String)invokeStatic(TaskControlClient.class,"serialStartReason",
                    new Class<?>[]{SerialRoute.class,Map.class,StationBindings.class,ExecutionPlan.class},route,state,null,fixture.plan);
            check(reason.isEmpty(),"串行入口不要求成品箱、不使用旧历史作屏障："+reason);
        }
    }

    private static void damagedHistoryDoesNotPreventLoad()throws Exception {
        try(Fixture fixture=new Fixture()){
            Path saves=Files.createDirectories(fixture.instance.resolve("saves"));Path save=Files.createDirectory(saves.resolve("FreshHistory"));
            Path data=Files.createDirectories(save.resolve("data/gtnhwalking"));
            Path oldWal=data.resolve("task-runtime.json"),oldSerial=data.resolve("serial-route-runtime.json");
            byte[] broken="not a task record".getBytes(StandardCharsets.UTF_8);
            Files.write(oldWal,broken);Files.write(oldSerial,broken);
            Class<?> type=Class.forName("org.betterautosteve.client.TaskRuntimeHost$LoadWorld");
            Constructor<?> constructor=type.getDeclaredConstructor(Path.class,Path.class);constructor.setAccessible(true);
            Object loader=constructor.newInstance(save,fixture.instance);
            Object loaded=invoke(loader,"call",new Class<?>[0]);
            check(loaded!=null&&get(loaded,"saved")==null,"损坏旧任务文件不阻止当前世界身份加载");
            check(Arrays.equals(broken,Files.readAllBytes(oldWal))&&Arrays.equals(broken,Files.readAllBytes(oldSerial)),
                    "忽略旧日志不删除或改写旧文件");
        }
    }

    private static void serialEnqueueIgnoresRetiredAndArchive()throws Exception {
        try(Fixture fixture=new Fixture()){
            Class<?> retired=Class.forName("org.betterautosteve.client.TaskRuntimeHost$RetiredContext");
            Constructor<?> retire=retired.getDeclaredConstructors()[0];retire.setAccessible(true);
            set(fixture.host,"retiredContext",retire.newInstance(fixture.runtime,fixture.ready,Collections.emptyMap()));
            Class<?> archive=Class.forName("org.betterautosteve.client.TaskRuntimeHost$EpochArchive");
            Constructor<?> archiving=archive.getDeclaredConstructors()[0];archiving.setAccessible(true);
            set(fixture.host,"epochArchive",archiving.newInstance(fixture.runtime,null,Collections.emptyList(),
                    CompletableFuture.completedFuture(null),null,false,false));
            Class<?> close=Class.forName("org.betterautosteve.client.TaskRuntimeHost$TreeCloseRequest");
            Constructor<?> closing=close.getDeclaredConstructors()[0];closing.setAccessible(true);
            set(fixture.host,"treeClose",closing.newInstance("world","episode",PLAYER,0));
            set(fixture.host,"treeCloseStatus",Collections.singletonMap("state","READY"));
            set(fixture.host,"published",Collections.singletonMap("defaultContainerReady",true));
            String command=fixture.host.enqueueSerialStartAfterHandoff(fixture.plan,fixture.route,null,"episode");
            check(command!=null,"串行入队不被历史退役或归档状态挡住");
            Object queued=((java.util.concurrent.atomic.AtomicReference<?>)get(fixture.host,"commands")).getAndSet(null);
            invoke(queued,"execute",new Class<?>[0]);
            check(((SerialRouteRun)get(fixture.host,"serialRun")).running(),"历史任务状态不影响串行命令执行");
            check(get(fixture.host,"epochArchive")==null,"开始新任务清除旧归档后续动作");
        }
    }

    private static void isolatesAccessKernels()throws Exception {
        try(Fixture fixture=new Fixture()){
            GenericFluidTransfer oldFluid=(GenericFluidTransfer)proxyKernel(GenericFluidTransfer.class,"Access");
            InventoryLogisticsAdapter oldInventory=(InventoryLogisticsAdapter)proxyKernel(InventoryLogisticsAdapter.class,"Access",String.class,"world");
            set(oldFluid,"unknown",true);set(oldInventory,"uncertain",true);
            set(fixture.host,"fluidTransfer",oldFluid);set(fixture.host,"logisticsInventory",oldInventory);
            fixture.start();Object first=get(get(fixture.host,"serialPort"),"access");
            check(get(first,"fluids")==null&&get(first,"inventory")==null,"新串行端口不继承Host旧未知内核");
            GenericFluidTransfer freshFluid=(GenericFluidTransfer)proxyKernel(GenericFluidTransfer.class,"Access");
            InventoryLogisticsAdapter freshInventory=(InventoryLogisticsAdapter)proxyKernel(InventoryLogisticsAdapter.class,"Access",String.class,"world");
            set(first,"fluids",freshFluid);set(first,"inventory",freshInventory);set(fixture.host,"serialInputEpisode","episode");
            check(((SerialRouteWorldPort.Access)first).fluidTransfer()==freshFluid,"流体动作使用本轮私有内核");
            check(invoke(first,"inventory",new Class<?>[0])==freshInventory,"物品动作使用本轮私有内核");
            check(!freshFluid.needsRescan()&&!freshInventory.needsRescan()&&oldFluid.needsRescan()&&oldInventory.needsRescan(),
                    "旧未知状态既不污染新内核，也不被清除");
            set(freshFluid,"unknown",true);set(freshInventory,"uncertain",true);
            fixture.start();Object second=get(get(fixture.host,"serialPort"),"access");
            check(second!=first&&get(second,"fluids")==null&&get(second,"inventory")==null,"再次开始不复用上一轮未知内核");
            check(get(fixture.host,"fluidTransfer")==oldFluid&&get(fixture.host,"logisticsInventory")==oldInventory,
                    "串行内核隔离不改写旧Host内核证据");
        }
    }

    private static void serialEntityReplacementIgnoresOldDurability()throws Exception {
        try(Fixture fixture=new Fixture()){
            TaskSession old=new TaskSession(fixture.plan,"late-old-task","world");old.start();
            TaskRuntimeStore.Envelope saved=new TaskRuntimeStore.Envelope(old.checkpoint(),fixture.configuration,null,Collections.<TransferReceipt>emptyList());
            set(fixture.ready,"saved",saved);
            check(!fixture.runtime.contextDurableForReplacement(saved),"空旧Runtime与持久任务不满足旧耐久替换条件");
            fixture.start();Object previousPort=get(fixture.host,"serialPort");
            Player next=new Player();set(fixture.host,"contextRecovery",true);set(fixture.host,"replacementPlayer",next);
            set(fixture.host,"replacementWorld",next.worldObj);
            Constructor<?> files=fixture.ready.getClass().getDeclaredConstructor(Path.class,String.class);files.setAccessible(true);
            Object loaded=files.newInstance(fixture.instance,"world");
            // 模拟旧WAL在读取期间更新；当前串行上下文不能依赖旧会话快照相等。
            old.pause();TaskRuntimeStore.Envelope changed=new TaskRuntimeStore.Envelope(old.checkpoint(),fixture.configuration,null,Collections.<TransferReceipt>emptyList());
            set(loaded,"saved",changed);
            NearbyInventoryAdapter inventory=(NearbyInventoryAdapter)proxyKernel(NearbyInventoryAdapter.class,"Access",String.class,"world");
            WorkbenchAdapter bench=(WorkbenchAdapter)proxyKernel(WorkbenchAdapter.class,"Access",String.class,"world");
            invoke(fixture.host,"installReplacementContext",new Class<?>[]{Object.class,Object.class,loaded.getClass(),NearbyInventoryAdapter.class,WorkbenchAdapter.class},
                    next,next.worldObj,loaded,inventory,bench);
            check(get(fixture.host,"runtime")==fixture.runtime&&Boolean.TRUE.equals(get(fixture.host,"serialMode")),
                    "同UUID新实体保留旧Runtime证据和串行模式");
            check(get(fixture.host,"serialPort")==null&&get(fixture.host,"serialRun")==null&&"READY".equals(get(fixture.host,"hostState")),
                    "实体替换撤销旧端口/进度并恢复入口");
            String episode=(String)get(fixture.host,"episode");
            invoke(fixture.host,"startSerialRoute",new Class<?>[]{ExecutionPlan.class,SerialRoute.class,StationBindings.class,String.class,List.class},
                    fixture.plan,fixture.route,null,episode,Collections.emptyList());
            check(get(fixture.host,"serialPort")!=previousPort&&((SerialRouteRun)get(fixture.host,"serialRun")).running(),
                    "旧WAL晚到变化不阻止新实体开始当前路线");
            check(fixture.port.reads==0&&get(loaded,"saved")==changed,"恢复及新开始不读取旧库存、不替换旧持久证据");
        }
    }

    private static Object proxyKernel(Class<?> kernel,String inner,Object... extra)throws Exception {
        Class<?> access=Class.forName(kernel.getName()+"$"+inner);
        Object proxy=Proxy.newProxyInstance(access.getClassLoader(),new Class<?>[]{access},(object,method,args)->{
            if("discardRead".equals(method.getName())){return null;}
            throw new AssertionError("不能调用旧内核或在上下文安装时执行："+method.getName());
        });
        Class<?>[] signature=extra.length==0?new Class<?>[]{access}:new Class<?>[]{access,(Class<?>)extra[0]};
        Constructor<?> constructor=kernel.getDeclaredConstructor(signature);constructor.setAccessible(true);
        return extra.length==0?constructor.newInstance(proxy):constructor.newInstance(proxy,extra[1]);
    }

    private static final class Fixture implements AutoCloseable {
        final TaskRuntimeHost host;final Path instance;final Object ready;final Player player=new Player();final ExecutionPlan plan;
        final TaskConfiguration configuration;final SerialRoute route;final OldPort port=new OldPort();final TaskRuntime runtime;
        int mutations;
        Fixture()throws Exception {
            instance=Files.createTempDirectory(Paths.get("build"),"serial-fresh-host-").resolve("test-instance-fresh");
            Files.createDirectories(instance);Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
            host=new TaskRuntimeHost(instance);runtime=new TaskRuntime(port);set(host,"runtime",runtime);
            plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","product",2,2,
                    Collections.singletonMap("input",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
            List<Binding> bindings=new ArrayList<Binding>();
            for(int slot=0;slot<36;slot++){bindings.add(new Binding(0,Role.BACKPACK,Endpoint.player("world",0,PLAYER,"player-main",1,slot)));}
            for(Role role:Arrays.asList(Role.SOURCE,Role.INPUT,Role.OUTPUT,Role.DEPOSIT)){
                bindings.add(new Binding(0,role,Endpoint.inventory("world",0,role.ordinal()+1,4,0,8,0,1)));
            }
            configuration=new TaskConfiguration("world",1,bindings);
            Endpoint input=configuration.bindingsFor(0,Role.INPUT).get(0),output=configuration.bindingsFor(0,Role.OUTPUT).get(0);
            route=new SerialRoute("world",PLAYER,0,Arrays.asList(new SerialRoute.Node("first",SerialRoute.Kind.ITEM_INPUT,"input",1,input,null),
                    new SerialRoute.Node("second",SerialRoute.Kind.ITEM_OUTPUT,"product",2,output,null)))
                    .withReceiver(configuration.bindingsFor(0,Role.DEPOSIT).get(0),Collections.singletonList(0));
            set(host,"owner",Thread.currentThread());set(host,"episode","episode");set(host,"publishedEpisode","episode");
            set(host,"hostState","READY");set(host,"player",player);set(host,"world",player.worldObj);
            Class<?> files=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");
            Constructor<?> create=files.getDeclaredConstructor(Path.class,String.class);create.setAccessible(true);ready=create.newInstance(instance,"world");
            set(host,"ready",ready);Files.createDirectories(((Path)get(ready,"taskPath")).getParent());
            Class<?> access=Class.forName("org.betterautosteve.inventory.NearbyInventoryAdapter$Access");
            Object proxy=Proxy.newProxyInstance(access.getClassLoader(),new Class<?>[]{access},(object,method,args)->{
                throw new AssertionError("开始前不调用旧库存适配："+method.getName());
            });
            Constructor<?> adapter=NearbyInventoryAdapter.class.getDeclaredConstructor(access,String.class);adapter.setAccessible(true);
            set(host,"adapter",adapter.newInstance(proxy,"world"));
        }
        void start()throws Exception {invoke(host,"startSerialRoute",new Class<?>[]{ExecutionPlan.class,SerialRoute.class,StationBindings.class,String.class,List.class},plan,route,null,"episode",Collections.emptyList());}
        void pending(Object target)throws Exception {
            Class<?> mutation=Class.forName("org.betterautosteve.client.SerialRouteWorldPort$Mutation");
            Object action=Proxy.newProxyInstance(mutation.getClassLoader(),new Class<?>[]{mutation},(proxy,method,args)->{
                if("station".equals(method.getName())){return null;}
                if("execute".equals(method.getName())){mutations++;}
                return Collections.singletonMap("cancelled",true);
            });
            Class<?> pending=Class.forName("org.betterautosteve.client.SerialRouteWorldPort$Pending");
            Constructor<?> create=pending.getDeclaredConstructor(mutation,long.class,boolean.class);create.setAccessible(true);
            Object value=create.newInstance(action,1L,true);set(value,"file",CompletableFuture.completedFuture(null));set(target,"pending",value);
        }
        @Override public void close(){host.close();}
    }
    public static final class Player {
        public final WalkingReachFixture worldObj=new WalkingReachFixture(9,4,0);
        public final WalkingReachFixture theItemInWorldManager=worldObj;
        public float getEyeHeight(){return 1.62F;}
        public int dimension;public double posX,posY,posZ,rotationYaw,rotationPitch;
        public final Container inventoryContainer=new Container();public Object openContainer=inventoryContainer;public final Inventory inventory=new Inventory();
        public UUID getUniqueID(){return UUID.fromString(PLAYER);}
    }
    public static final class Container {public int dragEvent;public final Set<Object> dragSlots=new HashSet<Object>();}
    public static final class Inventory {public Object itemStack;}
    private static final class OldPort implements TaskRuntime.Ports {
        int reads;
        public TaskRuntime.Slot read(Endpoint endpoint){reads++;throw new AssertionError("不能读取旧任务库存");}
        public void validateWorkbench(Endpoint endpoint){throw new AssertionError("不能恢复旧工作台");}
        public Future<Void> write(TaskRuntimeStore.Envelope envelope){throw new AssertionError("不能改写旧任务");}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("不能重放旧搬运");}
    }
    private interface Action {void run()throws Exception;}
    private static void run(List<String> failures,String label,Action action){try{action.run();}catch(Exception|AssertionError error){failures.add(label+"："+error.getMessage());}}
    private static void check(boolean condition,String reason){checks++;if(!condition){throw new AssertionError(reason);}}
    private static Map<String,Object> data(Object... pairs){
        Map<String,Object> result=new LinkedHashMap<String,Object>();
        for(int index=0;index<pairs.length;index+=2){result.put((String)pairs[index],pairs[index+1]);}
        return result;
    }
    private static Object get(Object target,String name)throws Exception {Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);}
    private static void set(Object target,String name,Object value)throws Exception {Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
    private static Object invoke(Object target,String name,Class<?>[] signature,Object...args)throws Exception {return call(target.getClass(),target,name,signature,args);}
    private static Object invokeStatic(Class<?> type,String name,Class<?>[] signature,Object...args)throws Exception {return call(type,null,name,signature,args);}
    private static Object call(Class<?> type,Object target,String name,Class<?>[] signature,Object...args)throws Exception {
        Method method=type.getDeclaredMethod(name,signature);method.setAccessible(true);
        try{return method.invoke(target,args);}catch(InvocationTargetException error){
            if(error.getCause() instanceof Exception){throw (Exception)error.getCause();}
            if(error.getCause() instanceof AssertionError){throw (AssertionError)error.getCause();}throw error;
        }
    }
}
