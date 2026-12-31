package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GtVirtualCircuit;
import org.betterautosteve.inventory.NativeBlockAccess;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings.Binding;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 仅在服务端切换配方前读取本次结构与占用证据。结果不能代替到站、取放权限或实际回执。 */
final class MachineIsolation {
    private static final String IMPL="gregtech.api.metatileentity.implementations.";
    private static final String GT="gregtech.api.interfaces.tileentity.IGregTechTileEntity";
    private static final String PLAYER="net.minecraft.entity.player.EntityPlayer";
    static final String UNSTABLE="多方块结构尚未稳定",UNBOUND="接口未绑定有效的多方块控制器";
    private static final int MAX_PARTS=128,MAX_SLOTS=4096;
    private static final Class<?>[] XYZ={int.class,int.class,int.class};

    static final class Result {
        final Set<String> owners;
        private final Set<String> claims;
        final boolean known,nonGt,safeToSwitch,busy,residue,clearable,circuitCapable;
        final List<Endpoint> circuits;
        final String reason;
        private final Map<String,Object> live;
        private final Map<Node,Integer> matchingInputs;
        private final int residueCount;
        boolean conflicts(Result other){return !Collections.disjoint(claims,other.claims);}
        // 双端提交前只检查本批已确认过的真实虚拟槽，不复用旧的设置结果。
        void requireCircuit(Endpoint point,int expected,Access access){
            String key=id(point.dimension,point.x,point.y,point.z);
            Object meta=live.get(key);
            try{
                require(meta!=null&&Boolean.TRUE.equals(call(meta,"allowSelectCircuit")),"无法确认本批编程电路所属机器");
                Object[] slots=(Object[])field(meta,"mInventory");
                int index=(Integer)call(meta,"getCircuitSlot");
                require(index>=0&&index<slots.length,"编程电路槽已变化");
                Object stack=slots[index];
                require(expected==0?stack==null:stack!=null
                        &&access.type("gregtech.common.items.ItemIntegratedCircuit").isInstance(call(stack,"getItem","func_77973_b"))
                        &&number(stack,"stackSize","field_77994_a")==0&&field(stack,"stackTagCompound","field_77990_d")==null
                        &&Integer.valueOf(expected).equals(call(stack,"getItemDamage","func_77960_j")),
                        "本批编程电路已被改变，已停止投料");
            }catch(ReflectiveOperationException|LinkageError error){
                throw new IllegalStateException("投料前无法复核本批编程电路",error);
            }
        }
        boolean claimsPort(String port){return claims.contains(port);}
        /** 核对本次到站保留的整罐实量，不能用部分抵扣额度放行其它残留。 */
        boolean onlyRetainedInputs(Map<Node,Integer> retained){
            if(retained.isEmpty()){return false;}
            require(matchingInputs.entrySet().containsAll(retained.entrySet()),"已核对的输入罐流体或数量发生变化，请重新核对");
            return residue&&retained.size()==residueCount;
        }
        boolean sameStructure(Result now){
            if(!known||now==null||!now.known||nonGt!=now.nonGt||!owners.equals(now.owners)||live.size()!=now.live.size()){return false;}
            for(Map.Entry<String,Object> entry:live.entrySet()){
                if(entry.getValue()!=now.live.get(entry.getKey())){return false;}
            }
            return true;
        }
        Result(Set<String> owners,boolean nonGt,boolean busy,boolean residue,String reason){
            this(owners,nonGt,busy,residue,reason,Collections.emptyMap(),Collections.emptyList(),false,false);
        }
        Result(Set<String> owners,boolean nonGt,boolean busy,boolean residue,String reason,List<Endpoint> circuits){
            this(owners,nonGt,busy,residue,reason,Collections.emptyMap(),circuits,false,true);
        }
        private Result(Set<String> owners,boolean nonGt,boolean busy,boolean residue,String reason,Map<String,Object> live,
                Collection<Endpoint> circuits,boolean blocked,boolean circuitCapable){
            this(owners,nonGt,busy,residue,reason,live,circuits,blocked,circuitCapable,Collections.emptyMap(),0);
        }
        private Result(Set<String> owners,boolean nonGt,boolean busy,boolean residue,String reason,Map<String,Object> live,
                Collection<Endpoint> circuits,boolean blocked,boolean circuitCapable,Map<Node,Integer> matchingInputs,int residueCount){
            this(owners,nonGt,busy,residue,reason,live,circuits,blocked,circuitCapable,matchingInputs,residueCount,owners);
        }
        private Result(Set<String> owners,boolean nonGt,boolean busy,boolean residue,String reason,Map<String,Object> live,
                Collection<Endpoint> circuits,boolean blocked,boolean circuitCapable,Map<Node,Integer> matchingInputs,int residueCount,
                Set<String> claims){
            this.matchingInputs=matchingInputs;this.residueCount=residueCount;
            this.live=live;
            this.owners=Collections.unmodifiableSet(new LinkedHashSet<>(owners));
            this.claims=Collections.unmodifiableSet(new LinkedHashSet<>(claims));
            this.known=!owners.isEmpty();this.nonGt=nonGt;this.busy=busy;this.residue=residue;
            this.circuits=circuits.isEmpty()?Collections.emptyList():Collections.unmodifiableList(new ArrayList<>(circuits));
            this.circuitCapable=known&&!nonGt&&circuitCapable;
            this.clearable=this.circuitCapable&&!busy&&!blocked&&!circuits.isEmpty();
            this.safeToSwitch=known&&!nonGt&&!busy&&!residue&&circuits.isEmpty()&&reason.isEmpty();this.reason=reason;
        }
        private static Result unknown(String reason){
            return new Result(Collections.emptySet(),false,false,false,reason);
        }
    }

