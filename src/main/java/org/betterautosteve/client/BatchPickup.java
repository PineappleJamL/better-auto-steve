package org.betterautosteve.client;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToLongFunction;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 首投前按已经冻结的实际输入合并取料。不能改变配方、投料顺序、单槽用量或原位抵扣。 */
final class BatchPickup {
    final Map<String,Long> items=new LinkedHashMap<>(),fluids=new LinkedHashMap<>(),units=new LinkedHashMap<>();
    int itemReserve,fluidReserve=1;
    boolean first=true;

    BatchPickup(List<Node> nodes,Node start,ToLongFunction<Node> credit){
        for(Node input:nodes){
            if(input.kind==Kind.ITEM_INPUT){
                if(start!=null&&items.isEmpty()&&!input.id.equals(start.id)){first=false;continue;}
                items.merge(input.identity,input.amount,Math::addExact);
            }else if(input.kind==Kind.FLUID_INPUT){
                itemReserve++;
                if(credit==null){continue;}
                long missing=input.amount-credit.applyAsLong(input);
                if(missing==0){continue;}
                fluids.merge(input.identity,missing,Math::addExact);
                units.merge(input.identity,missing,BatchPickup::commonUnit);
            }else if(!input.kind.circuit()){
                // 收货池允许一类产物占多格，同样保留只可单件堆叠的物品。
                int slots=input.kind.collection()?Math.max(input.collection.resources.size(),
                        input.collection.itemSlots.size()+input.collection.fluidPorts.size()):1;
                itemReserve+=slots;
                fluidReserve+=slots;
            }
        }
    }
    private static long commonUnit(long a,long b){
        while(b!=0){long rest=a%b;a=b;b=rest;}
        return a;
    }
    boolean groupFluids(){return !items.isEmpty()||fluids.size()>1||!fluids.equals(units);}
    static boolean fitsUnit(long limit,int amount){return limit<0||limit>0&&limit%amount==0;}

    // 空位不足时保留逐入口取投。当前材料够用后不为顺路预取触发腾位。
    static int spare(List<Stack> bag,Map<String,Long> needs,ToLongFunction<String> available){
        int free=0;
        for(Stack stack:bag){if(stack.count==0){free++;}}
        for(Map.Entry<String,Long> entry:needs.entrySet()){
            if(entry.getValue()>0&&available.applyAsLong(entry.getKey())<entry.getValue()){free--;}
        }
        return free;
    }
    static boolean allowItems(boolean fluidFirst,int spare,int reserve){
        return spare>=0&&(!fluidFirst||spare>=reserve);
    }
    static boolean allowFluids(List<Stack> before,int reserve){
        for(Stack stack:before){if(stack.count==0&&--reserve<0){return true;}}
        return false;
    }
    static long itemGoal(long current,long minimum,int spare,long carried,int reserve,long future){
        if(spare<0){return minimum;}
        return spare+(carried<current?1:0)<=reserve?current:Math.max(current,future);
    }
}
