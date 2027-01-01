package org.betterautosteve.client;

import java.util.HashMap;
import java.util.Map;

public final class TreeWindowTransactionsTest {
    public static void main(String[] args){
        TreeWindowTransactions custom=new TreeWindowTransactions();
        // Forge 窗口可以省略 S2D。关闭后背包已全量同步，不能让旧窗口永远占用连接。
        custom.click(11,(short)1);
        custom.closed(11);
        reject(()->custom.check(0,(short)0));
        custom.sync(0);
        reject(()->custom.check(0,(short)0));
        Object customBag=new Object();
        long customRequest=custom.recover(customBag,(short)0);
        custom.sync(0);custom.reply(customRequest);
        assert custom.recover(customBag,(short)0)==0;
        custom.check(0,(short)0);
        recovery();
        TreeWindowTransactions tx=new TreeWindowTransactions();
        tx.open(9);
        long first=tx.check(9,(short)0);
        reject(()->tx.check(9,(short)1));
        tx.click(9,(short)1);tx.click(9,(short)2);
        tx.ack(8,(short)1,true);tx.ack(9,(short)2,true);
        reject(()->tx.check(9,(short)2));
        tx.ack(9,(short)1,true);
        assert tx.check(9,(short)2)==first;
        tx.click(9,(short)3);tx.ack(9,(short)3,false);
        reject(()->tx.check(9,(short)3));
        tx.sync(9);
        assert tx.check(9,(short)3)==first;
        assert tx.needsClose(9,first);
        tx.closed(9);
        assert !tx.needsClose(9,first);
        tx.open(9);reject(()->tx.needsClose(9,first));
        tx.click(0,(short)1);
        reject(()->tx.check(0,(short)1));
        tx.ack(0,(short)1,true);tx.check(0,(short)1);
        tx.click(9,(short)1);
        tx.closed(9);
        tx.sync(9);
        tx.sync(0);
        reject(()->tx.check(0,(short)1));
        tx.serverClosed(9);
        long closed=tx.check(0,(short)1);
        assert !tx.needsClose(9,closed);
        assert !tx.needsClose(0,closed);
        Object tree=new Object();
        tx.rememberTree(tree,0,closed);
        tx.open(9);
        reject(()->tx.verifyTree(tree,tx.check(9,(short)0)));
        long reopened=tx.check(9,(short)0);
        reject(()->tx.needsClose(0,reopened));
        tx.click(9,(short)1);
        tx.ack(9,(short)1,true);
        reject(()->tx.check(9,(short)1));
        tx.ack(9,(short)1,true);
        tx.check(9,(short)1);
        tx.click(9,(short)2);
        tx.open(10);
        tx.check(10,(short)0);
        reject(()->tx.needsClose(9,reopened));
        TreeWindowTransactions reuse=new TreeWindowTransactions();
        reuse.open(7);reuse.closed(7);
        long old=reuse.check(7,(short)0);
        reuse.rememberTree(new Object(),7,old);
        assert reuse.needsClose(7,reuse.check(7,(short)0));
        Map<String,Object> initial=new HashMap<>();
        initial.put("remote",true);initial.put("defaultContainerReady",true);initial.put("serverObservationSequence",0L);
        assert !TaskControlClient.observedDefaultAfterClose(initial,initial);
        Map<String,Object> next=new HashMap<>(initial);
        assert TaskControlClient.observedDefaultAfterClose(initial,next);
        next.put("defaultContainerReady",false);
        assert !TaskControlClient.observedDefaultAfterClose(initial,next);
        next.put("defaultContainerReady",true);initial.put("remote",false);next.put("remote",false);
        assert !TaskControlClient.observedDefaultAfterClose(initial,next);
        next.put("serverObservationSequence",1L);
        assert TaskControlClient.observedDefaultAfterClose(initial,next);
        System.out.println("TreeWindowTransactionsTest passed");
    }
    private static void recovery(){
        Object bag=new Object();
        TreeWindowTransactions normal=new TreeWindowTransactions();
        normal.click(0,(short)6);
        reject(()->normal.check(0,(short)6));
        long waiting=normal.recover(bag,(short)6);
        normal.ack(0,(short)6,true);
        long opened=normal.check(0,(short)6);
        normal.rememberTree(new Object(),0,opened);
        normal.sync(0);normal.reply(waiting);
        assert normal.recover(bag,(short)6)==0&&!normal.recovering();
        assert normal.unchanged(opened):"正常回执已放行时，迟到的同步不能作废已打开的合成树";
        TreeWindowTransactions tx=new TreeWindowTransactions();
        long old=tx.check(0,(short)0);
        tx.click(0,(short)7);
        tx.respawn();
        assert !tx.unchanged(old);
        tx.sync(0);
        reject(()->tx.check(0,(short)0));
        long first=tx.beginSync(bag,(short)0);
        for(int tick=0;tick<101;tick++){
            if(tx.due()){assert tx.recover(bag,(short)0)==first:"网络延迟不能使同一请求失效";}
        }
        tx.reply(first);
        assert !tx.finishSync(bag,(short)0):"回执必须晚于本次整包同步";
        tx.sync(0);
        tx.reply(first+1);
        assert !tx.finishSync(bag,(short)0):"不接纳其它请求";
        tx.reply(first);
        assert !tx.finishSync(new Object(),(short)0):"不能借给另一个背包";
        reject(()->tx.check(0,(short)0));
        long second=tx.beginSync(bag,(short)0);
        tx.sync(0);tx.reply(second);
        tx.click(0,(short)1);
        assert !tx.finishSync(bag,(short)1):"新点击使同步证明失效";
        tx.ack(0,(short)7,true);
        reject(()->tx.check(0,(short)1));
        tx.ack(0,(short)1,true);
        tx.check(0,(short)1);
        tx.click(0,(short)2);
        long stale=tx.beginSync(bag,(short)2);
        tx.sync(0);tx.reply(stale);
        assert !tx.finishSync(bag,(short)3):"网络线程尚未看到的新流水也须拦截";
        reject(()->tx.check(0,(short)3));
        long next=tx.beginSync(bag,(short)3);
        tx.sync(0);tx.reply(next);
        assert tx.finishSync(bag,(short)3);
        assert !tx.finishSync(bag,(short)3);
        tx.check(0,(short)3);
        tx.click(0,(short)4);
        tx.sync(0);tx.reply(next);
        reject(()->tx.check(0,(short)4));
        long replaced=tx.beginSync(bag,(short)4);
        tx.open(8);tx.sync(0);tx.reply(replaced);
        assert !tx.finishSync(bag,(short)4);
        reject(()->tx.check(8,(short)0));
        tx.closed(8);tx.sync(0);
        long dimension=tx.beginSync(bag,(short)4);
        tx.respawn();tx.sync(0);tx.reply(dimension);
        assert !tx.finishSync(bag,(short)4);
        tx.click(0,(short)4);
        tx.ack(0,(short)4,true);
        reject(()->tx.check(0,(short)4));
        long reused=tx.beginSync(bag,(short)4);
        tx.sync(0);tx.reply(reused);
        assert tx.finishSync(bag,(short)4);
        tx.check(0,(short)4);
    }
    private static void reject(Runnable action){
        try{action.run();throw new AssertionError("未确认操作必须拦截");}
        catch(IllegalStateException expected){/* 保留原窗口。 */}
    }
}
