package org.betterautosteve.task;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 在单个配方组的具体输入槽间一次分配现货，不把候选来源当作搬运授权。 */
public final class SlotCandidateAllocator {
    private static final long MAX_WORK = 2097152;

    private SlotCandidateAllocator() { }

    public static final class Result {
        public final Map<String,Map<String,Long>> runsBySlot;
        public final Map<String,Long> missingRuns;
        /** 键带 i:/f: 前缀，流体 mB 与物品件数始终分开。 */
        public final Map<String,Long> consumedItems, consumedFluids, reservedItems, reservedFluids;
        public final Map<String,Long> remainingItems, remainingFluids;
        public final long workUnits;

        private Result(Map<String,Map<String,Long>> runsBySlot, Map<String,Long> missingRuns,
                Map<String,Long> consumedItems, Map<String,Long> consumedFluids,
                Map<String,Long> reservedItems, Map<String,Long> reservedFluids,
                Map<String,Long> remainingItems, Map<String,Long> remainingFluids, long workUnits) {
            Map<String,Map<String,Long>> frozen = new LinkedHashMap<>();
            runsBySlot.forEach((slot, uses) -> frozen.put(slot,
                    Collections.unmodifiableMap(new LinkedHashMap<>(uses))));
            this.runsBySlot = Collections.unmodifiableMap(frozen);
            this.missingRuns = Collections.unmodifiableMap(new LinkedHashMap<>(missingRuns));
            this.consumedItems = immutable(consumedItems);
            this.consumedFluids = immutable(consumedFluids);
            this.reservedItems = immutable(reservedItems);
            this.reservedFluids = immutable(reservedFluids);
            this.remainingItems = immutable(remainingItems);
            this.remainingFluids = immutable(remainingFluids);
            this.workUnits = workUnits;
        }

        private static Map<String,Long> immutable(Map<String,Long> values) {
            return Collections.unmodifiableMap(new LinkedHashMap<>(values));
        }

        public long runs(String routeNodeId, String identity) {
            return runsBySlot.getOrDefault(routeNodeId, Collections.emptyMap()).getOrDefault(identity, 0L);
        }

        public long missingRuns(String routeNodeId) { return missingRuns.getOrDefault(routeNodeId, 0L); }
    }

    /** 每槽候选按保存顺序试算，先按候选数保留窄槽，再按 routeNodeId 稳定排序。 */
    public static Result allocate(List<SerialRecipeConfiguration.SlotCandidates> slots,
            Map<String,Long> requestedRuns, Map<String,Long> itemStock, Map<String,Long> fluidStock, long workBudget) {
        if (slots == null || slots.size() > 512 || requestedRuns == null || requestedRuns.size() > slots.size()
                || workBudget < 1 || workBudget > MAX_WORK) {
            throw new IllegalArgumentException("槽候选库存分配规模或工作预算无效");
        }
        Map<String,Long> items = checkedStock(itemStock), fluids = checkedStock(fluidStock);
        List<SerialRecipeConfiguration.SlotCandidates> ordered = new ArrayList<>(slots);
        Set<String> nodeIds = new HashSet<>(), physicalSlots = new HashSet<>();
        Integer recipeNodeId = null;
        for (SerialRecipeConfiguration.SlotCandidates slot : ordered) {
            if (slot == null || !slot.input || !nodeIds.add(slot.routeNodeId)) {
                throw new IllegalArgumentException("全局分配只接受唯一的输入路线节点");
            }
            if (recipeNodeId == null) { recipeNodeId = slot.recipeNodeId; }
            else if (recipeNodeId != slot.recipeNodeId) {
                throw new IllegalArgumentException("单配方槽位分配不能混合不同配方节点");
            }
            String physical = slot.fluid ? "fluid:" + slot.fluidAddress.physicalOwnerId() + ":" + slot.fluidAddress.side
                    : "item:" + slot.item.physicalSlotId();
            if (!physicalSlots.add(physical)) {
                throw new IllegalArgumentException("同一配方的全局候选分配含重复物理输入槽");
            }
        }
        for (Map.Entry<String,Long> entry : requestedRuns.entrySet()) {
            TaskConfiguration.text(entry.getKey());
            if (!nodeIds.contains(entry.getKey()) || entry.getValue() == null || entry.getValue() < 0) {
                throw new IllegalArgumentException("槽候选需求未绑定输入节点或次数无效");
            }
        }
        ordered.sort(Comparator.comparingInt((SerialRecipeConfiguration.SlotCandidates slot) -> slot.candidates.size())
                .thenComparing(slot -> slot.routeNodeId));
        List<Demand> demands = new ArrayList<>();
        long totalRuns = 0;
        for (SerialRecipeConfiguration.SlotCandidates slot : ordered) {
            long runs = requestedRuns.getOrDefault(slot.routeNodeId, 0L);
            totalRuns = Math.addExact(totalRuns, runs);
            demands.add(new Demand(slot, runs));
        }
        Search search = new Search(demands, items, fluids, workBudget, totalRuns);
        search.assignDemand(0, 0);
        if (search.best == null) { throw new IllegalArgumentException("候选库存分配未产生结果"); }
        return search.result();
    }

