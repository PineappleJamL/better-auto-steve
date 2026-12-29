package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** 配置只保存玩家指定的动作，当前树数量和历史执行进度都不属于路线。 */
public final class SerialRoute {
    static final int MAX_NODES = 512;
    public static final int MAX_CIRCUIT_SETTING = 24;
    public enum Kind {
        ITEM_INPUT, ITEM_OUTPUT, FLUID_INPUT, FLUID_OUTPUT, SET_CIRCUIT, COLLECT_OUTPUT, CRAFT, BIND_CATALYST;

        public boolean fluid() { return this == FLUID_INPUT || this == FLUID_OUTPUT; }
        public boolean input() { return this == ITEM_INPUT || this == FLUID_INPUT; }
        public boolean circuit() { return this == SET_CIRCUIT; }
        public boolean collection() { return this == COLLECT_OUTPUT; }
        public boolean craft() { return this == CRAFT; }
        public boolean catalyst() { return this == BIND_CATALYST; }
    }
    /** 每项都是必收的精确目标，所有位置属于同一共享收货范围。 */
    public static final class Resource {
        public final boolean fluid;
        public final String identity;
        public final long amount;
        public Resource(boolean fluid,String identity,long amount){
            TaskConfiguration.text(identity);
            if(amount<1||amount>Integer.MAX_VALUE){throw new IllegalArgumentException("共用收货数量须为正整数");}
            this.fluid=fluid;this.identity=identity;this.amount=amount;
        }
    }
    public static final class CollectionOutput {
        public final List<Resource> resources;
        public final List<TaskConfiguration.Endpoint> itemSlots;
        public final List<GenericFluidPort.Address> fluidPorts;
        public CollectionOutput(List<Resource> resources,List<TaskConfiguration.Endpoint> itemSlots,List<GenericFluidPort.Address> fluidPorts){
            if(resources==null||itemSlots==null||fluidPorts==null||resources.size()>32||itemSlots.size()+fluidPorts.size()>64){
                throw new IllegalArgumentException("共用收货资源或端点规模无效");
            }
            Set<String> identities=new HashSet<>(),positions=new HashSet<>();String world=null;Integer dimension=null;
            for(Resource resource:resources){if(resource==null||!identities.add(resource.fluid+":"+resource.identity)){throw new IllegalArgumentException("共用收货资源缺失或重复");}}
            for(TaskConfiguration.Endpoint endpoint:itemSlots){
                if(endpoint==null){throw new IllegalArgumentException("共用收货槽位缺失");}
                new Node("collection-slot",Kind.ITEM_OUTPUT,"validation",1,endpoint,null);
                if(!positions.add("item:"+endpoint.physicalSlotId())){throw new IllegalArgumentException("共用收货槽位重复");}
                if(world==null){world=endpoint.worldKey;dimension=endpoint.dimension;}
                else if(!world.equals(endpoint.worldKey)||dimension!=endpoint.dimension){throw new IllegalArgumentException("共用收货端点跨世界或维度");}
            }
            for(GenericFluidPort.Address endpoint:fluidPorts){
                if(endpoint==null||endpoint.y<0||endpoint.y>255||Math.abs((long)endpoint.x)>29999984||Math.abs((long)endpoint.z)>29999984
                        ||!positions.add("fluid:"+endpoint.toData())){throw new IllegalArgumentException("共用收货流体端点无效或重复");}
                if(world==null){world=endpoint.worldKey;dimension=endpoint.dimension;}
                else if(!world.equals(endpoint.worldKey)||dimension!=endpoint.dimension){throw new IllegalArgumentException("共用收货端点跨世界或维度");}
            }
            this.resources=Collections.unmodifiableList(new ArrayList<>(resources));
            this.itemSlots=Collections.unmodifiableList(new ArrayList<>(itemSlots));this.fluidPorts=Collections.unmodifiableList(new ArrayList<>(fluidPorts));
        }
        public boolean ready(){
            if(resources.isEmpty()){return false;}
            for(Resource resource:resources){if(resource.fluid?fluidPorts.isEmpty():itemSlots.isEmpty()){return false;}}
            return true;
        }
    }

