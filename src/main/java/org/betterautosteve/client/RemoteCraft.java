package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 原生窗口只可用本配方已分得的消耗品。工具用实际身份分配，磨损后由新回执重算。 */
final class RemoteCraft {
    List<String> grid;
    final long runs;
    private final WorkbenchSelection recipe;
    private final Map<String,Long> eligible=new LinkedHashMap<>();
    private SerialCraftIngredients.VariantGrids variants;
    private RemoteOp.Result rejected;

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

    // 只有与本次专用回执相同的对象才允许结束旧请求。普通零搬运、容量不足及未知回执不能改摆。
    RemoteOp.Result rejectedGrid(List<Stack> bag,Map<String,Contents> contents){
        if(rejected!=null||bag.size()!=36){throw new IllegalStateException("工作台错配回执重复或背包不完整");}
        rejected=new RemoteOp.Result(bag,Collections.emptyMap(),Collections.emptyMap(),contents,0,null,null,grid);
        return rejected;
    }
    boolean mismatch(RemoteOp.Result result){return result!=null&&result==rejected;}

    // 仅重排本批已从全链分得的材料。每个格位仍要满足原生候选，不能借用其它批次的同种件或工具。
    void nextVariant(RemoteOp.Result result){
        if(!mismatch(result)){throw new IllegalStateException("工作台未确认零写入和原生结果错配");}
        rejected=null;
        List<Integer> initial=sources(result.bag);
        int[] assigned=new int[36];
        for(int i=0;i<9;i++){
            if(grid.get(i)==null){continue;}
            int slot=initial.get(i);
            if(slot<0){throw new IllegalStateException("工作台预演后已分配的材料发生变化");}
            assigned[slot]++;
        }
        if(variants==null){
            List<Stack> frozen=new ArrayList<>(36);
            for(int i=0;i<36;i++){
                Stack actual=result.bag.get(i);
                frozen.add(new Stack(assigned[i]==0?null:actual.item,assigned[i],actual.stackLimit,actual.slotLimit));
            }
            variants=new SerialCraftIngredients.VariantGrids(recipe,frozen,initial);
        }
        for(List<Integer> slots=variants.next();slots!=null;slots=variants.next()){
            List<String> next=new ArrayList<>(9);
            for(int slot:slots){next.add(slot<0?null:variants.bag.get(slot).item);}
            if(consumed(grid).equals(consumed(next))){grid=Collections.unmodifiableList(next);return;}
        }
        throw new IllegalStateException(variants.limited()?"工作台候选核对已达上限":"工作台已分配材料的合法摆法均与预期产物不符");
    }
    private Map<String,Integer> consumed(List<String> layout){
        Map<String,Integer> result=new LinkedHashMap<>();
        for(int cell=0;cell<9;cell++){
            String id=layout.get(cell);
            if(id!=null&&!recipe.reuses(cell,id)){result.merge(id,1,Integer::sum);}
        }
        return result;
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
