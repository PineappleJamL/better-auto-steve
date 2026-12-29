package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 无法核实的库存不能当零库存，也不能中止对独立材料的检查。 */
public final class PreflightSourceRecoveryTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001",WATER="5:water:null";
    private final SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
    private final List<Integer> reads=new ArrayList<>();
    private final List<SerialRoute.Node> nodes=new ArrayList<>();
    private final List<Group> groups=new ArrayList<>();
    private final List<ExecutionPlan.Node> recipes=new ArrayList<>();

    private PreflightSourceRecoveryTest()throws Exception {access.autoProduce=false;}
    public static void main(String[] args)throws Exception {
        remoteFallbackRefreshesPreflightView();
        for(String mode:Arrays.asList("shared","output","walk","tank","capacity","permission")){
            new PreflightSourceRecoveryTest().run(mode);
        }
        for(String reason:Arrays.asList("催化剂输入布局与已绑定机器不符","当前玩家无权使用催化剂机器",
                "催化剂需要 GT 基础机器的实体输入槽","催化剂机器输入范围无效","机器使用自定义输入槽",
                "私有GT机器不属于当前玩家","请先正常打开该GT机器完成所有权认领")){
            ReflectiveOperationException failure=new ReflectiveOperationException(reason);
            check(StorageUnavailable.localPreflight(failure)&&StorageUnavailable.localRead(failure),
                    "只读催化剂槽失败仍检查其它材料 "+reason);
            check(!StorageUnavailable.reading(failure),"执行阶段不得跳过催化剂槽");
        }
        for(String reason:Arrays.asList("催化剂实物读取期间机器已改变","通用库存距离、原生访问权限或当前站点变化",
                "分片库存上下文或权限变化","催化剂搬运结果待核对，禁止重发；请检查原生窗口及光标")){
            check(!StorageUnavailable.localPreflight(new ReflectiveOperationException(reason)),"状态变化须中止整轮 "+reason);
        }
        System.out.println("PreflightSourceRecoveryTest passed");
    }
    private static void remoteFallbackRefreshesPreflightView()throws Exception{
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.singletonMap("iron",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("remote-fallback",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint store=at(2,0),input=at(8,0),output=at(8,1);
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(input,"iron"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.itemKey(output,"product"),Capacity.item(64,64));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"iron",1,input,null),
                new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"product",1,output,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new Group(0,"recipe",
                        Arrays.asList("input","output"),limits)),Collections.emptyList()));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(store,2);
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.autoProduce=false;access.remoteUnavailableX=2;
        access.values.put(store.physicalSlotId(),new Stack("iron",1,64,64));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        ChainStock ledger=new ChainStock();
        SerialRecipePlan.Result result=null;
        for(int tick=0;tick<100&&result==null;tick++){
            access.sequence++;
            result=port.pollPreflight(ledger,Collections.emptyMap());
        }
        check(result!=null&&result.supplyMissing.isEmpty()&&result.missing.isEmpty()
                &&access.remoteSourceReads>0&&access.nearSourceReads>0,
                "远读失败后现场读到唯一所需材料，必须用新快照计算，不得继续报告缺料 "+
                        (result==null?"pending":result.supplyMissing)+"/"+access.remoteSourceReads+"/"+access.nearSourceReads);
        SerialRouteWorldPort child=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        ChainStock branch=ledger.copy();
        result=null;
        for(int tick=0;tick<100&&result==null;tick++){
            access.sequence++;result=child.pollPreflight(branch,Collections.singletonMap(0,1L));
        }
        check(result!=null&&result.supplyMissing.size()==1&&result.supplyMissing.get(0).amount==1
                &&access.actions.isEmpty()&&!Files.exists(access.file),"主树用尽的唯一实物不得再供补料树使用");
    }
    private static Endpoint at(int x,int slot){return Endpoint.inventory("world",0,x,4,0,2,slot,1);}
    private void add(int id,String product,String material,boolean checkCapacity){
        String recipe="recipe"+id,in="in"+id,out="out"+id;
        Endpoint target=at(8+id,1),input=at(8+id,0);
        Address liquid=new Address("world",0,12+id,4,0,1);
        boolean fluid=WATER.equals(material);
        recipes.add(new ExecutionPlan.Node(id,recipe,product,1,1,fluid?Collections.emptyMap():Collections.singletonMap(material,1L),
                Collections.emptyMap(),fluid?Collections.singletonMap(material,1000L):Collections.emptyMap(),Collections.emptyList(),true));
        nodes.add(fluid?new SerialRoute.Node(in,SerialRoute.Kind.FLUID_INPUT,material,1000,null,liquid)
                :new SerialRoute.Node(in,SerialRoute.Kind.ITEM_INPUT,material,1,input,null));
        nodes.add(new SerialRoute.Node(out,SerialRoute.Kind.ITEM_OUTPUT,product,1,target,null));
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(target,product),Capacity.item(64,64));
        if(!fluid){limits.put(SerialRecipeConfiguration.itemKey(input,material),Capacity.item(64,64));}
        else if(!checkCapacity){limits.put(SerialRecipeConfiguration.fluidKey(liquid,material),Capacity.fluid(4000));}
        groups.add(new Group(id,recipe,Arrays.asList(in,out),limits));
    }
    private void run(String mode)throws Exception{
        boolean capacity=mode.equals("capacity"),fluid=capacity||mode.equals("tank");
        add(0,"plate",fluid?WATER:"iron",capacity);
        add(1,"wire","copper",false);
        ExecutionPlan plan=ExecutionPlan.compile("two",recipes,Arrays.asList(0,1));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0);
        if(mode.equals("shared")){
            saved=saved.putStorageContainer(at(2,0),2).putStorageContainer(at(6,0),2);
            access.remoteUnavailableX=2;
            access.values.put(at(6,1).physicalSlotId(),new Stack("wire",1,64,64));
        }
        if(fluid){
            saved=saved.putFluidPort(0,Role.SOURCE,WATER,new Address("world",0,3,4,0,1));
            access.realFluid=true;access.fluidTotals=Collections.emptyMap();access.fluidByPort=new LinkedHashMap<>();
            access.fluidByPort.put(3,2000);
        }
        access.delayWalk=mode.equals("walk");
        access.failWalkAt=8;
        SerialRouteWorldPort.Access wrapped=(SerialRouteWorldPort.Access)Proxy.newProxyInstance(
                getClass().getClassLoader(),new Class<?>[]{SerialRouteWorldPort.Access.class},(proxy,method,args)->{
                    String name=method.getName();
                    if("releaseStorageWalk".equals(name)){access.walk=null;return null;}
                    if("pollSourceSlots".equals(name)||"pollRemoteSourceSlots".equals(name)){
                        int x=((Endpoint)((List<?>)args[0]).get(0)).x;reads.add(x);
                        if(x==2&&"pollSourceSlots".equals(name)){throw new ReflectiveOperationException("通用库存站点未加载");}
                    }
                    if("pollRead".equals(name)){
                        int x=((Endpoint)args[0]).x;reads.add(x);
                        if(x==8&&mode.equals("output")){throw new ReflectiveOperationException("通用库存站点未加载");}
                        if(x==8&&mode.equals("permission")){throw new ReflectiveOperationException("分片库存上下文或权限变化");}
                    }
                    if("pollFluid".equals(name)||"pollBoundInput".equals(name)){
                        int x=((Address)args[0]).x;reads.add(x);
                        if(x==12||mode.equals("tank")){throw new ReflectiveOperationException("流体站点未加载");}
                    }
                    try{return method.invoke(access,args);}catch(InvocationTargetException error){throw error.getCause();}
                });
        SerialRouteWorldPort port=new SerialRouteWorldPort(wrapped,()->access.sequence,route,plan,"episode",saved);
        ChainStorage storage=new ChainStorage(Collections.singletonList(saved));
        port.useStorage(storage);
        ChainStock ledger=new ChainStock();
        for(int tick=0;tick<100;tick++){
            access.sequence++;
            SerialRecipePlan.Result result;
            try{result=port.pollPreflight(ledger,Collections.emptyMap());}
            catch(Exception failure){
                if(mode.equals("permission")){
                    check(!StorageUnavailable.localPreflight(failure)&&!port.skipUnavailablePreflight(failure),
                            "权限变化不能按单个来源不可用继续");
                    return;
                }
                if(port.skipUnavailablePreflight(failure)){continue;}
                throw failure;
            }
            if(result==null){continue;}
            ChainPreflight.Job job=new ChainPreflight.Job("root",plan,route,null,saved,null);
            ChainPreflight.Scan scan=ChainPreflight.Scan.read(job,port,result);
            check(!port.preflightProblems().isEmpty()&&!scan.problems.isEmpty(),mode+" 存在未知来源时不得放行");
            check(!port.skipUnavailablePreflight(new ReflectiveOperationException("通用库存站点未加载")),
                    "盘点结束后没有可跳过的来源");
            check(access.actions.isEmpty()&&access.transferAttempts==0&&access.fluidWrites==0&&!Files.exists(access.file),
                    mode+" 预检不能写前记录或搬运");
            if(mode.equals("shared")){
                check(reads.contains(6)&&access.reached.stream().anyMatch(point->point.x==2)&&scan.needs.isEmpty(),"依赖未知仓时到站失败应报告未核实，不能报确定缺量");
            }else{
                check(reads.contains(9),mode+" 不能漏掉第二个输出槽");
                check(!port.uncertainPreflight("copper",false),mode+" 独立配方材料仍可确定");
                if(!capacity){check(port.uncertainPreflight(fluid?WATER:"iron",fluid),mode+" 未知成品应影响其生产材料");}
                check(scan.needs.size()==1&&scan.needs.get(0).missing.identity.equals("copper"),mode+" 保留独立缺口，不报未知缺量");
            }
            return;
        }
        throw new AssertionError(mode+" 预检未在预算内结束 "+reads);
    }
    private static void check(boolean pass,String reason){if(!pass){throw new AssertionError(reason);}}
}
