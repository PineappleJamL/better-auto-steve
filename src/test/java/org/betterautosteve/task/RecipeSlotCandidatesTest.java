package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;

/** 逐槽候选必须保留各物理端点边界和候选原始顺序。 */
public final class RecipeSlotCandidatesTest {
    private static int checks;
    private static final String PLAYER = "123e4567-e89b-12d3-a456-426614174000";
    private static final TaskConfiguration.Endpoint ITEM_A = TaskConfiguration.Endpoint.inventory(
            "world", 0, 1, 4, 0, 8, 2, 1);
    private static final TaskConfiguration.Endpoint ITEM_B = TaskConfiguration.Endpoint.inventory(
            "world", 0, 1, 4, 0, 8, 3, 1);
    private static final GenericFluidPort.Address FLUID = new GenericFluidPort.Address("world", 0, 1, 4, 0, 3);

    public static void main(String[] args) throws Exception {
        roundTripKeepsPerSlotIdentityAmountUnitAndOrder();
        rejectsDuplicatePhysicalEndpoint();
        rejectsSlotCandidatesOutsideRecipeGroup();
        System.out.println("RecipeSlotCandidatesTest: " + checks + " checks passed");
    }

    private static void roundTripKeepsPerSlotIdentityAmountUnitAndOrder() throws Exception {
        SerialRoute.Node first = new SerialRoute.Node("input-a", SerialRoute.Kind.ITEM_INPUT,
                "iron", 2, ITEM_A, null);
        SerialRoute.Node second = new SerialRoute.Node("input-b", SerialRoute.Kind.ITEM_INPUT,
                "iron", 5, ITEM_B, null);
        SerialRoute.Node fluid = new SerialRoute.Node("fluid-input", SerialRoute.Kind.FLUID_INPUT,
                "5:water:null", 750, null, FLUID);
        SerialRoute.Node emptyOutput = new SerialRoute.Node("empty-output", SerialRoute.Kind.ITEM_OUTPUT,
                "product", 0, TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 4, 1), null);
        SerialRecipeConfiguration.Group group = new SerialRecipeConfiguration.Group(0, "recipe",
                Arrays.asList(first.id, second.id, fluid.id, emptyOutput.id), Collections.emptyMap());
        String longIdentity = identityOfLength(513);
        String largeFluidIdentity = identityOfLength(70000);
        SerialRecipeConfiguration configuration = new SerialRecipeConfiguration(
                Collections.singletonList(group), Arrays.asList(
                        slot(0, first, false, candidate(false, "iron", 2, "NEI", true),
                                candidate(false, longIdentity, 1, "PLAYER", true)),
                        slot(0, second, false, candidate(false, "iron", 5, "GT", true)),
                        slot(0, fluid, true, candidate(true, largeFluidIdentity, 750, "PLAYER", true),
                                candidate(true, "5:distilled:null", 250, "NEI", true)),
                        slot(0, emptyOutput, false)));
        SerialRoute route = new SerialRoute("world", PLAYER, 0, Arrays.asList(first, second, fluid, emptyOutput))
                .withRecipes(configuration);
        Path directory = Files.createTempDirectory(Paths.get("build"), "slot-candidates-");
        Path saved = SerialRouteStore.write(directory, plan(), route);
        try {
            String json = new String(Files.readAllBytes(saved), StandardCharsets.UTF_8);
            check(JsonParser.parseString(json).getAsJsonObject().get("schema").getAsInt() == 9,
                    "含槽候选路线使用 schema 9");
            SerialRoute restored = SerialRouteStore.read(directory, plan(), "world", PLAYER, 0);
            java.util.List<SerialRecipeConfiguration.SlotCandidates> slots = restored.recipes.slotCandidates;
            check(slots.size() == 4, "同身份不同物理槽分别保存");
            check(slots.get(0).candidates.get(0).amount == 2 && slots.get(1).candidates.get(0).amount == 5,
                    "同身份不同槽的每批数量不合并");
            check(!slots.get(0).candidates.get(0).fluid && slots.get(2).candidates.get(0).fluid,
                    "物品与流体候选单位分开保存");
            check(longIdentity.equals(slots.get(0).candidates.get(1).identity)
                    && "PLAYER".equals(slots.get(0).candidates.get(1).source)
                    && slots.get(0).candidates.get(1).consumed,
                    "513 字符候选身份、顺序、来源和消耗语义往返保留");
            check(slots.get(1).candidates.size() == 1 && slots.get(2).candidates.get(1).amount == 250,
                    "单候选和流体 mB 数量完整往返");
            check(largeFluidIdentity.equals(slots.get(2).candidates.get(0).identity),
                    "70,000 字符流体 NBT 身份完整往返");
            check(slots.get(3).candidates.isEmpty(), "暂未选择候选的输出槽允许保存为空集合");
        } finally {
            Files.deleteIfExists(saved);
            Files.deleteIfExists(directory);
        }
    }

    private static void rejectsDuplicatePhysicalEndpoint() {
        SerialRoute.Node first = new SerialRoute.Node("first", SerialRoute.Kind.ITEM_INPUT,
                "iron", 1, ITEM_A, null);
        SerialRoute.Node second = new SerialRoute.Node("second", SerialRoute.Kind.ITEM_INPUT,
                "copper", 1, ITEM_A, null);
        expectInvalid(() -> new SerialRecipeConfiguration(Collections.singletonList(
                new SerialRecipeConfiguration.Group(0, "recipe", Arrays.asList(first.id, second.id),
                        Collections.emptyMap())), Arrays.asList(
                slot(0, first, false, candidate(false, "iron", 1, "PLAYER", true)),
                slot(0, second, false, candidate(false, "copper", 1, "PLAYER", true)))),
                "同一物理槽不能被两个候选记录重复授权");
    }

    private static void rejectsSlotCandidatesOutsideRecipeGroup() {
        SerialRoute.Node input = new SerialRoute.Node("input", SerialRoute.Kind.ITEM_INPUT,
                "iron", 1, ITEM_A, null);
        SerialRecipeConfiguration configuration = new SerialRecipeConfiguration(Collections.singletonList(
                new SerialRecipeConfiguration.Group(0, "recipe", Collections.emptyList(), Collections.emptyMap())),
                Collections.singletonList(slot(0, input, false, candidate(false, "iron", 1, "PLAYER", true))));
        SerialRoute route = new SerialRoute("world", PLAYER, 0, Collections.singletonList(input))
                .withRecipes(configuration);
        expectInvalid(() -> configuration.verify(plan(), route), "槽候选须关联当前配方分组节点");
    }

    private static SerialRecipeConfiguration.SlotCandidates slot(int recipeNodeId, SerialRoute.Node node,
            boolean fluid, SerialRecipeConfiguration.Candidate... candidates) {
        return new SerialRecipeConfiguration.SlotCandidates(recipeNodeId, node.id, node.kind.input(), fluid,
                node.item, node.fluid, Arrays.asList(candidates));
    }

    private static SerialRecipeConfiguration.Candidate candidate(boolean fluid, String identity, long amount,
            String source, boolean consumed) {
        return new SerialRecipeConfiguration.Candidate(fluid, identity, amount, source, consumed);
    }

    private static ExecutionPlan plan() {
        ExecutionPlan.Node recipe = new ExecutionPlan.Node(0, "recipe", "product", 1, 1,
                Collections.singletonMap("iron", 1L), Collections.emptyMap(), Collections.emptyList(), true);
        return ExecutionPlan.compile("snapshot", Collections.singletonList(recipe), Collections.singletonList(0));
    }

    private static String identityOfLength(int length) {
        char[] value = new char[length];
        Arrays.fill(value, 'x');
        return new String(value);
    }

    private static void expectInvalid(Runnable action, String message) {
        try {
            action.run();
            throw new AssertionError(message);
        } catch (IllegalArgumentException expected) {
            checks++;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
        checks++;
    }
}
