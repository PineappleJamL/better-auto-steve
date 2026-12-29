package org.betterautosteve.client;

import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRouteRun.Progress;
import org.betterautosteve.task.TaskConfiguration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class SerialRouteTimingTest {
    private static int checks;
    private static void check(boolean condition,String message){
        checks++;
        if(!condition){throw new AssertionError(message);}
    }
    public static void main(String[] args){
        long[] now={10};
        List<String> records=new ArrayList<>();
        SerialRouteTiming timing=new SerialRouteTiming(()->now[0],records::add);
        timing.context("run",3);
        timing.inventory(true);
        timing.reused(false);timing.reused(true);timing.plan(17);
        timing.station(2,3,4,"核对物品库存");
        now[0]+=5;
        timing.walk();
        for(int i=0;i<10000;i++){timing.inventory(true);timing.walk();}
        check(records.isEmpty(),"预检跨刻轮询不得刷日志");
        now[0]+=8;timing.arrived();
        now[0]+=2;timing.inventoryDone();
        timing.finish("MISSING");
        check(records.size()==1&&records.get(0).contains("run=run source=linked ordinal=3 mode=preflight result=MISSING")
                &&records.get(0).contains("inventory=1/1/0/15")&&records.get(0).contains("walk=1/1/0/8")
                &&records.get(0).contains("planNs=17 reusedItems=1 reusedTanks=1")&&records.get(0).contains("核对物品库存@2,3,4"),
                "跨刻预检一次，行走与盘点时间允许嵌套");
        timing.context("next",0);
        timing.inventory(false);now[0]+=3;timing.inventoryDone();
        timing.transfer("TAKE",null,false);
        now[0]+=7;timing.receipt(false);
        timing.transfer(null,"CARRIER_TO_TANK",true);
        now[0]+=2;timing.receipt(true);
        timing.waiting(Progress.waiting());now[0]+=17;timing.waiting(Progress.waiting());timing.waiting(Progress.busy());
        timing.transfer(null,"TANK_TO_CARRIER",true);
        now[0]+=4;timing.receipt(false);
        timing.transfer("FEED",null,true);
        now[0]+=9;timing.finish("BLOCKED");timing.finish("PAUSED");
        String report=records.get(1);
        check(records.size()==2&&report.contains("run=next source=main ordinal=0 mode=execution result=BLOCKED")
                &&report.contains("inventory=1/1/0/3")&&!report.contains("walk=")
                &&report.contains("planNs=0 reusedItems=0 reusedTanks=0")&&!report.contains("核对物品库存@"),"终态仅记一次，预检与执行隔离");
        check(report.contains("take=1/1/0/7")&&report.contains("feed=2/0/1/11")
                &&report.contains("collect=1/1/0/4")&&report.contains("waitOutput=1/1/0/21"),
                "物品流体、撤销动作和中断回执不能误计成功");
        timing.inventory(true);now[0]+=12;timing.finish("ERROR");
        check(records.get(2).contains("result=ERROR")&&records.get(2).contains("inventory=1/0/0/12"),
                "失败预检也有计时");
        timing.inventory(false);timing.waiting(Progress.waiting());now[0]+=6;timing.finish("PAUSED");
        check(records.get(3).contains("waitOutput=1/0/0/6"),"暂停不能记作等到了产物");
        for(Progress next:Arrays.asList(Progress.busy(),Progress.blocked("拒绝"),Progress.shortage(1),Progress.done())){
            timing.inventory(false);timing.waiting(Progress.waiting());now[0]+=5;timing.waiting(next);timing.finish("BLOCKED");
            check(records.get(records.size()-1).contains("waitOutput=1/0/0/5"),"离开等待但未收到实物回执不得计成功");
        }
        timing.inventory(false);timing.waiting(Progress.waiting());now[0]+=2;
        timing.transfer("COLLECT",null,true);timing.receipt(true);
        timing.transfer("COLLECT",null,false);timing.receipt(false);timing.finish("PAUSED");
        check(records.get(records.size()-1).contains("waitOutput=1/0/0/2"),"已撤销收货和从输出槽取料均不能确认等待");
        SerialRouteTiming unavailable=new SerialRouteTiming(()->0L,ignored->{throw new IllegalStateException("日志不可用");});
        unavailable.context("run",1);unavailable.inventory(true);unavailable.finish("ERROR");
        terminal("PAUSED");terminal("COMPLETED");terminal("BLOCKED");
        System.out.println("SerialRouteTimingTest passed "+checks);
    }
    private static void terminal(String result){
        TaskConfiguration.Endpoint slot=TaskConfiguration.Endpoint.inventory("world",0,1,4,0,8,2,1);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Collections.singletonList(
                new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"product",0,slot,null))).withReceiver(slot,Arrays.asList(2,3));
        List<String> results=new ArrayList<>();
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteRun.Ports(){
            public Boolean goalMet(){return "COMPLETED".equals(result);}
            public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){return SerialRouteRun.Progress.blocked("拒绝");}
            public SerialRouteRun.Progress finishRound(){throw new AssertionError();}
            public void reportTerminal(String phase){
                results.add(phase);
                if("COMPLETED".equals(phase)){throw new IllegalStateException("诊断不可用");}
            }
        });
        run.tick();if(!"PAUSED".equals(result)){run.tick();}
        run.pause();run.tick();
        check(results.equals(Collections.singletonList(result)),"终态报告不应重复 "+result+" "+results);
        check(result.equals(run.status().get("phase")),"诊断失败不能改变执行结果");
    }
}
