package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 配置范围与完整树分离；旧保存不得获得新的步骤授权。 */
public final class ConfiguredExecutionScopeTest {
    private static int checks;
    private ConfiguredExecutionScopeTest() { }
    public static void main(String[] args) throws Exception {
        ExecutionPlan tree=tree();
        ExecutionPlan middle=select(tree,Collections.singletonList(1));
        check(middle.steps.size()==1&&middle.steps.get(0).node.id==1,"未配置上游和下游不得进入执行步骤");
        check(middle.steps.get(0).node==tree.steps.get(1).node,"保留原节点目标、产率、依赖和配方身份");
        check(middle.roots.equals(Collections.singletonList(1)),"中间节点成为本次终端产物");
        ExecutionPlan serial=select(tree,Arrays.asList(2,0));
        check(serial.steps.get(0).node.id==0&&serial.steps.get(1).node.id==2,"用户集合顺序不改变原树拓扑顺序");
        check(serial.roots.equals(Arrays.asList(0,2)),"没有配置的中间步骤不会连接两个离散已配节点");
        check(middle.treeSteps.size()==3&&middle.treeRoots.equals(Collections.singletonList(2)),"完整原树仍保留");
        check(middle.sameTreeAndScope(select(tree,Collections.singletonList(1))),"相同完整树和范围身份稳定");
        check(tree.sameTreeAndScope(select(tree,Arrays.asList(0,1,2))),"旧全树只可等价于显式全选");
        check(!middle.sameTreeAndScope(select(tree,Collections.singletonList(0))),"不同范围不等价");
        Map<String,Object> changedTree=new LinkedHashMap<String,Object>(middle.toData());
        List<Object> changedNodes=new ArrayList<Object>((List<?>)changedTree.get("nodes"));
        Map<String,Object> changedRoot=new LinkedHashMap<String,Object>(TaskConfiguration.map(changedNodes.get(2)));
        changedRoot.put("target",2L);changedNodes.set(2,changedRoot);changedTree.put("nodes",changedNodes);
        check(!middle.sameTreeAndScope(ExecutionPlan.fromData(changedTree)),"未执行节点改树也使原上下文过期");
        Map<String,Object> wrongOrder=new LinkedHashMap<String,Object>(serial.toData());wrongOrder.put("configuredNodeIds",Arrays.<Object>asList(2L,0L));
        reject(()->ExecutionPlan.fromData(wrongOrder),"冻结范围顺序不得篡改");
        Map<String,Object> wrongScope=new LinkedHashMap<String,Object>(middle.toData());wrongScope.put("configuredNodeIds",Collections.<Object>singletonList(99L));
        reject(()->ExecutionPlan.fromData(wrongScope),"持久范围不得引用树外node");
        check(ExecutionPlan.fromData(middle.toData()).toData().equals(middle.toData()),"完整树与范围格式严格往返");
        reject(()->select(tree,Collections.<Integer>emptyList()),"空scope拒绝");
        reject(()->select(tree,Arrays.asList(1,1)),"重复scope拒绝");
        reject(()->select(tree,Collections.singletonList(99)),"树外scope拒绝");
        sessionRoundTrip(middle);
        modeRoundTrips(middle);
        runtimeRoundTrip(middle);
        System.out.println("ConfiguredExecutionScopeTest: "+checks+" checks passed");
    }
    private static void sessionRoundTrip(ExecutionPlan plan) {
        MachineInputConfiguration input=MachineInputConfiguration.empty(plan,1).assign(0,"ore").quantity(0,2);
        TaskSession session=TaskSession.logistics(plan,"scoped-task","world",Collections.singletonList(input));
        session.start();approve(session);session.beginBatch(ExecutionPlan.Mode.ALL_REMAINING);
        TaskSession.Pending unknown=session.begin(TaskSession.Kind.TAKE,"ore",2,0);
        TaskSession restored=TaskSession.restore(session.checkpoint(),"world");
        check(restored.plan.steps.size()==1&&restored.plan.steps.get(0).node.id==1,"恢复不得扩成整树");
        check(restored.pending()!=null&&restored.state()==TaskSession.State.NEEDS_CONFIRMATION,"未知pending恢复不授执行权限");
        reject(()->restored.begin(TaskSession.Kind.TAKE,"ore",2,0),"未知pending不能重发");
        check(!restored.confirm(unknown.actionId,unknown.generation,2),"旧代次回执不能确认新会话");
        TaskSession complete=TaskSession.logistics(plan,"complete-task","world",Collections.singletonList(input));
        complete.start();approve(complete);complete.beginBatch(ExecutionPlan.Mode.ALL_REMAINING);
        done(complete,TaskSession.Kind.COLLECT,"ingot",3,0);
        done(complete,TaskSession.Kind.DEPOSIT,"ingot",3,3);complete.finishBatch();
        check(complete.state()==TaskSession.State.COMPLETED,"仅中间node按原目标3收存并完成");
        check(TaskSession.restore(complete.checkpoint(),"world").stepIndex()==1,"完成日志按scope严格重放");
        Map<String,Object> downgraded=new LinkedHashMap<String,Object>(session.checkpoint());
        downgraded.put("schemaVersion",3L);
        reject(()->TaskSession.restore(downgraded,"world"),"旧schema不能解释新scope");
    }
    private static void runtimeRoundTrip(ExecutionPlan plan) {
        TaskRuntimeLogisticsTest.Fixture fixture=new TaskRuntimeLogisticsTest.Fixture(2,4);
        List<TaskConfiguration.Binding> bindings=new ArrayList<TaskConfiguration.Binding>();
        for(TaskConfiguration.Binding binding:fixture.config.bindings) {
            bindings.add(new TaskConfiguration.Binding(1,binding.role,binding.endpoint));
        }
        TaskConfiguration config=new TaskConfiguration("world",1,bindings);
        MachineInputConfiguration input=MachineInputConfiguration.empty(plan,1).assign(0,"ore").quantity(0,2);
        fixture.runtime.startLogistics(plan,config,"runtime-scope","episode",ExecutionPlan.Mode.ALL_REMAINING,Collections.singletonList(input));
        fixture.scan();fixture.runtime.enableAutomaticLogistics();fixture.run(60);
        check(fixture.port.last!=null,"scope启动持久化");
        TaskRuntimeStore.Envelope saved=fixture.port.last;
        TaskRuntimeStore.Envelope roundtrip=TaskRuntimeStore.Envelope.fromData(saved.toData());
        check(roundtrip.restore("world").plan.steps.size()==1,"运行存档完整往返不扩scope");
        check(roundtrip.toData().equals(saved.toData()),"runtime scope格式往返稳定");
        Map<String,Object> downgrade=new LinkedHashMap<String,Object>(saved.toData());downgrade.put("runtimeSchema",5L);
        reject(()->TaskRuntimeStore.Envelope.fromData(downgrade),"旧runtime不能携带scope会话");
        downgrade.remove("baseRuntimeSchema");
        reject(()->TaskRuntimeStore.Envelope.fromData(downgrade),"删wrapper字段仍不能降级scope会话");
        TaskRuntimeLogisticsTest.Fixture unknown=new TaskRuntimeLogisticsTest.Fixture(2,4);
        unknown.runtime.startLogistics(plan,config,"unknown-scope","episode",ExecutionPlan.Mode.ALL_REMAINING,Collections.singletonList(input));
        unknown.scan();unknown.runtime.transfer(TaskSession.Kind.TAKE,"ore",2,TaskRuntimeLogisticsTest.source(),TaskRuntimeLogisticsTest.bag(0));
        TaskRuntimeStore.Envelope pending=TaskRuntimeStore.Envelope.fromData(unknown.port.last.toData());
        TaskRuntimeLogisticsTest.Fixture recovered=new TaskRuntimeLogisticsTest.Fixture(2,4);
        recovered.runtime.restore(pending,"world","next",ExecutionPlan.Mode.ALL_REMAINING);recovered.run(30);
        check(recovered.runtime.phase()==TaskRuntime.Phase.BLOCKED&&recovered.port.moves==0,"scope未知WAL恢复不得重发");
        check(pending.restore("world").plan.configuredNodeIds.equals(Collections.singletonList(1)),"未知WAL保留原scope");
    }
    private static void modeRoundTrips(ExecutionPlan middle) {
        MachineInputConfiguration input=MachineInputConfiguration.empty(middle,1).assign(0,"ore").quantity(0,2);
        TaskSession old=new TaskSession(middle,"old-scope","world");
        check(TaskSession.restore(old.checkpoint(),"world").plan.sameTreeAndScope(middle),"scope保留旧非物流模式");
        TaskSession machine=new TaskSession(middle,"machine-scope","world",Collections.singletonList(input));
        check(TaskSession.restore(machine.checkpoint(),"world").machineInputs().size()==1,"scope保留旧逐槽模式");
        ExecutionPlan mixed=select(tree(),Arrays.asList(0,1));
        MachineInputConfiguration mixedInput=MachineInputConfiguration.empty(mixed,1).assign(0,"ore").quantity(0,1);
        TaskSession mixedSession=TaskSession.mixedLogistics(mixed,"mixed-scope","world",Collections.singletonList(mixedInput),Collections.singleton(0));
        TaskSession restoredMixed=TaskSession.restore(mixedSession.checkpoint(),"world");
        check(restoredMixed.mixedLogistics()&&restoredMixed.isWorkbenchNode(0)&&restoredMixed.plan.steps.size()==2,"scope保留混合角色分区");
        ExecutionPlan fluidTree=ExecutionPlan.compile("fluid-tree",Collections.singletonList(new ExecutionPlan.Node(0,"fluid","out",1,1,
                Collections.<String,Long>emptyMap(),Collections.<String,Long>emptyMap(),amount("water",1000),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
        ExecutionPlan fluid=select(fluidTree,Collections.singletonList(0));
        TaskSession fluidSession=TaskSession.logistics(fluid,"fluid-scope","world",Collections.<MachineInputConfiguration>emptyList());
        check(TaskSession.restore(fluidSession.checkpoint(),"world").hasFluidInputs(),"scope保留无载体流体旧模式");
        TaskSession carrier=TaskSession.carrierLogistics(fluid,"carrier-scope","world",Collections.<MachineInputConfiguration>emptyList());
        check(TaskSession.restore(carrier.checkpoint(),"world").carrierLifecycle(),"scope保留流体载体所有权模式");
    }
    static ExecutionPlan tree() {
        List<ExecutionPlan.Node> nodes=new ArrayList<ExecutionPlan.Node>();
        nodes.add(new ExecutionPlan.Node(0,"mine","ore",2,1,amount("stone",1),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true));
        nodes.add(new ExecutionPlan.Node(1,"smelt","ingot",3,2,amount("ore",1),Collections.<String,Long>emptyMap(),Collections.singletonList(0),true));
        nodes.add(new ExecutionPlan.Node(2,"pickaxe","pickaxe",1,1,amount("ingot",3),Collections.<String,Long>emptyMap(),Collections.singletonList(1),true));
        return ExecutionPlan.compile("tree",nodes,Collections.singletonList(2));
    }
    private static ExecutionPlan select(ExecutionPlan plan,List<Integer> ids) {
        try { return (ExecutionPlan)ExecutionPlan.class.getMethod("selectConfiguredNodes",List.class).invoke(plan,ids); }
        catch(InvocationTargetException failure) { throw (RuntimeException)failure.getCause(); }
        catch(ReflectiveOperationException failure) { throw new AssertionError("缺少显式冻结执行范围，不能直接删整树完整性门",failure); }
    }
    private static Map<String,Long> amount(String item,long count) { Map<String,Long> m=new LinkedHashMap<String,Long>();m.put(item,count);return m; }
    private static void approve(TaskSession s) { check(s.approvePrecheck(s.generation(),s.taskId,s.plan.snapshotId,s.worldKey,true,true,true,ExecutionPlan.Mode.ALL_REMAINING,s.plan.steps.get(s.stepIndex()).runs,TaskSession.Processing.CLEAR),"预检通过"); }
    private static void done(TaskSession s,TaskSession.Kind kind,String item,long count,long before) { TaskSession.Pending p=s.begin(kind,item,count,before);check(s.confirm(p.actionId,p.generation,kind==TaskSession.Kind.DEPOSIT?before-count:before+count),"确认真实物流"); }
    private static void reject(Runnable operation,String reason) { checks++;try { operation.run(); } catch(IllegalArgumentException|IllegalStateException expected) { return; }throw new AssertionError(reason); }
    private static void check(boolean value,String reason) { checks++;if(!value){throw new AssertionError(reason);} }
}
