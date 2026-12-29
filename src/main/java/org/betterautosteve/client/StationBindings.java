package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.inventory.GtSteamFurnaceInventory;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.task.ConfigurationParseCache;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskSessionStore;
import org.betterautosteve.task.FurnacePermit;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration.Binding;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.TaskConfiguration.FluidBinding;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.charset.CodingErrorAction;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** 冻结计划下的纯配置编辑；不保存库存观察，也不授予任务启动或真实取放权限。 */
public final class StationBindings {
    private static final Gson JSON=new GsonBuilder().serializeNulls().setPrettyPrinting().disableHtmlEscaping().create();
    private static final int MAX_BYTES=2*1024*1024;
    private static final int MAX_UNBOUND_NODES=512;
    private static final String UNBOUND_PREFIX="unbound:";
    /** 最近一次磁盘恢复的树身份结果，不属于持久配置。 */
    boolean treeMatched=true;
    public final ExecutionPlan plan;
    public final String worldKey,episode,playerUuid;
    public final int dimension;
    public final long revision;
    public final List<Binding> bindings;
    /** 显式来源池与机器流体接口；不保存tank下标、库存量或来源证明。 */
    public final List<FluidBinding> fluidBindings;
    /** 未绑定物品布局的储液方块。这里只保存选中位置，不承诺任何流体、访问面或库存量。 */
    private final List<GenericFluidPort.Address> fluidStores;
    public List<GenericFluidPort.Address> fluidStores(){return fluidStores;}
    int storageCount(){
        Set<String> positions=new HashSet<>();
        for(Endpoint at:storageContainers){positions.add(at.x+","+at.y+","+at.z);}
        for(GenericFluidPort.Address at:fluidStores){positions.add(at.x+","+at.y+","+at.z);}
        for(FluidBinding b:fluidBindings){
            if(b.role==Role.SOURCE){positions.add(b.address.x+","+b.address.y+","+b.address.z);}
        }
        return positions.size();
    }
    public final Map<Integer,Endpoint> workbenches;
    public final Map<Integer,Endpoint> furnaces;
    /** 正规接口机器独立于旧熔炉许可，必须显式配置实际布局与角色槽。 */
    public final Map<Integer,Endpoint> genericMachines;
    /** 每节点明确配置的产物访问面；旧单面记录恢复为输入面。 */
    public final Map<Integer,Endpoint> genericMachineOutputs;
    private final Map<Integer,StorageLayout> machineOutputLayouts;
    private final Map<Integer,GenericMachineSelection> machineSelections;
    /** 只作整容器身份锚点（slot0及明确访问面），不保存库存；启动时另建扫描范围。 */
    public final List<Endpoint> storageContainers;
    /** 玩家明确确认的物理布局范围；不是库存观察或执行授权。 */
    public final Map<String,Integer> storageSlotCounts;
    public final Map<String,List<Integer>> storageAccessibleSlots;
    private final Map<String,StorageLayout> storageLayouts;
    private final Map<String,AutomaticAccess> automaticAccess;
    public final boolean sharedStorage;
    /** 只有显式原生界面编辑才建立条目；旧格式仍通过读取方法给出等价默认值。 */
    public final Map<Integer,MachineInputConfiguration> machineInputs;
    public final Map<Integer,Set<Integer>> machineOutputs;
    private final Map<Integer,WorkbenchSelection> choices;
    private final Map<Integer,FurnaceSelection> furnaceSelections;
    private final Map<String,ReceivingConfiguration> receivingConfigurations;
    private final Map<Integer,OutputSelection> outputSelections;
    final List<UnboundNode> unboundNodes;
    final List<String> graphOrder;

    enum UnboundKind {
        STORAGE("存储容器"),
        MACHINE("加工机器"),
        CRAFTING("合成容器");

        final String label;
        UnboundKind(String label){this.label=label;}
    }

    static final class UnboundNode {
        final String id;
        final UnboundKind kind;

        private UnboundNode(String id,UnboundKind kind) {
            if(id==null||!id.startsWith(UNBOUND_PREFIX)||kind==null){
                throw invalid("未配置节点身份或类型无效");
            }
            String uuid=id.substring(UNBOUND_PREFIX.length());
            if(!UUID.fromString(uuid).toString().equals(uuid)){
                throw invalid("未配置节点编号不是规范 UUID");
            }
            this.id=id;
            this.kind=kind;
        }

        String label(int index){return kind.label+" "+(index+1);}
    }
    private static final class OutputSelection {
        final String identity;final SlotSelectionRange range;
        final Map<String,SlotSelectionRange> products;
        final Set<String> candidates;
        OutputSelection(String identity,SlotSelectionRange range){
            this(identity,range,Collections.singletonMap(identity,range),Collections.singleton(identity));
        }
        OutputSelection(String identity,SlotSelectionRange range,Map<String,SlotSelectionRange> products){
            this(identity,range,products,products.keySet());
        }
        OutputSelection(String identity,SlotSelectionRange range,Map<String,SlotSelectionRange> products,java.util.Collection<String> candidates){
            if(identity==null||identity.isEmpty()||identity.length()>65536||range==null){throw invalid("输出检测身份或模式无效");}
            if(products==null||products.isEmpty()||!products.containsKey(identity)){throw invalid("逐产物输出检测缺少主产物");}
            Map<String,SlotSelectionRange> copy=new LinkedHashMap<>();
            for(Map.Entry<String,SlotSelectionRange> entry:products.entrySet()){
                if(entry.getKey()==null||entry.getKey().isEmpty()||entry.getValue()==null){throw invalid("逐产物输出检测项无效");}
                copy.put(entry.getKey(),entry.getValue());
            }
            Set<String> known=new java.util.LinkedHashSet<>();for(String candidate:candidates){if(candidate==null||candidate.isEmpty()){throw invalid("逐产物候选身份无效");}known.add(candidate);}
            if(!known.containsAll(copy.keySet())){throw invalid("逐产物候选缺少已选身份");}
            this.identity=identity;this.range=range;this.products=Collections.unmodifiableMap(copy);this.candidates=Collections.unmodifiableSet(known);
        }
        OutputSelection withProduct(String product,SlotSelectionRange selected){
            Map<String,SlotSelectionRange> copy=new LinkedHashMap<>(products);copy.put(product,selected);
            Set<String> known=new java.util.LinkedHashSet<>(candidates);known.add(product);
            return new OutputSelection(identity,range,copy,known);
        }
        OutputSelection withoutProduct(String product){
            if(identity.equals(product)){throw invalid("不能移除主产物检测");}
            Map<String,SlotSelectionRange> copy=new LinkedHashMap<>(products);copy.remove(product);
            return new OutputSelection(identity,range,copy,candidates);
        }
    }
    private static final class ReceivingConfiguration {
        final SlotSelectionRange range;final int slotCount;final List<Integer> accessible;
        ReceivingConfiguration(SlotSelectionRange range,int slotCount,List<Integer> accessible){
            if(range==null){throw invalid("接收槽位模式缺失");}
            this.range=range;this.slotCount=slotCount;this.accessible=StationBindings.accessible(accessible,slotCount);
        }
    }
    private static final String GENERIC_INVENTORY="inventory-api";
    private static final class StorageLayout {
        final Endpoint anchor;final int slotCount;final List<Integer> accessible;
        StorageLayout(Endpoint anchor,int slotCount,List<Integer> accessible){
            this.anchor=anchor;this.slotCount=slotCount;this.accessible=Collections.unmodifiableList(new ArrayList<Integer>(accessible));
        }
    }

    private StationBindings(ExecutionPlan plan,String world,String episode,String player,int dimension,long revision,
            List<Binding> bindings,Map<Integer,Endpoint> workbenches,Map<Integer,WorkbenchSelection> choices) {
        this(plan,world,episode,player,dimension,revision,bindings,workbenches,choices,
                Collections.<Integer,Endpoint>emptyMap(),Collections.<Integer,FurnaceSelection>emptyMap());
    }
    private StationBindings(ExecutionPlan plan,String world,String episode,String player,int dimension,long revision,
            List<Binding> bindings,Map<Integer,Endpoint> workbenches,Map<Integer,WorkbenchSelection> choices,
            Map<Integer,Endpoint> furnaces,Map<Integer,FurnaceSelection> furnaceSelections) {
        this(plan,world,episode,player,dimension,revision,bindings,workbenches,choices,furnaces,furnaceSelections,null);
    }
    private StationBindings(ExecutionPlan plan,String world,String episode,String player,int dimension,long revision,
            List<Binding> bindings,Map<Integer,Endpoint> workbenches,Map<Integer,WorkbenchSelection> choices,
            Map<Integer,Endpoint> furnaces,Map<Integer,FurnaceSelection> furnaceSelections,List<Endpoint> storage) {
        this(plan,world,episode,player,dimension,revision,bindings,workbenches,choices,furnaces,furnaceSelections,storage,
                Collections.<Integer,MachineInputConfiguration>emptyMap(),Collections.<Integer,Set<Integer>>emptyMap());
    }
    private StationBindings(ExecutionPlan plan,String world,String episode,String player,int dimension,long revision,
            List<Binding> bindings,Map<Integer,Endpoint> workbenches,Map<Integer,WorkbenchSelection> choices,
            Map<Integer,Endpoint> furnaces,Map<Integer,FurnaceSelection> furnaceSelections,List<Endpoint> storage,
            Map<Integer,MachineInputConfiguration> inputs,Map<Integer,Set<Integer>> outputs) {
        this(plan,world,episode,player,dimension,revision,bindings,workbenches,choices,furnaces,furnaceSelections,storage,inputs,outputs,
                Collections.<String,StorageLayout>emptyMap());
    }
    private StationBindings(ExecutionPlan plan,String world,String episode,String player,int dimension,long revision,
            List<Binding> bindings,Map<Integer,Endpoint> workbenches,Map<Integer,WorkbenchSelection> choices,
            Map<Integer,Endpoint> furnaces,Map<Integer,FurnaceSelection> furnaceSelections,List<Endpoint> storage,
            Map<Integer,MachineInputConfiguration> inputs,Map<Integer,Set<Integer>> outputs,Map<String,StorageLayout> layouts) {
        this(plan,world,episode,player,dimension,revision,bindings,workbenches,choices,furnaces,furnaceSelections,storage,inputs,outputs,layouts,
                Collections.<Integer,Endpoint>emptyMap(),Collections.<Integer,GenericMachineSelection>emptyMap(),Collections.<Integer,StorageLayout>emptyMap());
    }
    private StationBindings(ExecutionPlan plan,String world,String episode,String player,int dimension,long revision,
            List<Binding> bindings,Map<Integer,Endpoint> workbenches,Map<Integer,WorkbenchSelection> choices,
            Map<Integer,Endpoint> furnaces,Map<Integer,FurnaceSelection> furnaceSelections,List<Endpoint> storage,
            Map<Integer,MachineInputConfiguration> inputs,Map<Integer,Set<Integer>> outputs,Map<String,StorageLayout> layouts,
            Map<Integer,Endpoint> genericMachines,Map<Integer,GenericMachineSelection> machineSelections,
            Map<Integer,StorageLayout> outputLayouts) {
        this(plan,world,episode,player,dimension,revision,bindings,workbenches,choices,furnaces,furnaceSelections,storage,inputs,outputs,
                layouts,genericMachines,machineSelections,outputLayouts,Collections.<FluidBinding>emptyList());
    }
    private StationBindings(ExecutionPlan plan,String world,String episode,String player,int dimension,long revision,
            List<Binding> bindings,Map<Integer,Endpoint> workbenches,Map<Integer,WorkbenchSelection> choices,
            Map<Integer,Endpoint> furnaces,Map<Integer,FurnaceSelection> furnaceSelections,List<Endpoint> storage,
            Map<Integer,MachineInputConfiguration> inputs,Map<Integer,Set<Integer>> outputs,Map<String,StorageLayout> layouts,
            Map<Integer,Endpoint> genericMachines,Map<Integer,GenericMachineSelection> machineSelections,
            Map<Integer,StorageLayout> outputLayouts,List<FluidBinding> fluids) {
        this(plan,world,episode,player,dimension,revision,bindings,workbenches,choices,furnaces,furnaceSelections,storage,
                inputs,outputs,layouts,genericMachines,machineSelections,outputLayouts,fluids,null);
    }
    private StationBindings(ExecutionPlan plan,String world,String episode,String player,int dimension,long revision,
            List<Binding> bindings,Map<Integer,Endpoint> workbenches,Map<Integer,WorkbenchSelection> choices,
            Map<Integer,Endpoint> furnaces,Map<Integer,FurnaceSelection> furnaceSelections,List<Endpoint> storage,
            Map<Integer,MachineInputConfiguration> inputs,Map<Integer,Set<Integer>> outputs,Map<String,StorageLayout> layouts,
            Map<Integer,Endpoint> genericMachines,Map<Integer,GenericMachineSelection> machineSelections,
            Map<Integer,StorageLayout> outputLayouts,List<FluidBinding> fluids,Map<String,ReceivingConfiguration> receiving) {
        this(plan,world,episode,player,dimension,revision,bindings,workbenches,choices,furnaces,furnaceSelections,storage,
                inputs,outputs,layouts,genericMachines,machineSelections,outputLayouts,fluids,receiving,Collections.<String,AutomaticAccess>emptyMap());
    }
    private StationBindings(ExecutionPlan plan,String world,String episode,String player,int dimension,long revision,
            List<Binding> bindings,Map<Integer,Endpoint> workbenches,Map<Integer,WorkbenchSelection> choices,
            Map<Integer,Endpoint> furnaces,Map<Integer,FurnaceSelection> furnaceSelections,List<Endpoint> storage,
            Map<Integer,MachineInputConfiguration> inputs,Map<Integer,Set<Integer>> outputs,Map<String,StorageLayout> layouts,
            Map<Integer,Endpoint> genericMachines,Map<Integer,GenericMachineSelection> machineSelections,
            Map<Integer,StorageLayout> outputLayouts,List<FluidBinding> fluids,Map<String,ReceivingConfiguration> receiving,
            Map<String,AutomaticAccess> automatic) {
        this(plan,world,episode,player,dimension,revision,bindings,workbenches,choices,furnaces,furnaceSelections,storage,
                inputs,outputs,layouts,genericMachines,machineSelections,outputLayouts,fluids,receiving,automatic,Collections.<Integer,OutputSelection>emptyMap(),Collections.<UnboundNode>emptyList(),Collections.<String>emptyList(),Collections.emptyList());
    }
    private StationBindings(ExecutionPlan plan,String world,String episode,String player,int dimension,long revision,
            List<Binding> bindings,Map<Integer,Endpoint> workbenches,Map<Integer,WorkbenchSelection> choices,
            Map<Integer,Endpoint> furnaces,Map<Integer,FurnaceSelection> furnaceSelections,List<Endpoint> storage,
            Map<Integer,MachineInputConfiguration> inputs,Map<Integer,Set<Integer>> outputs,Map<String,StorageLayout> layouts,
            Map<Integer,Endpoint> genericMachines,Map<Integer,GenericMachineSelection> machineSelections,
            Map<Integer,StorageLayout> outputLayouts,List<FluidBinding> fluids,Map<String,ReceivingConfiguration> receiving,
            Map<String,AutomaticAccess> automatic,Map<Integer,OutputSelection> selections,List<UnboundNode> unbound,List<String> order,
            List<GenericFluidPort.Address> fluidStores) {
        this(plan,world,episode,player,dimension,revision,bindings,workbenches,choices,furnaces,furnaceSelections,
                storage,inputs,outputs,layouts,genericMachines,machineSelections,outputLayouts,fluids,receiving,automatic,
                selections,unbound,order,fluidStores,false);
    }

    private final boolean executionStorage;
    private StationBindings(ExecutionPlan plan,String world,String episode,String player,int dimension,long revision,
            List<Binding> bindings,Map<Integer,Endpoint> workbenches,Map<Integer,WorkbenchSelection> choices,
            Map<Integer,Endpoint> furnaces,Map<Integer,FurnaceSelection> furnaceSelections,List<Endpoint> storage,
            Map<Integer,MachineInputConfiguration> inputs,Map<Integer,Set<Integer>> outputs,Map<String,StorageLayout> layouts,
            Map<Integer,Endpoint> genericMachines,Map<Integer,GenericMachineSelection> machineSelections,
            Map<Integer,StorageLayout> outputLayouts,List<FluidBinding> fluids,Map<String,ReceivingConfiguration> receiving,
            Map<String,AutomaticAccess> automatic,Map<Integer,OutputSelection> selections,List<UnboundNode> unbound,List<String> order,
            List<GenericFluidPort.Address> fluidStores,boolean executionStorage) {
        this.executionStorage=executionStorage;
        if(plan==null||revision<0||bindings==null||bindings.size()>TaskConfiguration.MAX_BINDINGS||workbenches==null||choices==null
                ||workbenches.size()>512||!workbenches.keySet().equals(choices.keySet())||furnaces==null||furnaceSelections==null
                ||furnaces.size()>512||!furnaces.keySet().equals(furnaceSelections.keySet())
                ||genericMachines==null||machineSelections==null||genericMachines.size()>512||!genericMachines.keySet().equals(machineSelections.keySet())
                ||outputLayouts==null||!genericMachines.keySet().containsAll(outputLayouts.keySet())){
            throw invalid("冻结计划或配置规模无效");}
        Set<Integer> machineNodes=new HashSet<Integer>(furnaces.keySet());
        for(Integer id:genericMachines.keySet()){if(!machineNodes.add(id)){throw invalid("同节点不能同时保存旧炉与通用机器权限");}}
        for(Integer id:workbenches.keySet()){if(machineNodes.contains(id)){throw invalid("同一节点不能同时保存工作台和机器权限");}}
        text(world);text(episode);text(player);
        if(!UUID.fromString(player).toString().equals(player)){throw invalid("玩家UUID不是规范形式");}
        this.plan=plan;worldKey=world;this.episode=episode;playerUuid=player;this.dimension=dimension;this.revision=revision;
        sharedStorage=storage!=null;
        if(storage==null){storage=Collections.emptyList();}
        if(storage.size()>128){throw invalid("共享仓储容器数量超限");}
        if(layouts==null||layouts.size()>896){throw invalid("通用库存布局数量超限");}
        Map<String,StorageLayout> retainedLayouts=new LinkedHashMap<String,StorageLayout>();
        Map<String,Endpoint> physicalLayouts=new LinkedHashMap<String,Endpoint>();
        for(Map.Entry<String,StorageLayout> entry:layouts.entrySet()){
            StorageLayout layout=entry.getValue();
            if(layout==null){throw invalid("通用库存布局缺失");}genericAnchor(layout.anchor,layout.slotCount);
            if(layout.anchor.inventorySlots!=layout.slotCount){throw invalid("通用库存端点未携带同一确认布局");}
            accessible(layout.accessible,layout.slotCount);
            sameStorageView(physicalLayouts,layout.anchor);
            if(!entry.getKey().equals(viewKey(layout.anchor))&&!entry.getKey().endsWith("|"+layout.anchor.physicalInventoryId())){throw invalid("通用库存布局身份不符");}
        }
        Set<String> slots=new HashSet<String>(),inventories=new HashSet<String>();
        Map<String,Endpoint> views=new LinkedHashMap<String,Endpoint>();
        for(Endpoint container:storage){
            storageEndpoint(container,layouts,retainedLayouts,0,usageKey(-1,Role.SOURCE,container));sameStorageView(views,container);
            if(!inventories.add(container.physicalInventoryId())){throw invalid("共享仓储容器重复");}
        }
        for(Binding binding:bindings){
            if(binding==null){throw invalid("存在空槽位绑定");}
            node(binding.stepNodeId);role(binding.role);storageEndpoint(binding.endpoint,layouts,retainedLayouts,-1,usageKey(binding.stepNodeId,binding.role,binding.endpoint));sameStorageView(views,binding.endpoint);
            if(sharedStorage&&binding.role==Role.SOURCE){
                if(!executionStorage){throw invalid("共享容器池不能混用旧逐节点来源槽");}
                if(overlappingStore(storage,binding.endpoint)!=null){throw invalid("共享仓储与旧逐槽来源重叠，请核对授权");}
            }
            slots.add(binding.endpoint.physicalSlotId());inventories.add(binding.endpoint.physicalInventoryId());
        }
        if(slots.size()>(retainedLayouts.isEmpty()?256:TaskConfiguration.MAX_BINDINGS)){throw invalid("配置物理槽超出有界预算");}
        // 复用既有配置的重复角色槽与同物理库存适配冲突校验；空编辑不伪造占位绑定。
        if(!bindings.isEmpty()){new TaskConfiguration(world,revision,bindings);}
        for(Map.Entry<Integer,Endpoint> station:workbenches.entrySet()){
            if(station.getKey()==null){throw invalid("工作台节点缺失");}
            validateChoice(station.getKey(),choices.get(station.getKey()));endpoint(station.getValue(),"minecraft-workbench",0);
            if(inventories.contains(station.getValue().physicalInventoryId())){throw invalid("同物理位置不能同时认证为单箱与工作台");}
            for(Endpoint machine:furnaces.values()){if(machine.physicalInventoryId().equals(station.getValue().physicalInventoryId())){throw invalid("同物理位置不能同时认证工作台与机器");}}
            for(Endpoint machine:genericMachines.values()){if(machine.physicalInventoryId().equals(station.getValue().physicalInventoryId())){throw invalid("同物理位置不能同时认证工作台与通用机器");}}
        }
        Map<String,String> machineTypes=new LinkedHashMap<String,String>();
        for(Map.Entry<Integer,Endpoint> station:furnaces.entrySet()){
            if(station.getKey()==null){throw invalid("熔炉节点缺失");}
            validateFurnace(station.getKey(),furnaceSelections.get(station.getKey()));furnaceStation(station.getValue());
            String previous=machineTypes.put(station.getValue().physicalInventoryId(),station.getValue().adapter);
            if(previous!=null&&!previous.equals(station.getValue().adapter)){throw invalid("同物理机器不能使用不同库存适配语义");}
            if(gtFurnace(station.getValue())&&(inputs==null||!inputs.containsKey(station.getKey()))){
                throw invalid("GT蒸汽炉须显式配置真实输入输出槽，不能继承原版默认0/2");
            }
            if(inventories.contains(station.getValue().physicalInventoryId())){throw invalid("同物理位置不能同时认证为单箱与熔炉");}
        }
        Map<Integer,StorageLayout> retainedOutputs=new LinkedHashMap<Integer,StorageLayout>();
        for(Map.Entry<Integer,Endpoint> station:genericMachines.entrySet()){
            if(station.getKey()==null){throw invalid("通用机器节点缺失");}
            validateGenericSelection(station.getKey(),machineSelections.get(station.getKey()));
            Endpoint anchor=station.getValue();StorageLayout layout=usageLayout(layouts,station.getKey(),Role.INPUT,anchor);
            storageEndpoint(anchor,layouts,retainedLayouts,0,usageKey(station.getKey(),Role.INPUT,anchor));
            if(inventories.contains(anchor.physicalInventoryId())||machineTypes.containsKey(anchor.physicalInventoryId())){
                throw invalid("同物理库存不能同时作为仓储、旧炉与通用机器");}
            sameStorageView(views,anchor);
            if(inputs==null||!inputs.containsKey(station.getKey())){throw invalid("通用机器不得继承旧炉默认输入输出");}
            StorageLayout outputLayout=outputLayouts.containsKey(station.getKey())?outputLayouts.get(station.getKey()):layout;
            validateGenericEdit(station.getKey(),anchor,layout,outputLayout,inputs.get(station.getKey()),outputs.get(station.getKey()));
            retainedOutputs.put(station.getKey(),outputLayout);
        }
        this.genericMachines=Collections.unmodifiableMap(new LinkedHashMap<Integer,Endpoint>(genericMachines));
        machineOutputLayouts=Collections.unmodifiableMap(retainedOutputs);
        Map<Integer,Endpoint> outputAnchors=new LinkedHashMap<Integer,Endpoint>();
        for(Map.Entry<Integer,StorageLayout> entry:retainedOutputs.entrySet()){outputAnchors.put(entry.getKey(),entry.getValue().anchor);}
        genericMachineOutputs=Collections.unmodifiableMap(outputAnchors);
        this.machineSelections=Collections.unmodifiableMap(new LinkedHashMap<Integer,GenericMachineSelection>(machineSelections));
        this.bindings=Collections.unmodifiableList(new ArrayList<Binding>(bindings));
        this.workbenches=Collections.unmodifiableMap(new LinkedHashMap<Integer,Endpoint>(workbenches));
        this.choices=Collections.unmodifiableMap(new LinkedHashMap<Integer,WorkbenchSelection>(choices));
        this.furnaces=Collections.unmodifiableMap(new LinkedHashMap<Integer,Endpoint>(furnaces));
        this.furnaceSelections=Collections.unmodifiableMap(new LinkedHashMap<Integer,FurnaceSelection>(furnaceSelections));
        this.storageContainers=Collections.unmodifiableList(new ArrayList<Endpoint>(storage));
        this.storageLayouts=Collections.unmodifiableMap(retainedLayouts);
        Map<String,Integer> counts=new LinkedHashMap<String,Integer>();
        Map<String,List<Integer>> accessSlots=new LinkedHashMap<String,List<Integer>>();
        for(Endpoint container:storage){counts.put(container.physicalInventoryId(),generic(container)?usageLayout(layouts,-1,Role.SOURCE,container).slotCount:27);}
        for(StorageLayout layout:retainedLayouts.values()){counts.put(layout.anchor.physicalInventoryId(),layout.slotCount);accessSlots.put(layout.anchor.physicalInventoryId(),layout.accessible);}
        for(Endpoint container:storage){accessSlots.put(container.physicalInventoryId(),generic(container)?usageLayout(layouts,-1,Role.SOURCE,container).accessible:allSlots(27));}
        storageSlotCounts=Collections.unmodifiableMap(counts);
        storageAccessibleSlots=Collections.unmodifiableMap(accessSlots);
        if(inputs==null||outputs==null||!inputs.keySet().equals(outputs.keySet())||!machineNodes.containsAll(inputs.keySet())){
            throw invalid("机器输入、输出编辑必须属于同一已选站点");
        }
        Map<Integer,MachineInputConfiguration> frozenInputs=new LinkedHashMap<Integer,MachineInputConfiguration>();
        Map<Integer,Set<Integer>> frozenOutputs=new LinkedHashMap<Integer,Set<Integer>>();
        for(Map.Entry<Integer,MachineInputConfiguration> input:inputs.entrySet()){
            if(genericMachines.containsKey(input.getKey())){
                Endpoint station=genericMachines.get(input.getKey());
                validateGenericEdit(input.getKey(),station,usageLayout(layouts,input.getKey(),Role.INPUT,station),retainedOutputs.get(input.getKey()),input.getValue(),outputs.get(input.getKey()));
            }else{validateMachineEdit(input.getKey(),furnaces.get(input.getKey()),input.getValue(),outputs.get(input.getKey()));}
            frozenInputs.put(input.getKey(),input.getValue());
            frozenOutputs.put(input.getKey(),Collections.unmodifiableSet(new TreeSet<Integer>(outputs.get(input.getKey()))));
        }
        machineInputs=Collections.unmodifiableMap(frozenInputs);machineOutputs=Collections.unmodifiableMap(frozenOutputs);
        this.fluidBindings=validateFluidBindings(fluids);
        if(fluidStores.size()>TaskConfiguration.MAX_BINDINGS){throw invalid("共享储液方块数量超限");}
        Set<String> anchors=new HashSet<>();
        for(GenericFluidPort.Address at:fluidStores){
            if(at==null||!world.equals(at.worldKey)||at.dimension!=dimension||at.side!=0||!anchors.add(at.physicalOwnerId())){
                throw invalid("共享储液方块重复或上下文不符");
            }
        }
        this.fluidStores=Collections.unmodifiableList(new ArrayList<>(fluidStores));
        this.automaticAccess=retainAutomaticAccess(automatic);
        receivingConfigurations=validateReceivingConfigurations(receiving);
        if(selections==null||selections.size()>512){throw invalid("输出检测元数据规模无效");}
        Map<Integer,OutputSelection> retainedSelections=new LinkedHashMap<Integer,OutputSelection>();
        for(Map.Entry<Integer,OutputSelection> entry:selections.entrySet()){
            Integer id=entry.getKey();OutputSelection selection=entry.getValue();
            if(id==null||selection==null){throw invalid("输出检测元数据缺失");}
            if(!machineNodes.contains(id)){continue;}
            ExecutionPlan.Node outputNode=node(id);
            Set<String> knownOutputs=new LinkedHashSet<String>();
            knownOutputs.add(outputNode.output);
            knownOutputs.addAll(outputNode.outputItemsPerRun.keySet());
            knownOutputs.addAll(outputNode.outputFluidsMbPerRun.keySet());
            Set<String> candidateChecks=new LinkedHashSet<String>(selection.candidates);candidateChecks.remove(selection.identity);
            Set<String> productChecks=new LinkedHashSet<String>(selection.products.keySet());productChecks.remove(selection.identity);
            if(!knownOutputs.containsAll(candidateChecks)||!knownOutputs.containsAll(productChecks)){
                throw invalid("逐产物输出检测含当前NEI未声明身份");
            }
            List<Integer> allowed=outputAccessible(id);allowed.removeAll(machineInput(id).materials.keySet());
            Set<Integer> effective=new TreeSet<Integer>(selection.range.effective(allowed,outputSlotCount(id)));
            if(!effective.equals(machineOutputSlots(id))){throw invalid("输出检测模式与保存物理槽范围不一致");}
            Set<Integer> productUnion=new TreeSet<>();
            for(Map.Entry<String,SlotSelectionRange> product:selection.products.entrySet()){
                Set<Integer> productSlots=new TreeSet<Integer>(product.getValue().effective(allowed,outputSlotCount(id)));
                if(productSlots.isEmpty()){throw invalid("逐产物输出检测不能为空");}
                productUnion.addAll(productSlots);
            }
            if(!productUnion.equals(effective)){throw invalid("逐产物输出检测范围与保存物理槽范围不一致");}
            retainedSelections.put(id,selection);
        }
        outputSelections=Collections.unmodifiableMap(retainedSelections);
        if(unbound==null||unbound.size()>MAX_UNBOUND_NODES){
            throw invalid("未配置节点数量无效");
        }
        Set<String> unboundIds=new HashSet<String>();
        for(UnboundNode node:unbound){
            if(node==null||!unboundIds.add(node.id)){throw invalid("未配置节点缺失或编号重复");}
        }
        unboundNodes=Collections.unmodifiableList(new ArrayList<UnboundNode>(unbound));
        if(order.size()>TaskConfiguration.MAX_BINDINGS){throw invalid("配置图节点过多");}
        Set<String> orderIds=new HashSet<String>();
        for(String id:order){
            if(id==null||id.isEmpty()||id.length()>256||!orderIds.add(id)){throw invalid("配置图顺序含重复或无效节点");}
        }
        graphOrder=Collections.unmodifiableList(new ArrayList<String>(order));
    }