    private static Map<String,Long> checkedStock(Map<String,Long> stock) {
        if (stock == null || stock.size() > 16384) { throw new IllegalArgumentException("候选库存缺失或规模超限"); }
        Map<String,Long> copy = new LinkedHashMap<>();
        stock.forEach((identity, count) -> {
            TaskConfiguration.text(identity);
            if (count == null || count < 0) { throw new IllegalArgumentException("候选库存数量无效"); }
            copy.put(identity, count);
        });
        return copy;
    }

    private static final class Demand {
        final SerialRecipeConfiguration.SlotCandidates slot;
        final long runs;
        Demand(SerialRecipeConfiguration.SlotCandidates slot, long runs) { this.slot = slot; this.runs = runs; }
    }

    private static final class Search {
        final List<Demand> demands;
        final Map<String,Long> originalItems, originalFluids, available;
        final Map<String,Map<String,Long>> current = new LinkedHashMap<>();
        final Map<String,Integer> lastDemand = new LinkedHashMap<>();
        final long[] remainingRuns;
        final long budget, totalRuns;
        Map<String,Map<String,Long>> best;
        long bestCovered = -1, work;
        boolean complete;

        Search(List<Demand> demands, Map<String,Long> items, Map<String,Long> fluids, long budget, long totalRuns) {
            this.demands = demands;
            this.originalItems = items;
            this.originalFluids = fluids;
            this.available = new LinkedHashMap<>();
            items.forEach((identity, count) -> available.put(resource(false, identity), count));
            fluids.forEach((identity, count) -> available.put(resource(true, identity), count));
            this.budget = budget;
            this.totalRuns = totalRuns;
            this.remainingRuns = new long[demands.size() + 1];
            for (int index = demands.size() - 1; index >= 0; index--) {
                Demand demand = demands.get(index);
                remainingRuns[index] = Math.addExact(remainingRuns[index + 1], demand.runs);
                if (demand.runs == 0) { continue; }
                for (SerialRecipeConfiguration.Candidate candidate : demand.slot.candidates) {
                    lastDemand.putIfAbsent(resource(candidate.fluid, candidate.identity), index);
                }
            }
        }

        void assignDemand(int demandIndex, long covered) {
            step();
            if (complete || covered + remainingRuns[demandIndex] < bestCovered) { return; }
            if (demandIndex == demands.size()) {
                save(covered);
                return;
            }
            Demand demand = demands.get(demandIndex);
            if (demand.runs == 0 || demand.slot.candidates.isEmpty()) {
                current.put(demand.slot.routeNodeId, Collections.emptyMap());
                assignDemand(demandIndex + 1, covered);
                current.remove(demand.slot.routeNodeId);
                return;
            }
            current.put(demand.slot.routeNodeId, new LinkedHashMap<>());
            assignCandidate(demandIndex, 0, demand.runs, covered);
            current.remove(demand.slot.routeNodeId);
        }

