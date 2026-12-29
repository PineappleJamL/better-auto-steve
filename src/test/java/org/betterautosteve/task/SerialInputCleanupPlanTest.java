package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.task.SerialInputCleanupPlan.Group;
import org.betterautosteve.task.SerialRoute.CollectionOutput;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.SerialRoute.Resource;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public final class SerialInputCleanupPlanTest {
    private static int checks;

    public static void main(String[] args) {
        interleavedMachines();
        sharedCollection();
        mixedSources();
        outputProtection();
        catalystGroups();
        circuitBeforeInput();
        incompleteAndUnrelatedNodes();
        System.out.println("SerialInputCleanupPlanTest: " + checks + " checks passed");
    }

    private static void interleavedMachines() {
        Node a1 = item("a1", Kind.ITEM_INPUT, 1, 2, 3);
        Node b1 = item("b1", Kind.ITEM_INPUT, 2, 2, 3);
        Node aDuplicate = item("a-dup", Kind.ITEM_INPUT, 1, 2, 4);
        Node a2 = fluid("a2", Kind.FLUID_INPUT, 1, 4, "water");
        Node a2Duplicate = fluid("a2-dup", Kind.FLUID_INPUT, 1, 4, "water");
        Node a3 = fluid("a3", Kind.FLUID_INPUT, 1, 4, "oil");
        Node aOutput = item("a-out", Kind.ITEM_OUTPUT, 1, 8, 1);
        Node aNext = item("a-next", Kind.ITEM_INPUT, 1, 2, 3);
        Node b2 = item("b2", Kind.ITEM_INPUT, 2, 5, 3);
        Map<String, Group> groups = SerialInputCleanupPlan.build(route(a1, b1, aDuplicate, a2, a2Duplicate, a3, aOutput, aNext, b2));
        check(new ArrayList<>(groups.keySet()).equals(Arrays.asList("a1", "b1", "a-next")), "A 到 B 再回 A 时保留原组，仅 A 收货后另起一组");
        check(groups.get("a1").itemSlots.equals(Collections.singletonList(a1.item)), "同一物理槽不同访问面不重复清理");
        check(groups.get("a1").fluidInputs.equals(Arrays.asList(a2, a3)), "同面异流体保留分别核罐，重复流体和面只计划一次");
        check(groups.get("a1").machineKey.equals(a2.fluid.physicalOwnerId())
                && groups.get("a1").machineKey.equals(groups.get("a-next").machineKey)
                && !groups.get("a1").machineKey.equals(groups.get("b1").machineKey),
                "物品槽与流体罐共用位置键，补料子路线可识别同一台机器的在途分组");
        check(groups.get("b1").itemSlots.equals(Arrays.asList(b1.item, b2.item)), "A 收货不结束 B 的在途输入组");
        check(groups.get("a-next").itemSlots.equals(Collections.singletonList(aNext.item)), "同机收货后可以重新清理复用槽");
        check("a-out".equals(groups.get("a1").completedBy) && groups.get("b1").completedBy == null,
                "只有实际配置的机器收货节点能作为确定结束条件");
    }

    private static void sharedCollection() {
        Node a1 = item("a1", Kind.ITEM_INPUT, 1, 2, 3);
        Node b1 = item("b1", Kind.ITEM_INPUT, 2, 2, 3);
        Node a2 = item("a2", Kind.ITEM_INPUT, 1, 3, 3);
        Node b2 = item("b2", Kind.ITEM_INPUT, 2, 3, 3);
        Node shared = collection("shared", Arrays.asList(endpoint(1, 8, 1), endpoint(2, 8, 1)));
        Node aCollection = collection("a-collection", Arrays.asList(endpoint(1, 8, 1), endpoint(1, 9, 1)));
        Node aNext = item("a-next", Kind.ITEM_INPUT, 1, 4, 3);
        Map<String, Group> groups = SerialInputCleanupPlan.build(route(a1, b1, shared, a2, b2, aCollection, aNext));
        check(new ArrayList<>(groups.keySet()).equals(Arrays.asList("a1", "b1", "a-next")), "多机共用收货不能推定每机完成，独占机器共用收货可结束其组");
        check(groups.get("a1").itemSlots.equals(Arrays.asList(a1.item, a2.item)), "共用候选不提前清机器 A 的已投槽");
        check(groups.get("b1").itemSlots.equals(Arrays.asList(b1.item, b2.item)), "共用候选不提前清机器 B 的已投槽");
        check(groups.get("b1").hasAmbiguousCollection && groups.get("b1").completedBy == null,
                "多机候选的流转保持未结束，下一轮可据此阻止重复清理");
    }

    private static void mixedSources() {
        Node a = item("a", Kind.ITEM_INPUT, 1, 2, 1);
        Node b = fluid("b", Kind.FLUID_INPUT, 2, 4, "water");
        Node output = Node.collection("out", new CollectionOutput(
                Arrays.asList(new Resource(false, "product", 1), new Resource(true, "out", 1)),
                Collections.singletonList(endpoint(1, 8, 1)), Collections.singletonList(address(2, 5))));
        Node aNext = item("a-next", Kind.ITEM_INPUT, 1, 2, 1);
        Node bNext = fluid("b-next", Kind.FLUID_INPUT, 2, 4, "water");
        Map<String, Group> groups = SerialInputCleanupPlan.build(route(a, b, output, aNext, bNext));
        check(new ArrayList<>(groups.keySet()).equals(Arrays.asList("a", "b", "a-next", "b-next")),
                "共用收货的指定物品与流体端点分别唯一时，双方都在整节点收货完成后另起组");
        check(!groups.get("a").fluidOutputPossible && groups.get("b").fluidOutputPossible,
                "流体输出告知本机组，不把其它机器的液罐用作本机风险依据");
    }

    private static void outputProtection() {
        Node first = item("input", Kind.ITEM_INPUT, 1, 4, 3);
        Node matching = item("matched-output", Kind.ITEM_OUTPUT, 1, 4, 1);
        Group direct = SerialInputCleanupPlan.build(route(first, matching)).get(first.id);
        check(direct.overlappingOutputSlots.equals(Collections.singletonList(matching.item)),
                "通过不同侧面绑定同一物理输出槽时标记重合");
        Node shared = collection("shared", Arrays.asList(matching.item, endpoint(2, 8, 1)));
        Group ambiguous = SerialInputCleanupPlan.build(route(first, shared)).get(first.id);
        check(ambiguous.overlappingOutputSlots.equals(Collections.singletonList(matching.item)) && ambiguous.completedBy == null,
                "多机共用收货候选里也要保护明确绑定的输出槽");
        Node aFluid = fluid("in", Kind.FLUID_INPUT, 1, 3, "water");
        Node fluidShared = Node.collection("shared-fluid", new CollectionOutput(
                Collections.singletonList(new Resource(true, "out", 1)), Collections.emptyList(),
                Arrays.asList(address(1, 5), address(2, 5))));
        Group possibleFluid = SerialInputCleanupPlan.build(route(aFluid, fluidShared)).get(aFluid.id);
        check(possibleFluid.fluidOutputPossible && possibleFluid.hasAmbiguousCollection && possibleFluid.completedBy == null,
                "多机流体收货同机候选仍提示需要核对输入罐与产出罐");
        Node separateItem = item("separate-item", Kind.ITEM_OUTPUT, 1, 8, 1);
        Node separateFluid = fluid("separate-fluid", Kind.FLUID_OUTPUT, 1, 5, "out");
        Group separateOutputs = SerialInputCleanupPlan.build(route(aFluid, separateItem, separateFluid)).get(aFluid.id);
        check(separateOutputs.fluidOutputPossible && separateFluid.id.equals(separateOutputs.completedBy),
                "同组有多个独立收货节点时，首个产出不使后续绑定的流体输出漏掉保护");
    }

    private static void catalystGroups() {
        Node catalyst = new Node("catalyst", Kind.BIND_CATALYST, null, 0, null, null);
        Node output = item("output", Kind.ITEM_OUTPUT, 1, 8, 1);
        Node priorOutput = item("prior-out", Kind.ITEM_OUTPUT, 1, 7, 1);
        Node a = item("a", Kind.ITEM_INPUT, 1, 2, 1);
        Node next = item("next", Kind.ITEM_INPUT, 1, 2, 1);
        Endpoint mold = endpoint(1, 3, 1);
        SerialRoute route = route(catalyst, priorOutput, a, output, next).withCatalystBindings(Collections.singletonList(
                new CatalystRouteBindings.Binding(0, "recipe", Collections.singletonMap("mold", mold),
                        Collections.singletonList(a.id), output.id, catalyst.id)));
        Map<String, Group> groups = SerialInputCleanupPlan.build(route);
        Group first = groups.get(catalyst.id);
        check(new ArrayList<>(groups.keySet()).equals(Arrays.asList(catalyst.id, next.id)), "催化剂节点开组且等明确收货，不能被中途无关输出切开");
        check(first.catalystSlots.equals(Collections.singletonList(mold)) && first.itemSlots.equals(Collections.singletonList(a.item)),
                "装模头前同时知道本组明确绑定的普通投料槽");
        check(groups.get(next.id).catalystSlots.isEmpty(), "下一组不继承前组催化剂槽的清理授权");

        SerialRoute legacy = route(a, output).withCatalystBindings(Collections.singletonList(new CatalystRouteBindings.Binding(
                0, "recipe", Collections.singletonMap("mold", mold), Collections.singletonList(a.id), output.id)));
        check(SerialInputCleanupPlan.build(legacy).get(a.id).catalystSlots.equals(Collections.singletonList(mold)),
                "已有合并式催化剂绑定在首个物品投入前统一清理");
    }

    private static void incompleteAndUnrelatedNodes() {
        Node unfinished = new Node("unfinished", Kind.ITEM_INPUT, null, 1, endpoint(3, 1, 2), null);
        Node workbench = SerialRoute.Node.craft("craft", 1, 1, Endpoint.block("world", 0, 1, 64, 0, "minecraft-workbench", 1, 0, -1));
        Node output = item("out", Kind.ITEM_OUTPUT, 1, 8, 1);
        check(SerialInputCleanupPlan.build(route(unfinished, workbench, output)).isEmpty(),
                "未完成配置、工作台及产出槽不授予输入清理范围");
    }

    private static void circuitBeforeInput() {
        Node circuit = new Node("circuit", Kind.SET_CIRCUIT, null, 2,
                Endpoint.block("world", 0, 1, 64, 0, "gt-virtual-circuit", 1, 0, -1), null);
        Node input = item("input", Kind.ITEM_INPUT, 1, 2, 1);
        Node output = item("output", Kind.ITEM_OUTPUT, 1, 8, 1);
        check(SerialInputCleanupPlan.build(route(circuit, input, output)).get(circuit.id).itemSlots.equals(Collections.singletonList(input.item)),
                "同组电路设置前先清旧料，避免切换电路让机器加工旧料");
        check(SerialInputCleanupPlan.build(route(circuit, output)).isEmpty(),"无同组输入的电路节点仅设置电路");
    }

    private static SerialRoute route(Node... nodes) {
        return new SerialRoute("world", "00000000-0000-0000-0000-000000000001", 0, Arrays.asList(nodes));
    }

    private static Node item(String id, Kind kind, int machine, int slot, int side) {
        return new Node(id, kind, "item", 1, endpoint(machine, slot, side), null);
    }

    private static Node fluid(String id, Kind kind, int machine, int side, String identity) {
        return new Node(id, kind, identity, 1, null, address(machine, side));
    }

    private static Endpoint endpoint(int machine, int slot, int side) {
        return Endpoint.inventory("world", 0, machine, 64, 0, 12, slot, side);
    }

    private static Address address(int machine, int side) {
        return new Address("world", 0, machine, 64, 0, side);
    }

    private static Node collection(String id, List<Endpoint> slots) {
        return Node.collection(id, new CollectionOutput(Collections.singletonList(new Resource(false, "product", 1)),
                slots, Collections.emptyList()));
    }

    private static void check(boolean condition, String reason) {
        checks++;
        if (!condition) { throw new AssertionError(reason); }
    }
}
