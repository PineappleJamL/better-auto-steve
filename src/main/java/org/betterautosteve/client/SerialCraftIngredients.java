package org.betterautosteve.client;

import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 合成前按原生逐格候选分配实有材料，同一件不能算给两个格或两次合成。 */
final class SerialCraftIngredients {
    private static final int CELLS = 9;
    private SerialCraftIngredients() { }

    private interface IngredientMatch {
        boolean accepts(int cell,int identity);
    }

    /** 相同物品身份只试一次。每种摆法使用真实背包槽，且每件材料只能分给一格。 */
    static final class VariantGrids {
        private static final int MAX_GRIDS=32;
        private static final int MAX_SEARCH_STEPS=2048;
        final WorkbenchSelection recipe;
        final List<Stack> bag;
        private final List<List<Integer>> choices=new ArrayList<>(CELLS);
        private final List<List<Integer>> layouts=new ArrayList<>();
        private final Set<List<String>> triedGrids=new HashSet<>();
        private final List<Integer> grid=new ArrayList<>(Collections.nCopies(CELLS,-1));
        private final int[] available;
        private final boolean requireStock;
        private int work,cursor;
        private boolean limited;

        VariantGrids(WorkbenchSelection recipe,List<Stack> bag,List<Integer> initial){
            this(recipe,bag,initial,false);
        }

        VariantGrids(WorkbenchSelection recipe,List<Stack> bag,List<Integer> initial,boolean requireStock){
            this.recipe=recipe;
            this.bag=new ArrayList<>(bag);
            this.requireStock=requireStock;
            available=new int[bag.size()];
            for(int slot=0;slot<available.length;slot++){available[slot]=bag.get(slot).count;}
            for(int cell=0;cell<CELLS;cell++){
                List<Integer> slots=new ArrayList<>();
                int preferred=initial.get(cell);
                if(preferred>=0){
                    slots.add(preferred);
                    for(int slot=0;slot<bag.size();slot++){
                        if(slot!=preferred&&available[slot]>0
                                &&WorkbenchTransaction.matchesIngredient(recipe.candidates.get(cell),bag.get(slot).item)){
                            slots.add(slot);
                        }
                    }
                }
                choices.add(slots);
            }
            // 查仓后即使首选仍在背包，已核实的备用也可能让原摆法可完成余下路线。
            if(requireStock){record(initial);}
            addSingleChanges(initial);
            search(0,false,initial);
        }

        private void addSingleChanges(List<Integer> initial){
            int[] free=available.clone();
            for(int slot:initial){if(slot>=0){free[slot]--;}}
            int[] nextChoice=new int[CELLS];
            // 先轮流试各格的单处替换，给多格同时替换留出预算。
            boolean added=true;
            while(added&&layouts.size()<MAX_GRIDS/2){
                added=false;
                for(int cell=0;cell<CELLS&&layouts.size()<MAX_GRIDS/2;cell++){
                    List<Integer> slots=choices.get(cell);
                    while(nextChoice[cell]<slots.size()){
                        int slot=slots.get(nextChoice[cell]++);
                        if(free[slot]==0||bag.get(slot).item.equals(bag.get(initial.get(cell)).item)){continue;}
                        List<Integer> candidate=new ArrayList<>(initial);
                        candidate.set(cell,slot);
                        if(add(candidate)){added=true;break;}
                    }
                }
            }
        }

        private boolean add(List<Integer> candidate){
            if(requireStock&&candidate.stream().noneMatch(slot->slot>=36)){return false;}
            return record(candidate);
        }

        private boolean record(List<Integer> candidate){
            List<String> identities=new ArrayList<>(CELLS);
            for(int slot:candidate){identities.add(slot<0?null:bag.get(slot).item);}
            if(!triedGrids.add(identities)){return false;}
            layouts.add(new ArrayList<>(candidate));
            return true;
        }

        private void search(int cell,boolean different,List<Integer> initial){
            if(++work>MAX_SEARCH_STEPS||layouts.size()>=MAX_GRIDS){limited=true;return;}
            if(cell==CELLS){
                if(different){add(grid);}
                return;
            }
            int preferred=initial.get(cell);
            if(preferred<0){search(cell+1,different,initial);return;}
            Set<String> tried=new HashSet<>();
            for(int slot:choices.get(cell)){
                Stack candidate=bag.get(slot);
                if(available[slot]==0||!tried.add(candidate.item)){continue;}
                available[slot]--;grid.set(cell,slot);
                search(cell+1,different||!candidate.item.equals(bag.get(preferred).item),initial);
                available[slot]++;
                if(limited){break;}
            }
        }

        List<Integer> next(){return cursor<layouts.size()?layouts.get(cursor++):null;}
        boolean limited(){return limited;}
    }

    static Allocation allocate(WorkbenchSelection recipe,long times,Map<String,Long> stock) {
        return allocate(recipe,times,stock,null);
    }

