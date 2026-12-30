package org.betterautosteve.client;

import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.inventory.GtSteamFurnaceInventory;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 配置专用只读消息；结果仅用于展示和选择槽位，不含任务执行授权。 */
public final class ConfigurationRead {
    public enum Kind { CHEST, WORKBENCH, FURNACE, GT_STEAM_FURNACE, INVENTORY, FLUID, CAPABILITIES, FLUID_SOURCE_DISCOVERY, CIRCUIT }
    private ConfigurationRead(){ }
    interface Access {
        default Map<String,Object> circuit(Endpoint endpoint)throws Exception {throw new IllegalStateException("虚拟电路配置读取接口未接通");}
        List<NearbyInventoryAdapter.Observation> chest(Endpoint endpoint) throws Exception;
        void workbench(Endpoint endpoint) throws Exception;
        FurnaceReader.Observation furnace(Endpoint endpoint) throws Exception;
        default Map<String,Object> gtFurnace(Endpoint endpoint)throws Exception {throw new IllegalStateException("GT配置读取接口未接通");}
        default InventoryLayout inventory(Endpoint endpoint)throws Exception {throw new IllegalStateException("通用库存配置读取接口未接通");}
        default InventoryLayout inventoryAutomatic(Endpoint endpoint)throws Exception {throw new IllegalStateException("自动访问面配置读取接口未接通");}
        default Result inventoryStructure(Request request,Endpoint endpoint)throws Exception {return null;}
        default GenericFluidPort.Observation fluid(GenericFluidPort.Address address)throws Exception {throw new IllegalStateException("流体侧面配置读取接口未接通");}
        default GenericFluidPort.Observation fluid(GenericFluidPort.Address address,String identity,boolean fill)throws Exception {return fluid(address);}
        default GenericFluidPort.Observation fluidAutomatic(GenericFluidPort.Address address,String identity,boolean fill)throws Exception {
            throw new IllegalStateException("自动流体访问面读取接口未接通");
        }
        default boolean fluidStore(GenericFluidPort.Address address)throws Exception {
            throw new IllegalStateException("流体仓储接口核验尚未接通");
        }
        default Map<String,GenericFluidPort.Observation> fluidSources(GenericFluidPort.Address address,java.util.Set<String> required)throws Exception {
            throw new IllegalStateException("流体来源自动识别尚未接通");
        }
    }
    static Result capture(Request request, Access access) throws Exception {
        if(request==null||access==null){throw new IllegalArgumentException("缺少当前配置读取上下文");}
        if(request.kind==Kind.CIRCUIT){return Result.circuit(request,access.circuit(Endpoint.block(request.worldKey,request.dimension,request.x,request.y,request.z,"gt-virtual-circuit",1,0,-1)));}
        if(request.kind==Kind.FLUID_SOURCE_DISCOVERY){
            GenericFluidPort.Address at=new GenericFluidPort.Address(request.worldKey,request.dimension,request.x,request.y,request.z,0);
            return request.requiredFluids.isEmpty()?Result.fluidStore(request,access.fluidStore(at))
                    :Result.fluidSources(request,access.fluidSources(at,request.requiredFluids));
        }
        if(request.kind==Kind.CAPABILITIES){
            return capabilities(request,access);
        }
        if(request.kind==Kind.FLUID){
            GenericFluidPort.Address address=new GenericFluidPort.Address(request.worldKey,request.dimension,request.x,request.y,request.z,
                    request.automaticFluid?0:request.side);
            if(request.automaticFluid){return new Result(request,access.fluidAutomatic(address,request.checkedFluidIdentity,request.fillDirection));}
            return request.checkedFluidIdentity==null?new Result(request,access.fluid(address)):new Result(request,access.fluid(address,request.checkedFluidIdentity,request.fillDirection));
        }
        String adapter=request.kind==Kind.INVENTORY?"inventory-api":request.kind==Kind.GT_STEAM_FURNACE?GtSteamFurnaceInventory.ADAPTER:request.kind==Kind.FURNACE?FurnaceReader.ADAPTER
                :request.kind==Kind.WORKBENCH?"minecraft-workbench":NearbyInventoryAdapter.CHEST;
        Endpoint endpoint=Endpoint.block(request.worldKey,request.dimension,request.x,request.y,request.z,adapter,1,0,request.side);
        switch(request.kind){
            case CHEST:return new Result(request,"",access.chest(endpoint),false);
            case INVENTORY:
                if(request.automaticInventory){Result structure=access.inventoryStructure(request,endpoint);if(structure!=null){return structure;}}
                if(request.serialInventoryLayout){throw new IllegalStateException("未取得真实槽位结构");}
                return new Result(request,request.automaticInventory?access.inventoryAutomatic(endpoint):access.inventory(endpoint));
            case WORKBENCH:
                access.workbench(endpoint);return new Result(request,"",Collections.<NearbyInventoryAdapter.Observation>emptyList(),true);
            case FURNACE:return new Result(request,"",Collections.<NearbyInventoryAdapter.Observation>emptyList(),false,access.furnace(endpoint));
            case GT_STEAM_FURNACE:return new Result(request,"",Collections.<NearbyInventoryAdapter.Observation>emptyList(),false,null,access.gtFurnace(endpoint));
            default:throw new IllegalArgumentException("未知配置读取类型");
        }
    }
    public static final class Request {
        public final String id=UUID.randomUUID().toString();
        public final String token,worldKey,episode,playerUuid,snapshotId;
        public final int dimension,x,y,z,side;
        public final long revision;
        public final boolean workbench;
        public final Kind kind;
        public final String checkedFluidIdentity;
        public final boolean fillDirection;
        public final boolean automaticInventory;
        public final boolean automaticFluid;
        final boolean serialInventoryLayout;
        final boolean nativeSlotWindow;
        final boolean catalystConfiguration;
        final Endpoint expectedDoubleChest;
        public final java.util.Set<String> requiredFluids;
        final long createdNanos=System.nanoTime();
        private volatile boolean accepted,completed;
        private volatile long completedNanos;
        public Request(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,boolean workbench){
            this(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,workbench?Kind.WORKBENCH:Kind.CHEST);
        }
        public Request(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,Kind kind){
            this(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,kind,-1);
        }
        public Request(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,Kind kind,int side){
            this(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,kind,side,null,false);
        }
        public Request(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,Kind kind,int side,String checkedFluidIdentity,boolean fillDirection){
            this(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,kind,side,checkedFluidIdentity,fillDirection,false);
        }
        public Request(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,Kind kind,int side,String checkedFluidIdentity,boolean fillDirection,boolean automaticInventory){
            this(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,kind,side,checkedFluidIdentity,fillDirection,automaticInventory,false);
        }
        public Request(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,Kind kind,int side,String checkedFluidIdentity,boolean fillDirection,
                boolean automaticInventory,boolean automaticFluid){
            this(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,kind,side,checkedFluidIdentity,fillDirection,automaticInventory,automaticFluid,Collections.<String>emptySet(),false);
        }
        public Request(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,java.util.Set<String> requiredFluids){
            this(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,Kind.FLUID_SOURCE_DISCOVERY,-1,null,false,false,false,requiredFluids,false);
        }
        static Request nativeSlotWindow(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,Kind kind,int side,boolean automatic) {
            return nativeSlotWindow(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,kind,side,automatic,null);
        }
        static Request nativeSlotWindow(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,Kind kind,int side,boolean automatic,Endpoint expectedChest) {
            return new Request(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,kind,side,
                    null,false,automatic,false,Collections.emptySet(),false,true,expectedChest);
        }
        static Request nativeFluidWindow(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,int side,String identity,boolean input) {
            return new Request(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,Kind.FLUID,side,
                    identity,input,false,true,Collections.emptySet(),false,true,null);
        }
        static Request collectionFluid(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,int side,java.util.Set<String> fluids,boolean nativeWindow) {
            if(fluids==null||fluids.isEmpty()||fluids.size()>32){throw new IllegalArgumentException("共用收货须提供 1 至 32 种流体");}
            return new Request(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,Kind.FLUID,side,
                    fluids.iterator().next(),false,false,true,fluids,false,nativeWindow,null);
        }
        GenericFluidPort.Observation readAutomaticFluid(GenericFluidPort port,GenericFluidPort.Address anchor)throws ReflectiveOperationException {
            if(!automaticFluid){throw new IllegalStateException("缺少自动流体配置请求");}
            if(!requiredFluids.isEmpty()){return port.captureCollectionAutomatic(anchor,requiredFluids,nativeSlotWindow);}
            return nativeSlotWindow?port.captureConfiguredSlotAutomatic(anchor,checkedFluidIdentity,fillDirection)
                    :port.captureAutomatic(anchor,checkedFluidIdentity,fillDirection);
        }
        /** 动态仓储只核验所选位置的接口，不用当前树的材料集合过滤。 */
        static Request fluidStore(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision){
            return new Request(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,Kind.FLUID_SOURCE_DISCOVERY,-1,
                    null,false,false,false,Collections.emptySet(),false,false,null,false,true);
        }
        static Request nativeCatalystConfiguration(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,int side) {
            return new Request(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,Kind.INVENTORY,side==-1?1:side,
                    null,false,false,false,Collections.emptySet(),false,true,null,true,false);
        }
        static Request serialInventoryLayout(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,int side){
            return new Request(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,Kind.INVENTORY,side,
                    null,false,true,false,Collections.emptySet(),true);
        }
        private Request(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,Kind kind,int side,String checkedFluidIdentity,boolean fillDirection,
                boolean automaticInventory,boolean automaticFluid,java.util.Set<String> requiredFluids,boolean serialInventoryLayout){
            this(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,kind,side,checkedFluidIdentity,fillDirection,
                    automaticInventory,automaticFluid,requiredFluids,serialInventoryLayout,false,null);
        }
        private Request(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,Kind kind,int side,String checkedFluidIdentity,boolean fillDirection,
                boolean automaticInventory,boolean automaticFluid,java.util.Set<String> requiredFluids,boolean serialInventoryLayout,boolean nativeSlotWindow,Endpoint expectedChest){
            this(token,worldKey,episode,playerUuid,snapshotId,dimension,x,y,z,revision,kind,side,checkedFluidIdentity,fillDirection,
                    automaticInventory,automaticFluid,requiredFluids,serialInventoryLayout,nativeSlotWindow,expectedChest,false,false);
        }
        private Request(String token,String worldKey,String episode,String playerUuid,String snapshotId,
                int dimension,int x,int y,int z,long revision,Kind kind,int side,String checkedFluidIdentity,boolean fillDirection,
                boolean automaticInventory,boolean automaticFluid,java.util.Set<String> requiredFluids,boolean serialInventoryLayout,
                boolean nativeSlotWindow,Endpoint expectedChest,boolean catalystConfiguration,boolean store){
            if(expectedChest!=null&&(kind!=Kind.CHEST||expectedChest.doubleChestAxis==0||expectedChest.slot!=0
                    ||!worldKey.equals(expectedChest.worldKey)||dimension!=expectedChest.dimension||!expectedChest.includesBlock(x,y,z))){
                throw new IllegalArgumentException("开窗位置与双箱两半不符");
            }
            this.expectedDoubleChest=expectedChest;
            this.nativeSlotWindow=nativeSlotWindow;
            this.catalystConfiguration=catalystConfiguration;
            text(token);text(worldKey);text(episode);text(playerUuid);text(snapshotId);
            if(!UUID.fromString(playerUuid).toString().equals(playerUuid)||revision<0||y<0||y>255||kind==null||side< -1||side>5
                    ||kind==Kind.FLUID&&side<0&&!automaticFluid||kind!=Kind.INVENTORY&&kind!=Kind.FLUID&&kind!=Kind.CAPABILITIES&&side!=-1
                    ||checkedFluidIdentity!=null&&(kind!=Kind.FLUID||checkedFluidIdentity.isEmpty()||checkedFluidIdentity.length()>1048576)
                    ||kind!=Kind.FLUID&&(checkedFluidIdentity!=null||fillDirection)||automaticInventory&&kind!=Kind.INVENTORY
                    ||automaticFluid&&(kind!=Kind.FLUID||checkedFluidIdentity==null)){throw new IllegalArgumentException("配置读取身份、修订、高度或访问面无效");}
            this.token=token;this.worldKey=worldKey;this.episode=episode;this.playerUuid=playerUuid;this.snapshotId=snapshotId;
            this.dimension=dimension;this.x=x;this.y=y;this.z=z;this.revision=revision;this.kind=kind;this.side=side;this.workbench=kind==Kind.WORKBENCH;
            this.checkedFluidIdentity=checkedFluidIdentity;this.fillDirection=fillDirection;
            this.automaticInventory=automaticInventory;
            this.automaticFluid=automaticFluid;
            this.serialInventoryLayout=serialInventoryLayout;
            if(requiredFluids==null||kind==Kind.FLUID_SOURCE_DISCOVERY&&(requiredFluids.isEmpty()!=store||requiredFluids.size()>512||side!=-1)
                    ||kind!=Kind.FLUID_SOURCE_DISCOVERY&&!requiredFluids.isEmpty()
                    &&(!automaticFluid||fillDirection||requiredFluids.size()>32||!requiredFluids.contains(checkedFluidIdentity))){
                throw new IllegalArgumentException("来源识别必须显式声明当前树需要的有界流体身份集合");
            }
            java.util.Set<String> required=new java.util.LinkedHashSet<String>();
            for(String identity:requiredFluids){fluidIdentity(identity);required.add(identity);}
            this.requiredFluids=Collections.unmodifiableSet(required);
        }
        boolean matches(Map<String,Object> state){
            Object dim=state.get("dimension");
            return worldKey.equals(state.get("worldKey"))&&episode.equals(state.get("episode"))&&playerUuid.equals(state.get("playerUuid"))
                    &&dim instanceof Number&&dimension==((Number)dim).intValue();
        }
        synchronized void markAccepted(){accepted=true;}
        synchronized void markCompleted(){if(!completed){completedNanos=System.nanoTime();completed=true;}}
        boolean expired(long now){return completed?now-completedNanos>5000000000L:!accepted&&now-createdNanos>5000000000L;}
    }
    static Reader beginRead(Request request,Access access){return new Reader(request,access);}
    static final class Reader {
        final Request request;final Access access;final Thread owner=Thread.currentThread();
        final Map<String,String> reasons=new LinkedHashMap<>();final List<String> success=new ArrayList<>();
        int phase;boolean done;
        Reader(Request request,Access access){if(request==null||access==null){throw new IllegalArgumentException("缺少当前配置读取上下文");}this.request=request;this.access=access;}
        Result poll()throws Exception {
            if(Thread.currentThread()!=owner||done){throw new IllegalStateException("配置读取线程或完成状态无效");}
            if(request.kind!=Kind.CAPABILITIES){done=true;return capture(request,access);}
            // 一片只调用一种正规能力；慢物品接口不能跳过后续流体或工作台识别。
            switch(phase++){
                case 0:
                    Endpoint item=Endpoint.block(request.worldKey,request.dimension,request.x,request.y,request.z,"inventory-api",1,0,request.side);
                    try{if(access.inventory(item)!=null){success.add("inventory");}else{reasons.put("inventory","接口未返回有效布局");}}
                    catch(Exception failure){reasons.put("inventory",message(failure));}
                    return null;
                case 1:
                    if(request.side<0){reasons.put("fluid","请点选对象的具体侧面后重新检查");}
                    else try{GenericFluidPort.Observation fluid=access.fluid(new GenericFluidPort.Address(request.worldKey,request.dimension,request.x,request.y,request.z,request.side));
                        if(fluid!=null){success.add("fluid");}else{reasons.put("fluid","接口未返回有效侧面观察");}}
                    catch(Exception failure){reasons.put("fluid",message(failure));}
                    return null;
                case 2:
                    try{Endpoint workbench=Endpoint.block(request.worldKey,request.dimension,request.x,request.y,request.z,"minecraft-workbench",1,0,-1);access.workbench(workbench);success.add("workbench");}
                    catch(Exception failure){reasons.put("workbench",message(failure));}
                    done=true;return Result.capabilities(request,success,reasons);
                default:throw new IllegalStateException("配置能力读取阶段无效");
            }
        }
    }
    private static Result capabilities(Request request,Access access)throws Exception {
        Reader reader=beginRead(request,access);Result result;
        do{result=reader.poll();}while(result==null);
        return result;
    }
    private static String message(Throwable failure){String value=failure.getMessage();return value==null||value.isEmpty()?failure.getClass().getSimpleName():value;}

