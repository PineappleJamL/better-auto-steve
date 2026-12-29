package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskRuntimeStore;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 正式入口的派发函数驱动真实Runtime，纯端口不背书Forge实机。 */
public final class FluidConfiguredHostTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private static Map<String,Object> data(Object... pairs){Map<String,Object> value=new java.util.LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2){value.put((String)pairs[i],pairs[i+1]);}return value;}
    private FluidConfiguredHostTest() { }
    public static void main(String[] args)throws Exception{
        start(false);start(true);itemStockRoute();fluidGoalAlreadyInBackpack();
        System.out.println("FluidConfiguredHostTest: "+checks+" checks passed");
    }
    private static void start(boolean input)throws Exception{
        ExecutionPlan plan=plan(!input,input);TaskConfiguration config=config(plan,input);
        final List<TaskRuntimeStore.Envelope> writes=new ArrayList<TaskRuntimeStore.Envelope>();
        TaskRuntime runtime=runtime(writes,input);
        TaskRuntimeHost.startBackpackLogistics(runtime,plan,config,"fluid","episode",Collections.emptyList(),Collections.emptyList());
        check(runtime.phase()==TaskRuntime.Phase.SCANNING&&Boolean.TRUE.equals(runtime.status().get("stockAware"))==input,"流体投入物品产物采用现货，流体产物保原图");
        check(runtime.recoveryPlan().sameTreeAndScope(plan),"正式派发保留原树及选中范围");
        for(int n=0;n<100&&(runtime.phase()==TaskRuntime.Phase.SCANNING||runtime.phase()==TaskRuntime.Phase.WRITE_CONFIRMED);n++){runtime.tick();}
        check(runtime.phase()==TaskRuntime.Phase.READY,"日常流体入口可完成背包现场扫描："+runtime.reason());
        check(!runtime.stockDecisionPending()&&runtime.canReplanAtBoundary(),"零动作流体可在库存决定后保留安全边界");
        runtime.transferFluid(config.fluidBindings.get(0),0,1000);
        for(int n=0;n<100&&runtime.phase()!=TaskRuntime.Phase.WRITE_PENDING&&runtime.phase()!=TaskRuntime.Phase.BLOCKED;n++){runtime.tick();}
        check(runtime.phase()==TaskRuntime.Phase.WRITE_PENDING,"合法流体意图先等待持久Future，尚未发生效果");
        check(!writes.isEmpty()&&((Number)writes.get(writes.size()-1).toData().get("runtimeSchema")).intValue()==(input?22:20),"正式入口按产物类型写专用协议");
        TaskRuntimeStore.Envelope saved=writes.get(writes.size()-1);
        TaskRuntime recovered=runtime(new ArrayList<TaskRuntimeStore.Envelope>());
        recovered.restore(saved,"world","restored",ExecutionPlan.Mode.ONE_RECIPE);
        check(recovered.recoveryPlan().sameTreeAndScope(plan)&&!recovered.canReplanAtBoundary()
                &&recovered.phase()==TaskRuntime.Phase.BLOCKED,"恢复保持同图和原pending，不重新派发未闭合动作");
    }
    private static void fluidGoalAlreadyInBackpack()throws Exception{
        ExecutionPlan plan=plan(true,false,1500);
        TaskConfiguration config=config(plan,false);
        List<TaskRuntimeStore.Envelope> writes=new ArrayList<TaskRuntimeStore.Envelope>();
        long[] stock={1500,1};
        TaskRuntime runtime=runtime(writes,false,stock);
        TaskRuntimeHost.startBackpackLogistics(runtime,plan,config,"fluid","episode",Collections.emptyList(),Collections.emptyList());
        for(int n=0;n<100&&runtime.phase()==TaskRuntime.Phase.SCANNING;n++){runtime.tick();}
        check(runtime.phase()==TaskRuntime.Phase.COMPLETED&&"目标已满足".equals(runtime.reason()),
                "背包真实目标量已满足时首次开始无需加工或收货");
        check(writes.isEmpty(),"只读目标核对不建立旧批次或覆盖原记录");
        check(runtime.status().get("taskId")==null,"只读目标核对后释放任务入口");
        stock[0]=1000;
        TaskRuntimeHost.startBackpackLogistics(runtime,plan,config,"retry","episode",Collections.emptyList(),Collections.emptyList());
        for(int n=0;n<100&&runtime.phase()==TaskRuntime.Phase.SCANNING;n++){runtime.tick();}
        check(runtime.phase()==TaskRuntime.Phase.READY,"显式再次开始重新核对目标量");
        runtime.enableAutomaticLogistics();
        check(writes.size()==1,"部分现货决定在任何搬运前写入检查点");
        TaskRuntimeStore.Envelope saved=writes.get(0);
        org.betterautosteve.task.TaskSession restored=saved.restore("world");
        check(restored.targetFor(0)==500&&restored.plan.steps.get(0).node.target==1500,
                "存档重放只收500 mB并保留NEI原目标");
        check(restored.runsFor(0)==1&&restored.plan.steps.get(0).runs==2,
                "按差额减少一次完整加工份数");
        check(((Number)saved.toData().get("runtimeSchema")).intValue()==24,"部分现货决定使用独立存档版本");
    }
    private static void itemStockRoute()throws Exception{
        StationBindings saved=StationLogisticsEntryTest.bindings(1,true).backpackExecutionBindings();TaskRuntime runtime=runtime(new ArrayList<TaskRuntimeStore.Envelope>());
        TaskRuntimeHost.startBackpackLogistics(runtime,saved.plan,saved.backpackConfiguration(),"item","episode",saved.backpackMachineInputs(),saved.backpackWorkbenchPermits());
        check(Boolean.TRUE.equals(runtime.status().get("stockAware")),"纯物品仍进入原现货优先路径");
    }
    private static ExecutionPlan plan(boolean fluidOutput,boolean fluidInput){
        return plan(fluidOutput,fluidInput,fluidOutput?1000:1);
    }
    private static ExecutionPlan plan(boolean fluidOutput,boolean fluidInput,long target){
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"recipe",fluidOutput?STEAM:"product",target,fluidOutput?1000:1,
                Collections.emptyMap(),Collections.emptyMap(),fluidInput?Collections.singletonMap(WATER,1000L):Collections.emptyMap(),Collections.emptyList(),true,
                fluidOutput?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan p=ExecutionPlan.compile("snapshot",Collections.singletonList(node),Collections.singletonList(0));return p.selectConfiguredNodes(Collections.singletonList(0));
    }
    private static TaskConfiguration config(ExecutionPlan plan,boolean input){
        List<Binding> bindings=new ArrayList<Binding>();for(int slot=0;slot<36;slot++){bindings.add(new Binding(0,Role.BACKPACK,Endpoint.player("world",0,PLAYER,"player-main",1,slot)));}
        List<FluidBinding> fluids=new ArrayList<FluidBinding>();
        if(input){fluids.add(new FluidBinding(0,Role.INPUT,WATER,new GenericFluidPort.Address("world",0,1,4,2,1)));}
        if(plan.steps.get(0).node.outputKind==ExecutionPlan.OutputKind.FLUID_MB){fluids.add(new FluidBinding(0,Role.OUTPUT,STEAM,new GenericFluidPort.Address("world",0,2,4,2,1)));}
        else{bindings.add(new Binding(0,Role.OUTPUT,Endpoint.inventory("world",0,2,4,2,1,0,0)));}
        return new TaskConfiguration("world",1,bindings,fluids).withBackpackOutput();
    }
    private static TaskRuntime runtime(List<TaskRuntimeStore.Envelope> writes){
        return runtime(writes,false);
    }
    private static TaskRuntime runtime(List<TaskRuntimeStore.Envelope> writes,boolean input){
        return runtime(writes,input,new long[1]);
    }
    private static TaskRuntime runtime(List<TaskRuntimeStore.Envelope> writes,boolean input,long[] stock){
        return new TaskRuntime(new TaskRuntime.Ports(){
            public Map<String,Long> inspectBackpackFluid(Endpoint anchor,List<WorkbenchTransaction.Stack> expected,String episode)throws Exception{
                if(stock.length>1&&stock[1]>0){
                    stock[1]--;
                    throw new org.betterautosteve.inventory.ReadBudgetExceededException("模拟一次冷读取超时");
                }
                return Collections.singletonMap(STEAM,stock[0]);
            }
            public TaskRuntime.Slot read(Endpoint e){
                String item=e.location!=Location.PLAYER?null:e.slot==0?(input?"water-cell":"empty")
                        :e.slot==1&&stock[0]>0?"steam-cell":null;
                return new TaskRuntime.Slot(e,item,item==null?0:1,64,64);
            }
            public GenericFluidTransfer.Request prepareFluid(String task,String snapshot,String action,String episode,long generation,long revision,long sequence,
                    FluidBinding binding,GenericFluidTransfer.Direction direction,int slot,int mb,List<Integer> reserved){
                    boolean feed=binding.role==Role.INPUT;
                    List<Object> bag=new ArrayList<Object>();for(int bagSlot=0;bagSlot<36;bagSlot++){bag.add(new WorkbenchTransaction.Stack(bagSlot==0?(feed?"water-cell":"empty"):null,bagSlot==0?1:0,64,64).toData());}
                    Map<String,Object> tank=data("registryName",feed?null:"steam","nbt",feed?null:"null","identity",feed?null:STEAM,"amountMb",feed?0:1000,"capacityMb",4000);
                    return GenericFluidTransfer.Request.fromData(data("schemaVersion",1,"kind","fluid-carrier-joint-request","taskId",task,"snapshotId",snapshot,"actionId",action,"episode",episode,"generation",generation,"bindingRevision",revision,"sequence",sequence,"node",binding.stepNodeId,"address",binding.address.toData(),"direction",direction.name(),"carrierSlot",slot,"fluidIdentity",binding.fluidIdentity,"amountMb",mb,"backpackBefore",bag,"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank),"carrierAfter",new WorkbenchTransaction.Stack(feed?"empty":"steam-cell",1,64,64).toData()));
            }
            public Future<Void> write(TaskRuntimeStore.Envelope envelope){writes.add(TaskRuntimeStore.Envelope.fromData(envelope.toData()));return envelope.pendingFluid==null&&envelope.pendingIntent==null&&envelope.restore("world").stockPlan()!=null?CompletableFuture.completedFuture(null):new CompletableFuture<Void>();}
            public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("测试不应执行物品效果");}
            public GenericFluidTransfer.Result executeFluid(GenericFluidTransfer.Request request,GenericFluidTransfer.PendingScope scope){throw new AssertionError("Future未完成不得执行流体效果");}
        });
    }
    private static void check(boolean value,String why){checks++;if(!value){throw new AssertionError(why);}}
}
