package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Future;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 只在pending前以真实只读许可选面；候选面不能复制库存或洗掉未知动作。 */
public final class AutomaticAccessRuntimeTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Fixture selected=new Fixture(1,3);selected.start();selected.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,selected.source(1),TaskRuntimeLogisticsTest.bag(0));
        check(selected.port.probes.equals(java.util.Arrays.asList("1:-1","2:-1")),"明确拒绝第一面才检查第二已授权面");
        check(selected.port.base.last.pendingIntent.source.side==2&&selected.port.base.moves==0,"选好面后仅落pending，不提前执行");
        check(selected.port.base.last.configuration.automaticAccess&&TaskRuntimeStore.Envelope.fromData(selected.port.base.last.toData()).configuration.automaticAccess,"自动标记严格持久恢复");
        selected.settle();check(selected.port.base.moves==1&&selected.port.probes.size()==2,"pending后只执行原选中面一次，不重选");

        Fixture feed=new Fixture(1,3);feed.port.base.put(TaskRuntimeLogisticsTest.bag(0),"ore",1);feed.start();
        // 初始背包属于私人，先用正式TAKE取得另一格的任务材料。
        feed.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,feed.source(1),TaskRuntimeLogisticsTest.bag(0));feed.settle();
        feed.port.probes.clear();feed.runtime.transfer(TaskSession.Kind.FEED,"ore",1,TaskRuntimeLogisticsTest.bag(0),feed.input(1));
        check(feed.port.probes.equals(java.util.Arrays.asList("-1:1","-1:4"))&&feed.port.base.last.pendingIntent.target.side==4,"输入面可独立选择，不改物理槽和数量");

        for(String mode:new String[]{"deny","throw","drift","slow"}){
            Fixture stopped=new Fixture(1,3);stopped.port.mode=mode;stopped.start();stopped.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,stopped.source(1),TaskRuntimeLogisticsTest.bag(0));
            check(stopped.runtime.phase()==TaskRuntime.Phase.BLOCKED&&stopped.port.base.last==null&&stopped.port.base.moves==0,"候选"+mode+"在新pending前停止");
            if(!mode.equals("deny")&&!mode.equals("slow")){check(stopped.port.probes.size()==1,"异常或漂移不能换面继续："+mode);}
        }
        Fixture slowAllowed=new Fixture(1,3);slowAllowed.port.mode="slow-allow";slowAllowed.start();
        slowAllowed.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,slowAllowed.source(1),TaskRuntimeLogisticsTest.bag(0));
        check(slowAllowed.runtime.phase()==TaskRuntime.Phase.WRITE_PENDING&&slowAllowed.port.base.moves==0,
                "真实许可慢于50ms仍可建立原写前记录，未提前执行");
        Fixture unknown=new Fixture(1,3);unknown.start();unknown.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,unknown.source(1),TaskRuntimeLogisticsTest.bag(0));
        unknown.port.failExecute=true;unknown.port.base.pending.complete(null);unknown.runtime.tick();
        check(unknown.runtime.phase()==TaskRuntime.Phase.BLOCKED&&unknown.port.base.last.pendingIntent!=null&&unknown.port.probes.size()==2,"晚执行失败保原pending，不换面");
        Fixture restored=new Fixture(1,3);restored.runtime.restore(TaskRuntimeStore.Envelope.fromData(unknown.port.base.last.toData()),"world","new",ExecutionPlan.Mode.ONE_RECIPE);
        for(int i=0;i<20;i++){restored.runtime.tick();}
        check(restored.runtime.phase()==TaskRuntime.Phase.BLOCKED&&restored.port.probes.isEmpty()&&restored.port.base.moves==0,"恢复未知pending零probe零重发");

        Fixture shortage=new Fixture(4,3);shortage.start();shortage.runtime.enableAutomaticLogistics();shortage.run(50);
        check(shortage.runtime.phase()==TaskRuntime.Phase.BLOCKED&&shortage.port.base.moves==0&&shortage.port.probes.isEmpty(),"两个面看到的同一来源3不能冒称6满足需求4");
        check(shortage.runtime.reason().contains("不足"),"真实缺料在任何新动作前明确停止");
        TaskConfiguration legacy=new TaskConfiguration("world",1,shortage.configuration.bindings);
        check(!legacy.automaticAccess&&!TaskConfiguration.fromData(legacy.toData()).automaticAccess,"旧配置不获得自动面标记");
        java.util.Map<String,Object> invalid=new java.util.LinkedHashMap<String,Object>(selected.configuration.toData());invalid.put("automaticAccess",false);
        reject(()->TaskConfiguration.fromData(invalid),"自动选面标记不可伪为false");
        java.util.Map<String,Object> recursive=new java.util.LinkedHashMap<String,Object>(selected.configuration.toData());recursive.put("baseConfiguration",selected.configuration.toData());
        reject(()->TaskConfiguration.fromData(recursive),"自动面wrapper不接受递归嵌套");
        TaskRuntimeLogisticsTest.Fixture noProbe=new TaskRuntimeLogisticsTest.Fixture(1,1);
        noProbe.runtime.startLogistics(noProbe.plan,noProbe.config.withAutomaticAccess(),"task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.singletonList(noProbe.edit));
        noProbe.scan();noProbe.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,TaskRuntimeLogisticsTest.source(),TaskRuntimeLogisticsTest.bag(0));
        check(noProbe.runtime.phase()==TaskRuntime.Phase.BLOCKED&&noProbe.port.last==null,"未接真实probe的端口拒新自动配置，旧配置不受影响");
        Fixture changedInput=new Fixture(1,3);changedInput.start();changedInput.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,changedInput.source(1),TaskRuntimeLogisticsTest.bag(0));changedInput.settle();
        changedInput.port.probes.clear();changedInput.port.mode="dynamic-drift";
        TaskRuntimeStore.Envelope prior=changedInput.port.base.last;
        changedInput.runtime.transfer(TaskSession.Kind.FEED,"ore",1,TaskRuntimeLogisticsTest.bag(0),changedInput.input(1));
        check(changedInput.runtime.phase()==TaskRuntime.Phase.BLOCKED&&changedInput.port.probes.size()==1&&changedInput.port.base.last==prior&&prior.pendingIntent==null,"动态机器槽probe后漂移也停于新pending之前");
        System.out.println("AutomaticAccessRuntimeTest: "+checks+" checks passed");
    }
    private static final class Fixture {
        final TaskRuntimeLogisticsTest.Fixture base;final TaskConfiguration configuration;final Port port;final TaskRuntime runtime;
        Fixture(long actual,int available){
            base=new TaskRuntimeLogisticsTest.Fixture(actual,available);List<Binding> bindings=new ArrayList<Binding>();
            for(Binding binding:base.config.bindings){Endpoint e=binding.endpoint;
                if(e.location==Location.BLOCK){e=Endpoint.inventory(e.worldKey,e.dimension,e.x,e.y,e.z,3,e.slot,binding.role==Role.OUTPUT?0:1);}
                bindings.add(new Binding(binding.stepNodeId,binding.role,e));
            }
            bindings.add(new Binding(0,Role.SOURCE,source(2)));bindings.add(new Binding(0,Role.INPUT,input(4)));
            configuration=new TaskConfiguration("world",1,bindings).withAutomaticAccess();port=new Port(base.port);runtime=new TaskRuntime(port);
        }
        Endpoint source(int side){return Endpoint.inventory("world",0,0,4,0,3,0,side);}
        Endpoint input(int side){return Endpoint.inventory("world",0,1,4,0,3,0,side);}
        void start(){runtime.startLogistics(base.plan,configuration,"task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.singletonList(base.edit));for(int i=0;i<30&&runtime.phase()==TaskRuntime.Phase.SCANNING;i++){runtime.tick();}}
        void settle(){base.port.pending.complete(null);runtime.tick();base.port.pending.complete(null);runtime.tick();}
        void run(int count){for(int i=0;i<count;i++){if(base.port.pending!=null){base.port.pending.complete(null);}runtime.tick();}}
    }
    private static final class Port implements TaskRuntime.Ports {
        final TaskRuntimeLogisticsTest.Fake base;final List<String> probes=new ArrayList<String>();String mode="";boolean failExecute;
        Port(TaskRuntimeLogisticsTest.Fake base){this.base=base;}
        public TaskRuntime.Slot read(Endpoint endpoint){return base.read(endpoint);}
        public Future<Void> write(TaskRuntimeStore.Envelope value){return base.write(value);}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("不用旧执行口");}
        public boolean transferAllowed(TransferIntent candidate,TaskConfiguration config,List<WorkbenchTransaction.Stack> before,List<Integer> reserved,String episode)throws Exception {
            probes.add(candidate.source.side+":"+candidate.target.side);
            if(before.size()!=36||reserved.size()!=36||base.last!=null&&base.last.pendingIntent!=null){throw new AssertionError("只读probe须在pending前，保完整私人基线");}
            if(mode.equals("throw")){throw new IllegalStateException("真实接口异常");}
            if(mode.equals("drift")){base.put(candidate.source,"ore",2);return false;}
            if(mode.equals("dynamic-drift")){base.put(candidate.target,"ore",1);return true;}
            if(mode.startsWith("slow")){Thread.sleep(60);return mode.equals("slow-allow");}
            return !mode.equals("deny")&&(candidate.source.side==2||candidate.target.side==4);
        }
        public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration config,List<WorkbenchTransaction.Stack> before,List<Integer> reserved,String episode,long sequence){
            if(failExecute){throw new IllegalStateException("执行结果未知");}return base.executeLogistics(intent,config,before,reserved,episode,sequence);
        }
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static void reject(Runnable operation,String reason){checks++;try{operation.run();}catch(IllegalArgumentException expected){return;}throw new AssertionError(reason);}
}