    public static final class Node {
        public final String id, identity;
        public final Kind kind;
        /** 输入为投放量，输出为最低收取量，合成为次数；电路编号 -1 未填、0 清除。 */
        public final long amount;
        public final TaskConfiguration.Endpoint item;
        public final GenericFluidPort.Address fluid;
        public final CollectionOutput collection;

        public Node(String id, Kind kind, String identity, long amount,
                TaskConfiguration.Endpoint item, GenericFluidPort.Address fluid) {
            this(id,kind,identity,amount,item,fluid,null);
        }
        private Node(String id,Kind kind,String identity,long amount,TaskConfiguration.Endpoint item,GenericFluidPort.Address fluid,CollectionOutput collection){
            TaskConfiguration.text(id);
            if (id.length() > 128 || kind == null || amount < (kind.circuit() ? -1 : 0)
                    || amount > (kind.circuit() ? MAX_CIRCUIT_SETTING : Integer.MAX_VALUE)
                    || kind.circuit() && identity != null
                    || kind.catalyst()&&(identity!=null||amount!=0||item!=null)
                    || kind.collection()&&(collection==null||identity!=null||amount!=0||item!=null||fluid!=null)
                    || !kind.collection()&&collection!=null
                    || kind.fluid() && item != null || !kind.fluid() && fluid != null) {
                throw new IllegalArgumentException("路线节点类型、接口或数量不匹配");
            }
            if (identity != null) { TaskConfiguration.text(identity); }
            if (kind.craft() && identity != null && (identity.length() > 9 || !identity.matches("0|[1-9][0-9]*"))) {
                throw new IllegalArgumentException("合成配方节点编号无效");
            }
            if (item != null && (item.location != TaskConfiguration.Location.BLOCK
                    || (kind.circuit() ? item.inventorySlots != 0 || !"gt-virtual-circuit".equals(item.adapter)
                            || item.adapterVersion != 1 || item.slot != 0 || item.side != -1
                            : kind.craft() ? item.inventorySlots != 0 || !"minecraft-workbench".equals(item.adapter)
                            || item.adapterVersion != 1 || item.slot != 0 || item.side != -1 : item.inventorySlots == 0)
                    || item.y < 0 || item.y > 255 || Math.abs((long) item.x) > 29999984 || Math.abs((long) item.z) > 29999984)) {
                throw new IllegalArgumentException("物品节点须绑定有效方块的具体槽位");
            }
            this.id = id;
            this.kind = kind;
            this.identity = identity;
            this.amount = amount;
            this.item = item;
            this.fluid = fluid;
            this.collection=collection;
        }
        public static Node collection(String id,CollectionOutput group){return new Node(id,Kind.COLLECT_OUTPUT,null,0,null,null,group);}

        public static Node craft(String id, Integer recipeNodeId, long times, TaskConfiguration.Endpoint station) {
            return new Node(id, Kind.CRAFT, recipeNodeId == null ? null : recipeNodeId.toString(), times, station, null);
        }

        public Integer craftRecipeNodeId() {
            return kind.craft() && identity != null ? Integer.valueOf(identity) : null;
        }

        public boolean ready() {
            if(kind.catalyst()){return true;}
            if (kind.circuit()) { return item != null && amount >= 0; }
            if(kind.collection()){return collection.ready();}
            if (kind.craft()) { return identity != null && item != null && amount > 0; }
            return identity != null && (item != null || fluid != null) && (!kind.input() || amount > 0);
        }

        public long pickupThreshold() {
            if (kind.input() || kind.circuit() || kind.collection() || kind.craft() || kind.catalyst()) { throw new IllegalStateException("该节点没有收取门槛"); }
            return Math.max(1, amount);
        }
    }

    public final String worldKey, playerUuid;
    public final int dimension;
    public final List<Node> nodes;
    public final List<CatalystRouteBindings.Binding> catalystBindings;
    public final SerialRecipeConfiguration recipes;
    /** 同一材料的来源按玩家保存的优先级排列。 */
    public final List<SupplyLink> supplyLinks;
    public final TaskConfiguration.Endpoint receiver;
    public final List<Integer> receivingSlots;