    /** 节点专属编辑代表配置意图；缺参数的节点不能被静默排除。 */
    public List<Integer> configuredNodeIds() {
        Set<Integer> selected=new HashSet<Integer>(backpackConfiguredNodeIds());
        for(Binding binding:bindings){selected.add(binding.stepNodeId);}
        for(FluidBinding binding:fluidBindings){if(binding.role!=Role.SOURCE){selected.add(binding.stepNodeId);}}
        return orderedNodeIds(selected);
    }

    /** 背包任务只执行有实际加工站的步骤，历史收货槽不授予执行权限。 */
    public List<Integer> backpackConfiguredNodeIds() {
        Set<Integer> selected=new HashSet<Integer>(workbenches.keySet());
        selected.addAll(furnaces.keySet());selected.addAll(genericMachines.keySet());
        for(FluidBinding binding:fluidBindings){if(binding.role==Role.INPUT||binding.role==Role.OUTPUT){selected.add(binding.stepNodeId);}}
        return orderedNodeIds(selected);
    }
    private List<Integer> orderedNodeIds(Set<Integer> selected){
        List<Integer> ordered=new ArrayList<Integer>();
        for(ExecutionPlan.Step step:plan.steps){if(selected.contains(step.node.id)){ordered.add(step.node.id);}}
        return Collections.unmodifiableList(ordered);
    }
    public ExecutionPlan executionPlan(){return plan.scoped()?plan:selectExecutionOrder(configuredNodeIds());}
    List<Integer> backpackExecutionNodeIds(){return applyGraphOrder(backpackConfiguredNodeIds());}

    static boolean sameConfigurationTree(ExecutionPlan first,ExecutionPlan second){
        return first!=null&&second!=null&&configurationIdentity(first).equals(configurationIdentity(second));
    }

    /** 旧配置投影可能把普通叶重复写入 stockOnly，严格捕获时按当前只读树类型归一化。 */
    static boolean sameConfigurationTree(ExecutionPlan first,ExecutionPlan second,RecipeTreeSnapshot snapshot){
        if(first==null||second==null||snapshot==null){return false;}
        if(configurationIdentity(first,snapshot).equals(configurationIdentity(second))){return true;}
        // 配置投影是展示总需求，执行计划是每份用量。二者各自与同一现场快照核对。
        return first.configurationOnly&&!second.configurationOnly&&!first.scoped()&&!second.scoped()
                &&first.treeRoots.equals(second.treeRoots)&&first.stockOnlyTargets.equals(second.stockOnlyTargets)
                &&snapshot.matchesConfigurationPlan(first)&&snapshot.matchesConfigurationTree(second);
    }

    static Map<String,Object> configurationIdentity(ExecutionPlan plan){
        return configurationIdentity(planData(plan));
    }

    /** 书签只变数量时，保留站点与手动投料量，重新绑定当前树目标。 */
    StationBindings forCurrentTarget(ExecutionPlan current){
        return forCurrentTarget(current,null);
    }
    StationBindings forCurrentTarget(ExecutionPlan current,RecipeTreeSnapshot snapshot){
        if(plan==current){return this;}
        if(!(snapshot==null?sameConfigurationTree(plan,current):sameConfigurationTree(plan,current,snapshot))
                ||plan.scoped()!=current.scoped()||!plan.roots.equals(current.roots)
                ||!java.util.Objects.equals(plan.configuredNodeIds,current.configuredNodeIds)){
            throw invalid("当前合成树配方或配置范围已变化，请重新核对");
        }
        Map<Integer,WorkbenchSelection> workbenchChoices=new LinkedHashMap<Integer,WorkbenchSelection>();
        Map<Integer,FurnaceSelection> furnaceChoices=new LinkedHashMap<Integer,FurnaceSelection>();
        Map<Integer,GenericMachineSelection> genericChoices=new LinkedHashMap<Integer,GenericMachineSelection>();
        Map<Integer,MachineInputConfiguration> inputs=new LinkedHashMap<Integer,MachineInputConfiguration>();
        for(ExecutionPlan.Step step:current.treeSteps){
            int id=step.node.id;
            if(choices.containsKey(id)){workbenchChoices.put(id,choices.get(id).forCurrentTarget(step.node));}
            if(furnaceSelections.containsKey(id)){furnaceChoices.put(id,FurnaceSelection.fromCapturedNode(current,id));}
            if(machineSelections.containsKey(id)){genericChoices.put(id,GenericMachineSelection.fromCapturedNode(current,id));}
            if(machineInputs.containsKey(id)){
                inputs.put(id,rebindInput(current,machineInputs.get(id).toData(),plan.snapshotId,node(id).target,step.node.target,id));
            }
        }
        return new StationBindings(current,worldKey,episode,playerUuid,dimension,revision,bindings,workbenches,workbenchChoices,
                furnaces,furnaceChoices,sharedStorage?storageContainers:null,inputs,machineOutputs,storageLayouts,genericMachines,
                genericChoices,machineOutputLayouts,fluidBindings,receivingConfigurations,automaticAccess,outputSelections,unboundNodes,graphOrder,fluidStores);
    }

    private List<Integer> applyGraphOrder(List<Integer> selected){
        if(graphOrder.isEmpty()){return selected;}
        Map<String,Integer> remaining=new LinkedHashMap<String,Integer>();
        for(Integer id:selected){remaining.put(LogisticsConfigurationGraph.recipeId(id),id);}
        List<Integer> ordered=new ArrayList<Integer>();
        for(String key:graphOrder){
            Integer id=remaining.remove(key);
            if(id!=null){ordered.add(id);}
        }
        ordered.addAll(remaining.values());
        return ordered;
    }

    void validateBackpackOrder(){
        List<Integer> selected=backpackConfiguredNodeIds();
        if(!selected.isEmpty()){selectExecutionOrder(selected);}
    }

    private ExecutionPlan selectExecutionOrder(List<Integer> selected){
        List<Integer> ordered=applyGraphOrder(selected);
        ExecutionPlan standard=plan.selectConfiguredNodes(selected);
        return plan.orderedConfiguredNodes()||!standard.configuredNodeIds.equals(ordered)
                ?plan.selectOrderedConfiguredNodes(ordered):standard;
    }

    /** 冻结配置子集，保留完整树；原配置继续用于编辑，不把完整捕获变成执行授权。 */
    public StationBindings executionBindings() {
        String blocked=unboundStartReason();
        if(!blocked.isEmpty()){throw invalid(blocked);}
        if(plan.scoped()){validateExecutionParameters();return this;}
        StationBindings result=freezeExecutionBindings(executionPlan(),bindings);
        result.validateExecutionParameters();return result;
    }

    public StationBindings backpackExecutionBindings() {
        String blocked=unboundStartReason();
        if(!blocked.isEmpty()){throw invalid(blocked);}
        ExecutionPlan selected=selectExecutionOrder(backpackConfiguredNodeIds());
        List<Binding> sources=new ArrayList<Binding>();
        for(Binding binding:bindings){
            if(binding.role==Role.SOURCE&&selected.configuredNodeIds.contains(binding.stepNodeId)){sources.add(binding);}
        }
        StationBindings result=freezeExecutionBindings(selected,sources);
        result.backpackConfiguration();return result;
    }

    private StationBindings freezeExecutionBindings(ExecutionPlan selected,List<Binding> retained){
        Map<Integer,MachineInputConfiguration> inputs=new LinkedHashMap<Integer,MachineInputConfiguration>();
        for(Map.Entry<Integer,MachineInputConfiguration> entry:machineInputs.entrySet()){
            inputs.put(entry.getKey(),MachineInputConfiguration.fromData(selected,entry.getValue().toData()));
        }
        List<FluidBinding> fluids=new ArrayList<FluidBinding>();
        for(FluidBinding binding:fluidBindings){if(selected.configuredNodeIds.contains(binding.stepNodeId)){fluids.add(binding);}}
        List<GenericFluidPort.Address> stores=new ArrayList<>(fluidStores);
        preserveStores(stores,fluidBindings,fluids,storageContainers);
        return new StationBindings(selected,worldKey,episode,playerUuid,dimension,revision,retained,workbenches,choices,
                furnaces,furnaceSelections,sharedStorage?storageContainers:null,inputs,machineOutputs,storageLayouts,
                genericMachines,machineSelections,machineOutputLayouts,fluids,receivingFor(retained),automaticAccess,outputSelections,unboundNodes,graphOrder,stores);
    }
    private void validateExecutionParameters(){
        for(ExecutionPlan.Step step:plan.steps){int id=step.node.id;
            if(!backpackConfiguredNodeIds().contains(id)){
                throw invalid("步骤"+id+"尚未配置加工位置；点选对象后为此步骤配置工作台或机器");
            }
        }
        if(hasLogisticsMachines()){logisticsConfiguration();}else{executionConfiguration();}
    }

    public static StationBindings empty(ExecutionPlan plan,String world,String episode,String player,int dimension) {
        return new StationBindings(plan,world,episode,player,dimension,0,Collections.<Binding>emptyList(),
                Collections.<Integer,Endpoint>emptyMap(),Collections.<Integer,WorkbenchSelection>emptyMap());
    }

    StationBindings addUnboundNode(UnboundKind kind) {
        List<UnboundNode> updated=new ArrayList<UnboundNode>(unboundNodes);
        updated.add(new UnboundNode(UNBOUND_PREFIX+UUID.randomUUID(),kind));
        return withUnboundNodes(updated);
    }

    StationBindings removeUnboundNode(String id) {
        List<UnboundNode> updated=new ArrayList<UnboundNode>(unboundNodes);
        boolean removed=updated.removeIf(node->node.id.equals(id));
        return removed?withUnboundNodes(updated):this;
    }

    String unboundStartReason() {
        if(unboundNodes.isEmpty()){return "";}
        UnboundNode first=unboundNodes.get(0);
        String other=unboundNodes.size()>1?"，另有 "+(unboundNodes.size()-1)+" 个节点待配置":"";
        return "请先完成或删除"+first.label(0)+other;
    }

