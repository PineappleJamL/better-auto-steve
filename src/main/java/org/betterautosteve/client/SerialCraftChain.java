package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.Set;

/** 先按在场库存推算当前 NEI 分支，只返回下一项需要查仓或执行的动作。 */
final class SerialCraftChain {
    private static final int MAX_ALLOCATIONS = 2048;
    private static final int MAX_ALLOCATION_RETRIES = 32;
    private static final int MAX_SHORTAGE_PASSES = 32;
    private final Map<Integer,ExecutionPlan.Node> nodes = new LinkedHashMap<>();
    private final Map<Integer,WorkbenchSelection> recipes = new LinkedHashMap<>();
    private final Set<String> returnIdentities = new HashSet<>();

    SerialCraftChain(ExecutionPlan plan, Map<Integer,WorkbenchSelection> recipes) {
        for (ExecutionPlan.Step step : plan.treeSteps) {
            ExecutionPlan.Node node = step.node;
            nodes.put(node.id,node);
            WorkbenchSelection recipe = recipes.get(node.id);
            if (recipe != null && recipe.recipeKey.equals(node.recipeKey) && recipe.output.equals(node.output)
                    && recipe.outputPerRun == node.outputPerRun && recipe.inputsPerRun.equals(node.inputsPerRun)
                    && recipe.returnsPerRun.equals(node.returnsPerRun)
                    && node.outputKind == ExecutionPlan.OutputKind.ITEM_COUNT
                    && node.fluidInputsMbPerRun.isEmpty() && !node.multipleOutputs) {
                this.recipes.put(node.id,recipe);
                returnIdentities.addAll(recipe.returnsPerRun.keySet());
            }
        }
    }

    Decision plan(int boundId, long times, List<Stack> bag, Set<RequestKey> exhausted) {
        return plan(boundId,times,bag,exhausted,null);
    }

    Decision planWithStock(int boundId,long times,List<Stack> bag,Map<String,Long> observedStock) {
        return plan(boundId,times,bag,null,Objects.requireNonNull(observedStock));
    }

    /** 换料后复核余下路线，避免抢用后续严格格的材料。 */
    boolean canFinishAfter(int boundId,long times,WorkbenchSelection recipe,List<Integer> grid,List<Stack> bag,
            Map<String,Long> observedStock) {
        return canFinishAfter(boundId,times,recipe,grid,bag,bag,observedStock);
    }

    boolean canFinishAfter(int boundId,long times,WorkbenchSelection recipe,List<Integer> grid,List<Stack> bag,
            List<Stack> candidates,Map<String,Long> observedStock) {
        return canFinishAfter(boundId,times,recipe,grid,bag,candidates,observedStock,null);
    }

    /** 原生预检已证明下一次会损坏工具时，先按该次真实返还检验剩余路线。 */
    boolean canFinishAfter(int boundId,long times,WorkbenchSelection recipe,List<Integer> grid,List<Stack> bag,
            List<Stack> candidates,Map<String,Long> observedStock,List<Stack> nativeReturns) {
        if(recipe.nodeId==boundId){times--;}
        if(times==0){return true;}
        Projection rest=new Projection(bag,null,observedStock,true,0);
        Map<String,Long> consumed=new LinkedHashMap<>();
        for(int cell=0;cell<grid.size();cell++){
            int slot=grid.get(cell);
            if(slot>=0&&(nativeReturns!=null||!recipe.reuses(cell,candidates.get(slot).item))){
                consumed.merge(candidates.get(slot).item,1L,Math::addExact);
            }
        }
        rest.reserve(consumed);
        rest.stock.merge(recipe.output,recipe.outputPerRun,Math::addExact);
        if(nativeReturns==null){
            recipe.returnsPerRun.forEach((item,count)->rest.stock.merge(item,count,Math::addExact));
        }else{
            for(Stack returned:nativeReturns){
                if(returned.count>0){rest.stock.merge(returned.item,(long)returned.count,Math::addExact);}
            }
        }
        return rest.prepare(recipes.get(boundId),times)==null;
    }

