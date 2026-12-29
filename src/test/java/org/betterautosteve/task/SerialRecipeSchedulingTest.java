package org.betterautosteve.task;

import java.util.Arrays;
import java.util.Map;

/** 调度器必须先完成整树预检，再且只执行当前批次的步骤。 */
public final class SerialRecipeSchedulingTest {
    public static void main(String[] args){
        SerialRoute.Node skipped=new SerialRoute.Node("unused",SerialRoute.Kind.SET_CIRCUIT,null,1,
                TaskConfiguration.Endpoint.block("world",0,1,4,0,"gt-virtual-circuit",1,0,-1),null);
        SerialRoute.Node input=new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"iron",99,
                TaskConfiguration.Endpoint.inventory("world",0,1,4,0,3,0,1),null);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Arrays.asList(skipped,input));
        final class Ports implements SerialRouteRun.Ports {
            int goalChecks,actions;boolean supplied,finished;
            @Override public Boolean goalMet(){goalChecks++;return finished;}
            @Override public SerialRouteRun.Missing preflightMissing(){return supplied?null:
                    SerialRouteRun.Missing.preflightDetails("iron",false,2,2,1,java.util.Collections.emptyList());}
            @Override public SerialRoute.Node plannedNode(SerialRoute.Node node){return node==skipped?null:
                    new SerialRoute.Node(node.id,node.kind,node.identity,2,node.item,node.fluid);}
            @Override public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){
                if(node.id.equals("unused")||remaining!=2){throw new AssertionError("执行未选配方或沿用固定投料量");}
                actions++;return SerialRouteRun.Progress.verified(remaining);
            }
            @Override public SerialRouteRun.Progress finishRound(){finished=true;return SerialRouteRun.Progress.done();}
        }
        Ports ports=new Ports();SerialRouteRun run=new SerialRouteRun(route,ports);
        run.tick();
        if(run.missing()==null||run.missing().nodeIndex!=1||ports.actions!=0){throw new AssertionError("首次投料前应提示未配缺料");}
        ports.supplied=true;run.retryMissing();
        run.tick();
        if(ports.goalChecks!=2||ports.actions!=0){throw new AssertionError("预检缺口有定位步骤也必须先重新分配候选库存");}
        for(int i=0;i<8&&run.running();i++){run.tick();}
        Map<String,Object> result=run.status();
        if(!"COMPLETED".equals(result.get("phase"))||ports.actions!=1||ports.goalChecks<3){throw new AssertionError("补料后重检并只做选定批次");}
        System.out.println("SerialRecipeSchedulingTest: 5 checks");
    }
}