    static class Access {
        Class<?> type(String name)throws ClassNotFoundException{
            return Class.forName(name,false,MachineIsolation.class.getClassLoader());
        }
        boolean allowed(Object world,Object player,int x,int y,int z)throws ReflectiveOperationException{
            return NativeBlockAccess.allowed(world,player,type(PLAYER),x,y,z);
        }
        String identity(Object stack)throws ReflectiveOperationException{
            return (String)new PlayerInventoryReader().captureStack(stack).get("identity");
        }
        int count(Object stack)throws ReflectiveOperationException{
            return number(stack,"stackSize","field_77994_a");
        }
        String fluidIdentity(Object stack)throws ReflectiveOperationException{
            return GenericFluidPort.sampleIdentity(stack);
        }
    }

    static Result inspect(Object world,int dimension,List<Node> nodes){
        return inspect(world,dimension,nodes,null,null);
    }
    static Result inspect(Object world,int dimension,List<Node> nodes,SerialRoute route){
        return inspect(world,dimension,nodes,route,null);
    }
    static Result inspect(Object world,int dimension,List<Node> nodes,SerialRoute route,Object player){
        return inspect(world,dimension,nodes,route,player,new Access(),false);
    }
    /** 已开始的批次只复核结构和权限，不能把本批投料、加工和待收货当作切换条件。 */
    static Result ownership(Object world,int dimension,List<Node> nodes,SerialRoute route,Object player){
        return inspect(world,dimension,nodes,route,player,new Access(),true);
    }
    static Result inspect(Object world,int dimension,List<Node> nodes,SerialRoute route,Object player,Access access,boolean ownershipOnly){
        return inspect(world,dimension,nodes,route,player,access,ownershipOnly,null);
    }
    static Result inspect(Object world,int dimension,List<Node> nodes,SerialRoute route,Object player,Access access,
            boolean ownershipOnly,ExecutionPlan.Node recipe){
        try{
            return new MachineIsolation(world,dimension,route,player,access,ownershipOnly).read(nodes,recipe);
        }catch(Unknown e){
            return Result.unknown(e.getMessage());
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
            return Result.unknown("无法核实机器归属或切换状态（"+e.getClass().getSimpleName()+"）");
        }
    }

    private static final class Unknown extends IllegalStateException {
        private static final long serialVersionUID=1L;
        Unknown(String reason){super(reason);}
    }
    private static void require(boolean valid,String reason){
        if(!valid){throw new Unknown(reason);}
    }