    static boolean losesTool(WorkbenchSelection recipe,List<Integer> grid,List<Stack> candidates,List<Stack> returns){
        Map<String,Integer> used=new LinkedHashMap<>();
        for(int cell=0;cell<grid.size();cell++){
            int slot=grid.get(cell);
            if(slot<0){continue;}
            String item=candidates.get(slot).item;
            if(recipe.reuses(cell,item)){
                String tool=WorkbenchTransaction.toolCandidateKey(item);
                if(tool!=null){used.merge(tool,1,Integer::sum);}
            }
        }
        for(Stack returned:returns){
            if(returned.count==0){continue;}
            String tool=WorkbenchTransaction.toolCandidateKey(returned.item);
            used.computeIfPresent(tool,(key,count)->count-returned.count);
        }
        return used.values().stream().anyMatch(count->count>0);
    }

    private Decision plan(int boundId,long times,List<Stack> bag,Set<RequestKey> exhausted,Map<String,Long> observedStock) {
        if (times < 1 || !recipes.containsKey(boundId)) { throw new IllegalStateException("当前 NEI 树缺少已绑定的工作台配方"); }
        Projection projection = new Projection(bag,exhausted,observedStock);
        Decision needed = projection.prepare(recipes.get(boundId),times);
        if(needed!=null){return needed;}
        Decision first=projection.firstCraft;
        if(observedStock==null||first.pickups.isEmpty()){return first;}
        Map<String,Long> preferredTake=new LinkedHashMap<>();
        first.pickups.forEach((item,count)->preferredTake.put(item,Math.max(count,
                observedStock.getOrDefault(item,0L)-projection.stock.getOrDefault(item,0L))));
        return new Decision(first.craft,first.grid,first.pickups,preferredTake,null,null,null);
    }

    /** 只在真实备料失败后重算提示。假设补给只用于诊断，不能生成取料或首次填格。 */
    String describeShortage(int boundId,long times,List<Stack> bag,Map<String,Long> observedStock,Decision blocked) {
        return describeShortage(boundId,times,bag,observedStock,blocked,new LinkedHashMap<>());
    }

    String describeShortage(int boundId,long times,List<Stack> bag,Map<String,Long> observedStock,Decision blocked,Map<String,Long> items) {
        if(blocked.unmet==null){return blocked.blockage;}
        items.put(blocked.unmet.identity,blocked.unmet.amount);
        try{
            return summarizeShortage(boundId,times,bag,observedStock,blocked,items);
        }catch(ArithmeticException overflow){
            return blocked.blockage+"。其余缺项超出可核算数量";
        }
    }

    private String summarizeShortage(int boundId,long times,List<Stack> bag,Map<String,Long> observedStock,Decision blocked,
            Map<String,Long> items) {
        WorkbenchSelection recipe=recipes.get(boundId);
        Map<String,Long> missing=new LinkedHashMap<>();
        Map<String,Set<String>> hints=new LinkedHashMap<>();
        Decision failure=blocked;
        int work=0;
        for(int pass=0;pass<MAX_SHORTAGE_PASSES&&work<MAX_ALLOCATIONS&&failure.unmet!=null;pass++){
            StockRequest request=failure.unmet;
            missing.merge(request.identity,request.amount,Math::addExact);
            String hint=shortageHint(linkedProducers(request.recipe,request.identity));
            if(!hint.isEmpty()){hints.computeIfAbsent(request.identity,key->new LinkedHashSet<>()).add(hint);}
            Projection trial=diagnosticProjection(bag,observedStock,missing,work);
            failure=trial.prepare(recipe,times);
            if(failure==null){
                removeUnusedSupplements(recipe,times,bag,observedStock,missing,trial);
                StringJoiner amounts=new StringJoiner("；","工作台合成缺料：","");
                Set<String> notes=new LinkedHashSet<>();
                missing.forEach((item,count)->{
                    amounts.add(TreeCaptureDiagnostics.identity(item)+" ×"+count);
                    notes.addAll(hints.getOrDefault(item,Collections.emptySet()));
                });
                items.clear();items.putAll(missing);
                return amounts+String.join("",notes);
            }
            work=trial.allocations;
        }
        return blocked.blockage+"。其余缺项未能在本次核验上限内确认";
    }

