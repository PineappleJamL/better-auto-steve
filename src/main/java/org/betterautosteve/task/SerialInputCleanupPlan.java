package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 从已保存的节点顺序提取每台机器首次投料前可清理的明确端点。 */
public final class SerialInputCleanupPlan {
    private SerialInputCleanupPlan() { }

    public static final class Group {
        public final List<Endpoint> itemSlots, catalystSlots;
        /** 清理可能从前置电路开始，预装实物只能由该槽首次绑定的配方认领。 */
        public final Map<String,String> catalystStarts;
        /** 流体身份和访问面共同约束输入罐，现场再核对真实罐身份。 */
        public final List<Node> fluidInputs;
        public final List<Endpoint> overlappingOutputSlots;
        public final boolean fluidOutputPossible, hasAmbiguousCollection;
        public final String machineKey;
        /** 缺少确定收货节点时，路线末尾不能被视为本组已经收货。 */
        public final String completedBy;

        private Group(Draft draft, Map<String, Endpoint> outputSlots, Set<String> fluidOutputMachines) {
            machineKey = draft.machineKey;
            Map<String, Endpoint> ordinary = new LinkedHashMap<>(draft.itemSlots);
            ordinary.keySet().removeAll(draft.catalystSlots.keySet());
            itemSlots = Collections.unmodifiableList(new ArrayList<>(ordinary.values()));
            catalystSlots = Collections.unmodifiableList(new ArrayList<>(draft.catalystSlots.values()));
            catalystStarts = Collections.unmodifiableMap(new LinkedHashMap<>(draft.catalystStarts));
            fluidInputs = Collections.unmodifiableList(new ArrayList<>(draft.fluidInputs.values()));
            List<Endpoint> overlap = new ArrayList<>();
            outputSlots.forEach((slotId, slot) -> {
                if (draft.itemSlots.containsKey(slotId) || draft.catalystSlots.containsKey(slotId)) { overlap.add(slot); }
            });
            overlappingOutputSlots = Collections.unmodifiableList(overlap);
            fluidOutputPossible = fluidOutputMachines.contains(draft.machineKey);
            hasAmbiguousCollection = draft.hasAmbiguousCollection;
            completedBy = draft.completedBy;
        }
    }

    private static final class Draft {
        final String machineKey;
        final Map<String, Endpoint> itemSlots = new LinkedHashMap<>();
        final Map<String, Endpoint> catalystSlots = new LinkedHashMap<>();
        final Map<String,String> catalystStarts = new LinkedHashMap<>();
        final Map<List<Object>, Node> fluidInputs = new LinkedHashMap<>();
        final Set<String> catalystCollections = new LinkedHashSet<>();
        boolean hasAmbiguousCollection;
        String completedBy;

        Draft(String machineKey) { this.machineKey = machineKey; }
    }