    static Allocation allocate(WorkbenchSelection recipe,long times,Map<String,Long> stock,Map<String,Long> backpack) {
        Set<String> candidates=new HashSet<>();
        recipe.candidates.forEach(candidates::addAll);
        List<String> identities = new ArrayList<>();
        stock.forEach((item,count)->{
            if(count>0&&WorkbenchTransaction.matchesIngredient(candidates,item)){identities.add(item);}
        });
        long[] available = new long[identities.size()];
        long[] local = backpack==null?available:new long[available.length];
        for (int index = 0; index < available.length; index++) {
            String item=identities.get(index);
            available[index] = stock.get(item);
            if(backpack!=null){local[index]=Math.min(available[index],backpack.getOrDefault(item,0L));}
        }
        if(times>1&&backpack!=null&&candidates.stream().anyMatch(item->item.startsWith("gt-tool|"))){
            Allocation carried=allocate(recipe,times,identities,local,null);
            if(carried.missingTotal()==0){return carried;}
        }
        return allocate(recipe,times,identities,available,backpack==null?null:local);
    }

    private static Allocation allocate(WorkbenchSelection recipe,long times,List<String> identities,long[] available,long[] local) {
        boolean[][] reusable=new boolean[CELLS][identities.size()];
        boolean[][] matching=new boolean[CELLS][identities.size()];
        int possible=0, toolOnly=0, preferConsumable=0;
        long minimumMissing=0;
        for(int cell=0;cell<CELLS;cell++){
            if(recipe.grid.get(cell)==null){continue;}
            long consumables=0;
            long localConsumables=0;
            boolean localTool=false;
            for(int slot=0;slot<identities.size();slot++){
                if(available[slot]<=0){continue;}
                String item=identities.get(slot);
                if(!WorkbenchTransaction.matchesIngredient(recipe.candidates.get(cell),item)){continue;}
                matching[cell][slot]=true;
                if(recipe.reuses(cell,item)){
                    reusable[cell][slot]=true;
                    possible|=1<<cell;
                    localTool|=local!=null&&local[slot]>0;
                }else{
                    consumables=Math.addExact(consumables,available[slot]);
                    if(local!=null){localConsumables=Math.addExact(localConsumables,local[slot]);}
                }
            }
            if(consumables==0){toolOnly|=1<<cell;}
            if(!localTool&&localConsumables>=times){preferConsumable|=1<<cell;}
            if((possible&(1<<cell))==0){
                long missing=times-Math.min(times,consumables);
                minimumMissing=Math.addExact(minimumMissing,recipe.reusableInputs.contains(recipe.grid.get(cell))
                        ?Math.min(missing,1):missing);
            }
        }
        // 每格选一件可返还工具，或按次数分配消耗品。同一件实物仍由同一分配表扣占。
        int fixed=possible&toolOnly;
        int mixed=possible&~toolOnly;
        int preferred=mixed&~preferConsumable;
        Allocation best=new Allocation(recipe,times,identities,available,local,matching,reusable,fixed|preferred);
        long bestMissing=best.missingTotal();
        if(times==1||bestMissing==minimumMissing){return best;}
        for(int subset=mixed;;subset=(subset-1)&mixed){
            if(subset!=preferred){
                Allocation current=new Allocation(recipe,times,identities,available,local,matching,reusable,fixed|subset);
                long missing=current.missingTotal();
                if(missing==minimumMissing){return current;}
                if(missing<bestMissing){best=current;bestMissing=missing;}
            }
            if(subset==0){return best;}
        }
    }

    /** 实物与推算库存共用逐格分配，保证同一件物品只占用一次。 */
    static final class Allocation {
        private final WorkbenchSelection recipe;
        private final List<String> identities;
        private final long[][] assigned;
        private final boolean[][] reusable;
        private final long[] needed = new long[CELLS];

        private Allocation(WorkbenchSelection recipe,long times,List<String> identities,long[] stock,long[] backpack,
                boolean[][] matching,boolean[][] reusable,int toolCells) {
            this.recipe = recipe;
            this.identities = identities;
            this.reusable=reusable;
            long[] available=stock.clone();
            assigned = new long[CELLS][identities.size()];
            for (int cell = 0; cell < CELLS; cell++) {
                String item = recipe.grid.get(cell);
                if (item == null) { continue; }
                needed[cell] = (toolCells&(1<<cell))!=0 ? 1 : times;
            }
            IngredientMatch eligible=(cell,slot)->
                    (times==1||reusable[cell][slot]==((toolCells&(1<<cell))!=0))
                    &&matching[cell][slot];
            if(backpack!=null){
                long[] local=backpack.clone();
                for(int slot=0;slot<local.length;slot++){available[slot]-=local[slot];}
                assignExact(local,eligible);
                fill(assigned,local,needed,eligible);
                for(int slot=0;slot<local.length;slot++){available[slot]+=local[slot];}
            }
            assignExact(available,eligible);
            fill(assigned,available,needed,eligible);
        }

