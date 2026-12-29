package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 物品目标用现货抵扣，流体投入仍按实际加工份数核mB。 */
public final class FluidItemStockSessionTest {
    private static final String WATER="5:water:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private FluidItemStockSessionTest() { }
    public static void main(String[] args){satisfied();shortage();fluidReceipt();unselectedFluidProducer();legacy();malformed();System.out.println("FluidItemStockSessionTest: "+checks+" checks passed");}
    private static void satisfied(){
        Fixture f=new Fixture(6);TaskSession session=f.session();session.start();
        session.applyStockPlan(f.stock());
        check(session.state()==TaskSession.State.COMPLETED&&session.records().isEmpty(),"已有6个目标物品时零投料完成");
        TaskRuntimeStore.Envelope envelope=f.envelope(session);
        check(number(envelope.toData(),"runtimeSchema")==21&&number(envelope.session,"schemaVersion")==18,"独立runtime21/session18");
        TaskSession restored=envelope.restore("world");
        check(restored.stockFluidItems()&&restored.stockPlan()!=null&&restored.targetFor(0)==0&&restored.stepIndex()==1,"零目标决定完整重放");
        check(restored.plan.steps.get(0).node.target==6,"现货抵扣不改原树目标");
    }
    private static void shortage(){
        Fixture f=new Fixture(2);TaskSession session=f.session();session.start();session.applyStockPlan(f.stock());
        check(session.targetFor(0)==4&&session.runsFor(0)==2,"目标6现货2只加工4个两份");
        check(session.plan.steps.get(0).node.target==6,"缺口单独保存，不裁原目标");
        check(session.approvePrecheck(session.generation(),session.taskId,session.plan.snapshotId,"world",true,true,true,
                ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR),"实际单份预检");
        session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        check(session.fluidInputRequirements(session.batch()).get(WATER)==1000,"单份仍投入1000mB，未按缺口件数混淆单位");
        check(session.inputRequirements(session.batch()).get("flour")==1,"单份物品投入不受现货目标改变");
        TaskRuntimeStore.Envelope envelope=TaskRuntimeStore.Envelope.fromData(f.envelope(session).toData());
        TaskSession restored=envelope.restore("world");
        check(restored.stockPlan()!=null&&restored.batch()!=null&&restored.runsFor(0)==2,"已建立批次保存现货决定和剩余份数");
        check(restored.fluidInputRequirements(restored.batch()).get(WATER)==1000,"恢复后液量仍来自原每份配方");
    }
    private static void legacy(){
        Fixture f=new Fixture(2);TaskSession old=TaskSession.backpackPartialFluidGraphLogistics(f.plan,"old","world",f.inputs,false);old.start();
        reject(()->old.applyStockPlan(f.stock()),"旧17不能因新代码取得现货语义");
        TaskSession session=f.session();session.start();
        check(TaskSession.restore(session.checkpoint(),"world").stockPlan()==null,"首次决定前null字段可恢复但不授加工权");
        session.approvePrecheck(session.generation(),session.taskId,session.plan.snapshotId,"world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR);
        reject(()->session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE),"没有现货决定不能绕过检查直接投料");
        ExecutionPlan.Node fluid=new ExecutionPlan.Node(0,"fluid","steam",1000,1000,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(WATER,1000L),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan plan=ExecutionPlan.compile("fluid",Collections.singletonList(fluid),Collections.singletonList(0)).selectConfiguredNodes(Collections.singletonList(0));
        reject(()->TaskSession.backpackStockFluidGraphLogistics(plan,"invalid","world",Collections.emptyList(),false),"流体产物不得按件抵扣现货");
    }
    private static void unselectedFluidProducer(){
        Fixture f=new Fixture(2,true);TaskSession session=f.session();session.start();session.applyStockPlan(f.stock());
        check(session.plan.treeSteps.size()==2&&session.plan.steps.size()==1&&session.plan.steps.get(0).node.id==0,"未选流体上游保留在完整原树，不进入执行范围");
        check(session.stockPlan().targets.size()==1&&session.targetFor(0)==4,"现货决定只处理已选物品目标");
        session.approvePrecheck(session.generation(),session.taskId,session.plan.snapshotId,"world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR);session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        check(session.fluidInputRequirements(session.batch()).get(WATER)==1000,"未选上游不影响背包预装材料的实际单份mB");
        TaskSession restored=TaskRuntimeStore.Envelope.fromData(f.envelope(session).toData()).restore("world");
        check(restored.plan.sameTreeAndScope(f.plan)&&restored.plan.treeSteps.stream().filter(step->step.node.id==1).findFirst().get().node.target==2000,"StockPlan重放保完整流体上游目标与原scope");
        check(restored.plan.steps.get(0).node.target==6&&restored.targetFor(0)==4,"原物品目标6不被缺口4替换");
        ExecutionPlan both=f.plan.selectConfiguredNodes(Arrays.asList(1,0));
        reject(()->TaskSession.backpackStockFluidGraphLogistics(both,"selected-fluid","world",
                Collections.singletonList(MachineInputConfiguration.empty(both,0).assign(0,"flour")),false),"选中流体产物时仍不能使用物品现货决定");
    }
    private static void fluidReceipt(){
        Fixture f=new Fixture(2);TaskSession session=f.session();session.start();session.applyStockPlan(f.stock());
        session.approvePrecheck(session.generation(),session.taskId,session.plan.snapshotId,"world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR);session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        TaskSession.Pending action=session.beginFluid(TaskSession.Kind.FLUID_FEED,"feed-water",WATER,1000,3);
        GenericFluidPort.Address address=f.config.fluidBindings.get(0).address;
        GenericFluidTransfer.Request request=GenericFluidTransfer.Request.fromData(data("schemaVersion",2L,"kind","fluid-carrier-joint-request",
                "taskId",session.taskId,"snapshotId",session.plan.snapshotId,"actionId",action.actionId,"episode","episode","generation",action.generation,
                "bindingRevision",1L,"sequence",1L,"node",0,"address",address.toData(),"direction","CARRIER_TO_TANK","carrierSlot",3,"sourceSlot",2,
                "fluidIdentity",WATER,"amountMb",1000,"backpackBefore",bag(f.initial),"privateReserved",Collections.nCopies(36,0),
                "tanksBefore",Collections.singletonList(tank(0)),"carrierAfter",new WorkbenchTransaction.Stack("empty-cell",1,64,64).toData()));
        TaskRuntimeStore.Envelope pending=new TaskRuntimeStore.Envelope(session.checkpoint(),f.config,null,Collections.emptyList(),null,Collections.emptyList(),null,
                f.initial,Collections.nCopies(36,0),request,Collections.emptyList(),null);
        check(TaskRuntimeStore.Envelope.fromData(pending.toData()).restore("world").state()==TaskSession.State.NEEDS_CONFIRMATION,"21保留真实流体pending，恢复不重投");
        GenericFluidTransfer.Result result=GenericFluidTransfer.Result.fromData(data("schemaVersion",1,"kind","fluid-carrier-joint-result","request",request.toData(),
                "status","CONFIRMED","actualMb",1000,"reason","","backpackAfter",bag(request.expectedBackpack()),"tanksAfter",Collections.singletonList(tank(1000))));
        check(session.confirmFluid(action.actionId,action.generation,1000),"按原单份mB确认实际流体回执");
        TaskRuntimeStore.Envelope envelope=new TaskRuntimeStore.Envelope(session.checkpoint(),f.config,null,Collections.emptyList(),null,Collections.emptyList(),null,
                f.initial,Collections.nCopies(36,0),null,Collections.singletonList(result),null);
        TaskRuntimeStore.Envelope restored=TaskRuntimeStore.Envelope.fromData(envelope.toData());
        check(restored.fluidReceipts.size()==1&&restored.restore("world").records().size()==1,"21联合现货决定与完整流体回执恢复");
        check(restored.fluidReceipts.get(0).backpackAfter.get(2).count==31&&restored.fluidReceipts.get(0).backpackAfter.get(3).item.equals("empty-cell"),"现货目标模式不丢堆叠余量或空容器事实");
    }
    private static List<Object> bag(List<WorkbenchTransaction.Stack> stacks){List<Object> values=new ArrayList<Object>();for(WorkbenchTransaction.Stack stack:stacks){values.add(stack.toData());}return values;}
    private static Map<String,Object> tank(int amount){return data("registryName",amount==0?null:"water","nbt",amount==0?null:"null","identity",amount==0?null:WATER,"amountMb",amount,"capacityMb",4000);}
    private static void malformed(){
        Fixture f=new Fixture(2);TaskSession session=f.session();session.start();session.applyStockPlan(f.stock());
        Map<String,Object> cp=new LinkedHashMap<String,Object>(session.checkpoint());cp.remove("stockPlan");
        reject(()->TaskSession.restore(cp,"world"),"18不能省略stockPlan字段降级");
        Map<String,Object> changed=new LinkedHashMap<String,Object>(session.checkpoint());changed.put("schemaVersion",17L);
        final Map<String,Object> downgraded=changed;reject(()->TaskSession.restore(downgraded,"world"),"旧17拒新stockPlan字段");
        Map<String,Object> envelope=new LinkedHashMap<String,Object>(f.envelope(session).toData());envelope.put("runtimeSchema",20L);
        reject(()->TaskRuntimeStore.Envelope.fromData(envelope),"21不能降级20");
        List<Object> targets=new ArrayList<Object>((List<?>)f.stock().toData().get("targets"));Map<String,Object> target=new LinkedHashMap<String,Object>(map(targets.get(0)));target.put("target",0L);targets.set(0,target);
        Map<String,Object> stock=new LinkedHashMap<String,Object>(f.stock().toData());stock.put("targets",targets);
        changed=new LinkedHashMap<String,Object>(session.checkpoint());changed.put("stockPlan",stock);final Map<String,Object> forged=changed;
        reject(()->TaskSession.restore(forged,"world"),"伪造缺口不能跳过原目标");
    }
    private static long number(Map<String,Object> value,String key){return ((Number)value.get(key)).longValue();}
    private static void check(boolean value,String why){checks++;if(!value){throw new AssertionError(why);}}
    private static void reject(Runnable work,String why){try{work.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError(why);}
    private static final class Fixture {
        final ExecutionPlan plan;final TaskConfiguration config;final List<MachineInputConfiguration> inputs;
        final List<TaskRuntime.Slot> facts=new ArrayList<TaskRuntime.Slot>();final List<WorkbenchTransaction.Stack> initial=new ArrayList<WorkbenchTransaction.Stack>();
        Fixture(int stock){
            this(stock,false);
        }
        Fixture(int stock,boolean unselectedFluidProducer){
            ExecutionPlan.Node node=new ExecutionPlan.Node(0,"mixer","dough",6,2,Collections.singletonMap("flour",1L),Collections.emptyMap(),Collections.singletonMap(WATER,1000L),unselectedFluidProducer?Collections.singletonList(1):Collections.emptyList(),true);
            List<ExecutionPlan.Node> nodes=new ArrayList<ExecutionPlan.Node>();
            if(unselectedFluidProducer){nodes.add(new ExecutionPlan.Node(1,"water","5:water:null",2000,1000,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB));}
            nodes.add(node);
            plan=ExecutionPlan.compile("stock-fluid",nodes,Collections.singletonList(0)).selectConfiguredNodes(Collections.singletonList(0));
            inputs=Collections.singletonList(MachineInputConfiguration.empty(plan,0).assign(0,"flour"));
            List<Binding> bindings=new ArrayList<Binding>();
            for(int slot=0;slot<36;slot++){
                Endpoint endpoint=Endpoint.player("world",0,PLAYER,"player-main",1,slot);bindings.add(new Binding(0,Role.BACKPACK,endpoint));
                String item=slot==0&&stock>0?"dough":slot==1?"flour":slot==2?"water-cell":null;int count=slot==0?stock:slot==1?10:slot==2?32:0;
                facts.add(new TaskRuntime.Slot(endpoint,item,count,64,64));initial.add(new WorkbenchTransaction.Stack(item,count,64,64));
            }
            Endpoint input=Endpoint.block("world",0,1,4,2,"machine-inventory",1,0,0),output=Endpoint.block("world",0,1,4,2,"machine-inventory",1,1,0);
            bindings.add(new Binding(0,Role.INPUT,input));bindings.add(new Binding(0,Role.OUTPUT,output));facts.add(new TaskRuntime.Slot(input,null,0,64,64));facts.add(new TaskRuntime.Slot(output,null,0,64,64));
            config=new TaskConfiguration("world",1,bindings,Collections.singletonList(new FluidBinding(0,Role.INPUT,WATER,new GenericFluidPort.Address("world",0,1,4,2,0)))).withBackpackOutput();
        }
        TaskSession session(){return TaskSession.backpackStockFluidGraphLogistics(plan,"stock-task","world",inputs,false);}
        StockPlan stock(){return StockPlan.compile(plan,config,inputs,facts);}
        TaskRuntimeStore.Envelope envelope(TaskSession session){return new TaskRuntimeStore.Envelope(session.checkpoint(),config,null,Collections.emptyList(),null,Collections.emptyList(),null,initial,Collections.nCopies(36,0));}
    }
}
