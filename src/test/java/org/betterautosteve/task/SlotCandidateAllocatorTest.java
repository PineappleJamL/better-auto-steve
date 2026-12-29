package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 全局候选分配须保留物理槽边界、单位、用量和确定顺序。 */
public final class SlotCandidateAllocatorTest {
    private static final TaskConfiguration.Endpoint ITEM_A = TaskConfiguration.Endpoint.inventory(
            "world", 0, 1, 4, 0, 8, 1, 1);
    private static final TaskConfiguration.Endpoint ITEM_B = TaskConfiguration.Endpoint.inventory(
            "world", 0, 1, 4, 0, 8, 2, 1);
    private static final GenericFluidPort.Address FLUID = new GenericFluidPort.Address("world", 0, 1, 4, 0, 3);
    private static int checks;

    public static void main(String[] args) {
        reservesScarceIdentityForNarrowSlotIndependentOfInputOrder();
        prefersSelectedCandidateAndFallsBackWithinItsSlot();
        distributesRunsAcrossOrderedCandidatesWithinOneSlot();
        independentShortageDoesNotEnumerateUnusedStock();
        sharedCandidateCanBeSplitAcrossFlexibleSlots();
        tracksCandidateAmountsAndFluidUnitsSeparately();
        reservesReusableStockWithoutConsumingItTwice();
        rejectsSearchBudgetExhaustion();
        rejectsDuplicatePhysicalSlots();
        rejectsMixedRecipeScopes();
        System.out.println("SlotCandidateAllocatorTest: " + checks + " checks passed");
    }

    private static void reservesScarceIdentityForNarrowSlotIndependentOfInputOrder() {
        SerialRecipeConfiguration.SlotCandidates flexible = itemSlot("flexible", ITEM_A,
                candidate("A", 1, true), candidate("B", 1, true));
        SerialRecipeConfiguration.SlotCandidates narrow = itemSlot("narrow", ITEM_B,
                candidate("A", 1, true));
        Map<String,Long> inventory = amounts("A", 1L, "B", 1L);

        SlotCandidateAllocator.Result forward = allocate(Arrays.asList(flexible, narrow),
                amounts("flexible", 1L, "narrow", 1L), inventory, Collections.emptyMap());
        SlotCandidateAllocator.Result reverse = allocate(Arrays.asList(narrow, flexible),
                amounts("narrow", 1L, "flexible", 1L), inventory, Collections.emptyMap());

        check(forward.runs("flexible", "B") == 1 && forward.runs("narrow", "A") == 1,
                "先给窄槽保留 A，再将宽槽分配到 B");
        check(reverse.runs("flexible", "B") == 1 && reverse.runs("narrow", "A") == 1,
                "反转输入槽遍历顺序仍得到相同分配");
        check(forward.missingRuns("flexible") == 0 && forward.missingRuns("narrow") == 0
                        && forward.consumedItems.equals(amounts("i:A", 1L, "i:B", 1L)),
                "所有需求仅扣减一次，且库存精确耗尽");

        SlotCandidateAllocator.Result scarce = allocate(Arrays.asList(flexible, narrow),
                amounts("flexible", 1L, "narrow", 1L), amounts("A", 1L), Collections.emptyMap());
        SlotCandidateAllocator.Result scarceReverse = allocate(Arrays.asList(narrow, flexible),
                amounts("narrow", 1L, "flexible", 1L), amounts("A", 1L), Collections.emptyMap());
        check(scarce.runs("narrow", "A") == 1 && scarce.missingRuns("flexible") == 1,
                "唯一库存身份先留给候选集合更窄的槽");
        check(scarceReverse.runs("narrow", "A") == 1 && scarceReverse.missingRuns("flexible") == 1,
                "候选不足时的窄槽优先结果也与传入顺序无关");
    }

