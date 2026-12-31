package org.betterautosteve.client;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 原生窗口只可用本配方已分得的消耗品。工具用实际身份分配，磨损后由新回执重算。 */
final class RemoteCraft {
    final List<String> grid;
    final long runs;
    private final WorkbenchSelection recipe;
    private final Map<String,Long> eligible=new LinkedHashMap<>();

    RemoteCraft(WorkbenchSelection recipe,long runs,Map<String,Long> budget,Map<String,Long> available,
            Map<String,Long> carried){
        this.recipe=recipe;
        this.runs=runs;
        available.forEach((id,amount)->{
            long count=Math.min(amount,budget.getOrDefault(id,0L));
            for(int i=0;i<9;i++){
                if(recipe.grid.get(i)!=null&&recipe.reuses(i,id)){count=amount;break;}
            }
            if(count>0){eligible.put(id,count);}
        });
        SerialCraftIngredients.Allocation assigned=SerialCraftIngredients.allocate(recipe,runs,eligible,carried);
        grid=Collections.unmodifiableList(assigned.firstItemsFromBackpack(carried));
    }

    // 同单人只在预演确认工具本次会损坏时重算。电动工具的随机磨损分支仍以真实回执为准。
    boolean canFinishAfter(List<Stack> bag,List<Integer> sources,List<Stack> returns){
        if(runs<=1||!SerialCraftChain.losesTool(recipe,sources,bag,returns)){return true;}
        Map<String,Long> rest=new LinkedHashMap<>(eligible);
        for(int i=0;i<9;i++){
            String item=grid.get(i);
            if(item!=null&&(!recipe.reuses(i,item)||WorkbenchTransaction.toolCandidateKey(item)!=null)){
                rest.compute(item,(id,n)->n-1);
            }
        }
        for(Stack stack:returns){if(stack.count>0){rest.merge(stack.item,(long)stack.count,Math::addExact);}}
        SerialCraftIngredients.Allocation next=SerialCraftIngredients.allocate(recipe,runs-1,rest);
        for(int cell=0;cell<9;cell++){if(next.missingAt(cell)>0){return false;}}
        return true;
    }

    List<Integer> sources(List<Stack> bag){
        // 开窗后只重新定位分配好的实物。格内原物退回背包不能改变其它分支的预留。
        return WorkbenchTransaction.selectGrid(grid,null,bag,Collections.nCopies(36,0));
    }
}
