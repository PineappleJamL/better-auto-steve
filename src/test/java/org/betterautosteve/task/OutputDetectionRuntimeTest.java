package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 检测身份不改NEI产物；异物品只观察，不搬走、不达标、不重投。 */
public final class OutputDetectionRuntimeTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        TaskRuntimeLogisticsTest.Fixture fixture=new TaskRuntimeLogisticsTest.Fixture(1,1);
        TaskConfiguration changed=fixture.config.withOutputDetections(Collections.singletonMap(0,"gold"));
        check(changed.outputIdentity(0,"ingot").equals("gold")&&fixture.config.outputIdentity(0,"ingot").equals("ingot"),"检测覆盖与旧默认独立");
        check(changed.worldKey.equals(fixture.config.worldKey)&&changed.bindingRevision==fixture.config.bindingRevision
                &&changed.bindings.equals(fixture.config.bindings),"检测不改物理权限和修订");
        check(TaskConfiguration.fromData(changed.toData()).toData().equals(changed.toData()),"新检测配置严格往返");
        reject(()->fixture.config.withOutputDetections(Collections.singletonMap(511,"gold")),"未配输出节点不能夹带检测");
        Map<String,Object> corrupt=new LinkedHashMap<String,Object>(changed.toData());corrupt.put("unexpected",true);
        reject(()->TaskConfiguration.fromData(corrupt),"新配置拒未知字段");
        Map<String,Object> duplicate=new LinkedHashMap<String,Object>(changed.toData());
        List<Object> detections=new ArrayList<Object>((List<?>)duplicate.get("outputDetections"));detections.add(detections.get(0));duplicate.put("outputDetections",detections);
        reject(()->TaskConfiguration.fromData(duplicate),"重复检测节点拒绝，不取最后一条");
        Map<String,Object> decimal=new LinkedHashMap<String,Object>(changed.toData());decimal.put("schemaVersion",3.0d);
        reject(()->TaskConfiguration.fromData(decimal),"检测schema必须精确整数");

        fixture.port.put(TaskRuntimeLogisticsTest.output(),"gold",1);
        fixture.runtime.startLogistics(fixture.plan,changed,"task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.singletonList(fixture.edit));
        fixture.scan();fixture.runtime.enableAutomaticLogistics();fixture.run(90);
        check(fixture.port.feeds==1&&fixture.port.collects.isEmpty()&&fixture.port.count(TaskRuntimeLogisticsTest.output())==1,"金锭仅观察，正常投一次后不收取");
        check(fixture.runtime.phase()==TaskRuntime.Phase.READY&&fixture.runtime.reason().contains("仅观察"),"异检测目标等待明确原因");
        int moves=fixture.port.moves;fixture.port.put(TaskRuntimeLogisticsTest.input(),null,0);fixture.run(80);
        check(fixture.port.moves==moves&&fixture.port.feeds==1,"已投后输入变空也不重投");
        TaskRuntimeStore.Envelope saved=TaskRuntimeStore.Envelope.fromData(fixture.port.last.toData());
        check(saved.configuration.outputIdentity(0,"ingot").equals("gold"),"运行信封保存独立身份");
        TaskRuntimeLogisticsTest.Fixture restart=new TaskRuntimeLogisticsTest.Fixture(1,0);
        restart.port.slots.clear();restart.port.slots.putAll(fixture.port.slots);
        restart.runtime.restore(saved,"world","new-episode",ExecutionPlan.Mode.ONE_RECIPE);restart.scan();restart.runtime.enableAutomaticLogistics();restart.run(70);
        check(restart.port.moves==0&&restart.port.feeds==0&&restart.runtime.phase()==TaskRuntime.Phase.READY,"重启只等待，不收异物品或重投");
        restart.port.put(TaskRuntimeLogisticsTest.output(),"ingot",1);restart.run(50);
        check(restart.port.moves==0&&restart.runtime.phase()==TaskRuntime.Phase.READY,"原产物也不能绕过当前异检测筛选");
        boolean denied=false;try{restart.runtime.transfer(TaskSession.Kind.COLLECT,"ingot",1,TaskRuntimeLogisticsTest.output(),TaskRuntimeLogisticsTest.bag(0));}catch(IllegalArgumentException expected){denied=true;}
        check(denied&&restart.port.moves==0,"手动内部收货入口同样核检测身份");

        ExecutionPlan scoped=fixture.plan.selectConfiguredNodes(Collections.singletonList(0));
        List<TaskRuntime.Slot> facts=new ArrayList<TaskRuntime.Slot>();
        for(TaskConfiguration.Endpoint endpoint:changed.endpoints()){
            facts.add(new TaskRuntime.Slot(endpoint,endpoint.physicalSlotId().equals(TaskRuntimeLogisticsTest.output().physicalSlotId())?"ingot":null,
                    endpoint.physicalSlotId().equals(TaskRuntimeLogisticsTest.output().physicalSlotId())?1:0,64,64));
        }
        StockPlan stock=StockPlan.compile(scoped,changed,Collections.singletonList(MachineInputConfiguration.empty(scoped,0).assign(0,"ore").quantity(0,1)),facts);
        check(stock.targets.get(0)==1&&stock.goalReserved.isEmpty(),"异检测OUTPUT内的原产物不计目标已满足");
        check(StockPlan.fromData(scoped,Collections.singletonList(MachineInputConfiguration.empty(scoped,0).assign(0,"ore").quantity(0,1)),stock.toData()).configuration.outputIdentity(0,"ingot").equals("gold"),"现货决定往返保检测身份");
        List<TaskConfiguration.Binding> explicit=new ArrayList<TaskConfiguration.Binding>(changed.bindings);
        explicit.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,TaskRuntimeLogisticsTest.output()));
        TaskConfiguration ownStorage=new TaskConfiguration("world",1,explicit).withOutputDetections(changed.outputDetections);
        StockPlan independent=StockPlan.compile(scoped,ownStorage,Collections.singletonList(MachineInputConfiguration.empty(scoped,0).assign(0,"ore").quantity(0,1)),facts);
        check(independent.targets.get(0)==0,"同物理另有明确来源用途仍保自身权限");
        TaskRuntimeLogisticsTest.Fixture completed=new TaskRuntimeLogisticsTest.Fixture(0,0);
        completed.port.put(TaskRuntimeLogisticsTest.output(),"ingot",1);
        completed.runtime.startLogistics(completed.plan,completed.config,"task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.singletonList(completed.edit));
        completed.scan();completed.runtime.enableAutomaticLogistics();completed.run(60);
        check(completed.runtime.phase()==TaskRuntime.Phase.COMPLETED,"对照原检测仍可正常收货完成");
        Map<String,Object> changedHistory=new LinkedHashMap<String,Object>(completed.port.last.toData());
        changedHistory.put("configuration",completed.config.withOutputDetections(Collections.singletonMap(0,"gold")).toData());
        reject(()->TaskRuntimeStore.Envelope.fromData(changedHistory),"不能给既有COLLECT回执换成异检测配置");
        ExecutionPlan.Node first=fixture.plan.steps.get(0).node;
        ExecutionPlan.Node next=new ExecutionPlan.Node(1,"next","tool",1,1,Collections.singletonMap("ingot",1L),Collections.<String,Long>emptyMap(),Collections.singletonList(0),true);
        ExecutionPlan chain=ExecutionPlan.compile("chain",java.util.Arrays.asList(first,next),Collections.singletonList(1)).selectConfiguredNodes(java.util.Arrays.asList(0,1));
        List<TaskConfiguration.Binding> aliases=new ArrayList<TaskConfiguration.Binding>(fixture.config.bindings);
        for(TaskConfiguration.Binding binding:fixture.config.bindings){
            TaskConfiguration.Endpoint endpoint=binding.endpoint;
            if(binding.role==TaskConfiguration.Role.INPUT||binding.role==TaskConfiguration.Role.OUTPUT){endpoint=TaskConfiguration.Endpoint.block("world",0,2,4,0,"machine-inventory",1,endpoint.slot,endpoint.side);}
            aliases.add(new TaskConfiguration.Binding(1,binding.role,endpoint));
        }
        aliases.add(new TaskConfiguration.Binding(1,TaskConfiguration.Role.SOURCE,TaskRuntimeLogisticsTest.output()));
        TaskConfiguration aliasConfig=new TaskConfiguration("world",1,aliases).withOutputDetections(Collections.singletonMap(0,"gold"));
        List<MachineInputConfiguration> chainInputs=java.util.Arrays.asList(MachineInputConfiguration.empty(chain,0).assign(0,"ore"),MachineInputConfiguration.empty(chain,1).assign(0,"ingot"));
        TaskSession chainSession=TaskSession.logistics(chain,"task","world",chainInputs);
        reject(()->TaskRuntimeStore.validateLogisticsConfiguration(chainSession,aliasConfig),"仅观察的上游不能通过下游来源角色洗成可搬运");
        System.out.println("OutputDetectionRuntimeTest: "+checks+" checks passed");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static void reject(Runnable operation,String reason){checks++;try{operation.run();}catch(IllegalArgumentException expected){return;}throw new AssertionError(reason);}
}
