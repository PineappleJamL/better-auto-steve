package org.betterautosteve.client;

import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 本次背包快照的试排结果只用于调度。实际存取仍须逐笔核实实物、权限与回执。 */
final class BackpackSpace {
    private BackpackSpace(){}

    /** required 只含将要进入背包的数量。先合堆，再分配空槽，返回仍缺的普通背包格数。 */
    static int missing(List<Stack> bag,Map<String,Long> required,Map<String,Integer> limits){
        if(required.isEmpty()){return 0;}
        Map<String,Long> left=new LinkedHashMap<>(required);
        Map<String,Integer> observed=new HashMap<>(limits);
        List<Integer> free=new ArrayList<>();
        for(Stack stack:bag){
            if(stack.count==0){free.add(stack.slotLimit);}
            else if(left.containsKey(stack.item)){observed.merge(stack.item,stack.stackLimit,Math::min);}
        }
        for(Stack stack:bag){
            if(stack.count==0||!left.containsKey(stack.item)){continue;}
            int cap=Math.min(stack.slotLimit,observed.get(stack.item));
            long quantity=left.get(stack.item)-Math.max(0,cap-stack.count);
            if(quantity<=0){left.remove(stack.item);}else{left.put(stack.item,quantity);}
        }
        // 先分配大格。受限空格能装下尾数即可省一整格，优先于只分走部分满栈。
        free.sort(Comparator.reverseOrder());
        for(int space:free){
            String best=null;
            int amount=0;
            boolean saved=false;
            for(Map.Entry<String,Long> item:left.entrySet()){
                long count=item.getValue();
                if(count<=0){continue;}
                int limit=limit(observed,item.getKey());
                int fit=(int)Math.min(Math.min(space,limit),count);
                boolean savesSlot=fit>(count-1)%limit;
                if(savesSlot&&!saved||savesSlot==saved&&fit>amount){
                    best=item.getKey();amount=fit;saved=savesSlot;
                }
            }
            if(best==null){break;}
            long rest=left.get(best)-amount;
            if(rest==0){left.remove(best);}else{left.put(best,rest);}
        }
        int missing=0;
        for(Map.Entry<String,Long> item:left.entrySet()){
            if(item.getValue()<=0){continue;}
            long slots=1+(item.getValue()-1)/limit(observed,item.getKey());
            if(slots>=Integer.MAX_VALUE-missing){return Integer.MAX_VALUE;}
            missing+=(int)slots;
        }
        return missing;
    }

    private static int limit(Map<String,Integer> observed,String item){
        return Math.max(1,Math.min(64,observed.getOrDefault(item,64)));
    }

    /** 返回单次择一的候选，不能累加同身份的可动量。每次回执后按新快照重新选择。 */
    static List<Integer> candidates(List<Stack> bag,Map<String,Long> movable,Map<String,Long> protectedItems,
            Set<String> preferredKeep){
        Map<String,Long> total=new HashMap<>();
        for(Stack stack:bag){
            if(stack.count>0){total.merge(stack.item,(long)stack.count,Math::addExact);}
        }
        List<Integer> choices=new ArrayList<>();
        for(int i=0;i<bag.size();i++){
            Stack stack=bag.get(i);
            if(stack.count==0||movable.getOrDefault(stack.item,0L)<stack.count){continue;}
            if(total.get(stack.item)-stack.count>=protectedItems.getOrDefault(stack.item,0L)){choices.add(i);}
        }
        choices.sort(Comparator.comparing((Integer i)->preferredKeep.contains(bag.get(i).item))
                .thenComparingInt(i->bag.get(i).count));
        return choices;
    }
}
