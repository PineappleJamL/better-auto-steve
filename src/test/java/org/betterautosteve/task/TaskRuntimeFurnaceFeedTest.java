package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 同一协调器只在本次pending持久后派发专用炉端口。内存端口不证明真实加工。 */
public final class TaskRuntimeFurnaceFeedTest {
    private static int checks;
    private TaskRuntimeFurnaceFeedTest() { }
    public static void main(String[] args)throws Exception {
        Fixture f=new Fixture();f.take();f.feed();
        check(f.port.feeds==0&&f.port.generic==1,"炉pending未完成时不派发");
        for(int i=0;i<3;i++){f.tick();}
        check(f.port.feeds==0,"反复tick不能越过在途pending");
        TaskRuntimeStore.Envelope pending=f.port.writes.get(2);
        check(pending.pendingIntent!=null&&pending.pendingIntent.kind==TaskSession.Kind.FEED,"同一WAL保存本次FEED意图");
        TaskRuntimeStore.Envelope.fromData(pending.toData());
        f.port.pending.complete(null);f.tick();
        check(f.port.feeds==1&&f.port.generic==1,"熔炉只经专用端口，普通TAKE仍走普通端口");
        Object request=f.port.request;Class<?> type=request.getClass();
        TransferIntent transfer=(TransferIntent)type.getField("transfer").get(request);
        FurnacePermit permit=(FurnacePermit)type.getField("permit").get(request);
        check(transfer.toData().equals(pending.pendingIntent.toData()),"专用端口收到确切已持久pending");
        check(permit.inputConfiguration.actualQuantity(0)==2&&permit.target==1&&permit.outputPerRun==1,"实际超量和原树目标分开保留");
        List<?> before=(List<?>)type.getField("before").get(request),reserved=(List<?>)type.getField("reserved").get(request);
        check(before.size()==36&&reserved.size()==36&&reserved.get(0).equals(3),"全部背包与私人基线进入专用端口");
        check(((WorkbenchTransaction.Stack)before.get(0)).count==5&&f.port.read(bag(0)).count==3,"只投入实际2，私人3保持");
        check(f.runtime.phase()==TaskRuntime.Phase.WRITE_CONFIRMED,"即时双端回执仍等待确认文件");
        f.port.pending.complete(null);f.tick();
        check(f.runtime.phase()==TaskRuntime.Phase.BLOCKED&&f.port.feeds==1,"未认证自然转换不追加投料或收货");
        Fixture failed=new Fixture();failed.take();failed.feed();failed.port.pending.completeExceptionally(new IllegalStateException("disk"));failed.tick();
        check(failed.port.feeds==0&&failed.port.read(bag(0)).count==5,"pending文件失败不触炉");
        Fixture stale=new Fixture();stale.take();stale.feed();stale.port.put(bag(35),"private",1);stale.port.pending.complete(null);stale.tick();
        check(stale.port.feeds==0&&stale.runtime.phase()==TaskRuntime.Phase.BLOCKED,"文件等待期任一背包槽改变须在专用派发前停");
        Fixture unknown=new Fixture();unknown.take();unknown.feed();unknown.port.throwFeed=true;unknown.port.pending.complete(null);unknown.tick();
        for(int i=0;i<5;i++){unknown.tick();}
        unknown.runtime.resume("world");unknown.tick();
        check(unknown.port.feeds==1&&unknown.runtime.phase()==TaskRuntime.Phase.BLOCKED,"专用调用未知结果后不重发");
        unsupportedAdapter();
        System.out.println("TaskRuntimeFurnaceFeedTest: "+checks+" checks passed");
    }
    private static void unsupportedAdapter() {
        Fake port=new Fake();
        TaskRuntime runtime=new TaskRuntime(new TaskRuntime.Ports() {
            @Override public TaskRuntime.Slot read(Endpoint endpoint){return port.read(endpoint);}
            @Override public java.util.concurrent.Future<Void> write(TaskRuntimeStore.Envelope envelope){port.writes.add(envelope);port.pending=new CompletableFuture<Void>();return port.pending;}
            @Override public TransferReceipt execute(TransferIntent intent,String episode,long sequence) {
                if("minecraft-furnace".equals(intent.target.adapter)){throw new AssertionError("默认拒绝不应回退普通端口");}
                port.generic++;return port.move(intent,episode,sequence);
            }
        });
        ExecutionPlan plan=plan();runtime.start(plan,config(),"task","episode",ExecutionPlan.Mode.ONE_RECIPE,
                Collections.singletonList(MachineInputConfiguration.empty(plan,0).assign(0,"ore").quantity(0,2)));
        for(int i=0;i<12&&runtime.phase()==TaskRuntime.Phase.SCANNING;i++){runtime.tick();}
        runtime.transfer(TaskSession.Kind.TAKE,"ore",2,chest(),bag(0));port.pending.complete(null);runtime.tick();port.pending.complete(null);runtime.tick();
        runtime.transfer(TaskSession.Kind.FEED,"ore",2,bag(0),input());port.pending.complete(null);runtime.tick();
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.generic==1&&port.read(bag(0)).count==5&&port.read(input()).count==0,
                "未实现专用适配的端口默认拒绝，不能借普通搬运获得炉写权限");
    }
    private static final class Fixture {
        final Fake port=new Fake();
        final TaskRuntime runtime=new TaskRuntime((TaskRuntime.Ports)Proxy.newProxyInstance(TaskRuntime.Ports.class.getClassLoader(),new Class<?>[]{TaskRuntime.Ports.class},port));
        long clock;
        Fixture() {
            ExecutionPlan plan=plan();runtime.start(plan,config(),"task","episode",ExecutionPlan.Mode.ONE_RECIPE,
                    Collections.singletonList(MachineInputConfiguration.empty(plan,0).assign(0,"ore").quantity(0,2)));
            for(int i=0;i<12&&runtime.phase()==TaskRuntime.Phase.SCANNING;i++){tick();}
            check(runtime.phase()==TaskRuntime.Phase.READY,"测试进入实际预算READY");
        }
        void tick(){clock++;runtime.observeMachine(clock,clock,clock*50000000L);runtime.tick();}
        void take(){runtime.transfer(TaskSession.Kind.TAKE,"ore",2,chest(),bag(0));port.pending.complete(null);tick();port.pending.complete(null);tick();}
        void feed(){runtime.transfer(TaskSession.Kind.FEED,"ore",2,bag(0),input());}
    }
    private static final class Fake implements InvocationHandler {
        final Map<String,TaskRuntime.Slot> slots=new LinkedHashMap<String,TaskRuntime.Slot>();
        final List<TaskRuntimeStore.Envelope> writes=new ArrayList<TaskRuntimeStore.Envelope>();
        CompletableFuture<Void> pending;int generic,feeds;Object request;boolean throwFeed;
        Fake(){put(chest(),"ore",2);put(input(),null,0);put(output(),null,0);for(int slot=0;slot<36;slot++){put(bag(slot),slot==0?"ore":null,slot==0?3:0);}}
        void put(Endpoint e,String item,int count){slots.put(e.physicalSlotId(),new TaskRuntime.Slot(e,count==0?null:item,count,64,64));}
        TaskRuntime.Slot read(Endpoint e){TaskRuntime.Slot s=slots.get(e.physicalSlotId());return new TaskRuntime.Slot(e,s.item,s.count,s.slotLimit,s.stackLimit);}
        @Override public Object invoke(Object proxy,Method method,Object[] args)throws Exception {
            switch(method.getName()) {
                case "validateWorkspace":case "cancelMovement":return null;
                case "prepareWorkspace":return true;
                case "read":return read((Endpoint)args[0]);
                case "write":writes.add((TaskRuntimeStore.Envelope)args[0]);pending=new CompletableFuture<Void>();return pending;
                case "execute": {
                    TransferIntent intent=(TransferIntent)args[0];
                    if("minecraft-furnace".equals(intent.target.adapter)){throw new AssertionError("熔炉FEED错误借用普通库存端口");}
                    generic++;return move(intent,(String)args[1],(Long)args[2]);
                }
                case "feedFurnace": {
                    feeds++;request=args[0];
                    if(throwFeed){throw new IllegalStateException("native write outcome unknown");}
                    return move((TransferIntent)request.getClass().getField("transfer").get(request),(String)args[1],(Long)args[2]);
                }
                case "sampleFurnace": {
                    TaskRuntime.Slot in=read(input()),out=read(output());
                    return new FurnaceProcessFacts.Frame((Endpoint)args[0],"feed-lifetime",(Long)args[1],(Long)args[2],(Long)args[3],Arrays.asList(
                            new WorkbenchTransaction.Stack(in.item,in.count,64,64),new WorkbenchTransaction.Stack("coal",1,64,64),new WorkbenchTransaction.Stack(out.item,out.count,64,64)),0,0,0);
                }
                default:throw new UnsupportedOperationException(method.getName());
            }
        }
        TransferReceipt move(TransferIntent intent,String episode,long sequence) {
            TaskRuntime.Slot from=read(intent.source),to=read(intent.target);put(intent.source,from.item,from.count-(int)intent.count);put(intent.target,intent.item,to.count+(int)intent.count);
            return new TransferReceipt(intent,episode,sequence,read(intent.source).item,read(intent.source).count,read(intent.target).item,read(intent.target).count);
        }
    }
    private static ExecutionPlan plan(){return ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,
            "{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}","ingot",1,1,Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));}
    private static TaskConfiguration config(){List<Binding> list=new ArrayList<Binding>();list.add(new Binding(0,Role.SOURCE,chest()));list.add(new Binding(0,Role.DEPOSIT,chest()));list.add(new Binding(0,Role.INPUT,input()));list.add(new Binding(0,Role.OUTPUT,output()));for(int i=0;i<36;i++){list.add(new Binding(0,Role.BACKPACK,bag(i)));}return new TaskConfiguration("world",1,list);}
    private static Endpoint chest(){return Endpoint.block("world",0,0,4,0,"minecraft-chest",1,0,-1);}
    private static Endpoint input(){return Endpoint.block("world",0,1,4,0,"minecraft-furnace",1,0,1);}
    private static Endpoint output(){return Endpoint.block("world",0,1,4,0,"minecraft-furnace",1,2,0);}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot);}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
