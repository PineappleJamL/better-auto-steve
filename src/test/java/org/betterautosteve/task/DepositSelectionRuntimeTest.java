package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Binding;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

/** 存放候选必须在到站后只读筛选，不能靠未知执行失败再换槽。 */
public final class DepositSelectionRuntimeTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    public static void main(String[] args)throws Exception {
        deniedMergeUsesAllowedEmpty();allDeniedHasNoPending();approachBeforePermission();
        permissionFailureStops();permissionMutationStops();missingPermissionPortStops();executionFailureRemainsUnknown();
        System.out.println("DepositSelectionRuntimeTest: "+checks+" checks passed");
    }
    private static void deniedMergeUsesAllowedEmpty(){
        Port port=new Port();port.denied.add(2);TaskRuntime runtime=start(port);advance(runtime,160);
        check(runtime.phase()==TaskRuntime.Phase.COMPLETED&&port.count(deposit(0))==1&&port.count(deposit(2))==10,
                "不可写合堆槽不阻止同容器允许空槽，身份和旧堆叠保持");
        check(port.permissionCalls==2&&port.deposits==1&&port.last.pendingIntent==null,"两个只读候选后仅一个真实存放动作");
    }
    private static void allDeniedHasNoPending(){
        Port port=new Port();port.denied.add(0);port.denied.add(2);TaskRuntime runtime=start(port);advance(runtime,160);
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.deposits==0&&port.permissionCalls==2,"全部原生插入拒绝停止，不执行探测");
        check(port.last.pendingIntent==null&&port.last.receipts.size()==3,"许可筛选拒绝不建立WAL或新回执");
        check(port.count(deposit(0))==0&&port.count(deposit(2))==10&&port.count(bag(35))==1,"拒绝保持物品和私人基线");
    }
    private static void approachBeforePermission(){
        Port port=new Port();port.arrived=false;TaskRuntime runtime=start(port);advance(runtime,100);
        check(runtime.phase()==TaskRuntime.Phase.APPROACHING&&port.permissionCalls==0&&port.remoteReads==0,"未到接收容器不读权限或远端库存");
        check(port.last.pendingIntent==null&&port.last.receipts.size()==3,"导航期间没有存放pending");
        port.arrived=true;advance(runtime,100);
        check(runtime.phase()==TaskRuntime.Phase.COMPLETED&&port.count(deposit(2))==11,"真实到站后优先允许已有堆叠");
    }
    private static void permissionFailureStops(){
        Port port=new Port();port.permissionFailure=true;TaskRuntime runtime=start(port);advance(runtime,160);
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.permissionCalls==1&&port.last.pendingIntent==null,"只读异常不能伪装拒绝跳下一槽");
        check(port.deposits==0&&port.count(deposit(0))==0&&port.count(deposit(2))==10,"只读异常零原生写入");
    }
    private static void executionFailureRemainsUnknown(){
        Port port=new Port();port.executionFailure=true;TaskRuntime runtime=start(port);advance(runtime,160);int attempts=port.depositAttempts;
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.last.pendingIntent!=null&&attempts==1,"许可之后真实执行失败仍保未知pending");
        advance(runtime,100);check(port.depositAttempts==attempts&&port.count(deposit(0))==0,"未知动作不清pending换槽或重发");
    }
    private static void permissionMutationStops(){
        Port port=new Port();port.permissionMutation=true;TaskRuntime runtime=start(port);advance(runtime,160);
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.permissionCalls==1&&port.last.pendingIntent==null,"只读拒绝回调改变非目标槽时停止，不继续候选");
        check(port.deposits==0&&port.count(deposit(0))==0&&port.count(deposit(2))==10,"回调漂移不建立真实存放动作");
    }
    private static void missingPermissionPortStops(){
        Port port=new Port();port.preflightDisabled=true;TaskRuntime runtime=start(port);advance(runtime,160);
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.last.pendingIntent==null&&port.deposits==0,"旧端口未提供只读许可时默认拒绝，不假定允许");
    }
    private static TaskRuntime start(Port port){
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","product",1,1,
                Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
        List<Binding> bindings=new ArrayList<Binding>();bindings.add(new Binding(0,Role.SOURCE,source()));
        bindings.add(new Binding(0,Role.INPUT,input()));bindings.add(new Binding(0,Role.OUTPUT,output()));
        for(int i=0;i<3;i++){bindings.add(new Binding(0,Role.DEPOSIT,deposit(i)));}
        for(int i=0;i<36;i++){bindings.add(new Binding(0,Role.BACKPACK,bag(i)));}
        TaskRuntime runtime=new TaskRuntime(port);runtime.startLogistics(plan,new TaskConfiguration("world",1,bindings),"task","episode",ExecutionPlan.Mode.ONE_RECIPE,
                Collections.singletonList(MachineInputConfiguration.empty(plan,0).assign(0,"raw")));
        for(int i=0;i<100&&runtime.phase()==TaskRuntime.Phase.SCANNING;i++){runtime.tick();}
        check(runtime.phase()==TaskRuntime.Phase.READY,"完整初始扫描就绪");runtime.enableAutomaticLogistics();return runtime;
    }
    private static final class Port implements TaskRuntime.Ports {
        final Map<String,TaskRuntime.Slot> values=new LinkedHashMap<String,TaskRuntime.Slot>();final Set<Integer> denied=new HashSet<Integer>();
        TaskRuntimeStore.Envelope last;int collects,deposits,permissionCalls,remoteReads,depositAttempts;
        boolean arrived=true,permissionFailure,permissionMutation,preflightDisabled,executionFailure;
        Port(){
            put(source(),"raw",1);put(input(),null,0);put(output(),null,0);
            for(int i=0;i<3;i++){put(deposit(i),null,0);}put(deposit(1),"unrelated",1);put(deposit(2),"product",10);
            for(int i=0;i<36;i++){put(bag(i),null,0);}put(bag(35),"private-book",1);
        }
        int count(Endpoint endpoint){return values.get(endpoint.physicalSlotId()).count;}
        void put(Endpoint endpoint,String item,int count){values.put(endpoint.physicalSlotId(),new TaskRuntime.Slot(endpoint,count==0?null:item,count,64,64));}
        public TaskRuntime.Slot read(Endpoint endpoint){
            if(collects>0&&!arrived&&endpoint.physicalInventoryId().equals(deposit(0).physicalInventoryId())){remoteReads++;throw new IllegalStateException("远端库存不能新读");}
            TaskRuntime.Slot value=values.get(endpoint.physicalSlotId());return new TaskRuntime.Slot(endpoint,value.item,value.count,value.slotLimit,value.stackLimit);
        }
        public boolean prepareWorkspace(List<Endpoint> scope,String episode){
            if(collects==0||arrived){return true;}
            for(Endpoint endpoint:scope){if(endpoint.physicalInventoryId().equals(deposit(0).physicalInventoryId())){return false;}}
            return true;
        }
        public Future<Void> write(TaskRuntimeStore.Envelope envelope){last=TaskRuntimeStore.Envelope.fromData(envelope.toData());return CompletableFuture.completedFuture(null);}
        public boolean depositAllowed(TransferIntent candidate,TaskConfiguration config,List<Stack> before,List<Integer> reserved,String episode)throws Exception {
            if(preflightDisabled){return TaskRuntime.Ports.super.depositAllowed(candidate,config,before,reserved,episode);}
            permissionCalls++;check(arrived&&last.pendingIntent==null,"只读许可必须到站且未建pending");
            check(before.size()==36&&reserved.size()==36&&reserved.get(35)==1,"筛选保完整私人基线");
            if(permissionFailure){throw new IllegalStateException("只读权限回调异常");}
            if(permissionMutation){put(deposit(1),"unrelated",2);return false;}
            return !denied.contains(candidate.target.slot);
        }
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("不走其它执行器");}
        public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration config,List<Stack> before,List<Integer> reserved,String episode,long sequence){
            check(last.pendingIntent!=null&&last.pendingIntent.actionId.equals(intent.actionId),"实际效果前先有WAL");
            if(intent.kind==TaskSession.Kind.DEPOSIT){depositAttempts++;if(executionFailure||denied.contains(intent.target.slot)){throw new IllegalStateException("真实插入拒绝");}deposits++;}
            TaskRuntime.Slot from=read(intent.source),to=read(intent.target);put(intent.source,from.item,from.count-(int)intent.count);put(intent.target,intent.item,to.count+(int)intent.count);
            if(intent.kind==TaskSession.Kind.FEED){put(input(),null,0);put(output(),"product",1);}
            if(intent.kind==TaskSession.Kind.COLLECT){collects++;}
            return new TransferReceipt(intent,episode,sequence,intent.sourceExpectedAfter==0?null:intent.item,intent.sourceExpectedAfter,intent.item,intent.targetExpectedAfter);
        }
    }
    private static Endpoint source(){return Endpoint.inventory("world",0,1,4,1,1,0,-1);}
    private static Endpoint deposit(int slot){return Endpoint.inventory("world",0,3,4,1,3,slot,-1);}
    private static Endpoint input(){return Endpoint.block("world",0,2,4,1,"minecraft-furnace",1,0,1);}
    private static Endpoint output(){return Endpoint.block("world",0,2,4,1,"minecraft-furnace",1,2,0);}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,PLAYER,"player-main",1,slot);}
    private static void advance(TaskRuntime runtime,int count){for(int i=0;i<count;i++){runtime.tick();}}
    private static void check(boolean valid,String message){checks++;if(!valid){throw new AssertionError(message);}}
}