    private Projection diagnosticProjection(List<Stack> bag,Map<String,Long> observed,Map<String,Long> missing,int work){
        Map<String,Long> hypothetical=new LinkedHashMap<>(observed);
        missing.forEach((item,count)->hypothetical.merge(item,count,Math::addExact));
        return new Projection(bag,null,hypothetical,true,work);
    }

    private void removeUnusedSupplements(WorkbenchSelection recipe,long times,List<Stack> bag,Map<String,Long> observed,
            Map<String,Long> missing,Projection complete){
        // 后一分支可能补回了先前的缺项。只有去掉余量后仍能证明全树，才从提示扣除。
        int attempts=0,work=complete.allocations;
        for(String item:new ArrayList<>(missing.keySet())){
            long count=missing.get(item);
            long surplus=Math.min(count,complete.stock.getOrDefault(item,0L));
            if(surplus==0){continue;}
            if(++attempts>MAX_SHORTAGE_PASSES||work>=MAX_ALLOCATIONS){break;}
            Map<String,Long> reduced=new LinkedHashMap<>(missing);
            if(surplus==count){reduced.remove(item);}
            else{reduced.put(item,count-surplus);}
            if(reduced.isEmpty()){continue;}
            Projection trial=diagnosticProjection(bag,observed,reduced,work);
            if(trial.prepare(recipe,times)==null){
                missing.clear();missing.putAll(reduced);complete=trial;
            }
            work=trial.allocations;
        }
    }

    private static String shortageHint(List<ExecutionPlan.Node> producers){
        if(producers.size()>1){return "。当前 NEI 分支未唯一绑定上游配方";}
        if(!producers.isEmpty()){return "。上游步骤需要独立配置，不能在普通工作台合成";}
        return "";
    }

    private List<ExecutionPlan.Node> linkedProducers(WorkbenchSelection recipe,String identity) {
        List<ExecutionPlan.Node> producers = new ArrayList<>();
        for (int depId : nodes.get(recipe.nodeId).dependencies) {
            ExecutionPlan.Node node=nodes.get(depId);
            // 捕获阶段已经把按树选中的上游产物折入消费身份。
            if (node.outputKind == ExecutionPlan.OutputKind.ITEM_COUNT && identity.equals(node.output)) {
                producers.add(node);
            }
        }
        return producers;
    }

    static final class Decision {
        final WorkbenchSelection craft;
        final List<Integer> grid;
        final Map<String,Long> pickups;
        final Map<String,Long> preferredTake;
        final StockRequest stock;
        final String blockage;
        private final StockRequest unmet;

        private Decision(WorkbenchSelection craft,List<Integer> grid,Map<String,Long> pickups,Map<String,Long> preferredTake,
                StockRequest stock,String blockage,StockRequest unmet) {
            this.craft=craft; this.grid=grid; this.stock=stock; this.blockage=blockage; this.unmet=unmet;
            this.pickups=Collections.unmodifiableMap(pickups);
            this.preferredTake=Collections.unmodifiableMap(preferredTake);
        }

        static Decision craft(WorkbenchSelection recipe,List<Integer> grid,Map<String,Long> pickups) {
            return new Decision(recipe,Collections.unmodifiableList(grid),pickups,pickups,null,null,null);
        }

        static Decision stock(StockRequest request) { return new Decision(null,null,Collections.emptyMap(),Collections.emptyMap(),request,null,request); }

        static Decision blocked(String detail,StockRequest unmet) { return new Decision(null,null,Collections.emptyMap(),Collections.emptyMap(),null,detail,unmet); }

        RequestKey inaccessibleStockKey() { return blockage == null || unmet == null ? null : unmet.key; }
    }

    static final class RequestKey {
        private final int node;
        private final String identity;
        private final int cells;

        private RequestKey(int node,String identity,int cells) {
            this.node=node; this.identity=identity; this.cells=cells;
        }

