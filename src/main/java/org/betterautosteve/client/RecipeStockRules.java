package org.betterautosteve.client;

import java.util.List;
import java.util.Map;
import java.util.function.ToLongFunction;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 已核验的库存按相同规则试算。整件保留量与载体内液量只允许抵扣一次。 */
abstract class RecipeStockRules extends WorkbenchStockRules {
    private final Map<String,Contents> contents;
    private final Map<String,Long> drainable;
    private final ToLongFunction<String> count;

    RecipeStockRules(Map<Integer,WorkbenchSelection> benches,List<Stack> bag,Map<String,Contents> contents,
            Map<String,Long> drainable,ToLongFunction<String> count){
        super(benches,bag);
        this.contents=contents;
        this.drainable=drainable;
        this.count=count;
    }

    @Override public final String containedFluid(String item){
        Contents liquid=contents.get(item);
        return liquid==null?null:liquid.identity;
    }
    @Override public final int containedMb(String item){return contents.get(item).amountMb;}
    @Override public final long excludedMb(String item){
        Long free=drainable.get(item);
        return free==null?0:Math.multiplyExact(count.applyAsLong(item)-free,containedMb(item));
    }

    final SerialRecipePlan.Result calculate(ExecutionPlan plan,SerialRoute route,Map<String,Long> items,
            Map<String,Long> fluids,Map<Integer,Long> roots,ChainStock.View view){
        return CarrierAllocation.calculate(contents,drainable,fluids,view,count,
                ()->view==null?SerialRecipePlan.calculate(plan,route,items,fluids,this,roots)
                        :view.preflight(plan,route,items,fluids,this,roots));
    }
}