    private StationBindings withUnboundNodes(List<UnboundNode> updated) {
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),bindings,
                workbenches,choices,furnaces,furnaceSelections,sharedStorage?storageContainers:null,machineInputs,machineOutputs,
                storageLayouts,genericMachines,machineSelections,machineOutputLayouts,fluidBindings,receivingConfigurations,
                automaticAccess,outputSelections,updated,graphOrder,fluidStores);
    }

    StationBindings withGraphOrder(List<String> order){
        if(graphOrder.equals(order)){return this;}
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),bindings,
                workbenches,choices,furnaces,furnaceSelections,sharedStorage?storageContainers:null,machineInputs,machineOutputs,
                storageLayouts,genericMachines,machineSelections,machineOutputLayouts,fluidBindings,receivingConfigurations,
                automaticAccess,outputSelections,unboundNodes,order,fluidStores);
    }

    /** 可复用的只有明确添加的整仓及储液位置。逐槽、逐流体旧来源仍属于原节点。 */
    StationBindings storageOnly(){
        return empty(plan,worldKey,episode,playerUuid,dimension).withStorageFrom(this);
    }
    StationBindings withoutStorage(){
        if(storageContainers.isEmpty()&&fluidStores.isEmpty()){return this;}
        return withStorage(Collections.emptyList(),storageLayouts,automaticAccess,Collections.emptyList(),false);
    }
    private StationBindings withStorage(List<Endpoint> items,Map<String,StorageLayout> layouts,
            Map<String,AutomaticAccess> automatic,List<GenericFluidPort.Address> tanks,boolean forRun){
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),bindings,
                workbenches,choices,furnaces,furnaceSelections,sharedStorage||!items.isEmpty()?items:null,
                machineInputs,machineOutputs,layouts,genericMachines,machineSelections,machineOutputLayouts,
                fluidBindings,receivingConfigurations,automatic,outputSelections,unboundNodes,graphOrder,tanks,forRun);
    }
    /** 合并只去除完全一致的授权。布局、访问面或双箱覆盖范围冲突必须重新确认。 */
    StationBindings withStorageFrom(StationBindings other){return withStorageFrom(other,false);}
    StationBindings withStorageFrom(StationBindings other,boolean forRun){
        if(other==null||!worldKey.equals(other.worldKey)||!playerUuid.equals(other.playerUuid)||dimension!=other.dimension){
            throw invalid("仓储配置不属于当前世界、玩家或维度");
        }
        List<Endpoint> items=new ArrayList<>(storageContainers);
        Map<String,StorageLayout> layouts=new LinkedHashMap<>(storageLayouts);
        Map<String,AutomaticAccess> automatic=new LinkedHashMap<>(automaticAccess);
        for(Endpoint anchor:other.storageContainers){
            String key=automaticKey(-1,Role.SOURCE,anchor);
            AutomaticAccess access=other.automaticAccess.get(key);
            Endpoint old=overlappingStore(items,anchor);
            if(old!=null){
                AutomaticAccess current=automatic.get(key);
                if(!old.toData().equals(anchor.toData())||!storageAccessibleSlots(old).equals(other.storageAccessibleSlots(anchor))
                        ||(current==null?access!=null:access==null||!current.sides.equals(access.sides))){
                    throw invalid("重复仓储的布局或访问权限不同，请检查仓储配置");
                }
                continue;
            }
            items.add(anchor);
            if(generic(anchor)){layouts.put(usageKey(-1,Role.SOURCE,anchor),usageLayout(other.storageLayouts,-1,Role.SOURCE,anchor));}
            if(access!=null){automatic.put(key,access);}
        }
        List<GenericFluidPort.Address> tanks=new ArrayList<>(fluidStores);
        Set<String> positions=new HashSet<>();
        for(GenericFluidPort.Address at:tanks){positions.add(at.physicalOwnerId());}
        for(GenericFluidPort.Address at:other.fluidStores){if(positions.add(at.physicalOwnerId())){tanks.add(at);}}
        if(items.size()==storageContainers.size()&&tanks.size()==fluidStores.size()){return this;}
        return withStorage(items,layouts,automatic,tanks,forRun);
    }
    private static Endpoint overlappingStore(List<Endpoint> items,Endpoint anchor){
        for(Endpoint old:items){
            if(old.includesBlock(anchor.x,anchor.y,anchor.z)
                    ||anchor.doubleChestAxis==1&&old.includesBlock(anchor.x+1,anchor.y,anchor.z)
                    ||anchor.doubleChestAxis==2&&old.includesBlock(anchor.x,anchor.y,anchor.z+1)){
                if(!old.physicalInventoryId().equals(anchor.physicalInventoryId())){throw invalid("仓储与双箱范围重叠，请重新确认");}
                return old;
            }
        }
        return null;
    }

    /** 独立仓储记录不带原书签、计划、运行代次、库存或机器配置。 */
    static Map<String,Object> storageData(StationBindings value){
        List<Object> items=new ArrayList<>(),tanks=new ArrayList<>();
        for(Endpoint anchor:value.storageContainers){
            List<Object> sides=new ArrayList<>();
            AutomaticAccess access=value.automaticAccess.get(automaticKey(-1,Role.SOURCE,anchor));
            if(access!=null){
                for(Map.Entry<Integer,List<Integer>> side:access.sides.entrySet()){
                    sides.add(data("side",side.getKey(),"slots",side.getValue()));
                }
            }
            items.add(data("endpoint",anchor.toData(),"slots",value.storageAccessibleSlots(anchor),"sides",Collections.unmodifiableList(sides)));
        }
        for(GenericFluidPort.Address at:value.fluidStores){tanks.add(at.toData());}
        return data("schema",1,"worldKey",value.worldKey,"playerUuid",value.playerUuid,"dimension",value.dimension,
                "items",Collections.unmodifiableList(items),"tanks",Collections.unmodifiableList(tanks));
    }
    private static void requireStorageOwner(Map<String,Object> value,String world,int dimension,String player){
        fields(value,"schema","worldKey","playerUuid","dimension","items","tanks");
        if(storageInteger(value.get("schema"))!=1||!world.equals(value.get("worldKey"))
                ||!player.equals(value.get("playerUuid"))||dimension!=storageInteger(value.get("dimension"))){
            throw invalid("仓储配置版本、世界、玩家或维度不符");
        }
    }
    static StationBindings storageFromData(Map<String,Object> value,StationBindings context){
        requireStorageOwner(value,context.worldKey,context.dimension,context.playerUuid);
        List<Endpoint> items=new ArrayList<>();
        Map<String,StorageLayout> layouts=new LinkedHashMap<>();
        Map<String,AutomaticAccess> automatic=new LinkedHashMap<>();
        for(Object raw:list(value.get("items"),128)){
            Map<String,Object> item=map(raw);fields(item,"endpoint","slots","sides");
            Endpoint anchor=Endpoint.fromData(map(item.get("endpoint")));
            if(overlappingStore(items,anchor)!=null){throw invalid("仓储配置包含重复容器");}
            items.add(anchor);
            List<Integer> slots=storageSlots(item.get("slots"));
            if(generic(anchor)){
                layouts.put(usageKey(-1,Role.SOURCE,anchor),new StorageLayout(anchor,anchor.inventorySlots,accessible(slots,anchor.inventorySlots)));
            }else if(!slots.equals(allSlots(27))){throw invalid("旧普通箱必须保持完整布局");}
            Map<Integer,List<Integer>> sides=new LinkedHashMap<>();
            for(Object candidate:list(item.get("sides"),7)){
                Map<String,Object> side=map(candidate);fields(side,"side","slots");
                if(sides.put(storageInteger(side.get("side")),storageSlots(side.get("slots")))!=null){throw invalid("仓储访问面重复");}
            }
            if(!sides.isEmpty()){
                AutomaticAccess access=new AutomaticAccess(-1,Role.SOURCE,anchor,sides);
                automatic.put(access.key(),access);
            }
        }
        List<GenericFluidPort.Address> tanks=new ArrayList<>();
        for(Object raw:list(value.get("tanks"),TaskConfiguration.MAX_BINDINGS)){tanks.add(GenericFluidPort.Address.fromData(map(raw)));}
        return empty(context.plan,context.worldKey,context.episode,context.playerUuid,context.dimension).withStorage(items,layouts,automatic,tanks,false);
    }
    private static List<Integer> storageSlots(Object raw){
        List<Integer> slots=new ArrayList<>();
        for(Object slot:list(raw,4096)){slots.add(storageInteger(slot));}
        return slots;
    }
    private static int storageInteger(Object raw){return raw instanceof Integer?(Integer)raw:integer(raw);}

    /** 仅在存档副本的暂存数据中迁移仓储。逐个核实端点归属后再整体替换。 */
    static void rebindStorageWorld(Map<String,Object> value,String from,String to,int dimension,String player){
        requireStorageOwner(value,from,dimension,player);
        List<Object> items=new ArrayList<>(),tanks=new ArrayList<>();
        for(Object raw:list(value.get("items"),128)){
            Map<String,Object> item=map(raw);fields(item,"endpoint","slots","sides");
            Map<String,Object> endpoint=map(item.get("endpoint"));
            rebindEndpoint(endpoint,from,to,dimension);
            item.put("endpoint",endpoint);items.add(item);
        }
        for(Object raw:list(value.get("tanks"),TaskConfiguration.MAX_BINDINGS)){
            Map<String,Object> tank=map(raw);
            rebindEndpoint(tank,from,to,dimension);tanks.add(tank);
        }
        value.put("worldKey",to);value.put("items",items);value.put("tanks",tanks);
    }

    StationBindings putFluidStore(GenericFluidPort.Address at){
        for(GenericFluidPort.Address stored:fluidStores){if(stored.physicalOwnerId().equals(at.physicalOwnerId())){return this;}}
        List<GenericFluidPort.Address> changed=new ArrayList<>(fluidStores);
        changed.add(at);
        return withStores(changed,fluidBindings);
    }
    private StationBindings withStores(List<GenericFluidPort.Address> stores,List<FluidBinding> fluids){
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),bindings,workbenches,choices,
                furnaces,furnaceSelections,sharedStorage?storageContainers:null,machineInputs,machineOutputs,storageLayouts,
                genericMachines,machineSelections,machineOutputLayouts,fluids,receivingFor(bindings),automaticAccess,outputSelections,
                unboundNodes,graphOrder,stores);
    }
    /** 动态仓储按位置授权。删除时同时撤销同一位置的旧取液来源，保留加工和交付用途。 */
    public StationBindings removeStorageContainer(ConfigurationDraft.Marker at){
        return removeStorageNode(at,false);
    }
    StationBindings removeStorageNode(ConfigurationDraft.Marker at,boolean fluidOnly){
        if(at==null||at.dimension!=dimension){throw invalid("仓储位置维度不符");}
        StationBindings changed=fluidOnly?this:removeItemStore(at);
        // 历史逐槽来源独立授权，删除其卡片时不能连带删除同址的储液来源。
        if(!sharedStorage&&changed!=this){return changed;}
        List<GenericFluidPort.Address> stores=new ArrayList<>(fluidStores);
        List<FluidBinding> fluids=new ArrayList<>(fluidBindings);
        boolean removed=stores.removeIf(p->p.x==at.x&&p.y==at.y&&p.z==at.z);
        removed|=fluids.removeIf(b->b.role==Role.SOURCE&&b.address.x==at.x&&b.address.y==at.y&&b.address.z==at.z);
        return removed?changed.withStores(stores,fluids):changed;
    }
    /** SOURCE为整份计划共享同身份池；机器角色替换当前节点该流体的唯一接口。 */
    public StationBindings putFluidPort(int nodeId,Role role,String fluidIdentity,GenericFluidPort.Address address) {
        fluidPort(nodeId,role,fluidIdentity,address);
        List<FluidBinding> changed=new ArrayList<FluidBinding>();boolean existing=false;
        for(FluidBinding binding:fluidBindings){
            boolean same=binding.role==role&&binding.fluidIdentity.equals(fluidIdentity)
                    &&(role==Role.SOURCE||binding.stepNodeId==nodeId);
            if(same&&binding.address.toData().equals(address.toData())){existing=true;}
            if(!(same&&role!=Role.SOURCE)){changed.add(binding);}
        }
        if(existing){return this;}
        if(role==Role.SOURCE){
            for(ExecutionPlan.Step step:plan.steps){if(acceptsSourceFluid(step.node,fluidIdentity)){
                changed.add(new FluidBinding(step.node.id,role,fluidIdentity,address));
            }}
        }else{changed.add(new FluidBinding(nodeId,role,fluidIdentity,address));}
        return withFluids(changed);
    }
    public StationBindings removeFluidPort(int nodeId,Role role,String fluidIdentity,GenericFluidPort.Address address) {
        fluidPort(nodeId,role,fluidIdentity,address);List<FluidBinding> changed=new ArrayList<FluidBinding>();
        for(FluidBinding binding:fluidBindings){
            if(binding.role==role&&binding.fluidIdentity.equals(fluidIdentity)&&(role==Role.SOURCE||binding.stepNodeId==nodeId)
                    &&binding.address.toData().equals(address.toData())){continue;}changed.add(binding);
        }
        return changed.size()==fluidBindings.size()?this:withFluids(changed);
    }
    private StationBindings withFluids(List<FluidBinding> fluids){return withStores(fluidStores,fluids);}
    // 仓储按真实可取的身份授权，机器输入仍按树选项绑定，产物严格匹配。
    static boolean acceptsSourceFluid(ExecutionPlan.Node node,String identity){
        if(node.fluidInputsMbPerRun.containsKey(identity)){return true;}
        for(List<String> choices:node.verifiedFluidAlternatives.values()){if(choices.contains(identity)){return true;}}
        return false;
    }
    private void fluidPort(int nodeId,Role role,String identity,GenericFluidPort.Address address){
        ExecutionPlan.Node current=node(nodeId);
        boolean resource=role==Role.OUTPUT?current.outputKind==ExecutionPlan.OutputKind.FLUID_MB&&current.output.equals(identity)
                :role==Role.SOURCE?acceptsSourceFluid(current,identity):role==Role.INPUT&&current.fluidInputsMbPerRun.containsKey(identity);
        if(!resource||address==null
                ||!worldKey.equals(address.worldKey)||dimension!=address.dimension){throw invalid("流体角色、身份或侧面不属于当前计划和世界");}
    }
    private List<FluidBinding> validateFluidBindings(List<FluidBinding> fluids){
        if(fluids==null||fluids.size()>TaskConfiguration.MAX_BINDINGS||bindings.size()+fluids.size()>TaskConfiguration.MAX_BINDINGS){throw invalid("流体角色配置规模超限");}
        Set<String> unique=new HashSet<String>(),targets=new HashSet<String>(),owners=new HashSet<String>();
        Map<String,Set<Integer>> pools=new LinkedHashMap<String,Set<Integer>>();Map<String,String> poolFluids=new LinkedHashMap<String,String>();
        for(FluidBinding binding:fluids){
            if(binding==null){throw invalid("流体配置含空项");}fluidPort(binding.stepNodeId,binding.role,binding.fluidIdentity,binding.address);
            String identity=binding.fluidIdentity.length()+":"+binding.fluidIdentity;
            String pool=identity+":"+binding.address.physicalOwnerId()+":"+binding.address.side;
            if(!unique.add(binding.stepNodeId+":"+binding.role+":"+pool)){throw invalid("重复流体角色侧面");}
            owners.add(binding.address.physicalOwnerId());
            if(binding.role!=Role.SOURCE){if(!targets.add(binding.stepNodeId+":"+binding.role+":"+identity)){throw invalid("同节点每种流体只能指定一个机器角色端口");}}
            else{Set<Integer> nodes=pools.get(pool);if(nodes==null){nodes=new HashSet<Integer>();pools.put(pool,nodes);poolFluids.put(pool,binding.fluidIdentity);}nodes.add(binding.stepNodeId);}
        }
        if(owners.size()>128){throw invalid("流体物理端口超过128个预算");}
        for(Map.Entry<String,Set<Integer>> pool:pools.entrySet()){
            Set<Integer> expected=new HashSet<Integer>();for(ExecutionPlan.Step step:plan.steps){if(acceptsSourceFluid(step.node,poolFluids.get(pool.getKey()))){expected.add(step.node.id);}}
            if(!pool.getValue().equals(expected)){throw invalid("共享流体源必须覆盖完整计划的全部同身份需求节点");}
        }
        return Collections.unmodifiableList(new ArrayList<FluidBinding>(fluids));
    }
    private boolean hasFluidPlan(){for(ExecutionPlan.Step step:plan.steps){if(step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB||!step.node.fluidInputsMbPerRun.isEmpty()){return true;}}return false;}
    private boolean hasFluidOutput(){for(ExecutionPlan.Step step:plan.treeSteps){if(step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB){return true;}}return false;}

    private static final class AutomaticAccess {
        final int node;final Role role;final Endpoint anchor;final Map<Integer,List<Integer>> sides;
        AutomaticAccess(int node,Role role,Endpoint anchor,Map<Integer,List<Integer>> sides){
            if(anchor==null||!generic(anchor)||anchor.slot!=0||anchor.inventorySlots<1||sides==null||sides.isEmpty()||sides.size()>7
                    ||role!=Role.SOURCE&&role!=Role.INPUT&&role!=Role.OUTPUT&&role!=Role.DEPOSIT
                    ||role==Role.SOURCE&&node!= -1||role!=Role.SOURCE&&(node<0||node>=512)){throw invalid("自动访问面用途或完整布局无效");}
            this.node=node;this.role=role;this.anchor=anchor;
            Map<Integer,List<Integer>> checked=new java.util.TreeMap<Integer,List<Integer>>();
            for(Map.Entry<Integer,List<Integer>> entry:sides.entrySet()){
                if(entry.getKey()==null||entry.getKey()< -1||entry.getKey()>5){throw invalid("自动访问面越界");}
                checked.put(entry.getKey(),accessible(entry.getValue(),anchor.inventorySlots));
            }
            if(checked.containsKey(-1)&&checked.size()!=1){throw invalid("普通库存不能混用侧面候选");}
            this.sides=Collections.unmodifiableMap(checked);
        }
        String key(){return automaticKey(node,role,anchor);}
    }
    private static String automaticKey(int node,Role role,Endpoint anchor){return node+"|"+role+"|"+anchor.physicalInventoryId();}
    /** 仅为本次明确用途保存正规读回的候选面；旧用途无记录就保原固定面。 */
    public StationBindings withAutomaticAccess(int nodeId,Role role,Endpoint anchor,Map<Integer,List<Integer>> sides){
        AutomaticAccess value=new AutomaticAccess(nodeId,role,anchor,sides);
        Map<String,AutomaticAccess> changed=new LinkedHashMap<String,AutomaticAccess>(automaticAccess);changed.put(value.key(),value);
        StationBindings result=new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),bindings,workbenches,choices,furnaces,furnaceSelections,
                sharedStorage?storageContainers:null,machineInputs,machineOutputs,storageLayouts,genericMachines,machineSelections,machineOutputLayouts,
                fluidBindings,receivingFor(bindings),changed,outputSelections,unboundNodes,graphOrder,fluidStores);
        if(!result.automaticAccess.containsKey(value.key())){throw invalid("自动候选面不属于当前已保存用途");}
        return result;
    }
    private Map<String,AutomaticAccess> retainAutomaticAccess(Map<String,AutomaticAccess> supplied){
        if(supplied==null||supplied.size()>2048){throw invalid("自动访问面用途数量超限");}
        Map<String,AutomaticAccess> retained=new LinkedHashMap<String,AutomaticAccess>();
        for(Map.Entry<String,AutomaticAccess> entry:supplied.entrySet()){
            AutomaticAccess value=entry.getValue();if(value==null||!entry.getKey().equals(value.key())){throw invalid("自动访问面身份不符");}
            Endpoint expected=null;
            if(value.role==Role.SOURCE){for(Endpoint container:storageContainers){if(container.physicalInventoryId().equals(value.anchor.physicalInventoryId())){expected=container;}}}
            else if(value.role==Role.INPUT){expected=genericMachines.get(value.node);}
            else if(value.role==Role.OUTPUT){expected=genericMachineOutputs.get(value.node);}
            else{for(Binding binding:bindings){if(binding.stepNodeId==value.node&&binding.role==Role.DEPOSIT
                    &&binding.endpoint.physicalInventoryId().equals(value.anchor.physicalInventoryId())){expected=storageSlot(binding.endpoint,binding.endpoint.inventorySlots,0);break;}}}
            if(expected!=null&&expected.toData().equals(value.anchor.toData())){retained.put(entry.getKey(),value);}
        }
        return Collections.unmodifiableMap(retained);
    }
    private List<Binding> automaticBindings(List<Binding> original){
        if(automaticAccess.isEmpty()){return original;}
        List<Binding> result=new ArrayList<Binding>();Set<String> unique=new HashSet<String>(),sourceGroups=new HashSet<String>();
        for(Binding binding:original){
            AutomaticAccess access=automaticAccess.get(automaticKey(binding.role==Role.SOURCE?-1:binding.stepNodeId,binding.role,binding.endpoint));
            if(access==null){addAutomaticBinding(result,unique,binding);continue;}
            if(binding.role==Role.SOURCE&&!sourceGroups.add(binding.stepNodeId+"|"+binding.endpoint.physicalInventoryId())){continue;}
            boolean covered=false;
            for(Map.Entry<Integer,List<Integer>> side:access.sides.entrySet()){
                if(binding.role==Role.SOURCE){
                    for(Integer slot:side.getValue()){addAutomaticBinding(result,unique,new Binding(binding.stepNodeId,binding.role,
                            binding.endpoint.inventorySlot(binding.endpoint.inventorySlots,slot,side.getKey())));}
                    covered=true;
                }else if(side.getValue().contains(binding.endpoint.slot)){
                    covered=true;addAutomaticBinding(result,unique,new Binding(binding.stepNodeId,binding.role,
                            binding.endpoint.inventorySlot(binding.endpoint.inventorySlots,binding.endpoint.slot,side.getKey())));
                }
            }
            if(!covered){throw invalid("自动访问候选没有覆盖已选物理槽");}
        }
        return result;
    }
    private static void addAutomaticBinding(List<Binding> result,Set<String> unique,Binding binding){
        String key=binding.stepNodeId+"|"+binding.role+"|"+binding.endpoint.physicalSlotId()+"|"+binding.endpoint.side;
        if(unique.add(key)){if(result.size()>=TaskConfiguration.MAX_BINDINGS){throw invalid("自动访问面展开超过角色绑定预算，未截断");}result.add(binding);}
    }

    /** 只保存当前正规接口读回后由玩家确认的容器布局，不带任何物品数量。 */
    public StationBindings putStorageContainer(Endpoint anchor,int slotCount) {
        return putStorageContainer(anchor,slotCount,allSlots(slotCount));
    }
    public StationBindings putStorageContainer(Endpoint anchor,int slotCount,List<Integer> visible) {
        if(!generic(anchor)){endpoint(anchor,"minecraft-chest",0);if(slotCount!=27){throw invalid("旧普通箱协议不能扩为通用布局");}}
        else{anchor=canonicalAnchor(anchor,slotCount);}
        List<Integer> accessSlots=accessible(visible,slotCount);
        if(anchor.doubleChestAxis!=0){
            // 只有这次明确重选整箱，才用新的 54 格授权替换此前保存的半箱来源。
            StationBindings cleaned=this;
            for(Endpoint old:storageContainers){
                if(old.doubleChestAxis==0&&anchor.includesBlock(old.x,old.y,old.z)){
                    cleaned=cleaned.removeItemStore(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,dimension,old.x,old.y,old.z,-1));
                }
            }
            if(cleaned!=this){return cleaned.putStorageContainer(anchor,slotCount,accessSlots);}
        }
        for(Endpoint current:storageContainers){if(current.physicalInventoryId().equals(anchor.physicalInventoryId())){
            if(!current.toData().equals(anchor.toData())||storageSlotCount(current)!=slotCount
                    ||!storageAccessibleSlots.get(current.physicalInventoryId()).equals(accessSlots)){throw invalid("已选容器的访问面或布局已变化，须移除后重新确认");}
            return this;
        }}
        Map<String,StorageLayout> layouts=withLayout(anchor,slotCount,accessSlots,-1,Role.SOURCE);
        List<Endpoint> changed=new ArrayList<Endpoint>(storageContainers);changed.add(anchor);
        List<Binding> retained=new ArrayList<Binding>();for(Binding binding:bindings){if(binding.role!=Role.SOURCE){retained.add(binding);}}
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),retained,
                workbenches,choices,furnaces,furnaceSelections,changed,machineInputs,machineOutputs,layouts,genericMachines,machineSelections,machineOutputLayouts,fluidBindings,receivingFor(retained),automaticAccess,outputSelections,unboundNodes,graphOrder,fluidStores);
    }
    public int storageSlotCount(Endpoint anchor) {
        if(anchor==null){throw invalid("缺少容器布局锚点");}
        if(!generic(anchor)){endpoint(anchor,"minecraft-chest",26);return 27;}
        StorageLayout layout=null;for(StorageLayout candidate:storageLayouts.values()){if(samePhysicalLayout(candidate.anchor,anchor)){layout=candidate;break;}}
        if(layout==null||anchor.slot>=layout.slotCount){throw invalid("通用容器尚无同访问面明确布局");}
        return layout.slotCount;
    }
    /** 用途访问面的明确槽表；公开physical map仅保共享来源兼容视图。 */
    public List<Integer> storageAccessibleSlots(Endpoint anchor) {
        int count=storageSlotCount(anchor);
        if(!generic(anchor)){return allSlots(count);}StorageLayout layout=usageLayout(storageLayouts,-1,Role.SOURCE,anchor);
        if(layout==null){for(StorageLayout candidate:storageLayouts.values()){if(sameView(candidate.anchor,anchor)){layout=candidate;break;}}}
        if(layout==null){throw invalid("此访问面缺少明确槽范围");}return layout.accessible;
    }
    public List<Integer> storageAccessibleSlots(int nodeId,Role role,Endpoint anchor) {
        int count=storageSlotCount(anchor);if(!generic(anchor)){return allSlots(count);}
        StorageLayout layout=role==Role.OUTPUT?machineOutputLayouts.get(nodeId):usageLayout(storageLayouts,nodeId,role,anchor);if(layout==null){throw invalid("此用途缺少明确访问槽范围");}return layout.accessible;
    }
    public StationBindings replaceSlots(int nodeId,Role role,Endpoint anchor,int slotCount,List<Integer> slots) {
        StorageLayout current=anchor==null?null:usageLayout(storageLayouts,nodeId,role,anchor);
        if(current==null&&anchor!=null){for(StorageLayout candidate:storageLayouts.values()){if(sameView(candidate.anchor,anchor)){current=candidate;break;}}}
        return replaceSlots(nodeId,role,anchor,slotCount,current==null?allSlots(slotCount):current.accessible,slots);
    }
    public StationBindings putReceivingConfiguration(int nodeId,Endpoint anchor,int slotCount,List<Integer> visible,
            SlotSelectionRange.Mode mode,List<Integer> selected) {
        SlotSelectionRange range=SlotSelectionRange.of(mode,selected);
        List<Integer> expanded=range.effective(visible,slotCount);
        if(expanded.isEmpty()){throw invalid("此接收容器没有可用输入槽位");}
        StationBindings changed=replaceSlots(nodeId,Role.DEPOSIT,anchor,slotCount,visible,expanded);
        Map<String,ReceivingConfiguration> receiving=new LinkedHashMap<String,ReceivingConfiguration>(changed.receivingConfigurations);
        receiving.put(receivingKey(nodeId,anchor),new ReceivingConfiguration(range,slotCount,visible));
        return new StationBindings(changed.plan,changed.worldKey,changed.episode,changed.playerUuid,changed.dimension,changed.revision,
                changed.bindings,changed.workbenches,changed.choices,changed.furnaces,changed.furnaceSelections,changed.sharedStorage?changed.storageContainers:null,
                changed.machineInputs,changed.machineOutputs,changed.storageLayouts,changed.genericMachines,changed.machineSelections,
                changed.machineOutputLayouts,changed.fluidBindings,receiving,changed.automaticAccess,changed.outputSelections,changed.unboundNodes,changed.graphOrder,changed.fluidStores);
    }
    public SlotSelectionRange receivingRange(int nodeId,Endpoint anchor){
        node(nodeId);if(anchor==null){throw invalid("接收容器缺失");}
        ReceivingConfiguration value=receivingConfigurations.get(receivingKey(nodeId,anchor));
        return value==null?null:value.range;
    }
    private static String receivingKey(int nodeId,Endpoint anchor){return nodeId+"|"+anchor.physicalInventoryId();}
    private Map<String,ReceivingConfiguration> receivingFor(List<Binding> changed){return receivingFor(changed,null);}
    private Map<String,ReceivingConfiguration> receivingFor(List<Binding> changed,String reset){
        Map<String,ReceivingConfiguration> retained=new LinkedHashMap<String,ReceivingConfiguration>();
        for(Binding binding:changed){
            if(binding.role!=Role.DEPOSIT){continue;}
            String key=receivingKey(binding.stepNodeId,binding.endpoint);
            if(!key.equals(reset)&&receivingConfigurations.containsKey(key)){retained.put(key,receivingConfigurations.get(key));}
        }
        return retained;
    }
    /** 旧绑定只有固定槽授权；没有显式模式时绝不推断成全部。 */
    private Map<String,ReceivingConfiguration> validateReceivingConfigurations(Map<String,ReceivingConfiguration> supplied){
        Map<String,List<Integer>> groups=new LinkedHashMap<String,List<Integer>>();
        Map<String,Endpoint> anchors=new LinkedHashMap<String,Endpoint>();
        for(Binding binding:bindings){
            if(binding.role!=Role.DEPOSIT){continue;}
            String key=receivingKey(binding.stepNodeId,binding.endpoint);List<Integer> selected=groups.get(key);
            if(selected==null){selected=new ArrayList<Integer>();groups.put(key,selected);anchors.put(key,binding.endpoint);}
            selected.add(binding.endpoint.slot);
        }
        if(supplied!=null&&!groups.keySet().containsAll(supplied.keySet())){throw invalid("接收模式夹带未配置容器或配方");}
        Map<String,ReceivingConfiguration> result=new LinkedHashMap<String,ReceivingConfiguration>();
        for(Map.Entry<String,List<Integer>> entry:groups.entrySet()){
            Endpoint anchor=anchors.get(entry.getKey());StorageLayout layout=usageLayout(storageLayouts,Integer.parseInt(entry.getKey().substring(0,entry.getKey().indexOf('|'))),Role.DEPOSIT,anchor);
            int count=generic(anchor)?layout.slotCount:27;
            List<Integer> access=generic(anchor)?layout.accessible:allSlots(count);
            SlotSelectionRange fixed=SlotSelectionRange.of(SlotSelectionRange.Mode.FIXED,entry.getValue());
            ReceivingConfiguration value=supplied==null?null:supplied.get(entry.getKey());
            if(value==null){value=new ReceivingConfiguration(fixed,count,access);}
            if(value.slotCount!=count||generic(anchor)&&!value.accessible.equals(access)
                    ||!value.range.effective(value.accessible,count).equals(fixed.selected)){
                throw invalid("接收模式与已保存实际槽位范围不一致");
            }
            result.put(entry.getKey(),value);
        }
        return Collections.unmodifiableMap(result);
    }
    public StationBindings replaceSlots(int nodeId,Role role,Endpoint anchor,int slotCount,List<Integer> visible,List<Integer> slots) {
        node(nodeId);role(role);
        if(role==Role.SOURCE&&sharedStorage){throw invalid("材料来源已使用共享容器池，无需选择来源槽");}
        if(!generic(anchor)){endpoint(anchor,"minecraft-chest",0);if(slotCount!=27){throw invalid("旧箱布局不可扩权");}}
        else{anchor=canonicalAnchor(anchor,slotCount);}
        List<Integer> accessSlots=accessible(visible,slotCount);
        if(slots==null||slots.size()>slotCount){throw invalid("物理槽清单无效");}
        Set<Integer> unique=new HashSet<Integer>();for(Integer slot:slots){
            if(slot==null||slot<0||slot>=slotCount||!unique.add(slot)||!accessSlots.contains(slot)){throw invalid("物理槽越界、重复或不属于确认访问面");}
        }
        Map<String,StorageLayout> layouts=withLayout(anchor,slotCount,accessSlots,nodeId,role);
        List<Binding> changed=new ArrayList<Binding>();
        for(Binding binding:bindings){if(binding.stepNodeId!=nodeId||binding.role!=role
                ||!binding.endpoint.physicalInventoryId().equals(anchor.physicalInventoryId())){changed.add(binding);}}
        for(Integer slot:slots){changed.add(new Binding(nodeId,role,storageSlot(anchor,slotCount,slot)));}
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),changed,
                workbenches,choices,furnaces,furnaceSelections,sharedStorage?storageContainers:null,machineInputs,machineOutputs,layouts,genericMachines,machineSelections,machineOutputLayouts,fluidBindings,
                receivingFor(changed,role==Role.DEPOSIT?receivingKey(nodeId,anchor):null),automaticAccess,outputSelections,unboundNodes,graphOrder,fluidStores);
    }
    private Map<String,StorageLayout> withLayout(Endpoint anchor,int count,List<Integer> visible,int nodeId,Role role){
        Map<String,StorageLayout> layouts=new LinkedHashMap<String,StorageLayout>(storageLayouts);
        StorageLayout previous=usageLayout(layouts,nodeId,role,anchor);
        for(StorageLayout current:layouts.values()){
            if(current.anchor.physicalInventoryId().equals(anchor.physicalInventoryId())
                    &&(!samePhysicalLayout(current.anchor,anchor)||current.slotCount!=count)){
                throw invalid("同物理库存的适配或完整布局冲突，不能改变旧槽权限");
            }
        }
        if(previous!=null&&previous.slotCount!=count){throw invalid("同用途完整布局已变化");}
        if(generic(anchor)){layouts.put(usageKey(nodeId,role,anchor),new StorageLayout(anchor,count,visible));}
        return layouts;
    }
    private static String accessFace(int side){return side<0?"库存接口":new String[]{"底面","顶面","北面","南面","西面","东面"}[side];}

    /** 玩家明确选择整箱才切换为计划共享来源；旧SOURCE槽不会自动扩权。 */
    public StationBindings addStorageContainer(ConfigurationDraft.Marker marker) {
        if(marker==null||marker.dimension!=dimension){throw invalid("仓储位置维度不符");}
        Endpoint container=Endpoint.block(worldKey,dimension,marker.x,marker.y,marker.z,"minecraft-chest",1,0,-1);
        List<Endpoint> changed=new ArrayList<Endpoint>(storageContainers);
        boolean present=false;for(Endpoint value:changed){if(value.physicalInventoryId().equals(container.physicalInventoryId())){
            if(!sameView(value,container)){throw invalid("同一容器不能混用旧箱与通用适配");}present=true;
        }}
        if(present){return this;}
        changed.add(container);
        List<Binding> retained=new ArrayList<Binding>();for(Binding binding:bindings){if(binding.role!=Role.SOURCE){retained.add(binding);}}
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),retained,
                workbenches,choices,furnaces,furnaceSelections,changed,machineInputs,machineOutputs,storageLayouts,genericMachines,machineSelections,machineOutputLayouts,fluidBindings,receivingFor(retained),automaticAccess,outputSelections,unboundNodes,graphOrder,fluidStores);
    }
    private StationBindings removeItemStore(ConfigurationDraft.Marker marker) {
        if(marker==null||marker.dimension!=dimension){throw invalid("仓储位置维度不符");}
        if(!sharedStorage){
            // 图中旧来源按物理容器合为一个取料用途；删除不能顺便升级共享池或撤销同箱接收。
            List<Binding> retained=new ArrayList<Binding>();
            for(Binding binding:bindings){
                Endpoint endpoint=binding.endpoint;
                if(binding.role!=Role.SOURCE||endpoint.x!=marker.x||endpoint.y!=marker.y||endpoint.z!=marker.z){retained.add(binding);}
            }
            return retained.size()==bindings.size()?this:copy(retained,workbenches,choices);
        }
        List<Endpoint> changed=new ArrayList<Endpoint>();
        for(Endpoint value:storageContainers){if(!value.includesBlock(marker.x,marker.y,marker.z)){changed.add(value);}}
        if(changed.size()==storageContainers.size()){return this;}
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),bindings,
                workbenches,choices,furnaces,furnaceSelections,changed,machineInputs,machineOutputs,storageLayouts,genericMachines,machineSelections,machineOutputLayouts,fluidBindings,receivingFor(bindings),automaticAccess,outputSelections,unboundNodes,graphOrder,fluidStores);
    }

    /** 红叉只撤销当前配方站点及其投入/检测编辑；共用对象的其他用途保持。 */
    public StationBindings removeNodeStation(int nodeId) {
        node(nodeId);
        List<FluidBinding> fluids=new ArrayList<FluidBinding>();
        for(FluidBinding binding:fluidBindings){if(binding.stepNodeId!=nodeId||binding.role==Role.SOURCE){fluids.add(binding);}}
        if(!workbenches.containsKey(nodeId)&&!furnaces.containsKey(nodeId)&&!genericMachines.containsKey(nodeId)
                &&fluids.size()==fluidBindings.size()){return this;}
        Map<Integer,Endpoint> tables=new LinkedHashMap<Integer,Endpoint>(workbenches);tables.remove(nodeId);
        Map<Integer,WorkbenchSelection> tableChoices=new LinkedHashMap<Integer,WorkbenchSelection>(choices);tableChoices.remove(nodeId);
        Map<Integer,Endpoint> ovens=new LinkedHashMap<Integer,Endpoint>(furnaces);ovens.remove(nodeId);
        Map<Integer,FurnaceSelection> ovenChoices=new LinkedHashMap<Integer,FurnaceSelection>(furnaceSelections);ovenChoices.remove(nodeId);
        Map<Integer,Endpoint> machines=new LinkedHashMap<Integer,Endpoint>(genericMachines);machines.remove(nodeId);
        Map<Integer,GenericMachineSelection> selections=new LinkedHashMap<Integer,GenericMachineSelection>(machineSelections);selections.remove(nodeId);
        Map<Integer,MachineInputConfiguration> inputs=new LinkedHashMap<Integer,MachineInputConfiguration>(machineInputs);inputs.remove(nodeId);
        Map<Integer,Set<Integer>> outputs=new LinkedHashMap<Integer,Set<Integer>>(machineOutputs);outputs.remove(nodeId);
        Map<Integer,StorageLayout> outputLayouts=new LinkedHashMap<Integer,StorageLayout>(machineOutputLayouts);outputLayouts.remove(nodeId);
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),bindings,
                tables,tableChoices,ovens,ovenChoices,sharedStorage?storageContainers:null,inputs,outputs,storageLayouts,
                machines,selections,outputLayouts,fluids,receivingFor(bindings),automaticAccess,outputSelections,unboundNodes,graphOrder,fluidStores);
    }

    /** 接收用途按配方及物理容器删除；不撤销同箱的共享来源或其他配方去向。 */
    public StationBindings removeReceivingContainer(int nodeId,Endpoint anchor) {
        node(nodeId);
        if(anchor==null||anchor.location!=TaskConfiguration.Location.BLOCK||!worldKey.equals(anchor.worldKey)||anchor.dimension!=dimension){
            throw invalid("接收容器不属于当前世界和维度");
        }
        List<Binding> changed=new ArrayList<Binding>();
        for(Binding binding:bindings){
            if(binding.stepNodeId!=nodeId||binding.role!=Role.DEPOSIT
                    ||!binding.endpoint.physicalInventoryId().equals(anchor.physicalInventoryId())){changed.add(binding);}
        }
        if(changed.size()==bindings.size()){return this;}
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),changed,
                workbenches,choices,furnaces,furnaceSelections,sharedStorage?storageContainers:null,machineInputs,machineOutputs,
                storageLayouts,genericMachines,machineSelections,machineOutputLayouts,fluidBindings,receivingFor(changed),automaticAccess,outputSelections,unboundNodes,graphOrder,fluidStores);
    }

    /** 配置当前完整树中的一个熔炼节点；整炉只读句柄不等同于投料或收货端点。 */
    public StationBindings putFurnace(FurnaceSelection choice,Endpoint station) {
        if(choice==null){throw invalid("熔炉数量与路线尚未认证");}
        validateFurnace(choice.nodeId,choice);endpoint(station,"minecraft-furnace",0);
        Map<Integer,Endpoint> changed=new LinkedHashMap<Integer,Endpoint>(furnaces);changed.put(choice.nodeId,station);
        Map<Integer,FurnaceSelection> selected=new LinkedHashMap<Integer,FurnaceSelection>(furnaceSelections);selected.put(choice.nodeId,choice);
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),bindings,workbenches,choices,changed,selected,sharedStorage?storageContainers:null,machineInputs,machineOutputs,storageLayouts,genericMachines,machineSelections,machineOutputLayouts,fluidBindings,receivingFor(bindings),automaticAccess,outputSelections,unboundNodes,graphOrder,fluidStores);
    }
    /** 原版炉只编辑原料0/产物2，燃料1只读；GT青铜蒸汽炉显式编辑5/6，其它槽不扩权。 */
    public StationBindings putFurnaceConfiguration(FurnaceSelection choice,Endpoint station,
            MachineInputConfiguration input,Set<Integer> outputs) {
        if(choice==null){throw invalid("熔炉数量与路线尚未认证");}
        validateFurnace(choice.nodeId,choice);furnaceStation(station);validateMachineEdit(choice.nodeId,station,input,outputs);
        Map<Integer,Endpoint> changed=new LinkedHashMap<Integer,Endpoint>(furnaces);changed.put(choice.nodeId,station);
        Map<Integer,FurnaceSelection> selected=new LinkedHashMap<Integer,FurnaceSelection>(furnaceSelections);selected.put(choice.nodeId,choice);
        Map<Integer,MachineInputConfiguration> inputs=new LinkedHashMap<Integer,MachineInputConfiguration>(machineInputs);inputs.put(choice.nodeId,input);
        Map<Integer,Set<Integer>> detection=new LinkedHashMap<Integer,Set<Integer>>(machineOutputs);detection.put(choice.nodeId,outputs);
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),bindings,workbenches,choices,
                changed,selected,sharedStorage?storageContainers:null,inputs,detection,storageLayouts,genericMachines,machineSelections,machineOutputLayouts,fluidBindings,receivingFor(bindings),automaticAccess,withoutOutputSelection(choice.nodeId),unboundNodes,graphOrder,fluidStores);
    }
    /** 正规库存只保存玩家明确角色；原生插取权限和数量仍由执行时重新核实。 */
    public StationBindings putMachineConfiguration(GenericMachineSelection choice,Endpoint station,int slotCount,
            List<Integer> visible,MachineInputConfiguration input,Set<Integer> outputs) {
        return putMachineConfiguration(choice,station,station,slotCount,visible,visible,input,outputs);
    }
    public StationBindings putMachineConfiguration(GenericMachineSelection choice,Endpoint inputAnchor,Endpoint outputAnchor,int slotCount,
            List<Integer> inputAccessible,List<Integer> outputAccessible,MachineInputConfiguration input,Set<Integer> outputs) {
        if(choice==null){throw invalid("通用机器缺少当前真实节点选择");}
        validateGenericSelection(choice.nodeId,choice);Endpoint station=canonicalAnchor(inputAnchor,slotCount);
        Endpoint outputStation=canonicalAnchor(outputAnchor,slotCount);
        List<Integer> accessSlots=accessible(inputAccessible,slotCount);
        // 显式重绑只撤下当前节点旧布局；仍被其它节点或仓储使用的布局继续阻止冲突。
        StationBindings layoutBase=genericMachines.containsKey(choice.nodeId)?removeNodeStation(choice.nodeId):this;
        Map<String,StorageLayout> layouts=layoutBase.withLayout(station,slotCount,accessSlots,choice.nodeId,Role.INPUT);
        StorageLayout outputLayout=new StorageLayout(outputStation,slotCount,accessible(outputAccessible,slotCount));
        validateGenericEdit(choice.nodeId,station,usageLayout(layouts,choice.nodeId,Role.INPUT,station),outputLayout,input,outputs);
        Map<Integer,Endpoint> machines=new LinkedHashMap<Integer,Endpoint>(genericMachines);machines.put(choice.nodeId,station);
        Map<Integer,GenericMachineSelection> selections=new LinkedHashMap<Integer,GenericMachineSelection>(machineSelections);selections.put(choice.nodeId,choice);
        Map<Integer,MachineInputConfiguration> inputs=new LinkedHashMap<Integer,MachineInputConfiguration>(machineInputs);inputs.put(choice.nodeId,input);
        Map<Integer,Set<Integer>> detection=new LinkedHashMap<Integer,Set<Integer>>(machineOutputs);detection.put(choice.nodeId,outputs);
        Map<Integer,StorageLayout> outputLayouts=new LinkedHashMap<Integer,StorageLayout>(machineOutputLayouts);outputLayouts.put(choice.nodeId,outputLayout);
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),bindings,workbenches,choices,
                furnaces,furnaceSelections,sharedStorage?storageContainers:null,inputs,detection,layouts,machines,selections,outputLayouts,fluidBindings,receivingFor(bindings),automaticAccess,withoutOutputSelection(choice.nodeId),unboundNodes,graphOrder,fluidStores);
    }
    public boolean hasLogisticsMachines(){return !furnaces.isEmpty()||!genericMachines.isEmpty()||fluidBindings.stream().anyMatch(binding->binding.role!=Role.SOURCE);}
    public boolean hasMixedRoutes(){return !workbenches.isEmpty()&&hasLogisticsMachines();}
    private void validateGenericSelection(int id,GenericMachineSelection selection) {
        ExecutionPlan.Node current=node(id);
        if(selection==null||selection.nodeId!=id||!selection.snapshotId.equals(plan.snapshotId)
                ||!planData(selection.plan).equals(planData(plan))||!current.recipeKey.equals(selection.recipeKey)
                ||!current.output.equals(selection.output)||current.outputKind!=selection.outputKind||current.target!=selection.target||current.outputPerRun!=selection.outputPerRun
                ||!current.inputsPerRun.equals(selection.inputsPerRun)||!current.dependencies.equals(selection.dependencies)
                ||!current.fluidInputsMbPerRun.equals(selection.fluidInputsMbPerRun)
                ||!current.returnsPerRun.isEmpty()){
            throw invalid("通用机器选择不属于当前完整真实计划");
        }
    }
    private void validateGenericEdit(int id,Endpoint station,StorageLayout layout,StorageLayout outputLayout,MachineInputConfiguration input,Set<Integer> outputs) {
        node(id);
        if(layout==null||outputLayout==null||input==null||outputs==null||outputs.size()>4096||input.node.id!=id||!planData(input.plan).equals(planData(plan))){
            throw invalid("通用机器输入输出缺少明确布局或不属于当前计划");}
        genericAnchor(station,layout.slotCount);
        if(!sameView(station,layout.anchor)||station.inventorySlots!=layout.slotCount){throw invalid("机器布局与访问面不一致");}
        genericAnchor(outputLayout.anchor,layout.slotCount);accessible(outputLayout.accessible,layout.slotCount);
        if(outputLayout.slotCount!=layout.slotCount||outputLayout.anchor.inventorySlots!=layout.slotCount
                ||!station.physicalInventoryId().equals(outputLayout.anchor.physicalInventoryId())){
            throw invalid("机器输入输出须为同一物理库存与完整布局");}
        for(Integer slot:input.materials.keySet()){
            if(slot<0||slot>=layout.slotCount||!layout.accessible.contains(slot)){throw invalid("机器输入不属于已确认侧面物理槽");}
        }
        for(Integer slot:outputs){
            if(slot==null||slot<0||slot>=layout.slotCount||!outputLayout.accessible.contains(slot)||input.materials.containsKey(slot)){
                throw invalid("机器输出越界、不可访问或与输入重叠");}
        }
    }
    /** 未绑定站点返回空编辑；旧站点返回当时固定原料槽的等价建议，均不建立显式条目。 */
    public MachineInputConfiguration machineInput(int nodeId) {
        node(nodeId);MachineInputConfiguration input=machineInputs.get(nodeId);
        if(input!=null){return input;}
        MachineInputConfiguration empty=MachineInputConfiguration.empty(plan,nodeId);
        FurnaceSelection selected=furnaceSelections.get(nodeId);
        return selected==null?empty:empty.assign(0,selected.input);
    }
    public Set<Integer> machineOutputSlots(int nodeId) {
        node(nodeId);Set<Integer> outputs=machineOutputs.get(nodeId);
        return outputs!=null?outputs:furnaces.containsKey(nodeId)?Collections.singleton(2):Collections.<Integer>emptySet();
    }
    public String machineOutputIdentity(int nodeId){
        OutputSelection selection=outputSelections.get(nodeId);return selection==null?node(nodeId).output:selection.identity;
    }
    /** null仅表示历史空集从未配置；读取不能自动变为ALL。 */
    public SlotSelectionRange machineOutputRange(int nodeId){
        node(nodeId);OutputSelection selection=outputSelections.get(nodeId);if(selection!=null){return selection.range;}
        Set<Integer> slots=machineOutputSlots(nodeId);return slots.isEmpty()?null:SlotSelectionRange.of(SlotSelectionRange.Mode.FIXED,new ArrayList<Integer>(slots));
    }
    /** 当前节点各已选择产物的机器侧检测范围。主产物始终保留旧API的选择。 */
    public Map<String,SlotSelectionRange> machineOutputProductRanges(int nodeId){
        node(nodeId);OutputSelection selection=outputSelections.get(nodeId);
        if(selection==null){return Collections.emptyMap();}
        return selection.products;
    }
    public Set<String> machineOutputProducts(int nodeId){
        node(nodeId);OutputSelection selection=outputSelections.get(nodeId);
        if(selection!=null){return selection.candidates;}
        ExecutionPlan.Node current=node(nodeId);Set<String> result=new java.util.LinkedHashSet<>();result.add(current.output);
        result.addAll(current.outputItemsPerRun.keySet());result.addAll(current.outputFluidsMbPerRun.keySet());
        return Collections.unmodifiableSet(result);
    }
    public boolean machineOutputProductSelected(int nodeId,String identity){
        OutputSelection selection=outputSelections.get(nodeId);return selection!=null&&selection.products.containsKey(identity);
    }
    public SlotSelectionRange machineOutputProductRange(int nodeId,String identity){
        OutputSelection selection=outputSelections.get(nodeId);return selection==null?null:selection.products.get(identity);
    }
    private boolean outputIdentityAllowed(int nodeId,String identity){
        ExecutionPlan.Node current=node(nodeId);
        return current.output.equals(identity)||current.outputItemsPerRun.containsKey(identity)||current.outputFluidsMbPerRun.containsKey(identity);
    }
    private int outputSlotCount(int nodeId){Endpoint machine=genericMachines.get(nodeId);return machine!=null?machine.inventorySlots:gtFurnace(furnaces.get(nodeId))?8:3;}
    private List<Integer> outputAccessible(int nodeId){
        if(genericMachines.containsKey(nodeId)){return new ArrayList<Integer>(machineOutputLayouts.get(nodeId).accessible);}
        if(furnaces.containsKey(nodeId)){return new ArrayList<Integer>(Collections.singletonList(furnaceOutputSlot(furnaces.get(nodeId))));}
        throw invalid("输出检测必须属于已保存机器节点");
    }
    private Map<Integer,OutputSelection> withoutOutputSelection(int nodeId){
        Map<Integer,OutputSelection> retained=new LinkedHashMap<Integer,OutputSelection>(outputSelections);retained.remove(nodeId);return retained;
    }
    public StationBindings putMachineOutputSelection(int nodeId,String identity,SlotSelectionRange range){
        ExecutionPlan.Node outputNode=node(nodeId);
        Set<String> candidates=new LinkedHashSet<String>();candidates.add(outputNode.output);
        candidates.addAll(outputNode.outputItemsPerRun.keySet());candidates.addAll(outputNode.outputFluidsMbPerRun.keySet());
        candidates.add(identity);
        OutputSelection selection=new OutputSelection(identity,range,Collections.singletonMap(identity,range),candidates);
        List<Integer> allowed=outputAccessible(nodeId);allowed.removeAll(machineInput(nodeId).materials.keySet());
        Set<Integer> effective=new TreeSet<Integer>(range.effective(allowed,outputSlotCount(nodeId)));
        Map<Integer,Set<Integer>> changedOutputs=new LinkedHashMap<Integer,Set<Integer>>(machineOutputs);changedOutputs.put(nodeId,effective);
        Map<Integer,OutputSelection> changedSelections=new LinkedHashMap<Integer,OutputSelection>(outputSelections);changedSelections.put(nodeId,selection);
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),bindings,workbenches,choices,
                furnaces,furnaceSelections,sharedStorage?storageContainers:null,machineInputs,changedOutputs,storageLayouts,genericMachines,machineSelections,
                machineOutputLayouts,fluidBindings,receivingFor(bindings),automaticAccess,changedSelections,unboundNodes,graphOrder,fluidStores);
    }
    /** 为已核验产物增加独立机器输出槽范围。副产物未调用此方法即保持未选择。 */
    public StationBindings putMachineOutputProductSelection(int nodeId,String identity,SlotSelectionRange range){
        if(!outputIdentityAllowed(nodeId,identity)||range==null){throw invalid("产物身份不属于当前NEI节点");}
        if(node(nodeId).outputFluidsMbPerRun.containsKey(identity)
                ||node(nodeId).outputKind==ExecutionPlan.OutputKind.FLUID_MB&&node(nodeId).output.equals(identity)){
            throw invalid("流体产物必须绑定真实流体接口，不能绑定物品输出槽");
        }
        OutputSelection existing=outputSelections.get(nodeId);
        if(existing==null){
            if(!node(nodeId).output.equals(identity)){throw invalid("副产物必须先绑定主产物检测");}
            return putMachineOutputSelection(nodeId,identity,range);
        }
        List<Integer> allowed=outputAccessible(nodeId);allowed.removeAll(machineInput(nodeId).materials.keySet());
        Set<Integer> effective=new TreeSet<Integer>(range.effective(allowed,outputSlotCount(nodeId)));
        if(effective.isEmpty()){throw invalid("产物输出检测范围不能为空");}
        OutputSelection changed=existing.withProduct(identity,range);
        Map<Integer,Set<Integer>> changedOutputs=new LinkedHashMap<>(machineOutputs);
        Set<Integer> union=new TreeSet<>();for(SlotSelectionRange selected:changed.products.values()){union.addAll(selected.effective(allowed,outputSlotCount(nodeId)));}
        changed=new OutputSelection(changed.identity,SlotSelectionRange.of(SlotSelectionRange.Mode.FIXED,new ArrayList<Integer>(union)),changed.products,changed.candidates);
        changedOutputs.put(nodeId,union);
        Map<Integer,OutputSelection> changedSelections=new LinkedHashMap<>(outputSelections);changedSelections.put(nodeId,changed);
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),bindings,workbenches,choices,
                furnaces,furnaceSelections,sharedStorage?storageContainers:null,machineInputs,changedOutputs,storageLayouts,genericMachines,machineSelections,
                machineOutputLayouts,fluidBindings,receivingFor(bindings),automaticAccess,changedSelections,unboundNodes,graphOrder,fluidStores);
    }
    public StationBindings putMachineOutputProductSelection(int nodeId,String identity,SlotSelectionRange range,boolean selected){
        return selected?putMachineOutputProductSelection(nodeId,identity,range):removeMachineOutputProductSelection(nodeId,identity);
    }
    public StationBindings removeMachineOutputProductSelection(int nodeId,String identity){
        OutputSelection existing=outputSelections.get(nodeId);
        if(existing==null||!existing.products.containsKey(identity)){return this;}
        OutputSelection changed=existing.withoutProduct(identity);
        List<Integer> allowed=outputAccessible(nodeId);allowed.removeAll(machineInput(nodeId).materials.keySet());
        Set<Integer> union=new TreeSet<>();for(SlotSelectionRange selected:changed.products.values()){union.addAll(selected.effective(allowed,outputSlotCount(nodeId)));}
        changed=new OutputSelection(changed.identity,SlotSelectionRange.of(SlotSelectionRange.Mode.FIXED,new ArrayList<Integer>(union)),changed.products,changed.candidates);
        Map<Integer,Set<Integer>> changedOutputs=new LinkedHashMap<>(machineOutputs);changedOutputs.put(nodeId,union);
        Map<Integer,OutputSelection> changedSelections=new LinkedHashMap<>(outputSelections);changedSelections.put(nodeId,changed);
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),bindings,workbenches,choices,
                furnaces,furnaceSelections,sharedStorage?storageContainers:null,machineInputs,changedOutputs,storageLayouts,genericMachines,machineSelections,
                machineOutputLayouts,fluidBindings,receivingFor(bindings),automaticAccess,changedSelections,unboundNodes,graphOrder,fluidStores);
    }
    private void validateMachineEdit(int nodeId,Endpoint station,MachineInputConfiguration input,Set<Integer> outputs) {
        node(nodeId);
        if(input==null||outputs==null||input.node.id!=nodeId||!planData(plan).equals(planData(input.plan))){
            throw invalid("机器输入编辑不属于当前完整冻结计划");
        }
        int inputSlot=furnaceInputSlot(station),outputSlot=furnaceOutputSlot(station);
        if(input.materials.size()>1||!input.materials.isEmpty()&&!input.materials.containsKey(inputSlot)){
            throw invalid("当前炉仅认证原料物理槽"+inputSlot+"，其它槽不可配置");
        }
        if(outputs.size()>1){throw invalid("当前炉仅认证产物检测物理槽"+outputSlot);}
        for(Integer slot:outputs){if(slot==null||slot.intValue()!=outputSlot){throw invalid("产物检测只允许当前炉物理槽"+outputSlot);}}
    }
    private void requireLegacyFurnaceEdit(FurnaceSelection choice) {
        endpoint(furnaces.get(choice.nodeId),"minecraft-furnace",0);
        MachineInputConfiguration input=machineInput(choice.nodeId);
        if(input.materials.size()!=1||!choice.input.equals(input.materials.get(0))||input.actualQuantity(0)!=1
                ||!machineOutputSlots(choice.nodeId).equals(Collections.singleton(2))){
            throw invalid("旧熔炉执行许可尚未支持当前实际投料量或未完成的槽位配置；编辑值未被忽略");
        }
    }
    public List<FurnaceSelection> furnaceChoices() {
        if(plan.steps.size()!=1||furnaces.size()!=1||!genericMachines.isEmpty()||!workbenches.isEmpty()){throw invalid("执行前须配置完整单根熔炉路线");}
        int nodeId=plan.steps.get(0).node.id;FurnaceSelection choice=furnaceSelections.get(nodeId);
        validateFurnace(nodeId,choice);
        if(!furnaces.containsKey(nodeId)){throw invalid("当前节点缺少熔炉");}
        return Collections.singletonList(choice);
    }

    List<WorkbenchSelection> configurationWorkbenchChoices(){
        return Collections.unmodifiableList(new ArrayList<WorkbenchSelection>(choices.values()));
    }
    List<GenericMachineSelection> configurationMachineChoices(){
        return Collections.unmodifiableList(new ArrayList<GenericMachineSelection>(machineSelections.values()));
    }
    public List<FurnacePermit> furnacePermits() {
        TaskConfiguration configuration=executionFurnaceConfiguration();
        return Collections.singletonList(furnacePermit(configuration));
    }

    /** 新预算入口显式携带编辑值；旧展开入口仍拒绝忽略0/少量/超量，配置本身不启动机器。 */
    public FurnacePermit actualFurnacePermit() {
        FurnaceSelection choice=furnaceChoices().get(0);Endpoint station=furnaces.get(choice.nodeId);
        endpoint(station,"minecraft-furnace",0);
        MachineInputConfiguration input=machineInput(choice.nodeId);
        if(input.materials.size()!=1||!choice.input.equals(input.materials.get(0))
                ||!machineOutputSlots(choice.nodeId).equals(Collections.singleton(2))){
            throw invalid("实际投料契约须明确完整原料0槽与产物检测2槽");
        }
        TaskConfiguration configuration=expandFurnaceConfiguration(choice,station);
        return new FurnacePermit(plan,choice.nodeId,configuration,episode,station,
                furnaceEndpoint(station,0,1),furnaceEndpoint(station,2,0),input);
    }

    /** 新物流入口只展开已配置的库存角色，不要求旧固定单件投入或机器加工状态。 */
    public TaskConfiguration logisticsConfiguration() {
        return logisticsConfiguration(false);
    }

    public TaskConfiguration backpackConfiguration() {
        return logisticsConfiguration(true);
    }

    private TaskConfiguration logisticsConfiguration(boolean backpackOutput) {
        if(hasFluidPlan()&&!workbenches.isEmpty()){throw invalid("当前Runtime流体节点不接受工作台混合路线");}
        if(backpackConfiguredNodeIds().size()!=plan.steps.size()||!backpackOutput&&!hasLogisticsMachines()) {
            throw invalid("物流执行前须配置完整各节点工作台或机器");
        }
        List<Binding> expanded=sourceBindings(backpackOutput);
        for(ExecutionPlan.Step step:plan.steps) {
            int id=step.node.id;MachineInputConfiguration input=machineInput(id);
            if(workbenches.containsKey(id)){
                WorkbenchSelection selected=choices.get(id);validateChoice(id,selected);Endpoint station=workbenches.get(id);
                expanded.add(new Binding(id,Role.INPUT,station));expanded.add(new Binding(id,Role.OUTPUT,station));
            }else if(genericMachines.containsKey(id)){
                Endpoint station=genericMachines.get(id);validateGenericSelection(id,machineSelections.get(id));
                StorageLayout outputLayout=machineOutputLayouts.get(id);
                validateGenericEdit(id,station,usageLayout(storageLayouts,id,Role.INPUT,station),outputLayout,input,machineOutputSlots(id));
                if(!new HashSet<String>(input.materials.values()).equals(step.node.inputsPerRun.keySet())
                        ||step.node.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT&&machineOutputSlots(id).isEmpty()){
                    throw invalid("通用机器须覆盖当前节点全部投入材料与至少一个产物检测槽");}
                for(Integer slot:input.materials.keySet()){expanded.add(new Binding(id,Role.INPUT,storageSlot(station,station.inventorySlots,slot)));}
                if(step.node.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT){
                    for(Integer slot:machineOutputSlots(id)){expanded.add(new Binding(id,Role.OUTPUT,storageSlot(outputLayout.anchor,station.inventorySlots,slot)));}
                }
            }else if(furnaces.containsKey(id)){
                FurnaceSelection choice=furnaceSelections.get(id);Endpoint station=furnaces.get(id);
                validateFurnace(id,choice);furnaceStation(station);
                int inputSlot=furnaceInputSlot(station),outputSlot=furnaceOutputSlot(station);
                if(input.materials.size()!=1||!choice.input.equals(input.materials.get(inputSlot))
                        ||!machineOutputSlots(id).equals(Collections.singleton(outputSlot))) {
                    throw invalid("各物流节点须明确当前炉的输入材料与产物检测槽");
                }
                expanded.add(new Binding(id,Role.INPUT,furnaceEndpoint(station,inputSlot,1)));
                expanded.add(new Binding(id,Role.OUTPUT,furnaceEndpoint(station,outputSlot,0)));
            }else if(!step.node.inputsPerRun.isEmpty()||step.node.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT){
                throw invalid("物品投入或物品产物须配置真实机器库存布局");
            }
            if(step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB){
                if(!backpackOutput){throw invalid("流体产物只能装入玩家物品栏运输容器");}
                boolean output=false;for(FluidBinding binding:fluidBindings){output|=binding.stepNodeId==id&&binding.role==Role.OUTPUT;}
                if(!output){throw invalid("步骤"+id+"缺少流体产物输出接口");}
            }
            if(!backpackOutput){
                boolean source=false,deposit=false;
                for(Binding binding:expanded){if(binding.stepNodeId==id){source|=binding.role==Role.SOURCE;deposit|=binding.role==Role.DEPOSIT;}}
                if(!source){throw invalid("步骤"+id+"缺少材料来源；请点选取料容器并加入共享仓储，保存后再开始");}
                if(!deposit){throw invalid("步骤"+id+"缺少成品去向；请点选收货容器，选择收货到这里并配置实际收货槽");}
            }
            for(String fluid:step.node.fluidInputsMbPerRun.keySet()){
                boolean fluidSource=false,fluidInput=false;
                for(FluidBinding binding:fluidBindings){if(binding.stepNodeId==id&&binding.fluidIdentity.equals(fluid)){
                    fluidSource|=binding.role==Role.SOURCE;fluidInput|=binding.role==Role.INPUT;
                }}
                if(!fluidInput||!backpackOutput&&!fluidSource){throw invalid("当前流体投入缺少共享来源或节点投入侧面");}
            }
            for(int slot=0;slot<36;slot++){
                expanded.add(new Binding(id,Role.BACKPACK,Endpoint.player(worldKey,dimension,playerUuid,"player-main",1,slot)));
            }
        }
        expanded=automaticBindings(expanded);
        if(plan.scoped()&&!backpackOutput){
            List<Binding> producers=new ArrayList<Binding>(expanded);
            for(ExecutionPlan.Step consumer:plan.steps){for(ExecutionPlan.Step producer:plan.steps){
                if(machineOutputIdentity(producer.node.id).equals(producer.node.output)&&consumer.node.inputsPerRun.containsKey(producer.node.output)&&dependsOn(consumer.node.id,producer.node.id,new HashSet<Integer>())){
                    for(Binding binding:producers){if(binding.stepNodeId==producer.node.id&&binding.role==Role.OUTPUT
                            &&!"minecraft-workbench".equals(binding.endpoint.adapter)){
                        boolean exists=false;for(Binding value:expanded){if(value.stepNodeId==consumer.node.id&&value.role==Role.SOURCE&&value.endpoint.toData().equals(binding.endpoint.toData())){exists=true;break;}}
                        if(!exists){expanded.add(new Binding(consumer.node.id,Role.SOURCE,binding.endpoint));}
                    }}
                }
            }}
        }
        TaskConfiguration configuration=new TaskConfiguration(worldKey,revision,expanded,fluidBindings);
        Map<Integer,String> detectionIdentities=new LinkedHashMap<Integer,String>();
        for(Map.Entry<Integer,OutputSelection> entry:outputSelections.entrySet()){
            if(!configuration.bindingsFor(entry.getKey(),Role.OUTPUT).isEmpty()){detectionIdentities.put(entry.getKey(),entry.getValue().identity);}
        }
        if(!detectionIdentities.isEmpty()){configuration=configuration.withOutputDetections(detectionIdentities);}
        if(!automaticAccess.isEmpty()){configuration=configuration.withAutomaticAccess();}
        if(backpackOutput){configuration=configuration.withBackpackOutput();}
        if(configuration.endpoints().size()>scanBudget()){throw invalid("含背包与输入输出的扫描范围超出有界预算，未截断配置");}
        return configuration;
    }
    private boolean dependsOn(int consumer,int producer,Set<Integer> seen){
        if(!seen.add(consumer)){return false;}
        ExecutionPlan.Node current=null;
        for(ExecutionPlan.Step step:plan.treeSteps){if(step.node.id==consumer){current=step.node;break;}}
        if(current==null){return false;}
        for(Integer dependency:current.dependencies){
            if(dependency==producer||dependsOn(dependency,producer,seen)){return true;}
        }
        return false;
    }

    public List<MachineInputConfiguration> logisticsInputs() {
        logisticsConfiguration();
        return machineInputEdits();
    }

    public List<MachineInputConfiguration> backpackMachineInputs() {
        backpackConfiguration();
        return machineInputEdits();
    }
    private List<MachineInputConfiguration> machineInputEdits(){
        List<MachineInputConfiguration> inputs=new ArrayList<MachineInputConfiguration>();
        for(ExecutionPlan.Step step:plan.steps){if(!workbenches.containsKey(step.node.id)&&!step.node.inputsPerRun.isEmpty()){inputs.add(machineInput(step.node.id));}}
        return Collections.unmodifiableList(inputs);
    }
    /** 混合计划仅返回其工作台子集；统一配置未完整时不能用半套许可绕过缺项。 */
    public List<TaskRuntime.WorkbenchPermit> mixedWorkbenchPermits(){
        if(!hasMixedRoutes()){throw invalid("混合工作台许可须来自完整混合计划");}logisticsConfiguration();
        return configuredWorkbenchPermits(false);
    }

    public List<TaskRuntime.WorkbenchPermit> backpackWorkbenchPermits(){
        backpackConfiguration();
        return configuredWorkbenchPermits(true);
    }
    private List<TaskRuntime.WorkbenchPermit> configuredWorkbenchPermits(boolean backpackOutput){
        List<TaskRuntime.WorkbenchPermit> result=new ArrayList<TaskRuntime.WorkbenchPermit>();
        for(ExecutionPlan.Step step:plan.steps){
            WorkbenchSelection selected=choices.get(step.node.id);if(selected==null){continue;}validateChoice(step.node.id,selected);
            result.add(new TaskRuntime.WorkbenchPermit(selected.nodeId,selected.recipeKey,selected.output,selected.target,
                    selected.outputPerRun,selected.inputsPerRun,selected.grid,workbenches.get(selected.nodeId),
                    backpackOutput?selected.legacyBackpackCandidates():null,backpackOutput?selected.reusableInputs:Collections.<String>emptySet()));
        }
        return Collections.unmodifiableList(result);
    }

    /** 只替换当前节点、角色和物理箱；同箱其他角色、其他节点及其他箱均原样保留。 */
    public StationBindings replaceSlots(int nodeId,Role role,ConfigurationDraft.Marker marker,List<Integer> slots) {
        node(nodeId);role(role);
        if(role==Role.SOURCE&&sharedStorage){throw invalid("材料来源已使用共享容器池，无需选择来源槽");}
        if(marker==null||marker.dimension!=dimension||slots==null||slots.size()>27){throw invalid("位置维度或槽列表无效");}
        Set<Integer> unique=new HashSet<Integer>();
        for(Integer slot:slots){if(slot==null||slot<0||slot>=27||!unique.add(slot)){throw invalid("槽号超限或重复");}}
        Endpoint inventory=Endpoint.block(worldKey,dimension,marker.x,marker.y,marker.z,"minecraft-chest",1,0,-1);
        List<Binding> changed=new ArrayList<Binding>();
        for(Binding binding:bindings){
            if(binding.stepNodeId!=nodeId||binding.role!=role||!binding.endpoint.physicalInventoryId().equals(inventory.physicalInventoryId())){changed.add(binding);}
        }
        for(Integer slot:slots){changed.add(new Binding(nodeId,role,Endpoint.block(worldKey,dimension,marker.x,marker.y,marker.z,"minecraft-chest",1,slot,-1)));}
        return copy(changed,workbenches,choices,role==Role.DEPOSIT?receivingKey(nodeId,inventory):null);
    }

    /** 工作台没有持久库存槽；只保存已认证选定九格配方对应的独立站点映射。 */
    public StationBindings putWorkbench(WorkbenchSelection choice,Endpoint station) {
        if(choice==null){throw invalid("工作台配方布局尚未认证");}
        validateChoice(choice.nodeId,choice);endpoint(station,"minecraft-workbench",0);
        Map<Integer,Endpoint> changed=new LinkedHashMap<Integer,Endpoint>(workbenches);changed.put(choice.nodeId,station);
        Map<Integer,WorkbenchSelection> selected=new LinkedHashMap<Integer,WorkbenchSelection>(choices);selected.put(choice.nodeId,choice);
        return copy(bindings,changed,selected);
    }

    /** 显式启动时只展开纯配置；不携带库存观察，仍须唯一Runtime重新扫描与核对。 */
    public TaskConfiguration executionConfiguration() {
        if(!genericMachines.isEmpty()){throw invalid("通用机器须使用明确物流入口，不授旧炉执行许可");}
        if(!furnaces.isEmpty()){return executionFurnaceConfiguration();}
        List<WorkbenchSelection> selected=workbenchChoices();
        List<Binding> expanded=sourceBindings();
        for(WorkbenchSelection choice:selected){
            boolean source=!storageContainers.isEmpty(),deposit=false;
            for(Binding binding:bindings){if(binding.stepNodeId==choice.nodeId){
                source|=binding.role==Role.SOURCE;deposit|=binding.role==Role.DEPOSIT;
            }}
            if(!source||!deposit){throw invalid("节点"+choice.nodeId+"执行前须明确配置材料来源与成品去向槽位");}
            Endpoint station=workbenches.get(choice.nodeId);
            // 原版工作台没有持久库存；输入输出只是同站点角色，Runtime读取时仅认证站点。
            expanded.add(new Binding(choice.nodeId,Role.INPUT,station));
            expanded.add(new Binding(choice.nodeId,Role.OUTPUT,station));
            for(int slot=0;slot<36;slot++){
                expanded.add(new Binding(choice.nodeId,Role.BACKPACK,
                        Endpoint.player(worldKey,dimension,playerUuid,"player-main",1,slot)));
            }
        }
        TaskConfiguration configuration=new TaskConfiguration(worldKey,revision,expanded);
        if(configuration.endpoints().size()>scanBudget()){throw invalid("含背包和工作台的执行扫描范围超出有界预算；未缩减原配置");}
        return configuration;
    }
    private TaskConfiguration executionFurnaceConfiguration() {
        FurnaceSelection choice=furnaceChoices().get(0);Endpoint station=furnaces.get(choice.nodeId);
        requireLegacyFurnaceEdit(choice);
        TaskConfiguration configuration=expandFurnaceConfiguration(choice,station);
        furnacePermit(configuration);
        return configuration;
    }
    private TaskConfiguration expandFurnaceConfiguration(FurnaceSelection choice,Endpoint station) {
        List<Binding> expanded=sourceBindings();
        expanded.add(new Binding(choice.nodeId,Role.INPUT,furnaceEndpoint(station,0,1)));
        expanded.add(new Binding(choice.nodeId,Role.OUTPUT,furnaceEndpoint(station,2,0)));
        for(int slot=0;slot<36;slot++){
            expanded.add(new Binding(choice.nodeId,Role.BACKPACK,Endpoint.player(worldKey,dimension,playerUuid,"player-main",1,slot)));
        }
        // 燃料槽仅由整炉Reader的三槽基线覆盖，不配置成可补投或可返还的动作角色。
        TaskConfiguration configuration=new TaskConfiguration(worldKey,revision,expanded);
        return configuration;
    }
    private FurnacePermit furnacePermit(TaskConfiguration configuration) {
        FurnaceSelection choice=furnaceChoices().get(0);Endpoint station=furnaces.get(choice.nodeId);
        requireLegacyFurnaceEdit(choice);
        return new FurnacePermit(plan,choice.nodeId,configuration,episode,station,
                furnaceEndpoint(station,0,1),furnaceEndpoint(station,2,0));
    }
    private static Endpoint furnaceEndpoint(Endpoint station,int slot,int side) {
        return Endpoint.block(station.worldKey,station.dimension,station.x,station.y,station.z,station.adapter,station.adapterVersion,slot,side);
    }
    private void furnaceStation(Endpoint station) {
        endpoint(station,gtFurnace(station)?GtSteamFurnaceInventory.ADAPTER:"minecraft-furnace",0);
    }
    static boolean gtFurnace(Endpoint station){return station!=null&&GtSteamFurnaceInventory.ADAPTER.equals(station.adapter);}
    static int furnaceInputSlot(Endpoint station){return gtFurnace(station)?GtSteamFurnaceInventory.INPUT_SLOT:0;}
    static int furnaceOutputSlot(Endpoint station){return gtFurnace(station)?GtSteamFurnaceInventory.OUTPUT_SLOT:2;}

    private List<Binding> sourceBindings() {
        return sourceBindings(false);
    }
    private List<Binding> sourceBindings(boolean backpackOutput) {
        List<Binding> expanded=new ArrayList<Binding>();
        for(Binding binding:bindings){
            if(!backpackOutput||binding.role==Role.SOURCE){expanded.add(binding);}
        }
        long slots=0;for(Endpoint container:storageContainers){slots+=storageAccessibleSlots.get(container.physicalInventoryId()).size();}
        long count=slots*plan.steps.size()+expanded.size()+38L*plan.steps.size();
        if(count>TaskConfiguration.MAX_BINDINGS){throw invalid("共享仓储展开超过角色绑定预算；未缩减容器或节点");}
        for(ExecutionPlan.Step step:plan.steps){for(Endpoint container:storageContainers){for(int slot:storageAccessibleSlots.get(container.physicalInventoryId())){
            expanded.add(new Binding(step.node.id,Role.SOURCE,storageSlot(container,storageSlotCount(container),slot)));
        }}}
        // 这是显式容器布局的待扫描范围，不是远处观察；Runtime启动后逐槽近距新读。
        return expanded;
    }

    /** 旧单选入口不截断多节点计划；完整串行链通过显式许可集合进入Runtime。 */
    public WorkbenchSelection workbenchChoice() {
        if(plan.steps.size()!=1){throw invalid("单选入口不能截断多步骤路线");}
        return workbenchChoices().get(0);
    }

    /** 每个冻结节点都须具备自己的认证九格与站点，不借用首节点候选。 */
    public List<WorkbenchSelection> workbenchChoices() {
        if(hasLogisticsMachines()){throw invalid("机器配置不能通过旧工作台许可入口");}
        if(workbenches.size()!=plan.steps.size()){throw invalid("执行前须绑定全部步骤的已认证工作台");}
        List<WorkbenchSelection> selected=new ArrayList<WorkbenchSelection>();
        for(ExecutionPlan.Step step:plan.steps){
            WorkbenchSelection choice=choices.get(step.node.id);
            if(!workbenches.containsKey(step.node.id)){throw invalid("节点"+step.node.id+"缺少已认证工作台");}
            validateChoice(step.node.id,choice);selected.add(choice);
        }
        return Collections.unmodifiableList(selected);
    }

    public List<TaskRuntime.WorkbenchPermit> workbenchPermits() {
        List<TaskRuntime.WorkbenchPermit> permits=new ArrayList<TaskRuntime.WorkbenchPermit>();
        for(WorkbenchSelection choice:workbenchChoices()){
            permits.add(new TaskRuntime.WorkbenchPermit(choice.nodeId,choice.recipeKey,choice.output,choice.target,
                    choice.outputPerRun,choice.inputsPerRun,choice.grid,workbenches.get(choice.nodeId)));
        }
        return Collections.unmodifiableList(permits);
    }

    public StationBindings clear(){return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),
            Collections.<Binding>emptyList(),Collections.<Integer,Endpoint>emptyMap(),Collections.<Integer,WorkbenchSelection>emptyMap(),
            Collections.<Integer,Endpoint>emptyMap(),Collections.<Integer,FurnaceSelection>emptyMap(),sharedStorage?Collections.<Endpoint>emptyList():null);}
    private StationBindings copy(List<Binding> changed,Map<Integer,Endpoint> stations,Map<Integer,WorkbenchSelection> selected){
        return copy(changed,stations,selected,null);
    }
    private StationBindings copy(List<Binding> changed,Map<Integer,Endpoint> stations,Map<Integer,WorkbenchSelection> selected,String resetReceiving){
        return new StationBindings(plan,worldKey,episode,playerUuid,dimension,Math.addExact(revision,1),changed,stations,selected,furnaces,furnaceSelections,sharedStorage?storageContainers:null,machineInputs,machineOutputs,storageLayouts,genericMachines,machineSelections,machineOutputLayouts,fluidBindings,receivingFor(changed,resetReceiving),automaticAccess,outputSelections,unboundNodes,graphOrder,fluidStores);
    }
    private ExecutionPlan.Node node(int id){for(ExecutionPlan.Step step:plan.steps){if(step.node.id==id){return step.node;}}throw invalid("节点不属于冻结计划");}
    private static void role(Role role){if(role!=Role.SOURCE&&role!=Role.DEPOSIT){throw invalid("当前仅认证材料来源与成品去向的普通单箱槽");}}
    private static boolean generic(Endpoint endpoint){return endpoint!=null&&GENERIC_INVENTORY.equals(endpoint.adapter);}
    private static boolean sameView(Endpoint first,Endpoint second){
        return first.physicalInventoryId().equals(second.physicalInventoryId())&&first.adapter.equals(second.adapter)
                &&first.adapterVersion==second.adapterVersion&&first.side==second.side;
    }
    private int scanBudget(){return storageLayouts.isEmpty()?256:TaskConfiguration.MAX_BINDINGS;}
    private Endpoint canonicalAnchor(Endpoint endpoint,int slotCount){
        genericAnchor(endpoint,slotCount);
        if(endpoint.inventorySlots!=0&&endpoint.inventorySlots!=slotCount){throw invalid("端点与确认布局槽数不一致");}
        return endpoint.inventorySlot(slotCount,0,endpoint.side);
    }
    private static Endpoint storageSlot(Endpoint anchor,int count,int slot){
        return generic(anchor)?anchor.inventorySlot(count,slot,anchor.side)
                :Endpoint.block(anchor.worldKey,anchor.dimension,anchor.x,anchor.y,anchor.z,anchor.adapter,anchor.adapterVersion,slot,anchor.side);
    }
    private static List<Integer> allSlots(int count){
        if(count<1||count>4096){throw invalid("库存布局超出1..4096槽预算");}
        List<Integer> values=new ArrayList<Integer>();for(int i=0;i<count;i++){values.add(i);}return Collections.unmodifiableList(values);
    }
    private static List<Integer> accessible(List<Integer> values,int count){
        if(values==null||values.size()>count||count<1||count>4096){throw invalid("侧面可访问槽列表无效");}
        Set<Integer> unique=new TreeSet<Integer>();for(Integer slot:values){if(slot==null||slot<0||slot>=count||!unique.add(slot)){throw invalid("可访问槽越界或重复");}}
        return Collections.unmodifiableList(new ArrayList<Integer>(unique));
    }
    private void genericAnchor(Endpoint endpoint,int slotCount){
        if(endpoint==null||endpoint.location!=TaskConfiguration.Location.BLOCK||!worldKey.equals(endpoint.worldKey)||endpoint.dimension!=dimension
                ||!generic(endpoint)||endpoint.adapterVersion!=1||endpoint.playerUuid!=null||endpoint.slot!=0||endpoint.side< -1||endpoint.side>5
                ||slotCount<1||slotCount>4096){throw invalid("通用容器锚点、访问面或布局不符");}
    }
    private void storageEndpoint(Endpoint endpoint,Map<String,StorageLayout> layouts,Map<String,StorageLayout> retained,int anchorSlot,String usage){
        if(!generic(endpoint)){endpoint(endpoint,"minecraft-chest",anchorSlot==0?0:26);return;}
        StorageLayout layout=layouts.containsKey(usage)?layouts.get(usage):layouts.get(viewKey(endpoint));
        if(layout==null){throw invalid("通用容器缺少显式布局，旧配置不可扩权");}
        genericAnchor(layout.anchor,layout.slotCount);
        if(!sameView(layout.anchor,endpoint)||endpoint.inventorySlots!=layout.slotCount||endpoint.slot>=layout.slotCount
                ||anchorSlot==0&&endpoint.slot!=0||anchorSlot!=0&&!layout.accessible.contains(endpoint.slot)){throw invalid("通用库存物理槽、适配或访问面与确认布局不符");}
        retained.put(layouts.containsKey(usage)?usage:viewKey(endpoint),layout);
    }
    private static void sameStorageView(Map<String,Endpoint> views,Endpoint endpoint){
        Endpoint previous=views.put(endpoint.physicalInventoryId(),endpoint);
        if(previous!=null&&!samePhysicalLayout(previous,endpoint)){throw invalid("同物理库存不能混用适配或完整布局");}
    }
    private static boolean samePhysicalLayout(Endpoint first,Endpoint second){
        return first.physicalInventoryId().equals(second.physicalInventoryId())&&first.adapter.equals(second.adapter)
                &&first.adapterVersion==second.adapterVersion&&first.inventorySlots==second.inventorySlots;
    }
    private static String viewKey(Endpoint endpoint){return endpoint.physicalInventoryId()+"|side="+endpoint.side;}
    private static String usageKey(int node,Role role,Endpoint endpoint){return "usage|"+node+"|"+role+"|"+endpoint.physicalInventoryId();}
    private static StorageLayout usageLayout(Map<String,StorageLayout> layouts,int node,Role role,Endpoint endpoint){
        StorageLayout layout=layouts.get(usageKey(node,role,endpoint));return layout==null?layouts.get(viewKey(endpoint)):layout;
    }

    private void endpoint(Endpoint endpoint,String adapter,int lastSlot){
        if(endpoint==null||endpoint.location!=TaskConfiguration.Location.BLOCK||!worldKey.equals(endpoint.worldKey)||endpoint.dimension!=dimension
                ||!adapter.equals(endpoint.adapter)||endpoint.adapterVersion!=1||endpoint.side!=-1||endpoint.playerUuid!=null||endpoint.slot<0||endpoint.slot>lastSlot){throw invalid("端点世界、维度、类型、适配版本或槽位不符");}
    }
    private void validateChoice(int id,WorkbenchSelection choice){
        ExecutionPlan.Node node=node(id);
        if(choice==null||choice.nodeId!=id||!node.recipeKey.equals(choice.recipeKey)||!node.output.equals(choice.output)||node.target!=choice.target
                ||node.outputPerRun!=choice.outputPerRun||!node.inputsPerRun.equals(choice.inputsPerRun)
                ||!node.returnsPerRun.equals(choice.returnsPerRun)||choice.grid.size()!=9){throw invalid("工作台布局与冻结节点不一致");}
        Map<String,Long> grid=new LinkedHashMap<String,Long>();
        for(String item:choice.grid){if(item==null){continue;}Long before=grid.get(item);grid.put(item,before==null?1L:before+1);}
        if(!grid.equals(node.inputsPerRun)){throw invalid("工作台九格材料与冻结投入不同");}
    }
    private void validateFurnace(int id,FurnaceSelection choice){
        ExecutionPlan.Node node=node(id);
        if(choice==null||choice.nodeId!=id||!choice.snapshotId.equals(plan.snapshotId)
                ||!planData(choice.plan).equals(planData(plan))||!node.recipeKey.equals(choice.recipeKey)
                ||!node.output.equals(choice.output)||node.target!=choice.target||node.outputPerRun!=choice.outputPerRun
                ||!node.inputsPerRun.equals(choice.inputsPerRun)||node.inputsPerRun.size()!=1
                ||!node.inputsPerRun.values().iterator().next().equals(1L)||!node.returnsPerRun.isEmpty()){
            throw invalid("熔炉节点选择与当前完整计划快照不一致");
        }
    }

    public Map<String,Object> toData(){
        if(executionStorage){throw new IllegalStateException("执行时合并的仓储不能写回独立配置");}
        Map<String,Object> result=new LinkedHashMap<String,Object>(legacyData());
        result.put("baseSchema",result.get("schema"));result.put("schema",8);
        result.put("executionNodeIds",configuredNodeIds());
        boolean explicitRange=false;
        for(ReceivingConfiguration configuration:receivingConfigurations.values()){
            if(configuration.range.mode!=SlotSelectionRange.Mode.FIXED){explicitRange=true;break;}
        }
        if(explicitRange){
            List<Object> ranges=new ArrayList<Object>();Set<String> seen=new HashSet<String>();
            for(Binding binding:bindings){
                if(binding.role!=Role.DEPOSIT){continue;}
                String key=receivingKey(binding.stepNodeId,binding.endpoint);if(!seen.add(key)){continue;}
                ReceivingConfiguration configuration=receivingConfigurations.get(key);
                ranges.add(data("stepNodeId",binding.stepNodeId,"inventoryId",binding.endpoint.physicalInventoryId(),
                        "mode",configuration.range.mode.name(),"selectedSlots",configuration.range.selected,
                        "slotCount",configuration.slotCount,"accessibleSlots",configuration.accessible));
            }
            result.put("schema",9);result.put("receivingRanges",Collections.unmodifiableList(ranges));
        }
        if(!automaticAccess.isEmpty()){
            List<Object> views=new ArrayList<Object>();for(AutomaticAccess access:automaticAccess.values()){
                List<Object> sides=new ArrayList<Object>();for(Map.Entry<Integer,List<Integer>> side:access.sides.entrySet()){
                    sides.add(data("side",side.getKey(),"accessibleSlots",side.getValue()));}
                views.add(data("stepNodeId",access.node,"role",access.role.name(),"endpoint",access.anchor.toData(),"sides",Collections.unmodifiableList(sides)));
            }
            result.put("accessBaseSchema",result.get("schema"));result.put("schema",10);result.put("automaticAccess",Collections.unmodifiableList(views));
        }
        if(!outputSelections.isEmpty()){
            List<Object> selections=new ArrayList<Object>();
            for(Map.Entry<Integer,OutputSelection> entry:outputSelections.entrySet()){
                OutputSelection selection=entry.getValue();List<Object> productRanges=new ArrayList<>();
                for(Map.Entry<String,SlotSelectionRange> product:selection.products.entrySet()){
                    productRanges.add(data("identity",product.getKey(),"mode",product.getValue().mode.name(),"selectedSlots",product.getValue().selected));
                }
                selections.add(data("stepNodeId",entry.getKey(),"identity",selection.identity,
                        "mode",selection.range.mode.name(),"selectedSlots",selection.range.selected,
                        "productCandidates",new ArrayList<String>(selection.candidates),"productRanges",productRanges));
            }
            result.put("outputBaseSchema",result.get("schema"));result.put("schema",11);result.put("outputSelections",Collections.unmodifiableList(selections));
        }
        if(hasFluidOutput()||fluidBindings.stream().anyMatch(binding->binding.role!=Role.SOURCE&&!genericMachines.containsKey(binding.stepNodeId))){
            // 新合同显式封装，旧格式不能把机器流体输出或无物品布局授权解释为历史来源。
            result.put("fluidBaseSchema",result.get("schema"));result.put("schema",13);
        }
        if(!unboundNodes.isEmpty()){
            List<Object> savedNodes=new ArrayList<Object>();
            for(UnboundNode node:unboundNodes){savedNodes.add(data("id",node.id,"kind",node.kind.name()));}
            // 保留旧站点格式的解释规则，独立卡片只在新版外层保存。
            result.put("unboundBaseSchema",result.get("schema"));
            result.put("schema",14);
            result.put("unboundNodes",Collections.unmodifiableList(savedNodes));
        }
        if(!graphOrder.isEmpty()){
            result.put("graphOrderBaseSchema",result.get("schema"));
            result.put("schema",15);
            result.put("graphOrder",graphOrder);
        }
        if(!fluidStores.isEmpty()){
            List<Object> saved=new ArrayList<>();
            for(GenericFluidPort.Address at:fluidStores){saved.add(at.toData());}
            result.put("storeBaseSchema",result.get("schema"));
            result.put("schema",16);
            result.put("fluidStores",Collections.unmodifiableList(saved));
        }
        return Collections.unmodifiableMap(result);
    }
    private Map<String,Object> legacyData(){
        List<Object> storedBindings=new ArrayList<Object>();for(Binding binding:bindings){storedBindings.add(binding.toData());}
        List<Object> stations=new ArrayList<Object>();
        for(Map.Entry<Integer,Endpoint> station:workbenches.entrySet()){
            stations.add(data("stepNodeId",station.getKey(),"endpoint",station.getValue().toData(),"grid",choices.get(station.getKey()).grid));
        }
        boolean fluidPlan=hasFluidPlan();
        boolean genericLayouts=!storageLayouts.isEmpty()||fluidPlan;
        boolean genericStations=!genericMachines.isEmpty()||fluidPlan;
        if(!sharedStorage&&furnaces.isEmpty()&&!genericLayouts){return data("schema",1,"kind","station-bindings","executable",false,"autoStart",false,
                "worldKey",worldKey,"episode",episode,"playerUuid",playerUuid,"dimension",dimension,"revision",revision,
                "plan",planData(plan),
                "bindings",Collections.unmodifiableList(storedBindings),"workbenches",Collections.unmodifiableList(stations));}
        List<Object> machines=new ArrayList<Object>();
        boolean edited=!machineInputs.isEmpty()||genericLayouts;
        for(Map.Entry<Integer,Endpoint> station:furnaces.entrySet()){
            machines.add(edited?data("stepNodeId",station.getKey(),"endpoint",station.getValue().toData(),
                    "inputConfiguration",machineInput(station.getKey()).toData(),
                    "outputSlots",Collections.unmodifiableList(new ArrayList<Integer>(machineOutputSlots(station.getKey()))))
                    :data("stepNodeId",station.getKey(),"endpoint",station.getValue().toData()));
        }
        Map<String,Object> result=data("schema",fluidPlan?7:genericStations?6:genericLayouts?5:edited?4:sharedStorage?3:2,"kind","station-bindings","executable",false,"autoStart",false,
                "worldKey",worldKey,"episode",episode,"playerUuid",playerUuid,"dimension",dimension,"revision",revision,
                "plan",planData(plan),"bindings",Collections.unmodifiableList(storedBindings),
                "workbenches",Collections.unmodifiableList(stations),"furnaces",Collections.unmodifiableList(machines));
        if(!sharedStorage&&!edited){return result;}
        List<Object> storage=new ArrayList<Object>();for(Endpoint container:storageContainers){
            if(container.doubleChestAxis!=0){storage.add(data("doubleChest",container.toData()));continue;}
            storage.add(genericLayouts?data("x",container.x,"y",container.y,"z",container.z,"adapter",container.adapter,"adapterVersion",container.adapterVersion,"side",container.side)
                    :data("x",container.x,"y",container.y,"z",container.z,"adapter",container.adapter,"adapterVersion",container.adapterVersion));
        }
        Map<String,Object> pooled=new LinkedHashMap<String,Object>(result);pooled.put("storageContainers",Collections.unmodifiableList(storage));
        if(edited){pooled.put("sharedStorage",sharedStorage);}
        if(genericLayouts){
            List<Object> layouts=new ArrayList<Object>();for(Map.Entry<String,StorageLayout> entry:storageLayouts.entrySet()){
                StorageLayout layout=entry.getValue();
                layouts.add(entry.getKey().equals(viewKey(layout.anchor))?data("endpoint",layout.anchor.toData(),"slotCount",layout.slotCount,"accessibleSlots",layout.accessible)
                        :data("endpoint",layout.anchor.toData(),"slotCount",layout.slotCount,"accessibleSlots",layout.accessible,"usage",entry.getKey()));
            }
            pooled.put("inventoryLayouts",Collections.unmodifiableList(layouts));
        }
        if(genericStations){
            List<Object> machineStations=new ArrayList<Object>();
            for(Map.Entry<Integer,Endpoint> station:genericMachines.entrySet()){
                machineStations.add(data("stepNodeId",station.getKey(),"endpoint",station.getValue().toData(),
                        "outputEndpoint",genericMachineOutputs.get(station.getKey()).toData(),
                        "outputAccessibleSlots",machineOutputLayouts.get(station.getKey()).accessible,
                        "inputConfiguration",machineInput(station.getKey()).toData(),
                        "outputSlots",Collections.unmodifiableList(new ArrayList<Integer>(machineOutputSlots(station.getKey())))));
            }
            pooled.put("machineStations",Collections.unmodifiableList(machineStations));
        }
        if(fluidPlan){List<Object> fluids=new ArrayList<Object>();for(FluidBinding binding:fluidBindings){fluids.add(binding.toData());}pooled.put("fluidBindings",Collections.unmodifiableList(fluids));}
        return Collections.unmodifiableMap(pooled);
    }

    /** 恢复只重建配置；当前真实NEI计划和已认证布局仍是权威，不采用文件生成执行资格。 */
    public static StationBindings read(Path path,ExecutionPlan currentPlan,String world,String episode,String player,int dimension,
            List<WorkbenchSelection> availableChoices)throws IOException {
        return read(path,currentPlan,world,episode,player,dimension,availableChoices,Collections.<FurnaceSelection>emptyList(),Collections.<GenericMachineSelection>emptyList(),false,null);
    }
    public static StationBindings read(Path path,ExecutionPlan currentPlan,String world,String episode,String player,int dimension,
            List<WorkbenchSelection> availableChoices,List<FurnaceSelection> furnaceChoices)throws IOException {
        return read(path,currentPlan,world,episode,player,dimension,availableChoices,furnaceChoices,Collections.<GenericMachineSelection>emptyList(),true,null);
    }
    public static StationBindings read(Path path,ExecutionPlan currentPlan,String world,String episode,String player,int dimension,
            List<WorkbenchSelection> availableChoices,List<FurnaceSelection> furnaceChoices,List<GenericMachineSelection> machineChoices)throws IOException {
        return read(path,currentPlan,world,episode,player,dimension,availableChoices,furnaceChoices,machineChoices,true,null);
    }
    private static StationBindings read(Path path,ExecutionPlan currentPlan,String world,String episode,String player,int dimension,
            List<WorkbenchSelection> availableChoices,List<FurnaceSelection> furnaceChoices,List<GenericMachineSelection> machineChoices,
            boolean allowFurnace,SelectionBudget budget)throws IOException {
        return read(path,currentPlan,world,episode,player,dimension,availableChoices,furnaceChoices,machineChoices,allowFurnace,budget,null);
    }
    private static StationBindings read(Path path,ExecutionPlan currentPlan,String world,String episode,String player,int dimension,
            List<WorkbenchSelection> availableChoices,List<FurnaceSelection> furnaceChoices,List<GenericMachineSelection> machineChoices,
            boolean allowFurnace,SelectionBudget budget,String treeScope)throws IOException {
        if(path==null||currentPlan==null||availableChoices==null||availableChoices.size()>512
                ||furnaceChoices==null||furnaceChoices.size()>512||machineChoices==null||machineChoices.size()>512){throw invalid("缺少当前冻结计划或认证布局");}
        text(world);text(episode);text(player);
        try {
            byte[] bytes=stationBytes(path,budget);
            // 版本拆解只改变顶层字段，绝不缓存本次世界、代次或认证布局的绑定结果。
            Map<String,Object> root=treeScope==null?stationData(bytes):
                    new LinkedHashMap<>(GROUP_DATA.parse(path,bytes,StationBindings::stationData));
            if(!"station-bindings".equals(root.get("kind"))){throw invalid("只恢复不可执行站点配置");}
            if(treeScope==null?root.containsKey("treeScope"):!treeScope.equals(root.remove("treeScope"))){
                throw new UnmatchedConfiguration("站点配置不属于当前 NEI 书签组");
            }
            String storedWorld=string(root.get("worldKey")),storedPlayer=string(root.get("playerUuid"));
            int storedDimension=integer(root.get("dimension"));
            text(storedWorld);text(storedPlayer);
            if(!world.equals(storedWorld)||!player.equals(storedPlayer)||dimension!=storedDimension){
                throw new UnmatchedConfiguration("配置世界、玩家或维度不匹配");
            }
            text(string(root.get("episode")));
            Map<String,Object> storedPlan=map(root.get("plan"));
            if(storedPlan.containsKey("stockOnlyNodes")){fields(storedPlan,"snapshotId","roots","nodes","stockOnlyNodes");}
            else{fields(storedPlan,"snapshotId","roots","nodes");}
            String storedSnapshot=string(storedPlan.get("snapshotId"));text(storedSnapshot);
            Map<Integer,Long> storedTargets=planTargets(storedPlan);
            // 先核对完整树身份，再解释该文件版本；其它路线的旧格式与本树恢复无关。
            Map<String,Object> savedIdentity=configurationIdentity(storedPlan);
            Map<String,Object> currentIdentity=configurationIdentity(planData(currentPlan));
            boolean changedTree=!JSON.toJsonTree(savedIdentity).equals(JSON.toJsonTree(currentIdentity));
            if(changedTree&&treeScope==null){
                throw new UnmatchedConfiguration("配置路线不匹配当前真实NEI计划");
            }
            List<GenericFluidPort.Address> restoredStores=new ArrayList<>();
            if(number(root.get("schema"))==16){
                long base=number(root.get("storeBaseSchema"));
                if(base<8||base>15||base==12){throw invalid("共享储液仓储基础格式无效");}
                for(Object raw:list(root.get("fluidStores"),TaskConfiguration.MAX_BINDINGS)){
                    restoredStores.add(GenericFluidPort.Address.fromData(map(raw)));
                }
                if(restoredStores.isEmpty()){throw invalid("共享储液仓储缺少位置");}
                root=new LinkedHashMap<>(root);
                root.remove("storeBaseSchema");root.remove("fluidStores");root.put("schema",base);
            }
            List<String> restoredOrder=new ArrayList<String>();
            if(number(root.get("schema"))==15){
                long base=number(root.get("graphOrderBaseSchema"));
                if((base<8||base>11)&&base!=13&&base!=14){throw invalid("配置图顺序基础格式无效");}
                for(Object raw:list(root.get("graphOrder"),TaskConfiguration.MAX_BINDINGS)){
                    restoredOrder.add(string(raw));
                }
                if(restoredOrder.isEmpty()){throw invalid("配置图顺序不能为空");}
                root=new LinkedHashMap<String,Object>(root);
                root.remove("graphOrderBaseSchema");root.remove("graphOrder");root.put("schema",base);
            }
            List<UnboundNode> restoredUnbound=new ArrayList<UnboundNode>();
            if(number(root.get("schema"))==14){
                long base=number(root.get("unboundBaseSchema"));
                if((base<8||base>11)&&base!=13){throw invalid("未配置节点基础格式无效");}
                for(Object raw:list(root.get("unboundNodes"),MAX_UNBOUND_NODES)){
                    Map<String,Object> stored=map(raw);
                    fields(stored,"id","kind");
                    restoredUnbound.add(new UnboundNode(string(stored.get("id")),UnboundKind.valueOf(string(stored.get("kind")))));
                }
                if(restoredUnbound.isEmpty()){throw invalid("独立节点格式缺少待配置节点");}
                root=new LinkedHashMap<String,Object>(root);
                root.remove("unboundBaseSchema");root.remove("unboundNodes");root.put("schema",base);
            }
            boolean backpackFluidSchema=number(root.get("schema"))==13;
            if(backpackFluidSchema){
                long base=number(root.get("fluidBaseSchema"));if(base!=8&&base!=9&&base!=10&&base!=11){throw invalid("背包流体基础格式无效");}
                root=new LinkedHashMap<String,Object>(root);root.remove("fluidBaseSchema");root.put("schema",base);
            }
            Map<Integer,OutputSelection> restoredSelections=new LinkedHashMap<Integer,OutputSelection>();
            if(number(root.get("schema"))==11){
                long base=number(root.get("outputBaseSchema"));if(base<8||base>10){throw invalid("输出检测基础格式无效");}
                for(Object raw:list(root.get("outputSelections"),512)){
                    Map<String,Object> stored=map(raw);Set<String> allowedFields=new HashSet<>(Arrays.asList("stepNodeId","identity","mode","selectedSlots","productCandidates","productRanges"));
                    if(!allowedFields.containsAll(stored.keySet())){throw invalid("输出检测字段未知");}
                    List<Integer> selected=new ArrayList<Integer>();for(Object slot:list(stored.get("selectedSlots"),4096)){selected.add(integer(slot));}
                    String primary=string(stored.get("identity"));SlotSelectionRange primaryRange=SlotSelectionRange.of(SlotSelectionRange.Mode.valueOf(string(stored.get("mode"))),selected);
                    Map<String,SlotSelectionRange> products=new LinkedHashMap<>();products.put(primary,primaryRange);
                    if(stored.containsKey("productRanges")){
                        for(Object value:list(stored.get("productRanges"),512)){
                            Map<String,Object> product=map(value);fields(product,"identity","mode","selectedSlots");
                            List<Integer> slots=new ArrayList<>();for(Object slot:list(product.get("selectedSlots"),4096)){slots.add(integer(slot));}
                            products.put(string(product.get("identity")),SlotSelectionRange.of(SlotSelectionRange.Mode.valueOf(string(product.get("mode"))),slots));
                        }
                    }
                    Set<String> candidates=new java.util.LinkedHashSet<>();candidates.add(primary);
                    if(stored.containsKey("productCandidates")){for(Object value:list(stored.get("productCandidates"),512)){candidates.add(string(value));}}
                    OutputSelection selection=new OutputSelection(primary,primaryRange,products,candidates);
                    if(restoredSelections.put(integer(stored.get("stepNodeId")),selection)!=null){throw invalid("输出检测节点重复");}
                }
                if(restoredSelections.isEmpty()){throw invalid("输出检测格式缺少明确节点");}
                root=new LinkedHashMap<String,Object>(root);root.remove("outputSelections");root.remove("outputBaseSchema");root.put("schema",base);
            }
            Map<String,AutomaticAccess> restoredAutomatic=new LinkedHashMap<String,AutomaticAccess>();
            if(number(root.get("schema"))==10){
                long base=number(root.get("accessBaseSchema"));if(base!=8&&base!=9){throw invalid("自动访问面基础格式无效");}
                for(Object raw:list(root.get("automaticAccess"),2048)){
                    Map<String,Object> stored=map(raw);fields(stored,"stepNodeId","role","endpoint","sides");
                    Map<Integer,List<Integer>> sides=new LinkedHashMap<Integer,List<Integer>>();
                    for(Object entry:list(stored.get("sides"),7)){
                        Map<String,Object> side=map(entry);fields(side,"side","accessibleSlots");List<Integer> slots=new ArrayList<Integer>();
                        for(Object slot:list(side.get("accessibleSlots"),4096)){slots.add(integer(slot));}
                        if(sides.put(integer(side.get("side")),slots)!=null){throw invalid("自动访问面重复");}
                    }
                    AutomaticAccess access=new AutomaticAccess(integer(stored.get("stepNodeId")),Role.valueOf(string(stored.get("role"))),Endpoint.fromData(map(stored.get("endpoint"))),sides);
                    if(restoredAutomatic.put(access.key(),access)!=null){throw invalid("自动访问用途重复");}
                }
                if(restoredAutomatic.isEmpty()){throw invalid("自动访问格式缺少明确用途");}
                root=new LinkedHashMap<String,Object>(root);root.remove("automaticAccess");root.remove("accessBaseSchema");root.put("schema",base);
            }
            Map<String,ReceivingConfiguration> restoredReceiving=null;
            if(number(root.get("schema"))==9){
                restoredReceiving=new LinkedHashMap<String,ReceivingConfiguration>();
                for(Object raw:list(root.get("receivingRanges"),TaskConfiguration.MAX_BINDINGS)){
                    Map<String,Object> stored=map(raw);fields(stored,"stepNodeId","inventoryId","mode","selectedSlots","slotCount","accessibleSlots");
                    int id=integer(stored.get("stepNodeId"));String inventory=string(stored.get("inventoryId"));text(inventory);
                    List<Integer> selectedSlots=new ArrayList<Integer>(),accessSlots=new ArrayList<Integer>();
                    for(Object slot:list(stored.get("selectedSlots"),4096)){selectedSlots.add(integer(slot));}
                    for(Object slot:list(stored.get("accessibleSlots"),4096)){accessSlots.add(integer(slot));}
                    SlotSelectionRange range=SlotSelectionRange.of(SlotSelectionRange.Mode.valueOf(string(stored.get("mode"))),selectedSlots);
                    if(restoredReceiving.put(id+"|"+inventory,new ReceivingConfiguration(range,integer(stored.get("slotCount")),accessSlots))!=null){
                        throw invalid("接收容器槽位模式重复");
                    }
                }
                root=new LinkedHashMap<String,Object>(root);root.remove("receivingRanges");root.put("schema",8L);
            }
            boolean scopedSchema=number(root.get("schema"))==8;
            List<Integer> storedScope=new ArrayList<Integer>();
            if(scopedSchema){
                for(Object id:list(root.get("executionNodeIds"),512)){storedScope.add(integer(id));}
                long base=number(root.get("baseSchema"));if(base<1||base>7){throw invalid("执行范围基础格式无效");}
                root=new LinkedHashMap<String,Object>(root);root.remove("executionNodeIds");root.remove("baseSchema");root.put("schema",base);
            }
            long schema=number(root.get("schema"));boolean fluidSchema=schema==7,genericStations=schema==6||fluidSchema,genericLayouts=schema==5||genericStations,edited=schema==4||genericLayouts;
            boolean pooled=schema==3,machine=schema==2;
            if(edited){
                if(fluidSchema){fields(root,"schema","kind","executable","autoStart","worldKey","episode","playerUuid","dimension","revision","plan","bindings","workbenches","furnaces","storageContainers","sharedStorage","inventoryLayouts","machineStations","fluidBindings");}
                else if(genericStations){fields(root,"schema","kind","executable","autoStart","worldKey","episode","playerUuid","dimension","revision","plan","bindings","workbenches","furnaces","storageContainers","sharedStorage","inventoryLayouts","machineStations");}
                else if(genericLayouts){fields(root,"schema","kind","executable","autoStart","worldKey","episode","playerUuid","dimension","revision","plan","bindings","workbenches","furnaces","storageContainers","sharedStorage","inventoryLayouts");}
                else{fields(root,"schema","kind","executable","autoStart","worldKey","episode","playerUuid","dimension","revision","plan","bindings","workbenches","furnaces","storageContainers","sharedStorage");}
                if(!(root.get("sharedStorage") instanceof Boolean)){throw invalid("共享仓储模式必须为显式布尔值");}
                pooled=Boolean.TRUE.equals(root.get("sharedStorage"));machine=!genericLayouts||!list(root.get("furnaces"),512).isEmpty();
                if(machine&&!allowFurnace){throw invalid("旧工作台恢复入口不接受熔炉配置");}
                if(!pooled&&!list(root.get("storageContainers"),128).isEmpty()){throw invalid("旧逐槽来源模式不能夹带共享仓储容器");}
            }else if(pooled){
                fields(root,"schema","kind","executable","autoStart","worldKey","episode","playerUuid","dimension","revision","plan","bindings","workbenches","furnaces","storageContainers");
                machine=!list(root.get("furnaces"),512).isEmpty();
                if(machine&&!allowFurnace){throw invalid("旧工作台恢复入口不接受熔炉配置");}
            }else if(machine){
                if(!allowFurnace){throw invalid("旧工作台恢复入口不接受熔炉配置");}
                fields(root,"schema","kind","executable","autoStart","worldKey","episode","playerUuid","dimension","revision","plan","bindings","workbenches","furnaces");
            }else{fields(root,"schema","kind","executable","autoStart","worldKey","episode","playerUuid","dimension","revision","plan","bindings","workbenches");}
            if((!genericLayouts&&!pooled&&!machine&&schema!=1)||!Boolean.FALSE.equals(root.get("executable"))
                    ||!Boolean.FALSE.equals(root.get("autoStart"))){throw invalid("只恢复不可执行站点配置schema1/2/3/4/5/6/7");}
            List<Endpoint> storage=pooled?readStorageContainers(root,world,dimension,genericLayouts):null;
            Map<String,StorageLayout> layouts=genericLayouts?readStorageLayouts(root,storage):Collections.emptyMap();
            if(changedTree){
                // 共享仓储用途以书签组为边界，各配方编号下的用途仍以原树为边界。
                Map<String,AutomaticAccess> sourceAccess=new LinkedHashMap<>();
                restoredAutomatic.forEach((key,access)->{if(access.role==Role.SOURCE){sourceAccess.put(key,access);}});
                List<FluidBinding> sharedSources=fluidSchema?rebindSharedFluidSources(root,configurationIdentity(storedPlan,true),
                        configurationIdentity(planData(currentPlan),true),currentPlan,world,dimension,restoredStores,storage)
                        :Collections.emptyList();
                StationBindings rebound=new StationBindings(currentPlan,world,episode,player,dimension,number(root.get("revision")),
                        Collections.emptyList(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),
                        storage,Collections.emptyMap(),Collections.emptyMap(),layouts,Collections.emptyMap(),
                        Collections.emptyMap(),Collections.emptyMap(),sharedSources,null,sourceAccess,
                        Collections.emptyMap(),Collections.emptyList(),Collections.emptyList(),restoredStores);
                rebound.treeMatched=false;
                return rebound;
            }
            if(!fluidSchema&&empty(currentPlan,world,episode,player,dimension).hasFluidPlan()){throw invalid("旧站点格式不能解释当前流体计划");}
            if(!backpackFluidSchema&&empty(currentPlan,world,episode,player,dimension).hasFluidOutput()){throw invalid("旧流体站点格式不能解释流体产物");}
            Map<Integer,Long> currentTargets=new LinkedHashMap<Integer,Long>();
            for(ExecutionPlan.Step step:currentPlan.treeSteps){currentTargets.put(step.node.id,step.node.target);}
            List<Binding> restored=new ArrayList<Binding>();
            for(Object raw:list(root.get("bindings"),TaskConfiguration.MAX_BINDINGS)){
                Map<String,Object> binding=map(raw);fields(binding,"stepNodeId","role","endpoint");
                restored.add(new Binding(integer(binding.get("stepNodeId")),Role.valueOf(string(binding.get("role"))),
                        machine||pooled||genericLayouts?Endpoint.fromData(map(binding.get("endpoint"))):readEndpoint(binding.get("endpoint"))));
            }
            Map<Integer,WorkbenchSelection> certified=new LinkedHashMap<Integer,WorkbenchSelection>();
            for(WorkbenchSelection choice:availableChoices){if(choice==null||certified.put(choice.nodeId,choice)!=null){throw invalid("当前认证布局为空或重复");}}
            Map<Integer,Endpoint> stations=new LinkedHashMap<Integer,Endpoint>();Map<Integer,WorkbenchSelection> selected=new LinkedHashMap<Integer,WorkbenchSelection>();
            for(Object raw:list(root.get("workbenches"),512)){
                Map<String,Object> station=map(raw);fields(station,"stepNodeId","endpoint","grid");int node=integer(station.get("stepNodeId"));
                WorkbenchSelection choice=certified.get(node);
                if(choice==null||!JSON.toJsonTree(choice.grid).equals(JSON.toJsonTree(list(station.get("grid"),9)))
                        ||stations.put(node,pooled?Endpoint.fromData(map(station.get("endpoint"))):readEndpoint(station.get("endpoint")))!=null){throw invalid("工作台节点重复、缺少当前认证布局或九格不同");}
                selected.put(node,choice);
            }
            Map<Integer,Endpoint> machines=new LinkedHashMap<Integer,Endpoint>();Map<Integer,FurnaceSelection> selectedMachines=new LinkedHashMap<Integer,FurnaceSelection>();
            Map<Integer,MachineInputConfiguration> inputs=new LinkedHashMap<Integer,MachineInputConfiguration>();
            Map<Integer,Set<Integer>> outputs=new LinkedHashMap<Integer,Set<Integer>>();
            if(machine){
                Map<Integer,FurnaceSelection> certifiedMachines=new LinkedHashMap<Integer,FurnaceSelection>();
                StationBindings expected=empty(currentPlan,world,episode,player,dimension);
                for(FurnaceSelection candidate:furnaceChoices){
                    if(candidate==null||certifiedMachines.put(candidate.nodeId,candidate)!=null){throw invalid("当次熔炉节点选择为空或重复");}
                    expected.validateFurnace(candidate.nodeId,candidate);
                }
                List<?> storedMachines=list(root.get("furnaces"),512);
                if(storedMachines.isEmpty()){throw invalid("熔炉配置缺少当次认证节点选择");}
                for(Object raw:storedMachines){
                Map<String,Object> storedMachine=map(raw);
                if(edited){fields(storedMachine,"stepNodeId","endpoint","inputConfiguration","outputSlots");}
                else{fields(storedMachine,"stepNodeId","endpoint");}
                int node=integer(storedMachine.get("stepNodeId"));
                FurnaceSelection choice=certifiedMachines.get(node);
                if(choice==null||machines.put(node,Endpoint.fromData(map(storedMachine.get("endpoint"))))!=null){throw invalid("熔炉配置节点重复或不匹配当次选择");}
                selectedMachines.put(node,choice);
                if(edited){
                    inputs.put(node,rebindInput(currentPlan,map(storedMachine.get("inputConfiguration")),storedSnapshot,
                            storedTargets.get(node),currentTargets.get(node),node));
                    Set<Integer> detection=new TreeSet<Integer>();
                    for(Object slot:list(storedMachine.get("outputSlots"),4096)){if(!detection.add(integer(slot))){throw invalid("产物检测槽重复");}}
                    outputs.put(node,detection);
                }
                }
            }
            Map<Integer,Endpoint> genericMachines=new LinkedHashMap<Integer,Endpoint>();
            Map<Integer,StorageLayout> genericOutputLayouts=new LinkedHashMap<Integer,StorageLayout>();
            Map<Integer,GenericMachineSelection> genericSelections=new LinkedHashMap<Integer,GenericMachineSelection>();
            if(genericStations){
                Map<Integer,GenericMachineSelection> certifiedGeneric=new LinkedHashMap<Integer,GenericMachineSelection>();
                StationBindings expected=empty(currentPlan,world,episode,player,dimension);
                for(GenericMachineSelection choice:machineChoices){
                    if(choice==null||certifiedGeneric.put(choice.nodeId,choice)!=null){throw invalid("当次通用机器选择为空或重复");}
                    expected.validateGenericSelection(choice.nodeId,choice);
                }
                for(Object raw:list(root.get("machineStations"),512)){
                    Map<String,Object> stored=map(raw);
                    boolean separateOutput=stored.containsKey("outputEndpoint")||stored.containsKey("outputAccessibleSlots");
                    if(separateOutput){fields(stored,"stepNodeId","endpoint","outputEndpoint","outputAccessibleSlots","inputConfiguration","outputSlots");}
                    else{fields(stored,"stepNodeId","endpoint","inputConfiguration","outputSlots");}
                    int id=integer(stored.get("stepNodeId"));GenericMachineSelection choice=certifiedGeneric.get(id);
                    if(choice==null||machines.containsKey(id)||genericMachines.put(id,Endpoint.fromData(map(stored.get("endpoint"))))!=null){
                        throw invalid("通用机器节点重复或缺少当次真实选择");}
                    genericSelections.put(id,choice);
                    Endpoint inputAnchor=genericMachines.get(id);
                    if(separateOutput){
                        List<Integer> outputAccess=new ArrayList<Integer>();for(Object slot:list(stored.get("outputAccessibleSlots"),4096)){outputAccess.add(integer(slot));}
                        Endpoint outputAnchor=Endpoint.fromData(map(stored.get("outputEndpoint")));
                        genericOutputLayouts.put(id,new StorageLayout(outputAnchor,inputAnchor.inventorySlots,accessible(outputAccess,inputAnchor.inventorySlots)));
                    }
                    inputs.put(id,rebindInput(currentPlan,map(stored.get("inputConfiguration")),storedSnapshot,
                            storedTargets.get(id),currentTargets.get(id),id));
                    Set<Integer> detection=new TreeSet<Integer>();
                    for(Object slot:list(stored.get("outputSlots"),4096)){if(!detection.add(integer(slot))){throw invalid("通用产物检测槽重复");}}
                    outputs.put(id,detection);
                }
                if(genericMachines.isEmpty()&&!fluidSchema){throw invalid("schema6缺少通用机器配置");}
            }
            List<FluidBinding> restoredFluids=new ArrayList<FluidBinding>();
            if(fluidSchema){
                if(!empty(currentPlan,world,episode,player,dimension).hasFluidPlan()){throw invalid("schema7必须属于当前显式流体计划");}
                Map<Integer,GenericMachineSelection> currentSelections=new LinkedHashMap<Integer,GenericMachineSelection>();
                for(GenericMachineSelection choice:machineChoices){if(choice!=null){currentSelections.put(choice.nodeId,choice);}}
                StationBindings expected=empty(currentPlan,world,episode,player,dimension);
                for(ExecutionPlan.Step step:currentPlan.steps){
                    if(!step.node.fluidInputsMbPerRun.isEmpty()&&genericMachines.containsKey(step.node.id)){
                        expected.validateGenericSelection(step.node.id,currentSelections.get(step.node.id));
                    }
                }
                for(Object raw:list(root.get("fluidBindings"),TaskConfiguration.MAX_BINDINGS)){
                    FluidBinding binding=FluidBinding.fromData(map(raw));
                    if(!backpackFluidSchema&&binding.role==Role.OUTPUT){throw invalid("旧流体站点格式不能解释OUTPUT角色");}
                    restoredFluids.add(binding);
                }
            }
            // 历史episode只说明文件来源；返回配置绑定当前代次，后续仍须真实近距重新核验。
            StationBindings value=new StationBindings(currentPlan,world,episode,player,dimension,number(root.get("revision")),restored,stations,selected,machines,selectedMachines,storage,inputs,outputs,layouts,genericMachines,genericSelections,genericOutputLayouts,restoredFluids,restoredReceiving,restoredAutomatic,restoredSelections,restoredUnbound,restoredOrder,restoredStores);
            if(restoredSelections.size()!=value.outputSelections.size()){throw invalid("输出检测夹带未配置节点");}
            if(restoredAutomatic.size()!=value.automaticAccess.size()){throw invalid("自动访问面夹带未配置或不匹配用途");}
            if(restoredReceiving!=null&&!restoredReceiving.keySet().equals(value.receivingConfigurations.keySet())){
                throw invalid("接收槽位模式缺少已保存接收用途");
            }
            if(genericLayouts&&value.storageLayouts.size()!=layouts.size()){throw invalid("通用配置夹带未被任何角色引用的库存布局");}
            if(scopedSchema){
                if(!storedScope.equals(value.configuredNodeIds())){throw invalid("保存执行范围与节点配置不一致；请重新配置并保存此树");}
            }else if(!value.configuredNodeIds().isEmpty()&&value.configuredNodeIds().size()!=currentPlan.steps.size()){
                throw invalid("旧格式没有局部执行授权；请在当前树重新配置并保存需要执行的步骤");
            }
            return value;
        }catch(IllegalArgumentException|IllegalStateException error){throw new IOException("站点配置格式或当前身份核对失败",error);}
    }

    private static final ConfigurationParseCache<Map<String,Object>> GROUP_DATA=new ConfigurationParseCache<>();

    static byte[] stationBytes(Path path,SelectionBudget budget)throws IOException {
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||Files.size(path)>MAX_BYTES){throw new IOException("配置不是普通文件或超过2MiB预算");}
        try(FileChannel channel=FileChannel.open(path,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS);
                ByteArrayOutputStream output=new ByteArrayOutputStream()){
            ByteBuffer buffer=ByteBuffer.allocate(8192);int total=0;
            while(channel.read(buffer)!=-1){buffer.flip();int length=buffer.remaining();total+=length;
                if(total>MAX_BYTES){throw new IOException("配置读取超过2MiB预算");}
                if(budget!=null){budget.consume(length);}output.write(buffer.array(),0,length);buffer.clear();}
            return output.toByteArray();
        }
    }

    static Map<String,Object> stationData(byte[] encoded)throws IOException {
        String contents=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(encoded)).toString();
        Map<String,Object> root;
        try(JsonReader reader=new JsonReader(new StringReader(contents))){
            reader.setLenient(false);root=map(readValue(reader,0,new int[1]));
            if(reader.peek()!=JsonToken.END_DOCUMENT){throw invalid("配置后有多余JSON内容");}
        }
        return root;
    }

    // 仅在新存档的暂存目录中写副本。区分正式索引和历史记录，禁止把任意旧快照提升为当前配置。
    static Path copyForWorld(Path source,Path outputDirectory,String fromWorld,String toWorld)throws IOException {
        byte[] bytes=stationBytes(source,null);
        try{
            Map<String,Object> root=stationData(bytes);
            if(!fromWorld.equals(string(root.get("worldKey")))){return null;}
            if(!"station-bindings".equals(root.get("kind"))||!Boolean.FALSE.equals(root.get("executable"))
                    ||!Boolean.FALSE.equals(root.get("autoStart"))){throw invalid("只能迁移不可执行的站点配置");}
            String name=source.getFileName().toString(),player=string(root.get("playerUuid"));
            int dimension=integer(root.get("dimension"));
            String scope=root.containsKey("treeScope")?string(root.get("treeScope")):null;
            if(scope!=null){requireTreeScope(scope);}
            Path target=outputDirectory.resolve(name);
            if(name.startsWith("station-group-latest-")&&scope!=null){
                if(!target.equals(groupLatestPath(outputDirectory,scope,fromWorld,player,dimension))){throw invalid("书签组站点索引不匹配");}
                target=groupLatestPath(outputDirectory,scope,toWorld,player,dimension);
            }else if(name.startsWith("station-latest-")&&scope==null){
                Map<String,Object> plan=map(root.get("plan"));
                boolean legacy=!target.equals(latestPath(outputDirectory,plan,fromWorld,player,dimension,false));
                if(legacy&&!target.equals(latestPath(outputDirectory,plan,fromWorld,player,dimension,true))){throw invalid("站点索引不匹配");}
                target=latestPath(outputDirectory,plan,toWorld,player,dimension,legacy);
            }else if(!name.matches((scope==null?"station-bindings-":"station-group-bindings-")
                    +"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.json")){
                throw invalid("站点历史文件名不匹配");
            }
            rebindWorld(root,fromWorld,toWorld,dimension);
            if(!fromWorld.equals(toWorld)){bytes=JSON.toJson(root).getBytes(StandardCharsets.UTF_8);}
            if(bytes.length>MAX_BYTES){throw invalid("迁移后站点配置超过2MiB预算");}
            Files.write(target,bytes,StandardOpenOption.CREATE_NEW);
            Files.setLastModifiedTime(target,Files.getLastModifiedTime(source,LinkOption.NOFOLLOW_LINKS));
            return target;
        }catch(IllegalArgumentException|IllegalStateException error){throw new IOException("无法迁移站点配置 "+source.getFileName(),error);}
    }

    // 只改已知端点及派生的物理库存标识，配方、物品身份和选槽授权保持原样。
    private static void rebindWorld(Map<String,Object> root,String from,String to,int dimension){
        root.put("worldKey",to);
        String oldId=from.length()+":"+from+":"+dimension+":",newId=to.length()+":"+to+":"+dimension+":";
        for(String field:Arrays.asList("bindings","workbenches","furnaces","storageContainers","inventoryLayouts",
                "machineStations","automaticAccess","fluidBindings","fluidStores","receivingRanges","graphOrder")){
            if(!root.containsKey(field)){continue;}
            List<Object> updated=new ArrayList<>();
            for(Object raw:list(root.get(field),TaskConfiguration.MAX_BINDINGS)){
                if("graphOrder".equals(field)){
                    String id=string(raw);
                    if(id.startsWith("storage:")){
                        String prefix=id.startsWith("storage:fluid:")?"storage:fluid:":"storage:";
                        id=prefix+worldId(id.substring(prefix.length()),oldId,newId);
                    }
                    updated.add(id);continue;
                }
                Map<String,Object> row=map(raw);
                if("fluidStores".equals(field)){rebindEndpoint(row,from,to,dimension);}
                for(String key:Arrays.asList("endpoint","outputEndpoint","doubleChest","address")){
                    if(!row.containsKey(key)){continue;}
                    Map<String,Object> endpoint=map(row.get(key));
                    rebindEndpoint(endpoint,from,to,dimension);
                    row.put(key,endpoint);
                }
                if(row.containsKey("usage")){
                    String[] parts=string(row.get("usage")).split("\\|",4);
                    if(parts.length!=4||!"usage".equals(parts[0])){throw invalid("库存用途格式无效");}
                    row.put("usage","usage|"+parts[1]+"|"+parts[2]+"|"+worldId(parts[3],oldId,newId));
                }
                if(row.containsKey("inventoryId")){row.put("inventoryId",worldId(string(row.get("inventoryId")),oldId,newId));}
                updated.add(row);
            }
            root.put(field,updated);
        }
    }

    private static void rebindEndpoint(Map<String,Object> endpoint,String from,String to,int dimension){
        if(!from.equals(endpoint.get("worldKey"))||integer(endpoint.get("dimension"))!=dimension){throw invalid("端点不属于原世界或维度");}
        endpoint.put("worldKey",to);
    }

    private static String worldId(String id,String oldId,String newId){
        if(!id.startsWith(oldId)){throw invalid("物理库存标识不属于原世界或维度");}
        return newId+id.substring(oldId.length());
    }

    private static List<FluidBinding> rebindSharedFluidSources(Map<String,Object> root,Map<String,Object> savedIdentity,
            Map<String,Object> currentIdentity,ExecutionPlan currentPlan,String world,int dimension,
            List<GenericFluidPort.Address> stores,List<Endpoint> inventory){
        Map<String,Set<Integer>> oldConsumers=new LinkedHashMap<>();
        Set<String> retainedIdentities=new HashSet<>();
        Map<JsonElement,Integer> oldRecipes=countRecipeIdentities(savedIdentity);
        Map<JsonElement,Integer> currentRecipes=countRecipeIdentities(currentIdentity);
        for(Object raw:list(savedIdentity.get("nodes"),512)){
            Map<String,Object> node=map(raw);
            Set<String> fluids=new HashSet<>();
            if(node.containsKey("fluidInputsMb")){fluids.addAll(map(node.get("fluidInputsMb")).keySet());}
            if(node.containsKey("verifiedFluidAlternatives")){
                for(Object choices:map(node.get("verifiedFluidAlternatives")).values()){
                    for(Object choice:list(choices,4096)){fluids.add(string(choice));}
                }
            }
            int id=integer(node.get("id"));
            for(String fluid:fluids){oldConsumers.computeIfAbsent(fluid,ignored->new HashSet<>()).add(id);}
            if(!fluids.isEmpty()){
                JsonElement recipe=recipeIdentity(node);
                if(oldRecipes.get(recipe)==1&&currentRecipes.getOrDefault(recipe,0)==1){retainedIdentities.addAll(fluids);}
            }
        }
        Map<Map<String,Object>,Set<Integer>> pools=new LinkedHashMap<>();
        Map<Map<String,Object>,FluidBinding> sources=new LinkedHashMap<>();
        for(Object raw:list(root.get("fluidBindings"),TaskConfiguration.MAX_BINDINGS)){
            FluidBinding binding=FluidBinding.fromData(map(raw));
            if(binding.role!=Role.SOURCE){continue;}
            if(!world.equals(binding.address.worldKey)||dimension!=binding.address.dimension){throw invalid("流体来源世界或维度不符");}
            Map<String,Object> key=data("fluid",binding.fluidIdentity,"address",binding.address.toData());
            if(!pools.computeIfAbsent(key,ignored->new HashSet<>()).add(binding.stepNodeId)){throw invalid("重复流体来源侧面");}
            sources.putIfAbsent(key,binding);
        }
        List<FluidBinding> rebased=new ArrayList<>();
        for(Map.Entry<Map<String,Object>,FluidBinding> entry:sources.entrySet()){
            FluidBinding source=entry.getValue();
            if(!pools.get(entry.getKey()).equals(oldConsumers.get(source.fluidIdentity))){throw invalid("保存的共享流体源范围不完整");}
            if(!retainedIdentities.contains(source.fluidIdentity)){continue;}
            for(ExecutionPlan.Step step:currentPlan.steps){
                if(!acceptsSourceFluid(step.node,source.fluidIdentity)){continue;}
                if(rebased.size()>=TaskConfiguration.MAX_BINDINGS){throw invalid("共享流体源范围超限");}
                rebased.add(new FluidBinding(step.node.id,Role.SOURCE,source.fluidIdentity,source.address));
            }
        }
        preserveStores(stores,sources.values(),rebased,inventory);
        return rebased;
    }

    /** 同组换树或只执行部分节点时，已核实的旧仓储位置不跟着原材料身份一起丢失。 */
    private static void preserveStores(List<GenericFluidPort.Address> stores,java.util.Collection<FluidBinding> previous,
            List<FluidBinding> retained,List<Endpoint> inventory){
        Set<String> positions=new HashSet<>();
        for(GenericFluidPort.Address at:stores){positions.add(at.physicalOwnerId());}
        for(FluidBinding source:retained){
            if(source.role==Role.SOURCE){positions.add(source.address.physicalOwnerId());}
        }
        for(FluidBinding source:previous){
            GenericFluidPort.Address at=source.address;
            if(source.role==Role.SOURCE&&positions.add(at.physicalOwnerId())
                    &&(inventory==null||inventory.stream().noneMatch(p->p.includesBlock(at.x,at.y,at.z)))){
                stores.add(new GenericFluidPort.Address(at.worldKey,at.dimension,at.x,at.y,at.z,0));
            }
        }
    }

    private static Map<JsonElement,Integer> countRecipeIdentities(Map<String,Object> identity){
        Map<JsonElement,Integer> nodes=new LinkedHashMap<>();
        for(Object raw:list(identity.get("nodes"),512)){
            nodes.merge(recipeIdentity(map(raw)),1,Integer::sum);
        }
        return nodes;
    }

    private static JsonElement recipeIdentity(Map<String,Object> node){
        Map<String,Object> recipe=new LinkedHashMap<>(node);
        recipe.remove("id");
        recipe.remove("dependencies");
        return JSON.toJsonTree(recipe);
    }

    private static List<Endpoint> readStorageContainers(Map<String,Object> root,String world,int dimension,boolean genericLayouts){
        List<Endpoint> storage=new ArrayList<>();
        for(Object raw:list(root.get("storageContainers"),128)){
            Map<String,Object> container=map(raw);
            if(genericLayouts&&container.containsKey("doubleChest")){
                fields(container,"doubleChest");
                Endpoint pair=Endpoint.fromData(map(container.get("doubleChest")));
                if(pair.doubleChestAxis==0||pair.slot!=0||!world.equals(pair.worldKey)||dimension!=pair.dimension){throw invalid("共享双箱绑定不符");}
                storage.add(pair);
                continue;
            }
            if(genericLayouts){fields(container,"x","y","z","adapter","adapterVersion","side");}
            else{fields(container,"x","y","z","adapter","adapterVersion");}
            storage.add(Endpoint.block(world,dimension,integer(container.get("x")),integer(container.get("y")),integer(container.get("z")),
                    string(container.get("adapter")),integer(container.get("adapterVersion")),0,genericLayouts?integer(container.get("side")):-1));
        }
        return storage;
    }

    private static Map<String,StorageLayout> readStorageLayouts(Map<String,Object> root,List<Endpoint> storage){
        Map<String,StorageLayout> layouts=new LinkedHashMap<>();
        for(Object raw:list(root.get("inventoryLayouts"),896)){
            Map<String,Object> layout=map(raw);
            if(layout.containsKey("usage")){fields(layout,"endpoint","slotCount","accessibleSlots","usage");}
            else{fields(layout,"endpoint","slotCount","accessibleSlots");}
            Endpoint anchor=Endpoint.fromData(map(layout.get("endpoint")));
            int slotCount=integer(layout.get("slotCount"));
            List<Integer> accessSlots=new ArrayList<>();
            for(Object slot:list(layout.get("accessibleSlots"),4096)){accessSlots.add(integer(slot));}
            String key=layout.containsKey("usage")?string(layout.get("usage")):viewKey(anchor);
            if(layouts.put(key,new StorageLayout(anchor,slotCount,accessible(accessSlots,slotCount)))!=null){throw invalid("通用库存布局重复");}
        }
        if(storage!=null){for(int index=0;index<storage.size();index++){
            Endpoint anchor=storage.get(index);if(!generic(anchor)){continue;}
            StorageLayout layout=usageLayout(layouts,-1,Role.SOURCE,anchor);
            if(layout==null||!sameView(layout.anchor,anchor)){throw invalid("共享容器没有同访问面的显式布局");}
            storage.set(index,anchor.inventorySlot(layout.slotCount,0,anchor.side));
        }}
        return layouts;
    }

    static final class Latest {
        final StationBindings bindings;
        final String name;
        final boolean treeMatched;
        Latest(StationBindings bindings,String name){this.bindings=bindings;this.name=name;this.treeMatched=bindings.treeMatched;}
    }
    static Latest readLatest(Path directory,ExecutionPlan plan,String world,String episode,String player,int dimension,
            List<WorkbenchSelection> availableChoices)throws IOException {
        return readLatest(directory,plan,world,episode,player,dimension,availableChoices,Collections.<FurnaceSelection>emptyList(),Collections.<GenericMachineSelection>emptyList(),false);
    }
    static Latest readLatest(Path directory,ExecutionPlan plan,String world,String episode,String player,int dimension,
            List<WorkbenchSelection> availableChoices,List<FurnaceSelection> furnaceChoices)throws IOException {
        return readLatest(directory,plan,world,episode,player,dimension,availableChoices,furnaceChoices,Collections.<GenericMachineSelection>emptyList(),true);
    }
    static Latest readLatest(Path directory,ExecutionPlan plan,String world,String episode,String player,int dimension,
            List<WorkbenchSelection> availableChoices,List<FurnaceSelection> furnaceChoices,List<GenericMachineSelection> machineChoices)throws IOException {
        return readLatest(directory,plan,world,episode,player,dimension,availableChoices,furnaceChoices,machineChoices,true);
    }
    static StationBindings readIndexed(Path directory,ExecutionPlan plan,String world,String episode,String player,int dimension,
            List<WorkbenchSelection> workbenches,List<FurnaceSelection> furnaces,List<GenericMachineSelection> machines)throws IOException {
        // 自动补料只认这棵树本人的保存索引；其它树的历史配置不能作为仓储来源。
        Path latest=latestPath(directory,plan,world,player,dimension);
        if(!Files.exists(latest,LinkOption.NOFOLLOW_LINKS)){latest=latestPath(directory,plan,world,player,dimension,true);}
        return Files.exists(latest,LinkOption.NOFOLLOW_LINKS)?read(latest,plan,world,episode,player,dimension,workbenches,furnaces,machines):null;
    }
    static Latest readLatest(Path directory,ExecutionPlan plan,String world,String episode,String player,int dimension,
            List<WorkbenchSelection> workbenches,List<FurnaceSelection> furnaces,List<GenericMachineSelection> machines,String treeScope)throws IOException {
        requireTreeScope(treeScope);
        if(directory==null){throw invalid("缺少可信配置目录");}
        if(Files.notExists(directory,LinkOption.NOFOLLOW_LINKS)){return null;}
        if(!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS)){throw new IOException("配置目录不是普通目录");}
        Path groups=directory.resolve("bookmark-groups");
        if(Files.notExists(groups,LinkOption.NOFOLLOW_LINKS)){return null;}
        if(!Files.isDirectory(groups,LinkOption.NOFOLLOW_LINKS)){throw new IOException("书签组配置目录不是普通目录");}
        Path latest=groupLatestPath(groups,treeScope,world,player,dimension);
        if(Files.notExists(latest,LinkOption.NOFOLLOW_LINKS)){return null;}
        StationBindings loaded=read(latest,plan,world,episode,player,dimension,workbenches,furnaces,machines,true,null,treeScope);
        return new Latest(loaded,latest.getFileName().toString());
    }
    static StationBindings readIndexed(Path directory,ExecutionPlan plan,String world,String episode,String player,int dimension,
            List<WorkbenchSelection> workbenches,List<FurnaceSelection> furnaces,List<GenericMachineSelection> machines,String treeScope)throws IOException {
        Latest latest=readLatest(directory,plan,world,episode,player,dimension,workbenches,furnaces,machines,treeScope);
        return latest==null?null:latest.bindings;
    }
    private static Latest readLatest(Path directory,ExecutionPlan plan,String world,String episode,String player,int dimension,
            List<WorkbenchSelection> availableChoices,List<FurnaceSelection> furnaceChoices,List<GenericMachineSelection> machineChoices,boolean allowFurnace)throws IOException {
        if(directory==null||!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS)){throw new IOException("配置目录不存在或不是普通目录");}
        Path latest=latestPath(directory,plan,world,player,dimension);
        if(Files.exists(latest,LinkOption.NOFOLLOW_LINKS)){
            // 索引损坏不能退回旧配置，避免悄悄恢复已取消范围或旧机器坐标。
            return new Latest(read(latest,plan,world,episode,player,dimension,availableChoices,furnaceChoices,machineChoices,allowFurnace,new SelectionBudget()),latest.getFileName().toString());
        }
        Path legacy=latestPath(directory,plan,world,player,dimension,true);
        if(Files.exists(legacy,LinkOption.NOFOLLOW_LINKS)){
            return new Latest(read(legacy,plan,world,episode,player,dimension,availableChoices,furnaceChoices,machineChoices,allowFurnace,new SelectionBudget()),legacy.getFileName().toString());
        }
        List<Candidate> candidates=new ArrayList<Candidate>();int entries=0;
        try(java.nio.file.DirectoryStream<Path> stream=Files.newDirectoryStream(directory)){
            for(Path file:stream){
                if(++entries>256){throw new IOException("配置目录超过256项，请先整理");}
                if(!file.getFileName().toString().matches("station-bindings-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.json")){continue;}
                try{
                    java.nio.file.attribute.BasicFileAttributes attributes=Files.readAttributes(file,java.nio.file.attribute.BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
                    if(attributes.isRegularFile()&&attributes.size()<=MAX_BYTES){candidates.add(new Candidate(file,attributes.lastModifiedTime()));}
                }catch(IOException vanished){/* 候选已消失或无法读取，不改变当前配置。 */}
            }
        }
        Collections.sort(candidates,(left,right)->{
            int time=right.modified.compareTo(left.modified);
            return time==0?left.file.getFileName().toString().compareTo(right.file.getFileName().toString()):time;
        });
        SelectionBudget budget=new SelectionBudget();IOException newestFailure=null;
        // 较新的其他路线或坏文件不能遮住当前路线；所有候选合计读取也必须有界。
        for(Candidate candidate:candidates){
            try{return new Latest(read(candidate.file,plan,world,episode,player,dimension,availableChoices,furnaceChoices,machineChoices,allowFurnace,budget),candidate.file.getFileName().toString());}
            catch(UnmatchedConfiguration unrelated){continue;}
            catch(IOException rejected){if(budget.exceeded){throw rejected;}if(newestFailure==null){newestFailure=rejected;}}
        }
        // 继续检查全部有界候选后才报告失败；新坏文件或其它树不能遮住旧的有效配置。
        if(newestFailure!=null){throw new IOException("最近保存配置未能匹配："+newestFailure.getMessage(),newestFailure);}
        throw new IOException("尚无匹配当前世界、玩家和计划的有效已保存配置");
    }
    private static final class Candidate {
        final Path file;final java.nio.file.attribute.FileTime modified;
        Candidate(Path file,java.nio.file.attribute.FileTime modified){this.file=file;this.modified=modified;}
    }
    private static final class UnmatchedConfiguration extends IOException {
        private static final long serialVersionUID=1L;
        UnmatchedConfiguration(String reason){super("站点配置格式或当前身份核对失败",invalid(reason));}
    }
    private static Path latestPath(Path directory,ExecutionPlan plan,String world,String player,int dimension)throws IOException {
        return latestPath(directory,plan,world,player,dimension,false);
    }
    private static Path latestPath(Path directory,ExecutionPlan plan,String world,String player,int dimension,boolean legacy)throws IOException {
        return latestPath(directory,planData(plan),world,player,dimension,legacy);
    }
    private static Path latestPath(Path directory,Map<String,Object> storedPlan,String world,String player,int dimension,boolean legacy)throws IOException {
        Map<String,Object> identityPlan=legacy?new LinkedHashMap<String,Object>(storedPlan):configurationIdentity(storedPlan);
        if(legacy){identityPlan.remove("snapshotId");}
        return indexedPath(directory,"station-latest-",data("worldKey",world,"playerUuid",player,"dimension",dimension,"plan",identityPlan));
    }
    private static Path groupLatestPath(Path directory,String treeScope,String world,String player,int dimension)throws IOException {
        return indexedPath(directory,"station-group-latest-",data("worldKey",world,"playerUuid",player,"dimension",dimension,"treeScope",treeScope));
    }
    static void requireTreeScope(String treeScope){
        if(treeScope==null||!treeScope.matches("nei-group:[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")){
            throw invalid("无法确认 NEI 书签组身份");
        }
    }
    private static Path indexedPath(Path directory,String prefix,Map<String,Object> identity)throws IOException {
        byte[] encoded=JSON.toJson(canonicalIdentity(identity)).getBytes(StandardCharsets.UTF_8);
        try{
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(encoded);StringBuilder key=new StringBuilder();
            for(byte value:digest){key.append(Character.forDigit((value>>>4)&15,16));key.append(Character.forDigit(value&15,16));}
            return directory.resolve(prefix+key+".json");
        }catch(NoSuchAlgorithmException unavailable){throw new IOException("当前环境缺少配置索引摘要算法",unavailable);}
    }
    private static Object canonicalIdentity(Object value){
        if(value instanceof Map<?,?>){
            Map<String,Object> sorted=new java.util.TreeMap<String,Object>();
            for(Map.Entry<?,?> entry:((Map<?,?>)value).entrySet()){sorted.put((String)entry.getKey(),canonicalIdentity(entry.getValue()));}return sorted;
        }
        if(value instanceof List<?>){List<Object> values=new ArrayList<Object>();for(Object entry:(List<?>)value){values.add(canonicalIdentity(entry));}return values;}
        return value;
    }
    private static final class SelectionBudget {
        int bytes;boolean exceeded;
        void consume(int count)throws IOException {
            if(count>16*1024*1024-bytes){exceeded=true;throw new IOException("匹配配置累计读取超过16MiB预算");}
            bytes+=count;
        }
    }

    private static Map<String,Object> planData(ExecutionPlan plan){
        List<Object> nodes=new ArrayList<Object>();
        for(ExecutionPlan.Step step:plan.treeSteps){ExecutionPlan.Node node=step.node;
            Map<String,Object> value=data("id",node.id,"recipeKey",node.recipeKey,"output",node.output,"target",node.target,"outputPerRun",node.outputPerRun,
                    "inputs",node.inputsPerRun,"returns",node.returnsPerRun,"dependencies",node.dependencies);
            if(!node.fluidInputsMbPerRun.isEmpty()){
                Map<String,Object> fluid=new LinkedHashMap<String,Object>(value);
                fluid.put("fluidInputsMb",node.fluidInputsMbPerRun);
                if(!node.verifiedFluidAlternatives.isEmpty()){fluid.put("verifiedFluidAlternatives",node.verifiedFluidAlternatives);}
                value=Collections.unmodifiableMap(fluid);
            }
            if(node.outputKind==ExecutionPlan.OutputKind.FLUID_MB){Map<String,Object> fluid=new LinkedHashMap<String,Object>(value);fluid.put("outputKind",node.outputKind.name());value=Collections.unmodifiableMap(fluid);}
            if(!node.catalysts.isEmpty()){
                Map<String,Object> withCatalysts=new LinkedHashMap<>(value);
                withCatalysts.put("catalysts",node.catalysts);
                value=Collections.unmodifiableMap(withCatalysts);
            }
            if(node.verifiedChanceOutput){
                Map<String,Object> chance=new LinkedHashMap<>(value);
                chance.put("maximumOutputPerRun",node.maximumOutputPerRun);
                value=Collections.unmodifiableMap(chance);
            }
            if(!node.verifiedItemAlternatives.isEmpty()){
                Map<String,Object> alternatives=new LinkedHashMap<>(value);
                alternatives.put("verifiedItemAlternatives",node.verifiedItemAlternatives);
                value=Collections.unmodifiableMap(alternatives);
            }
            nodes.add(value);
        }
        Map<String,Object> value=data("snapshotId",plan.snapshotId,"roots",plan.treeRoots,"nodes",Collections.unmodifiableList(nodes));
        if(plan.stockOnlyNodes.isEmpty()){return value;}
        Map<String,Object> stockOnly=new LinkedHashMap<>(value);
        stockOnly.put("stockOnlyNodes",plan.stockOnlyData());
        return Collections.unmodifiableMap(stockOnly);
    }

    private static Map<String,Object> configurationIdentity(Map<String,Object> plan){
        return configurationIdentity(plan,false);
    }
    private static Map<String,Object> configurationIdentity(Map<String,Object> plan,boolean compareFluidChoices){
        List<Object> nodes=new ArrayList<Object>();
        for(Object raw:list(plan.get("nodes"),512)){
            Map<String,Object> node=new LinkedHashMap<String,Object>(map(raw));
            node.remove("target");
            // 旧站点仍按其保存的精确身份。可选投入另由串行槽容量记录授权。
            node.remove("verifiedItemAlternatives");
            // 同树沿用旧索引和精确来源。改树重绑时再核对原消费配方及其候选集合。
            if(!compareFluidChoices){node.remove("verifiedFluidAlternatives");}
            if(node.containsKey("returns")){
                node.put("returns",org.betterautosteve.task.WorkbenchTransaction.configurationReturns(node.get("recipeKey"),node.get("returns")));
            }
            nodes.add(node);
        }
        return plan.containsKey("stockOnlyNodes")
                ?data("roots",plan.get("roots"),"nodes",nodes,"stockOnlyNodes",plan.get("stockOnlyNodes"))
                :data("roots",plan.get("roots"),"nodes",nodes);
    }

    private static Map<String,Object> configurationIdentity(ExecutionPlan plan,RecipeTreeSnapshot snapshot){
        Map<String,Object> identity=configurationIdentity(plan);
        if(!plan.configurationOnly||!identity.containsKey("stockOnlyNodes")){return identity;}
        Map<String,Object> stockOnly=new LinkedHashMap<>(map(identity.get("stockOnlyNodes")));
        Set<Integer> roots=new HashSet<>(snapshot.roots);
        for(RecipeTreeSnapshot.Node node:snapshot.nodes){
            String identityValue=node.inputIdentity==null?node.preferredIdentity:node.inputIdentity;
            String stored=String.valueOf(stockOnly.get(Integer.toString(node.id)));
            if(node.recipeKey==null&&!roots.contains(node.id)&&java.util.Objects.equals(identityValue,stored)){
                stockOnly.remove(Integer.toString(node.id));
            }
        }
        Map<String,Object> normalized=new LinkedHashMap<>(identity);
        if(stockOnly.isEmpty()){normalized.remove("stockOnlyNodes");}
        else{normalized.put("stockOnlyNodes",stockOnly);}
        return normalized;
    }

    private static Map<Integer,Long> planTargets(Map<String,Object> plan){
        Map<Integer,Long> targets=new LinkedHashMap<Integer,Long>();
        for(Object raw:list(plan.get("nodes"),512)){
            Map<String,Object> node=map(raw);
            long target=number(node.get("target"));
            if(target<0||targets.put(integer(node.get("id")),target)!=null){throw invalid("配置节点目标无效");}
        }
        return targets;
    }

    private static MachineInputConfiguration rebindInput(ExecutionPlan plan,Map<String,Object> input,String originalSnapshot,
            Long originalTarget,Long currentTarget,int node){
        Map<String,Object> savedNode=map(input.get("node"));
        // 槽编辑先核对原文件所属节点，再换成当次捕获的目标，不接受文件里不一致的交叉绑定。
        if(originalTarget==null||currentTarget==null||integer(savedNode.get("id"))!=node
                ||!originalTarget.equals(savedNode.get("target"))||!originalSnapshot.equals(savedNode.get("snapshotId"))){
            throw invalid("机器输入与原配置节点或数量不一致");
        }
        Map<String,Object> reboundNode=new LinkedHashMap<String,Object>(savedNode);
        reboundNode.put("snapshotId",plan.snapshotId);reboundNode.put("target",currentTarget);
        Map<String,Object> rebound=new LinkedHashMap<String,Object>(input);
        rebound.put("node",reboundNode);
        return MachineInputConfiguration.fromData(plan,rebound).recipeAmounts();
    }
    private static Endpoint readEndpoint(Object raw){
        Map<String,Object> endpoint=map(raw);
        // 仅兼容本片旧writer遗漏的BLOCK空玩家字段，其他缺失或未知字段仍交原严格契约拒绝。
        if(!endpoint.containsKey("playerUuid")&&"BLOCK".equals(endpoint.get("location"))){endpoint=new LinkedHashMap<String,Object>(endpoint);endpoint.put("playerUuid",null);}
        return Endpoint.fromData(endpoint);
    }
    private static Object readValue(JsonReader reader,int depth,int[] tokens)throws IOException {
        if(depth>32||++tokens[0]>200000){throw invalid("配置JSON嵌套或规模超限");}
        switch(reader.peek()){
            case BEGIN_OBJECT:
                reader.beginObject();Map<String,Object> object=new LinkedHashMap<String,Object>();
                while(reader.hasNext()){String name=reader.nextName();if(object.containsKey(name)){throw invalid("配置JSON字段重复");}object.put(name,readValue(reader,depth+1,tokens));}
                reader.endObject();return object;
            case BEGIN_ARRAY:
                reader.beginArray();List<Object> values=new ArrayList<Object>();while(reader.hasNext()){values.add(readValue(reader,depth+1,tokens));}reader.endArray();return values;
            case STRING:return reader.nextString();
            case BOOLEAN:return reader.nextBoolean();
            case NULL:reader.nextNull();return null;
            case NUMBER:
                String numeric=reader.nextString();if(!numeric.matches("-?(0|[1-9][0-9]*)")){throw invalid("配置数值必须为精确整数");}return Long.valueOf(numeric);
            default:throw invalid("配置JSON内容无效");
        }
    }
    private static Map<String,Object> map(Object raw){
        if(!(raw instanceof Map<?,?>)){throw invalid("配置字段需要对象");}Map<String,Object> value=new LinkedHashMap<String,Object>();
        for(Map.Entry<?,?> entry:((Map<?,?>)raw).entrySet()){if(!(entry.getKey() instanceof String)){throw invalid("配置字段名无效");}value.put((String)entry.getKey(),entry.getValue());}return value;
    }
    private static List<?> list(Object value,int maximum){if(!(value instanceof List<?>)||((List<?>)value).size()>maximum){throw invalid("配置列表无效或超限");}return (List<?>)value;}
    private static void fields(Map<String,Object> value,String... fields){if(value.size()!=fields.length||!value.keySet().equals(new HashSet<String>(Arrays.asList(fields)))){throw invalid("配置字段缺失或未知");}}
    private static String string(Object value){if(!(value instanceof String)){throw invalid("配置标识必须为字符串");}return (String)value;}
    private static long number(Object value){if(!(value instanceof Long)){throw invalid("配置数值必须为精确整数");}return ((Long)value).longValue();}
    private static int integer(Object value){long number=number(value);if(number<Integer.MIN_VALUE||number>Integer.MAX_VALUE){throw invalid("配置整数超限");}return (int)number;}

    /** 后台仅处理不可变纯数据；可信目录内发布新UUID文件，不覆盖任务、WAL或旧配置。 */
    public static Path write(Path directory,StationBindings bindings)throws IOException {
        return writeStation(directory,bindings,null);
    }
    public static Path write(Path directory,StationBindings bindings,String treeScope)throws IOException {
        requireTreeScope(treeScope);
        return writeStation(directory,bindings,treeScope);
    }
    private static Path writeStation(Path directory,StationBindings bindings,String treeScope)throws IOException {
        if(directory==null||bindings==null){throw invalid("缺少可信目录或配置");}
        if(!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS)){throw new IOException("配置目录不存在或不是普通目录");}
        Path parent=directory.toRealPath();
        if(treeScope!=null){
            parent=parent.resolve("bookmark-groups");
            try{Files.createDirectory(parent);}
            catch(java.nio.file.FileAlreadyExistsException existing){
                if(!Files.isDirectory(parent,LinkOption.NOFOLLOW_LINKS)){throw new IOException("书签组配置目录不是普通目录",existing);}
            }
        }
        Map<String,Object> snapshot=new LinkedHashMap<>(bindings.toData());
        if(treeScope!=null){snapshot.put("treeScope",treeScope);}
        byte[] encoded=JSON.toJson(snapshot).getBytes(StandardCharsets.UTF_8);
        if(encoded.length>MAX_BYTES){throw new IOException("站点配置超过2MiB预算");}
        Path temporary=Files.createTempFile(parent,".station-bindings-",".tmp");
        boolean published=false;
        try{
            try(FileChannel channel=FileChannel.open(temporary,StandardOpenOption.WRITE)){
                ByteBuffer buffer=ByteBuffer.wrap(encoded);while(buffer.hasRemaining()){channel.write(buffer);}channel.force(true);
            }
            String prefix=treeScope==null?"station-bindings-":"station-group-bindings-";
            Path destination=parent.resolve(prefix+UUID.randomUUID()+".json");
            try{Files.createLink(destination,temporary);}catch(UnsupportedOperationException error){throw new IOException("文件系统不支持原子新配置发布",error);}
            try{
                // 历史仍独立保留；固定完整快照按身份直接读取，不随历史总数增长失效。
                Path latest=treeScope==null?latestPath(parent,bindings.plan,bindings.worldKey,bindings.playerUuid,bindings.dimension)
                        :groupLatestPath(parent,treeScope,bindings.worldKey,bindings.playerUuid,bindings.dimension);
                if(Files.exists(latest,LinkOption.NOFOLLOW_LINKS)&&!Files.isRegularFile(latest,LinkOption.NOFOLLOW_LINKS)){
                    throw new IOException("最新配置索引不是普通文件，保存未完成");
                }
                Path indexTemporary=Files.createTempFile(parent,".station-latest-",".tmp");
                try{
                    // 索引是独立副本，不能把历史硬链接当可替换快照复用。
                    try(FileChannel channel=FileChannel.open(indexTemporary,StandardOpenOption.WRITE)){
                        ByteBuffer buffer=ByteBuffer.wrap(encoded);while(buffer.hasRemaining()){channel.write(buffer);}channel.force(true);
                    }
                    // 历史硬链接已保存完整内容。发布前完成清理，避免成功后误报失败并撤回共享仓储。
                    Files.delete(temporary);
                    try{TaskSessionStore.moveAtomicallyWithRetry(indexTemporary,latest);published=true;}
                    catch(AtomicMoveNotSupportedException unsupported){throw new IOException("文件系统不支持原子配置索引替换，保存未完成",unsupported);}
                }finally{if(!published){Files.deleteIfExists(indexTemporary);}}
                return destination;
            }catch(IOException|RuntimeException failure){
                // 未完成索引发布的候选不能被旧目录回退加载；只撤回本次独占的新历史文件。
                try{Files.deleteIfExists(destination);}catch(IOException cleanup){failure.addSuppressed(cleanup);}throw failure;
            }
        }finally{if(!published){Files.deleteIfExists(temporary);}}
    }
    private static Map<String,Object> data(Object... pairs){Map<String,Object> value=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2){value.put((String)pairs[i],pairs[i+1]);}return Collections.unmodifiableMap(value);}
    private static void text(String value){
        if(value==null||value.isEmpty()||value.length()>1024){throw invalid("配置身份长度无效");}
        for(int i=0;i<value.length();i++){
            char unit=value.charAt(i);if(Character.isHighSurrogate(unit)){if(++i>=value.length()||!Character.isLowSurrogate(value.charAt(i))){throw invalid("配置身份Unicode无效");}}
            else if(Character.isLowSurrogate(unit)){throw invalid("配置身份Unicode无效");}
        }
    }
    private static IllegalArgumentException invalid(String reason){return new IllegalArgumentException(reason);}
}
