package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Arrays;
import java.util.Collections;

/** 显式换机只替换当前节点的布局；其它用途仍保留原权限和冲突保护。 */
public final class StationBindingsMachineRebindTest {
    private static int checks;
    public static void main(String[] args){
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Arrays.asList(node(0),node(1)),Arrays.asList(0,1));
        GenericMachineSelection first=GenericMachineSelection.fromCapturedNode(plan,0),second=GenericMachineSelection.fromCapturedNode(plan,1);
        MachineInputConfiguration input=MachineInputConfiguration.empty(plan,0).assign(0,"ore");
        StationBindings old=StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0)
                .putMachineConfiguration(first,machine(2),2,Arrays.asList(0,1),input,Collections.singleton(1));
        StationBindings rebound=old.putMachineConfiguration(first,machine(3),3,Arrays.asList(0,2),input,Collections.singleton(2));
        check(old.genericMachines.get(0).inventorySlots==2&&rebound.genericMachines.get(0).inventorySlots==3,"同坐标显式重绑允许槽数变化且原配置不变");
        check(rebound.storageAccessibleSlots(0,org.betterautosteve.task.TaskConfiguration.Role.INPUT,machine(3)).equals(Arrays.asList(0,2))
                &&rebound.machineOutputSlots(0).equals(Collections.singleton(2)),"新权限仅为此次确认槽位，不沿用旧槽1");
        StationBindings shared=old.putMachineConfiguration(second,machine(2),2,Arrays.asList(0,1),MachineInputConfiguration.empty(plan,1).assign(0,"ore"),Collections.singleton(1));
        try{shared.putMachineConfiguration(first,machine(3),3,Arrays.asList(0,2),input,Collections.singleton(2));throw new AssertionError("共用布局冲突须拒绝");}
        catch(IllegalArgumentException expected){checks++;}
        check(shared.genericMachines.get(1).inventorySlots==2&&shared.machineOutputSlots(1).equals(Collections.singleton(1)),"失败候选不改其它节点旧布局");
        System.out.println("StationBindingsMachineRebindTest: "+checks+" checks passed");
    }
    private static ExecutionPlan.Node node(int id){return new ExecutionPlan.Node(id,"machine-"+id,"product-"+id,1,1,Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);}
    private static Endpoint machine(int count){return Endpoint.inventory("world",0,7,4,2,count,0,1);}
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
}