        private void assignExact(long[] available,IngredientMatch eligible) {
            for(int cell=0;cell<CELLS;cell++){
                String item=recipe.grid.get(cell);
                for (int slot = 0; slot < available.length && needed[cell] > 0; slot++) {
                    if (!item.equals(identities.get(slot)) || !eligible.accepts(cell,slot)) { continue; }
                    long count = Math.min(available[slot],needed[cell]);
                    assigned[cell][slot] += count;
                    available[slot] -= count;
                    needed[cell] -= count;
                }
            }
        }

        long missingAt(int cell) {
            return recipe.reusableInputs.contains(recipe.grid.get(cell))?Math.min(1,needed[cell]):needed[cell];
        }

        long missingUsesAt(int cell) { return needed[cell]; }

        private long missingTotal() {
            long total=0;
            for(int cell=0;cell<CELLS;cell++){total=Math.addExact(total,missingAt(cell));}
            return total;
        }

        private int firstSlot(int cell) {
            for (int slot = 0; slot < identities.size(); slot++) {
                if (assigned[cell][slot] > 0) { return slot; }
            }
            return -1;
        }

        String firstItem(int cell) {
            int slot = firstSlot(cell);
            return slot < 0 ? null : identities.get(slot);
        }

        /** 首次填格优先用已分给对应格的实物，保留整轮分配证明。 */
        List<String> firstItemsFromBackpack(Map<String,Long> backpack) {
            long[] available=new long[identities.size()];
            for(int slot=0;slot<available.length;slot++){available[slot]=backpack.getOrDefault(identities.get(slot),0L);}
            long[][] local=new long[CELLS][identities.size()];
            long[] needed=new long[CELLS];
            for(int cell=0;cell<CELLS;cell++){needed[cell]=recipe.grid.get(cell)==null?0:1;}
            fill(local,available,needed,(cell,slot)->assigned[cell][slot]>0);
            List<String> result=new ArrayList<>(CELLS);
            for(int cell=0;cell<CELLS;cell++){
                String identity=firstItem(cell);
                for(int slot=0;slot<available.length;slot++){
                    if(local[cell][slot]>0){identity=identities.get(slot);break;}
                }
                result.add(identity);
            }
            return result;
        }

        Map<String,Long> consumables() {
            Map<String,Long> result = new LinkedHashMap<>();
            for (int cell = 0; cell < CELLS; cell++) {
                for (int slot = 0; slot < identities.size(); slot++) {
                    long count = assigned[cell][slot];
                    if (count > 0 && !reusable[cell][slot]) { result.merge(identities.get(slot),count,Math::addExact); }
                }
            }
            return result;
        }
    }

    private static void fill(long[][] assigned,long[] available,long[] needed,IngredientMatch eligible) {
        for (int cell = 0; cell < CELLS; cell++) {
            while (needed[cell] > 0) {
                long count = augment(assigned,available,cell,needed[cell],eligible);
                if (count == 0) { break; }
                needed[cell] -= count;
            }
        }
    }

    /** 找到一个空余背包槽，必要时把其它格已分到的材料换成同格候选。 */
    private static long augment(long[][] assigned,long[] available,int start,long needed,IngredientMatch eligible) {
        int[] parent=new int[CELLS+available.length];
        Arrays.fill(parent,-1);
        parent[start]=start;
        ArrayDeque<Integer> queue=new ArrayDeque<>();
        queue.add(start);
        while(!queue.isEmpty()){
            int vertex=queue.remove();
            if(vertex<CELLS){
                for(int slot=0;slot<available.length;slot++){
                    if(parent[slot+CELLS]<0&&eligible.accepts(vertex,slot)){
                        parent[slot+CELLS]=vertex;
                        if(available[slot]>0){return assign(assigned,available,parent,start,slot,needed);}
                        queue.add(slot+CELLS);
                    }
                }
            }else{
                int slot=vertex-CELLS;
                for(int cell=0;cell<CELLS;cell++){
                    if(parent[cell]<0&&assigned[cell][slot]>0){parent[cell]=vertex;queue.add(cell);}
                }
            }
        }
        return 0;
    }

    private static long assign(long[][] assigned,long[] available,int[] parent,int start,int end,long needed){
        long count=Math.min(available[end],needed);
        for(int slot=end;parent[slot+CELLS]!=start;){
            int cell=parent[slot+CELLS];
            slot=parent[cell]-CELLS;
            count=Math.min(count,assigned[cell][slot]);
        }
        available[end]-=count;
        for(int slot=end;;){
            int cell=parent[slot+CELLS];
            assigned[cell][slot]+=count;
            if(cell==start){return count;}
            slot=parent[cell]-CELLS;
            assigned[cell][slot]-=count;
        }
    }
}
