package org.betterautosteve.task;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 一个真实输入槽的多个正规访问面不能变成多份投入额度。 */
public final class TaskRuntimeStoreSidedInputTest {
    public static void main(String[] args) {
        TaskRuntimeLogisticsTest.Fixture fixture=new TaskRuntimeLogisticsTest.Fixture(1,1);
        TaskSession session=TaskSession.logistics(fixture.plan,"task","world",Collections.singletonList(fixture.edit));
        List<TaskConfiguration.Binding> bindings=new ArrayList<TaskConfiguration.Binding>();
        for(TaskConfiguration.Binding binding:fixture.config.bindings){
            TaskConfiguration.Endpoint endpoint=binding.endpoint;
            if(binding.role==TaskConfiguration.Role.INPUT||binding.role==TaskConfiguration.Role.OUTPUT){
                endpoint=TaskConfiguration.Endpoint.inventory("world",0,1,4,0,3,endpoint.slot,endpoint.side);
            }
            bindings.add(new TaskConfiguration.Binding(binding.stepNodeId,binding.role,endpoint));
        }
        TaskConfiguration.Endpoint otherFace=TaskConfiguration.Endpoint.inventory("world",0,1,4,0,3,0,3);
        bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.INPUT,otherFace));
        TaskConfiguration sided=new TaskConfiguration("world",1,bindings);
        TaskRuntimeStore.validateLogisticsConfiguration(session,sided);
        if(sided.endpoints().size()!=fixture.config.endpoints().size()) {throw new AssertionError("额外候选面不新增物理库存槽");}
        List<TaskConfiguration.Binding> ambiguous=new ArrayList<TaskConfiguration.Binding>(bindings);
        ambiguous.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.INPUT,TaskConfiguration.Endpoint.inventory("world",0,2,4,0,3,0,3)));
        try{TaskRuntimeStore.validateLogisticsConfiguration(session,new TaskConfiguration("world",1,ambiguous));throw new AssertionError("两个真实库存的相同槽号不能共用单输入额度");}
        catch(IllegalArgumentException expected){ }
        System.out.println("TaskRuntimeStoreSidedInputTest: 3 checks passed");
    }
}