    private static final class Target {
        final int x,y,z;
        final Set<Integer> inputs=new HashSet<>();
        final Map<Integer,List<String>> catalysts=new HashMap<>();
        boolean fluid,circuit;
        Node fluidInput;
        boolean input(){return fluid||!inputs.isEmpty();}
        Target(int x,int y,int z){this.x=x;this.y=y;this.z=z;}
    }
    private final Object world;
    private final int dimension;
    private final SerialRoute route;
    private final Access api;
    private final boolean ownershipOnly;
    private Object player;
    private final Map<String,Target> targets=new LinkedHashMap<>();
    private final Set<String> owners=new LinkedHashSet<>();
    // 只保留在本次服务端任务内。换块、换控制器及原坐标重挂均使旧证明失效。
    private final Map<String,Object> live=new HashMap<>();
    private final Map<Object,String> checked=new IdentityHashMap<>();
    private final Map<Object,Boolean> controllers=new LinkedHashMap<>();
    private final Map<Object,Set<Object>> relationships=new IdentityHashMap<>();
    private final Set<Object> checkedControllers=Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Object> sampledInputs=Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Object> sharedConsumers=Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<String> claims=new LinkedHashSet<>();
    private final Set<String> savedInputs=new HashSet<>();
    private boolean busy,blocked;
    private int residueCount;
    private String occupiedSlot="";
    private final Map<Node,Integer> matchingInputs=new HashMap<>();
    private final Map<String,Endpoint> circuits=new LinkedHashMap<>();
    private final Set<Object> producers=Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Object> sharedCircuitOwners=Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<String,Object> circuitOwners=new LinkedHashMap<>();
    private Field watchers;
    private int slots;

    private MachineIsolation(Object world,int dimension,SerialRoute route,Object player,Access api,boolean ownershipOnly){
        this.world=world;this.dimension=dimension;this.route=route;this.player=player;this.api=api;this.ownershipOnly=ownershipOnly;
    }

    private Result read(List<Node> nodes,ExecutionPlan.Node recipe)throws ReflectiveOperationException{
        require(world!=null&&nodes!=null&&nodes.size()<=512&&Boolean.FALSE.equals(field(world,"isRemote","field_72995_K"))
                &&number(field(world,"provider","field_73011_w"),"dimensionId","field_76574_g")==dimension
                &&(route==null||route.dimension==dimension),"无法确认当前服务端世界或维度");
        prepare(nodes,recipe);
        if(!ownershipOnly&&route!=null&&route.recipes!=null){rememberSavedInputs(nodes);}
        require(!targets.isEmpty(),"缺少可核实归属的机器接口");
        if(route!=null&&player==null){
            player=invoke(world,new Class<?>[]{UUID.class},new Object[]{UUID.fromString(route.playerUuid)},
                    "getPlayerEntityByUUID","func_152378_a");
        }
        if(player!=null){
            require(route!=null&&field(player,"worldObj","field_70170_p")==world
                    &&number(player,"dimension","field_71093_bK")==dimension
                    &&UUID.fromString(route.playerUuid).equals(call(player,"getUniqueID","func_110124_au")),"机器检查玩家或世界已改变");
        }
        boolean other=false;
        for(Target t:targets.values()){
            Object tile=loaded(t.x,t.y,t.z);
            require(tile!=null,"机器已移除或未就绪");
            if(!api.type(GT).isInstance(tile)){
                other=true;live.put(id(t.x,t.y,t.z),tile);continue;
            }
            Object meta=verify(tile,t.x,t.y,t.z);
            if(api.type(IMPL+"MTEBasicMachine").isInstance(meta)){
                claims.add(checked.get(meta));
                if(!ownershipOnly){state(meta,false);single(meta,t);}
            }else if(api.type(IMPL+"MTEMultiBlockBase").isInstance(meta)){
                claims.add(checked.get(meta));
                controllers.put(meta,true);
            }else if(api.type(IMPL+"MTEHatch").isInstance(meta)){
                Set<Object> peers=ownersOf(meta);
                for(Object peer:peers){
                    String owner=member(peer);
                    // 输入仓的每个消费者都可能取料。共用输出的其它生产者只做归属核验。
                    boolean inspect=peers.size()==1||t.circuit||!t.catalysts.isEmpty();
                    controllers.merge(peer,inspect,(prior,next)->prior||next);
                    if(t.input()&&peers.size()>1){sharedConsumers.add(peer);}
                    if(inspect||t.input()){claims.add(owner);}
                }
            }else{throw new Unknown("未能确认 GT 机器或接口归属");}
        }
        if(other){
            require(owners.isEmpty(),"配方包含无法共同核实的 GT 和非 GT 接口");
            return new Result(live.keySet(),true,false,false,"非 GT 接口仅允许串行独占",live,Collections.emptyList(),false,false);
        }
        for(Map.Entry<Object,Boolean> controller:controllers.entrySet()){controller(controller.getKey(),controller.getValue());}
        // 先核完整结构，再按实际投入归属筛选。流体仓可能排在其它总线之后，纯收货端不能扩展写权限。
        boolean capable=!Collections.disjoint(producers,sharedCircuitOwners);
        String foreignCircuit=null;
        for(Map.Entry<String,Object> entry:circuitOwners.entrySet()){
            if(producers.contains(entry.getValue())){capable=true;}
            else if(circuits.remove(entry.getKey())!=null){blocked=true;foreignCircuit=entry.getKey();}
        }
        boolean residue=residueCount>0;
        String reason=ownershipOnly?"仅核实归属":busy?"机器正在加工或尚有待交付产物":
                foreignCircuit!=null?"仅收货机器 "+foreignCircuit+" 留有编程电路，不允许自动清空":
                blocked?"机器存在未授权清理的残留输入":
                !circuits.isEmpty()?"机器 "+circuits.keySet().iterator().next()+" 留有编程电路，本配方未配置切换":
                residue?"切换配方前须清理已配置输入并复核"+occupiedSlot:"";
        return new Result(owners,false,busy,!busy&&!blocked&&residue,reason,live,circuits.values(),blocked,capable,matchingInputs,residueCount,claims);
    }

