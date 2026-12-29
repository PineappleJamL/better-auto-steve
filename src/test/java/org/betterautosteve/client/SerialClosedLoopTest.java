package org.betterautosteve.client;

import java.util.Arrays;
import java.util.Collections;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

public final class SerialClosedLoopTest {
    public static void main(String[] args)throws Exception {
        verify(true);
        verify(false);
        separateTanks();
    }

    private static void separateTanks()throws Exception {
        org.betterautosteve.inventory.GenericFluidPort.Address port=new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,1,2,3,1);
        java.lang.reflect.Constructor<org.betterautosteve.inventory.GenericFluidPort.Tank> ctor=
                org.betterautosteve.inventory.GenericFluidPort.Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);
        ctor.setAccessible(true);
        SerialRoundProgress progress=new SerialRoundProgress();
        for(int i=0;i<2;i++){
            int a=3000-i*1000,b=i*1000;
            progress.fluid(port,Arrays.asList(ctor.newInstance("water","null",a,4000),ctor.newInstance("water","null",b,4000)),
                    Arrays.asList(ctor.newInstance("water","null",a-1000,4000),ctor.newInstance("water","null",b+1000,4000)));
            if(progress.repeated(true)){throw new AssertionError("同端点不同液格调拨不构成无进展");}
        }
    }

    private static void verify(boolean sameSlot)throws Exception {
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        Endpoint source=Endpoint.inventory("world",0,8,64,8,27,0,1);
        Endpoint target=Endpoint.inventory("world",0,8,64,8,27,sameSlot?0:1,1);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Arrays.asList(
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"X",1,source,null),
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"X",1,target,null)));
        ExecutionPlan.Node goal=new ExecutionPlan.Node(0,"recipe","X",1,1,Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,
                ExecutionPlan.compile("tree",Collections.singletonList(goal),Collections.singletonList(0)),"episode",null);
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int i=0;i<120&&run.running();i++){
            // 独立输出槽模拟外部补货；每轮都在另一格累积材料，不能因背包相同而停。
            if(sameSlot?i==0:!access.values.containsKey(source.physicalSlotId())||access.values.get(source.physicalSlotId()).count==0){
                access.values.put(source.physicalSlotId(),new Stack("X",1,64,64));
            }
            access.sequence++;
            run.tick();
        }
        if(sameSlot){
            if(!"BLOCKED".equals(run.status().get("phase"))||!run.status().get("reason").toString().contains("同时绑定输入和收货")
                    ||access.actions.size()!=1||access.values.get(source.physicalSlotId()).count!=0){
                throw new AssertionError("重叠输入与收货须在新投料前停止："+run.status()+" "+access.actions.size());
            }
        }else if(!"BLOCKED".equals(run.status().get("phase"))||!run.status().get("reason").toString().contains("上一组没有确认同机收货")
                ||access.values.get(target.physicalSlotId()).count!=1){
            throw new AssertionError("没有收货边界的在途输入不能在下轮被当旧料清走："+run.status());
        }
    }
}