    private static void prefersSelectedCandidateAndFallsBackWithinItsSlot() {
        SerialRecipeConfiguration.SlotCandidates slot = itemSlot("input", ITEM_A,
                candidate("A", 1, true), candidate("B", 1, true));
        SlotCandidateAllocator.Result preferred = allocate(Collections.singletonList(slot),
                amounts("input", 1L), amounts("A", 1L, "B", 1L), Collections.emptyMap());
        check(preferred.runs("input", "A") == 1 && preferred.remainingItems.get("B") == 1,
                "首选身份现货优先于同槽替代身份现货");

        SlotCandidateAllocator.Result fallback = allocate(Collections.singletonList(slot),
                amounts("input", 1L), amounts("B", 1L), Collections.emptyMap());
        check(fallback.runs("input", "B") == 1 && fallback.missingRuns("input") == 0,
                "首选缺货时回退到该槽下一候选");
    }

    private static void distributesRunsAcrossOrderedCandidatesWithinOneSlot() {
        SerialRecipeConfiguration.SlotCandidates slot = itemSlot("input", ITEM_A,
                candidate("A", 1, true), candidate("B", 1, true));
        SlotCandidateAllocator.Result result = allocate(Collections.singletonList(slot),
                amounts("input", 2L), amounts("A", 1L, "B", 1L), Collections.emptyMap());
        check(result.runs("input", "A") == 1 && result.runs("input", "B") == 1
                        && result.missingRuns("input") == 0,
                "同槽按候选顺序用 A、B 分别满足两个完整 run");
        check(result.consumedItems.equals(amounts("i:A", 1L, "i:B", 1L))
                        && result.remainingItems.getOrDefault("A", 0L) == 0L
                        && result.remainingItems.getOrDefault("B", 0L) == 0L,
                "多身份同槽分配各自扣减库存且不重用");
    }

