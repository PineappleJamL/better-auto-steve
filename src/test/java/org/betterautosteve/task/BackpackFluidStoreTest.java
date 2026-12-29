package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 纯存档合同的完整联合证据；背包可用策略显式授权原空桶，不伪造取料回执。 */
public final class BackpackFluidStoreTest {
    private static final String WATER="5:water:null";
    private static int checks;
    private BackpackFluidStoreTest() { }
    public static void main(String[] args)throws Exception {
        Fixture initial=new Fixture(false);
        check(version(round(initial.envelope(null,Collections.emptyList(),null)))==13,"初始背包流体模式有独立运行版本");
        Fixture f=new Fixture(true);TaskSession.Pending action=f.collect();GenericFluidTransfer.Request request=f.request(action);
        TaskRuntimeStore.Envelope pending=f.envelope(request,Collections.emptyList(),null);
        check(round(pending).restore("world").state()==TaskSession.State.NEEDS_CONFIRMATION,"pending完整往返仍待核对");
        java.nio.file.Path file=java.nio.file.Files.createTempDirectory(java.nio.file.Paths.get("build"),"backpack-fluid-store-").resolve("task-runtime.json");
        TaskRuntimeStore.write(file,pending);
        check(TaskRuntimeStore.read(file).pendingFluid.toData().equals(request.toData()),"真实文件写读保留完整联合pending");
        GenericFluidTransfer.Result unknown=f.result(request,false,500);
        check(round(f.envelope(request,Collections.emptyList(),unknown)).pendingFluidResult.actualMb==500,"未知部分收货保留原pending与实际量");
        reject(()->f.envelope(null,Collections.emptyList(),unknown),"未知结果不能脱离pending");
        for(String field:new String[]{"actionId","amountMb","address","side","direction","backpackBefore"}){
            Map<String,Object> changed=new LinkedHashMap<String,Object>(request.toData());
            if(field.equals("actionId")){changed.put(field,"other");}
            if(field.equals("amountMb")){changed.put(field,999L);}
            if(field.equals("address")){changed.put(field,new GenericFluidPort.Address("world",0,9,4,2,3).toData());}
            if(field.equals("side")){changed.put("address",new GenericFluidPort.Address("world",0,3,4,2,5).toData());}
            if(field.equals("direction")){changed.put(field,"CARRIER_TO_TANK");}
            if(field.equals("backpackBefore")){List<Object> bag=new ArrayList<Object>((List<?>)changed.get(field));bag.set(8,stack("other-book",1).toData());changed.put(field,bag);}
            GenericFluidTransfer.Request wrong=GenericFluidTransfer.Request.fromData(changed);
            reject(()->f.envelope(wrong,Collections.emptyList(),null),"pending完整身份或背包链被替换："+field);
        }
        TaskConfiguration wrongRole=new TaskConfiguration("world",1,f.bindings,Collections.singletonList(new FluidBinding(7,Role.SOURCE,WATER,f.output))).withBackpackOutput();
        reject(()->f.envelope(wrongRole,request,Collections.emptyList(),null),"来源不能冒充机器输出角色");
        GenericFluidTransfer.Result receipt=f.result(request,true,1000);
        check(f.session.confirmFluid(action.actionId,action.generation,1000),"精确收货会话确认");
        List<GenericFluidTransfer.Result> fluids=Collections.singletonList(receipt);
        check(round(f.envelope(null,fluids,null)).restore("world").productCarriers().size()==1,"确认收货往返保留满载产物");
        f.session.finishBatch();
        check(round(f.envelope(null,fluids,null)).restore("world").stepIndex()==1,"完成任务可保留满桶且不用回存");
        TaskRuntimeStore.write(file,f.envelope(null,fluids,null));
        check(TaskRuntimeStore.read(file).restore("world").productCarriers().size()==1,"完成文件往返保留满载产物事实");
        Map<String,Object> old=new LinkedHashMap<String,Object>(pending.toData());old.put("runtimeSchema",8L);
        reject(()->TaskRuntimeStore.Envelope.fromData(old),"新收货不能注入旧运行版本");
        TaskConfiguration config=TaskConfiguration.fromData(f.config.toData());
        check(((Number)config.toData().get("schemaVersion")).intValue()==6&&config.fluidBindings.get(0).role==Role.OUTPUT,"新输出权限配置独立版本往返");
        Map<String,Object> nested=new LinkedHashMap<String,Object>(config.toData());nested.put("baseConfiguration",config.toData());
        reject(()->TaskConfiguration.fromData(nested),"输出权限包装不能递归嵌套");
        Map<String,Object> downgrade=new LinkedHashMap<String,Object>(config.toData());downgrade.put("schemaVersion",2L);
        reject(()->TaskConfiguration.fromData(downgrade),"OUTPUT授权不能降级为旧流体配置");
        TaskConfiguration automatic=config.withAutomaticAccess();
        check(TaskConfiguration.fromData(automatic.toData()).toData().equals(automatic.toData()),"输出包装同时保留自动访问面及背包策略");
        for(long schema:new long[]{2L,3L}){
            Map<String,Object> injected=new LinkedHashMap<String,Object>();
            injected.put("schemaVersion",schema);injected.put("worldKey","world");injected.put("bindingRevision",1L);
            injected.put("bindings",Collections.emptyList());injected.put("fluidBindings",Collections.singletonList(config.fluidBindings.get(0).toData()));
            if(schema==3L){injected.put("outputDetections",Collections.emptyList());}
            reject(()->TaskConfiguration.fromData(injected),"旧配置版本不能注入OUTPUT权限："+schema);
        }
        Map<String,Object> wrongOutput=new LinkedHashMap<String,Object>(config.fluidBindings.get(0).toData());wrongOutput.put("role","SOURCE");
        Map<String,Object> wrongWrapper=new LinkedHashMap<String,Object>(config.toData());wrongWrapper.put("fluidOutputs",Collections.singletonList(wrongOutput));
        reject(()->TaskConfiguration.fromData(wrongWrapper),"新输出包装不得夹带其它流体角色");
        Map<String,Object> badResult=new LinkedHashMap<String,Object>(receipt.evidence);badResult.put("actualMb",999L);
        reject(()->GenericFluidTransfer.Result.fromData(badResult),"联合确认不能篡改mB守恒");
        productSlotProtection();
        System.out.println("BackpackFluidStoreTest: "+checks+" checks passed");
    }
    private static void productSlotProtection(){
        Fixture f=new Fixture(true,2000);TaskSession.Pending collect=f.collect();GenericFluidTransfer.Request request=f.request(collect);
        GenericFluidTransfer.Result receipt=f.result(request,true,1000);f.session.confirmFluid(collect.actionId,collect.generation,1000);
        TaskSession.Pending take=f.session.begin(TaskSession.Kind.TAKE,"filled",1,1);
        Endpoint source=Endpoint.inventory("world",0,1,4,1,27,0,-1);
        TransferIntent intent=new TransferIntent("task","snapshot",take.generation,take.actionId,1,"episode",5,TaskSession.Kind.TAKE,"filled",1,source,bag(0),1,1,64,64,0,0);
        reject(()->new TaskRuntimeStore.Envelope(f.session.checkpoint(),f.config,intent,f.receipts,null,Collections.emptyList(),null,
                f.initial,f.reserved,null,Collections.singletonList(receipt),null),"普通取料不能把已确认满载产物槽当空桶合堆");
    }
    private static TaskRuntimeStore.Envelope round(TaskRuntimeStore.Envelope envelope){return TaskRuntimeStore.Envelope.fromData(envelope.toData());}
    private static long version(TaskRuntimeStore.Envelope envelope){return ((Number)envelope.toData().get("runtimeSchema")).longValue();}
    private static void reject(Runnable run,String reason){try{run.run();}catch(IllegalArgumentException expected){checks++;return;}throw new AssertionError(reason);}
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
    private static WorkbenchTransaction.Stack stack(String item,int count){return new WorkbenchTransaction.Stack(item,count,64,64);}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot);}
    private static final class Fixture {
        final ExecutionPlan plan;final TaskSession session;final TaskConfiguration config;
        final List<Binding> bindings=new ArrayList<Binding>();final List<WorkbenchTransaction.Stack> initial=new ArrayList<WorkbenchTransaction.Stack>();
        final List<Integer> reserved=new ArrayList<Integer>();final List<TransferReceipt> receipts=new ArrayList<TransferReceipt>();
        final GenericFluidPort.Address output=new GenericFluidPort.Address("world",0,3,4,2,2);
        Fixture(boolean take){this(take,1000);}
        Fixture(boolean take,long target){
            plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(7,"contract-only",WATER,target,1000,
                    target>1000?Collections.singletonMap("filled",1L):Collections.<String,Long>emptyMap(),Collections.<String,Long>emptyMap(),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB)),Collections.singletonList(7));
            List<MachineInputConfiguration> edits=target>1000?Collections.singletonList(MachineInputConfiguration.empty(plan,7).assign(0,"filled").quantity(0,1)):Collections.emptyList();
            session=TaskSession.backpackFluidLogistics(plan,"task","world",edits);session.start();
            Endpoint source=Endpoint.inventory("world",0,1,4,1,27,0,-1),input=Endpoint.inventory("world",0,3,4,2,2,0,1);
            if(target>1000){bindings.add(new Binding(7,Role.SOURCE,source));bindings.add(new Binding(7,Role.INPUT,input));}
            for(int slot=0;slot<36;slot++){bindings.add(new Binding(7,Role.BACKPACK,bag(slot)));initial.add(stack(slot==0?"empty":slot==8?"book":null,slot==0||slot==8?1:0));reserved.add(0);}
            config=new TaskConfiguration("world",1,bindings,Collections.singletonList(new FluidBinding(7,Role.OUTPUT,WATER,output))).withBackpackOutput();
            if(take){
                session.approvePrecheck(session.generation(),"task","snapshot","world",true,true,true,ExecutionPlan.Mode.ALL_REMAINING,target/1000,TaskSession.Processing.CLEAR);session.beginBatch(ExecutionPlan.Mode.ALL_REMAINING);
            }
        }
        TaskSession.Pending collect(){return session.beginFluid(TaskSession.Kind.FLUID_COLLECT,"collect",WATER,1000,0);}
        GenericFluidTransfer.Request request(TaskSession.Pending action){
            List<Object> before=bagData();before.set(0,stack("empty",1).toData());
            return GenericFluidTransfer.Request.fromData(data("schemaVersion",1L,"kind","fluid-carrier-joint-request","taskId","task","snapshotId","snapshot","actionId",action.actionId,"episode","episode","generation",action.generation,"bindingRevision",1L,"sequence",3L,"node",7L,"address",output.toData(),"direction","TANK_TO_CARRIER","carrierSlot",0L,"fluidIdentity",WATER,"amountMb",1000L,"backpackBefore",before,"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(2000)),"carrierAfter",stack("filled",1).toData()));
        }
        GenericFluidTransfer.Result result(GenericFluidTransfer.Request request,boolean confirmed,int amount){
            List<Object> after=bagData();after.set(0,stack(confirmed?"filled":"empty",1).toData());
            return GenericFluidTransfer.Result.fromData(data("kind","fluid-carrier-joint-result","schemaVersion",1L,"request",request.toData(),"status",confirmed?"CONFIRMED":"UNKNOWN","actualMb",amount,"reason",confirmed?"":"partial","backpackAfter",after,"tanksAfter",Collections.singletonList(tank(2000-amount))));
        }
        List<Object> bagData(){List<Object> values=new ArrayList<Object>();for(WorkbenchTransaction.Stack slot:initial){values.add(slot.toData());}return values;}
        Map<String,Object> tank(int amount){return data("registryName","water","nbt","null","identity",WATER,"amountMb",amount,"capacityMb",4000);}
        TaskRuntimeStore.Envelope envelope(GenericFluidTransfer.Request pending,List<GenericFluidTransfer.Result> fluids,GenericFluidTransfer.Result unknown){return envelope(config,pending,fluids,unknown);}
        TaskRuntimeStore.Envelope envelope(TaskConfiguration configuration,GenericFluidTransfer.Request pending,List<GenericFluidTransfer.Result> fluids,GenericFluidTransfer.Result unknown){return new TaskRuntimeStore.Envelope(session.checkpoint(),configuration,null,receipts,null,Collections.emptyList(),null,initial,reserved,pending,fluids,unknown);}
    }
}