    /** 键为本组首次配置电路、输入或绑定催化剂的步骤编号。 */
    public static Map<String, Group> build(SerialRoute route) {
        Map<String, CatalystRouteBindings.Binding> catalystStarts = new HashMap<>();
        for (CatalystRouteBindings.Binding binding : route.catalystBindings) {
            String start = binding.setup == null ? binding.inputs.get(0) : binding.setup;
            if (catalystStarts.putIfAbsent(start, binding) != null) {
                throw new IllegalArgumentException("同一节点不能开始多个催化剂范围");
            }
        }

        Map<String, Draft> active = new HashMap<>();
        Map<String, Draft> starts = new LinkedHashMap<>();
        Map<String, String> earlyCircuits = new HashMap<>();
        Map<String, Endpoint> outputSlots = new LinkedHashMap<>();
        Set<String> fluidOutputMachines = new LinkedHashSet<>();
        for (Node node : route.nodes) {
            if (!node.ready()) { continue; }
            CatalystRouteBindings.Binding binding = catalystStarts.get(node.id);
            if (binding != null && (node.kind.catalyst() || node.kind.input())) {
                Endpoint anchor = binding.catalystSlots.values().iterator().next();
                if (!route.worldKey.equals(anchor.worldKey) || route.dimension != anchor.dimension) {
                    throw new IllegalArgumentException("催化剂清理范围不属于当前路线的机器");
                }
                String machine = owner(anchor);
                Draft draft = start(active, starts, machine, earlyCircuits.getOrDefault(machine, node.id));
                draft.catalystCollections.add(binding.collection);
                for (Endpoint slot : binding.catalystSlots.values()) {
                    draft.catalystSlots.putIfAbsent(slot.physicalSlotId(), slot);
                    draft.catalystStarts.putIfAbsent(slot.physicalSlotId(),node.id);
                }
            }
            switch (node.kind) {
                case SET_CIRCUIT:
                    String machine = owner(node.item);
                    Draft existing = active.get(machine);
                    if (existing == null || existing.completedBy != null) { earlyCircuits.putIfAbsent(machine, node.id); }
                    break;
                case ITEM_INPUT:
                    String itemMachine = owner(node.item);
                    start(active, starts, itemMachine, earlyCircuits.getOrDefault(itemMachine, node.id)).itemSlots.putIfAbsent(node.item.physicalSlotId(), node.item);
                    break;
                case FLUID_INPUT:
                    String fluidMachine = node.fluid.physicalOwnerId();
                    start(active, starts, fluidMachine, earlyCircuits.getOrDefault(fluidMachine, node.id)).fluidInputs.putIfAbsent(
                            Arrays.asList(node.fluid.side, node.identity), node);
                    break;
                case ITEM_OUTPUT:
                    earlyCircuits.remove(owner(node.item));
                    outputSlots.putIfAbsent(node.item.physicalSlotId(), node.item);
                    boundary(active, owner(node.item), node.id);
                    break;
                case FLUID_OUTPUT:
                    earlyCircuits.remove(node.fluid.physicalOwnerId());
                    fluidOutputMachines.add(node.fluid.physicalOwnerId());
                    boundary(active, node.fluid.physicalOwnerId(), node.id);
                    break;
                case COLLECT_OUTPUT:
                    node.collection.itemSlots.forEach(slot -> {
                        earlyCircuits.remove(owner(slot));outputSlots.putIfAbsent(slot.physicalSlotId(), slot);
                    });
                    node.collection.fluidPorts.forEach(port -> {
                        earlyCircuits.remove(port.physicalOwnerId());fluidOutputMachines.add(port.physicalOwnerId());
                    });
                    collectionBoundary(active, node);
                    break;
                default:
                    break;
            }
        }

        Map<String, Group> groups = new LinkedHashMap<>();
        starts.forEach((where, draft) -> groups.put(where, new Group(draft, outputSlots, fluidOutputMachines)));
        return Collections.unmodifiableMap(groups);
    }

    private static Draft start(Map<String, Draft> active, Map<String, Draft> starts, String machine, String nodeId) {
        Draft draft = active.get(machine);
        if (draft == null || draft.completedBy != null) {
            draft = new Draft(machine);
            active.put(machine, draft);
            if (starts.putIfAbsent(nodeId, draft) != null) {
                throw new IllegalArgumentException("同一投料节点不能开始两台机器的清理");
            }
        }
        return draft;
    }

    private static void collectionBoundary(Map<String, Draft> active, Node node) {
        Set<String> itemMachines = new LinkedHashSet<>();
        if (node.collection.resources.stream().anyMatch(resource -> !resource.fluid)) {
            for (Endpoint slot : node.collection.itemSlots) {
                itemMachines.add(owner(slot));
            }
        }
        Set<String> fluidMachines = new LinkedHashSet<>();
        if (node.collection.resources.stream().anyMatch(resource -> resource.fluid)) {
            for (Address port : node.collection.fluidPorts) {
                fluidMachines.add(port.physicalOwnerId());
            }
        }
        // 多机候选只能说明收货来源范围，不能证明每台机器的投料组都已完成。
        flagAmbiguous(active, itemMachines);
        flagAmbiguous(active, fluidMachines);
        if (itemMachines.size() == 1) {
            boundary(active, itemMachines.iterator().next(), node.id);
        }
        if (fluidMachines.size() == 1) {
            boundary(active, fluidMachines.iterator().next(), node.id);
        }
    }

    private static void flagAmbiguous(Map<String, Draft> active, Set<String> machines) {
        if (machines.size() < 2) { return; }
        for (String machine : machines) {
            Draft draft = active.get(machine);
            if (draft != null) { draft.hasAmbiguousCollection = true; }
        }
    }

    private static void boundary(Map<String, Draft> active, String machine, String collectionId) {
        Draft draft = active.get(machine);
        if (draft == null) { return; }
        draft.catalystCollections.remove(collectionId);
        if (draft.catalystCollections.isEmpty()) {
            draft.completedBy = collectionId;
        }
    }

    private static String owner(Endpoint endpoint) {
        return endpoint.worldKey.length() + ":" + endpoint.worldKey + ":" + endpoint.dimension + ":"
                + endpoint.x + ":" + endpoint.y + ":" + endpoint.z
                + (endpoint.doubleChestAxis == 0 ? "" : ":doubleChest:" + endpoint.doubleChestAxis);
    }
}
