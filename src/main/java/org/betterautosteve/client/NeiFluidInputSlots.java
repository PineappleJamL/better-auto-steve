package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 每个流体槽的候选保留各自的 mB。实际输入按流体总量匹配，重叠槽不能猜。 */
final class NeiFluidInputSlots {
    private final List<Map<String,Long>> slots = new ArrayList<>();
    private final Map<Map<String,Long>,Integer> occurrences = new HashMap<>();
    private boolean alternatives;

    void add(Map<String,Long> slot) {
        slots.add(slot);
        occurrences.merge(slot, 1, Integer::sum);
        alternatives |= slot.size() > 1;
    }

    boolean hasAlternatives() { return alternatives; }

    boolean same(NeiFluidInputSlots other) { return occurrences.equals(other.occurrences); }

    void verifySelection(Map<String,Long> selected) throws ReflectiveOperationException {
        Set<String> seen = new HashSet<>();
        if (selected.size() != slots.size()) {
            throw new ReflectiveOperationException("流体选择未逐一覆盖原生输入槽");
        }
        for (Map<String,Long> slot : slots) {
            int matches = 0;
            for (Map.Entry<String,Long> candidate : slot.entrySet()) {
                if (!seen.add(candidate.getKey())) {
                    throw new ReflectiveOperationException("多个流体输入槽共享候选，无法确认原生分配");
                }
                if (candidate.getValue().equals(selected.get(candidate.getKey()))) { matches++; }
            }
            if (matches != 1) {
                throw new ReflectiveOperationException("流体未匹配该原生输入槽的确切身份与mB");
            }
        }
    }
}
