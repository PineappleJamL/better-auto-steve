package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.betterautosteve.client.RemoteOp.Kind;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 每轮只使用已确认的主背包回执。腾位不推进原动作，存回后必须重新选择原料和收货槽。 */
final class RemoteBackpack {
    private final RemoteScheduleStock stock;
    private final List<Endpoint> stores;
    private final BackpackLedger ledger=new BackpackLedger();
    private RemoteOp incoming,emptyOutput;
    private boolean checkedOutput,checkedBag,searching;
    private int nextStore;
    private long retry;
    private String reason;
    RemoteBackpack(RemoteScheduleStock stock,List<Endpoint> stores){
        this.stock=stock;this.stores=stores;
    }
    String status(){return reason;}
    boolean waiting(){return incoming!=null;}

    private void reset(){
        incoming=null;checkedOutput=checkedBag=false;nextStore=0;retry=0;
    }

    // 收货操作可以拆栈。只为本次最小可搬单位安排空间，不为尚未出现的整批产物预占格子。
    private boolean room(RemoteOp op){
        // 原生归还一次只选一个目标格，分散在多格的空余量不能相加。
        if(op.kind==Kind.RETURN){
            Stack source=stock.at(op.item);
            for(Stack held:stock.bag){
                if(source!=null&&op.identity.equals(source.item)){
                    if(RemoteActions.room(source,held)>=op.amount){return true;}
                }else if(held.count==0?held.slotLimit>=op.amount:op.identity.equals(held.item)
                        &&Math.min(held.stackLimit,held.slotLimit)-held.count>=op.amount){return true;}
            }
            return false;
        }
        return BackpackSpace.missing(stock.bag,Collections.singletonMap(op.identity,1L),Collections.emptyMap())==0;
    }
    RemoteOp prepare(RemoteOp op,long tick,Map<String,Long> held){
        if(op==null||op.kind!=Kind.TAKE&&op.kind!=Kind.COLLECT&&op.kind!=Kind.ITEM_CLEAR&&op.kind!=Kind.RETURN||stock.bag.size()!=36||room(op)){
            reset();return op;
        }
        if(incoming==null||incoming.kind!=op.kind||!incoming.identity.equals(op.identity)||!incoming.item.sameInventorySlot(op.item)){
            reset();incoming=op;
        }
        if(tick<retry){return null;}
        if(op.kind==Kind.COLLECT&&!checkedOutput){
            reason="正在核对产物是否需要背包位置";
            return new RemoteOp(Collections.singletonMap(op.item.slot,op.item),Collections.emptySet(),true);
        }
        if(!checkedBag){
            reason="背包空间不足，正在复核可用位置";
            return new RemoteOp(Kind.BAG,null,null,null,0,null);
        }
        RemoteOp store=storage(held);
        if(store!=null){reason="背包空间不足，正在将任务物品存入共享仓储";return store;}
        if(searching){reason="背包空间不足，正在核对共享仓位";return null;}
        reason="背包空间不足，没有可安全存放的任务物品或可取回的仓位，等待腾位";
        retry+=40;checkedBag=false;nextStore=0;
        return null;
    }

    private RemoteOp storage(Map<String,Long> held){
        Map<String,Long> movable=new LinkedHashMap<>(),total=stock.carried();
        total.forEach((id,amount)->{
            if(!stock.contents.containsKey(id)&&!incoming.identity.equals(id)){
                movable.put(id,Math.min(ledger.movable(id),Math.max(0,amount-held.getOrDefault(id,0L))));
            }
        });
        List<Integer> candidates=BackpackSpace.candidates(stock.bag,movable,held,Collections.emptySet());
        searching=false;
        if(candidates.isEmpty()){return null;}
        // 只在已配置和已观测的仓位内分片筛选。提交时服务端重新核实存取权限和空间。
        int budget=64;
        while(nextStore<stores.size()){
            if(budget--==0){searching=true;return null;}
            Endpoint store=stores.get(nextStore++);
            Stack target=stock.at(store);
            if(target==null||store.sameInventorySlot(incoming.item)){continue;}
            for(int slot:candidates){
                Stack source=stock.bag.get(slot);
                if(target.count>0&&!source.item.equals(target.item)){continue;}
                int capacity=Math.min(source.stackLimit,target.slotLimit);
                if(target.count>0){capacity=Math.min(capacity,target.stackLimit);}
                if(capacity-target.count<source.count){continue;}
                return RemoteOp.stow(store,source.item,slot,source.count,total.get(source.item));
            }
        }
        return null;
    }

    // 只从实收数倒推本笔取料前的同种总量，期间其它变化均按私人份额记账。
    private void observe(RemoteOp op,RemoteOp.Result result){
        if(result.bag.size()!=36){return;}
        if((op.kind==Kind.TAKE||op.kind==Kind.COLLECT)&&result.moved>0){
            long remaining=result.moved;
            List<Stack> before=new ArrayList<>(result.bag);
            for(int i=0;i<before.size()&&remaining>0;i++){
                Stack stack=before.get(i);
                if(!op.identity.equals(stack.item)){continue;}
                int moved=(int)Math.min(remaining,stack.count);
                before.set(i,new Stack(stack.count==moved?null:stack.item,stack.count-moved,stack.stackLimit,stack.slotLimit));
                remaining-=moved;
            }
            if(remaining>0){throw new IllegalStateException("本轮物品实收数与背包不符");}
            ledger.confirmed(before,result.bag);
        }else{ledger.observe(result.bag);}
    }

    // 原槽为空时按实物零收货推进候选，避免对同一空槽再派发一次写操作。
    RemoteOp toBatch(RemoteOp pending){
        if(emptyOutput==null){return pending;}
        RemoteOp saved=emptyOutput;emptyOutput=null;
        return saved;
    }

    boolean accept(RemoteOp op,RemoteOp.Result result,long tick){
        observe(op,result);
        if(incoming==null){return false;}
        if(op.kind==Kind.BAG){
            checkedBag=true;retry=tick;
            if(room(incoming)){reset();}
            return true;
        }
        if(op.kind==Kind.READ){
            Stack observed=result.slots.get(incoming.item.slot);
            if(observed==null){throw new IllegalStateException("未核实收货槽");}
            checkedOutput=true;
            if(!incoming.identity.equals(observed.item)){emptyOutput=incoming;reset();return false;}
            return true;
        }
        if(op.kind==Kind.STOW){
            if(result.moved>0){
                Stack stored=result.slots.get(op.item.slot);
                if(result.moved!=op.amount||stored==null||!op.identity.equals(stored.item)||stored.count<result.moved
                        ||result.bag.size()!=36||result.bag.get(op.bagSlot).count!=0
                        ||stock.carried().getOrDefault(op.identity,0L)!=op.bagTotal-result.moved){
                    throw new IllegalStateException("本轮存放回执不完整，禁止重发");
                }
                reset();
            }else if(result.bag.size()!=36||!result.slots.isEmpty()){
                throw new IllegalStateException("未确认暂存被拒绝");
            }
            return true;
        }
        throw new IllegalStateException("腾位等待期间收到无关回执");
    }
}