    public SerialRoute(String worldKey, String playerUuid, int dimension, List<Node> nodes) {
        this(worldKey,playerUuid,dimension,nodes,null,Collections.emptyList(),Collections.emptyList(),null,Collections.emptyList());
    }

    private SerialRoute(String worldKey,String playerUuid,int dimension,List<Node> nodes,TaskConfiguration.Endpoint receiver,
            List<Integer> receivingSlots,List<CatalystRouteBindings.Binding> catalystBindings,SerialRecipeConfiguration recipes,
            List<SupplyLink> supplyLinks) {
        TaskConfiguration.text(worldKey);
        if (playerUuid == null || !UUID.fromString(playerUuid).toString().equals(playerUuid)
                || nodes == null || nodes.size() > MAX_NODES) {
            throw new IllegalArgumentException("玩家或路线规模无效");
        }
        Set<String> ids = new HashSet<String>();
        List<Node> copy = new ArrayList<Node>();
        for (Node node : nodes) {
            if (node == null || !ids.add(node.id)) { throw new IllegalArgumentException("路线节点缺失或重复"); }
            if (node.item != null && (!worldKey.equals(node.item.worldKey) || dimension != node.item.dimension)
                    || node.fluid != null && (!worldKey.equals(node.fluid.worldKey) || dimension != node.fluid.dimension)) {
                throw new IllegalArgumentException("路线端口不属于当前世界和维度");
            }
            copy.add(node);
            if(node.collection!=null){
                for(TaskConfiguration.Endpoint endpoint:node.collection.itemSlots){if(!worldKey.equals(endpoint.worldKey)||dimension!=endpoint.dimension){throw new IllegalArgumentException("共用收货槽位不属于当前世界和维度");}}
                for(GenericFluidPort.Address endpoint:node.collection.fluidPorts){if(!worldKey.equals(endpoint.worldKey)||dimension!=endpoint.dimension){throw new IllegalArgumentException("共用收货接口不属于当前世界和维度");}}
            }
        }
        this.recipes=recipes;
        this.supplyLinks=supplyLinks;
        this.worldKey = worldKey;
        this.playerUuid = playerUuid;
        this.dimension = dimension;
        this.nodes = Collections.unmodifiableList(copy);
        if(catalystBindings==null||catalystBindings.size()>MAX_NODES||catalystBindings.stream().anyMatch(java.util.Objects::isNull)){
            throw new IllegalArgumentException("催化剂绑定列表无效");
        }
        this.catalystBindings=Collections.unmodifiableList(new ArrayList<>(catalystBindings));
        if (receivingSlots == null || receivingSlots.size() > 4096
                || receiver == null && !receivingSlots.isEmpty() || receiver != null
                && (receivingSlots.isEmpty() || !worldKey.equals(receiver.worldKey) || dimension != receiver.dimension
                        || receiver.location != TaskConfiguration.Location.BLOCK || receiver.inventorySlots < 1
                        || receiver.y < 0 || receiver.y > 255 || Math.abs((long) receiver.x) > 29999984
                        || Math.abs((long) receiver.z) > 29999984)) {
            throw new IllegalArgumentException("成品容器或接收范围无效");
        }
        Set<Integer> distinct = new HashSet<Integer>();
        for (Integer slot : receivingSlots) {
            if (slot == null || slot < 0 || slot >= receiver.inventorySlots || !distinct.add(slot)) {
                throw new IllegalArgumentException("成品接收槽无效或重复");
            }
        }
        this.receiver = receiver;
        this.receivingSlots = Collections.unmodifiableList(new ArrayList<Integer>(receivingSlots));
    }

    public int configuredRecipeCount(){
        int count=0;
        if(recipes!=null){
            for(SerialRecipeConfiguration.Group group:recipes.groups){if(!group.nodeIds.isEmpty()){count++;}}
        }
        return count;
    }

    public SerialRoute withRecipes(SerialRecipeConfiguration configuration) {
        return new SerialRoute(worldKey,playerUuid,dimension,nodes,receiver,receivingSlots,catalystBindings,configuration,supplyLinks);
    }

