package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Collections;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MachineInputConfigurationTest {
    private static int checks;
    private MachineInputConfigurationTest() {}

    public static void main(String[] args) {
        ExecutionPlan plan = plan(3, 10);
        MachineInputConfiguration empty = MachineInputConfiguration.empty(plan, 0);
        MachineInputConfiguration single = empty.assign(4, "iron");
        check(single.actualQuantity(4) == 10 && empty.materials.isEmpty(), "单槽建议按单次10而非任务总量30");
        MachineInputConfiguration pair = single.assign(8, "iron");
        check(pair.actualQuantity(4) == 5 && pair.actualQuantity(8) == 5, "同料双输入槽应自动均分5/5");
        MachineInputConfiguration under = pair.quantity(4, 3).quantity(8, 4);
        check(under.quantities(1).get("iron") == 7L && under.quantities(3).get("iron") == 21L,
                "手改欠量按实际7投料而非自动补齐10");
        MachineInputConfiguration over = pair.quantity(4, 6).quantity(8, 6);
        check(over.quantities(1).get("iron") == 12L && over.quantities(3).get("iron") == 36L,
                "手改超量按实际12投料而非强制匹配配方");
        check(plan.steps.get(0).node.target == 3 && plan.steps.get(0).node.inputsPerRun.get("iron") == 10L,
                "手改投料不修改树目标与配方建议");
        check(under.quantity(4, 0).actualQuantity(4) == 0, "允许显式零投料");
        reject(() -> empty.assign(0, "output"));
        reject(() -> empty.assign(-1, "iron"));
        reject(() -> empty.assign(4096, "iron"));
        reject(() -> single.quantity(4, -1));
        reject(() -> single.quantity(5, 1));
        reject(() -> MachineInputConfiguration.empty(plan, 1));
        reject(() -> single.quantity(4, Long.MAX_VALUE).quantities(2));
        check(MachineInputConfiguration.empty(plan(1, 11), 0).assign(8, "iron").assign(4, "iron").actualQuantity(4) == 6,
                "余数依物理槽号而非点击顺序分配");
        MachineInputConfiguration mixed = pair.assign(2, "copper");
        check(mixed.actualQuantity(2) == 3 && mixed.actualQuantity(4) == 5,
                "多种材料分别按其配方需求分组");
        MachineInputConfiguration changed = under.assign(1, "iron");
        check(changed.actualQuantity(4) == 3 && changed.actualQuantity(8) == 4 && changed.actualQuantity(1) == 4,
                "增槽重算自动量，保留已有手动不足或超量");
        check(changed.suggestedQuantity(4) == 3 && changed.suggestedQuantity(8) == 3,
                "建议与实际覆盖独立");
        check(under.remove(8).actualQuantity(4) == 3 && pair.remove(8).actualQuantity(4) == 10,
                "删槽保留手改并重算其它自动槽");
        check(under.automatic(4).actualQuantity(4) == 5 && under.actualQuantity(4) == 3,
                "只有显式恢复自动才撤销覆盖，旧配置不变");
        check(under.assign(4, "copper").actualQuantity(4) == 3 && !under.assign(4, "copper").manualQuantities.containsKey(4),
                "改选材料清除属于旧材料的手动值");
        check(under.assign(4, "iron").actualQuantity(4) == 3,
                "重复选择相同材料不清除手动量");
        MachineInputConfiguration small = MachineInputConfiguration.empty(plan(1, 1), 0).assign(5, "iron").assign(9, "iron");
        check(small.actualQuantity(5) == 1 && small.actualQuantity(9) == 0, "需求少于槽数不虚增投料");
        check(pair.quantity(4, 0).quantity(8, 0).quantities(1).isEmpty() && pair.quantities(0).isEmpty(),
                "零量不请求取料");
        reject(() -> pair.quantity(4, Long.MAX_VALUE));
        reject(() -> pair.quantities(-1));
        reject(() -> empty.assign(0, null));
        try { pair.materials.clear(); throw new AssertionError("材料表可变"); }
        catch (UnsupportedOperationException expected) { checks++; }
        try { under.manualQuantities.clear(); throw new AssertionError("手动量可变"); }
        catch (UnsupportedOperationException expected) { checks++; }
        try { pair.quantities(1).clear(); throw new AssertionError("实际需求可变"); }
        catch (UnsupportedOperationException expected) { checks++; }
        MachineInputConfiguration maximum = empty;
        for (int i = 0; i < 256; i++) { maximum = maximum.assign(i, "iron"); }
        check(maximum.materials.size() == 256 && maximum.quantities(1).get("iron") == 10L,
                "有界槽清单不改变建议总数");
        MachineInputConfiguration full = maximum;
        reject(() -> full.assign(256, "iron"));
        MachineInputConfiguration restored = MachineInputConfiguration.fromData(plan, under.quantity(4, 0).toData());
        check(restored.actualQuantity(4) == 0 && restored.actualQuantity(8) == 4 && restored.manualQuantities.containsKey(4),
                "保存恢复区分显式0与自动null，不丢手改");
        check(MachineInputConfiguration.fromData(plan, pair.toData()).manualQuantities.isEmpty(), "恢复自动量不变成手动");
        reject(() -> MachineInputConfiguration.fromData(plan(2, 10), pair.toData()));
        reject(() -> MachineInputConfiguration.fromData(plan(3, 9), pair.toData()));
        Map<String, Object> data = new LinkedHashMap<String, Object>(pair.toData());
        data.put("unknown", true);
        reject(() -> MachineInputConfiguration.fromData(plan, data));
        Map<String, Object> duplicate = withSlots(pair, Arrays.asList(slot(4L, "iron", null), slot(4L, "iron", 2L)));
        reject(() -> MachineInputConfiguration.fromData(plan, duplicate));
        reject(() -> MachineInputConfiguration.fromData(plan, withSlots(pair, Collections.singletonList(slot(1L, "output", 2L)))));
        reject(() -> MachineInputConfiguration.fromData(plan, withSlots(pair, Collections.singletonList(slot(1L, "iron", -1L)))));
        reject(() -> MachineInputConfiguration.fromData(plan, withSlots(pair, Collections.singletonList(slot(1L, "iron", 2.0)))));
        reject(() -> MachineInputConfiguration.fromData(plan, withSlots(pair, Collections.singletonList(slot(1L, "iron", "2")))));
        reject(() -> MachineInputConfiguration.fromData(plan, withSlots(pair, Collections.singletonList(slot(1.0, "iron", 2L)))));
        reject(() -> MachineInputConfiguration.fromData(plan, withSlots(pair, Collections.singletonList(slot(4096L, "iron", 2L)))));
        Map<String, Object> overflow = withSlots(pair, Arrays.asList(slot(4L, "iron", Long.MAX_VALUE), slot(8L, "iron", 1L)));
        reject(() -> MachineInputConfiguration.fromData(plan, overflow));
        List<Object> reversed = new ArrayList<Object>();
        reversed.add(slot(8L, "iron", 4L)); reversed.add(slot(4L, "iron", 3L));
        check(MachineInputConfiguration.fromData(plan, withSlots(pair, reversed)).toData().equals(under.toData()),
                "反序列化按物理槽排序，手动覆盖仍绑定原槽");
        System.out.println("MachineInputConfigurationTest: " + checks + " checks passed");
    }

    private static ExecutionPlan plan(long target, long iron) {
        Map<String, Long> inputs = new LinkedHashMap<String, Long>();
        inputs.put("iron", iron); inputs.put("copper", 3L);
        ExecutionPlan.Node node = new ExecutionPlan.Node(0, "recipe", "output", target, 1,
                inputs, Collections.<String, Long>emptyMap(), Collections.<Integer>emptyList(), true);
        return ExecutionPlan.compile("snapshot", Collections.singletonList(node), Collections.singletonList(0));
    }
    private static Map<String, Object> slot(Object index, String item, Object quantity) {
        Map<String, Object> slot = new LinkedHashMap<String, Object>();
        slot.put("slot", index); slot.put("item", item); slot.put("manualQuantity", quantity);
        return slot;
    }
    private static Map<String, Object> withSlots(MachineInputConfiguration config, List<?> slots) {
        Map<String, Object> data = new LinkedHashMap<String, Object>(config.toData());
        data.put("slots", slots);
        return data;
    }
    private static void check(boolean value, String message) {
        if (!value) { throw new AssertionError(message); }
        checks++;
    }
    private static void reject(Runnable task) {
        try { task.run(); } catch (IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError("应拒绝无效输入配置");
    }
}