        void assignCandidate(int demandIndex, int candidateIndex, long remaining, long covered) {
            step();
            if (complete) { return; }
            Demand demand = demands.get(demandIndex);
            Map<String,Long> use = current.get(demand.slot.routeNodeId);
            if (remaining == 0 || candidateIndex == demand.slot.candidates.size()) {
                assignDemand(demandIndex + 1, covered);
                return;
            }
            SerialRecipeConfiguration.Candidate candidate = demand.slot.candidates.get(candidateIndex);
            String key = resource(candidate.fluid, candidate.identity);
            long stock = available.getOrDefault(key, 0L);
            long maximum = candidate.consumed ? Math.min(remaining, stock / candidate.amount)
                    : stock >= candidate.amount ? remaining : 0;
            // 后续槽不再使用此资源时，少分只会浪费现货或占用其它候选，无法提高总覆盖数。
            long minimum = lastDemand.get(key) == demandIndex ? maximum : 0;
            for (long count = maximum; count >= minimum; count--) {
                step();
                long reserved = candidate.consumed ? Math.multiplyExact(count, candidate.amount)
                        : count == 0 ? 0 : candidate.amount;
                if (reserved > 0) { available.put(key, stock - reserved); }
                if (count > 0) { use.put(candidate.identity, count); }
                assignCandidate(demandIndex, candidateIndex + 1, remaining - count, covered + count);
                if (count > 0) { use.remove(candidate.identity); }
                if (reserved > 0) { available.put(key, stock); }
                if (complete) { return; }
            }
        }

        void save(long covered) {
            if (covered > bestCovered) {
                bestCovered = covered;
                best = copy(current);
                if (covered == totalRuns) { complete = true; }
            }
        }

        void step() {
            if (++work > budget) { throw new IllegalArgumentException("全局槽候选库存分配超过工作预算 " + budget); }
        }

        Map<String,Map<String,Long>> copy(Map<String,Map<String,Long>> source) {
            Map<String,Map<String,Long>> result = new LinkedHashMap<>();
            for (Demand demand : demands) {
                result.put(demand.slot.routeNodeId,
                        new LinkedHashMap<>(source.getOrDefault(demand.slot.routeNodeId, Collections.emptyMap())));
            }
            return result;
        }

        Result result() {
            Map<String,Long> missing = new LinkedHashMap<>();
            Map<String,Long> consumedItems = new LinkedHashMap<>(), consumedFluids = new LinkedHashMap<>();
            Map<String,Long> reservedItems = new LinkedHashMap<>(), reservedFluids = new LinkedHashMap<>();
            Map<String,Long> remainingItems = new LinkedHashMap<>(originalItems), remainingFluids = new LinkedHashMap<>(originalFluids);
            for (Demand demand : demands) {
                Map<String,Long> uses = best.get(demand.slot.routeNodeId);
                long assigned = 0;
                for (SerialRecipeConfiguration.Candidate candidate : demand.slot.candidates) {
                    long count = uses.getOrDefault(candidate.identity, 0L);
                    assigned = Math.addExact(assigned, count);
                    if (count == 0) { continue; }
                    long amount = candidate.consumed ? Math.multiplyExact(count, candidate.amount) : candidate.amount;
                    Map<String,Long> reserved = candidate.fluid ? reservedFluids : reservedItems;
                    reserved.merge(resource(candidate.fluid, candidate.identity), amount, Math::addExact);
                    if (candidate.consumed) {
                        Map<String,Long> consumed = candidate.fluid ? consumedFluids : consumedItems;
                        Map<String,Long> remaining = candidate.fluid ? remainingFluids : remainingItems;
                        consumed.merge(resource(candidate.fluid, candidate.identity), amount, Math::addExact);
                        remaining.compute(candidate.identity, (identity, stock) -> stock - amount);
                    }
                }
                if (demand.runs > assigned) { missing.put(demand.slot.routeNodeId, demand.runs - assigned); }
            }
            return new Result(best, missing, consumedItems, consumedFluids, reservedItems, reservedFluids,
                    remainingItems, remainingFluids, work);
        }
    }

    private static String resource(boolean fluid, String identity) { return (fluid ? "f:" : "i:") + identity; }
}
