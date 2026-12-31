package org.betterautosteve.client;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.betterautosteve.network.RemoteProtocol.CarrierNeed;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 借用只改变库存位置。所有换装、借用和复查回执均不得推进原投料或收货动作。 */
final class RemoteCarrierRecovery {
    private CarrierNeed need;
    private List<Stack> before;
    private final Set<String> rejected=new HashSet<>();
    private final ArrayDeque<RemoteOp> refresh=new ArrayDeque<>();
    private RemoteOp reading;
    private long retry;
    private boolean idling;
    private String reason;

    boolean waiting(){return need!=null;}
    String status(){return reason;}
    boolean auditing(RemoteOp op){return op!=null&&op==reading&&op.kind==RemoteOp.Kind.READ;}
    void skip(RemoteOp op){
        if(auditing(op)){reading=null;return;}
        if(op.borrow!=null){rejected.add(key(op.item,op.identity));}
    }
    private static String key(Endpoint at,String id){return at.stockSlotId()+"|"+id;}
    RemoteOp next(RemoteScheduleStock stock,long tick,Map<String,Long> heldItems,Map<String,Long> heldFluids){
        if(need==null){throw new IllegalStateException("缺少借用载体的服务端核验");}
        if(idling&&tick<retry){return null;}
        idling=false;
        Map<String,Long> total=stock.items();
        Endpoint nearest=null;
        for(Endpoint at:stock.pickupStores()){
            if(!stock.pickupStore(at)){continue;}
            Stack stack=stock.at(at);
            if(stack==null||stack.count==0||!stock.emptyCarriers.contains(stack.item)
                    ||rejected.contains(key(at,stack.item))
                    ||total.getOrDefault(stack.item,0L)<=heldItems.getOrDefault(stack.item,0L)){continue;}
            if(nearest==null||stock.distance(at)<stock.distance(nearest)){nearest=at;}
        }
        if(nearest!=null){
            RemoteOp take=RemoteOp.take(nearest,stock.at(nearest).item,1,false);
            take.borrow=need;
            reason="正在从共享仓取用空流体容器";
            return take;
        }
        reason="等待可用的流体容器 · "+need.identity+" "+need.maximum+" mB";
        if(!refresh.isEmpty()){return reading=refresh.removeFirst();}
        if(tick<retry){idling=true;return null;}
        // 只复核授权的普通仓储槽；先看玩家是否已在背包补入容器。
        retry=tick+60;
        Map<String,Map<Integer,Endpoint>> groups=new LinkedHashMap<>();
        for(Endpoint at:stock.pickupStores()){
            if(stock.pickupStore(at)){groups.computeIfAbsent(RemoteScheduleStock.view(at),k->new LinkedHashMap<>()).put(at.slot,at);}
        }
        for(Map<Integer,Endpoint> group:groups.values()){refresh.addLast(new RemoteOp(group));}
        return reading=new RemoteOp(RemoteOp.Kind.BAG,null,null,null,0,null);
    }
    boolean accept(RemoteOp op,RemoteOp.Result result,long tick){
        if(result.exchangeBefore!=null){finish();return true;}
        if(result.need!=null){
            need=result.need;before=result.bag;
            reason="正在核对可用流体容器";retry=tick+20;
            return true;
        }
        if(op.borrow!=null){
            if(need==null||!need.same(op.borrow)||op.kind!=RemoteOp.Kind.TAKE||result.bag.size()!=36){
                throw new IllegalStateException("借用回执与本轮载体需求不符");
            }
            if(result.borrowRejected||result.moved==0){skip(op);}
            else if(result.moved==1){finish();}
            else{throw new IllegalStateException("借用空容器数量异常");}
            return true;
        }
        if(op==reading&&reading!=null){
            reading=null;
            if(op.kind==RemoteOp.Kind.BAG&&!BackpackSpace.sameBag(before,result.bag)){finish();}
            return true;
        }
        return false;
    }
    private void finish(){idling=false;need=null;before=null;refresh.clear();rejected.clear();reading=null;}
}
