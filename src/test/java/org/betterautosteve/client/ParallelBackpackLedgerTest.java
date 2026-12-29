package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskSession.Kind;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 分支轮转时已确认的消耗不能锁住下一笔同身份收货，私人返还仍需保护。 */
public final class ParallelBackpackLedgerTest {
    private static final Endpoint BAG=Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player",1,0);
    private static final Endpoint INPUT=Endpoint.inventory("world",0,1,2,3,11,5,1);
    private static final Endpoint MOLD=Endpoint.inventory("world",0,1,2,3,11,6,1);
    private static final Endpoint OUTPUT=Endpoint.inventory("world",0,3,2,1,11,9,1);
    private static final String ITEM="material";
    private static int checks;

    private static List<Stack> bag(int count){
        List<Stack> bag=new ArrayList<>(Collections.nCopies(36,new Stack(null,0,64,64)));
        if(count>0){bag.set(0,new Stack(ITEM,count,64,64));}
        return bag;
    }
    private static void transfer(BackpackLedger ledger,Kind kind,int prior,int count){
        boolean feed=kind==Kind.FEED;
        ledger.confirmed(new TransferIntent(feed?"main":"branch","tree",1,"action"+checks,0,"episode",1,kind,ITEM,count,
                feed?BAG:OUTPUT,feed?INPUT:BAG,feed?prior:count,feed?0:prior,64,64,0,0),bag(prior));
    }
    private static void check(BackpackLedger ledger,long expected,String why){
        if(ledger.movable(ITEM)!=expected){throw new AssertionError(why+"，应为 "+expected+"，实际 "+ledger.movable(ITEM));}
        checks++;
    }
    public static void main(String[] args){
        BackpackLedger ledger=new BackpackLedger();
        transfer(ledger,Kind.FEED,3,3);
        transfer(ledger,Kind.COLLECT,0,2);
        check(ledger,2,"主任务已投完的私人材料不能锁住另一分支实收的同种物品");
        List<Stack> full=bag(2);
        for(int i=1;i<36;i++){full.set(i,new Stack("private"+i,1,64,64));}
        ledger.observe(full);
        if(!BackpackSpace.candidates(full,Collections.singletonMap(ITEM,ledger.movable(ITEM)),
                Collections.emptyMap(),Collections.emptySet()).equals(Collections.singletonList(0))){
            throw new AssertionError("满包只有本轮新收的一叠可以腾位");
        }
        checks++;
        ledger.observe(bag(6));
        transfer(ledger,Kind.FEED,6,3);
        check(ledger,0,"混堆投料优先消耗本轮份额");
        transfer(ledger,Kind.TAKE,3,1);
        check(ledger,1,"剩余私人原件仍受保护");
        ledger.catalyst(bag(4),MOLD,ITEM,3,true);
        transfer(ledger,Kind.COLLECT,1,2);
        check(ledger,2,"私人模具在机器中，不能重复锁住背包实收份额");
        transfer(ledger,Kind.FEED,3,3);
        ledger.catalyst(bag(0),MOLD,ITEM,3,false);
        check(ledger,1,"另一分支已投完同种材料仍须保护归还的两件私人模具");
        ledger.catalyst(bag(3),MOLD,ITEM,1,false);
        check(ledger,1,"预装件和无本轮来源的物品不授予存回权限");
        BackpackLedger craft=new BackpackLedger();
        List<Stack> after=bag(1);
        after.set(1,new Stack("product",1,64,64));
        craft.crafted(bag(3),after,"product",1);
        transfer(craft,Kind.COLLECT,1,2);
        check(craft,2,"工作台已确认消耗的材料不应锁住新收货");
        // 固定单元排空，接收器装满。两种旧身份均已全部离开，新身份仍属于私人容器。
        BackpackLedger exchange=new BackpackLedger();
        List<Stack> original=bag(1),converted=bag(0);
        original.set(1,new Stack("receiver",1,64,64));
        converted.set(1,new Stack("filled",1,64,64));
        converted.set(2,new Stack("shell",1,64,64));
        exchange.confirmed(original,converted);
        if(exchange.movable("filled")!=0||exchange.movable("shell")!=0){
            throw new AssertionError("已换装的私人容器不授予自动存放权限");
        }
        checks++;
        exchange.confirmed(new TransferIntent("branch","tree",1,"collect",0,"episode",1,Kind.COLLECT,ITEM,1,
                OUTPUT,BAG,1,0,64,64,0,0),converted);
        check(exchange,1,"双容器换装不应在旧身份留下重复保护");
        System.out.println("ParallelBackpackLedgerTest: "+checks+" checks passed");
    }
}
