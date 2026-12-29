package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 只描述明确配置的物理槽位；角色别名与面向不能制造第二份库存。 */
public final class TaskConfiguration {
    public static final int MAX_BINDINGS = 4096;
    public enum Role { SOURCE, INPUT, OUTPUT, RETURN, DEPOSIT, BACKPACK }
    public enum Location { BLOCK, PLAYER }
    public final String worldKey;
    public final long bindingRevision;
    public final List<Binding> bindings;
    public final List<FluidBinding> fluidBindings;
    /** 独立于NEI产物的单节点检测身份；缺省沿用原配方，绝不改目标核账。 */
    public final Map<Integer,String> outputDetections;
    /** 新配置显式启用动作前只读选面；旧运行存档不会被自动升级。 */
    public final boolean automaticAccess;
    public final boolean backpackOutput;

    public static final class Endpoint {
        public final String worldKey;
        public final int dimension;
        public final Location location;
        public final int x;
        public final int y;
        public final int z;
        public final String playerUuid;
        public final String adapter;
        public final int adapterVersion;
        public final int slot;
        public final int side;
        /** 通用端口显式保存的布局；0仅表示历史端点没有该声明，不得自动扩授权。 */
        public final int inventorySlots;
        /** 原生双箱按坐标较小的一半定位；1 沿 X，2 沿 Z，旧配置为 0。 */
        public final int doubleChestAxis;
        private Endpoint(String worldKey, int dimension, Location location, int x, int y, int z,
                String playerUuid, String adapter, int adapterVersion, int slot, int side) {
            this(worldKey,dimension,location,x,y,z,playerUuid,adapter,adapterVersion,slot,side,0);
        }
        private Endpoint(String worldKey,int dimension,Location location,int x,int y,int z,
                String playerUuid,String adapter,int adapterVersion,int slot,int side,int inventorySlots) {
            this(worldKey,dimension,location,x,y,z,playerUuid,adapter,adapterVersion,slot,side,inventorySlots,0);
        }
        private Endpoint(String worldKey,int dimension,Location location,int x,int y,int z,
                String playerUuid,String adapter,int adapterVersion,int slot,int side,int inventorySlots,int axis) {
            this(worldKey,dimension,location,x,y,z,playerUuid,adapter,adapterVersion,slot,side,inventorySlots,axis,null);
        }
        // 本次现场观察的抽屉成员只用于实物记账。寻路、授权、序列化及写前记录仍使用原端点。
        private final String drawerSource;
        private Endpoint(String worldKey,int dimension,Location location,int x,int y,int z,
                String playerUuid,String adapter,int adapterVersion,int slot,int side,int inventorySlots,int axis,String drawerSource) {
            this.drawerSource=drawerSource;
            text(worldKey); text(adapter);
            if(axis<0||axis>2||axis!=0&&(inventorySlots!=54||side!=-1||axis==1&&x==Integer.MAX_VALUE||axis==2&&z==Integer.MAX_VALUE)){
                throw new IllegalArgumentException("原版双箱范围无效");
            }
            this.doubleChestAxis=axis;
            if (location == null || adapterVersion < 1 || slot < 0 || slot >= 4096 || side < -1 || side > 5) {
                throw new IllegalArgumentException("物理槽位或适配版本无效");
            }
            if (location == Location.PLAYER) {
                text(playerUuid);
                try {
                    if (!UUID.fromString(playerUuid).toString().equals(playerUuid)) { throw new IllegalArgumentException("玩家UUID不是规范形式"); }
                } catch (IllegalArgumentException error) { throw new IllegalArgumentException("玩家UUID无效", error); }
                if (x != 0 || y != 0 || z != 0 || side != -1) { throw new IllegalArgumentException("玩家端点不能带方块位置或面向"); }
            } else if (playerUuid != null) { throw new IllegalArgumentException("方块端点不能带玩家身份"); }
            if(inventorySlots<0||inventorySlots>4096||inventorySlots>0
                    &&(location!=Location.BLOCK||!"inventory-api".equals(adapter)||adapterVersion!=1||slot>=inventorySlots)){
                throw new IllegalArgumentException("通用端口布局声明无效");
            }
            this.worldKey = worldKey; this.dimension = dimension; this.location = location;
            this.x = x; this.y = y; this.z = z; this.playerUuid = playerUuid;
            this.adapter = adapter; this.adapterVersion = adapterVersion; this.slot = slot; this.side = side;
            this.inventorySlots=inventorySlots;
        }
        public static Endpoint block(String worldKey, int dimension, int x, int y, int z,
                String adapter, int adapterVersion, int slot, int side) {
            return new Endpoint(worldKey, dimension, Location.BLOCK, x, y, z, null, adapter, adapterVersion, slot, side);
        }
        public static Endpoint player(String worldKey, int dimension, String playerUuid,
                String adapter, int adapterVersion, int slot) {
            return new Endpoint(worldKey, dimension, Location.PLAYER, 0, 0, 0, playerUuid, adapter, adapterVersion, slot, -1);
        }
        public static Endpoint inventory(String worldKey,int dimension,int x,int y,int z,int slotCount,int slot,int side){
            if(slotCount<1){throw new IllegalArgumentException("通用端口必须明确当前完整槽数");}
            return new Endpoint(worldKey,dimension,Location.BLOCK,x,y,z,null,"inventory-api",1,slot,side,slotCount);
        }
        public static Endpoint doubleChest(String world,int dimension,int x,int y,int z,int axis,int slot){
            if(axis!=1&&axis!=2){throw new IllegalArgumentException("双箱必须明确连接方向");}
            return new Endpoint(world,dimension,Location.BLOCK,x,y,z,null,"inventory-api",1,slot,-1,54,axis);
        }
        public Endpoint inventorySlot(int count,int index,int accessSide){
            if(drawerSource!=null&&count==inventorySlots&&index==slot){
                return new Endpoint(worldKey,dimension,location,x,y,z,null,adapter,adapterVersion,slot,accessSide,count,0,drawerSource);
            }
            if(doubleChestAxis==0){return inventory(worldKey,dimension,x,y,z,count,index,accessSide);}
            if(count!=54||accessSide!=-1){throw new IllegalArgumentException("双箱布局或访问面变化");}
            return doubleChest(worldKey,dimension,x,y,z,doubleChestAxis,index);
        }
        public boolean includesBlock(int blockX,int blockY,int blockZ){
            return y==blockY&&(x==blockX&&z==blockZ||doubleChestAxis==1&&x+1==blockX&&z==blockZ
                    ||doubleChestAxis==2&&x==blockX&&z+1==blockZ);
        }
        public String physicalInventoryId() {
            if(doubleChestAxis!=0){return physicalBase(x,z)+":doubleChest:"+doubleChestAxis;}
            return physicalBase(x,z);
        }
        private String physicalBase(int blockX,int blockZ){
            return worldKey.length() + ":" + worldKey + ":" + dimension + ":" + location + ":"
                    + (location == Location.BLOCK ? blockX + ":" + y + ":" + blockZ : playerUuid);
        }
        public Endpoint observedDrawer(int memberX,int memberY,int memberZ,int localSlot){
            if(location!=Location.BLOCK||doubleChestAxis!=0||!"inventory-api".equals(adapter)){
                throw new IllegalArgumentException("抽屉成员必须来自通用库存");
            }
            String key=block(worldKey,dimension,memberX,memberY,memberZ,adapter,adapterVersion,localSlot,side).physicalSlotId();
            return new Endpoint(worldKey,dimension,location,x,y,z,playerUuid,adapter,adapterVersion,slot,side,
                    inventorySlots,0,key);
        }
        public boolean hasDrawerSource(){return drawerSource!=null;}
        public String stockSlotId(){return drawerSource==null?physicalSlotId():drawerSource;}
        public String physicalSlotId() {
            if(doubleChestAxis!=0){return physicalBase(x+(slot>=27&&doubleChestAxis==1?1:0),z+(slot>=27&&doubleChestAxis==2?1:0))+":"+slot%27;}
            return physicalInventoryId() + ":" + slot;
        }
        /** 同一物理槽的数量事实不随用途访问面复制；此比较不授予任何侧面操作权限。 */
        public boolean sameInventorySlot(Endpoint other) {
            return other!=null&&physicalSlotId().equals(other.physicalSlotId())&&adapter.equals(other.adapter)
                    &&adapterVersion==other.adapterVersion&&inventorySlots==other.inventorySlots;
        }

