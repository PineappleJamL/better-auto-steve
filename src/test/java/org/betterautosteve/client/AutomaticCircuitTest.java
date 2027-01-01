package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.inventory.CircuitTestFixture;
import org.betterautosteve.inventory.GtVirtualCircuit;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.*;

/** 用真实节点、写前记录和虚拟电路协调器重放高炉换方，物品与原生槽由夹具提供。 */
public final class AutomaticCircuitTest {
    private static final String RAW="23:gregtech:gt.metaitem.01:2037:null";
    private static final String OUT="23:gregtech:gt.metaitem.03:32190:null";
    private static final String KEY="{\"handlerName\":\"gt.recipe.blastfurnace\",\"ingredients\":["
            +"{\"Count\":1,\"Damage\":2037,\"strId\":\"gregtech:gt.metaitem.01\"}],"
            +"\"result\":{\"Count\":0,\"Damage\":32190,\"strId\":\"gregtech:gt.metaitem.03\"}}";
    private static final String REQUIRED=KEY.replace("],",",{\"Count\":0,\"Damage\":10,\"strId\":\"gregtech:gt.integrated_circuit\"}],");
    private static Endpoint bus(int x){return Endpoint.block("world",0,x,66,26,GtVirtualCircuit.ADAPTER,1,0,-1);}
    private final FakeAccess access=new FakeAccess();
    private final CircuitTestFixture fixture=new CircuitTestFixture();
    private final List<Endpoint> left=new ArrayList<>();
    private final List<Integer> visited=new ArrayList<>();
    private final SerialRouteWorldPort port;
    private final SerialRouteRun run;
    private boolean busy,replaced;
    private int current=-1;
    private String owner="blast";
    private boolean sawResult,sawFollowup;
    private int cleanupPolls;