    private void prepare(List<Node> nodes,ExecutionPlan.Node recipe){
        Map<String,Binding> starts=new HashMap<>();
        if(route!=null){
            for(Binding b:route.catalystBindings){
                String start=b.setup!=null?b.setup:b.inputs.get(0);
                require(starts.put(start,b)==null,"存在重复的催化剂配置");
            }
        }
        boolean inputStarted=false;
        for(Node n:nodes){
            require(n!=null&&!n.kind.craft(),"工作台没有可确认的机器归属");
            // 电路和材料可能位于同一控制器的不同接口，不能只比较当前两个方块的坐标。
            if(n.kind.circuit()){
                require(n.amount>=0&&n.amount<=SerialRoute.MAX_CIRCUIT_SETTING,"编程电路编号须为 0 至 24");
                require(ownershipOnly||!inputStarted,"请将“设置编程电路”放在该配方首次投入物品或流体之前");
            }
            if(n.kind.input()){inputStarted=true;}
            Binding binding=starts.get(n.id);
            if(binding!=null){
                binding.catalystSlots.forEach((identity,slot)->target(slot).catalysts.put(slot.slot,binding.candidates(recipe,identity)));
            }
            if(n.kind.catalyst()){require(binding!=null,"无法解析催化剂机器槽");}
            else if(n.kind.collection()){
                require(n.collection.ready(),"共用收货接口不完整");
                for(Endpoint e:n.collection.itemSlots){target(e);}
                for(Address a:n.collection.fluidPorts){target(a);}
            }else if(n.kind.fluid()){
                Target t=target(n.fluid);
                // 同一机器的多个不同绑定不能仅凭方块坐标猜出具体液格。
                if(n.kind.input()){t.fluidInput=t.fluid?null:n;t.fluid=true;}
            }else{
                Target t=target(n.item);
                if(n.kind.input()){t.inputs.add(n.item.slot);}
                if(n.kind.circuit()){t.circuit=true;}
            }
        }
    }
    private void rememberSavedInputs(List<Node> nodes){
        Set<String> batchIds=new HashSet<>(),groupIds=new HashSet<>();
        for(Node node:nodes){batchIds.add(node.id);}
        for(SerialRecipeConfiguration.Group group:route.recipes.groups){
            if(!Collections.disjoint(batchIds,group.nodeIds)){groupIds.addAll(group.nodeIds);}
        }
        // 批次可能省略零分配的备用端口。保留原有残留检查，不扩大本批搬运或清理许可。
        for(Node node:route.nodes){
            if(!node.kind.input()||!node.ready()||batchIds.contains(node.id)||!groupIds.contains(node.id)){continue;}
            savedInputs.add(node.kind.fluid()?fluidPort(node.fluid):itemPort(node.item));
        }
    }
    private Target target(Endpoint e){
        claims.add(itemPort(e));
        return target(e.worldKey,e.dimension,e.x,e.y,e.z);
    }
    private Target target(Address a){
        // 同一原生流体仓换面仍是同一份容量。
        claims.add(fluidPort(a));
        return target(a.worldKey,a.dimension,a.x,a.y,a.z);
    }
    static String itemPort(Endpoint point){return itemPort(id(point.dimension,point.x,point.y,point.z),point.slot);}
    private static String itemPort(String key,int slot){return "item/"+key+"/"+slot;}
    static String fluidPort(Address point){return fluidPort(id(point.dimension,point.x,point.y,point.z));}
    private static String fluidPort(String key){return "fluid/"+key;}
    private Target target(String key,int dim,int x,int y,int z){
        require(dim==dimension&&(route==null||route.worldKey.equals(key)),"机器端点跨世界或维度");
        Target t=targets.computeIfAbsent(id(x,y,z),k->new Target(x,y,z));
        require(targets.size()<=MAX_PARTS,"当前批次机器接口过多，无法安全核实");
        return t;
    }
    private String id(int x,int y,int z){return id(dimension,x,y,z);}
    private static String id(int dimension,int x,int y,int z){return dimension+":"+x+","+y+","+z;}
    private Object loaded(int x,int y,int z)throws ReflectiveOperationException{
        Object[] pos={x,y,z};
        require(Boolean.TRUE.equals(invoke(world,XYZ,pos,"blockExists","func_72899_e")),"机器或关联接口区块尚未加载");
        return invoke(world,XYZ,pos,"getTileEntity","func_147438_o");
    }
    private Object verify(Object tile,int x,int y,int z)throws ReflectiveOperationException{
        require(tile!=null&&field(tile,"worldObj","field_145850_b")==world&&number(tile,"xCoord","field_145851_c")==x
                &&number(tile,"yCoord","field_145848_d")==y&&number(tile,"zCoord","field_145849_e")==z
                &&Boolean.TRUE.equals(call(tile,"canAccessData")),"机器端点已变化");
        require(player!=null&&api.allowed(world,player,x,y,z)
                &&(Boolean.FALSE.equals(call(tile,"privateAccess"))||UUID.fromString(route.playerUuid).equals(call(tile,"getOwnerUuid"))),
                "无权检查机器或关联接口");
        Object meta=call(tile,"getMetaTileEntity");
        require(meta!=null&&call(meta,"getBaseMetaTileEntity")==tile&&Boolean.TRUE.equals(call(meta,"isValid"))
                &&Boolean.TRUE.equals(invoke(meta,new Class<?>[]{api.type(PLAYER)},new Object[]{player},"isAccessAllowed")),
                "GT 机器失效或检查权限不足");
        String key=id(x,y,z);checked.put(meta,key);owners.add(key);
        live.put(key,meta);live.put("tile/"+key,tile);
        require(owners.size()<=MAX_PARTS,"机器结构过大，无法安全核实");
        return meta;
    }
    private String member(Object meta)throws ReflectiveOperationException{
        if(checked.containsKey(meta)){return checked.get(meta);}
        Object tile=call(meta,"getBaseMetaTileEntity");
        int x=number(tile,"xCoord","field_145851_c"),y=number(tile,"yCoord","field_145848_d"),z=number(tile,"zCoord","field_145849_e");
        require(loaded(x,y,z)==tile&&verify(tile,x,y,z)==meta,"关联接口失效或被替换");
        return checked.get(meta);
    }

