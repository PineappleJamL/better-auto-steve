package org.betterautosteve.inventory;

import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** 正规IInventory/ISidedInventory端口；能力来自接口，不按机器型号或私有数组识别。 */
public final class GenericInventoryPort {
    public static final String ADAPTER="inventory-api";
    public static final int VERSION=1;
    public static final int MAX_SLOTS=4096;
    public static class RemoteUnavailableException extends InventoryLogisticsAdapter.RemoteStockUnavailableException {
        private static final long serialVersionUID=1L;
        RemoteUnavailableException(String reason){super(reason);}
    }
    /** GT原生可用性检查会认领无主机器；物品和流体探测共用写前所有权门。 */
    public static void requireExistingGtOwner(Object tile,Object playerUuid)throws ReflectiveOperationException {
        if(tile==null){throw failure("缺少待核权限的功能方块");}
        Class<?> gtType;
        try{gtType=Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity",false,tile.getClass().getClassLoader());}
        catch(ClassNotFoundException absent){return;}
        if(!gtType.isInstance(tile)){return;}
        Object name=call(tile,new Class<?>[0],new Object[0],"getOwnerName");
        // GT 5.09.54.275 用 Player 代替空名。核对原字段，仍允许真正名为 Player 的所有者。
        if("Player".equals(name)){name=field(tile,"mOwnerName");}
        if(!(name instanceof String)||((String)name).isEmpty()){
            throw failure("请先正常打开该GT机器完成所有权认领");
        }
        Object restricted=call(tile,new Class<?>[0],new Object[0],"privateAccess");
        if(!(restricted instanceof Boolean)||Boolean.TRUE.equals(restricted)
                &&(playerUuid==null||!playerUuid.equals(call(tile,new Class<?>[0],new Object[0],"getOwnerUuid")))){
            throw failure("私有GT机器不属于当前玩家");
        }
    }
    /** GT 5.09.54.275 的 getOwnerName 将空名显示为 Player，playerOwnsThis 会认领无主机器。远读只核字段。 */
    static void requireRemoteGtOwner(Object tile,Object player,Object uuid)throws ReflectiveOperationException {
        Object owner=field(tile,"mOwnerName");
        if(!(owner instanceof String)||((String)owner).isEmpty()){throw new RemoteUnavailableException("GT 所有权尚未确认");}
        Object restricted=call(tile,new Class<?>[0],new Object[0],"privateAccess");
        if(Boolean.FALSE.equals(restricted)){return;}
        if(!Boolean.TRUE.equals(restricted)||uuid==null||!uuid.equals(call(tile,new Class<?>[0],new Object[0],"getOwnerUuid"))){
            throw new RemoteUnavailableException("私有 GT 机器不属于当前玩家");
        }
        Object display=call(player,new Class<?>[0],new Object[0],"getDisplayName");
        if(!(display instanceof String)||!("Player".equals(display)||"Player".equals(owner)||owner.equals(display))){
            throw new RemoteUnavailableException("私有 GT 机器的原生所有者名称不匹配");
        }
    }
    private static final Logger LOG=LogManager.getLogger(GenericInventoryPort.class);
    // 仅缓存真实Class的成功接口解析；每次仍重新取值、调用权限，且冷查找仍计入合作预算。
    private static final ClassValue<ConcurrentMap<List<String>,Field>> FIELDS=new ClassValue<ConcurrentMap<List<String>,Field>>() {
        @Override protected ConcurrentMap<List<String>,Field> computeValue(Class<?> type){return new ConcurrentHashMap<List<String>,Field>();}
    };
    private static final ClassValue<ConcurrentMap<MethodKey,Method>> METHODS=new ClassValue<ConcurrentMap<MethodKey,Method>>() {
        @Override protected ConcurrentMap<MethodKey,Method> computeValue(Class<?> type){return new ConcurrentHashMap<MethodKey,Method>();}
    };
    private final Access access;
    private final String worldKey;
    private final boolean layoutOnly,remoteStock;
    private final Thread owner=Thread.currentThread();
    private long started;
    private long stageStarted;
    private String stage="begin";
    private Endpoint readingEndpoint;
    private int readingSlot=-1,frames,work;
    private boolean slowLogged;
    public GenericInventoryPort(Object player,String worldKey)throws ReflectiveOperationException {
        this(new ReflectiveAccess(player),worldKey);
    }
    /** 只读远端库存采样；所有搬运入口仍使用默认近距构造器。 */
    public GenericInventoryPort(Object player,String worldKey,boolean remoteStock)throws ReflectiveOperationException {
        this(new ReflectiveAccess(player,null,false,false,remoteStock),worldKey,false,remoteStock);
    }
    GenericInventoryPort(Object player,String worldKey,Object visited)throws ReflectiveOperationException {
        this(new ReflectiveAccess(player,null,false,false,true,visited),worldKey,false,true);
    }
    /** 独占配置窗口只读视图；执行器仍只能使用要求默认容器的普通构造器。 */
    public static GenericInventoryPort forConfiguration(Object player,String worldKey,Object container)throws ReflectiveOperationException {
        if(container==null){throw new IllegalArgumentException("缺少当前独占原生窗口");}
        return new GenericInventoryPort(new ReflectiveAccess(player,container),worldKey);
    }
    /** 远端配置只返回槽位结构；不拥有物品观察、原生开窗或搬运能力。 */
    public static LayoutConfiguration forLayoutConfiguration(Object player,String worldKey)throws ReflectiveOperationException {
        return new LayoutConfiguration(new GenericInventoryPort(new ReflectiveAccess(player,null,true),worldKey,true));
    }
    /** 串行点选由真实角色定位；服务端仍只查询已加载对象的槽位结构。 */
    public static LayoutConfiguration forSerialLayoutConfiguration(Object player,String worldKey)throws ReflectiveOperationException {
        return new LayoutConfiguration(new GenericInventoryPort(new ReflectiveAccess(player,null,true,true),worldKey,true));
    }
    GenericInventoryPort(Access access,String worldKey){
        this(access,worldKey,false,false);
    }
    private GenericInventoryPort(Access access,String worldKey,boolean layoutOnly){
        this(access,worldKey,layoutOnly,false);
    }
    GenericInventoryPort(Access access,String worldKey,boolean layoutOnly,boolean remoteStock){
        if(access==null||worldKey==null||worldKey.isEmpty()){throw new IllegalArgumentException("缺少通用库存上下文");}
        this.access=access;this.worldKey=worldKey;this.layoutOnly=layoutOnly;this.remoteStock=remoteStock;
    }
    public static final class LayoutConfiguration {
        private final GenericInventoryPort port;
        private LayoutConfiguration(GenericInventoryPort port){this.port=port;}
        public Structure captureAutomatic(Endpoint discovery)throws ReflectiveOperationException{return port.captureStructure(discovery);}
        public Structure captureSelected(Endpoint clicked,VanillaDoubleChest pair)throws ReflectiveOperationException{
            if(pair==null){return captureAutomatic(clicked);}
            return port.captureDoubleChest(pair.anchor);
        }
        /** 只核对绑定槽的结构上限，不读取远处槽内物品。 */
        public int bindingSlotLimit(Endpoint endpoint)throws ReflectiveOperationException {
            return port.bindingStructure(endpoint).limit;
        }
        /** 经过同一绑定检查的方块，只用于认证机器及槽的结构。 */
        public Object bindingStation(Endpoint endpoint)throws ReflectiveOperationException {
            return port.bindingStructure(endpoint).inventory;
        }
    }
    private void checkStorageLayout(Endpoint endpoint,Object inventory,int slots)throws ReflectiveOperationException {
        if(endpoint.playerUuid==null&&endpoint.inventorySlots>0&&slots>0&&slots<=MAX_SLOTS
                &&slots!=endpoint.inventorySlots&&!access.projectedInventory(inventory)){
            try{
                if(resolveAccess(endpoint)!=inventory||access.size(inventory)!=slots||!passiveScope(inventory,endpoint)){
                    throw failure("核对布局期间目标或权限变化");
                }
            }catch(InvalidStorageException changed){throw new ReflectiveOperationException("核对布局期间目标变化",changed);}
            throw new InvalidStorageException("库存槽数已改变（"+endpoint.inventorySlots+" → "+slots+"）");
        }
    }
    private Object resolveAccess(Endpoint endpoint)throws ReflectiveOperationException {
        return remoteStock?access.resolveRemote(endpoint):access.resolve(endpoint);
    }
    private boolean passiveScope(Object inventory,Endpoint endpoint)throws ReflectiveOperationException {
        return remoteStock?access.passiveRemoteScope(inventory,endpoint):access.passiveScope(inventory,endpoint);
    }
    private static final class BindingStructure {
        final Object inventory;
        final int limit;
        BindingStructure(Object inventory,int limit){this.inventory=inventory;this.limit=limit;}
    }
    private BindingStructure bindingStructure(Endpoint endpoint)throws ReflectiveOperationException {
        begin();check(endpoint);
        if(!layoutOnly||!endpoint(endpoint)){throw failure("绑定容量需要明确的物品槽");}
        Object inventory=resolveStation(endpoint);
        int size=access.size(inventory),limit=access.structuralLimit(inventory);
        if(size<1||size>MAX_SLOTS||endpoint.slot>=size||endpoint.inventorySlots>0&&endpoint.inventorySlots!=size
                ||limit<1){throw failure("绑定槽容量、访问面或物理对象变化");}
        Endpoint anchor=endpoint.inventorySlot(size,0,endpoint.side);
        Map<Integer,List<Integer>> sides=sideTables(anchor,inventory);
        if(!sides.getOrDefault(endpoint.side,Collections.emptyList()).contains(endpoint.slot)
                ||resolveAccess(endpoint)!=inventory||access.size(inventory)!=size
                ||access.structuralLimit(inventory)!=limit||!sides.equals(sideTables(anchor,inventory))
                ||resolveAccess(endpoint)!=inventory||access.size(inventory)!=size
                ||access.structuralLimit(inventory)!=limit||!passiveScope(inventory,endpoint)){
            throw failure("绑定槽容量、访问面或物理对象变化");
        }
        budget();return new BindingStructure(inventory,limit);
    }
    /** 未读取物品内容的布局；没有空栈、数量或容量字段。 */
    public static final class Structure {
        public final List<Endpoint> endpoints;
        public final List<Integer> accessible;
        public final Map<Integer,List<Integer>> sides;
        private Structure(List<Endpoint> endpoints,Map<Integer,List<Integer>> sides){
            this.endpoints=Collections.unmodifiableList(new ArrayList<Endpoint>(endpoints));
            Map<Integer,List<Integer>> copied=new LinkedHashMap<Integer,List<Integer>>();
            java.util.Set<Integer> union=new java.util.TreeSet<Integer>();
            for(Map.Entry<Integer,List<Integer>> entry:sides.entrySet()){
                List<Integer> slots=Collections.unmodifiableList(new ArrayList<Integer>(entry.getValue()));
                copied.put(entry.getKey(),slots);union.addAll(slots);
            }
            this.sides=Collections.unmodifiableMap(copied);accessible=Collections.unmodifiableList(new ArrayList<Integer>(union));
        }
    }
    private Structure captureStructure(Endpoint discovery)throws ReflectiveOperationException {
        begin();check(discovery);
        if(!layoutOnly||!endpoint(discovery)||discovery.slot!=0){throw failure("布局配置须使用物理容器锚点");}
        Object tile=null;Endpoint accepted=null;ReflectiveOperationException unavailable=null;
        for(int side=0;side<=5;side++){
            Endpoint candidate=Endpoint.block(discovery.worldKey,discovery.dimension,discovery.x,discovery.y,discovery.z,ADAPTER,VERSION,0,side);
            try{tile=resolveStation(candidate);accepted=candidate;break;}
            catch(ReflectiveOperationException denied){unavailable=denied;budget();}
        }
        if(tile==null){throw failure("所有正规布局访问面均不可用："+(unavailable==null?"未找到库存":unavailable.getMessage()));}
        int count=access.size(tile);budget();
        if(count<1||count>MAX_SLOTS||discovery.inventorySlots>0&&discovery.inventorySlots!=count){throw failure("布局配置超出1..4096槽或已改变");}
        Endpoint anchor=discovery.inventorySlot(count,0,access.sided(tile)?accepted.side:-1);
        Map<Integer,List<Integer>> first=sideTables(anchor,tile);
        if(!first.equals(sideTables(anchor,tile))||resolveAccess(anchor)!=tile||access.size(tile)!=count||!passiveScope(tile,anchor)){
            throw failure("布局配置期间访问面、权限或物理对象变化");
        }
        int side;try{side=AutomaticInventorySides.choose(first);}catch(IllegalArgumentException absent){throw failure(absent.getMessage());}
        Endpoint selected=discovery.inventorySlot(count,0,side);
        if(!first.equals(sideTables(anchor,tile))||resolveAccess(selected)!=tile||access.size(tile)!=count||!passiveScope(tile,selected)){
            throw failure("布局终读期间访问面、权限或物理对象变化");
        }
        List<Endpoint> endpoints=new ArrayList<Endpoint>();
        for(int slot=0;slot<count;slot++){endpoints.add(selected.inventorySlot(count,slot,side));}
        budget();return new Structure(endpoints,first);
    }
    private Structure captureDoubleChest(Endpoint anchor)throws ReflectiveOperationException{
        begin();check(anchor);Object inventory=resolveAccess(anchor);
        if(!layoutOnly||access.size(inventory)!=54){throw failure("双箱槽数改变");}
        Map<Integer,List<Integer>> sides=sideTables(anchor,inventory);
        if(resolveAccess(anchor)!=inventory||!passiveScope(inventory,anchor)){throw failure("双箱结构检查期间连接改变");}
        List<Endpoint> rows=new ArrayList<Endpoint>();
        for(int i=0;i<54;i++){rows.add(anchor.inventorySlot(54,i,-1));}
        return new Structure(rows,sides);
    }
    private void requireContents()throws ReflectiveOperationException {if(layoutOnly){throw failure("布局配置端口不能读取物品、打开容器或执行搬运");}}
    public static boolean endpoint(Endpoint e){return e!=null&&e.playerUuid==null&&ADAPTER.equals(e.adapter)&&e.adapterVersion==VERSION;}
    /** 仅在真实GT入槽setter由BaseMetaTileEntity实现时，预先应用原生统一规则到隔离副本。 */
    static Object unifyFeedCopy(Object inventory,Object copy,Class<?> stackType)throws ReflectiveOperationException {
        if(inventory==null||copy==null||copy.getClass()!=stackType){throw failure("GT投料预览缺少隔离原生栈");}
        ClassLoader loader=inventory.getClass().getClassLoader();
        if(loader==null){return copy;}
        Class<?> base;
        try{base=Class.forName("gregtech.api.metatileentity.BaseMetaTileEntity",false,loader);}
        catch(ClassNotFoundException absent){return copy;}
        if(!base.isInstance(inventory)){return copy;}
        Method setter=null;
        for(String name:new String[]{"setInventorySlotContents","func_70299_a"}){
            try{setter=inventory.getClass().getMethod(name,int.class,stackType);break;}
            catch(NoSuchMethodException absent){/* 按精确发行的另一方法名继续解析。 */}
        }
        if(setter==null||setter.getDeclaringClass()!=base){throw failure("GT输入setter覆写无法安全预览统一规则");}
        Field countField=findField(copy,"stackSize","field_77994_a");
        int count=integer(countField.get(copy));
        Class<?> unificator=Class.forName("gregtech.api.util.GTOreDictUnificator",false,loader);
        Method normalize=unificator.getMethod("setStack",boolean.class,stackType);
        Object result=normalize.invoke(null,true,copy);
        if(result!=copy||copy.getClass()!=stackType||integer(countField.get(copy))!=count){
            throw failure("GT统一器未原地保留投料数量");
        }
        return copy;
    }
    public static final class Layout {
        public final List<TaskRuntime.Slot> slots;
        public final List<Integer> accessible;
        public final Map<Integer,List<Integer>> sides;
        final boolean projected;
        private Layout(List<TaskRuntime.Slot> slots,int[] visible,boolean projected){this(slots,visible,Collections.<Integer,List<Integer>>emptyMap(),projected);}
        private Layout(List<TaskRuntime.Slot> slots,int[] visible,Map<Integer,List<Integer>> sides,boolean projected){
            this.projected=projected;
            this.sides=Collections.unmodifiableMap(new LinkedHashMap<Integer,List<Integer>>(sides));
            this.slots=Collections.unmodifiableList(slots);List<Integer> values=new ArrayList<Integer>();for(int slot:visible){values.add(slot);}accessible=Collections.unmodifiableList(values);
        }
    }
    private Object resolveStation(Endpoint endpoint)throws ReflectiveOperationException {
        Object tile=resolveAccess(endpoint);
        // 控制器从属方块连槽数都会委托远端。压缩抽屉各档共享总量，不能逐格盘点。
        if(tile!=null&&PROJECTED_INVENTORY.get(tile.getClass())&&DeepStorageSlot.unsupportedDrawer(tile)){
            throw new InventoryLogisticsAdapter.ProjectedSourceException();
        }
        return tile;
    }
    public Object validateStation(Endpoint endpoint)throws ReflectiveOperationException {requireContents();begin();check(endpoint);Object result=resolveStation(endpoint);budget();return result;}
    /** 原生开窗只钉对象与允许面，不沿用玩家射线命中面作为访问许可。 */
    public Object validateAutomaticStation(Endpoint discovery)throws ReflectiveOperationException {
        requireContents();begin();check(discovery);if(discovery.slot!=0){throw failure("自动库存预核需要整机锚点");}
        ReflectiveOperationException last=null;
        for(int side=0;side<=5;side++){
            Endpoint candidate=Endpoint.block(discovery.worldKey,discovery.dimension,discovery.x,discovery.y,discovery.z,ADAPTER,VERSION,0,side);
            Object tile;
            try{tile=resolveStation(candidate);}catch(ReflectiveOperationException denied){last=denied;budget();continue;}
            if(resolveAccess(candidate)!=tile||!passiveScope(tile,candidate)){throw failure("自动库存预核物理对象或权限变化");}
            budget();return tile;
        }
        throw failure("没有允许的正规库存访问面："+(last==null?"未找到库存":last.getMessage()));
    }
    public List<TaskRuntime.Slot> readAll(Endpoint anchor)throws ReflectiveOperationException {
        return capture(anchor).slots;
    }
    public List<org.betterautosteve.task.WorkbenchTransaction.Stack> readPlayer(Endpoint anchor)throws ReflectiveOperationException {
        begin();
        Frame player=frame(anchor);
        if(anchor.playerUuid==null||player.values.size()!=36||!matches(player,-1,null)){
            throw failure("玩家背包或完整槽布局已变化");
        }
        List<org.betterautosteve.task.WorkbenchTransaction.Stack> result=new ArrayList<>();
        for(Value value:player.values){
            result.add(new org.betterautosteve.task.WorkbenchTransaction.Stack(value.item,value.count,value.stackLimit,value.slotLimit));
        }
        budget();
        return Collections.unmodifiableList(result);
    }
    public FrameRead beginFrameRead(Endpoint endpoint)throws ReflectiveOperationException {
        requireContents();check(endpoint);
        // 远端盘点仍服从每片 2ms 的时限，轻量槽不再固定每 32 次操作等待下一刻。
        return new FrameRead(endpoint,remoteStock?256:32);
    }
    long frameReadNanoTime(){return access.nanoTime();}
    /** 仅用于写前分片观察。片间自然变化可触发同刻完整重读，片内回调改物必须拒绝。 */
    final class BackpackFence {
        private final Endpoint endpoint;
        private final Object inventory;
        private final Object[] array,guards=new Object[36];
        private Object[] raw;
        BackpackFence(Endpoint endpoint)throws ReflectiveOperationException {
            requireContents();check(endpoint);
            if(endpoint.playerUuid==null||Thread.currentThread()!=owner){throw failure("主背包观察上下文无效");}
            this.endpoint=endpoint;
            inventory=resolveAccess(endpoint);
            Object contents=access.playerArray(inventory);
            if(!(contents instanceof Object[])||((Object[])contents).length<36){throw failure("主背包原数组无效");}
            array=(Object[])contents;
            freezeCurrent();
        }
        private void freezeCurrent()throws ReflectiveOperationException {
            raw=Arrays.copyOf(array,36);
            for(int slot=0;slot<36;slot++){guards[slot]=access.freeze(raw[slot]);}
        }
        private boolean current()throws ReflectiveOperationException {
            if(Thread.currentThread()!=owner||!passiveScope(inventory,endpoint)||access.playerArray(inventory)!=array){
                throw failure("主背包权限、上下文或原数组变化");
            }
            if(!access.playerSlotsSame(inventory,array,raw)){return false;}
            for(Object guard:guards){if(!access.stable(guard)){return false;}}
            return true;
        }
        boolean refresh()throws ReflectiveOperationException {
            if(current()){return false;}
            freezeCurrent();return true;
        }
        void verify()throws ReflectiveOperationException {
            if(!current()){throw failure("同刻读取回调改变主背包");}
        }
    }
    /** 仅流体联合读取的主背包提高工作单元，普通端点不扩大预算。 */
    FrameRead beginFluidBackpackFrameRead(Endpoint endpoint)throws ReflectiveOperationException {
        requireContents();check(endpoint);if(endpoint.playerUuid==null){throw failure("流体快读仅允许主背包");}
        return new FrameRead(endpoint,256);
    }
    // 仅在分片入口重认证跨刻位移。必须命中原库存，回调结束和发布前仍只允许被动检查。
    private boolean resumeScope(Object inventory,Endpoint endpoint)throws ReflectiveOperationException {
        if(endpoint.playerUuid==null&&access.moved()&&resolveStation(endpoint)!=inventory){return false;}
        return passiveScope(inventory,endpoint);
    }
    /** 完整端点观察可跨tick推进，任何失效永久撤销本次读取。 */
    public final class FrameRead {
        private final Endpoint endpoint;
        private Object inventory,virtualOwner,playerArray,currentRaw;
        private int size,limit,virtual,phase,index,polls,operationBudget;
        private int[] accessible;
        private Object[] raw,guards,finalGuards;
        private Value[] values;
        private boolean failed,discarded,complete,sourceSearch;
        private int[] snapshotPolls;
        private Frame result;
        private FrameRead(Endpoint endpoint,int operationBudget){this.endpoint=endpoint;this.operationBudget=operationBudget;}
        public void discard(){discarded=true;}
        public Boolean poll()throws ReflectiveOperationException {
            return pollUntil(access.nanoTime()+2000000L);
        }
        Boolean pollUntil(long deadline)throws ReflectiveOperationException {
            if(Thread.currentThread()!=owner||failed||discarded||complete){throw failure("本次分片库存观察已结束");}
            if(++polls>8*MAX_SLOTS+256){failed=true;throw failure("分片库存读取超过结构步骤上限");}
            int operations=0;
            try{
                if(inventory!=null&&!resumeScope(inventory,endpoint)){throw failure("分片库存上下文或权限变化");}
                while(operations<operationBudget){
                    if(operations>0&&access.nanoTime()>=deadline){break;}
                    switch(phase){
                        case 0:inventory=resolveStation(endpoint);phase++;break;
                        case 1:
                            size=access.size(inventory);limit=access.limit(inventory);
                            if(sourceSearch){checkStorageLayout(endpoint,inventory,size);}
                            if(size<1||size>MAX_SLOTS||endpoint.slot>=size||endpoint.inventorySlots>0&&endpoint.inventorySlots!=size
                                    ||limit<1||endpoint.playerUuid!=null&&(size!=36||limit>64)){throw failure("分片库存布局或容量超出边界");}
                            raw=new Object[size];guards=new Object[size];finalGuards=new Object[size];values=new Value[size];
                            if(sourceSearch){snapshotPolls=new int[size];}phase++;break;
                        case 2:
                            virtual=access.virtualSlot(inventory);virtualOwner=virtual<0?inventory:access.virtualOwner(inventory);
                            accessible=physicalSlots(inventory,endpoint.side,size);
                            if(endpoint.playerUuid!=null){playerArray=access.playerArray(inventory);}
                            phase++;break;
                        case 3:
                            raw[index]=access.stack(inventory,index);guards[index]=access.freeze(raw[index]);
                            if(sourceSearch){snapshotPolls[index]=polls;}
                            if(++index==size){index=0;phase=sourceSearch?10:4;}break;
                        case 4:
                            values[index]=index==virtual?access.describeVirtual(raw[index],limit):access.describe(raw[index],limit);
                            if(!access.stable(guards[index])){throw failure("分片库存物品描述改变原栈");}
                            if(++index==size){index=0;phase++;}break;
                        case 5:
                            if(endpoint.playerUuid==null&&!passiveScope(inventory,endpoint)){throw failure("分片库存上下文或权限变化");}
                            if(resolveAccess(endpoint)!=inventory||access.size(inventory)!=size||access.limit(inventory)!=limit
                                    ||access.virtualSlot(inventory)!=virtual||virtualOwner!=(virtual<0?inventory:access.virtualOwner(inventory))
                                    ||!Arrays.equals(accessible,physicalSlots(inventory,endpoint.side,size))){throw failure("分片库存权限、布局或访问面变化");}
                            phase++;break;
                        case 6:
                            currentRaw=access.stack(inventory,index);finalGuards[index]=access.freeze(currentRaw);
                            phase=9;break;
                        case 9:
                            Value actual=index==virtual?access.describeVirtual(currentRaw,limit):access.describe(currentRaw,limit);
                            if(!access.stable(finalGuards[index])){throw failure("分片库存终读回调改变原栈");}
                            if(!values[index].equals(actual)){
                                throw failure("分片库存终读完整语义变化");
                            }
                            // 主背包直接进入完整数组及双份栈守卫终检，不再为同一遍守卫额外等待。
                            phase=6;if(++index==size){index=0;phase=endpoint.playerUuid==null?7:8;}break;
                        case 7:
                            requireGuard(guards[index]);requireGuard(finalGuards[index]);
                            if(++index==size){index=0;phase++;}break;
                        case 8:
                            fence();result=new Frame(endpoint,inventory,raw,guards,Arrays.asList(values),limit,accessible,virtualOwner);
                            if(endpoint.playerUuid==null){
                                // 通用机器可能返回副本且没有正规原数组；发布当tick完整读回封住空槽晚插入。
                                begin();Frame finalFrame=frame(endpoint);
                                if(!sameFrame(result,finalFrame,-1,null)){
                                    throw failure("分片机器发布前完整内容或权限变化");
                                }
                                if(!stableFrames(result,-1,finalFrame,-1)){throw failure("分片机器发布前完整内容或权限变化");}
                                result=finalFrame;
                            }
                            complete=true;return Boolean.TRUE;
                        case 10:
                            // 跨刻阶段只冻结原生字段。物品描述集中到原有的同刻发布核验，回调改动其它槽也必须硬失败。
                            if(!passiveScope(inventory,endpoint)){throw failure("分片库存上下文或权限变化");}
                            begin();Frame verified=frame(endpoint,true);
                            if(verified.inventory!=inventory||verified.virtualOwner!=virtualOwner||verified.values.size()!=size
                                    ||verified.limit!=limit||!Arrays.equals(verified.accessible,accessible)){
                                throw failure("来源仓储发布前物理对象、布局或访问面变化");
                            }
                            boolean changed=false;
                            for(int i=0;i<size;i++){
                                if(!DeepStorageSlot.samePosition(raw[i],verified.raw[i])){throw failure("深储物理来源在分片期间变化");}
                                if(access.stable(guards[i])&&access.sameFrozenContents(guards[i],verified.guards[i])){continue;}
                                if(i==virtual||snapshotPolls[i]==polls){throw failure("来源仓储同刻读取或虚拟槽发生变化");}
                                changed=true;
                            }
                            if(changed){throw new SourceContentChangedException();}
                            result=verified;complete=true;return Boolean.TRUE;
                        default:throw failure("分片库存读取阶段无效");
                    }
                    operations++;
                }
                if(endpoint.playerUuid==null&&!passiveScope(inventory,endpoint)){throw failure("分片库存上下文或权限变化");}
                return null;
            }catch(ReflectiveOperationException|RuntimeException|LinkageError error){failed=true;throw error;}
        }
        Frame completedFrame()throws ReflectiveOperationException {
            if(Thread.currentThread()!=owner||!complete||failed||discarded){throw failure("分片库存尚无完整观察");}
            if(sourceSearch){
                if(!passiveScope(result.inventory,endpoint)){throw failure("来源仓储发布权限改变");}
                for(Object guard:result.guards){requireGuard(guard);}
            }else{fence();}
            return result;
        }
        private void fence()throws ReflectiveOperationException {
            if(!passiveScope(inventory,endpoint)||endpoint.playerUuid!=null&&!access.playerSlotsSame(inventory,playerArray,raw)){throw failure("分片库存最终上下文、数组或槽位变化");}
            for(int slot=0;slot<size;slot++){requireGuard(guards[slot]);requireGuard(finalGuards[slot]);}
            if(endpoint.playerUuid!=null&&!access.playerSlotsSame(inventory,playerArray,raw)){throw failure("分片主背包最后数组变化");}
        }
        private void requireGuard(Object guard)throws ReflectiveOperationException {
            if(access.stable(guard)){return;}
            throw failure("分片库存回调改变原始物品");
        }
    }
    public static final class InaccessibleStockSideException extends ReflectiveOperationException {
        private static final long serialVersionUID=1L;
        InaccessibleStockSideException(){super("来源仓储的已选槽或访问面已变化");}
    }
    static final class SourceContentChangedException extends ReflectiveOperationException {
        private static final long serialVersionUID=1L;
        SourceContentChangedException(){super("跨刻仓储物品已变化，需要重新观察");}
    }
    private boolean onlySourceContentChanged(Frame first,Frame last)throws ReflectiveOperationException {
        if(first.inventory!=last.inventory||first.virtualOwner!=last.virtualOwner||first.limit!=last.limit
                ||!Arrays.equals(first.accessible,last.accessible)||first.values.size()!=last.values.size()){return false;}
        boolean changed=false;
        for(int i=0;i<first.values.size();i++){
            Value a=first.values.get(i),b=last.values.get(i);
            if(!DeepStorageSlot.samePosition(first.raw[i],last.raw[i])){return false;}
            if(!a.equals(b)){
                if(a.virtualIdentity!=null||b.virtualIdentity!=null||access.sameFrozenContents(first.guards[i],last.guards[i])){return false;}
                changed=true;
            }
        }
        return changed;
    }
    LayoutRead beginSourceLayoutRead(Endpoint anchor)throws ReflectiveOperationException {
        LayoutRead result=beginLayoutRead(anchor);result.read.sourceSearch=true;return result;
    }
    CraftStockRead beginCraftStockRead(List<TaskRuntime.Slot> observed)throws ReflectiveOperationException {
        return new CraftStockRead(observed);
    }

    /** 分片核已配置且实际看到的来源槽。这里只证明取出资格，真实搬运仍独立核对双端。 */
    final class CraftStockRead {
        private final Endpoint anchor;
        private final List<TaskRuntime.Slot> observed;
        private final List<TaskRuntime.Slot> permitted=new ArrayList<>();
        private final Map<String,Object> proofs=new LinkedHashMap<>();
        private final Map<String,GenericFluidTransfer.Contents> carriers=new LinkedHashMap<>();
        private FrameRead read;
        private Frame first;
        private int cursor;

        private CraftStockRead(List<TaskRuntime.Slot> observed)throws ReflectiveOperationException {
            this.observed=new ArrayList<>(observed);
            Endpoint slot=observed.get(0).endpoint;
            if(slot.inventorySlots==0){
                if(observed.size()!=1){throw failure("未声明布局的合成仓储必须逐端点核验");}
                anchor=slot;
                return;
            }
            anchor=slot.inventorySlot(slot.inventorySlots,0,slot.side);
            boolean[] seen=new boolean[anchor.inventorySlots];
            for(TaskRuntime.Slot row:observed){
                Endpoint endpoint=row.endpoint;
                if(!endpoint(endpoint)||endpoint.slot>=seen.length
                        ||!anchor.inventorySlot(anchor.inventorySlots,endpoint.slot,anchor.side).sameInventorySlot(endpoint)
                        ||anchor.side!=endpoint.side||seen[endpoint.slot]||row.count<1){
                    throw failure("合成库存来源槽或访问面重复或不一致");
                }
                seen[endpoint.slot]=true;
            }
        }

        boolean sameRows(List<TaskRuntime.Slot> rows){
            if(observed.size()!=rows.size()){return false;}
            for(int i=0;i<rows.size();i++){
                TaskRuntime.Slot a=observed.get(i),b=rows.get(i);
                if(a!=b&&(!a.endpoint.sameInventorySlot(b.endpoint)||a.endpoint.side!=b.endpoint.side
                        ||!a.endpoint.stockSlotId().equals(b.endpoint.stockSlotId())
                        ||!new Value(a.item,a.count,a.stackLimit,a.slotLimit).equals(new Value(b.item,b.count,b.stackLimit,b.slotLimit)))){
                    return false;
                }
            }
            return true;
        }

        void discard(){if(read!=null){read.discard();read=null;}}

        List<TaskRuntime.Slot> poll(Map<String,Object> samples,java.util.Set<String> wanted,GenericFluidTransfer fluids,
                Map<String,GenericFluidTransfer.Contents> contents)throws ReflectiveOperationException {
            begin();
            if(first==null){
                first=readFrame();
                if(first==null){return null;}
                if(access.projectedInventory(first.inventory)){throw new InventoryLogisticsAdapter.ProjectedSourceException();}
                boolean[] visible=new boolean[first.values.size()];
                for(int slot:first.accessible){visible[slot]=true;}
                for(TaskRuntime.Slot row:observed){
                    int slot=row.endpoint.slot;
                    if(!visible[slot]){throw new InaccessibleStockSideException();}
                    if(!DeepStorageSlot.matchesSource(row.endpoint,first.raw[slot])
                            ||!first.values.get(slot).equals(new Value(row.item,row.count,row.stackLimit,row.slotLimit))){
                        throw new InventoryLogisticsAdapter.CandidateChangedException();
                    }
                }
                if(!passiveScope(first.inventory,anchor)){throw failure("合成备料来源上下文或权限变化");}
            }else if(cursor<observed.size()&&!resumeScope(first.inventory,anchor)){
                throw failure("合成备料来源上下文或权限变化");
            }
            long deadline=access.nanoTime()+2000000L;
            for(int examined=0;cursor<observed.size();examined++){
                if(examined>=16||examined>0&&access.nanoTime()>=deadline){return null;}
                TaskRuntime.Slot row=observed.get(cursor++);
                int slot=row.endpoint.slot;
                Object current=access.stack(first.inventory,slot),currentGuard=access.freeze(current);
                if(!DeepStorageSlot.samePosition(first.raw[slot],current)||!access.sameFrozenContents(first.guards[slot],currentGuard)){
                    throw new InventoryLogisticsAdapter.CandidateChangedException();
                }
                Object subject=copy(current,1,first.values.get(slot)),guard=access.freeze(subject);
                boolean allowed=access.extractAllowed(first.inventory,row.endpoint,subject);
                if(!stable(guard)||!stable(currentGuard)){throw failure("合成备料许可回调改变原栈或隔离副本");}
                if(allowed){
                    permitted.add(row);
                    if(fluids!=null){
                        GenericFluidTransfer.Contents fact=fluids.inspectContents(subject);
                        if(!stable(guard)||!stable(currentGuard)){throw failure("流体查询回调改变仓储原栈或隔离副本");}
                        if(fact!=null){fact.record(carriers,row.item);}
                    }
                    if(samples!=null&&samples.size()+proofs.size()<32&&!samples.containsKey(row.item)
                            &&!proofs.containsKey(row.item)&&WorkbenchTransaction.matchesIngredient(wanted,row.item)){
                        proofs.put(row.item,copy(current,1,first.values.get(slot)));
                    }
                }
                if(!passiveScope(first.inventory,anchor)){throw failure("合成备料来源上下文或权限变化");}
            }
            Frame after=readFrame();
            if(after==null){return null;}
            if(!sameFrame(first,after,-1,null)||!stableFrames(first,-1,after,-1)){
                throw failure("合成备料许可核对期间来源内容或访问面变化");
            }
            budget();
            if(samples!=null){samples.putAll(proofs);}
            if(contents!=null){carriers.forEach((item,fact)->fact.record(contents,item));}
            return Collections.unmodifiableList(permitted);
        }

        private Frame readFrame()throws ReflectiveOperationException {
            if(anchor.inventorySlots>0&&anchor.inventorySlots<=64){return frame(anchor,true);}
            if(read==null){read=beginFrameRead(anchor);read.sourceSearch=true;}
            if(read.poll()==null){return null;}
            Frame frame=read.completedFrame();
            read=null;
            return frame;
        }
    }
    public LayoutRead beginLayoutRead(Endpoint anchor)throws ReflectiveOperationException {
        check(anchor);if(anchor.slot!=0){throw failure("分片完整库存必须使用0号锚点");}return new LayoutRead(anchor);
    }
    public final class LayoutRead {
        private final Endpoint anchor;private FrameRead read;private Frame first;private boolean ended;
        private LayoutRead(Endpoint anchor)throws ReflectiveOperationException {this.anchor=anchor;read=beginFrameRead(anchor);}
        public void discard(){ended=true;read.discard();}
        public Layout poll()throws ReflectiveOperationException {
            if(ended){throw failure("分片完整库存已结束");}
            try{
                while(true){
                    if(read.poll()==null){return null;}Frame next=read.completedFrame();
                    if(first==null){boolean source=read.sourceSearch;first=next;read=beginFrameRead(anchor);read.sourceSearch=source;continue;}
                    if(!sameFrame(first,next,-1,null)){
                        if(read.sourceSearch&&read.polls>1&&onlySourceContentChanged(first,next)){throw new SourceContentChangedException();}
                        throw failure("分片完整库存两次观察变化");
                    }
                    if(!stableFrames(first,-1,next,-1)){throw failure("分片完整库存回调改变现场");}
                    List<TaskRuntime.Slot> slots=new ArrayList<TaskRuntime.Slot>();
                    for(int i=0;i<next.values.size();i++){
                        Endpoint endpoint=anchor.playerUuid==null?anchor.inventorySlot(next.values.size(),i,anchor.side)
                                :Endpoint.player(anchor.worldKey,anchor.dimension,anchor.playerUuid,anchor.adapter,anchor.adapterVersion,i);
                        slots.add(next.values.get(i).slot(DeepStorageSlot.observed(endpoint,next.raw[i])));
                    }
                    ended=true;return new Layout(slots,next.accessible,access.projectedInventory(next.inventory));
                }
            }catch(InvalidStorageException invalid){
                discard();
                if(first!=null||read.inventory!=null&&read.phase>1){throw new ReflectiveOperationException("分片读取期间库存站点变化",invalid);}
                throw invalid;
            }catch(ReflectiveOperationException|RuntimeException|LinkageError error){discard();throw error;}
        }
    }
    public SlotRead beginSlotRead(Endpoint endpoint)throws ReflectiveOperationException {check(endpoint);return new SlotRead(endpoint);}
    public final class SlotRead {
        private final Endpoint endpoint;private final LayoutRead read;
        private SlotRead(Endpoint endpoint)throws ReflectiveOperationException {
            this.endpoint=endpoint;Endpoint anchor=endpoint.playerUuid==null?endpoint.inventorySlot(endpoint.inventorySlots,0,endpoint.side)
                    :Endpoint.player(endpoint.worldKey,endpoint.dimension,endpoint.playerUuid,endpoint.adapter,endpoint.adapterVersion,0);
            read=beginLayoutRead(anchor);
        }
        public void discard(){read.discard();}
        public TaskRuntime.Slot poll()throws ReflectiveOperationException {
            Layout layout=read.poll();if(layout==null){return null;}
            if(!layout.accessible.contains(endpoint.slot)){throw failure("分片物品槽未获正规访问许可");}
            return layout.slots.get(endpoint.slot);
        }
    }
    public BackpackRead beginBackpackRead(Endpoint anchor)throws ReflectiveOperationException {
        if(anchor==null||anchor.playerUuid==null||anchor.slot!=0){throw failure("分片背包必须锚定本人完整主背包");}return new BackpackRead(anchor);
    }
    public final class BackpackRead {
        private final LayoutRead read;
        private BackpackRead(Endpoint anchor)throws ReflectiveOperationException {read=beginLayoutRead(anchor);}
        public void discard(){read.discard();}
        public List<org.betterautosteve.task.WorkbenchTransaction.Stack> poll()throws ReflectiveOperationException {
            Layout layout=read.poll();if(layout==null){return null;}
            List<org.betterautosteve.task.WorkbenchTransaction.Stack> stacks=new ArrayList<org.betterautosteve.task.WorkbenchTransaction.Stack>();
            for(TaskRuntime.Slot slot:layout.slots){stacks.add(new org.betterautosteve.task.WorkbenchTransaction.Stack(slot.item,slot.count,slot.stackLimit,slot.slotLimit));}
            return Collections.unmodifiableList(stacks);
        }
    }
    /** 目标现货的纯读任务分片推进；搬运前检查仍使用原同步端口。 */
    public PlayerRead beginPlayerRead(Endpoint anchor)throws ReflectiveOperationException {
        requireContents();check(anchor);
        if(anchor.playerUuid==null||anchor.slot!=0){throw failure("分片读取必须锚定本人完整主背包");}
        return new PlayerRead(anchor,2,4,false);
    }
    /** 电路只操作虚拟槽。核实同刻主背包原数组及布局，物品描述由调用方对隔离副本分片完成。 */
    int verifyPlayerLayout(Endpoint anchor,Object inventory,Object array,Object[] raw)throws ReflectiveOperationException {
        requireContents();check(anchor);
        if(Thread.currentThread()!=owner||anchor.playerUuid==null||anchor.slot!=0||raw.length!=36
                ||resolveAccess(anchor)!=inventory||access.playerArray(inventory)!=array||access.size(inventory)!=36){
            throw failure("虚拟电路主背包身份或布局变化");
        }
        int limit=access.limit(inventory);
        if(limit<1||limit>64||access.virtualSlot(inventory)!=-1||physicalSlots(inventory,-1,36).length!=36){
            throw failure("虚拟电路主背包容量或槽位无效");
        }
        for(int slot=0;slot<36;slot++){
            if(access.stack(inventory,slot)!=raw[slot]){throw failure("虚拟电路主背包接口与原数组不一致");}
        }
        if(!passiveScope(inventory,anchor)||!access.playerSlotsSame(inventory,array,raw)){
            throw failure("虚拟电路主背包核对期间权限或物品变化");
        }
        return limit;
    }
    /** 任务规划复用一遍完整双读；执行前仍由物品或流体事务重新授权。 */
    public PlayerRead beginBackpackSearch(Endpoint anchor)throws ReflectiveOperationException {
        requireContents();check(anchor);
        if(anchor.playerUuid==null||anchor.slot!=0){throw failure("检索必须锚定本人完整主背包");}
        return new PlayerRead(anchor,1,32,true);
    }
    public static final class BackpackChangedException extends ReflectiveOperationException {
        private static final long serialVersionUID=1L;
        public final int slot;
        public final String item;
        public BackpackChangedException(){this(-1,null);}
        public BackpackChangedException(int slot,String identity){
            super("主背包内容已变化，需要重新检索");
            this.slot=slot;this.item=diagnosticItem(identity);
        }
        // 仅取已有观察里的注册名和元数据。失效后不能再调物品接口，也不向日志暴露标签。
        private static String diagnosticItem(String identity){
            if(identity==null){return "unknown";}
            int sep=identity.indexOf(':');
            if(sep<1||sep>4){return "unknown";}
            int start=sep+1,end;
            try{end=start+Integer.parseInt(identity.substring(0,sep));}
            catch(NumberFormatException ignored){return "unknown";}
            if(end<=start||end-start>120||end>=identity.length()||identity.charAt(end)!=':'){return "unknown";}
            int tag=identity.indexOf(':',end+1);
            if(tag<=end+1||tag-end>12){return "unknown";}
            String name=identity.substring(start,end),damage=identity.substring(end+1,tag);
            return name.matches("[a-zA-Z0-9_./|:-]+")&&damage.matches("-?[0-9]{1,10}")?name+"@"+damage:"unknown";
        }
    }
    public static final class FreshReadBudgetException extends ReflectiveOperationException {
        private static final long serialVersionUID=1L;
        FreshReadBudgetException(){super("主背包同刻重查耗时超限");}
    }
    public final class PlayerRead {
        private long freshStarted;
        void checkFreshBudget()throws FreshReadBudgetException {
            // 备用读取共用一次 40 ms 预算。每片结束检查，不打断正在执行的模组回调。
            if(access.nanoTime()-freshStarted>=40_000_000L){discard();throw new FreshReadBudgetException();}
        }
        private final Endpoint anchor;
        private final int passes,workLimit;
        private final boolean search;
        private Object inventory,array;
        private int limit,pass,phase,index,polls;
        private int[] accessible;
        private Object[] raw=new Object[36],guards=new Object[36],lastGuards=new Object[36];
        private Value[] values=new Value[36],baseline;
        private boolean failed,discarded,complete;
        private PlayerRead(Endpoint anchor,int passes,int workLimit,boolean search){
            this.anchor=anchor;this.passes=passes;this.workLimit=workLimit;this.search=search;
        }
        public void discard(){discarded=true;}
        Frame completedFrame()throws ReflectiveOperationException {
            if(Thread.currentThread()!=owner||!complete||failed||discarded){throw failure("分片背包尚无完整观察");}
            fence();
            return new Frame(anchor,inventory,raw,guards,Arrays.asList(values),limit,accessible,inventory);
        }
        GenericInventoryPort searchPort(){return GenericInventoryPort.this;}
        Frame searchFrame(Endpoint source)throws ReflectiveOperationException {
            if(source==null||!anchor.physicalInventoryId().equals(source.physicalInventoryId())||source.side!=anchor.side
                    ||!anchor.adapter.equals(source.adapter)||source.adapterVersion!=anchor.adapterVersion||source.slot<0||source.slot>=36){
                throw failure("候选槽不属于当前背包检索");
            }
            requireSearchCurrent();
            return new Frame(source,inventory,raw,guards,Arrays.asList(values),limit,accessible,inventory);
        }
        public void requireSearchCurrent()throws ReflectiveOperationException {
            if(!search||!complete||failed||discarded||Thread.currentThread()!=owner){throw failure("背包检索尚不可复用");}
            fence();
        }
        /** 只读预检跨刻失效后，用全新观察在当前服务端刻内完成双读。每槽最多两次读取和两次描述。 */
        public List<WorkbenchTransaction.Stack> pollFresh()throws ReflectiveOperationException {
            if(!search||polls!=0){throw failure("必须从新的主背包检索开始复核");}
            freshStarted=access.nanoTime();
            // 每片至少推进一个工作单元，另含首读、复核布局和终检。
            for(int slice=0;slice<36*4+3;slice++){
                List<WorkbenchTransaction.Stack> observed=poll();
                checkFreshBudget();
                if(observed!=null){return observed;}
            }
            discard();
            throw failure("主背包即时复核超过有限步骤");
        }
        /** null仅代表仍在读取；任何失效会永久撤销此观察，绝不发布半套背包。 */
        public List<org.betterautosteve.task.WorkbenchTransaction.Stack> poll()throws ReflectiveOperationException {
            if(Thread.currentThread()!=owner){throw new IllegalStateException("分片背包只能由原服务端线程读取");}
            if(failed||discarded||complete){throw failure("本次分片背包观察已结束");}
            if(++polls>512){failed=true;throw failure("分片背包读取超过有限步骤");}
            long slice=access.nanoTime();int work=0;
            try{
                // 每片先核原上下文；跨tick期间的权限变化不能等到发布才发现。
                if(inventory!=null&&!passiveScope(inventory,anchor)){throw failure("分片背包上下文或权限变化");}
                while(work<workLimit){
                    if(work>0&&access.nanoTime()-slice>=2000000L){return null;}
                    switch(phase){
                        case 0:
                            Object resolved=resolveAccess(anchor);int count=access.size(resolved),capacity=access.limit(resolved);
                            if(count!=36||capacity<1||capacity>64||access.virtualSlot(resolved)!=-1){throw failure("分片主背包布局无效");}
                            int[] slots=physicalSlots(resolved,-1,36);
                            Object contents=access.playerArray(resolved);
                            if(inventory!=null&&(inventory!=resolved||array!=contents||limit!=capacity||!Arrays.equals(accessible,slots))){throw failure("分片主背包对象或布局变化");}
                            inventory=resolved;array=contents;limit=capacity;accessible=slots;phase=1;index=0;work++;break;
                        case 1:
                            raw[index]=access.stack(inventory,index);guards[index]=access.freeze(raw[index]);
                            index++;work++;if(index==36){phase=2;index=0;}break;
                        case 2:
                            // 只对已认证的主背包检索省去空栈描述。两个 getter 与发布时的原数组核对仍覆盖全部槽。
                            if(search&&raw[index]==null&&guards[index]==null){
                                values[index]=new Value(null,0,64,limit);
                                if(++index==36){phase=3;index=0;}
                                break;
                            }
                            if(search&&!access.stable(guards[index])){throw contentChanged(index);}
                            values[index]=access.describe(raw[index],limit);
                            if(!access.stable(guards[index])||baseline!=null&&!baseline[index].equals(values[index])){throw failure("分片背包完整物品语义变化");}
                            index++;work++;if(index==36){phase=3;index=0;}break;
                        case 3:
                            if(resolveAccess(anchor)!=inventory||access.size(inventory)!=36||access.limit(inventory)!=limit
                                    ||access.virtualSlot(inventory)!=-1||!Arrays.equals(accessible,physicalSlots(inventory,-1,36))
                                    ||array!=access.playerArray(inventory)){throw failure("分片背包复核期间权限或布局变化");}
                            phase=4;work++;break;
                        case 4:
                            // getter与描述分开计工作单元，在当前片的数量和时间预算内让出。
                            Object current=access.stack(inventory,index);lastGuards[index]=access.freeze(current);
                            if(current!=raw[index]){throw contentChanged(index);}
                            if(search&&current==null&&guards[index]==null&&lastGuards[index]==null){
                                work++;if(++index==36){index=0;phase=7;}
                                break;
                            }
                            phase=5;work++;break;
                        case 5:
                            if(search&&(!access.stable(guards[index])||!access.stable(lastGuards[index]))){throw contentChanged(index);}
                            if(!values[index].equals(access.describe(raw[index],limit))||!access.stable(lastGuards[index])){throw failure("分片背包终读语义变化");}
                            // 检索末片的 fence 本身已逐槽核验两份守卫，直接在该终检之后发布。
                            index++;work++;phase=index==36?(search?7:6):4;if(index==36){index=0;}break;
                        case 6:
                            if(!access.stable(guards[index])||!access.stable(lastGuards[index])){throw contentChanged(index);}
                            index++;work++;if(index==36){phase=7;index=0;}break;
                        case 7:
                            fence();
                            if(++pass<passes){baseline=values;raw=new Object[36];guards=new Object[36];lastGuards=new Object[36];values=new Value[36];phase=0;return null;}
                            List<org.betterautosteve.task.WorkbenchTransaction.Stack> result=new ArrayList<org.betterautosteve.task.WorkbenchTransaction.Stack>();
                            for(Value value:values){result.add(new org.betterautosteve.task.WorkbenchTransaction.Stack(value.item,value.count,value.stackLimit,value.slotLimit));}
                            complete=true;return Collections.unmodifiableList(result);
                        default:throw failure("未知分片背包阶段");
                    }
                }
                return null;
            }catch(ReflectiveOperationException|RuntimeException|LinkageError error){failed=true;throw error;}
        }
        private void fence()throws ReflectiveOperationException {
            if(!passiveScope(inventory,anchor)){throw failure("分片背包终检权限或上下文变化");}
            if(!access.playerSlotsSame(inventory,array,raw)){throw slotsChanged();}
            // native guard只比较完整栈及标准NBT，不再调用物品回调；最后数组fence覆盖空槽插入与替换。
            for(int i=0;i<36;i++){if(!access.stable(guards[i])||!access.stable(lastGuards[i])){throw contentChanged(i);}}
            if(!passiveScope(inventory,anchor)){throw failure("分片背包终检权限或上下文变化");}
            if(!access.playerSlotsSame(inventory,array,raw)){throw slotsChanged();}
        }
        private ReflectiveOperationException slotsChanged(){
            if(search&&array instanceof Object[]&&((Object[])array).length>=36){
                for(int i=0;i<36;i++){if(((Object[])array)[i]!=raw[i]){return contentChanged(i);}}
            }
            return contentChanged(-1);
        }
        private ReflectiveOperationException contentChanged(int slot){
            if(!search){return failure("分片背包原始物品或槽位变化");}
            Value before=slot<0?null:values[slot];
            return new BackpackChangedException(slot,before==null?null:before.item);
        }
    }
    /** 世界命中面只定位对象；按正规槽表确定访问面，完整核验受结构工作上限约束。 */
    public Layout captureAutomatic(Endpoint discovery)throws ReflectiveOperationException {
        requireContents();begin();check(discovery);if(discovery.slot!=0){throw failure("自动库存读取需要整机锚点");}
        Object tile=null;Endpoint accepted=null;ReflectiveOperationException unavailable=null;
        for(int side=0;side<=5;side++){
            Endpoint candidate=Endpoint.block(discovery.worldKey,discovery.dimension,discovery.x,discovery.y,discovery.z,ADAPTER,VERSION,0,side);
            try{tile=resolveStation(candidate);accepted=candidate;break;}
            catch(ReflectiveOperationException denied){unavailable=denied;budget();}
        }
        if(tile==null){throw failure("所有正规库存访问面均不可用："+(unavailable==null?"未找到库存":unavailable.getMessage()));}
        int count=access.size(tile);budget();if(count<1||count>MAX_SLOTS||discovery.inventorySlots>0&&discovery.inventorySlots!=count){throw failure("自动库存布局超出1..4096槽");}
        Endpoint anchor=discovery.inventorySlot(count,0,access.sided(tile)?accepted.side:-1);
        Map<Integer,List<Integer>> first=sideTables(anchor,tile);
        if(!first.equals(sideTables(anchor,tile))||resolveAccess(anchor)!=tile||!passiveScope(tile,anchor)){
            throw failure("自动选面期间权限、布局或物理站点变化");
        }
        int side;
        try{side=AutomaticInventorySides.choose(first);}catch(IllegalArgumentException absent){throw failure(absent.getMessage());}
        Endpoint selected=discovery.inventorySlot(count,0,side);
        if(resolveAccess(selected)!=tile){throw failure("自动选面后物理对象变化");}
        Frame frame=frame(selected);
        if(!matches(frame,-1,null)||!first.equals(sideTables(anchor,tile))||!first.equals(sideTables(anchor,tile))){
            throw failure("自动完整读取后候选访问面或物品变化");
        }
        // 最后拓扑查询也是外部回调；之后核完整物品语义，并再次核候选表，原栈守卫保留到发布。
        if(!matches(frame,-1,null)||!first.equals(sideTables(anchor,tile))){throw failure("自动终读候选面或完整物品变化");}
        for(Object guard:frame.guards){if(!access.stable(guard)){throw failure("自动终读拓扑回调改变原始物品");}}
        if(resolveAccess(selected)!=tile||!passiveScope(tile,selected)){throw failure("自动完整读取后物理对象或权限变化");}
        for(Object guard:frame.guards){if(!access.stable(guard)){throw failure("自动终读权限回调改变原始物品");}}
        List<TaskRuntime.Slot> values=new ArrayList<TaskRuntime.Slot>();
        for(int i=0;i<frame.values.size();i++){values.add(frame.values.get(i).slot(DeepStorageSlot.observed(selected.inventorySlot(frame.values.size(),i,selected.side),frame.raw[i])));}
        budget();return new Layout(values,frame.accessible,first,access.projectedInventory(frame.inventory));
    }
    public Layout capture(Endpoint anchor)throws ReflectiveOperationException {
        begin();return captureCurrent(anchor);
    }
    private Layout captureCurrent(Endpoint anchor)throws ReflectiveOperationException {
        check(anchor);if(anchor.slot!=0){throw failure("完整库存观察必须使用0号整机锚点");}
        Frame frame=frame(anchor);if(!matches(frame,-1,null)){throw failure("完整库存观察期间端点或布局变化");}
        List<TaskRuntime.Slot> result=new ArrayList<TaskRuntime.Slot>();
        for(int i=0;i<frame.values.size();i++){
            Value value=frame.values.get(i);Endpoint e=anchor.inventorySlot(frame.values.size(),i,anchor.side);
            result.add(value.slot(DeepStorageSlot.observed(e,frame.raw[i])));
        }
        return new Layout(result,frame.accessible,access.projectedInventory(frame.inventory));
    }
    public TaskRuntime.Slot read(Endpoint endpoint)throws ReflectiveOperationException {
        begin();Frame frame=frame(endpoint);Value value=frame.values.get(endpoint.slot);
        if(value.virtualIdentity!=null){throw failure("虚拟编程电路槽不能用于物品搬运");}
        if(!matches(frame,-1,null)){throw failure("通用库存观察期间端点或布局变化");}return value.slot(DeepStorageSlot.observed(endpoint,frame.raw[endpoint.slot]));
    }
    /** 远端输出只读取绑定槽。第一片固定物理端点，第二片按当前实物核对，绝不借用整机快照。 */
    final class RemoteOutputRead {
        final Endpoint point;
        final boolean permission;
        private final Object inventory,virtualOwner;
        private final int limit,virtual;
        private final int[] visible;
        RemoteOutputRead(Endpoint point,boolean permission)throws ReflectiveOperationException {
            begin();check(point);requireContents();
            // 服务端到站复核可使用普通端口，此时 resolveStation 逐次核对真实距离与本地使用权限。
            if(!endpoint(point)||point.inventorySlots<1||point.hasDrawerSource()){
                throw new RemoteUnavailableException("远端输出缺少精确物理槽");
            }
            this.point=point;this.permission=permission;
            inventory=resolveStation(point);
            if(access.projectedInventory(inventory)){throw new RemoteUnavailableException("无法远端核实投影库存");}
            limit=access.limit(inventory);virtual=access.virtualSlot(inventory);
            int slots=access.size(inventory);
            checkStorageLayout(point,inventory,slots);
            if(slots!=point.inventorySlots||limit<1||virtual==point.slot){
                throw failure("远端输出布局、容量或虚拟槽不符");
            }
            virtualOwner=virtual<0?inventory:access.virtualOwner(inventory);
            visible=physicalSlots(inventory,point.side,point.inventorySlots);
            if(permission&&!contains(visible,point.slot)){throw new InaccessibleStockSideException();}
        }
        private void verifyLayout()throws ReflectiveOperationException {
            if(resolveStation(point)!=inventory||access.size(inventory)!=point.inventorySlots||access.limit(inventory)!=limit
                    ||access.virtualSlot(inventory)!=virtual||virtual>=0&&access.virtualOwner(inventory)!=virtualOwner
                    ||!Arrays.equals(visible,physicalSlots(inventory,point.side,point.inventorySlots))||!passiveScope(inventory,point)){
                throw failure("远端输出权限、布局或物理对象变化");
            }
        }
        /** 网络核验只读取本批已指定的物理槽。先核整组许可，再在同一端点上整组终读。 */
        Map<Integer,WorkbenchTransaction.Stack> finishConfigured(List<Integer> slots,Map<String,GenericFluidTransfer.Contents> contents,
                ServerStockReader.CarrierReader carriers)throws Exception {
            return finishConfigured(slots,contents,carriers,null);
        }
        Map<Integer,WorkbenchTransaction.Stack> finishCatalyst(List<Integer> slots)throws Exception {
            CatalystInputs inputs=access.catalystInputs(inventory);
            if(inputs==null||inputs.first<0||inputs.end<=inputs.first||inputs.end>point.inventorySlots||point.inventorySlots>256){
                throw failure("催化剂输入范围无效");
            }
            return finishConfigured(slots,Collections.emptyMap(),null,inputs);
        }
        private Map<Integer,WorkbenchTransaction.Stack> finishConfigured(List<Integer> slots,Map<String,GenericFluidTransfer.Contents> contents,
                ServerStockReader.CarrierReader carriers,CatalystInputs inputs)throws Exception {
            if(!permission){throw failure("缺少远端物品访问面许可");}
            begin();
            boolean[] requested=new boolean[point.inventorySlots];
            for(int slot:slots){
                if(slot<0||slot>=requested.length||requested[slot]||!contains(visible,slot)){throw failure("远端槽位重复或不在许可面");}
                if(inputs!=null&&(slot<inputs.first||slot>=inputs.end)){throw failure("催化剂必须是实体输入槽");}
                requested[slot]=true;
            }
            verifySingleChest();
            Map<Integer,WorkbenchTransaction.Stack> result=new LinkedHashMap<>();
            Map<String,GenericFluidTransfer.Contents> observed=new LinkedHashMap<>(contents);
            Object[] raw=new Object[slots.size()],guards=new Object[slots.size()],last=new Object[slots.size()];
            for(int i=0;i<slots.size();i++){
                int slot=slots.get(i);
                raw[i]=access.stack(inventory,slot);guards[i]=access.freeze(raw[i]);
                Value value=access.describe(raw[i],limit);
                if(!stable(guards[i])){throw failure("远端库存描述改变原栈");}
                Endpoint target=point.inventorySlot(point.inventorySlots,slot,point.side);
                // 物品回执只标明请求槽，不能丢掉控制器的下层来源后再算一份库存。
                if(!DeepStorageSlot.matchesSource(target,raw[i])){
                    throw new ServerItemTransfer.Blocked("抽屉控制器的实物来源尚未核实，请直接绑定抽屉");
                }
                result.put(slot,WorkbenchTransaction.Stack.external(value.slot(target)));
                if(inputs==null&&value.count>0){
                    Object isolated=copy(raw[i],1,value),guard=access.freeze(isolated);
                    if(!access.extractAllowed(inventory,target,isolated)||!stable(guard)){throw failure("远端槽位抽取许可无法核实");}
                    GenericFluidTransfer.Contents carrier=carriers.inspect(isolated);
                    if(!stable(guard)){throw failure("远端携液检查改变隔离副本");}
                    if(carrier!=null){carrier.record(observed,value.item);}
                }
                budget();
            }
            verifyLayout();verifySingleChest();
            if(inputs!=null&&!inputs.matches(access.catalystInputs(inventory))){throw failure("催化剂机器或输入布局已改变");}
            for(int i=0;i<slots.size();i++){
                Object current=access.stack(inventory,slots.get(i));last[i]=access.freeze(current);
                if(!access.sameFrozenContents(guards[i],last[i])||!DeepStorageSlot.samePosition(raw[i],current)){
                    throw failure("远端库存终读时物品或数量改变");
                }
                budget();
            }
            if(!passiveScope(inventory,point)){throw failure("远端库存发布前对象或权限变化");}
            if(inputs!=null&&!inputs.matches(access.catalystInputs(inventory))){throw failure("催化剂终读时机器或输入布局已改变");}
            for(int i=0;i<slots.size();i++){
                if(!stable(guards[i])||!stable(last[i])){throw failure("远端库存回调改变原始物品");}
            }
            if(inputs==null){contents.putAll(observed);}
            return Collections.unmodifiableMap(result);
        }
        private void verifySingleChest()throws ReflectiveOperationException {
            if(point.doubleChestAxis==0&&"net.minecraft.tileentity.TileEntityChest".equals(inventory.getClass().getName())
                    &&VanillaDoubleChest.find(field(inventory,"worldObj","field_145850_b"),inventory,point)!=null){
                throw failure("原单箱现已组成双箱");
            }
        }
        /** 清槽后只证明原槽仍可见并核实余量，不能凭此将其登记为可提取的输出。 */
        TaskRuntime.Slot finishCleanedInput()throws ReflectiveOperationException {
            if(permission||!contains(visible,point.slot)){throw new InaccessibleStockSideException();}
            return finish(null);
        }
        TaskRuntime.Slot finish(TaskRuntime.Slot expected)throws ReflectiveOperationException {
            begin();verifyLayout();
            Object raw=access.stack(inventory,point.slot),guard=access.freeze(raw);
            Value value=access.describe(raw,limit);
            if(!stable(guard)){throw failure("远端输出描述改变原栈");}
            boolean allowed=true;
            if(permission){
                if(!value.equals(new Value(expected.item,expected.count,expected.stackLimit,expected.slotLimit))){
                    throw new InventoryLogisticsAdapter.CandidateChangedException();
                }
                Object subject=copy(raw,1,value),subjectGuard=access.freeze(subject);
                allowed=access.extractAllowed(inventory,point,subject);
                if(!stable(subjectGuard)){throw failure("远端输出许可回调改变隔离副本");}
            }
            verifyLayout();
            Object current=access.stack(inventory,point.slot),currentGuard=access.freeze(current);
            if(!passiveScope(inventory,point)){throw new RemoteUnavailableException("远端输出发布前物理对象或权限变化");}
            if(!stable(guard)||!stable(currentGuard)||!access.sameFrozenContents(guard,currentGuard)
                    ||!DeepStorageSlot.samePosition(raw,current)){throw new InventoryLogisticsAdapter.CandidateChangedException();}
            return allowed?value.slot(point):null;
        }
    }
    public List<Integer> accessibleSlots(Endpoint anchor)throws ReflectiveOperationException {
        return capture(anchor).accessible;
    }
    /** 机器配置核各访问面的槽表。只读取布局和原生访问权限，不遍历物品或模拟搬运。 */
    public Map<Integer,List<Integer>> configurationSides(Endpoint anchor)throws ReflectiveOperationException {
        requireContents();begin();check(anchor);
        if(anchor.slot!=0||anchor.inventorySlots<1){throw failure("缺少通用机器完整布局");}
        Object tile=resolveStation(anchor);
        Map<Integer,List<Integer>> first=sideTables(anchor,tile);
        if(!first.equals(sideTables(anchor,tile))||resolveAccess(anchor)!=tile||!passiveScope(tile,anchor)){
            throw failure("读取机器访问面期间权限、布局或物理站点变化");
        }
        budget();
        return Collections.unmodifiableMap(first);
    }
    private Map<Integer,List<Integer>> sideTables(Endpoint anchor,Object tile)throws ReflectiveOperationException {
        Map<Integer,List<Integer>> sides=new LinkedHashMap<Integer,List<Integer>>();
        int first=access.sided(tile)?0:anchor.side;
        int last=access.sided(tile)?5:anchor.side;
        for(int side=first;side<=last;side++){
            Endpoint endpoint=anchor.inventorySlot(anchor.inventorySlots,0,side);
            Object permitted;
            try {permitted=resolveAccess(endpoint);}
            catch(ReflectiveOperationException unavailable){if(side==anchor.side){throw unavailable;}budget();continue;}
            if(permitted!=tile||access.size(tile)!=anchor.inventorySlots){throw failure("读取访问面时完整布局发生变化");}
            int[] slots=physicalSlots(tile,side,anchor.inventorySlots);
            List<Integer> values=new ArrayList<Integer>();for(int slot:slots){values.add(slot);}
            Collections.sort(values);
            if(!passiveScope(tile,endpoint)){throw failure("读取访问面时玩家或站点发生变化");}
            sides.put(side,Collections.unmodifiableList(values));
            budget();
        }
        return sides;
    }
    private int[] physicalSlots(Object inventory,int side,int size)throws ReflectiveOperationException {
        int[] slots=access.accessible(inventory,side,size);validateSide(slots,size);
        int virtual=access.virtualSlot(inventory);
        if(virtual< -1||virtual>=size){throw failure("原生虚拟槽布局无效");}
        if(virtual<0){return slots;}
        int count=0;for(int slot:slots){if(slot!=virtual){count++;}}
        int[] result=new int[count];int index=0;
        for(int slot:slots){if(slot!=virtual){result[index++]=slot;}}
        return result;
    }
    void begin(){if(Thread.currentThread()!=owner){throw new IllegalStateException("通用库存只能在创建它的服务端线程访问");}started=access.nanoTime();stageStarted=started;stage="begin";readingSlot=-1;frames=0;work=0;slowLogged=false;readingEndpoint=null;}
    void checkBudget()throws ReflectiveOperationException {budget();}
    private void stage(String next)throws ReflectiveOperationException {budget();stage=next;stageStarted=access.nanoTime();readingSlot=-1;}
    private void budget()throws ReflectiveOperationException {
        long now=access.nanoTime(),elapsed=now-started;
        // 同tick联合提交不能在拆栈后因墙钟误判失败；以合法槽数和固定复核次数封顶。
        if(++work>128*MAX_SLOTS+4096||frames>128){throw failure("通用库存结构工作预算超限");}
        if(elapsed>50000000L&&!slowLogged){
            slowLogged=true;LOG.warn("event=inventory_atomic_read_slow stage={} elapsedNs={} stageNs={} frames={} slot={} position={}",
                    stage,elapsed,now-stageStarted,frames,readingSlot,readingEndpoint==null?"unknown":readingEndpoint.playerUuid!=null?"player":readingEndpoint.dimension+","+readingEndpoint.x+","+readingEndpoint.y+","+readingEndpoint.z);
        }
    }
    private void check(Endpoint e)throws ReflectiveOperationException {
        if(e==null||!worldKey.equals(e.worldKey)||e.adapterVersion!=1
                ||!(endpoint(e)||e.playerUuid!=null&&NearbyInventoryAdapter.BACKPACK.equals(e.adapter)&&e.slot<36&&e.side==-1)){
            throw failure("通用库存世界、协议或端点无效");
        }
        readingEndpoint=e;
    }
    Frame frame(Endpoint endpoint)throws ReflectiveOperationException {
        return frame(endpoint,false);
    }
    private Frame frame(Endpoint endpoint,boolean sourceSearch)throws ReflectiveOperationException {
        requireContents();check(endpoint);budget();frames++;
        stage("resolve");Object inventory=resolveStation(endpoint);budget();
        stage("layout");int size=access.size(inventory),limit=access.limit(inventory);
        checkStorageLayout(endpoint,inventory,size);
        if(size<1||size>MAX_SLOTS||endpoint.slot>=size||endpoint.inventorySlots>0&&endpoint.inventorySlots!=size
                ||limit<1||endpoint.playerUuid!=null&&(size!=36||limit>64)){throw failure("通用库存布局或容量超出边界");}
        int virtual=access.virtualSlot(inventory);
        Object virtualOwner=virtual<0?inventory:access.virtualOwner(inventory);
        int[] accessible=physicalSlots(inventory,endpoint.side,size);
        Object[] raw=new Object[size],guards=new Object[size];
        stage("snapshot");
        for(int i=0;i<size;i++){readingSlot=i;raw[i]=access.stack(inventory,i);guards[i]=access.freeze(raw[i]);budget();}
        List<Value> values=new ArrayList<Value>();
        stage("describe");
        for(int i=0;i<size;i++){readingSlot=i;values.add(i==virtual?access.describeVirtual(raw[i],limit):access.describe(raw[i],limit));if(!access.stable(guards[i])){throw failure("通用库存物品描述改变原栈");}budget();}
        stage("resolve-recheck");
        Object confirmed;
        try{confirmed=resolveAccess(endpoint);}
        catch(InvalidStorageException invalid){throw new ReflectiveOperationException("库存读取期间站点变化",invalid);}
        if(confirmed!=inventory||access.size(inventory)!=size||access.limit(inventory)!=limit
                ||virtual!=access.virtualSlot(inventory)||virtualOwner!=(virtual<0?inventory:access.virtualOwner(inventory))
                ||!Arrays.equals(accessible,physicalSlots(inventory,endpoint.side,size))){throw failure("通用库存读取期间权限、布局或侧面变化");}
        // 权限和拓扑查询也是外部回调；之后重读完整语义，不能只守住早先非空栈引用。
        Object[] finalGuards=new Object[size];
        if(sourceSearch&&!passiveScope(inventory,endpoint)){throw failure("来源仓储终读权限改变");}
        stage("final-read");
        for(int i=0;i<size;i++){
            readingSlot=i;
            Object current=access.stack(inventory,i);finalGuards[i]=access.freeze(current);
            // 来源的最后一轮只比冻结字段，否则末槽的描述回调还能向前面已复核的空格插入物品。
            boolean same=sourceSearch?access.sameFrozenContents(guards[i],finalGuards[i])
                    :values.get(i).equals(i==virtual?access.describeVirtual(current,limit):access.describe(current,limit));
            if(!same||!DeepStorageSlot.samePosition(raw[i],current)||!access.stable(finalGuards[i])){
                throw failure("通用库存最后权限回调后完整物品语义已变化");
            }
            budget();
        }
        stage("guards");
        for(Object guard:guards){if(!access.stable(guard)){throw failure("通用库存读取回调改变原始物品");}}
        for(Object guard:finalGuards){if(!access.stable(guard)){throw failure("通用库存终读期间原生物品变化");}}
        stage("scope");
        if(!sourceSearch&&!passiveScope(inventory,endpoint)){throw failure("通用库存终读期间原生scope变化");}
        budget();
        return new Frame(endpoint,inventory,raw,guards,values,limit,accessible,virtualOwner);
    }
    boolean matches(Frame expected,int changed,Value replacement)throws ReflectiveOperationException {
        Frame actual;
        try{actual=frame(expected.endpoint);}
        catch(InvalidStorageException invalid){throw new ReflectiveOperationException("库存复核期间站点变化",invalid);}
        return sameFrame(expected,actual,changed,replacement);
    }
    boolean sameFrame(Frame expected,Frame actual,int changed,Value replacement){
        if(actual.inventory!=expected.inventory||actual.virtualOwner!=expected.virtualOwner||actual.limit!=expected.limit||!Arrays.equals(actual.accessible,expected.accessible)
                ||actual.values.size()!=expected.values.size()){return false;}
        for(int i=0;i<actual.values.size();i++){
            Value wanted=i==changed?replacement:expected.values.get(i);
            if(wanted==null||!wanted.equals(actual.values.get(i))||!DeepStorageSlot.samePosition(expected.raw[i],actual.raw[i])){return false;}
        }
        return true;
    }
    boolean permitted(Frame from,Frame to,Object subject)throws ReflectiveOperationException {
        return permitted(from,to,subject,subject);
    }
    boolean permitted(Frame from,Frame to,Object subject,Object addition)throws ReflectiveOperationException {
        requireContents();
        int source=from.endpoint.slot,target=to.endpoint.slot;
        return !access.projectedInventory(from.inventory)&&!access.projectedInventory(to.inventory)
                &&contains(from.accessible,source)&&contains(to.accessible,target)
                &&DeepStorageSlot.matchesSource(from.endpoint,from.raw[source])
                &&access.extractAllowed(from.inventory,from.endpoint,subject)&&access.insertAllowed(to.inventory,to.endpoint,addition);
    }

    // 深储桶和抽屉可能把同一总量映射为多个自动补满的槽，普通槽的前后差值不能证明转移守恒。
    private static final ClassValue<Boolean> PROJECTED_INVENTORY=new ClassValue<Boolean>(){
        @Override protected Boolean computeValue(Class<?> type){
            String name=type.getName();
            if("powercrystals.minefactoryreloaded.api.IDeepStorageUnit".equals(name)
                    ||"com.jaquadro.minecraft.storagedrawers.api.storage.IDrawerGroup".equals(name)){return true;}
            for(Class<?> protocol:type.getInterfaces()){if(get(protocol)){return true;}}
            Class<?> parent=type.getSuperclass();
            return parent!=null&&get(parent);
        }
    };
    Object copy(Object raw,int count,Value expected)throws ReflectiveOperationException {
        requireContents();
        if(count==0){return null;}Object guard=access.freeze(raw);Object result=access.copy(raw,count);
        if(result==null||result==raw||!access.stable(guard)){throw failure("通用库存副本不是隔离原生栈");}
        Value actual=access.describe(result,Math.max(count,expected.slotLimit));
        if(actual.count!=count||actual.stackLimit!=expected.stackLimit||!java.util.Objects.equals(actual.item,expected.item)){throw failure("通用库存副本完整身份或数量变化");}return result;
    }
    Object extract(Frame frame,int count)throws ReflectiveOperationException {
        requireContents();int slot=frame.endpoint.slot;
        if(frame.raw[slot] instanceof DeepStorageSlot){
            DeepStorageSlot source=(DeepStorageSlot)frame.raw[slot];
            Object current=access.stack(frame.inventory,slot);
            Object currentGuard=access.freeze(current);
            if(!DeepStorageSlot.samePosition(source,current)||!access.sameFrozenContents(frame.guards[slot],currentGuard)
                    ||!access.stable(frame.guards[slot])||!access.stable(currentGuard)){
                throw failure("深储取料前来源或物资已改变");
            }
            return source.take(frame.inventory,slot,count);
        }
        return access.decr(frame.inventory,slot,count);
    }
    void insert(Frame frame,Object stack)throws ReflectiveOperationException {requireContents();access.put(frame.inventory,frame.endpoint.slot,stack);}
    void dirty(Frame from,Frame to)throws ReflectiveOperationException {requireContents();access.dirty(from.inventory);access.dirty(to.inventory);}
    Value describe(Object raw,int limit)throws ReflectiveOperationException{requireContents();return access.describe(raw,limit);}
    Object freeze(Object stack)throws ReflectiveOperationException{requireContents();return access.freeze(stack);}
    boolean stable(Object guard)throws ReflectiveOperationException{requireContents();return access.stable(guard);}
    boolean stableFrames(Frame first,int firstChanged,Frame second,int secondChanged)throws ReflectiveOperationException {
        requireContents();
        for(Frame frame:new Frame[]{first,second}){
            int changed=frame==first?firstChanged:secondChanged;
            for(int i=0;i<frame.guards.length;i++){if(i!=changed&&!access.stable(frame.guards[i])){return false;}}
            if(!passiveScope(frame.inventory,frame.endpoint)){return false;}
        }
        // 最后一端scope之后再核全部原栈，避免scope回调改写同引用物品。
        for(Frame frame:new Frame[]{first,second}){
            int changed=frame==first?firstChanged:secondChanged;
            for(int i=0;i<frame.guards.length;i++){if(i!=changed&&!access.stable(frame.guards[i])){return false;}}
        }
        return true;
    }
    private static void validateSide(int[] slots,int size)throws ReflectiveOperationException {
        if(slots==null||slots.length>size){throw failure("通用库存侧面槽表无效");}boolean[] used=new boolean[size];
        for(int slot:slots){if(slot<0||slot>=size||used[slot]){throw failure("通用库存侧面槽越界或重复");}used[slot]=true;}
    }
    private static boolean contains(int[] slots,int sought){for(int slot:slots){if(slot==sought){return true;}}return false;}
    static final class Frame {
        final Endpoint endpoint;final Object inventory,virtualOwner;final Object[] raw,guards;final List<Value> values;final int limit;final int[] accessible;
        Frame(Endpoint endpoint,Object inventory,Object[] raw,Object[] guards,List<Value> values,int limit,int[] accessible,Object virtualOwner){
            this.endpoint=endpoint;this.inventory=inventory;this.raw=raw;this.guards=guards;this.values=Collections.unmodifiableList(values);this.limit=limit;this.accessible=accessible.clone();
            this.virtualOwner=virtualOwner;
        }
    }
    static final class Value {
        final String item;final int count,stackLimit,slotLimit;
        final String virtualIdentity;
        Value(String item,int count,int stackLimit,int slotLimit){
            this(item,count,stackLimit,slotLimit,null);
        }
        private Value(String item,int count,int stackLimit,int slotLimit,String virtualIdentity){
            if(count<0||stackLimit<1||stackLimit>64||slotLimit<1||count>slotLimit||(count==0)!=(item==null)){throw new IllegalArgumentException("通用槽物品身份、实际数量或容量无效");}
            this.item=item;this.count=count;this.stackLimit=stackLimit;this.slotLimit=slotLimit;
            this.virtualIdentity=virtualIdentity;
        }
        static Value virtual(String identity,int limit){return new Value(null,0,64,limit,java.util.Objects.requireNonNull(identity));}
        Value withCount(int count){return new Value(count==0?null:item,count,count==0?64:stackLimit,slotLimit);}
        TaskRuntime.Slot slot(Endpoint e){return new TaskRuntime.Slot(e,item,count,slotLimit,stackLimit);}
        @Override public boolean equals(Object other){if(!(other instanceof Value)){return false;}Value value=(Value)other;return count==value.count&&stackLimit==value.stackLimit&&slotLimit==value.slotLimit&&java.util.Objects.equals(item,value.item)&&java.util.Objects.equals(virtualIdentity,value.virtualIdentity);}
        @Override public int hashCode(){return java.util.Objects.hash(item,count,stackLimit,slotLimit,virtualIdentity);}
    }
    static final class CatalystInputs {
        final Object meta;
        final int first,end;
        CatalystInputs(Object meta,int first,int end){this.meta=meta;this.first=first;this.end=end;}
        boolean matches(CatalystInputs other){return other!=null&&meta==other.meta&&first==other.first&&end==other.end;}
    }
    interface Access {
        default CatalystInputs catalystInputs(Object inventory)throws ReflectiveOperationException {
            throw failure("未核实 GT 基础机器输入布局");
        }
        default boolean projectedInventory(Object inventory){return PROJECTED_INVENTORY.get(inventory.getClass());}
        default long nanoTime(){return System.nanoTime();}
        Object resolve(Endpoint endpoint)throws ReflectiveOperationException;
        default Object resolveRemote(Endpoint endpoint)throws ReflectiveOperationException {throw new RemoteUnavailableException("远端库存权限无法核实");}
        default boolean moved()throws ReflectiveOperationException{return false;}
        default boolean passiveScope(Object inventory,Endpoint endpoint)throws ReflectiveOperationException{return true;}
        default boolean passiveRemoteScope(Object inventory,Endpoint endpoint)throws ReflectiveOperationException{return false;}
        default Object playerArray(Object inventory)throws ReflectiveOperationException {throw failure("主背包缺少原生数组证明");}
        default boolean playerSlotsSame(Object inventory,Object array,Object[] expected)throws ReflectiveOperationException {return false;}
        int size(Object inventory)throws ReflectiveOperationException;
        int limit(Object inventory)throws ReflectiveOperationException;
        default int structuralLimit(Object inventory)throws ReflectiveOperationException{return limit(inventory);}
        int[] accessible(Object inventory,int side,int size)throws ReflectiveOperationException;
        default boolean sided(Object inventory){return false;}
        Object stack(Object inventory,int slot)throws ReflectiveOperationException;
        Value describe(Object stack,int limit)throws ReflectiveOperationException;
        default int virtualSlot(Object inventory)throws ReflectiveOperationException{return -1;}
        default Object virtualOwner(Object inventory)throws ReflectiveOperationException{return inventory;}
        default Value describeVirtual(Object stack,int limit)throws ReflectiveOperationException{throw failure("虚拟槽缺少正规能力证明");}
        Object freeze(Object stack)throws ReflectiveOperationException;
        default boolean sameFrozenContents(Object first,Object last)throws ReflectiveOperationException {
            if(first==null||last==null){return first==last;}
            throw failure("仓储缺少原生栈字段比对");
        }
        boolean stable(Object guard)throws ReflectiveOperationException;
        Object copy(Object stack,int count)throws ReflectiveOperationException;
        boolean extractAllowed(Object inventory,Endpoint endpoint,Object stack)throws ReflectiveOperationException;
        boolean insertAllowed(Object inventory,Endpoint endpoint,Object stack)throws ReflectiveOperationException;
        Object decr(Object inventory,int slot,int count)throws ReflectiveOperationException;
        void put(Object inventory,int slot,Object stack)throws ReflectiveOperationException;
        void dirty(Object inventory)throws ReflectiveOperationException;
    }
    private static final class ReflectiveAccess implements Access {
        private VanillaDoubleChest chestPair;
        private InteractionReach.Pose pose;
        final Object player,world,bag,uuid,capabilities,defaults,expectedContainer;
        final Class<?> inventoryType,sidedType,stackType,playerType;
        final NearbyInventoryAdapter.ReflectiveAccess ordinary;
        final FurnaceReader.ReflectiveAccess items;
        final boolean layoutOnly,serialLayout,remote;
        ReflectiveAccess(Object player)throws ReflectiveOperationException {
            this(player,null);
        }
        ReflectiveAccess(Object player,Object configurationContainer)throws ReflectiveOperationException {
            this(player,configurationContainer,false);
        }
        ReflectiveAccess(Object player,Object configurationContainer,boolean layoutOnly)throws ReflectiveOperationException {
            this(player,configurationContainer,layoutOnly,false);
        }
        private ReflectiveAccess(Object player,Object configurationContainer,boolean layoutOnly,boolean serialLayout)throws ReflectiveOperationException {
            this(player,configurationContainer,layoutOnly,serialLayout,false);
        }
        private ReflectiveAccess(Object player,Object configurationContainer,boolean layoutOnly,boolean serialLayout,boolean remote)throws ReflectiveOperationException {
            this(player,configurationContainer,layoutOnly,serialLayout,remote,null);
        }
        private final Object visited;
        private ReflectiveAccess(Object player,Object configurationContainer,boolean layoutOnly,boolean serialLayout,
                boolean remote,Object visited)throws ReflectiveOperationException {
            this.visited=visited;
            this.player=player;this.layoutOnly=layoutOnly;this.serialLayout=serialLayout;this.remote=remote;
            ordinary=layoutOnly?null:new NearbyInventoryAdapter.ReflectiveAccess(player);items=layoutOnly?null:new FurnaceReader.ReflectiveAccess(player);
            playerType=Class.forName("net.minecraft.entity.player.EntityPlayer");inventoryType=Class.forName("net.minecraft.inventory.IInventory");
            sidedType=Class.forName("net.minecraft.inventory.ISidedInventory");stackType=Class.forName("net.minecraft.item.ItemStack");
            world=field(player,"worldObj","field_70170_p");bag=field(player,"inventory","field_71071_by");uuid=field(player,"entityUniqueID","field_96093_i");
            capabilities=field(player,"capabilities","field_71075_bZ");defaults=field(player,"inventoryContainer","field_71069_bz");
            expectedContainer=configurationContainer==null?defaults:configurationContainer;
            if(configurationContainer!=null&&(configurationContainer==defaults||field(player,"openContainer","field_71070_bA")!=configurationContainer)){
                throw failure("只读配置端口不是当前独占原生窗口");
            }
        }
        @Override public Object resolve(Endpoint e)throws ReflectiveOperationException {
            return resolve(e,false);
        }
        @Override public Object resolveRemote(Endpoint e)throws ReflectiveOperationException {
            if(layoutOnly||e==null||e.playerUuid!=null){throw new RemoteUnavailableException("远端仓储类型或权限语义无法核实");}
            if(field(player,"worldObj","field_70170_p")!=world||field(player,"inventory","field_71071_by")!=bag
                    ||field(player,"entityUniqueID","field_96093_i")!=uuid||integer(field(player,"dimension","field_71093_bK"))!=e.dimension
                    ||Boolean.TRUE.equals(field(world,"isRemote","field_72995_K"))||field(player,"capabilities","field_71075_bZ")!=capabilities
                    ||!Boolean.TRUE.equals(field(capabilities,"allowEdit","field_75099_e"))||field(player,"inventoryContainer","field_71069_bz")!=defaults
                    ||field(player,"openContainer","field_71070_bA")!=expectedContainer||field(bag,"itemStack","field_70457_g")!=null){
                throw failure("远端库存玩家、世界或默认容器不符");
            }
            if(!loaded(e)){throw new RemoteUnavailableException("物理库存区块未加载");}
            Object tile=tile(e);
            if(!NativeBlockAccess.allowed(world,player,playerType,e.x,e.y,e.z)){
                throw new RemoteUnavailableException("领地或世界规则拒绝远端读取");
            }
            if(e.doubleChestAxis==0&&!inventoryType.isInstance(tile)){
                if(tile==null&&!InvalidStorageException.noTileExpected(world,e.x,e.y,e.z)){
                    throw new RemoteUnavailableException("物理库存方块实体尚未就绪");
                }
                if(!loaded(e)||tile(e)!=tile){throw failure("远端核验期间站点变化");}
                throw new InvalidStorageException(tile==null?"原位置已无库存方块":"站点没有正规IInventory能力");
            }
            if(e.doubleChestAxis!=0){
                VanillaDoubleChest found;
                try{found=VanillaDoubleChest.find(world,tile,e);}
                catch(ReflectiveOperationException invalid){throw new RemoteUnavailableException(invalid.getMessage());}
                if(found==null||!found.anchor.physicalInventoryId().equals(e.physicalInventoryId())){
                    throw invalidPair(e,tile,found);
                }
                if(resolveRemote(found.half(false))!=found.first||resolveRemote(found.half(true))!=found.second){
                    throw new RemoteUnavailableException("远端双箱布局或任一半权限无法核实");
                }
                if(!found.samePair(chestPair)){chestPair=found;}
                return chestPair.inventory;
            }
            requireRemotePermission(tile,e);
            if(field(tile,"worldObj","field_145850_b")!=world||Boolean.TRUE.equals(field(tile,"tileEntityInvalid","field_145846_f"))
                    ||integer(field(tile,"xCoord","field_145851_c"))!=e.x||integer(field(tile,"yCoord","field_145848_d"))!=e.y
                    ||integer(field(tile,"zCoord","field_145849_e"))!=e.z||!loaded(e)||tile(e)!=tile){
                throw failure("远端库存物理站点变化");
            }
            return tile;
        }
        private void requireRemotePermission(Object tile,Endpoint e)throws ReflectiveOperationException {
            Method usable=null;
            for(String name:new String[]{"isUseableByPlayer","func_70300_a"}){
                try{usable=tile.getClass().getMethod(name,playerType);break;}
                catch(NoSuchMethodException absent){/* 按发行映射继续核对原生权限方法。 */}
            }
            if(usable==null){throw new RemoteUnavailableException("远端库存缺少可核验的原生权限方法");}
            try{
                if(!edit(e,null)){throw new RemoteUnavailableException("远端库存侧面权限未获确认");}
                // 已核 1.7.10、IronChest 6.1.13、Avaritiaddons 1.9.7 和 StorageDrawers 2.2.31。
                // 这些原生方法只比较物理身份和距离。未知子类或重写方法仍须到站。
                String name=tile.getClass().getName(),owner=usable.getDeclaringClass().getName();
                if("net.minecraft.tileentity.TileEntityChest".equals(name)&&owner.equals(name)
                        ||"cpw.mods.ironchest.TileEntityIronChest".equals(owner)
                        &&(owner.equals(name)||"cpw.mods.ironchest.TileEntityDiamondChest".equals(name))
                        ||"wanion.avaritiaddons.block.chest.TileEntityAvaritiaddonsChest".equals(owner)
                        &&"wanion.avaritiaddons.block.chest.compressed.TileEntityCompressedChest".equals(name)
                        ||"com.jaquadro.minecraft.storagedrawers.block.tile.TileEntityDrawers".equals(owner)
                        &&DeepStorageSlot.remoteDrawer(tile,player)){return;}
                if(!"gregtech.api.metatileentity.BaseMetaTileEntity".equals(name)||usable.getDeclaringClass()!=tile.getClass()){
                    if(DeepStorageSlot.standardDrawer(tile)){throw new RemoteUnavailableException("抽屉封装或未获远端访问许可");}
                    if(visited!=tile||DeepStorageSlot.supported(tile)){throw new ServerStockReader.SiteRequired();}
                    // 到站证据只限定接口身份，不能用旧许可覆盖本次原生拒绝。
                    requireExistingGtOwner(tile,uuid);
                    if(!Boolean.TRUE.equals(usable.invoke(tile,player))){throw new ServerStockReader.SiteRequired();}
                    return;
                }
                requireRemoteGtOwner(tile,player,uuid);
                Object meta=call(tile,new Class<?>[0],new Object[0],"getMetaTileEntity");
                if(!Boolean.TRUE.equals(call(tile,new Class<?>[0],new Object[0],"canAccessData"))
                        ||((Number)call(tile,new Class<?>[0],new Object[0],"getTimer")).longValue()<=1L
                        ||meta==null||call(meta,new Class<?>[0],new Object[0],"getBaseMetaTileEntity")!=tile
                        ||!Boolean.TRUE.equals(call(meta,new Class<?>[]{playerType},new Object[]{player},"isAccessAllowed"))){
                    throw new RemoteUnavailableException("GT远端数据或侧面访问权限未获确认");
                }
            }catch(RemoteUnavailableException denied){throw denied;}
            catch(ReflectiveOperationException|RuntimeException denied){throw new RemoteUnavailableException("远端数据或访问权限无法核实");}
        }
        @Override public boolean passiveRemoteScope(Object inventory,Endpoint e)throws ReflectiveOperationException {
            try{return resolveRemote(e)==inventory;}
            catch(InvalidStorageException changed){throw new ReflectiveOperationException("远端库存复核期间目标变化",changed);}
        }
        private Object resolve(Endpoint e,boolean certifiedHalf)throws ReflectiveOperationException {
            if(field(player,"worldObj","field_70170_p")!=world||field(player,"inventory","field_71071_by")!=bag||field(player,"entityUniqueID","field_96093_i")!=uuid
                    ||integer(field(player,"dimension","field_71093_bK"))!=e.dimension||Boolean.TRUE.equals(field(world,"isRemote","field_72995_K"))
                    ||field(player,"capabilities","field_71075_bZ")!=capabilities||!Boolean.TRUE.equals(field(capabilities,"allowEdit","field_75099_e"))
                    ||field(player,"inventoryContainer","field_71069_bz")!=defaults||field(player,"openContainer","field_71070_bA")!=expectedContainer
                    ||field(bag,"itemStack","field_70457_g")!=null){throw failure("通用库存玩家、世界或默认容器不符");}
            if(e.playerUuid!=null){if(layoutOnly||!e.playerUuid.equals(uuid.toString())){throw failure("通用库存背包玩家不符或布局端口不支持背包");}return ordinary.inventory(e);}
            if(!loaded(e)){throw failure("通用库存站点未加载");}Object tile=tile(e);
            if(e.doubleChestAxis!=0){
                VanillaDoubleChest found=VanillaDoubleChest.find(world,tile,e);
                if(found==null||!found.anchor.physicalInventoryId().equals(e.physicalInventoryId())){throw invalidPair(e,tile,found);}
                if(!layoutOnly&&!inRange(e,true)){throw failure("双箱两半均未加载或超出实际触及范围");}
                if(!allowsHalf(found,false)||!allowsHalf(found,true)||!layoutOnly&&!inRange(e,false)){
                    throw failure("双箱任一半布局、玩家位置或权限已改变");
                }
                if(!found.samePair(chestPair)){chestPair=found;}
                return chestPair.inventory;
            }
            // 双箱已核实其中一半在实际触及距离内，另一半仍逐项核验上下文、领地和容器权限。
            if((!certifiedHalf||layoutOnly)&&!inRange(e,true)){
                throw failure(layoutOnly?"实际角色距容器超过50格；未读取布局":"容器未加载或超出实际触及范围；请换位后重试");
            }
            if(!NativeBlockAccess.allowed(world,player,playerType,e.x,e.y,e.z)){
                throw failure("领地或世界规则拒绝使用该容器");
            }
            if(!inventoryType.isInstance(tile)){
                if(tile==null&&!InvalidStorageException.noTileExpected(world,e.x,e.y,e.z)){throw failure("通用库存站点未加载");}
                if(!loaded(e)||tile(e)!=tile){throw failure("核验期间站点变化");}
                throw new InvalidStorageException("站点没有正规IInventory能力");
            }
            if(!layoutOnly||serialLayout){requireExistingGtOwner(tile,uuid);}
            if(!layoutOnly&&!Boolean.TRUE.equals(call(tile,new Class<?>[]{playerType},new Object[]{player},"isUseableByPlayer","func_70300_a"))
                    ||!Boolean.TRUE.equals(call(player,new Class<?>[]{int.class,int.class,int.class,int.class,stackType},new Object[]{e.x,e.y,e.z,e.side<0?1:e.side,null},"canPlayerEdit","func_82247_a"))
                    ||!loaded(e)||tile(e)!=tile){throw failure("通用库存距离、原生访问权限或当前站点变化");}
            if(field(tile,"worldObj","field_145850_b")!=world||Boolean.TRUE.equals(field(tile,"tileEntityInvalid","field_145846_f"))
                    ||integer(field(tile,"xCoord","field_145851_c"))!=e.x||integer(field(tile,"yCoord","field_145848_d"))!=e.y||integer(field(tile,"zCoord","field_145849_e"))!=e.z){throw failure("通用库存物理站点不符");}
            return tile;
        }
        private ReflectiveOperationException invalidPair(Endpoint at,Object first,VanillaDoubleChest found)
                throws ReflectiveOperationException {
            Endpoint other=Endpoint.inventory(at.worldKey,at.dimension,at.x+(at.doubleChestAxis==1?1:0),at.y,
                    at.z+(at.doubleChestAxis==2?1:0),27,0,at.side);
            if(!loaded(at)||!loaded(other)){return failure("通用库存站点未加载");}
            Object second=tile(other);
            if(!NativeBlockAccess.allowed(world,player,playerType,at.x,at.y,at.z)
                    ||!NativeBlockAccess.allowed(world,player,playerType,other.x,other.y,other.z)){
                return failure("双箱任一半访问权限未确认");
            }
            if(first==null&&!InvalidStorageException.noTileExpected(world,at.x,at.y,at.z)
                    ||second==null&&!InvalidStorageException.noTileExpected(world,other.x,other.y,other.z)){
                return failure("通用库存站点未加载");
            }
            VanillaDoubleChest again=VanillaDoubleChest.find(world,first,at);
            if((found==null?again!=null:!found.samePair(again))||!loaded(at)||!loaded(other)
                    ||tile(at)!=first||tile(other)!=second){return failure("双箱复核期间物理对象变化");}
            return new InvalidStorageException("原版双箱已拆除或连接已改变");
        }
        private boolean allowsHalf(VanillaDoubleChest pair,boolean last)throws ReflectiveOperationException{
            return resolve(pair.half(last),true)==(last?pair.second:pair.first);
        }
        @Override public boolean moved()throws ReflectiveOperationException {
            return !layoutOnly&&pose!=null&&pose.movedWithinContext(player);
        }
        @Override public boolean passiveScope(Object inventory,Endpoint e)throws ReflectiveOperationException {
            if(field(player,"worldObj","field_70170_p")!=world||field(player,"inventory","field_71071_by")!=bag
                    ||field(player,"entityUniqueID","field_96093_i")!=uuid||integer(field(player,"dimension","field_71093_bK"))!=e.dimension
                    ||Boolean.TRUE.equals(field(world,"isRemote","field_72995_K"))||field(player,"capabilities","field_71075_bZ")!=capabilities
                    ||!Boolean.TRUE.equals(field(capabilities,"allowEdit","field_75099_e"))||field(player,"inventoryContainer","field_71069_bz")!=defaults
                    ||field(player,"openContainer","field_71070_bA")!=expectedContainer||field(bag,"itemStack","field_70457_g")!=null){return false;}
            if(e.playerUuid!=null){return !layoutOnly&&inventory==bag&&e.playerUuid.equals(uuid.toString());}
            if(e.doubleChestAxis!=0){
                return chestPair!=null&&chestPair.inventory==inventory&&loaded(e)&&chestPair.samePair(VanillaDoubleChest.find(world,tile(e),e))
                        &&passiveScope(chestPair.first,chestPair.half(false))&&passiveScope(chestPair.second,chestPair.half(true));
            }
            return inRange(e,false)&&(!layoutOnly||loaded(e)&&tile(e)==inventory)&&field(inventory,"worldObj","field_145850_b")==world
                    &&!Boolean.TRUE.equals(field(inventory,"tileEntityInvalid","field_145846_f"))
                    &&integer(field(inventory,"xCoord","field_145851_c"))==e.x&&integer(field(inventory,"yCoord","field_145848_d"))==e.y
                    &&integer(field(inventory,"zCoord","field_145849_e"))==e.z;
        }
        private boolean inRange(Endpoint e,boolean active)throws ReflectiveOperationException {
            if(!layoutOnly){
                if(!active){return pose!=null&&pose.unchanged(player);}
                pose=InteractionReach.pose(player);
                return InteractionReach.canReach(player,e)&&pose.unchanged(player);
            }
            double dx=number(field(player,"posX","field_70165_t"))-e.x-0.5,dy=number(field(player,"posY","field_70163_u"))-e.y-0.5,dz=number(field(player,"posZ","field_70161_v"))-e.z-0.5;
            double distance=dx*dx+dy*dy+dz*dz;
            return Double.isFinite(distance)&&(serialLayout||distance<=2500);
        }
        @Override public Object playerArray(Object inventory)throws ReflectiveOperationException {
            if(layoutOnly||inventory!=bag){throw failure("分片读取不是本人主背包");}
            Object contents=field(bag,"mainInventory","field_70462_a");
            // resolve已复用Backhand正规36主槽+副手布局证明；这里仅直接读同一数组，不读取副手值。
            if(!(contents instanceof Object[])||contents.getClass().getComponentType()!=stackType
                    ||((Object[])contents).length!=36&&((Object[])contents).length!=37){throw failure("主背包原生数组形状未认证");}
            return contents;
        }
        @Override public boolean playerSlotsSame(Object inventory,Object array,Object[] expected)throws ReflectiveOperationException {
            if(inventory!=bag||array!=field(bag,"mainInventory","field_70462_a")||!(array instanceof Object[])||expected.length!=36){return false;}
            Object[] actual=(Object[])array;
            if(array.getClass().getComponentType()!=stackType||actual.length!=36&&actual.length!=37){return false;}
            for(int slot=0;slot<36;slot++){if(actual[slot]!=expected[slot]){return false;}}
            return true;
        }
        private boolean loaded(Endpoint e)throws ReflectiveOperationException{return Boolean.TRUE.equals(call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{e.x,e.y,e.z},"blockExists","func_72899_e"));}
        private Object tile(Endpoint e)throws ReflectiveOperationException{return call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{e.x,e.y,e.z},"getTileEntity","func_147438_o");}
        @Override public int size(Object inventory)throws ReflectiveOperationException{return inventory==bag?36:integer(call(inventory,new Class<?>[0],new Object[0],"getSizeInventory","func_70302_i_"));}
        private void requireContents()throws ReflectiveOperationException{if(layoutOnly){throw failure("布局配置仅允许结构读取");}}
        @Override public boolean projectedInventory(Object inventory){
            return !DeepStorageSlot.supported(inventory)&&Access.super.projectedInventory(inventory);
        }
        @Override public int limit(Object inventory)throws ReflectiveOperationException{
            requireContents();
            // 深储的槽观察记录 int 总量，插入端始终关闭；此上限不授权写入容量。
            return DeepStorageSlot.supported(inventory)?Integer.MAX_VALUE:integer(call(inventory,new Class<?>[0],new Object[0],"getInventoryStackLimit","func_70297_j_"));
        }
        @Override public int structuralLimit(Object inventory)throws ReflectiveOperationException {
            return integer(call(inventory,new Class<?>[0],new Object[0],"getInventoryStackLimit","func_70297_j_"));
        }
        @Override public boolean sided(Object inventory){return sidedType.isInstance(inventory);}
        @Override public int[] accessible(Object inventory,int side,int size)throws ReflectiveOperationException {
            if(sidedType.isInstance(inventory)){
                if(side<0){throw failure("侧面库存必须明确访问面");}Object result=call(inventory,new Class<?>[]{int.class},new Object[]{side},"getAccessibleSlotsFromSide","func_94128_d");
                if(!(result instanceof int[])){throw failure("侧面库存没有正规槽表");}return ((int[])result).clone();
            }
            int[] result=new int[size];for(int i=0;i<size;i++){result[i]=i;}return result;
        }
        @Override public Object stack(Object inventory,int slot)throws ReflectiveOperationException{
            requireContents();if(DeepStorageSlot.supported(inventory)){return DeepStorageSlot.read(inventory,slot,player,world,remote);}
            return call(inventory,new Class<?>[]{int.class},new Object[]{slot},"getStackInSlot","func_70301_a");
        }
        @Override public CatalystInputs catalystInputs(Object inventory)throws ReflectiveOperationException {
            ClassLoader loader=inventory.getClass().getClassLoader();
            Class<?> gt=Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity",false,loader);
            Class<?> base=Class.forName("gregtech.api.metatileentity.implementations.MTEBasicMachine",false,loader);
            if(!gt.isInstance(inventory)){throw failure("催化剂仅支持 GT 基础机器实体输入");}
            Object meta=gt.getMethod("getMetaTileEntity").invoke(inventory);
            if(!base.isInstance(meta)||call(meta,new Class<?>[0],new Object[0],"getBaseMetaTileEntity")!=inventory){
                throw failure("未核实催化剂机器归属");
            }
            Method input=meta.getClass().getMethod("getInputSlot"),output=meta.getClass().getMethod("getOutputSlot");
            if(input.getDeclaringClass()!=base||output.getDeclaringClass()!=base){throw failure("机器使用自定义输入槽");}
            return new CatalystInputs(meta,integer(input.invoke(meta)),integer(output.invoke(meta)));
        }
        @Override public int virtualSlot(Object inventory)throws ReflectiveOperationException {
            if(inventory==bag){return -1;}
            ClassLoader loader=inventory.getClass().getClassLoader();
            Class<?> tileType;
            try{tileType=Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity",false,loader);}
            catch(ClassNotFoundException absent){return -1;}
            if(!tileType.isInstance(inventory)){return -1;}
            Object meta=call(inventory,new Class<?>[0],new Object[0],"getMetaTileEntity");
            Class<?> support=Class.forName("gregtech.api.interfaces.IConfigurationCircuitSupport",false,loader);
            if(!support.isInstance(meta)||!Boolean.TRUE.equals(call(meta,new Class<?>[0],new Object[0],"allowSelectCircuit"))){return -1;}
            if(call(meta,new Class<?>[0],new Object[0],"getBaseMetaTileEntity")!=inventory){throw failure("GT虚拟槽所属机器已改变");}
            int slot=integer(call(meta,new Class<?>[0],new Object[0],"getCircuitSlot"));
            if(slot<0||slot>=size(inventory)){throw failure("GT虚拟电路能力返回了无效槽号");}
            return slot;
        }
        @Override public Value describeVirtual(Object stack,int limit)throws ReflectiveOperationException {
            requireContents();
            if(stack==null){return Value.virtual("clear",limit);}
            Object guard=freeze(stack);
            Object item=call(stack,new Class<?>[0],new Object[0],"getItem","func_77973_b");
            Class<?> circuit=Class.forName("gregtech.common.items.ItemIntegratedCircuit",false,stack.getClass().getClassLoader());
            int setting=integer(call(stack,new Class<?>[0],new Object[0],"getItemDamage","func_77960_j"));
            if(!circuit.isInstance(item)||integer(field(stack,"stackSize","field_77994_a"))!=0
                    ||field(stack,"stackTagCompound","field_77990_d")!=null||setting<1||setting>24||!stable(guard)){
                throw failure("GT虚拟电路槽包含实体物品或未知配置");
            }
            return Value.virtual("circuit:"+setting,limit);
        }
        @Override public Object virtualOwner(Object inventory)throws ReflectiveOperationException {
            return call(inventory,new Class<?>[0],new Object[0],"getMetaTileEntity");
        }
        @Override public Value describe(Object stack,int limit)throws ReflectiveOperationException {
            requireContents();
            DeepStorageSlot deep=stack instanceof DeepStorageSlot?(DeepStorageSlot)stack:null;
            if(stack==null||deep!=null&&deep.count==0){return new Value(null,0,64,limit);}
            Object guard=freeze(stack);int count=deep==null?integer(field(stack,"stackSize","field_77994_a")):deep.count;
            // 仓储可展示大堆叠；只在隔离副本把数量归一成1复用完整identity算法，不改变原栈。
            Object isolated=copy(stack,1),isolatedGuard=freeze(isolated);Map<String,Object> data=items.item(isolated);
            if(!stable(guard)||!stable(isolatedGuard)){throw failure("通用物品身份读取改变原始栈或隔离副本");}
            return new Value((String)data.get("identity"),count,integer(data.get("stackLimit")),limit);
        }
        @Override public Object freeze(Object stack)throws ReflectiveOperationException{
            requireContents();if(stack instanceof DeepStorageSlot){
                DeepStorageSlot deep=(DeepStorageSlot)stack;return new DeepGuard(deep,items.freeze(deep.prototype));
            }
            return items.freeze(stack);
        }
        private static final class DeepGuard {
            final DeepStorageSlot slot;final Object guard;
            DeepGuard(DeepStorageSlot slot,Object guard){this.slot=slot;this.guard=guard;}
        }
        @Override public boolean sameFrozenContents(Object first,Object last)throws ReflectiveOperationException {
            if(first instanceof DeepGuard||last instanceof DeepGuard){
                if(!(first instanceof DeepGuard&&last instanceof DeepGuard)){return false;}
                DeepGuard a=(DeepGuard)first,b=(DeepGuard)last;
                return DeepStorageSlot.samePosition(a.slot,b.slot)&&a.slot.count==b.slot.count&&sameFrozenContents(a.guard,b.guard);
            }
            if(first==null||last==null){return first==last;}
            return ((FurnaceReader.NativeStackState)first).sameContents((FurnaceReader.NativeStackState)last);
        }
        @Override public boolean stable(Object guard)throws ReflectiveOperationException{
            requireContents();return items.stable(guard instanceof DeepGuard?((DeepGuard)guard).guard:guard);
        }
        @Override public Object copy(Object stack,int count)throws ReflectiveOperationException {
            requireContents();
            if(stack instanceof DeepStorageSlot){stack=((DeepStorageSlot)stack).prototype;}
            if(count==0){return null;}Object result=items.copy(stack);
            if(result==null||result==stack||field(stack,"stackTagCompound","field_77990_d")!=null&&field(stack,"stackTagCompound","field_77990_d")==field(result,"stackTagCompound","field_77990_d")){throw failure("通用原生copy共享栈或NBT");}
            findField(result,"stackSize","field_77994_a").setInt(result,count);return result;
        }
        @Override public boolean extractAllowed(Object inventory,Endpoint e,Object stack)throws ReflectiveOperationException {
            requireContents();
            if(DeepStorageSlot.supported(inventory)){
                DeepStorageSlot deep=DeepStorageSlot.read(inventory,e.slot,player,world,remote);
                if(deep==null||deep.count==0||!deep.allowsMember(inventory,player,stack)){return false;}
            }
            return (!sidedType.isInstance(inventory)||Boolean.TRUE.equals(call(inventory,new Class<?>[]{int.class,stackType,int.class},new Object[]{e.slot,stack,e.side},"canExtractItem","func_102008_b")))&&edit(e,stack);
        }
        @Override public boolean insertAllowed(Object inventory,Endpoint e,Object stack)throws ReflectiveOperationException {
            requireContents();
            if(DeepStorageSlot.supported(inventory)){return false;}
            return Boolean.TRUE.equals(call(inventory,new Class<?>[]{int.class,stackType},new Object[]{e.slot,stack},"isItemValidForSlot","func_94041_b"))
                    &&(!sidedType.isInstance(inventory)||Boolean.TRUE.equals(call(inventory,new Class<?>[]{int.class,stackType,int.class},new Object[]{e.slot,stack,e.side},"canInsertItem","func_102007_a")))
                    &&edit(e,stack);
        }
        private boolean edit(Endpoint e,Object stack)throws ReflectiveOperationException {
            if(e.doubleChestAxis!=0){return chestPair!=null&&edit(chestPair.half(e.slot>=27),stack);}
            return e.playerUuid!=null||Boolean.TRUE.equals(call(player,new Class<?>[]{int.class,int.class,int.class,int.class,stackType},new Object[]{e.x,e.y,e.z,e.side<0?1:e.side,stack},"canPlayerEdit","func_82247_a"));}
        @Override public Object decr(Object inventory,int slot,int count)throws ReflectiveOperationException{requireContents();return call(inventory,new Class<?>[]{int.class,int.class},new Object[]{slot,count},"decrStackSize","func_70298_a");}
        @Override public void put(Object inventory,int slot,Object stack)throws ReflectiveOperationException {requireContents();call(inventory,new Class<?>[]{int.class,stackType},new Object[]{slot,stack},"setInventorySlotContents","func_70299_a");}
        @Override public void dirty(Object inventory)throws ReflectiveOperationException {
            requireContents();
            call(inventory,new Class<?>[0],new Object[0],"markDirty","func_70296_d");
            if(inventory==bag){call(defaults,new Class<?>[0],new Object[0],"detectAndSendChanges","func_75142_b");}
        }
    }
    static Object field(Object object,String...names)throws ReflectiveOperationException{return findField(object,names).get(object);}
    private static Field findField(Object object,String...names)throws ReflectiveOperationException {
        ConcurrentMap<List<String>,Field> cache=FIELDS.get(object.getClass());List<String> key=Arrays.asList(names.clone());Field cached=cache.get(key);
        if(cached!=null){return cached;}
        for(Class<?> type=object.getClass();type!=null;type=type.getSuperclass()){
            for(String name:names){
                try{Field result=type.getDeclaredField(name);result.setAccessible(true);Field prior=cache.putIfAbsent(key,result);return prior==null?result:prior;}
                catch(NoSuchFieldException absent){/* 正规MCP/SRG别名。 */}
            }
        }
        throw new NoSuchFieldException(names[0]);
    }
    static Object call(Object object,Class<?>[] params,Object[] args,String...names)throws ReflectiveOperationException {
        return findMethod(object.getClass(),params,names).invoke(object,args);
    }
    private static Method findMethod(Class<?> type,Class<?>[] params,String...names)throws ReflectiveOperationException {
        ConcurrentMap<MethodKey,Method> cache=METHODS.get(type);MethodKey key=new MethodKey(params,names);Method cached=cache.get(key);
        if(cached!=null){return cached;}
        for(String name:names){
            try{Method result=type.getMethod(name,params);Method prior=cache.putIfAbsent(key,result);return prior==null?result:prior;}
            catch(NoSuchMethodException absent){/* 正规MCP/SRG别名。 */}
        }
        throw new NoSuchMethodException(names[0]);
    }
    private static final class MethodKey {
        private final Class<?>[] parameters;private final String[] names;
        MethodKey(Class<?>[] parameters,String[] names){this.parameters=parameters.clone();this.names=names.clone();}
        @Override public int hashCode(){return 31*Arrays.hashCode(parameters)+Arrays.hashCode(names);}
        @Override public boolean equals(Object other){if(!(other instanceof MethodKey)){return false;}MethodKey key=(MethodKey)other;return Arrays.equals(parameters,key.parameters)&&Arrays.equals(names,key.names);}
    }
    private static int integer(Object value)throws ReflectiveOperationException {if(!(value instanceof Integer)){throw failure("库存接口整数类型无效");}return (Integer)value;}
    private static double number(Object value)throws ReflectiveOperationException {if(!(value instanceof Double)){throw failure("玩家位置类型无效");}return (Double)value;}
    private static ReflectiveOperationException failure(String message){return new ReflectiveOperationException(message);}
}
