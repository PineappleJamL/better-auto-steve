package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Location;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 同轮各端口共用。只管理自动存回的上限，不授予投料、写槽或使用预留物品的许可。 */
final class BackpackLedger {
    private final Map<String,Long> personal=new HashMap<>();
    private Map<String,Long> current=new HashMap<>();
    private final Map<String,Map<String,Long>> installedMovable=new HashMap<>();

    long movable(String identity){
        return Math.max(0L,current.getOrDefault(identity,0L)-personal.getOrDefault(identity,0L));
    }

    /** 混堆先扣本轮份额。仅从背包保护量扣除实际离开的私人件数，返回本轮份额。 */
    private long debit(String item,long quantity){
        long own=Math.min(quantity,movable(item));
        long removed=quantity-own;
        if(removed>0){personal.computeIfPresent(item,(key,held)->held==removed?null:held-removed);}
        return own;
    }

    /** 只读变化永远不能增加可搬数量。外部取走同种物品时优先扣除任务份额。 */
    void observe(List<Stack> actual){
        observe(totals(actual));
    }
    private void observe(Map<String,Long> counts){
        // 外部增量不带本轮来源证明。
        for(Map.Entry<String,Long> entry:counts.entrySet()){
            String id=entry.getKey();
            long added=entry.getValue()-current.getOrDefault(id,0L);
            if(added>0){personal.merge(id,added,Math::addExact);}
        }
        for(Map.Entry<String,Long> entry:current.entrySet()){
            String id=entry.getKey();
            long removed=entry.getValue()-counts.getOrDefault(id,0L);
            if(removed>0){debit(id,removed);}
        }
        current=counts;
    }

    /** 只接收已核实且持久确认的转移。意图本身不含其余背包槽，须同时提供本笔完整基线。 */
    void confirmed(TransferIntent transfer,List<Stack> before){
        boolean into=transfer.target.location==Location.PLAYER;
        if(into==(transfer.source.location==Location.PLAYER)){throw new IllegalArgumentException("腾位记账须有一个背包端点");}
        int slot=into?transfer.target.slot:transfer.source.slot;
        long prior=into?transfer.targetBefore:transfer.sourceBefore;
        if(slot>=before.size()||before.get(slot).count!=prior||prior>0&&!transfer.item.equals(before.get(slot).item)){
            throw new IllegalArgumentException("腾位记账与转移前背包不符");
        }
        observe(before);
        // 输入槽中的旧料没有本轮来源证据。允许按原授权取回，不因此自动转存到其它仓储。
        if(into&&transfer.kind==TaskSession.Kind.INPUT_CLEANUP){
            personal.merge(transfer.item,transfer.count,Math::addExact);
        }
        if(!into&&transfer.kind==TaskSession.Kind.FEED){debit(transfer.item,transfer.count);}
        current.merge(transfer.item,into?transfer.count:-transfer.count,Math::addExact);
    }

    /** 原生窗口已完成双端核验、结果落盘和关闭。仅按本笔实收实付入账，期间其它背包变化按外部处理。 */
    void catalyst(List<Stack> before,Endpoint machine,String item,int quantity,boolean install){
        observe(before);
        String slot=machine.physicalSlotId();
        if(quantity<=0||install&&current.getOrDefault(item,0L)<quantity){
            throw new IllegalArgumentException("催化剂搬运与背包基线不符");
        }
        if(install){
            long own=debit(item,quantity);
            if(own>0){installedMovable.computeIfAbsent(slot,key->new HashMap<>()).merge(item,own,Math::addExact);}
        }else{
            Map<String,Long> active=installedMovable.get(slot);
            long known=active==null?0:active.getOrDefault(item,0L);
            // 仅恢复同一物理槽中本轮实际装入的可动份额。私人件、预装件和清槽取得的陌生物品均受保护。
            if(quantity>known){personal.merge(item,quantity-known,Math::addExact);}
            if(active!=null){
                if(known>quantity){active.put(item,known-quantity);}else{active.remove(item);}
                if(active.isEmpty()){installedMovable.remove(slot);}
            }
        }
        current.merge(item,install?-(long)quantity:(long)quantity,Math::addExact);
    }

    void confirmed(List<Stack> before,List<Stack> after){
        changed(before,after,null,0);
    }

    void crafted(List<Stack> before,List<Stack> after,String product,long count){
        if(product==null||count<=0){throw new IllegalArgumentException("缺少已核实的工作台产物");}
        changed(before,after,product,count);
    }

    // 服务端每次只变形一件。合堆可能改变槽号，按实收总数倒推本笔之前的份额，其它增量仍属玩家。
    void carrier(List<Stack> after,String from,String to){
        Map<String,Long> result=totals(after);
        Map<String,Long> before=new HashMap<>(result);
        if(to!=null){
            long count=before.getOrDefault(to,0L);
            if(count<=0){throw new IllegalStateException("未确认载体返还物");}
            if(count==1){before.remove(to);}else{before.put(to,count-1);}
        }
        before.merge(from,1L,Math::addExact);
        observe(before);
        // 实收回执已证明一件被消耗。一次性载体即使没有返还，也要扣掉原有私人份额。
        if(debit(from,1)==0&&to!=null){personal.merge(to,1L,Math::addExact);}
        current=result;
    }

    private void changed(List<Stack> before,List<Stack> after,String product,long count){
        Map<String,Long> result=totals(after);
        observe(before);
        long spent=0,gained=0;
        boolean privateInput=false;
        for(Map.Entry<String,Long> entry:current.entrySet()){
            String id=entry.getKey();
            long decrease=entry.getValue()-result.getOrDefault(id,0L);
            if(decrease<=0){continue;}
            spent+=decrease;
            privateInput|=decrease>movable(id);
        }
        if(privateInput){
            for(Map.Entry<String,Long> entry:result.entrySet()){
                String id=entry.getKey();
                long increase=entry.getValue()-current.getOrDefault(id,0L);
                if(increase<=0){continue;}
                gained+=increase;
                // 工作台产物有单独回执。私人工具、容器等返还物不能因此获得存放许可。
                long declared=id.equals(product)?Math.min(count,increase):0;
                if(increase>declared){personal.merge(id,increase-declared,Math::addExact);}
            }
            // 工作台有独立产物回执。单件装排液、双容器换装按等量迁移，无法核实返还时保留旧保护。
            if(product!=null||spent==gained){
                current.forEach((id,prior)->{
                    long decrease=prior-result.getOrDefault(id,0L);
                    if(decrease>0){debit(id,decrease);}
                });
            }
        }
        current=result;
    }

    private static Map<String,Long> totals(List<Stack> bag){
        if(bag.size()!=36){throw new IllegalArgumentException("腾位须核对完整背包");}
        Map<String,Long> result=new HashMap<>();
        for(Stack stack:bag){
            if(stack.count>0){result.merge(stack.item,(long)stack.count,Math::addExact);}
        }
        return result;
    }
}
