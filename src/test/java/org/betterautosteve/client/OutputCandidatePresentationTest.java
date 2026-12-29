package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 配置详情只读列出 NEI 已核验的主产物和副产物，不改变授权。 */
public final class OutputCandidatePresentationTest {
    public static void main(String[] args) {
        Map<String, Long> items = new LinkedHashMap<String, Long>();
        items.put("minecraft:iron_ingot:0:null", 1L);
        items.put("minecraft:slag:0:null", 4L);
        Map<String, Long> fluids = Collections.singletonMap("5:steam:null", 1000L);
        ExecutionPlan.Node itemNode = node("minecraft:iron_ingot:0:null", ExecutionPlan.OutputKind.ITEM_COUNT, items, fluids);
        List<String> itemLines = lines(itemNode);
        check(itemLines.size() == 3, "物品主产物和物品/流体副产物均显示");
        check(itemLines.get(0).startsWith("已选择 物品产物") && itemLines.get(0).contains("×1"), "主物品默认显示已选择及每份数量");
        check(itemLines.get(1).startsWith("未选择 物品产物") && itemLines.get(1).contains("×4"), "物品副产物默认未选择及每份数量");
        check(itemLines.get(2).startsWith("未选择 流体产物") && itemLines.get(2).contains("1000 mB"), "流体副产物默认未选择及每份数量");

        Map<String, Long> fluidOutputs = new LinkedHashMap<String, Long>();
        fluidOutputs.put("5:steam:null", 1000L);
        fluidOutputs.put("5:distilled_water:null", 250L);
        ExecutionPlan.Node fluidNode = node("5:steam:null", ExecutionPlan.OutputKind.FLUID_MB,
                Collections.singletonMap("minecraft:slag:0:null", 2L), fluidOutputs);
        List<String> fluidLines = lines(fluidNode);
        check(fluidLines.size() == 3, "流体主产物和物品/流体副产物均显示");
        check(fluidLines.get(0).startsWith("未选择 物品产物"), "流体节点中的物品副产物仍显示");
        check(fluidLines.get(1).startsWith("已选择 流体产物") && fluidLines.get(1).contains("1000 mB"), "主流体默认显示已选择及每份数量");
        check(fluidLines.get(2).startsWith("未选择 流体产物") && fluidLines.get(2).contains("250 mB"), "流体副产物默认未选择及每份数量");
        System.out.println("OutputCandidatePresentationTest: 8 checks");
    }

    private static List<String> lines(ExecutionPlan.Node node) {
        List<String> lines = new java.util.ArrayList<String>();
        Map<Integer, String> icons = new LinkedHashMap<Integer, String>();
        ConfigurationClient.appendOutputCandidateLines(lines, icons, node);
        check(icons.size() == lines.size(), "每个产物行有对应身份图标");
        return lines;
    }

    private static ExecutionPlan.Node node(String output, ExecutionPlan.OutputKind kind,
            Map<String, Long> outputItems, Map<String, Long> outputFluids) {
        return new ExecutionPlan.Node(0, "presentation", output, 1, kind == ExecutionPlan.OutputKind.FLUID_MB ? 1000 : 1,
                Collections.<String, Long>emptyMap(), Collections.<String, Long>emptyMap(),
                Collections.<String, Long>emptyMap(), Collections.<Integer>emptyList(), true, kind, true,
                Collections.<String, Long>emptyMap(), kind == ExecutionPlan.OutputKind.FLUID_MB ? 1000 : 1, false,
                Collections.<String, List<String>>emptyMap(), Collections.<String, Map<String, Long>>emptyMap(),
                Collections.singletonList(output), Collections.<String, List<String>>emptyMap(),
                Collections.<String, List<String>>emptyMap(), Collections.<String, Map<String, Long>>emptyMap(),
                outputItems, outputFluids);
    }

    private static void check(boolean value, String reason) {
        if (!value) { throw new AssertionError(reason); }
    }
}