    private AutomaticCircuitTest(String key,int count,boolean explicit)throws Exception {
        this(key,count,explicit,false);
    }
    private AutomaticCircuitTest(String key,int count,boolean explicit,boolean linked)throws Exception {
        Endpoint input=Endpoint.inventory("world",0,21,66,26,5,0,2);
        Endpoint output=Endpoint.inventory("world",0,21,66,27,4,0,0);
        for(int i=0;i<count;i++){left.add(bus(21+i));}
        access.delayWalk=true;access.autoProduce=false;access.recipeProduction=true;
        access.recipeOutput=output;access.recipeOutputs.put(input.physicalSlotId(),new FakeAccess.Produced(OUT,output));
        access.bag.set(0,new Stack(RAW,1,64,64));
        fixture.setting=7;fixture.pollsPerCapture=1;
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(10,key,OUT,1,1,Collections.singletonMap(RAW,1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("blast",Collections.singletonList(recipe),Collections.singletonList(10));
        List<SerialRoute.Node> nodes=new ArrayList<>();
        if(explicit){nodes.add(new SerialRoute.Node("ten",SerialRoute.Kind.SET_CIRCUIT,null,10,bus(21),null));}
        nodes.add(new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,RAW,1,input,null));
        nodes.add(new SerialRoute.Node("collect",SerialRoute.Kind.ITEM_OUTPUT,OUT,1,output,null));
        Map<String,Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(input,RAW),Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(output,OUT),Capacity.item(64,64));
        List<String> ids=new ArrayList<>();for(SerialRoute.Node n:nodes){ids.add(n.id);}
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,nodes)
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(10,key,ids,caps))));
        Class<SerialRouteWorldPort.Access> api=SerialRouteWorldPort.Access.class;
        SerialRouteWorldPort.Access combined=(SerialRouteWorldPort.Access)Proxy.newProxyInstance(
                api.getClassLoader(),new Class<?>[]{api},(proxy,method,args)->{
                    if("circuit".equals(method.getName())){return fixture.adapter();}
                    if("pollNativeInputCleanup".equals(method.getName())&&"old".equals(args[1])){
                        if(++cleanupPolls==1){
                            access.values.remove(input.physicalSlotId());
                            access.bag.set((Integer)args[2],new Stack("old",1,64,64));
                            return SerialRouteRun.Progress.busy();
                        }
                        return SerialRouteRun.Progress.done();
                    }
                    Object result;
                    try{result=method.invoke(access,args);}catch(InvocationTargetException error){throw error.getCause();}
                    if("reach".equals(method.getName())&&Boolean.TRUE.equals(result)){
                        Endpoint at=(Endpoint)args[0];
                        if(GtVirtualCircuit.ADAPTER.equals(at.adapter)&&current!=at.x){
                            current=at.x;visited.add(current);fixture.setting=7;
                        }
                    }
                    return result;
                });
        port=new SerialRouteWorldPort(combined,()->access.sequence,route,plan,"episode",null,
                linked?SerialRouteRun.Missing.preflight(OUT,false,1,1):null);
        port.guard=new MachineGuard("circuit",(r,parts,ownership,selectedRecipe)->{
            if(fixture.setting==0){left.removeIf(e->e.x==current);}
            Stack slot=access.values.get(input.physicalSlotId());
            boolean old=slot!=null&&"old".equals(slot.item);
            return new MachineIsolation.Result(Collections.singleton(replaced?"changed":owner),false,busy,old,
                    busy?"机器正在加工":left.isEmpty()?"":"遗留电路",left);
        });
        run=new SerialRouteRun(route,port);
    }
    private void advance(int ticks){
        for(int i=0;i<ticks&&run.running();i++){
            access.sequence++;run.tick();
            sawResult|=String.valueOf(run.status().get("reason")).contains("已清空");
            String target=port.monitor.snapshot().target;
            sawFollowup|=sawResult&&target.contains("已清空")&&target.contains("物品投料");
        }
    }
    private void check(boolean ok,String why){
        if(!ok){throw new AssertionError(why+" "+run.status()+" visits="+visited+" setters="+fixture.setCalls+" "+access.actions);}
    }
    private void complete(int calls){
        advance(400);
        check("COMPLETED".equals(run.status().get("phase"))&&fixture.setCalls==calls
                &&access.actions.equals(Arrays.asList("FEED","COLLECT")),"先核实清空再投收一次");
    }
    public static void main(String[] args)throws Exception {
        AutomaticCircuitTest noCircuit=new AutomaticCircuitTest(REQUIRED,1,false);
        noCircuit.advance(100);
        Map<String,Object> guarded=noCircuit.run.status();
        noCircuit.check("BLOCKED".equals(guarded.get("phase"))
                &&Integer.valueOf(10).equals(guarded.get("failureRecipe"))
                &&"核对机器与电路".equals(guarded.get("failureStage"))
                &&"核对机器与电路".equals(guarded.get("failureAction"))
                &&guarded.get("failureProduct") instanceof String&&"(21,66,26)".equals(guarded.get("failureTarget"))
                &&guarded.get("reviewNodeId")==null&&Integer.valueOf(-1).equals(guarded.get("reviewIndex"))
                &&guarded.get("failureSlot")==null&&"NONE".equals(guarded.get("batchFeedState"))
                &&noCircuit.access.actions.isEmpty(),"批次电路核验失败须定位配方，不能推测第一步或伪造投料");
        AutomaticCircuitTest two=new AutomaticCircuitTest(KEY,2,false);
        two.complete(2);
        two.check(two.sawResult&&two.visited.equals(Arrays.asList(21,22))&&two.access.journalActionIds.size()==4
                &&!SerialRuntimeJournal.needsReview(two.access.file,"world"),"逐仓到站，四笔动作均独立确认");
        AutomaticCircuitTest old=new AutomaticCircuitTest(KEY,1,false);
        old.access.values.put(Endpoint.inventory("world",0,21,66,26,5,0,2).physicalSlotId(),new Stack("old",1,64,64));
        old.complete(1);
        old.check(old.cleanupPolls==2&&"old".equals(old.access.bag.get(1).item),"先确认原生清槽，再清空电路");
        two.check(two.sawFollowup,"投料时合成监控仍可见上一次清空结果");
        for(boolean explicit:new boolean[]{false,true}){
            AutomaticCircuitTest unknown=new AutomaticCircuitTest("未知配方",0,explicit);
            unknown.advance(180);
            unknown.check(!unknown.run.running()&&unknown.access.actions.isEmpty()&&unknown.fixture.setCalls==0,
                    "无法确认时，空槽和已配节点也应停止");
        }
        AutomaticCircuitTest idle=new AutomaticCircuitTest(KEY,1,false);
        idle.busy=true;idle.advance(80);
        idle.check(idle.run.running()&&idle.fixture.setCalls==0&&idle.access.actions.isEmpty(),"忙机不能写入");
        idle.busy=false;idle.complete(1);
        new AutomaticCircuitTest(KEY,0,false).complete(0);
        AutomaticCircuitTest configured=new AutomaticCircuitTest(REQUIRED,0,true);
        configured.complete(1);
        configured.check(configured.fixture.setting==10,"按已配置编号执行，不在结束时清空");
        for(String key:Arrays.asList("缺少配方证据",REQUIRED)){
            AutomaticCircuitTest denied=new AutomaticCircuitTest(key,1,false);
            denied.advance(160);
            denied.check(denied.fixture.setCalls==0&&denied.access.actions.isEmpty()&&!denied.run.running(),"未知或要求编程电路不得清空");
        }
        AutomaticCircuitTest missing=new AutomaticCircuitTest(REQUIRED,0,false);
        missing.advance(160);
        missing.check(missing.access.actions.isEmpty()&&!missing.run.running(),"空槽也不能绕过必需的电路设置");
        AutomaticCircuitTest future=new AutomaticCircuitTest(KEY,2,false);
        future.access.delayConfirmation=true;future.advance(100);
        future.check(future.fixture.setCalls==1&&future.access.delayedConfirmation!=null&&future.access.actions.isEmpty()
                &&future.visited.equals(Collections.singletonList(21)),"首仓回执未确认不能访问次仓");
        future.access.delayedConfirmation.complete(null);future.complete(2);
        AutomaticCircuitTest lost=new AutomaticCircuitTest(KEY,2,false);
        lost.access.lockedStation=22;lost.advance(200);
        lost.check(lost.fixture.setCalls==1&&!lost.run.running()&&lost.access.actions.isEmpty(),"次仓失权不得投料或重做首仓");
        AutomaticCircuitTest failure=new AutomaticCircuitTest(KEY,1,false);
        failure.fixture.throwAfterSet=true;failure.advance(200);
        failure.check(!failure.run.running()&&failure.fixture.setCalls==1&&failure.access.actions.isEmpty()
                &&SerialRuntimeJournal.needsReview(failure.access.file,"world"),"setter 后未知必须保留证据");
        AutomaticCircuitTest changed=new AutomaticCircuitTest(KEY,1,false);
        for(int i=0;i<100&&!changed.port.hasPending();i++){changed.advance(1);}
        changed.check(changed.port.hasPending()&&changed.fixture.setCalls==0,"存在独立写前屏障");
        changed.replaced=true;changed.advance(180);
        changed.check(!changed.run.running()&&changed.fixture.setCalls==0&&changed.access.actions.isEmpty(),"换机后不得继续");
        AutomaticCircuitTest stop=new AutomaticCircuitTest(KEY,1,false);
        for(int i=0;i<100&&!stop.port.hasPending();i++){stop.advance(1);}
        stop.run.pause();stop.port.discard();stop.advance(50);
        stop.check(stop.fixture.setCalls==0&&stop.access.actions.isEmpty(),"停止后未派发动作失效");
        AutomaticCircuitTest parent=new AutomaticCircuitTest(KEY,0,false);
        parent.busy=true;parent.owner="other";parent.advance(30);
        parent.check(parent.port.canYield(),"主批须保留独立机器占用");
        AutomaticCircuitTest linked=new AutomaticCircuitTest(KEY,1,false,true);
        linked.port.inheritSupplyStock(parent.port);
        linked.complete(1);
        AutomaticCircuitTest deniedClear=new AutomaticCircuitTest(KEY,1,false,true);
        deniedClear.port.inheritSupplyStock(parent.port);
        for(int i=0;i<100&&!deniedClear.port.hasPending();i++){deniedClear.advance(1);}
        deniedClear.check(deniedClear.port.hasPending(),"本批自动清零写前记录已就绪");
        deniedClear.fixture.reject=true;deniedClear.advance(100);
        Map<String,Object> state=deniedClear.run.status();
        deniedClear.check("BLOCKED".equals(state.get("phase"))&&"CONFIRMED".equals(state.get("feedState"))
                &&"NONE".equals(state.get("batchFeedState"))&&deniedClear.fixture.setCalls==0&&deniedClear.access.actions.isEmpty()
                &&String.valueOf(state.get("reason")).contains("旧编程电路未清空：编程电路写入前复核失败，未写入")
                &&!SerialRuntimeJournal.needsReview(deniedClear.access.file,"world"),"同轮其他分支已投，本补料批未投且确认未清电路");
        AutomaticCircuitTest second=new AutomaticCircuitTest(KEY,2,false);
        for(int i=0;i<200&&!(second.port.hasPending()&&second.current==22);i++){second.advance(1);}
        second.fixture.reject=true;second.advance(120);
        second.check("BLOCKED".equals(second.run.status().get("phase"))&&second.fixture.setCalls==1
                &&"(22,66,26)".equals(second.run.status().get("failureTarget")),"第二仓复核失败应定位实际清理站点");
        AutomaticCircuitTest delayed=new AutomaticCircuitTest(KEY,0,false,true);
        delayed.port.inheritSupplyStock(parent.port);
        delayed.access.delayConfirmation=true;delayed.advance(100);
        Map<String,String> awaiting=delayed.port.failureDetails();
        delayed.check("UNKNOWN".equals(awaiting.get("batchFeedState"))&&"UNKNOWN".equals(awaiting.get("feedState"))
                &&"true".equals(awaiting.get("feedConfirmed"))&&"NONE".equals(parent.port.failureDetails().get("batchFeedState")),
                "本批回执在途与其他分支的已投事实独立保留");
        delayed.access.delayedConfirmation.complete(null);
        for(int tick=0;tick<10&&!"CONFIRMED".equals(delayed.port.failureDetails().get("batchFeedState"));tick++){delayed.advance(1);}
        delayed.check("CONFIRMED".equals(delayed.port.failureDetails().get("batchFeedState")),"投料回执确认后再标已投");
        delayed.complete(0);
        delayed.check("NONE".equals(delayed.port.failureDetails().get("batchFeedState")),"已完成批次不遗留本批已投标记");
        for(boolean shared:new boolean[]{true,false}){
            AutomaticCircuitTest side=new AutomaticCircuitTest(KEY,1,false,true);
            if(shared){side.owner=parent.owner;}
            side.port.limitToBatch(parent.port);
            side.port.inheritSupplyStock(parent.port);
            ParallelBatch parallel=new ParallelBatch(parent.run,parent.port,side.port,null,false,parent.access.sequence);
            boolean returned=false,blocked=false;
            for(int tick=0;tick<400&&!returned&&!blocked;tick++){
                side.access.sequence=++parent.access.sequence;
                try{returned=parallel.tick(side.access.sequence,true);}
                catch(IllegalStateException conflict){blocked=true;}
            }
            side.check(shared?blocked&&side.fixture.setCalls==0&&side.access.actions.isEmpty()
                    :returned&&side.fixture.setCalls==1&&side.access.actions.equals(Arrays.asList("FEED","COLLECT")),
                    "并行链接必须先排除重叠的控制器，再清空独立机器");
            parallel.close();
        }
        AutomaticCircuitTest repeat=new AutomaticCircuitTest(KEY,2,false);
        for(int i=0;i<160&&!repeat.sawResult;i++){repeat.advance(1);}
        repeat.left.add(bus(21));repeat.advance(250);
        repeat.check(!repeat.run.running()&&repeat.fixture.setCalls==1&&repeat.access.actions.isEmpty(),
                "已清仓再出现电路时停止，不能反复清空");
        System.out.println("AutomaticCircuitTest passed: 23 scenarios");
    }
}