        @Override public boolean equals(Object value) {
            if (!(value instanceof RequestKey)) { return false; }
            RequestKey other = (RequestKey) value;
            return node == other.node && cells == other.cells && identity.equals(other.identity);
        }

        @Override public int hashCode() { return Objects.hash(node,identity,cells); }
    }

    static final class StockRequest {
        final RequestKey key;
        final String identity;
        final long amount;
        final WorkbenchSelection recipe;
        private final long[] missing;

        private StockRequest(WorkbenchSelection recipe,String identity,SerialCraftIngredients.Allocation allocation) {
            this.recipe=recipe;
            this.identity=identity;
            missing=new long[recipe.grid.size()];
            long total=0;
            int cells=0;
            for (int cell=0;cell<missing.length;cell++) {
                if (!identity.equals(recipe.grid.get(cell)) || allocation.missingAt(cell) == 0) { continue; }
                missing[cell]=allocation.missingUsesAt(cell);
                total=Math.addExact(total,allocation.missingAt(cell));
                cells|=1<<cell;
            }
            amount=total;
            key=new RequestKey(recipe.nodeId,identity,cells);
        }

        long accepts(String observed) {
            long accepted=0;
            for (int cell=0;cell<missing.length;cell++) {
                if (missing[cell]>0 && WorkbenchTransaction.matchesIngredient(recipe.candidates.get(cell),observed)) {
                    accepted=Math.addExact(accepted,recipe.reuses(cell,observed)?1:missing[cell]);
                }
            }
            return accepted;
        }

        String description() { return TreeCaptureDiagnostics.identity(identity)+" ×"+amount; }
    }

    private final class Projection {
        private final List<Stack> bag;
        private final Set<RequestKey> exhausted;
        private final Map<String,Long> stock = new LinkedHashMap<>();
        private final Map<String,Long> backpack;
        private final boolean diagnosis;
        private Decision firstCraft;
        private int allocations;
        private int allocationRetries;

        private final class Checkpoint {
            private final Map<String,Long> contents = new LinkedHashMap<>(stock);
            private final Decision first = firstCraft;

            private void restore() {
                stock.clear();
                stock.putAll(contents);
                firstCraft=first;
            }

            private boolean consumedFor(StockRequest request) {
                return contents.entrySet().stream().anyMatch(entry ->
                        entry.getValue()>stock.getOrDefault(entry.getKey(),0L) && request.accepts(entry.getKey())>0);
            }
        }

        private Projection(List<Stack> bag,Set<RequestKey> exhausted,Map<String,Long> observedStock) {
            this(bag,exhausted,observedStock,false,0);
        }

        private Projection(List<Stack> bag,Set<RequestKey> exhausted,Map<String,Long> observedStock,boolean diagnosis,int work) {
            this.bag=bag;
            this.exhausted=exhausted;
            this.diagnosis=diagnosis;
            allocations=work;
            for (Stack stack : bag) {
                if (stack.count > 0) { stock.merge(stack.item,(long) stack.count,Math::addExact); }
            }
            backpack=observedStock==null?null:new LinkedHashMap<>(stock);
            if(observedStock!=null){
                // 仓储观察只参加合成推算，任何实际搬运和填格仍须使用真实槽位。
                observedStock.forEach((identity,count)->{
                    if(count>0){stock.merge(identity,count,Math::addExact);}
                });
            }
        }

        private Decision prepare(WorkbenchSelection recipe,long times) {
            return prepare(recipe,times,null);
        }

