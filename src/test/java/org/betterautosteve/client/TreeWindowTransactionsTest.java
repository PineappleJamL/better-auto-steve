package org.betterautosteve.client;

import java.util.HashMap;
import java.util.Map;

public final class TreeWindowTransactionsTest {
    public static void main(String[] args){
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
    private static void reject(Runnable action){
        try{action.run();throw new AssertionError("未确认操作必须拦截");}
        catch(IllegalStateException expected){/* 保留原窗口。 */}
    }
}
