package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;

/** 独立审查复现：显式重启不能把已移走的初始产物继续计入目标。 */
public final class ExplicitRestartStockTargetAuditTest {
    public static void main(String[] args)throws Exception {
        Class<?> fixtureType=Class.forName("org.betterautosteve.client.FreshFluidStartHostTest$Fixture");
        Constructor<?> constructor=fixtureType.getDeclaredConstructor(boolean.class);constructor.setAccessible(true);
        try(AutoCloseable fixture=(AutoCloseable)constructor.newInstance(false)){
            Object port=field(fixture,"port");StationBindings bindings=(StationBindings)field(fixture,"bindings");
            TaskConfiguration configuration=(TaskConfiguration)field(fixture,"configuration");
            @SuppressWarnings("unchecked") List<Stack> bag=(List<Stack>)field(port,"bag");
            bag.set(1,new Stack("dough",1,64,64));
            TaskRuntime runtime=new TaskRuntime((TaskRuntime.Ports)port);
            runtime.startStockAwareLogistics(bindings.plan,configuration,"explicit-target-audit","episode",ExecutionPlan.Mode.ONE_RECIPE,bindings.backpackMachineInputs(),Collections.emptyList());
            ready(runtime);runtime.transferFluid(configuration.fluidBindings.get(0),0,1000);ready(runtime);
            runtime.pause();bag.set(1,new Stack(null,0,64,64));
            runtime.recheckConfiguredTask("world");ready(runtime);
            Field output=port.getClass().getDeclaredField("output");output.setAccessible(true);output.setInt(port,1);
            runtime.enableAutomaticLogistics();for(int tick=0;tick<300&&runtime.phase()!=TaskRuntime.Phase.COMPLETED&&runtime.phase()!=TaskRuntime.Phase.BLOCKED;tick++){runtime.tick();}
            int current=0;for(Stack value:bag){if("dough".equals(value.item)){current+=value.count;}}
            if(runtime.phase()==TaskRuntime.Phase.COMPLETED&&current<2&&!Boolean.TRUE.equals(runtime.status().get("needsNewEpoch"))){
                throw new AssertionError("显式重启沿用已拿走的初始现货抵扣：目标2、当前"+current+"却COMPLETED；"+runtime.reason());
            }
            if(runtime.phase()!=TaskRuntime.Phase.COMPLETED||current!=1||!Boolean.TRUE.equals(runtime.status().get("needsNewEpoch"))
                    ||!runtime.reason().contains("缺")){throw new AssertionError("旧批应保留原投料收尾，再明确通知新轮补缺："+runtime.status());}
            System.out.println("ExplicitRestartStockTargetAuditTest: no false goal completion; phase="+runtime.phase()+", current="+current);
        }
    }
    private static void ready(TaskRuntime runtime){
        for(int tick=0;tick<200;tick++){runtime.tick();if(runtime.phase()==TaskRuntime.Phase.READY){return;}if(runtime.phase()==TaskRuntime.Phase.BLOCKED){throw new AssertionError(runtime.reason());}}
        throw new AssertionError("未能就绪："+runtime.phase()+" / "+runtime.reason());
    }
    private static Object field(Object target,String name)throws Exception {Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);}
}
