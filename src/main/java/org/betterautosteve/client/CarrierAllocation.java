package org.betterautosteve.client;

import java.util.Map;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.task.SerialRecipePlan;

/** 物品形式的整件保留优先。同一份内含液量不能再供另一个节点使用。 */
final class CarrierAllocation {
    private CarrierAllocation(){}
    static SerialRecipePlan.Result calculate(Map<String,Contents> contents,Map<String,Long> drainable,
            Map<String,Long> fluids,ChainStock.View view,ToLongFunction<String> count,
            Supplier<SerialRecipePlan.Result> calculate){
        SerialRecipePlan.Result result=calculate.get();
        if(contents.isEmpty()){return result;}
        // 完整件一经占用就扣除其内部流体。新增的上游需求可能再占用其它整件。
        for(int pass=0;pass<8;pass++){
            boolean changed=false;
            for(Map.Entry<String,Contents> entry:contents.entrySet()){
                String item=entry.getKey();
                long held=result.committedItems.getOrDefault(item,0L);
                if(view!=null){held-=view.reused(result,item,false);}
                if(held==0){continue;}
                Contents liquid=entry.getValue();
                long total=count.applyAsLong(item);
                long available=drainable.getOrDefault(item,total);
                long allowed=Math.max(0L,total-held);
                if(allowed>=available){continue;}
                long debit=Math.multiplyExact(available-allowed,liquid.amountMb);
                fluids.compute(liquid.identity,(key,value)->Math.max(0,(value==null?0:value)-debit));
                drainable.put(item,allowed);changed=true;
            }
            if(!changed){return result;}
            result=calculate.get();
        }
        throw new IllegalArgumentException("容器整件和内部流体的共享用量无法在本次预算内确定");
    }
}
