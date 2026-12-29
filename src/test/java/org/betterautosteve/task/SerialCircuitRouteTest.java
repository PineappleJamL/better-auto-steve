package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;

/** 电路节点保存不写机器，并与物流节点按同一玩家顺序确认。 */
public final class SerialCircuitRouteTest {
    private static int checks;
    private SerialCircuitRouteTest() { }
    public static void main(String[] args)throws Exception {
        SerialRoute.Kind circuit=SerialRoute.Kind.valueOf("SET_CIRCUIT");
        TaskConfiguration.Endpoint block=TaskConfiguration.Endpoint.block("world",0,1,4,0,"gt-virtual-circuit",1,0,-1);
        SerialRoute.Node unset=new SerialRoute.Node("unset",circuit,null,-1,null,null);
        SerialRoute missing=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Collections.singletonList(unset));
        check(missing.configurationProblem().contains("编号")&&missing.configurationProblem().contains("功能方块"),"未配置电路明确提示编号及功能方块，不要求物品");
        SerialRoute.Node set=new SerialRoute.Node("set",circuit,null,2,block,null);
        SerialRoute.Node clear=new SerialRoute.Node("clear",circuit,null,0,block,null);
        SerialRoute route=missing.withNodes(Arrays.asList(set,clear));
        check(route.configurationProblem().isEmpty()&&set.ready()&&clear.ready(),"虚拟电路无物品身份且合法0编号可保存");
        ExecutionPlan plan=ExecutionPlan.compile("tree",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","product",1,1,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true)),Collections.singletonList(0));
        java.nio.file.Path folder=Files.createTempDirectory(Paths.get("build"),"serial-circuit-");
        java.nio.file.Path saved=SerialRouteStore.write(folder,plan,route);
        check(TaskConfiguration.number(TaskSessionStore.readValidated(saved,value->{}),"schema")==2,"含电路的路线单独版本，旧用途文件不迁移");
        SerialRoute restored=SerialRouteStore.read(folder,plan,route.worldKey,route.playerUuid,route.dimension);
        check(restored.nodes.get(0).kind==circuit&&restored.nodes.get(0).amount==2&&restored.nodes.get(1).amount==0,"电路节点顺序与编号往返，0号不改成1件门槛");
        final int[] step={0};
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteRun.Ports(){
            public Boolean goalMet(){return false;}
            public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){
                check(remaining==0,"电路设置不消耗或预算物品");step[0]++;return step[0]==1?SerialRouteRun.Progress.busy():SerialRouteRun.Progress.done();
            }
            public SerialRouteRun.Progress finishRound(){return SerialRouteRun.Progress.done();}
        });
        run.tick();run.tick();
        check("set".equals(run.status().get("nodeId"))&&run.status().get("reason").toString().contains("电路"),"未确认设置时停当前节点并显示动作");
        run.tick();check("clear".equals(run.status().get("nodeId"))&&Long.valueOf(0).equals(run.status().get("nodeAmount")),"确认后推进同机下一电路，0不作输出量");
        for(SerialRouteRun.Progress bad:Arrays.asList(SerialRouteRun.Progress.verified(1),SerialRouteRun.Progress.waiting())){
            final int[] calls={0};
            SerialRouteRun refused=new SerialRouteRun(route,new SerialRouteRun.Ports(){
                public Boolean goalMet(){return false;}
                public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){calls[0]++;return bad;}
                public SerialRouteRun.Progress finishRound(){throw new AssertionError("未确认电路不得完成整轮");}
            });
            for(int tick=0;tick<5;tick++){refused.tick();}
            check("BLOCKED".equals(refused.status().get("phase"))&&calls[0]==1,"物流数量或等待不能冒充电路完成，也不执行下一节点");
        }
        SerialRouteRun invalidRun=new SerialRouteRun(missing,new SerialRouteRun.Ports(){
            public Boolean goalMet(){throw new AssertionError("缺项时不得检查库存");}
            public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){throw new AssertionError("缺项时不得设置机器");}
            public SerialRouteRun.Progress finishRound(){throw new AssertionError("缺项不得完成");}
        });
        invalidRun.tick();check("BLOCKED".equals(invalidRun.status().get("phase")),"完整配置预检在任何实物访问前拒绝未填节点");
        SerialRouteStore.write(folder,plan,missing);
        check(SerialRouteStore.read(folder,plan,missing.worldKey,missing.playerUuid,0).nodes.get(0).amount==-1,"未完成的新电路卡片可保留空白，不默填0");
        try{new SerialRoute.Node("invalid",circuit,null,25,block,null);throw new AssertionError("超过原生编号范围必须拒绝");}
        catch(IllegalArgumentException expected){checks++;}
        System.out.println("SerialCircuitRouteTest: "+checks+" checks passed");
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