    private static void independentShortageDoesNotEnumerateUnusedStock() {
        List<SerialRecipeConfiguration.SlotCandidates> slots = Arrays.asList(
                itemSlot("s0", ITEM_A, candidate("A", 1, true)),
                itemSlot("s1", ITEM_B, candidate("B", 1, true)),
                itemSlot("s2", TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 3, 1),
                        candidate("C", 1, true)),
                itemSlot("s3", TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 4, 1),
                        candidate("D", 1, true)));
        SlotCandidateAllocator.Result result = allocate(slots, amounts("s0", 64L, "s1", 64L, "s2", 64L, "s3", 64L),
                amounts("A", 64L, "B", 64L, "C", 64L), Collections.emptyMap());
        check(result.missingRuns.equals(amounts("s3", 64L))
                        && result.consumedItems.equals(amounts("i:A", 64L, "i:B", 64L, "i:C", 64L)),
                "四槽各需 64 批时只报告真正缺料的独立槽");
        check(result.workUnits < 64, "独占库存的分配不应逐一试算少分的批数");
    }

    private static void sharedCandidateCanBeSplitAcrossFlexibleSlots() {
        SlotCandidateAllocator.Result result = allocate(Arrays.asList(
                itemSlot("a", ITEM_A, candidate("A", 1, true), candidate("B", 1, true)),
                itemSlot("b", ITEM_B, candidate("A", 1, true), candidate("C", 1, true))),
                amounts("a", 2L, "b", 2L), amounts("A", 2L, "B", 1L, "C", 1L), Collections.emptyMap());
        check(result.missingRuns.isEmpty() && result.runs("a", "A") == 1 && result.runs("a", "B") == 1
                        && result.runs("b", "A") == 1 && result.runs("b", "C") == 1,
                "后续槽仍需要 A 时须保留回溯，两个槽各用一份 A 才能同时满足");
    }

    private static void tracksCandidateAmountsAndFluidUnitsSeparately() {
        SerialRecipeConfiguration.SlotCandidates item = itemSlot("item", ITEM_A,
                candidate("water", 2, true));
        SerialRecipeConfiguration.SlotCandidates fluid = new SerialRecipeConfiguration.SlotCandidates(
                0, "fluid", true, true, null, FLUID,
                Collections.singletonList(new SerialRecipeConfiguration.Candidate(true, "water", 750, "PLAYER", true)));
        SlotCandidateAllocator.Result mixed = allocate(Arrays.asList(item, fluid),
                amounts("item", 1L, "fluid", 1L), amounts("water", 2L), amounts("water", 750L));
        check(mixed.runs("item", "water") == 1 && mixed.runs("fluid", "water") == 1,
                "物品和流体同名身份分别按各自单位分配");
        check(mixed.consumedItems.get("i:water") == 2 && mixed.consumedFluids.get("f:water") == 750,
                "候选每批用量分别扣减准确");
    }

    private static void reservesReusableStockWithoutConsumingItTwice() {
        SerialRecipeConfiguration.SlotCandidates first = itemSlot("first", ITEM_A,
                candidate("mold", 1, false));
        SerialRecipeConfiguration.SlotCandidates second = itemSlot("second", ITEM_B,
                candidate("mold", 1, false));
        SlotCandidateAllocator.Result result = allocate(Arrays.asList(first, second),
                amounts("first", 1L, "second", 1L), amounts("mold", 1L), Collections.emptyMap());
        check(result.runs("first", "mold") + result.runs("second", "mold") == 1,
                "单个可重复使用实物不能同时满足两个物理槽");
        check(result.consumedItems.isEmpty() && result.reservedItems.get("i:mold") == 1,
                "可重复使用实物只预留一次，不计为消耗");
    }

    private static void rejectsSearchBudgetExhaustion() {
        SerialRecipeConfiguration.SlotCandidates slot = itemSlot("input", ITEM_A,
                candidate("A", 1, true));
        try {
            SlotCandidateAllocator.allocate(Collections.singletonList(slot), amounts("input", 1L),
                    amounts("A", 1L), Collections.emptyMap(), 1);
            throw new AssertionError("搜索预算耗尽必须明确拒绝");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("工作预算"), "预算耗尽返回有界搜索错误");
        }
    }

    private static void rejectsDuplicatePhysicalSlots() {
        SerialRecipeConfiguration.SlotCandidates first = itemSlot("first", ITEM_A,
                candidate("A", 1, true));
        SerialRecipeConfiguration.SlotCandidates duplicate = itemSlot("duplicate", ITEM_A,
                candidate("B", 1, true));
        expectInvalid(() -> SlotCandidateAllocator.allocate(Arrays.asList(first, duplicate),
                amounts("first", 1L, "duplicate", 1L), amounts("A", 1L, "B", 1L),
                Collections.emptyMap(), 200000), "同一物理槽不能形成两个独立库存需求");
    }

    private static void rejectsMixedRecipeScopes() {
        SerialRecipeConfiguration.SlotCandidates first = new SerialRecipeConfiguration.SlotCandidates(
                0, "first", true, false, ITEM_A, null,
                Collections.singletonList(candidate("A", 1, true)));
        SerialRecipeConfiguration.SlotCandidates second = new SerialRecipeConfiguration.SlotCandidates(
                1, "second", true, false, ITEM_A, null,
                Collections.singletonList(candidate("A", 1, true)));
        expectInvalid(() -> allocate(Arrays.asList(first, second),
                amounts("first", 1L, "second", 1L), amounts("A", 2L), Collections.emptyMap()),
                "单配方分配入口不得混淆不同配方节点的串行复用关系");
    }

    private static SlotCandidateAllocator.Result allocate(List<SerialRecipeConfiguration.SlotCandidates> slots,
            Map<String,Long> demand, Map<String,Long> items, Map<String,Long> fluids) {
        return SlotCandidateAllocator.allocate(slots, demand, items, fluids, 200000);
    }

    private static SerialRecipeConfiguration.SlotCandidates itemSlot(String id,
            TaskConfiguration.Endpoint endpoint, SerialRecipeConfiguration.Candidate... candidates) {
        return new SerialRecipeConfiguration.SlotCandidates(0, id, true, false, endpoint, null,
                Arrays.asList(candidates));
    }

    private static SerialRecipeConfiguration.Candidate candidate(String identity, long amount, boolean consumed) {
        return new SerialRecipeConfiguration.Candidate(false, identity, amount, "PLAYER", consumed);
    }

    private static Map<String,Long> amounts(Object... values) {
        Map<String,Long> result = new LinkedHashMap<>();
        for (int index = 0; index < values.length; index += 2) {
            result.put((String) values[index], (Long) values[index + 1]);
        }
        return result;
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
        checks++;
    }

    private static void expectInvalid(Runnable action, String message) {
        try {
            action.run();
            throw new AssertionError(message);
        } catch (IllegalArgumentException expected) {
            checks++;
        }
    }
}