        public Map<String, Object> toData() {
            Map<String,Object> legacy=data("worldKey", worldKey, "dimension", dimension, "location", location.name(), "x", x, "y", y, "z", z,
                    "playerUuid", playerUuid, "adapter", adapter, "adapterVersion", adapterVersion, "slot", slot, "side", side);
            if(inventorySlots==0){return legacy;}
            Map<String,Object> current=new LinkedHashMap<String,Object>(legacy);current.put("inventorySlots",inventorySlots);
            if(doubleChestAxis!=0){current.put("doubleChestAxis",doubleChestAxis);}
            return Collections.unmodifiableMap(current);
        }
        public static Endpoint fromData(Map<String, Object> value) {
            if(value!=null&&value.containsKey("doubleChestAxis")){
                fields(value,"worldKey","dimension","location","x","y","z","playerUuid","adapter","adapterVersion","slot","side","inventorySlots","doubleChestAxis");
                if(integer(value,"doubleChestAxis")==0){throw new IllegalArgumentException("明确指定的双箱方向无效");}
            }else if(value!=null&&value.containsKey("inventorySlots")){
                fields(value,"worldKey","dimension","location","x","y","z","playerUuid","adapter","adapterVersion","slot","side","inventorySlots");
            }else{fields(value, "worldKey", "dimension", "location", "x", "y", "z", "playerUuid", "adapter", "adapterVersion", "slot", "side");}
            return new Endpoint(string(value, "worldKey"), integer(value, "dimension"), enumeration(Location.class, value, "location"),
                    integer(value, "x"), integer(value, "y"), integer(value, "z"), nullableString(value, "playerUuid"),
                    string(value, "adapter"), integer(value, "adapterVersion"), integer(value, "slot"), integer(value, "side"),value.containsKey("inventorySlots")?integer(value,"inventorySlots"):0,
                    value.containsKey("doubleChestAxis")?integer(value,"doubleChestAxis"):0);
        }
    }