    public SerialRoute withNodes(List<Node> next) {
        return new SerialRoute(worldKey,playerUuid,dimension,next,receiver,receivingSlots,catalystBindings,recipes,supplyLinks);
    }

    public SerialRoute withCatalystBindings(List<CatalystRouteBindings.Binding> bindings) {
        return new SerialRoute(worldKey,playerUuid,dimension,nodes,receiver,receivingSlots,bindings,recipes,supplyLinks);
    }

    public SerialRoute withSupplyLinks(List<SupplyLink> links) {
        return new SerialRoute(worldKey,playerUuid,dimension,nodes,receiver,receivingSlots,catalystBindings,recipes,
                SupplyLink.checkedCopy(links));
    }

    /** 只检查保存的配置；材料、权限和容量在实际到达节点时再核实。 */
    public String configurationProblem() {
        return configurationProblem(null);
    }

    public String configurationProblem(ExecutionPlan plan) {
        if(plan!=null&&!plan.unavailableRecipes.isEmpty()&&recipes==null){return "未解析的配方需要分组路线核对实物需求";}
        for (int index = 0; index < nodes.size(); index++) {
            Node node = nodes.get(index);
            List<String> missing = new ArrayList<String>();
            if(node.kind.catalyst()){
                if(catalystBindings.stream().noneMatch(binding->node.id.equals(binding.setup))){
                    return "第 "+(index+1)+" 个节点：未绑定催化剂和原生槽位";
                }
                continue;
            }
            if(node.kind.collection()){
                if(!node.ready()){return "第 "+(index+1)+" 个节点：共用收货未配置资源或对应收货位置";}
                continue;
            }
            if (node.kind.circuit()) {
                if (node.item == null) { missing.add("未选择功能方块"); }
                if (node.amount < 0) { missing.add("未填写电路编号"); }
                if (!missing.isEmpty()) { return "第 " + (index + 1) + " 个节点：" + String.join("、", missing); }
                continue;
            }
            if (node.kind.craft()) {
                if (node.craftRecipeNodeId() == null) { missing.add("未绑定配方"); }
                if (node.item == null) { missing.add("未绑定工作台"); }
                if (node.amount == 0) { missing.add("未填写合成次数"); }
                if (!missing.isEmpty()) { return "第 " + (index + 1) + " 个节点：" + String.join("、", missing); }
                continue;
            }
            if (node.identity == null) { missing.add(node.kind.fluid() ? "未选择流体" : "未选择物品"); }
            // 未解析的分组只允许抵扣现货，生产及直接创建批次时由规划器拒绝。
            if(missing.isEmpty()&&node.kind.input()&&plan!=null&&!plan.unavailableRecipes.isEmpty()){
                SerialRecipeConfiguration.Group group=recipes.groupFor(node.id);
                if(group!=null&&plan.unavailableRecipes.containsKey(group.recipeNodeId)){continue;}
            }
            if (node.kind.fluid() && node.fluid == null) { missing.add("未选择流体容器和接口"); }
            if (!node.kind.fluid() && node.item == null) { missing.add("未选择容器和槽位"); }
            if (node.kind.input() && node.amount == 0 && !spareInput(node)) { missing.add("未填写投入数量"); }
            if (!missing.isEmpty()) { return "第 " + (index + 1) + " 个节点：" + String.join("、", missing); }
        }
        return "";
    }

    /** 仅分组路线可将同一材料的额外入口保留为备用位置，真实批次不会派发零数量。 */
    private boolean spareInput(Node node) {
        SerialRecipeConfiguration.Group group=recipes==null?null:recipes.groupFor(node.id);
        if(group==null||node.identity==null){return false;}
        for(Node other:nodes){
            if(other.kind==node.kind&&other.amount>0&&node.identity.equals(other.identity)&&group.nodeIds.contains(other.id)){
                return true;
            }
        }
        return false;
    }

    public SerialRoute withReceiver(TaskConfiguration.Endpoint anchor, List<Integer> slots) {
        return new SerialRoute(worldKey,playerUuid,dimension,nodes,anchor,slots,catalystBindings,recipes,supplyLinks);
    }
}
