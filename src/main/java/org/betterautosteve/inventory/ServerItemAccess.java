package org.betterautosteve.inventory;

import org.betterautosteve.inventory.GenericInventoryPort.Frame;
import org.betterautosteve.inventory.GenericInventoryPort.Value;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime.Slot;

/** 与单人一致，只有机器输入、输出允许在同一物理槽内选面。调用方先区分仓储和机器。 */
final class ServerItemAccess {
    private ServerItemAccess(){}

    private static Endpoint candidate(Endpoint at,int index){
        if(index==0){return at;}
        int side=index-1;
        if(side>=at.side){side++;}
        return at.inventorySlot(at.inventorySlots,at.slot,side);
    }

    private static int attempts(Endpoint at){
        return at.side>=0&&at.doubleChestAxis==0&&!at.hasDrawerSource()?6:1;
    }

    static Endpoint visible(GenericInventoryPort port,Endpoint point)throws ReflectiveOperationException {
        for(int i=0;i<attempts(point);i++){
            Endpoint next=candidate(point,i);
            try{port.new RemoteOutputRead(next,true);return next;}
            catch(GenericInventoryPort.InaccessibleStockSideException hidden){/* 同一物理槽的下一面。 */}
        }
        throw new ServerItemTransfer.Blocked("已绑定物品槽在各面均不可见");
    }

    /** 只查授权输出槽。候选不可见或明确拒绝才换面，原生回调异常、物品变化均须等待重查。 */
    static Endpoint output(GenericInventoryPort port,Endpoint point)throws ReflectiveOperationException {
        Slot first=null;
        for(int i=0;i<attempts(point);i++){
            Endpoint next=candidate(point,i);
            GenericInventoryPort.RemoteOutputRead check;
            try{check=port.new RemoteOutputRead(next,true);}
            catch(GenericInventoryPort.InaccessibleStockSideException hidden){continue;}
            if(first==null){first=port.new RemoteOutputRead(next,false).finish(null);}
            if(first.count==0||check.finish(first)!=null){return next;}
        }
        throw new ServerItemTransfer.Blocked("已绑定输出槽没有允许取出的访问面");
    }

    /** 这里只读预核。实际拆栈仍由单人物品适配器对最终面和精确数量完整复验。 */
    static Endpoint transfer(GenericInventoryPort port,Frame machine,Frame bag,int bagSlot,int count,
            boolean input,String feedItem)throws ReflectiveOperationException {
        Endpoint point=machine.endpoint;
        if(attempts(point)==1){return point;}
        Endpoint hand=bag.endpoint;
        if(hand.slot!=bagSlot){
            hand=Endpoint.player(hand.worldKey,hand.dimension,hand.playerUuid,hand.adapter,hand.adapterVersion,bagSlot);
            Frame current=port.frame(hand);
            if(!port.sameFrame(bag,current,-1,null)){throw new ReflectiveOperationException("自动选面前背包已改变");}
            bag=current;
        }
        for(int i=0;i<6;i++){
            Endpoint next=candidate(point,i);
            Frame at=i==0?machine:port.frame(next);
            if(at.inventory!=machine.inventory||at.virtualOwner!=machine.virtualOwner||at.limit!=machine.limit
                    ||!at.values.equals(machine.values)){throw new ReflectiveOperationException("物品选面时机器或库存已变化");}
            boolean visible=false;
            for(int slot:at.accessible){if(slot==next.slot){visible=true;break;}}
            if(!visible){continue;}
            Frame from=input?bag:at,to=input?at:bag;
            int source=from.endpoint.slot;
            Value held=from.values.get(source);
            Object sample=port.copy(from.raw[source],count,held),guard=port.freeze(sample);
            Object addition=sample;
            if(input&&at.values.get(next.slot).count>0&&feedItem!=null&&!feedItem.equals(held.item)){
                addition=GenericInventoryPort.unifyFeedCopy(at.inventory,port.copy(from.raw[source],count,held),sample.getClass());
                Value added=port.describe(addition,at.limit);
                if(added.count!=count||!feedItem.equals(added.item)){
                    throw new ReflectiveOperationException("选面时 GT 归一化身份已改变");
                }
            }
            Object additionGuard=port.freeze(addition);
            boolean allowed=port.permitted(from,to,sample,addition);
            if(!port.stable(guard)||!port.stable(additionGuard)||!port.matches(from,-1,null)
                    ||!port.matches(to,-1,null)||!port.matches(from,-1,null)||!port.stableFrames(from,-1,to,-1)){
                throw new ReflectiveOperationException("自动选面时许可回调改变库存或副本");
            }
            if(allowed){return next;}
        }
        throw new ServerItemTransfer.Blocked("已绑定物品槽没有允许本次搬运的访问面");
    }
}