    public static final class Result {
        public final Request request;
        public final String error;
        public final List<NearbyInventoryAdapter.Observation> slots;
        public final boolean workbenchValidated;
        public final FurnaceReader.Observation furnace;
        public final Map<String,Object> gtInventory;
        public final Map<String,Object> circuitObservation;
        public final List<TaskRuntime.Slot> inventorySlots;
        public final List<Integer> inventoryAccessible;
        public final Map<Integer,List<Integer>> inventorySides;
        public final GenericFluidPort.Observation fluid;
        public final Map<String,GenericFluidPort.Observation> fluidSources;
        public final boolean inventoryAbsent;
        public final GenericFluidPort.Address fluidStore;
        public final List<String> capabilities;
        public final Map<String,String> capabilityReasons;
        /** 仅槽位结构，无物品数量；不把未知库存伪装成空槽。 */
        public final List<Endpoint> configurationEndpoints;
        final SerialLayoutSlotPicker.Shape remoteSlotShape;
        final boolean nativeInventoryReach;
        private Result(Request request,boolean store,Map<String,GenericFluidPort.Observation> sources){
            if(request==null||request.kind!=Kind.FLUID_SOURCE_DISCOVERY||sources==null||sources.size()>512){throw new IllegalArgumentException("来源识别结果不属于显式识别请求");}
            if(store&&!request.requiredFluids.isEmpty()){throw new IllegalArgumentException("单一流体核对不能授予整罐仓储");}
            Map<String,GenericFluidPort.Observation> frozen=new LinkedHashMap<String,GenericFluidPort.Observation>();
            for(Map.Entry<String,GenericFluidPort.Observation> entry:sources.entrySet()){
                String identity=entry.getKey();GenericFluidPort.Observation observed=entry.getValue();
                if(!request.requiredFluids.contains(identity)||observed==null||!identity.equals(observed.checkedFluidIdentity)
                        ||!Boolean.FALSE.equals(observed.fillDirection)||!Boolean.TRUE.equals(observed.directionAllowed)
                        ||!request.worldKey.equals(observed.address.worldKey)||request.dimension!=observed.address.dimension
                        ||request.x!=observed.address.x||request.y!=observed.address.y||request.z!=observed.address.z){
                    throw new IllegalArgumentException("来源识别须是同位置、同完整身份的可提取观察");
                }
                boolean present=false;for(GenericFluidPort.Tank tank:observed.tanks){if(identity.equals(tank.identity)&&tank.amountMb>0){present=true;break;}}
                if(!present){throw new IllegalArgumentException("来源不能保存未实际读到的所需流体");}
                frozen.put(identity,observed);
            }
            fluidStore=store?new GenericFluidPort.Address(request.worldKey,request.dimension,request.x,request.y,request.z,0):null;
            this.request=request;error="";fluidSources=Collections.unmodifiableMap(frozen);inventoryAbsent=false;fluid=null;
            slots=Collections.emptyList();workbenchValidated=false;furnace=null;gtInventory=null;
            inventorySlots=Collections.emptyList();inventoryAccessible=Collections.emptyList();inventorySides=Collections.emptyMap();
            capabilities=Collections.emptyList();capabilityReasons=Collections.emptyMap();circuitObservation=null;configurationEndpoints=Collections.emptyList();remoteSlotShape=null;nativeInventoryReach=false;
        }
        public static Result fluidSources(Request request,Map<String,GenericFluidPort.Observation> sources){return new Result(request,false,sources);}
        static Result fluidStore(Request request,boolean present){return new Result(request,present,Collections.emptyMap());}
        /** 只有服务端明确确认无物品接口才能发布；失败和空布局都不能替代此事实。 */
        public static Result inventoryAbsent(Request request){return new Result(request);}
        private Result(Request request){
            if(request==null||request.kind!=Kind.INVENTORY||!request.automaticInventory){throw new IllegalArgumentException("无物品接口事实仅属于自动库存结构读取");}
            this.request=request;error="";inventoryAbsent=true;fluidSources=Collections.emptyMap();fluidStore=null;fluid=null;
            slots=Collections.emptyList();workbenchValidated=false;furnace=null;gtInventory=null;
            inventorySlots=Collections.emptyList();inventoryAccessible=Collections.emptyList();inventorySides=Collections.emptyMap();
            capabilities=Collections.emptyList();capabilityReasons=Collections.emptyMap();circuitObservation=null;configurationEndpoints=Collections.emptyList();remoteSlotShape=null;nativeInventoryReach=false;
        }
        static Result remoteFluid(Request request,GenericFluidPort.Observation observation){return new Result(request,observation);}
        private Result(Request request,GenericFluidPort.Observation observation){
            circuitObservation=null;configurationEndpoints=Collections.emptyList();remoteSlotShape=null;nativeInventoryReach=false;fluidSources=Collections.emptyMap();fluidStore=null;inventoryAbsent=false;
            if(request==null||request.kind!=Kind.FLUID||observation==null
                    ||!request.worldKey.equals(observation.address.worldKey)||request.dimension!=observation.address.dimension
                    ||request.x!=observation.address.x||request.y!=observation.address.y||request.z!=observation.address.z
                    ||!request.automaticFluid&&request.side!=observation.address.side
                    ||request.automaticFluid&&(!Boolean.TRUE.equals(observation.directionAllowed)||observation.tanks.isEmpty())
                    ||request.checkedFluidIdentity!=null&&( !request.checkedFluidIdentity.equals(observation.checkedFluidIdentity)||observation.fillDirection==null||observation.fillDirection.booleanValue()!=request.fillDirection||observation.directionAllowed==null)){
                throw new IllegalArgumentException("流体配置观察须属于当前完整位置与访问面");
            }
            this.request=request;error="";slots=Collections.emptyList();workbenchValidated=false;furnace=null;gtInventory=null;
            inventorySlots=Collections.emptyList();inventoryAccessible=Collections.emptyList();inventorySides=Collections.emptyMap();fluid=observation;capabilities=Collections.emptyList();capabilityReasons=Collections.emptyMap();
        }
        private Result(Request request,InventoryLayout layout){
            circuitObservation=null;configurationEndpoints=Collections.emptyList();remoteSlotShape=null;nativeInventoryReach=false;fluidSources=Collections.emptyMap();fluidStore=null;inventoryAbsent=false;
            if(request==null||request.kind!=Kind.INVENTORY||layout==null){throw new IllegalArgumentException("缺少通用配置布局");}
            for(int i=0;i<layout.slots.size();i++){
                Endpoint e=layout.slots.get(i).endpoint;
                if(e==null||e.playerUuid!=null||!request.worldKey.equals(e.worldKey)||e.dimension!=request.dimension
                        ||e.x!=request.x||e.y!=request.y||e.z!=request.z||!"inventory-api".equals(e.adapter)||e.adapterVersion!=1
                        ||e.slot!=i||!request.automaticInventory&&e.side!=request.side||e.side!=layout.slots.get(0).endpoint.side||e.inventorySlots!=layout.slots.size()){
                    throw new IllegalArgumentException("通用布局端点与当前请求或完整槽数不符");
                }
            }
            this.request=request;error="";slots=Collections.emptyList();workbenchValidated=false;furnace=null;gtInventory=null;
            inventorySlots=layout.slots;inventoryAccessible=layout.accessible;
            if(!request.automaticInventory&&!layout.sides.isEmpty()){throw new IllegalArgumentException("手动历史读取不能夹带自动候选面");}
            if(request.automaticInventory){
                java.util.Set<Integer> union=new java.util.TreeSet<Integer>();for(List<Integer> side:layout.sides.values()){union.addAll(side);}
                if(!layout.sides.containsKey(layout.slots.get(0).endpoint.side)||layout.sides.containsKey(-1)&&layout.sides.size()!=1
                        ||!union.equals(new java.util.TreeSet<Integer>(layout.accessible))){throw new IllegalArgumentException("自动读取主面或完整候选槽范围不一致");}
            }
            inventorySides=layout.sides;
            fluid=null;capabilities=Collections.emptyList();capabilityReasons=Collections.emptyMap();
        }
        public Result(Request request,String error,List<NearbyInventoryAdapter.Observation> slots,boolean workbenchValidated){
            this(request,error,slots,workbenchValidated,null);
        }
        Result(Request request,String error,List<NearbyInventoryAdapter.Observation> slots,boolean workbenchValidated,FurnaceReader.Observation furnace){
            this(request,error,slots,workbenchValidated,furnace,null);
        }
        Result(Request request,String error,List<NearbyInventoryAdapter.Observation> slots,boolean workbenchValidated,FurnaceReader.Observation furnace,Map<String,Object> gtInventory){
            circuitObservation=null;configurationEndpoints=Collections.emptyList();remoteSlotShape=null;nativeInventoryReach=false;fluidSources=Collections.emptyMap();fluidStore=null;inventoryAbsent=false;
            if(request==null||error==null||slots==null||slots.size()>27){throw new IllegalArgumentException("配置读取结果无效");}
            if(!error.isEmpty()&&(!slots.isEmpty()||workbenchValidated||furnace!=null||gtInventory!=null)){throw new IllegalArgumentException("失败不能携带可选槽位");}
            Map<String,Object> frozen=gtInventory==null?null:freezeMap(gtInventory,0);
            if(error.isEmpty()){
                if(request.kind==Kind.GT_STEAM_FURNACE){
                    Endpoint expected=Endpoint.block(request.worldKey,request.dimension,request.x,request.y,request.z,GtSteamFurnaceInventory.ADAPTER,1,0,-1);
                    if(frozen==null||furnace!=null||workbenchValidated||!slots.isEmpty()
                            ||frozen.size()!=4||!"gt-steam-furnace-inventory-observation".equals(frozen.get("kind"))
                            ||!Boolean.FALSE.equals(frozen.get("executable"))||!expected.toData().equals(frozen.get("station"))
                            ||!(frozen.get("slots") instanceof List<?>)||((List<?>)frozen.get("slots")).size()!=8){
                        throw new IllegalArgumentException("GT配置结果须是同位置完整八槽纯库存观察");
                    }
                    for(int i=0;i<8;i++){
                        Object item=((List<?>)frozen.get("slots")).get(i);
                        if(!(item instanceof Map<?,?>)||!Integer.valueOf(i).equals(((Map<?,?>)item).get("slot"))){throw new IllegalArgumentException("GT完整物理槽号不符");}
                    }
                }else if(request.kind==Kind.INVENTORY||request.kind==Kind.FLUID||request.kind==Kind.CAPABILITIES||request.kind==Kind.FLUID_SOURCE_DISCOVERY||request.kind==Kind.CIRCUIT){throw new IllegalArgumentException("通用配置必须携带完整动态布局或侧面观察");}
                else if(frozen!=null){throw new IllegalArgumentException("GT库存不能冒充其它配置类型");}
                else if(request.kind==Kind.FURNACE){
                    Endpoint expected=Endpoint.block(request.worldKey,request.dimension,request.x,request.y,request.z,FurnaceReader.ADAPTER,1,0,-1);
                    if(furnace==null||workbenchValidated||!slots.isEmpty()||!expected.toData().equals(furnace.toData().get("station"))){
                        throw new IllegalArgumentException("炉配置结果须是同位置完整只读观察，不能冒充箱或台");
                    }
                }else if(furnace!=null||(request.kind==Kind.WORKBENCH)!=workbenchValidated||workbenchValidated&&!slots.isEmpty()){
                    throw new IllegalArgumentException("配置结果与请求物理类型不符");
                }
            }
            for(NearbyInventoryAdapter.Observation slot:slots){if(slot==null){throw new IllegalArgumentException("配置观察不能含空项");}}
            this.request=request;this.error=error;this.slots=Collections.unmodifiableList(new ArrayList<NearbyInventoryAdapter.Observation>(slots));
            this.workbenchValidated=workbenchValidated;this.furnace=furnace;this.gtInventory=frozen;
            inventorySlots=Collections.emptyList();inventoryAccessible=Collections.emptyList();inventorySides=Collections.emptyMap();
            fluid=null;capabilities=Collections.emptyList();capabilityReasons=Collections.emptyMap();
        }
        private Result(Request request,List<String> capabilities,Map<String,String> reasons){
            circuitObservation=null;configurationEndpoints=Collections.emptyList();remoteSlotShape=null;nativeInventoryReach=false;fluidSources=Collections.emptyMap();fluidStore=null;inventoryAbsent=false;
            if(request==null||request.kind!=Kind.CAPABILITIES||capabilities==null||reasons==null){throw new IllegalArgumentException("能力结果必须属于当前能力请求");}
            java.util.Set<String> unique=new java.util.HashSet<String>();
            for(String value:capabilities){if(!("inventory".equals(value)||"fluid".equals(value)||"workbench".equals(value))||!unique.add(value)||reasons.containsKey(value)){throw new IllegalArgumentException("能力结果重复、未知或同时失败");}}
            for(Map.Entry<String,String> entry:reasons.entrySet()){if(!("inventory".equals(entry.getKey())||"fluid".equals(entry.getKey())||"workbench".equals(entry.getKey()))||entry.getValue()==null||entry.getValue().isEmpty()){throw new IllegalArgumentException("能力失败原因缺失或未知");}}
            this.request=request;error="";slots=Collections.emptyList();workbenchValidated=false;furnace=null;gtInventory=null;
            inventorySlots=Collections.emptyList();inventoryAccessible=Collections.emptyList();inventorySides=Collections.emptyMap();fluid=null;
            this.capabilities=Collections.unmodifiableList(new ArrayList<String>(capabilities));
            this.capabilityReasons=Collections.unmodifiableMap(new LinkedHashMap<String,String>(reasons));
        }
        static Result capabilities(Request request,List<String> capabilities,Map<String,String> reasons){return new Result(request,capabilities,reasons);}
        static Result failed(Request request,String error){return new Result(request,error,Collections.<NearbyInventoryAdapter.Observation>emptyList(),false);}
        static Result structure(Request request,List<Endpoint> endpoints,List<Integer> accessible,Map<Integer,List<Integer>> sides){
            return new Result(request,endpoints,accessible,sides,null,false);
        }
        static Result structure(Request request,List<Endpoint> endpoints,List<Integer> accessible,Map<Integer,List<Integer>> sides,
                SerialLayoutSlotPicker.Shape remoteSlotShape,boolean nativeInventoryReach){
            return new Result(request,endpoints,accessible,sides,remoteSlotShape,nativeInventoryReach);
        }
        private Result(Request request,List<Endpoint> endpoints,List<Integer> accessible,Map<Integer,List<Integer>> sides,
                SerialLayoutSlotPicker.Shape remoteSlotShape,boolean nativeInventoryReach){
            if(request==null||request.kind!=Kind.INVENTORY||!request.automaticInventory||endpoints==null||endpoints.isEmpty()||endpoints.size()>4096
                    ||accessible==null||sides==null||sides.isEmpty()||sides.size()>7){throw new IllegalArgumentException("缺少完整只读配置结构");}
            for(int i=0;i<endpoints.size();i++){
                Endpoint e=endpoints.get(i);
                if(e==null||e.playerUuid!=null||!request.worldKey.equals(e.worldKey)||e.dimension!=request.dimension||!e.includesBlock(request.x,request.y,request.z)
                        ||!e.physicalInventoryId().equals(endpoints.get(0).physicalInventoryId())
                        ||!"inventory-api".equals(e.adapter)||e.adapterVersion!=1||e.slot!=i||e.inventorySlots!=endpoints.size()||e.side!=endpoints.get(0).side){
                    throw new IllegalArgumentException("配置结构端点与请求不符");}
            }
            Map<Integer,List<Integer>> frozen=new LinkedHashMap<Integer,List<Integer>>();java.util.Set<Integer> union=new java.util.TreeSet<Integer>();
            for(Map.Entry<Integer,List<Integer>> entry:sides.entrySet()){
                if(entry.getKey()==null||entry.getKey()< -1||entry.getKey()>5||entry.getValue()==null){throw new IllegalArgumentException("配置结构访问面无效");}
                java.util.Set<Integer> unique=new java.util.HashSet<Integer>();
                for(Integer slot:entry.getValue()){if(slot==null||slot<0||slot>=endpoints.size()||!unique.add(slot)){throw new IllegalArgumentException("配置结构槽表无效");}}
                union.addAll(unique);frozen.put(entry.getKey(),Collections.unmodifiableList(new ArrayList<Integer>(entry.getValue())));
            }
            if(!sides.containsKey(endpoints.get(0).side)||sides.containsKey(-1)&&sides.size()!=1||accessible.size()!=new java.util.HashSet<Integer>(accessible).size()
                    ||!union.equals(new java.util.TreeSet<Integer>(accessible))){throw new IllegalArgumentException("配置结构范围不一致");}
            this.request=request;error="";fluidSources=Collections.emptyMap();fluidStore=null;inventoryAbsent=false;circuitObservation=null;configurationEndpoints=Collections.unmodifiableList(new ArrayList<Endpoint>(endpoints));
            if(remoteSlotShape!=null&&(!request.serialInventoryLayout||remoteSlotShape.count!=endpoints.size())){
                throw new IllegalArgumentException("原生布局型号与槽位结构不符");
            }
            this.remoteSlotShape=remoteSlotShape;this.nativeInventoryReach=nativeInventoryReach;
            inventoryAccessible=Collections.unmodifiableList(new ArrayList<Integer>(accessible));inventorySides=Collections.unmodifiableMap(frozen);
            slots=Collections.emptyList();inventorySlots=Collections.emptyList();workbenchValidated=false;furnace=null;gtInventory=null;fluid=null;
            capabilities=Collections.emptyList();capabilityReasons=Collections.emptyMap();
        }
        public static Result circuit(Request request,Map<String,Object> observation){return new Result(request,observation,true);}
        private Result(Request request,Map<String,Object> observation,boolean circuit){
            if(request==null||request.kind!=Kind.CIRCUIT||observation==null){throw new IllegalArgumentException("电路观察必须属于当前电路请求");}
            Endpoint expected=Endpoint.block(request.worldKey,request.dimension,request.x,request.y,request.z,"gt-virtual-circuit",1,0,-1);
            Map<String,Object> frozen=freezeMap(observation,0);
            if(!expected.toData().equals(frozen.get("station"))){throw new IllegalArgumentException("电路观察位置与当前请求不符");}
            this.request=request;error="";circuitObservation=frozen;configurationEndpoints=Collections.emptyList();remoteSlotShape=null;nativeInventoryReach=false;
            fluidSources=Collections.emptyMap();fluidStore=null;inventoryAbsent=false;fluid=null;slots=Collections.emptyList();
            workbenchValidated=false;furnace=null;gtInventory=null;inventorySlots=Collections.emptyList();
            inventoryAccessible=Collections.emptyList();inventorySides=Collections.emptyMap();capabilities=Collections.emptyList();capabilityReasons=Collections.emptyMap();
        }
        int inventorySize(){return !configurationEndpoints.isEmpty()?configurationEndpoints.size():inventorySlots.isEmpty()?slots.size():inventorySlots.size();}
        Endpoint inventoryEndpoint(int index){return configurationEndpoints.isEmpty()?inventorySlots.get(index).endpoint:configurationEndpoints.get(index);}
    }
    public static final class InventoryLayout {
        public final List<TaskRuntime.Slot> slots;
        public final List<Integer> accessible;
        public final Map<Integer,List<Integer>> sides;
        public InventoryLayout(List<TaskRuntime.Slot> slots,List<Integer> accessible){
            this(slots,accessible,Collections.<Integer,List<Integer>>emptyMap());
        }
        public InventoryLayout(List<TaskRuntime.Slot> slots,List<Integer> accessible,Map<Integer,List<Integer>> sides){
            if(slots==null||slots.isEmpty()||slots.size()>4096||accessible==null||accessible.size()>slots.size()){
                throw new IllegalArgumentException("通用库存布局超限或不完整");
            }
            for(TaskRuntime.Slot value:slots){if(value==null){throw new IllegalArgumentException("通用库存观察不能缺项");}}
            java.util.Set<Integer> unique=new java.util.HashSet<Integer>();
            for(Integer index:accessible){if(index==null||index<0||index>=slots.size()||!unique.add(index)){throw new IllegalArgumentException("侧面可见槽越界或重复");}}
            this.slots=Collections.unmodifiableList(new ArrayList<TaskRuntime.Slot>(slots));
            this.accessible=Collections.unmodifiableList(new ArrayList<Integer>(accessible));
            if(sides==null||sides.size()>7){throw new IllegalArgumentException("自动访问面规模无效");}
            Map<Integer,List<Integer>> frozen=new LinkedHashMap<Integer,List<Integer>>();
            for(Map.Entry<Integer,List<Integer>> side:sides.entrySet()){
                if(side.getKey()==null||side.getKey()< -1||side.getKey()>5||side.getValue()==null){throw new IllegalArgumentException("自动访问面无效");}
                java.util.Set<Integer> seen=new java.util.HashSet<Integer>();
                for(Integer index:side.getValue()){if(index==null||index<0||index>=slots.size()||!seen.add(index)){throw new IllegalArgumentException("自动面槽表越界或重复");}}
                frozen.put(side.getKey(),Collections.unmodifiableList(new ArrayList<Integer>(side.getValue())));
            }
            this.sides=Collections.unmodifiableMap(frozen);
        }
    }
    private static Map<String,Object> freezeMap(Map<?,?> source,int depth){
        if(depth>32||source.size()>128){throw new IllegalArgumentException("GT观察纯数据超出界限");}
        Map<String,Object> result=new LinkedHashMap<String,Object>();
        for(Map.Entry<?,?> entry:source.entrySet()){
            if(!(entry.getKey() instanceof String)){throw new IllegalArgumentException("GT观察字段名不是字符串");}
            result.put((String)entry.getKey(),freeze(entry.getValue(),depth+1));
        }
        return Collections.unmodifiableMap(result);
    }
    private static Object freeze(Object value,int depth){
        if(depth>32){throw new IllegalArgumentException("GT观察纯数据过深");}
        if(value instanceof Map<?,?>){return freezeMap((Map<?,?>)value,depth);}
        if(value instanceof List<?>){
            List<?> source=(List<?>)value;if(source.size()>128){throw new IllegalArgumentException("GT观察列表过长");}
            List<Object> result=new ArrayList<Object>();for(Object item:source){result.add(freeze(item,depth+1));}return Collections.unmodifiableList(result);
        }
        if(value==null||value instanceof String||value instanceof Boolean||value instanceof Integer||value instanceof Long){return value;}
        throw new IllegalArgumentException("GT观察不能携带世界对象或未知数据类型");
    }
    private static void text(String value){
        if(value==null||value.isEmpty()||value.length()>1024){throw new IllegalArgumentException("配置读取标识长度无效");}
        for(int index=0;index<value.length();index++){
            char unit=value.charAt(index);
            if(Character.isHighSurrogate(unit)){if(++index>=value.length()||!Character.isLowSurrogate(value.charAt(index))){throw new IllegalArgumentException("配置读取标识Unicode无效");}}
            else if(Character.isLowSurrogate(unit)){throw new IllegalArgumentException("配置读取标识Unicode无效");}
        }
    }
    private static void fluidIdentity(String identity){
        if(identity==null||identity.isEmpty()||identity.length()>1048576){throw new IllegalArgumentException("来源流体完整身份无效");}
        try{
            int colon=identity.indexOf(':'),length=Integer.parseInt(identity.substring(0,colon)),end=Math.addExact(colon+1,length);
            if(length<1||length>1024||end>=identity.length()-1||identity.charAt(end)!=':'){throw new IllegalArgumentException("流体身份未保留注册名与NBT");}
        }catch(IndexOutOfBoundsException|NumberFormatException|ArithmeticException invalid){throw new IllegalArgumentException("来源流体身份格式无效",invalid);}
    }
}
