package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** runtime5明确隔离机器库存新鲜变化和背包/私人/仓储的真实物理链。 */
public final class TaskRuntimeStoreLogisticsTest {
    private static int checks;
    private TaskRuntimeStoreLogisticsTest() {}
    public static void main(String[] args)throws Exception {
        Method start=TaskRuntime.class.getMethod("startLogistics",ExecutionPlan.class,TaskConfiguration.class,String.class,String.class,ExecutionPlan.Mode.class,List.class);
        TaskRuntimeLogisticsTest.Fixture fixture=new TaskRuntimeLogisticsTest.Fixture(2,2);
        fixture.port.put(TaskRuntimeLogisticsTest.bag(4),"private",3);
        fixture.start(start);fixture.scan();fixture.runtime.enableAutomaticLogistics();fixture.run(65);
        TaskRuntimeStore.Envelope saved=fixture.port.last;
        check(saved.initialBackpack.size()==36&&saved.privateReserved.get(4)==3,"完整私人初始基线持久");
        check(TaskRuntimeStore.Envelope.fromData(saved.toData()).toData().equals(saved.toData()),"runtime5严格往返");
        java.nio.file.Path file=java.nio.file.Files.createTempDirectory("logistics-store").resolve("task.json");
        TaskRuntimeStore.write(file,saved);check(TaskRuntimeStore.read(file).toData().equals(saved.toData()),"真实文件原子往返");
        for(int version:new int[]{1,2,3,4}) {
            Map<String,Object> changed=new LinkedHashMap<String,Object>(saved.toData());changed.put("runtimeSchema",version);
            reject(()->TaskRuntimeStore.Envelope.fromData(changed),"新物流禁止降级为旧过程语义");
        }
        Map<String,Object> missing=new LinkedHashMap<String,Object>(saved.toData());missing.remove("initialBackpack");
        reject(()->TaskRuntimeStore.Envelope.fromData(missing),"完整背包不能缺省");
        Map<String,Object> facts=new LinkedHashMap<String,Object>(saved.toData());facts.put("furnaceFacts",null);
        reject(()->TaskRuntimeStore.Envelope.fromData(facts),"物流schema不接受机器状态字段");
        Map<String,Object> privateChanged=new LinkedHashMap<String,Object>(saved.toData());List<Integer> counts=new ArrayList<Integer>(saved.privateReserved);counts.set(4,0);privateChanged.put("privateReserved",counts);
        reject(()->TaskRuntimeStore.Envelope.fromData(privateChanged),"不能把私人3降成任务货");
        TaskRuntimeLogisticsTest.Fixture pending=new TaskRuntimeLogisticsTest.Fixture(1,1);pending.start(start);pending.scan();
        pending.runtime.transfer(TaskSession.Kind.TAKE,"ore",1,TaskRuntimeLogisticsTest.source(),TaskRuntimeLogisticsTest.bag(0));
        TaskRuntimeStore.Envelope unknown=pending.port.last;
        TaskRuntimeLogisticsTest.Fixture restored=new TaskRuntimeLogisticsTest.Fixture(1,1);
        restored.runtime.restore(TaskRuntimeStore.Envelope.fromData(unknown.toData()),"world","next",ExecutionPlan.Mode.ONE_RECIPE);restored.run(20);
        check(restored.runtime.phase()==TaskRuntime.Phase.BLOCKED&&restored.port.moves==0,"未闭合pending禁止恢复派发");
        fixture.port.put(TaskRuntimeLogisticsTest.input(),null,0);fixture.port.put(TaskRuntimeLogisticsTest.output(),"ingot",1);fixture.run(70);
        check(fixture.runtime.phase()==TaskRuntime.Phase.COMPLETED,"已确认FEED后的外部库存变化可收货且闭合");
        TaskRuntimeStore.Envelope complete=TaskRuntimeStore.Envelope.fromData(fixture.port.last.toData());
        check(complete.receipts.size()==4,"TAKE/FEED/COLLECT/DEPOSIT各保真实双端");
        Map<String,Object> broken=new LinkedHashMap<String,Object>(complete.toData());List<Object> receipts=new ArrayList<Object>((List<?>)broken.get("receipts"));
        Map<String,Object> collect=new LinkedHashMap<String,Object>(TaskConfiguration.map(receipts.get(2)));
        Map<String,Object> intent=new LinkedHashMap<String,Object>(TaskConfiguration.map(collect.get("intent")));intent.put("targetBefore",1L);
        collect.put("intent",intent);receipts.set(2,collect);broken.put("receipts",receipts);
        reject(()->TaskRuntimeStore.Envelope.fromData(broken),"动态机器端不允许伪造背包连续链");
        TaskRuntimeLogisticsTest.Fixture external=new TaskRuntimeLogisticsTest.Fixture(0,0,2);
        external.port.put(TaskRuntimeLogisticsTest.output(),"ingot",1);
        external.runtime.startLogistics(external.plan,external.config,"task","episode",ExecutionPlan.Mode.ALL_REMAINING,java.util.Collections.singletonList(external.edit));external.scan();
        external.runtime.enableAutomaticLogistics();external.run(25);external.port.put(TaskRuntimeLogisticsTest.output(),"ingot",2);external.run(60);
        TaskRuntimeStore.Envelope outside=TaskRuntimeStore.Envelope.fromData(external.port.last.toData());
        check(external.runtime.phase()==TaskRuntime.Phase.COMPLETED&&outside.receipts.size()==3,"两条收货之间输出外部补货可合法跳变，背包和存储仍守恒");
        System.out.println("TaskRuntimeStoreLogisticsTest: "+checks+" checks passed");
    }
    private static void reject(Runnable operation,String reason){checks++;try{operation.run();}catch(IllegalArgumentException expected){return;}throw new AssertionError(reason);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