        private Decision prepare(WorkbenchSelection recipe,long times,String priority) {
            Checkpoint beforeSiblings=null;
            while (allocations++ < MAX_ALLOCATIONS) {
                SerialCraftIngredients.Allocation allocation = SerialCraftIngredients.allocate(recipe,times,stock,backpack);
                Map<String,StockRequest> needed = new LinkedHashMap<>();
                for (int cell=0;cell<recipe.grid.size();cell++) {
                    if (allocation.missingAt(cell)>0) {
                        String identity=recipe.grid.get(cell);
                        needed.computeIfAbsent(identity,item -> new StockRequest(recipe,item,allocation));
                    }
                }
                if (needed.isEmpty()) {
                    if (!diagnosis&&firstCraft == null) { firstCraft=firstAction(recipe,allocation); }
                    reserve(allocation.consumables());
                    stock.merge(recipe.output,Math.multiplyExact(recipe.outputPerRun,times),Math::addExact);
                    recipe.returnsPerRun.forEach((item,count)->stock.merge(item,Math.multiplyExact(count,times),Math::addExact));
                    return null;
                }
                for (StockRequest request : needed.values()) {
                    if (exhausted!=null && !exhausted.contains(request.key)) { return Decision.stock(request); }
                }
                Decision blocked = null;
                boolean supplied = false;
                List<StockRequest> requests=new ArrayList<>(needed.values());
                StockRequest preferred=needed.get(priority);
                if (preferred!=null && requests.remove(preferred)) { requests.add(0,preferred); }
                for (StockRequest request : requests) {
                    List<ExecutionPlan.Node> producers = linkedProducers(recipe,request.identity);
                    if (producers.size() == 1 && recipes.containsKey(producers.get(0).id)) {
                        ExecutionPlan.Node producer=producers.get(0);
                        long required=request.accepts(producer.output);
                        long yield=producer.outputPerRun;
                        long runs=required/yield+(required%yield==0?0:1);
                        Checkpoint beforeFirst = priority==null && beforeSiblings==null && requests.size()>1
                                ? new Checkpoint() : null;
                        Decision result=prepareProducer(recipes.get(producer.id),runs,allocation.consumables());
                        if (result != null && result.unmet != null) {
                            result=retryReservation(recipe,times,allocation,recipes.get(producer.id),runs,
                                    Collections.emptyMap(),result);
                        }
                        if (result != null) {
                            // 同层前一分支已占用后一个分支需用的物品时，回到同一库存先验证后一个分支。
                            if (beforeSiblings!=null && result.unmet!=null && beforeSiblings.consumedFor(result.unmet)
                                    && allocationRetries++<MAX_ALLOCATION_RETRIES) {
                                beforeSiblings.restore();
                                Decision retry=prepare(recipe,times,request.identity);
                                if (retry==null) { return null; }
                                beforeSiblings.restore();
                            }
                            if(priority==null&&result.unmet!=null
                                    &&tryReturnSupplier(recipe,times,requests,request,result.unmet)){return null;}
                            return result;
                        }
                        if (beforeFirst!=null) { beforeSiblings=beforeFirst; }
                        supplied=true;
                        break;
                    }
                    if (blocked == null) {
                        blocked=Decision.blocked("工作台合成缺料："+request.description()+shortageHint(producers),request);
                    }
                }
                if (!supplied) { return blocked; }
            }
            return Decision.blocked("工作台上游配方推算超过本次核验上限",null);
        }

        private boolean tryReturnSupplier(WorkbenchSelection recipe,long times,List<StockRequest> siblingRequests,
                StockRequest blocked,StockRequest missing){
            if(allocationRetries>=MAX_ALLOCATION_RETRIES||returnIdentities.stream().noneMatch(item->missing.accepts(item)>0)){
                return false;
            }
            for(StockRequest sibling:siblingRequests){
                if(sibling==blocked){continue;}
                List<ExecutionPlan.Node> producers=linkedProducers(recipe,sibling.identity);
                if(producers.size()!=1||!canReturn(producers.get(0).id,missing)){continue;}
                if(allocationRetries++>=MAX_ALLOCATION_RETRIES){break;}
                Checkpoint before=new Checkpoint();
                if(prepare(recipe,times,sibling.identity)==null){return true;}
                before.restore();
            }
            return false;
        }

        private boolean canReturn(int start,StockRequest missing){
            Deque<Integer> pending=new ArrayDeque<>();
            Set<Integer> checked=new HashSet<>();
            pending.add(start);
            while(!pending.isEmpty()){
                int id=pending.removeFirst();
                WorkbenchSelection candidate=recipes.get(id);
                if(candidate==null||!checked.add(id)){continue;}
                if(candidate.returnsPerRun.keySet().stream().anyMatch(item->missing.accepts(item)>0)){return true;}
                pending.addAll(nodes.get(id).dependencies);
            }
            return false;
        }