    public static final class Binding {
        public final int stepNodeId;
        public final Role role;
        public final Endpoint endpoint;
        public Binding(int stepNodeId, Role role, Endpoint endpoint) {
            if (stepNodeId < 0 || stepNodeId >= 512 || role == null || endpoint == null) { throw new IllegalArgumentException("步骤角色绑定无效"); }
            this.stepNodeId = stepNodeId; this.role = role; this.endpoint = endpoint;
        }
        public Map<String, Object> toData() { return data("stepNodeId", stepNodeId, "role", role.name(), "endpoint", endpoint.toData()); }
        public static Binding fromData(Map<String, Object> value) {
            fields(value, "stepNodeId", "role", "endpoint");
            return new Binding(integer(value, "stepNodeId"), enumeration(Role.class, value, "role"), Endpoint.fromData(map(value.get("endpoint"))));
        }
    }
    /** FLUID地址与物品槽并列显式授权；同端口不同面不能制造第二份库存。 */
    public static final class FluidBinding {
        public final int stepNodeId;public final Role role;public final String fluidIdentity;public final GenericFluidPort.Address address;
        public FluidBinding(int stepNodeId,Role role,String fluidIdentity,GenericFluidPort.Address address){
            text(fluidIdentity);
            if(stepNodeId<0||stepNodeId>=512||role!=Role.SOURCE&&role!=Role.INPUT&&role!=Role.OUTPUT||address==null){throw new IllegalArgumentException("流体角色或侧面地址无效");}
            this.stepNodeId=stepNodeId;this.role=role;this.fluidIdentity=fluidIdentity;this.address=address;
        }
        public Map<String,Object> toData(){return data("stepNodeId",stepNodeId,"role",role.name(),"fluidIdentity",fluidIdentity,"address",address.toData());}
        public static FluidBinding fromData(Map<String,Object> value){fields(value,"stepNodeId","role","fluidIdentity","address");return new FluidBinding(integer(value,"stepNodeId"),enumeration(Role.class,value,"role"),string(value,"fluidIdentity"),GenericFluidPort.Address.fromData(map(value.get("address"))));}
    }

