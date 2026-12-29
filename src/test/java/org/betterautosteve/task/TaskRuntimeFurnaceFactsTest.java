package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import static org.betterautosteve.task.TaskConfiguration.*;

public final class TaskRuntimeFurnaceFactsTest {
    private static int checks;
    private TaskRuntimeFurnaceFactsTest() {}
    public static void main(String[] args)throws Exception {
        Fake port=new Fake();TaskRuntime runtime=new TaskRuntime(port);
        tick(runtime,port);check(port.samples==0,"空闲不观察机器");
        runtime.start(plan(),config(),"task","episode",ExecutionPlan.Mode.ONE_RECIPE);
        for(int i=0;i<8;i++){tick(runtime,port);}
        check(runtime.phase()==TaskRuntime.Phase.READY,"旧完整扫描与容量门保持");
        runtime.transfer(TaskSession.Kind.TAKE,"ore",1,chest(),bag(0));settle(runtime,port);
        check(((Number)port.writes.get(1).toData().get("runtimeSchema")).intValue()==1,"无机器事实仍旧schema1");
        runtime.transfer(TaskSession.Kind.FEED,"ore",1,bag(0),input());
        port.pending.complete(null);tick(runtime,port);
        check(runtime.phase()==TaskRuntime.Phase.WRITE_CONFIRMED&&port.moves==2,"FEED即时回执后确认文件仍在途");
        check(facts(runtime,"frames")==1,"同调用记录投料后原生锚帧");
        TaskRuntimeStore.Envelope prefix=port.writes.get(3);
        port.put(input(),null,0);port.put(output(),"ingot",1);port.cook=0;port.burn=1599;
        for(int i=0;i<4;i++){tick(runtime,port);}
        check(facts(runtime,"frames")==5&&port.moves==2,"Future不完成仍采样自然消耗与产物，不追加动作");
        check(frameCount(prefix)==1,"已提交前缀不被未确认尾部修改");
        check(facts(runtime,"persistedFrames")==0,"未完成Future不能冒认帧已持久");
        runtime.pause();tick(runtime,port);
        check(facts(runtime,"frames")==6,"暂停只停助手动作，观察继续");
        port.pending.complete(null);tick(runtime,port);
        check(facts(runtime,"persistedFrames")==1,"晚到确认只承认原前缀水位");
        TaskRuntimeStore.Envelope tail=port.writes.get(port.writes.size()-1);
        int submitted=frameCount(tail);check(submitted>1&&port.moves==2,"未持久尾部另写同一WAL，不造库存回执");
        tick(runtime,port);check(frameCount(tail)==submitted,"第二文件Future期间尾部同样不可变");
        port.pending.complete(null);tick(runtime,port);
        check(facts(runtime,"persistedFrames")==submitted,"只确认第二次提交水位");
        TaskRuntimeStore.Envelope restored=TaskRuntimeStore.Envelope.fromData(tail.toData());
        check(frameCount(restored)==submitted,"schema3严格恢复机器旁事实");
        java.nio.file.Path file=java.nio.file.Files.createTempDirectory("furnace-facts-store").resolve("task.json");
        TaskRuntimeStore.write(file,tail);
        check(TaskRuntimeStore.read(file).toData().equals(tail.toData()),"真实文件严格写读保留机器旁事实和数值");
        Fake afterRestart=new Fake();TaskRuntime recovered=new TaskRuntime(afterRestart);
        recovered.restore(restored,"world","new-episode",ExecutionPlan.Mode.ONE_RECIPE);
        check(recovered.phase()==TaskRuntime.Phase.BLOCKED&&afterRestart.moves==0&&afterRestart.samples==0,"跨进程事实不能重建lifetime或自动重放");
        runtime.observeMachine(port.clock+2,port.clock+2,(port.clock+2)*50000000L);
        check(Boolean.TRUE.equals(summary(runtime).get("gap")),"漏真实END明确封缺口");
        long before=facts(runtime,"frames");tick(runtime,port);
        check(facts(runtime,"frames")==before,"后面相符不补帧洗掉缺口");
        runtime.resume("world");check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.moves==2,"事实未认证不能继续加工或补投");
        Map<String,Object> tampered=new LinkedHashMap<String,Object>(tail.toData());tampered.put("runtimeSchema",2L);
        reject(()->TaskRuntimeStore.Envelope.fromData(tampered),"旧schema不得偷带机器事实");
        check(summary(runtime).get("productionVerified").equals(Boolean.FALSE),"原始观察不自证产物归属");
        failedWrite(false);failedWrite(true);failedInitialObservation();lateConfirmation(false);lateConfirmation(true);
        System.out.println("TaskRuntimeFurnaceFactsTest: "+checks+" checks");
    }
    private static void lateConfirmation(boolean paused)throws Exception {
        Fake port=new Fake();TaskRuntime runtime=fed(port);if(paused){runtime.pause();}
        java.lang.reflect.Field started=TaskRuntime.class.getDeclaredField("writeStarted");started.setAccessible(true);started.setLong(runtime,System.nanoTime()-11000000000L);
        tick(runtime,port);int calls=port.writeCalls;
        check(facts(runtime,"persistedFrames")==0&&port.moves==2&&!Boolean.TRUE.equals(summary(runtime).get("gap")),
                "原确认Future长等待仍保留一次投料，无时间误判缺口");
        port.pending.complete(null);
        for(int i=0;i<3;i++){tick(runtime,port);}
        check(facts(runtime,"persistedFrames")>=1&&port.writeCalls>=calls&&port.moves==2,
                paused?"暂停后晚成功只确认原前缀，不能重投":"长等待成功确认原前缀，投料仍恰好一次");
    }
    private static TaskRuntime fed(Fake port){
        TaskRuntime runtime=new TaskRuntime(port);runtime.start(plan(),config(),"task","episode",ExecutionPlan.Mode.ONE_RECIPE);
        for(int i=0;i<8;i++){tick(runtime,port);}runtime.transfer(TaskSession.Kind.TAKE,"ore",1,chest(),bag(0));settle(runtime,port);
        runtime.transfer(TaskSession.Kind.FEED,"ore",1,bag(0),input());port.pending.complete(null);tick(runtime,port);return runtime;
    }
    private static void failedWrite(boolean asynchronous){
        Fake port=new Fake();TaskRuntime runtime=fed(port);runtime.pause();port.pending.complete(null);
        if(!asynchronous){port.rejectWrite=true;}
        tick(runtime,port);
        if(asynchronous){port.pending.completeExceptionally(new IllegalStateException("disk"));tick(runtime,port);}
        int calls=port.writeCalls;
        for(int i=0;i<8;i++){tick(runtime,port);}
        check(port.writeCalls==calls&&port.moves==2&&Boolean.TRUE.equals(summary(runtime).get("gap")),
                asynchronous?"Future失败保留缺口且不重发文件或FEED":"同步文件拒绝不会每END重试");
    }
    private static void failedInitialObservation(){
        Fake port=new Fake();port.rejectSample=true;TaskRuntime runtime=fed(port);
        check(Boolean.TRUE.equals(summary(runtime).get("gap"))&&frameCount(port.writes.get(3))==0,"首帧失败仍把已发生FEED与缺口一同落盘");
        port.pending.complete(null);tick(runtime,port);
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED&&port.moves==2,"首帧失败不重投或收货");
    }
    private static Map<?,?> summary(TaskRuntime runtime){Object value=runtime.status().get("furnaceFacts");if(!(value instanceof Map<?,?>)){throw new AssertionError("缺少运行期机器事实摘要");}return (Map<?,?>)value;}
    private static long facts(TaskRuntime runtime,String key){return ((Number)summary(runtime).get(key)).longValue();}
    private static int frameCount(TaskRuntimeStore.Envelope envelope){return ((List<?>)((Map<?,?>)envelope.toData().get("furnaceFacts")).get("frames")).size();}
    private static void tick(TaskRuntime runtime,Fake port){port.clock++;runtime.observeMachine(port.clock,port.clock,port.clock*50000000L);runtime.tick();}
    private static void settle(TaskRuntime runtime,Fake port){port.pending.complete(null);tick(runtime,port);port.pending.complete(null);tick(runtime,port);}
    private static Endpoint chest(){return Endpoint.block("world",0,0,4,0,"minecraft-chest",1,0,-1);}
    private static Endpoint input(){return Endpoint.block("world",0,1,4,0,"minecraft-furnace",1,0,1);}
    private static Endpoint output(){return Endpoint.block("world",0,1,4,0,"minecraft-furnace",1,2,0);}
    private static Endpoint station(){return Endpoint.block("world",0,1,4,0,"minecraft-furnace",1,0,-1);}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot);}
    private static ExecutionPlan plan(){return ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}","ingot",1,1,
            Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));}
    private static TaskConfiguration config(){List<Binding> list=new ArrayList<Binding>();
        list.add(new Binding(0,Role.SOURCE,chest()));list.add(new Binding(0,Role.INPUT,input()));list.add(new Binding(0,Role.OUTPUT,output()));list.add(new Binding(0,Role.DEPOSIT,chest()));
        for(int i=0;i<36;i++){list.add(new Binding(0,Role.BACKPACK,bag(i)));}return new TaskConfiguration("world",1,list);}
    private static final class Fake implements TaskRuntime.Ports {
        final Map<String,TaskRuntime.Slot> slots=new LinkedHashMap<String,TaskRuntime.Slot>();
        final List<TaskRuntimeStore.Envelope> writes=new ArrayList<TaskRuntimeStore.Envelope>();
        CompletableFuture<Void> pending;long clock;int moves,samples,cook,burn,writeCalls;boolean rejectWrite,rejectSample;
        Fake(){put(chest(),"ore",1);put(input(),null,0);put(output(),null,0);for(int i=0;i<36;i++){put(bag(i),null,0);}}
        void put(Endpoint endpoint,String item,long count){slots.put(endpoint.physicalSlotId(),new TaskRuntime.Slot(endpoint,item,count,64,64));}
        public TaskRuntime.Slot read(Endpoint endpoint){TaskRuntime.Slot old=slots.get(endpoint.physicalSlotId());return new TaskRuntime.Slot(endpoint,old.item,old.count,64,64);}
        public Future<Void> write(TaskRuntimeStore.Envelope envelope){writeCalls++;if(rejectWrite){throw new IllegalStateException("queue full");}writes.add(envelope);pending=new CompletableFuture<Void>();return pending;}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){
            TaskRuntime.Slot from=read(intent.source),to=read(intent.target);put(intent.source,from.count==intent.count?null:from.item,from.count-intent.count);put(intent.target,intent.item,to.count+intent.count);moves++;
            return new TransferReceipt(intent,episode,sequence,read(intent.source).item,read(intent.source).count,read(intent.target).item,read(intent.target).count);
        }
        public TransferReceipt feedFurnace(FurnaceFeedTransaction.Request request,String episode,long sequence){return execute(request.transfer,episode,sequence);}
        public FurnaceProcessFacts.Frame sampleFurnace(Endpoint at,long serverTick,long worldTick,long nanoTime){samples++;if(rejectSample){throw new IllegalStateException("unloaded");}
            TaskRuntime.Slot in=read(input()),out=read(output());return new FurnaceProcessFacts.Frame(at,"native-lifetime",serverTick,worldTick,nanoTime,java.util.Arrays.asList(
                    new WorkbenchTransaction.Stack(in.item,in.count,64,64),new WorkbenchTransaction.Stack("coal",1,64,64),new WorkbenchTransaction.Stack(out.item,out.count,64,64)),burn,1600,cook);}
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private static void reject(Runnable operation,String message){checks++;try{operation.run();}catch(IllegalArgumentException expected){return;}throw new AssertionError(message);}
}
