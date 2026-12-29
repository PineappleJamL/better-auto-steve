package org.betterautosteve.client;

import org.betterautosteve.task.TaskRuntime.FluidCarrierSelection;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 只在本批背包副本中试装同一入口的净缺量。仓储访问权限和实际装液仍由到站检查决定。 */
final class SourceCarrierCapacity {
    private SourceCarrierCapacity(){}
    static final long SPACE=-2;

    /**
     * 仅完整组合成功才占用模拟槽位。不足时返回容量上界，固定整件无法组合时返回零，
     * 尾量或装液结果尚未核实时返回 -1。已验证数量组合仅因结果槽不足失败时返回 SPACE。
     * 取液探测中的 amountMb 已扣除原有的同种余液。
     */
    static long reserve(List<Stack> projected,List<FluidCarrierSelection> candidates,Map<String,Long> held,long need){
        return reserve(projected,candidates,held,need,null);
    }
    static long reserve(List<Stack> projected,List<FluidCarrierSelection> candidates,Map<String,Long> held,long need,
            Map<String,Long> keep){
        if(need==0){return 0;}
        if(need<0||projected.size()!=36||candidates.size()!=36){throw new IllegalArgumentException("储罐取液试排参数无效");}
        Map<String,Long> available=new LinkedHashMap<>();
        List<Integer> slots=new ArrayList<>();
        for(int i=0;i<projected.size();i++){
            Stack stack=projected.get(i);
            if(stack.count==0){continue;}
            available.merge(stack.item,(long)stack.count,Math::addExact);
            FluidCarrierSelection option=candidates.get(i);
            if(option!=null&&option.empty.item.equals(stack.item)&&option.empty.stackLimit==stack.stackLimit){slots.add(i);}
        }
        held.forEach((item,count)->available.computeIfPresent(item,(key,total)->Math.max(0L,total-count)));
        // 同种物品的保留件只扣一次。先用小栈，允许最后一件在源槽原位装液。
        slots.sort(Comparator.comparingInt(i->projected.get(i).count));
        List<SerialFluidCombination.Carrier> carriers=new ArrayList<>();
        long capacity=0;
        boolean unknown=false,dynamic=false;
        for(int slot:slots){
            Stack stack=projected.get(slot);
            long left=available.get(stack.item);
            int count=(int)Math.min(left,stack.count);
            if(count==0){continue;}
            available.put(stack.item,left-count);
            FluidCarrierSelection option=candidates.get(slot);
            capacity+=count*(long)option.amountMb;
            if(option.filledAfter==null){unknown=true;continue;}
            dynamic|=option.partial;
            // 仅使用已试装成功的单件量，动态能力不能替代某个尾量的真实试装。
            carriers.add(new SerialFluidCombination.Carrier(slot,count,option.amountMb,option.initialMb,
                    false,true,option.filledAfter));
        }
        if(capacity<need){return capacity;}
        carriers.sort(Comparator.comparingInt((SerialFluidCombination.Carrier carrier)->carrier.contained).reversed());
        List<SerialFluidCombination.Use> plan=SerialFluidCombination.plan(carriers,need,projected);
        if(plan==null){
            // 只忽略放置位置，仍用已核实的单件量、身份与扣除预留后的件数复算。
            List<SerialFluidCombination.Use> blocked=SerialFluidCombination.planQuantities(carriers,need,projected);
            if(blocked!=null){
                if(keep!=null){keepCarriers(keep,blocked,projected);}
                return SPACE;
            }
            return unknown||dynamic&&capacity>need?-1:0;
        }
        List<Stack> after=SerialFluidCombination.afterFill(plan,projected);
        if(after==null){return -1;}
        Collections.copy(projected,after);
        return need;
    }

    static void keepCarriers(Map<String,Long> keep,List<SerialFluidCombination.Use> plan,List<Stack> bag){
        for(SerialFluidCombination.Use use:plan){
            keep.merge(bag.get(use.carrier.slot).item,1+(use.total-1)/use.carrier.amount,Math::addExact);
        }
    }
}