    public TaskConfiguration(String worldKey, long bindingRevision, List<Binding> bindings) {
        this(worldKey,bindingRevision,bindings,Collections.<FluidBinding>emptyList());
    }
    public TaskConfiguration(String worldKey,long bindingRevision,List<Binding> bindings,List<FluidBinding> fluidBindings) {
        this(worldKey,bindingRevision,bindings,fluidBindings,Collections.<Integer,String>emptyMap());
    }
    private TaskConfiguration(String worldKey,long bindingRevision,List<Binding> bindings,List<FluidBinding> fluidBindings,Map<Integer,String> detections) {
        this(worldKey,bindingRevision,bindings,fluidBindings,detections,false);
    }
    private TaskConfiguration(String worldKey,long bindingRevision,List<Binding> bindings,List<FluidBinding> fluidBindings,Map<Integer,String> detections,boolean automaticAccess) {
        this(worldKey,bindingRevision,bindings,fluidBindings,detections,automaticAccess,false);
    }
    private TaskConfiguration(String worldKey,long bindingRevision,List<Binding> bindings,List<FluidBinding> fluidBindings,
            Map<Integer,String> detections,boolean automaticAccess,boolean backpackOutput) {
        text(worldKey);
        if (bindingRevision < 0 || bindings == null || bindings.isEmpty() || bindings.size() > MAX_BINDINGS) {
            throw new IllegalArgumentException("配置版本或规模无效");
        }
        Map<String, Endpoint> inventories = new LinkedHashMap<String, Endpoint>();
        Set<String> unique = new HashSet<String>();
        for (Binding binding : bindings) {
            if (binding == null || !worldKey.equals(binding.endpoint.worldKey)) { throw new IllegalArgumentException("绑定不属于当前世界"); }
            Endpoint endpoint = binding.endpoint;
            if (backpackOutput && (binding.role == Role.DEPOSIT
                    || binding.role == Role.BACKPACK && (endpoint.location != Location.PLAYER || endpoint.slot >= 36))) {
                throw new IllegalArgumentException("背包任务只能将产物留在玩家主物品栏");
            }
            if(endpoint.location==Location.BLOCK&&"inventory-api".equals(endpoint.adapter)
                    &&(endpoint.adapterVersion!=1||endpoint.inventorySlots<1)){
                throw new IllegalArgumentException("通用执行端点必须明确已配置的完整布局，发现锚点不授执行权");
            }
            Endpoint previous = inventories.put(endpoint.physicalInventoryId(), endpoint);
            if (previous != null && (!previous.adapter.equals(endpoint.adapter) || previous.adapterVersion != endpoint.adapterVersion
                    ||previous.inventorySlots!=endpoint.inventorySlots)) {
                throw new IllegalArgumentException("同物理库存适配语义冲突");
            }
            String key = binding.stepNodeId + ":" + binding.role + ":" + endpoint.physicalSlotId() + ":" + endpoint.side;
            if (!unique.add(key)) { throw new IllegalArgumentException("重复角色槽位绑定"); }
        }
        if (inventories.size() > 128) { throw new IllegalArgumentException("物理库存数量超限"); }
        this.worldKey = worldKey; this.bindingRevision = bindingRevision;
        this.bindings = Collections.unmodifiableList(new ArrayList<Binding>(bindings));
        if(fluidBindings==null||fluidBindings.size()>MAX_BINDINGS||bindings.size()+fluidBindings.size()>MAX_BINDINGS){throw new IllegalArgumentException("流体绑定规模无效");}
        Set<String> fluidUnique=new HashSet<String>(),owners=new HashSet<String>();
        for(FluidBinding binding:fluidBindings){
            if(binding==null||!worldKey.equals(binding.address.worldKey)){throw new IllegalArgumentException("流体绑定不属于当前世界");}
            String key=binding.stepNodeId+":"+binding.role+":"+binding.fluidIdentity.length()+":"+binding.fluidIdentity+":"+binding.address.physicalOwnerId()+":"+binding.address.side;
            if(!fluidUnique.add(key)){throw new IllegalArgumentException("重复流体角色绑定");}owners.add(binding.address.physicalOwnerId());
        }
        if(owners.size()>128){throw new IllegalArgumentException("流体物理端口数量超限");}
        this.fluidBindings=Collections.unmodifiableList(new ArrayList<FluidBinding>(fluidBindings));
        if(detections==null||detections.size()>512){throw new IllegalArgumentException("输出检测数量无效");}
        Map<Integer,String> frozen=new java.util.TreeMap<Integer,String>();
        for(Map.Entry<Integer,String> detection:detections.entrySet()){
            Integer node=detection.getKey();text(detection.getValue());
            if(node==null||node<0||node>=512||bindingsFor(node,Role.OUTPUT).isEmpty()){
                throw new IllegalArgumentException("输出检测必须属于已配置输出节点");
            }
            frozen.put(node,detection.getValue());
        }
        outputDetections=Collections.unmodifiableMap(frozen);
        this.automaticAccess=automaticAccess;
        this.backpackOutput=backpackOutput;
    }