        private Decision prepareProducer(WorkbenchSelection producer,long runs,Map<String,Long> held) {
            Checkpoint before=new Checkpoint();
            reserve(held);
            Decision result=prepare(producer,runs);
            if (result == null) {
                held.forEach((item,count) -> stock.merge(item,count,Math::addExact));
            } else {
                before.restore();
            }
            return result;
        }

        /** 上游短缺可能是本层先占用了同一材料。只按实际缺口调整已认证格子的用料。 */
        private Decision retryReservation(WorkbenchSelection parent,long times,SerialCraftIngredients.Allocation allocation,
                WorkbenchSelection producer,long runs,Map<String,Long> withheld,Decision initial) {
            for (Map.Entry<String,Long> held : allocation.consumables().entrySet()) {
                String item=held.getKey();
                long released=Math.min(held.getValue(),initial.unmet.accepts(item));
                if (released==0) { continue; }
                if (allocationRetries++>=MAX_ALLOCATION_RETRIES || allocations++>=MAX_ALLOCATIONS) { break; }
                Map<String,Long> retryWithheld=new LinkedHashMap<>(withheld);
                retryWithheld.merge(item,released,Math::addExact);
                Map<String,Long> available=new LinkedHashMap<>(stock);
                retryWithheld.forEach((identity,count) -> available.compute(identity,(key,amount) -> Math.subtractExact(amount,count)));
                SerialCraftIngredients.Allocation retry=SerialCraftIngredients.allocate(parent,times,available,backpack);
                if (!canReplenishReleasedInputs(parent,allocation,retry)) { continue; }
                Decision result=prepareProducer(producer,runs,retry.consumables());
                if (result != null && result.unmet != null) {
                    result=retryReservation(parent,times,retry,producer,runs,retryWithheld,result);
                }
                if (result == null) { return null; }
            }
            return initial;
        }

        private boolean canReplenishReleasedInputs(WorkbenchSelection recipe,SerialCraftIngredients.Allocation original,
                SerialCraftIngredients.Allocation retry) {
            for (int cell=0;cell<recipe.grid.size();cell++) {
                if (retry.missingAt(cell)<=original.missingAt(cell)) { continue; }
                // 父格已绑定的唯一工作台上游可补回现货，外层仍须完整证明其底料与次数。
                List<ExecutionPlan.Node> producers=linkedProducers(recipe,recipe.grid.get(cell));
                if (producers.size()!=1 || !recipes.containsKey(producers.get(0).id)) { return false; }
            }
            return true;
        }

        private Decision firstAction(WorkbenchSelection recipe,SerialCraftIngredients.Allocation allocation) {
            int[] left = new int[bag.size()];
            for (int slot=0;slot<left.length;slot++) { left[slot]=bag.get(slot).count; }
            List<Integer> grid = new ArrayList<>(Collections.nCopies(recipe.grid.size(),-1));
            List<String> preferred=backpack==null?null:allocation.firstItemsFromBackpack(backpack);
            Map<String,Long> pickups=new LinkedHashMap<>();
            for (int cell=0;cell<grid.size();cell++) {
                String identity=preferred==null?allocation.firstItem(cell):preferred.get(cell);
                if (identity == null) { continue; }
                for (int slot=0;slot<left.length;slot++) {
                    if (left[slot]>0 && identity.equals(bag.get(slot).item)) {
                        left[slot]--;
                        grid.set(cell,slot);
                        break;
                    }
                }
                if (grid.get(cell)<0) {
                    if(backpack==null){throw new IllegalStateException("合成计划的首次九格缺少真实背包物品");}
                    pickups.merge(identity,1L,Math::addExact);
                }
            }
            return Decision.craft(recipe,grid,pickups);
        }

        private void reserve(Map<String,Long> held) {
            held.forEach((item,count) -> stock.compute(item,(key,available) ->
                    available.equals(count) ? null : Math.subtractExact(available,count)));
        }

    }
}