    // GT 5.09.54.275 的 addIfSmartInput 将控制器写入 watchers。贴图、图标和坐标均不能证明归属。
    private Set<Object> ownersOf(Object hatch)throws ReflectiveOperationException{
        Set<Object> prior=relationships.get(hatch);
        if(prior!=null){return prior;}
        if(watchers==null){
            watchers=api.type(IMPL+"MTEHatch").getDeclaredField("watchers");
            watchers.setAccessible(true);
        }
        List<?> list=(List<?>)watchers.get(hatch);
        // addInputToMachineList 先尝试总线再尝试仓。两次 addIfSmartInput 可能登记同一控制器。
        require(!list.isEmpty()&&list.size()<=MAX_PARTS,UNBOUND);
        Set<Object> peers=Collections.newSetFromMap(new IdentityHashMap<>());
        String hatchKey=member(hatch);
        boolean bus=hatch.getClass()==api.type(IMPL+"MTEHatchInputBus");
        boolean tank=hatch.getClass()==api.type(IMPL+"MTEHatchInput")||hatch.getClass()==api.type(IMPL+"MTEHatchMultiInput");
        boolean output=hatch.getClass()==api.type(IMPL+"MTEHatchOutputBus");
        require(bus||tank||output||hatch.getClass()==api.type(IMPL+"MTEHatchOutput"),"关联接口存在未核实的代理库存");
        String forward=bus?"mInputBusses":tank?"mInputHatches":output?"mOutputBusses":"mOutputHatches";
        for(Object watcher:list){
            require(api.type(IMPL+"MTEMultiBlockBase").isInstance(watcher),UNBOUND);
            if(!peers.add(watcher)){continue;}
            String key=member(watcher);
            stable(watcher);
            List<?> ports=(List<?>)field(watcher,forward);
            require(ports.size()<=MAX_PARTS&&ports.stream().anyMatch(port->port==hatch),"机器接口缺少控制器反向登记");
            live.put("owner/"+hatchKey+"/"+key,watcher);
        }
        relationships.put(hatch,peers);
        return peers;
    }
    private void stable(Object control)throws ReflectiveOperationException{
        if(!checkedControllers.add(control)){return;}
        require(Boolean.TRUE.equals(field(control,"mMachine"))&&Boolean.FALSE.equals(field(control,"mUpdated"))
                &&Boolean.FALSE.equals(field(control,"mStructureChanged"))&&number(control,"mUpdate")<=0
                &&number(control,"mStartUpCheck")<0,UNSTABLE);
    }
    private void controller(Object control,boolean inspect)throws ReflectiveOperationException{
        Target direct=targets.get(member(control));
        if(direct!=null&&direct.input()){producers.add(control);}
        stable(control);
        require(((List<?>)field(control,"mDualInputHatches")).isEmpty(),"多方块含无法核实的共享输入");
        for(String field:new String[]{"mElementalDataOrbHatches","mCryotheumHatches","mPyrotheumHatches"}){
            require(((List<?>)field(control,field)).isEmpty(),"多方块含无法核实的专用仓");
        }
        // 装配线另有独立的选方数据仓，不在标准物品或流体仓登记中。
        if(api.type("gregtech.common.tileentities.machines.multi.MTEAssemblyLine").isInstance(control)){
            require(((List<?>)field(control,"mDataAccessHatches")).isEmpty(),"多方块含无法核实的选方数据仓");
        }
        if(!ownershipOnly&&(inspect||sharedConsumers.contains(control))){
            state(control,true);
            Object[] inventory=inventory(control);
            for(int i=1;i<inventory.length;i++){if(inventory[i]!=null){blocked=true;}}
        }
        Set<Object> members=Collections.newSetFromMap(new IdentityHashMap<>());
        hatches(control,"mInputBusses","MTEHatchInputBus",true,inspect,members);
        hatches(control,"mInputHatches","MTEHatchInput",true,inspect,members);
        hatches(control,"mOutputBusses","MTEHatchOutputBus",false,inspect,members);
        hatches(control,"mOutputHatches","MTEHatchOutput",false,inspect,members);
        // 私有监听登记可能含有标准四组之外的输入，不能把这部分视为空仓或独立机器。
        Field smart=api.type(IMPL+"MTEMultiBlockBase").getDeclaredField("mSmartInputHatches");
        smart.setAccessible(true);
        List<?> list=(List<?>)smart.get(control);
        require(list.size()<=MAX_PARTS*4,"控制器登记接口过多，无法安全核实");
        Set<Object> unique=Collections.newSetFromMap(new IdentityHashMap<>());
        for(Object hatch:list){
            if(unique.add(hatch)){require(members.contains(hatch),"控制器登记与实际接口不一致");}
        }
        require(unique.size()==members.size(),"控制器还关联其他未核实的输入输出接口");
    }
    private void hatches(Object control,String field,String name,boolean input,boolean inspect,Set<Object> members)throws ReflectiveOperationException{
        List<?> list=(List<?>)field(control,field);
        require(list.size()<=MAX_PARTS,"关联机器接口过多");
        for(Object h:list){
            String key=member(h);
            boolean multi=name.equals("MTEHatchInput")&&h.getClass()==api.type(IMPL+"MTEHatchMultiInput");
            Set<Object> peers=ownersOf(h);
            require((multi||h.getClass()==api.type(IMPL+name))&&peers.contains(control)&&members.add(h),
                    "关联接口登记不符或存在未核实的代理库存");
            if(ownershipOnly||!input){continue;}
            Target target=targets.get(key);
            if(target!=null&&target.input()){producers.add(control);}
            if((!inspect&&!sharedConsumers.contains(control))||!sampledInputs.add(h)){continue;}
            Object[] stacks=inventory(h);
            if(name.equals("MTEHatchInputBus")){
                int ghost=(Integer)call(h,"getCircuitSlot");
                require(ghost>=0&&ghost<stacks.length,"总线电路槽布局无法核实");
                for(int i=0;i<stacks.length;i++){
                    if(i!=ghost){item(key,target,i,stacks[i],false);}
                    else if(peers.size()==1&&inspect){circuit(key,control,target,stacks[i]);}
                    else{
                        boolean selectable=Boolean.TRUE.equals(call(h,"allowSelectCircuit"));
                        if(target!=null&&(target.input()||target.circuit)&&selectable){
                            // 实物总线只采样一次，不能只认先遍历到的控制器。共用总线仍不加入自动清空列表。
                            sharedCircuitOwners.addAll(peers);
                        }
                        // 共用电路或仅凭共用输入关联到的电路没有自动清除权限。
                        if(stacks[i]!=null&&(target==null||!target.circuit)
                                &&!(peers.size()==1&&target==null&&virtualCircuit(stacks[i],selectable))){blocked=true;}
                    }
                }
            }else{
                int slot=(Integer)call(h,"getInputSlot");
                if(stacks.length>0){item(key,target,slot,stacks[slot],false);}
                fluid(target,h,multi);
            }
        }
    }
    private void state(Object meta,boolean multi)throws ReflectiveOperationException{
        Object tile=call(meta,"getBaseMetaTileEntity");
        busy|=Boolean.TRUE.equals(call(tile,"isActive"))||number(meta,"mProgresstime")!=0||number(meta,"mMaxProgresstime")!=0
                ||any(field(meta,"mOutputItems"))||(multi?any(field(meta,"mOutputFluids")):field(meta,"mOutputFluid")!=null);
    }
    private static boolean any(Object value){
        if(value==null){return false;}
        Object[] values=(Object[])value;
        require(values.length<=MAX_SLOTS,"机器缓存规模超出检查上限");
        for(Object slot:values){if(slot!=null){return true;}}
        return false;
    }
    private Object[] inventory(Object meta)throws ReflectiveOperationException{
        Object[] stacks=(Object[])field(meta,"mInventory");
        slots+=stacks.length;
        require(slots<=MAX_SLOTS,"机器槽位规模超出检查上限");
        return stacks;
    }
    private void single(Object meta,Target t)throws ReflectiveOperationException{
        Class<?> basic=api.type(IMPL+"MTEBasicMachine");
        require(meta.getClass().getMethod("getInputSlot").getDeclaringClass()==basic
                &&meta.getClass().getMethod("getOutputSlot").getDeclaringClass()==basic,"GT 单方块使用自定义输入布局");
        Object[] stacks=inventory(meta);
        int first=(Integer)call(meta,"getInputSlot"),end=(Integer)call(meta,"getOutputSlot");
        require(first>=0&&first<=end&&end<=stacks.length,"GT 单方块输入布局无法核实");
        String key=checked.get(meta);
        for(int i=first;i<end;i++){item(key,t,i,stacks[i],false);}
        int special=(Integer)call(meta,"getSpecialSlotIndex");
        item(key,t,special,stacks[special],true);
        if(t.input()){producers.add(meta);}
        circuit(key,meta,t,stacks[(Integer)call(meta,"getCircuitSlot")]);
        fluid(t,meta,false);
    }
    private void circuit(String key,Object owner,Target target,Object stack)throws ReflectiveOperationException{
        boolean selectable=Boolean.TRUE.equals(call(live.get(key),"allowSelectCircuit"));
        if(selectable){circuitOwners.put(key,owner);}
        if(stack==null||target!=null&&target.circuit){return;}
        // 按 GT 虚拟电路原生布局筛选。实体物品、带标签的配置不能因占用此槽而获得自动清除许可。
        require(virtualCircuit(stack,selectable),
                "虚拟电路槽含实体物品或非正规配置，不能自动清空");
        int setting=(Integer)call(stack,"getItemDamage","func_77960_j");
        require(setting>=GtVirtualCircuit.MIN_SETTING&&setting<=GtVirtualCircuit.MAX_SETTING,"虚拟电路编号不受支持");
        // 使用已核实的输入总线自身坐标，不能用控制器或触发本次扫描的流体仓坐标代替。
        Object tile=live.get("tile/"+key);
        int x=number(tile,"xCoord","field_145851_c"),y=number(tile,"yCoord","field_145848_d"),z=number(tile,"zCoord","field_145849_e");
        require(key.equals(id(x,y,z)),"电路接口坐标已改变");
        circuits.putIfAbsent(key,Endpoint.block(route.worldKey,dimension,x,y,z,GtVirtualCircuit.ADAPTER,1,0,-1));
    }
    private boolean virtualCircuit(Object stack,boolean selectable)throws ReflectiveOperationException{
        return selectable&&api.type("gregtech.common.items.ItemIntegratedCircuit").isInstance(call(stack,"getItem","func_77973_b"))
                &&number(stack,"stackSize","field_77994_a")==0&&field(stack,"stackTagCompound","field_77990_d")==null;
    }
    private void item(String key,Target t,int slot,Object stack,boolean special)throws ReflectiveOperationException{
        if(stack==null){return;}
        boolean catalyst=t!=null&&t.catalysts.containsKey(slot);
        String actual=catalyst?api.identity(stack):null;
        if(catalyst&&t.catalysts.get(slot).contains(actual)){return;}
        if(t!=null&&(t.inputs.contains(slot)||catalyst)){
            residueCount++;
            if(occupiedSlot.isEmpty()){
                // 只补充已确认的占用信息，诊断字段不可读不改变清槽判定。
                occupiedSlot="；"+(catalyst?"催化剂槽 ":"输入槽 ")+slot;
                try{
                    String item=catalyst?actual:api.identity(stack);
                    if(item!=null){occupiedSlot=TreeCaptureDiagnostics.slotEvidence(catalyst,slot,item,api.count(stack));}
                }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){/* 保留已核实的槽号。 */}
            }
        }
        // 未绑定的普通输入归玩家管理。原生专用槽和未分配的已保存输入仍按原规则核对。
        else if(special||!savedInputs.isEmpty()&&savedInputs.contains(itemPort(key,slot))){blocked=true;}
    }
    private void fluid(Target t,Object meta,boolean multi)throws ReflectiveOperationException{
        boolean assigned=t!=null&&t.fluid;
        if(!assigned&&(savedInputs.isEmpty()||!savedInputs.contains(fluidPort(checked.get(meta))))){return;}
        Object raw=multi?null:field(meta,"mFluid");
        if(multi?!any(call(meta,"getStoredFluid")):raw==null){return;}
        if(!assigned){blocked=true;return;}
        residueCount++;
        // 单方块的 getFluid() 可指向输出。只认原生输入 mFluid 与 getFillableStack 的同一份实物。
        if(multi||t.fluidInput==null||meta.getClass()!=api.type(IMPL+"MTEHatchInput")
                &&(meta.getClass()!=api.type(IMPL+"MTEBasicMachineWithRecipe")||!Boolean.TRUE.equals(field(meta,"hasInputFluidSlot")))){return;}
        int amount=number(raw,"amount");
        if(amount>0&&call(meta,"getFillableStack")==raw&&t.fluidInput.identity.equals(api.fluidIdentity(raw))
                &&field(meta,"mFluid")==raw&&number(raw,"amount")==amount){
            matchingInputs.put(t.fluidInput,amount);
        }
    }
    private static int number(Object object,String... names)throws ReflectiveOperationException{
        return (Integer)field(object,names);
    }
    private static Object field(Object object,String... names)throws ReflectiveOperationException{
        for(String name:names){
            try{return object.getClass().getField(name).get(object);}
            catch(NoSuchFieldException ignored){/* 尝试下一个发行映射。 */}
        }
        // 1.7.10 TileEntity.worldObj 为受保护的继承字段。
        for(Class<?> type=object.getClass();type!=null;type=type.getSuperclass()){
            for(String name:names){
                try{Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(object);}
                catch(NoSuchFieldException ignored){/* 尝试父类。 */}
            }
        }
        throw new NoSuchFieldException(names[0]);
    }
    private static Object call(Object object,String... names)throws ReflectiveOperationException{
        return invoke(object,new Class<?>[0],new Object[0],names);
    }
    private static Object invoke(Object object,Class<?>[] types,Object[] args,String... names)throws ReflectiveOperationException{
        for(String name:names){
            try{return object.getClass().getMethod(name,types).invoke(object,args);}
            catch(NoSuchMethodException ignored){/* 尝试下一个发行映射。 */}
        }
        throw new NoSuchMethodException(names[0]);
    }
}