    /** 只替换检测元数据，不增加节点、物理槽或侧面权限。 */
    public TaskConfiguration withOutputDetections(Map<Integer,String> detections){
        return new TaskConfiguration(worldKey,bindingRevision,bindings,fluidBindings,detections,automaticAccess,backpackOutput);
    }
    public TaskConfiguration withAutomaticAccess(){return new TaskConfiguration(worldKey,bindingRevision,bindings,fluidBindings,outputDetections,true,backpackOutput);}
    public TaskConfiguration withBackpackOutput(){return new TaskConfiguration(worldKey,bindingRevision,bindings,fluidBindings,outputDetections,automaticAccess,true);}
    public String outputIdentity(int node,String defaultIdentity){
        if(node<0||node>=512){throw new IllegalArgumentException("检测节点无效");}text(defaultIdentity);
        return outputDetections.containsKey(node)?outputDetections.get(node):defaultIdentity;
    }

    public List<Endpoint> endpoints() {
        Map<String, Endpoint> unique = new LinkedHashMap<String, Endpoint>();
        for (Binding binding : bindings) {
            if (!unique.containsKey(binding.endpoint.physicalSlotId())) { unique.put(binding.endpoint.physicalSlotId(), binding.endpoint); }
        }
        return Collections.unmodifiableList(new ArrayList<Endpoint>(unique.values()));
    }
    public List<Endpoint> bindingsFor(int stepNodeId, Role role) {
        if (stepNodeId < 0 || stepNodeId >= 512 || role == null) { throw new IllegalArgumentException("步骤角色无效"); }
        List<Endpoint> result = new ArrayList<Endpoint>();
        for (Binding binding : bindings) { if (binding.stepNodeId == stepNodeId && binding.role == role) { result.add(binding.endpoint); } }
        return Collections.unmodifiableList(result);
    }
    /** 仅规划数量使用物理去重视图；真正插取仍从bindingsFor取全部已授权候选面。 */
    public List<Endpoint> physicalBindingsFor(int stepNodeId,Role role){
        Map<String,Endpoint> unique=new LinkedHashMap<String,Endpoint>();
        for(Endpoint endpoint:bindingsFor(stepNodeId,role)){if(!unique.containsKey(endpoint.physicalSlotId())){unique.put(endpoint.physicalSlotId(),endpoint);}}
        return Collections.unmodifiableList(new ArrayList<Endpoint>(unique.values()));
    }
    public Map<String, Object> toData() {
        List<FluidBinding> baseFluids=new ArrayList<FluidBinding>();
        List<Object> fluidOutputs=new ArrayList<Object>();
        for(FluidBinding binding:fluidBindings){
            if(binding.role==Role.OUTPUT){fluidOutputs.add(binding.toData());}else{baseFluids.add(binding);}
        }
        if(!fluidOutputs.isEmpty()){
            // 输出授权使用专用外层，旧配置不能因新增枚举而获得抽取产物权限。
            return data("schemaVersion",6L,"baseConfiguration",
                    new TaskConfiguration(worldKey,bindingRevision,bindings,baseFluids,outputDetections,automaticAccess,backpackOutput).toData(),
                    "fluidOutputs",Collections.unmodifiableList(fluidOutputs));
        }
        if(backpackOutput){
            return data("schemaVersion",5L,"backpackOutput",true,"baseConfiguration",
                    new TaskConfiguration(worldKey,bindingRevision,bindings,fluidBindings,outputDetections,automaticAccess,false).toData());
        }
        if(automaticAccess){
            return data("schemaVersion",4L,"automaticAccess",true,"baseConfiguration",
                    new TaskConfiguration(worldKey,bindingRevision,bindings,fluidBindings,outputDetections,false).toData());
        }
        List<Object> values = new ArrayList<Object>();
        for (Binding binding : bindings) { values.add(binding.toData()); }
        if(!outputDetections.isEmpty()){
            List<Object> fluids=new ArrayList<Object>();for(FluidBinding binding:fluidBindings){fluids.add(binding.toData());}
            List<Object> detections=new ArrayList<Object>();
            for(Map.Entry<Integer,String> detection:outputDetections.entrySet()){detections.add(data("stepNodeId",detection.getKey(),"identity",detection.getValue()));}
            return data("schemaVersion",3L,"worldKey",worldKey,"bindingRevision",bindingRevision,"bindings",Collections.unmodifiableList(values),
                    "fluidBindings",Collections.unmodifiableList(fluids),"outputDetections",Collections.unmodifiableList(detections));
        }
        if(!fluidBindings.isEmpty()){
            List<Object> fluids=new ArrayList<Object>();for(FluidBinding binding:fluidBindings){fluids.add(binding.toData());}
            return data("schemaVersion",2L,"worldKey",worldKey,"bindingRevision",bindingRevision,"bindings",Collections.unmodifiableList(values),"fluidBindings",Collections.unmodifiableList(fluids));
        }
        return data("worldKey", worldKey, "bindingRevision", bindingRevision, "bindings", Collections.unmodifiableList(values));
    }
    public static TaskConfiguration fromData(Map<String, Object> value) {
        if(value!=null&&value.containsKey("schemaVersion")&&number(value,"schemaVersion")==6){
            fields(value,"schemaVersion","baseConfiguration","fluidOutputs");
            Map<String,Object> base=map(value.get("baseConfiguration"));
            if(base.containsKey("schemaVersion")&&number(base,"schemaVersion")>=6){
                throw new IllegalArgumentException("流体输出配置不能重复嵌套专用版本");
            }
            TaskConfiguration configuration=fromData(base);
            Object raw=value.get("fluidOutputs");
            if(!(raw instanceof List<?>)||((List<?>)raw).isEmpty()||((List<?>)raw).size()>MAX_BINDINGS){
                throw new IllegalArgumentException("流体输出配置缺少完整绑定");
            }
            List<FluidBinding> fluids=new ArrayList<FluidBinding>(configuration.fluidBindings);
            for(Object binding:(List<?>)raw){
                FluidBinding output=FluidBinding.fromData(map(binding));
                if(output.role!=Role.OUTPUT){throw new IllegalArgumentException("专用流体输出清单不能扩展其他角色");}
                fluids.add(output);
            }
            return new TaskConfiguration(configuration.worldKey,configuration.bindingRevision,configuration.bindings,fluids,
                    configuration.outputDetections,configuration.automaticAccess,configuration.backpackOutput);
        }
        if(value!=null&&value.containsKey("schemaVersion")&&number(value,"schemaVersion")==5){
            fields(value,"schemaVersion","backpackOutput","baseConfiguration");
            Map<String,Object> base=map(value.get("baseConfiguration"));
            if(!Boolean.TRUE.equals(value.get("backpackOutput"))||base.containsKey("schemaVersion")&&number(base,"schemaVersion")>=5){
                throw new IllegalArgumentException("背包任务标记或基础配置无效");
            }
            return fromData(base).withBackpackOutput();
        }
        if(value!=null&&value.containsKey("schemaVersion")&&number(value,"schemaVersion")==4){
            fields(value,"schemaVersion","automaticAccess","baseConfiguration");
            Map<String,Object> base=map(value.get("baseConfiguration"));
            if(!Boolean.TRUE.equals(value.get("automaticAccess"))||base.containsKey("schemaVersion")&&number(base,"schemaVersion")>=4){
                throw new IllegalArgumentException("自动选面配置标记无效或重复嵌套");
            }
            return fromData(base).withAutomaticAccess();
        }
        boolean fluid=value.containsKey("schemaVersion");
        boolean detected=fluid&&number(value,"schemaVersion")==3;
        if(detected){fields(value,"schemaVersion","worldKey","bindingRevision","bindings","fluidBindings","outputDetections");}
        else if(fluid){fields(value,"schemaVersion","worldKey","bindingRevision","bindings","fluidBindings");if(number(value,"schemaVersion")!=2){throw new IllegalArgumentException("未知流体配置版本");}}
        else{fields(value, "worldKey", "bindingRevision", "bindings");}
        Object raw = value.get("bindings");
        if (!(raw instanceof List<?>) || ((List<?>) raw).size() > MAX_BINDINGS) { throw new IllegalArgumentException("绑定清单无效"); }
        List<Binding> bindings = new ArrayList<Binding>();
        for (Object binding : (List<?>) raw) { bindings.add(Binding.fromData(map(binding))); }
        List<FluidBinding> fluids=new ArrayList<FluidBinding>();
        if(fluid){
            Object list=value.get("fluidBindings");
            if(!(list instanceof List<?>)||!detected&&((List<?>)list).isEmpty()||((List<?>)list).size()>MAX_BINDINGS){throw new IllegalArgumentException("显式流体配置缺少完整绑定");}
            for(Object binding:(List<?>)list){
                FluidBinding legacy=FluidBinding.fromData(map(binding));
                if(legacy.role==Role.OUTPUT){throw new IllegalArgumentException("旧配置版本不能解释流体输出授权");}
                fluids.add(legacy);
            }
        }
        Map<Integer,String> detections=new LinkedHashMap<Integer,String>();
        if(detected){
            Object list=value.get("outputDetections");
            if(!(list instanceof List<?>)||((List<?>)list).isEmpty()||((List<?>)list).size()>512){throw new IllegalArgumentException("输出检测配置清单无效");}
            for(Object item:(List<?>)list){Map<String,Object> detection=map(item);fields(detection,"stepNodeId","identity");
                if(detections.put(integer(detection,"stepNodeId"),string(detection,"identity"))!=null){throw new IllegalArgumentException("输出检测节点重复");}}
        }
        return new TaskConfiguration(string(value, "worldKey"), number(value, "bindingRevision"), bindings,fluids,detections);
    }

