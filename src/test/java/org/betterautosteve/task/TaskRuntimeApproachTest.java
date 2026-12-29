package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Future;

/** 到达之前只固定随身背包；未知外部库存不能读取或生成写前意图。 */
public final class TaskRuntimeApproachTest {
    private TaskRuntimeApproachTest() {}
    public static void main(String[] args) throws Exception {
        TaskRuntime.Ports.class.getMethod("prepareWorkspace", List.class, String.class);
        Gate port = new Gate(); TaskRuntime runtime = new TaskRuntime(port);
        runtime.start(plan(), config(), "task", "episode", ExecutionPlan.Mode.ONE_RECIPE);
        for (int i=0;i<20;i++) { runtime.tick(); }
        check(runtime.phase()==TaskRuntime.Phase.SCANNING && port.reads==0 && port.delegate.writes.isEmpty(), "未到达零库存读取零日志");
        runtime.pause(); int calls=port.prepares; runtime.tick();
        check(port.cancels>0 && calls==port.prepares, "暂停释放移动且不继续寻路");
        runtime.resume("world"); port.arrived=true;
        for (int i=0;i<10;i++) { runtime.tick(); }
        check(runtime.phase()==TaskRuntime.Phase.READY && port.reads>0, "真实到达后才完整扫描就绪");
        port.arrived=false; runtime.pause(); runtime.resume("world"); runtime.tick();
        check(runtime.phase()==TaskRuntime.Phase.SCANNING, "恢复重新取得到达许可");
        runtime.worldChanged("other"); calls=port.prepares; runtime.tick();
        check(runtime.phase()==TaskRuntime.Phase.PAUSED && port.prepares==calls, "跨世界停止移动");
        port=new Gate();port.fail=true;runtime=new TaskRuntime(port);
        runtime.start(plan(),config(),"blocked","episode",ExecutionPlan.Mode.ONE_RECIPE);runtime.tick();
        check(runtime.phase()==TaskRuntime.Phase.BLOCKED && port.reads==0 && port.cancels>0,"不可达释放输入且不读库存");
        System.out.println("TaskRuntimeApproachTest: 6 checks passed");
    }
    private static ExecutionPlan plan() { return ExecutionPlan.compile("snap",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","plate",1,1,
            Collections.singletonMap("ore",2L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0)); }
    private static TaskConfiguration config() {
        List<TaskConfiguration.Binding> b=new ArrayList<TaskConfiguration.Binding>();
        b.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,TaskRuntimeWorkbenchTest.source()));
        for(TaskConfiguration.Role r:new TaskConfiguration.Role[]{TaskConfiguration.Role.INPUT,TaskConfiguration.Role.OUTPUT,TaskConfiguration.Role.DEPOSIT}) {
            b.add(new TaskConfiguration.Binding(0,r,TaskConfiguration.Endpoint.block("world",0,1,4,0,"minecraft-chest",1,0,-1)));
        }
        for(int i=0;i<36;i++){b.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.BACKPACK,TaskRuntimeWorkbenchTest.bag(i)));}
        return new TaskConfiguration("world",1,b);
    }
    private static final class Gate implements TaskRuntime.Ports {
        final TaskRuntimeWorkbenchTest.Fake delegate=new TaskRuntimeWorkbenchTest.Fake();
        boolean arrived,fail; int reads,prepares,cancels;
        public boolean prepareWorkspace(List<TaskConfiguration.Endpoint> endpoints,String episode) {
            prepares++;if(fail){throw new IllegalStateException("无共同操作点");}return arrived;
        }
        public void cancelMovement(){cancels++;}
        public TaskRuntime.Slot read(TaskConfiguration.Endpoint e) {
            if(e.location==TaskConfiguration.Location.BLOCK){reads++;if(!arrived){throw new AssertionError("远处不能读库存");}}
            TaskRuntime.Slot s=delegate.read(e);return s==null?new TaskRuntime.Slot(e,null,0,64,64):s;
        }
        public Future<Void> write(TaskRuntimeStore.Envelope e){return delegate.write(e);}
        public TransferReceipt execute(TransferIntent i,String e,long s){return delegate.execute(i,e,s);}
    }
    private static void check(boolean ok,String reason){if(!ok){throw new AssertionError(reason);}}
}