    // 统一严格纯数据读写，拒绝浮点截断、缺字段及未知字段；返回值不暴露可变集合。
    static Map<String, Object> data(Object... pairs) {
        Map<String, Object> values = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) { values.put((String) pairs[i], pairs[i + 1]); }
        return Collections.unmodifiableMap(values);
    }
    static void fields(Map<String, Object> value, String... names) {
        if (value == null || value.size() != names.length || !value.keySet().equals(new HashSet<String>(Arrays.asList(names)))) {
            throw new IllegalArgumentException("数据字段缺失或未知");
        }
    }
    static Map<String, Object> map(Object value) {
        if (!(value instanceof Map<?, ?>)) { throw new IllegalArgumentException("需要纯数据对象"); }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
            if (!(entry.getKey() instanceof String)) { throw new IllegalArgumentException("对象键必须为字符串"); }
            result.put((String) entry.getKey(), entry.getValue());
        }
        return result;
    }
    static String string(Map<String, Object> value, String key) {
        Object raw = value.get(key);
        if (!(raw instanceof String)) { throw new IllegalArgumentException("需要字符串: " + key); }
        text((String) raw); return (String) raw;
    }
    static String nullableString(Map<String, Object> value, String key) { return value.get(key) == null ? null : string(value, key); }
    static long number(Map<String, Object> value, String key) {
        Object raw = value.get(key);
        if (!(raw instanceof Byte || raw instanceof Short || raw instanceof Integer || raw instanceof Long)) {
            throw new IllegalArgumentException("需要精确整数: " + key);
        }
        return ((Number) raw).longValue();
    }
    static int integer(Map<String, Object> value, String key) {
        long number = number(value, key);
        if (number < Integer.MIN_VALUE || number > Integer.MAX_VALUE) { throw new IllegalArgumentException("整数超限: " + key); }
        return (int) number;
    }
    static <E extends Enum<E>> E enumeration(Class<E> type, Map<String, Object> value, String key) {
        try { return Enum.valueOf(type, string(value, key)); }
        catch (IllegalArgumentException error) { throw new IllegalArgumentException("枚举值无效: " + key, error); }
    }
    static void text(String value) {
        text(value, 65536);
    }
    static void text(String value, int maximumLength) {
        if (value == null || value.isEmpty() || value.length() > maximumLength) { throw new IllegalArgumentException("标识长度无效"); }
        for (int i = 0; i < value.length(); i++) {
            char unit = value.charAt(i);
            if (Character.isHighSurrogate(unit)) {
                if (++i >= value.length() || !Character.isLowSurrogate(value.charAt(i))) { throw new IllegalArgumentException("Unicode标识无效"); }
            } else if (Character.isLowSurrogate(unit)) { throw new IllegalArgumentException("Unicode标识无效"); }
        }
    }
}
