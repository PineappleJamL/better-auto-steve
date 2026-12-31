package org.betterautosteve.client;

import org.betterautosteve.inventory.InteractionReach;
import org.betterautosteve.inventory.WorkbenchAdapter;
import org.betterautosteve.inventory.VanillaDoubleChest;
import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.NativeBlockAccess;
import org.betterautosteve.inventory.GenericInventoryPort;
import org.betterautosteve.inventory.GtSteamFurnaceInventory;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.CatalystRouteBindings;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** 服务端正规配置窗口的所有权；票据只携带纯数据，不授予库存操作。 */
final class NativeConfigurationWindow {
    enum State { WAITING, OPEN, INTERACTING, CLOSED, FAILED }
    static final class SlotMapping {
        final int windowSlot, physicalSlot;
        final boolean playerInventory;
        SlotMapping(int windowSlot,int physicalSlot,boolean playerInventory) {
            this.windowSlot=windowSlot;this.physicalSlot=physicalSlot;this.playerInventory=playerInventory;
        }
        @Override public boolean equals(Object other) {
            if(!(other instanceof SlotMapping)){return false;}
            SlotMapping value=(SlotMapping)other;
            return windowSlot==value.windowSlot&&physicalSlot==value.physicalSlot&&playerInventory==value.playerInventory;
        }
        @Override public int hashCode(){return (windowSlot*31+physicalSlot)*31+(playerInventory?1:0);}
    }
    static final class Ticket {
        final ConfigurationRead.Request request;
        final long generation,validatedNanos;
        final int windowId,machineSlotCount;
        final int catalystSlot;
        final ConfigurationRead.Kind kind;
        final State state;
        final String error;
        final List<SlotMapping> slots;
        final Map<Integer,List<Integer>> accessibleSides;
        final GenericFluidPort.Address confirmedFluid;
        final List<Integer> catalystInputs;
        final Endpoint confirmedCatalystSlot;
        Ticket(ConfigurationRead.Request request,long generation,int windowId,int machineSlotCount,
                State state,String error,List<SlotMapping> slots) {
            this(request,generation,windowId,machineSlotCount,state,error,slots,Collections.<Integer,List<Integer>>emptyMap());
        }
        Ticket(ConfigurationRead.Request request,long generation,int windowId,int machineSlotCount,
                State state,String error,List<SlotMapping> slots,Map<Integer,List<Integer>> accessibleSides) {
            this(request,generation,windowId,machineSlotCount,state,error,slots,accessibleSides,null);
        }
        Ticket(ConfigurationRead.Request request,long generation,int windowId,int machineSlotCount,State state,String error,
                List<SlotMapping> slots,Map<Integer,List<Integer>> accessibleSides,GenericFluidPort.Address fluid){
            this(request,generation,windowId,machineSlotCount,state,error,slots,accessibleSides,fluid,-1);
        }
        Ticket(ConfigurationRead.Request request,long generation,int windowId,int machineSlotCount,State state,String error,
                List<SlotMapping> slots,Map<Integer,List<Integer>> accessibleSides,GenericFluidPort.Address fluid,int catalystSlot){
            this(request,generation,windowId,machineSlotCount,state,error,slots,accessibleSides,fluid,catalystSlot,
                    Collections.emptyList(),null);
        }
        Ticket(ConfigurationRead.Request request,long generation,int windowId,int machineSlotCount,State state,String error,
                List<SlotMapping> slots,Map<Integer,List<Integer>> accessibleSides,GenericFluidPort.Address fluid,int catalystSlot,
                List<Integer> catalystInputs,Endpoint confirmedCatalystSlot){
            confirmedFluid=fluid;
            this.catalystSlot=catalystSlot;
            this.catalystInputs=Collections.unmodifiableList(new ArrayList<>(catalystInputs));
            this.confirmedCatalystSlot=confirmedCatalystSlot;
            this.request=request;this.generation=generation;validatedNanos=System.nanoTime();this.windowId=windowId;this.machineSlotCount=machineSlotCount;
            kind=request.kind;this.state=state;this.error=error;
            this.slots=Collections.unmodifiableList(new ArrayList<SlotMapping>(slots));
            Map<Integer,List<Integer>> frozen=new java.util.LinkedHashMap<Integer,List<Integer>>();
            for(Map.Entry<Integer,List<Integer>> entry:accessibleSides.entrySet()){
                frozen.put(entry.getKey(),Collections.unmodifiableList(new ArrayList<Integer>(entry.getValue())));
            }
            this.accessibleSides=Collections.unmodifiableMap(frozen);
        }
    }
    static final class Frame {
        final int windowId;
        final List<SlotMapping> slots;
        final List<Object> nativeSlots;
        final GtNativeConfigurationSlots.Snapshot gt;
        final GenericNativeConfigurationSlots.Snapshot generic;
        final int genericCount;
        Frame(int windowId,List<SlotMapping> slots,List<Object> nativeSlots) {
            this(windowId,slots,nativeSlots,null);
        }
        Frame(int windowId,List<SlotMapping> slots,List<Object> nativeSlots,GtNativeConfigurationSlots.Snapshot gt) {
            this(windowId,slots,nativeSlots,gt,null,0);
        }
        Frame(int windowId,List<SlotMapping> slots,List<Object> nativeSlots,int genericCount) {
            this(windowId,slots,nativeSlots,null,null,genericCount);
        }
        Frame(int windowId,List<SlotMapping> slots,List<Object> nativeSlots,GtNativeConfigurationSlots.Snapshot gt,
                GenericNativeConfigurationSlots.Snapshot generic,int genericCount) {
            this.windowId=windowId;this.slots=new ArrayList<SlotMapping>(slots);this.nativeSlots=new ArrayList<Object>(nativeSlots);this.gt=gt;
            this.generic=generic;this.genericCount=genericCount;
        }
    }
    interface Access {
        Object world()throws Exception;
        Object currentContainer()throws Exception;
        Object defaultContainer()throws Exception;
        boolean cursorEmpty()throws Exception;
        boolean clean(Object container)throws Exception;
        Object validate(ConfigurationRead.Request request)throws Exception;
        default boolean interactionAllowed(ConfigurationRead.Request request,Object tile,Object window)throws Exception {
            return validate(request)==tile&&currentContainer()==window;
        }
        void read(ConfigurationRead.Request request)throws Exception;
        default GenericInventoryPort.Layout inventoryLayout(){return null;}
        default Map<Integer,List<Integer>> configurationSides(ConfigurationRead.Request request,int count)throws Exception{return Collections.emptyMap();}
        default void checkActivation(ConfigurationRead.Request request)throws Exception { }
        default void verifyActivation(ConfigurationRead.Request request)throws Exception { }
        default Object catalystMachine(Object tile,Endpoint station)throws Exception {return null;}
        default NativeCatalystSlot.InputLayout catalystLayout(Object tile)throws Exception {return null;}
        default boolean catalystConfigurationContainer(Object container){return false;}
        default boolean catalystConfigurationSlot(Object nativeSlot)throws Exception {return false;}
        void open(ConfigurationRead.Request request,Object tile)throws Exception;
        default void openCatalystMui1(ConfigurationRead.Request request,Object tile)throws Exception {
            throw failure("无法打开催化剂的原生机器窗口。");
        }
        default boolean manualOpen(ConfigurationRead.Request request,Object tile)throws Exception{return false;}
        boolean owns(Object container,Object tile,ConfigurationRead.Kind kind)throws Exception;
        Frame frame(Object container,Object tile,ConfigurationRead.Kind kind)throws Exception;
        default boolean closingIdentity(Frame opened,Object container,Object tile,ConfigurationRead.Kind kind)throws Exception {
            Frame now=frame(container,tile,kind);
            return now!=null&&now.windowId==opened.windowId&&now.slots.equals(opened.slots)&&sameReferences(now.nativeSlots,opened.nativeSlots)
                    &&opened.genericCount==now.genericCount&&(opened.gt==null?now.gt==null:opened.gt.sameIdentity(now.gt))
                    &&(opened.generic==null?now.generic==null:opened.generic.sameIdentity(now.generic));
        }
        default GenericFluidPort.Observation confirmedFluid(ConfigurationRead.Request request)throws Exception{return null;}
        void close()throws Exception;
    }
    private final Access access;
    private final Object world;
    private final ConfigurationRead.Request request;
    private final long generation;
    private final boolean automation;
    private final Endpoint catalystEndpoint;
    private final String catalystIdentity;
    private final long catalystQuantity;
    private final BooleanSupplier authorized;
    private Object catalystMachine;
    private NativeCatalystSlot.InputLayout configurationCatalystLayout;
    private List<Integer> catalystInputs=Collections.emptyList();
    private Endpoint confirmedCatalystSlot;
    private final Thread owner=Thread.currentThread();
    private Object tile,container,defaults,openedContainer;
    private Frame opened;
    private GenericFluidPort.Observation confirmedFluid;
    GenericFluidPort.Observation confirmedObservation(){thread();return confirmedFluid;}
    private GenericInventoryPort.Layout openedLayout;
    private Map<Integer,List<Integer>> openedSides=Collections.emptyMap();
    private Ticket published;
    private NativeCatalystSlot catalystSlot;
    private boolean attempted,nativeOpenAttempted;
    NativeConfigurationWindow(Object player,Object world,ConfigurationRead.Request request,long generation)throws ReflectiveOperationException {
        this(new ReflectiveAccess(player,world,false),world,request,generation);
    }
    NativeConfigurationWindow(Access access,Object world,ConfigurationRead.Request request,long generation) {
        this(access,world,request,generation,null,null,0,null);
    }
    NativeConfigurationWindow(Access access,Object world,ConfigurationRead.Request request,long generation,
            Endpoint endpoint,String identity,long quantity,BooleanSupplier authorized) {
        if(access==null||world==null||request==null||generation<0||request.kind==ConfigurationRead.Kind.WORKBENCH){
            throw new IllegalArgumentException("缺少原生配置窗口上下文");
        }
        automation=endpoint!=null;
        if(automation&&(!request.nativeSlotWindow||request.catalystConfiguration||request.kind!=ConfigurationRead.Kind.INVENTORY
                ||identity==null||identity.isEmpty()||quantity<1||quantity>64||authorized==null
                ||!request.worldKey.equals(endpoint.worldKey)||request.dimension!=endpoint.dimension
                ||request.x!=endpoint.x||request.y!=endpoint.y||request.z!=endpoint.z)){
            throw new IllegalArgumentException("催化剂窗口需要匹配已授权的原生输入槽");
        }
        this.access=access;this.world=world;this.request=request;this.generation=generation;
        catalystEndpoint=endpoint;catalystIdentity=identity;catalystQuantity=quantity;this.authorized=authorized;
    }
    static NativeConfigurationWindow forCatalyst(Object player,Object world,ConfigurationRead.Request request,long generation,
            CatalystRouteBindings.Stage stage,CatalystLedger.Debt permit,BooleanSupplier authorized)
            throws ReflectiveOperationException {
        if(stage==null||!stage.permits(permit)){throw failure("所选物品没有已验证的催化剂槽");}
        return new NativeConfigurationWindow(new ReflectiveAccess(player,world,true),world,request,generation,
                permit.slot,permit.identity,permit.amount,authorized);
    }
    static NativeConfigurationWindow forInputCleanup(Object player,Object world,ConfigurationRead.Request request,long generation,
            Endpoint endpoint,String identity,int quantity,BooleanSupplier authorized)throws ReflectiveOperationException {
        return new NativeConfigurationWindow(new ReflectiveAccess(player,world,true),world,request,generation,
                endpoint,identity,quantity,authorized);
    }
    NativeCatalystSlot bindCatalystSlot(Object player,java.util.function.Predicate<Ticket> clientConfirmed)throws Exception {
        thread();
        if(!automation||catalystSlot!=null||published==null||published.state!=State.OPEN||tick().state!=State.OPEN
                ||!clientConfirmed.test(published)){
            throw failure("催化剂槽与有效操作窗口不匹配");
        }
        catalystSlot=new NativeCatalystSlot(player,world,tile,container,catalystEndpoint,catalystIdentity,catalystQuantity,
                ()->published!=null&&published.state==State.OPEN&&authorized.getAsBoolean()&&clientConfirmed.test(published));
        return catalystSlot;
    }
    private void validateCatalystMachine()throws Exception {
        if(request.catalystConfiguration){
            NativeCatalystSlot.InputLayout selected=access.catalystLayout(tile);
            if(selected==null||configurationCatalystLayout!=null&&!configurationCatalystLayout.matches(selected)){
                throw failure("催化剂配置的机器或输入范围已改变");
            }
            configurationCatalystLayout=selected;
            return;
        }
        if(!automation){return;}
        if(!authorized.getAsBoolean()){throw failure("催化剂窗口的任务授权已失效");}
        Object selected=access.catalystMachine(tile,catalystEndpoint);
        if(selected==null||catalystMachine!=null&&selected!=catalystMachine){
            throw failure("催化剂输入槽或 GT 元机器已改变");
        }
        catalystMachine=selected;
    }
    void open()throws Exception {open(null);}
    void open(NativeConfigurationWindow previous)throws Exception {
        thread();if(attempted){throw failure("同一配置窗口不能重复打开");}attempted=true;
        try {
            if(request.expired(System.nanoTime())){throw failure("原生开窗请求已超过5秒");}
            defaults=access.defaultContainer();preflight();
            tile=access.validate(request);if(tile==null){throw failure("原生机器未通过近距核验");}
            validateCatalystMachine();
            if(previous!=null&&(!automation||!previous.automation||previous.world!=world||previous.tile!=tile
                    ||previous.catalystMachine!=catalystMachine||previous.defaults!=defaults
                    ||previous.published==null||previous.published.state!=State.CLOSED)){
                throw failure("回到原位时催化剂机器、玩家容器或窗口已改变");
            }
            if(!automation&&!request.catalystConfiguration){
                access.read(request);
                openedLayout=access.inventoryLayout();
                if(openedLayout!=null){openedSides=access.configurationSides(request,openedLayout.slots.size());}
            }
            if(access.validate(request)!=tile){throw failure("开窗新读期间物理对象已改变");}preflight();
            if(!automation&&!request.catalystConfiguration&&access.manualOpen(request,tile)){publish(State.WAITING,"");return;}
            if(request.nativeSlotWindow){
                access.checkActivation(request);
                if(access.validate(request)!=tile){throw failure("交互回调期间机器已改变");}
                validateCatalystMachine();
                access.verifyActivation(request);
                preflight();
            }
            nativeOpenAttempted=true;
            if(automation){access.openCatalystMui1(request,tile);}else{access.open(request,tile);}
            captureOpened();
            validateCatalystMachine();
            if(access.validate(request)!=tile||access.currentContainer()!=container||access.defaultContainer()!=defaults
                    ||access.world()!=world||!access.cursorEmpty()||!access.clean(container)){
                throw failure("原生开窗期间实体、身份、cursor或拖拽已变化");
            }
            publish(State.OPEN,"");
        }catch(Exception|LinkageError error){fail(error);throw error;}
    }
    Ticket tick()throws Exception {
        thread();if(published==null||published.state!=State.OPEN&&published.state!=State.WAITING&&published.state!=State.INTERACTING){throw failure("原生配置窗口没有有效所有权");}
        try {
            if(access.world()!=world){throw failure("原生配置窗口世界已变化");}
            Object current=access.currentContainer();
            if(published.state==State.WAITING){
                if(current==defaults){preflight();return published;}
                if(!access.cursorEmpty()||!access.clean(current)||access.validate(request)!=tile){
                    throw failure("手动打开的窗口与当前配置对象或权限不符");
                }
                captureOpened();
                if(access.validate(request)!=tile||access.currentContainer()!=container||!access.cursorEmpty()||!access.clean(container)){
                    throw failure("接管期间原生窗口或权限已改变");
                }
                publish(State.OPEN,"");
                return published;
            }
            if(catalystSlot!=null&&catalystSlot.needsReview()){throw failure("催化剂搬运结果待核对");}
            if(current==defaults&&access.cursorEmpty()&&access.clean(defaults)){validateClosingScope();container=null;publish(State.CLOSED,"");return published;}
            if(current!=container){throw failure("原生配置窗口已被其它窗口替换");}
            // 玩家在原生窗口拿取、分堆或拖动物品时，暂停发布可绑定的槽位凭据。
            if(request.nativeSlotWindow&&!automation&&(!access.cursorEmpty()||!access.clean(container))){
                if(!access.interactionAllowed(request,tile,container)){throw failure("原生操作期间机器或玩家的访问权限已变化");}
                publish(State.INTERACTING,"");return published;
            }
            if(!access.cursorEmpty()||!access.clean(container)||access.validate(request)!=tile){throw failure("窗口cursor、拖拽、权限或物理对象已失效");}
            validateCatalystMachine();
            Frame now=access.frame(container,tile,request.kind);validateFrame(now);
            if(now.windowId!=opened.windowId||!now.slots.equals(opened.slots)||!sameReferences(now.nativeSlots,opened.nativeSlots)
                    ||opened.gt!=null&&!opened.gt.sameIdentity(now.gt)||opened.gt==null&&now.gt!=null
                    ||opened.genericCount!=now.genericCount||opened.generic!=null&&!opened.generic.sameIdentity(now.generic)
                    ||opened.generic==null&&now.generic!=null){
                throw failure("原生窗口ID或完整物理槽映射已变化");
            }
            if(request.catalystConfiguration&&!catalystInputs.equals(currentCatalystInputs())){
                throw failure("催化剂配置的机器或输入范围已改变");
            }
            if(access.currentContainer()!=container||access.defaultContainer()!=defaults||access.world()!=world
                    ||!access.cursorEmpty()||!access.clean(container)){throw failure("窗口核验回调后scope或cursor已变化");}
            publish(State.OPEN,"");
            return published;
        }catch(Exception|LinkageError error){fail(error);throw error;}
    }
    /** 只释放已认领的任务窗口。超距时不调用机器接口，不确认配置或搬运结果。 */
    void releaseForMovement()throws Exception {
        thread();
        if(!automation||published==null||published.state!=State.OPEN||access.world()!=world
                ||access.defaultContainer()!=defaults||!access.cursorEmpty()){
            throw failure("不能释放未认领、已换世界或光标持物的自动窗口");
        }
        closeOwned();
        preflight();
        publish(State.CLOSED,"");
    }
    void close()throws Exception {close(false);}
    void close(boolean save)throws Exception {close(save,-1);}
    void close(boolean save,int catalystSelection)throws Exception {
        thread();if(published!=null&&published.state==State.CLOSED){return;}
        try {
            if(catalystSelection>=0&&(!save||!request.catalystConfiguration||published==null
                    ||published.state!=State.OPEN||access.currentContainer()!=container||!catalystInputs.contains(catalystSelection))){
                throw failure("催化剂绑定未取得当前原生窗口的输入槽确认");
            }
            if(published!=null&&published.state==State.OPEN){validateClosingScope();}
            if(catalystSelection>=0&&(!currentCatalystInputs().contains(catalystSelection)||access.currentContainer()!=container)){
                throw failure("催化剂配置窗口在关闭核验期间已改变");
            }
            closeOwned();
            if(container!=null){throw failure("原生关闭握手尚未确认");}
            if(automation){preflight();}
            if(published!=null&&published.state==State.OPEN){validateClosingScope();}
            if(save&&request.kind==ConfigurationRead.Kind.FLUID){
                if(published==null||published.state!=State.OPEN){throw failure("液格绑定时窗口或光标已变化");}
                GenericFluidPort.Observation selected=access.confirmedFluid(request);
                if(selected==null||access.validate(request)!=tile||!access.closingIdentity(opened,openedContainer,tile,request.kind)
                        ||access.world()!=world||access.currentContainer()!=defaults||access.defaultContainer()!=defaults
                        ||!access.cursorEmpty()||!access.clean(defaults)){
                    throw failure("液格关闭时未确认实际方向或方块已更换");
                }
                confirmedFluid=selected;
            }
            if(catalystSelection>=0){
                preflight();
                confirmedCatalystSlot=Endpoint.inventory(request.worldKey,request.dimension,request.x,request.y,request.z,
                        opened.genericCount,catalystSelection,request.side);
            }
            publish(State.CLOSED,published==null?"":published.error);
        }catch(Exception|LinkageError error){publish(State.FAILED,message(error));throw error;}
    }
    private void validateClosingScope()throws Exception {
        if(access.world()!=world||access.defaultContainer()!=defaults||access.validate(request)!=tile
                ||access.world()!=world||access.defaultContainer()!=defaults||!access.cursorEmpty()){
            throw failure("关闭时机器、权限、世界或默认容器已变化，不能保存该配置");
        }
        Object current=access.currentContainer();
        if(current!=container&&current!=defaults||!access.clean(current)){throw failure("关闭时原生窗口或拖拽状态已变化");}
        if(opened!=null&&!access.closingIdentity(opened,openedContainer,tile,request.kind)){
            throw failure("关闭时完整原生槽图、meta、handler或原数组已变化，不能保存旧配置");
        }
        if(request.catalystConfiguration){validateCatalystMachine();}
        if(openedLayout!=null){
            if(!openedSides.equals(access.configurationSides(request,openedLayout.slots.size()))
                    ||access.validate(request)!=tile){
                throw failure("关闭时通用库存布局、可访问槽或站点发生变化");
            }
        }
        if(access.currentContainer()!=current||access.world()!=world||access.defaultContainer()!=defaults||!access.cursorEmpty()){
            throw failure("关闭核验回调后scope已变化");
        }
    }
    Ticket ticket(){thread();return published;}
    static boolean acceptsCatalystSelection(Ticket current,Ticket selected,int slot){
        return current!=null&&selected!=null&&current.request.catalystConfiguration
                &&current.state==State.OPEN&&selected.state==State.OPEN
                &&current.request==selected.request&&current.generation==selected.generation
                &&current.windowId>0&&current.windowId==selected.windowId
                &&current.catalystInputs.contains(slot)&&selected.catalystInputs.contains(slot)
                &&System.nanoTime()-selected.validatedNanos<=2000000000L;
    }
    private void preflight()throws Exception {
        if(access.world()!=world||defaults==null||access.defaultContainer()!=defaults||access.currentContainer()!=defaults
                ||!access.cursorEmpty()||!access.clean(defaults)){throw failure("开窗前须同世界、默认窗口、空cursor且无拖拽");}
    }
    private void captureOpened()throws Exception {
        Object current=access.currentContainer();
        if(current==null||current==defaults||!access.owns(current,tile,request.kind)){throw failure("原生打开未得到同一机器的标准Container");}
        // 先保存已证明的窗口句柄；后续槽图认证失败也不能遗失正规关闭的责任。
        container=current;openedContainer=current;opened=access.frame(container,tile,request.kind);validateFrame(opened);
        if(request.catalystConfiguration){
            if(!access.catalystConfigurationContainer(current)){throw failure("无法核对催化剂的原生机器窗口。");}
            if(opened.genericCount!=configurationCatalystLayout.count){throw failure("窗口物品槽数与机器库存不一致。");}
            catalystInputs=currentCatalystInputs();
            if(catalystInputs.isEmpty()){throw failure("该原生窗口没有可配置的催化剂输入槽");}
        }
    }
    private List<Integer> currentCatalystInputs()throws Exception {
        List<Integer> selected=new ArrayList<>();
        for(int i=0;i<opened.slots.size();i++){
            SlotMapping slot=opened.slots.get(i);
            if(!slot.playerInventory&&slot.physicalSlot>=configurationCatalystLayout.first
                    &&slot.physicalSlot<configurationCatalystLayout.end&&access.catalystConfigurationSlot(opened.nativeSlots.get(i))){
                selected.add(slot.physicalSlot);
            }
        }
        return selected;
    }
    private void validateFrame(Frame frame) {
        if(request.kind==ConfigurationRead.Kind.FLUID){
            if(frame==null||frame.windowId<1||frame.windowId>100||frame.nativeSlots.size()!=1||frame.nativeSlots.get(0)==null){
                throw failure("原生流体窗口未确认实体液格");
            }
            return;
        }
        if(request.kind==ConfigurationRead.Kind.INVENTORY){
            if(frame==null||frame.windowId<1||frame.windowId>100||frame.genericCount<1||frame.genericCount>4096
                    ||frame.slots.isEmpty()||frame.slots.size()>4132||frame.slots.size()!=frame.nativeSlots.size()){
                throw failure("通用原生窗口缺少完整布局或真实显示映射");
            }
            if(automation&&(frame.genericCount!=catalystEndpoint.inventorySlots||frame.slots.stream().noneMatch(
                    slot->slot!=null&&!slot.playerInventory&&slot.physicalSlot==catalystEndpoint.slot))){
                throw failure("原生窗口缺少已授权的催化剂物理槽");
            }
            HashSet<String> physical=new HashSet<String>();
            java.util.Set<Object> references=Collections.newSetFromMap(new java.util.IdentityHashMap<Object,Boolean>());
            if(openedLayout!=null&&openedLayout.slots.size()!=frame.genericCount){throw failure("完整库存槽数与显示映射不符");}
            for(int i=0;i<frame.slots.size();i++){
                SlotMapping slot=frame.slots.get(i);
                if(slot==null||slot.windowSlot!=i||slot.physicalSlot< -1||slot.physicalSlot>=(slot.playerInventory?36:frame.genericCount)
                        ||frame.nativeSlots.get(i)==null||!references.add(frame.nativeSlots.get(i))
                        ||(slot.physicalSlot<0?slot.playerInventory:!physical.add(slot.playerInventory+":"+slot.physicalSlot))){
                    throw failure("通用窗口物理槽重复、越界或含副手");
                }
            }
            return;
        }
        int count=machineSlots(),total=request.kind==ConfigurationRead.Kind.GT_STEAM_FURNACE?39:count+36;
        if(frame==null||frame.windowId<1||frame.windowId>100||frame.slots.size()!=total||frame.nativeSlots.size()!=total){
            throw failure("原生窗口ID或完整槽数未认证");
        }
        for(int i=0;i<total;i++){
            int local=i-count,physical=request.kind==ConfigurationRead.Kind.GT_STEAM_FURNACE?GtNativeConfigurationSlots.physicalIndex(i):i<count?i:local<27?local+9:local-27;
            SlotMapping expected=new SlotMapping(i,physical,request.kind==ConfigurationRead.Kind.GT_STEAM_FURNACE?i<36:i>=count);
            if(!expected.equals(frame.slots.get(i))||frame.nativeSlots.get(i)==null){throw failure("原生物理槽映射不完整");}
            for(int earlier=0;earlier<i;earlier++){if(frame.nativeSlots.get(i)==frame.nativeSlots.get(earlier)){throw failure("原生槽对象重复");}}
        }
    }
    private void closeOwned()throws Exception {
        if(container==null){return;}
        if(catalystSlot!=null&&catalystSlot.needsReview()){
            throw failure("催化剂搬运结果待核对，保留原窗口");
        }
        Object current=access.currentContainer();
        if(current==defaults){if(!access.cursorEmpty()){throw failure("窗口关闭后cursor非空");}container=null;return;}
        if(current!=container){throw failure("窗口已替换，不关闭他人的窗口");}
        if(access.world()!=world||(automation||!request.nativeSlotWindow)&&!access.cursorEmpty()){
            throw failure("世界已变化或cursor非空，拒绝可能移动物品的关闭");
        }
        if(automation&&!access.clean(container)){throw failure("原生窗口仍有拖拽，暂不关闭");}
        access.close();
        if(access.currentContainer()!=defaults||access.defaultContainer()!=defaults||access.world()!=world
                ||!access.cursorEmpty()||!access.clean(defaults)){throw failure("原生关闭后窗口、scope或cursor未确认");}
        container=null;
    }
    private void fail(Throwable error) {
        try {
            if(!automation&&!request.catalystConfiguration&&nativeOpenAttempted&&container==null&&tile!=null&&defaults!=null){
                Object current=access.currentContainer();
                if(current!=null&&current!=defaults&&access.owns(current,tile,request.kind)){container=current;}
            }
            closeOwned();
        }catch(Exception|LinkageError cleanup){error.addSuppressed(cleanup);}
        publish(State.FAILED,message(error));
    }
    private void publish(State state,String error) {
        published=new Ticket(request,generation,opened==null?0:opened.windowId,machineSlots(),state,error,
                opened==null?Collections.<SlotMapping>emptyList():opened.slots,
                openedSides,confirmedFluid==null?null:confirmedFluid.address,automation?catalystEndpoint.slot:-1,catalystInputs,confirmedCatalystSlot);
    }
    private int machineSlots(){return request.kind==ConfigurationRead.Kind.FLUID?0:request.kind==ConfigurationRead.Kind.INVENTORY?(opened==null?0:opened.genericCount):request.kind==ConfigurationRead.Kind.GT_STEAM_FURNACE?8:request.kind==ConfigurationRead.Kind.FURNACE?3:request.expectedDoubleChest!=null?54:27;}
    private void thread(){if(Thread.currentThread()!=owner){throw failure("原生窗口必须在创建它的服务端线程访问");}}
    private static boolean sameReferences(List<Object> first,List<Object> second){
        if(first.size()!=second.size()){return false;}for(int i=0;i<first.size();i++){if(first.get(i)!=second.get(i)){return false;}}return true;
    }
    private static String message(Throwable error){return error.getClass().getSimpleName()+": "+String.valueOf(error.getMessage());}
    private static IllegalStateException failure(String message){return new IllegalStateException(message);}

    static Method activationMethod(Object block)throws ReflectiveOperationException {
        return method(block.getClass(),new Class<?>[]{Class.forName("net.minecraft.world.World"),int.class,int.class,int.class,
                Class.forName("net.minecraft.entity.player.EntityPlayer"),int.class,float.class,float.class,float.class},
                "onBlockActivated","func_149727_a");
    }
    static boolean knownWindowActivation(String owner){
        return "cpw.mods.ironchest.BlockIronChest".equals(owner)||"net.minecraft.block.BlockHopper".equals(owner)
                ||"net.minecraft.block.BlockDispenser".equals(owner)||"net.minecraft.block.BlockBrewingStand".equals(owner);
    }
    static void openGtInventory(Object tile,Object player,Class<?> playerType)throws ReflectiveOperationException {
        ClassLoader loader=tile.getClass().getClassLoader();
        Class<?> tileType=Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity",false,loader);
        Class<?> metaType=Class.forName("gregtech.api.interfaces.metatileentity.IMetaTileEntity",false,loader);
        if(!tileType.isInstance(tile)){throw failure("GT原生开窗目标没有正规功能方块能力");}
        Object meta=tileType.getMethod("getMetaTileEntity").invoke(tile);
        if(!metaType.isInstance(meta)||metaType.getMethod("getBaseMetaTileEntity").invoke(meta)!=tile){
            throw failure("GT原生开窗元机器所属变化");
        }
        // 输入总线的专用物品页由GT选择MUI版本，强制旧入口会继承父类流体页。
        Method entry=meta.getClass().getMethod("openGui",playerType);
        if(Modifier.isStatic(entry.getModifiers())||entry.getReturnType()!=void.class){throw failure("GT原生开窗入口类型无效");}
        entry.invoke(meta,player);
    }

    /** 双端自动任务和手动配置快捷栏已满时复用单人的权限与开窗检查。绝不调用玩家持有物品的使用逻辑。 */
    static int openRemote(Object player,Object world,RemoteOpening.Request target)throws Exception {
        int x=target.x,y=target.y,z=target.z,d=target.dimension;
        ReflectiveAccess access=new ReflectiveAccess(player,world,target.task);
        Object defaults=access.defaultContainer();
        if(access.world()!=world||integer(value(player,"dimension","field_71093_bK"))!=d
                ||Boolean.TRUE.equals(value(player,"isDead","field_70128_L"))
                ||!access.reachable(x,y,z)||!access.canUsePosition(x,y,z)
                ||access.currentContainer()!=defaults||!access.cursorEmpty()||!access.clean(defaults)){return 0;}
        Object block=coords(world,x,y,z,"getBlock","func_147439_a");
        Object tile=coords(world,x,y,z,"getTileEntity","func_147438_o");
        if(RemoteOpening.kind(world,block,tile,x,y,z)!=target.kind){return 0;}
        Object uuid=value(player,"entityUniqueID","field_96093_i");
        String key="remote-window";
        boolean bench=target.kind==RemoteOpening.BENCH,gt=target.kind==RemoteOpening.GT;
        boolean inventory=gt||target.kind==RemoteOpening.INVENTORY;
        VanillaDoubleChest pair=target.kind==RemoteOpening.CHEST
                ?VanillaDoubleChest.find(world,tile,Endpoint.inventory(key,d,x,y,z,27,0,-1)):null;
        ConfigurationRead.Kind kind=bench?ConfigurationRead.Kind.WORKBENCH:inventory?ConfigurationRead.Kind.INVENTORY
                :target.kind==RemoteOpening.CHEST?ConfigurationRead.Kind.CHEST:ConfigurationRead.Kind.FURNACE;
        ConfigurationRead.Request request=ConfigurationRead.Request.nativeSlotWindow(key,key,key,uuid.toString(),key,
                d,x,y,z,target.id,kind,-1,inventory,pair==null?null:pair.anchor);
        WorkbenchAdapter table=bench
                ?new WorkbenchAdapter(player,key):null;
        Object owner=null;
        for(int pass=0;pass<2;pass++){
            if(bench){
                table.validate(Endpoint.block(key,d,x,y,z,WorkbenchAdapter.WORKBENCH,1,0,-1));
            }else{
                if(gt){GenericInventoryPort.requireExistingGtOwner(tile,uuid);}
                Object observed=access.validate(request);
                if(observed==null||pass>0&&owner!=observed||pair==null&&observed!=tile){return 0;}
                owner=observed;
            }
            if(pass==0){access.checkActivation(request);}
        }
        access.verifyActivation(request);
        if(access.activationTile!=tile||access.activationBlock!=block||access.currentContainer()!=defaults
                ||access.defaultContainer()!=defaults||!access.cursorEmpty()||!access.clean(defaults)
                ||Boolean.TRUE.equals(value(player,"isDead","field_70128_L"))){return 0;}
        if(bench||target.kind==RemoteOpening.CHEST){
            // 原版箱子必须由原生方块检查遮挡。匠魂仅允许 WorkbenchAdapter 已核准的合成站。
            InteractionReach.Hit hit=access.activation;
            Method activate=activationMethod(block);
            String source=activate.getDeclaringClass().getName();
            if(!"net.minecraft.block.BlockWorkbench".equals(source)&&!"net.minecraft.block.BlockChest".equals(source)
                    &&!"mantle.blocks.abstracts.InventoryBlock".equals(source)){return 0;}
            if(!Boolean.TRUE.equals(activate.invoke(block,world,x,y,z,player,hit.side,
                    (float)(hit.x-x),(float)(hit.y-y),(float)(hit.z-z)))){return 0;}
        }else{access.open(request,owner);}
        Object opened=access.currentContainer();
        if(opened==defaults||opened==null||access.world()!=world||!access.cursorEmpty()||!access.clean(opened)
                ||!Boolean.TRUE.equals(call(opened,new Class<?>[]{access.playerType},new Object[]{player},"canInteractWith","func_75145_c"))){return 0;}
        if(bench){
            if(tile==null?!"net.minecraft.inventory.ContainerWorkbench".equals(opened.getClass().getName())
                    :!"tconstruct.tools.inventory.CraftingStationContainer".equals(opened.getClass().getName())
                    ||value(opened,"logic")!=tile){return 0;}
        }else if(target.kind==RemoteOpening.CHEST||gt){
            // 原版双箱会在开窗时重新包装组合库存。对照两个实际方块而非包装对象地址。
            if(!ServerWindowIdentity.matches(opened,access.bag,tile,pair)){return 0;}
        }else if(!access.owns(opened,owner,kind)){return 0;}
        access.verifyActivation(request);
        return access.currentContainer()==opened?access.windowId.getInt(opened):0;
    }

    /** 配置读取不激活方块。权限事件和原生接口均可能改变上下文，回传前再次核对。 */
    static final class ProbeAccess {
        private final ReflectiveAccess access;
        private final ConfigurationRead.Request request;
        private final Object defaults,block;
        final Object tile;
        private final InteractionReach.Hit hit;
        static InteractionReach.Hit hit(Object player,ConfigurationRead.Request request){
            // 已绑定位置的候选容量只复核原面。新点选和原生开窗仍须视线。
            if(request.kind==ConfigurationRead.Kind.FLUID&&!request.automaticFluid&&!request.nativeSlotWindow){
                return InteractionReach.taskHit(player,request.x,request.y,request.z,null);
            }
            return InteractionReach.serverHit(player,request.x,request.y,request.z);
        }
        static boolean storageInRange(ConfigurationRead.Request request,double[] pos){
            double dx=pos[0]-request.x-0.5,dy=pos[1]-request.y-0.5,dz=pos[2]-request.z-0.5;
            return dx*dx+dy*dy+dz*dz<=2500;
        }
        static boolean layoutOnly(ConfigurationRead.Request request,Object tile,Object previous,boolean fluidHandler){
            return request.kind==ConfigurationRead.Kind.INVENTORY||request.kind==ConfigurationRead.Kind.FLUID_SOURCE_DISCOVERY
                    &&tile!=null&&tile==previous&&!fluidHandler;
        }
        ProbeAccess(Object player,Object world,ConfigurationRead.Request request,Object previous)throws Exception {
            this.request=request;
            access=new ReflectiveAccess(player,world,false);
            defaults=access.defaultContainer();
            int x=request.x,y=request.y,z=request.z;
            requirePlayer();
            block=coords(world,x,y,z,"getBlock","func_147439_a");
            tile=coords(world,x,y,z,"getTileEntity","func_147438_o");
            hit=hit(player,request);
            // 布局接口仅暴露槽位结构。普通仓储沿用 50 格限制，原生选槽另验视线。
            if(request.kind==ConfigurationRead.Kind.FLUID_SOURCE_DISCOVERY&&(previous==null||previous!=tile)){
                throw failure("本次仓储目标已变化，请重新选择");
            }
            if(hit==null&&!layoutOnly(request,tile,previous,Class.forName("net.minecraftforge.fluids.IFluidHandler").isInstance(tile))){
                throw failure("目标不在当前配置允许的操作范围内");
            }
            if(tile!=null){GenericInventoryPort.requireExistingGtOwner(tile,value(player,"entityUniqueID","field_96093_i"));}
            ReflectiveAccess.checkInteraction(player,access.playerType,world,x,y,z,hit==null?Math.max(0,request.side):hit.side);
            verify();
        }
        private void requirePlayer()throws Exception {
            Object player=access.player;
            if((request.kind==ConfigurationRead.Kind.INVENTORY&&!request.serialInventoryLayout
                    ||request.kind==ConfigurationRead.Kind.FLUID_SOURCE_DISCOVERY)&&!storageInRange(request,position(player))){
                throw failure("实际角色距仓储超过50格；未读取布局");
            }
            if(!access.canUsePosition(request.x,request.y,request.z)||access.world()!=access.expectedWorld
                    ||integer(value(player,"dimension","field_71093_bK"))!=request.dimension
                    ||!request.playerUuid.equals(String.valueOf(value(player,"entityUniqueID","field_96093_i")))
                    ||Boolean.TRUE.equals(value(player,"isDead","field_70128_L"))
                    ||defaults!=access.defaultContainer()||access.currentContainer()!=defaults
                    ||!access.cursorEmpty()||!access.clean(defaults)
                    ||!Boolean.TRUE.equals(coords(access.expectedWorld,request.x,request.y,request.z,"blockExists","func_72899_e"))){
                throw failure("配置时玩家、默认容器、区块或访问权限已变化");
            }
        }
        void verify()throws Exception {
            requirePlayer();
            int x=request.x,y=request.y,z=request.z;
            if(hit!=null&&!hit.sameHit(hit(access.player,request))
                    ||block!=coords(access.expectedWorld,x,y,z,"getBlock","func_147439_a")
                    ||tile!=coords(access.expectedWorld,x,y,z,"getTileEntity","func_147438_o")){
                throw failure("配置核验期间目标或位置已变化");
            }
        }
    }

    private static final class ReflectiveAccess implements Access {
        private final Object player,expectedWorld,bag;
        private final Class<?> playerType,serverPlayerType,containerType,chestContainerType,furnaceContainerType,
                chestType,furnaceType,slotType,furnaceSlotType,inventoryType;
        private final Field open,defaults,inventory,cursor,dragEvent,dragSlots,windowId,containerSlots,slotInventory,slotNumber,
                chestInventory,furnaceInventory;
        private final Method slotIndex,close,chestOpen,furnaceOpen;
        private GenericInventoryPort.Layout readLayout;
        private Boolean fluidInput;
        private VanillaDoubleChest openedPair;
        private final boolean task;
        ReflectiveAccess(Object player,Object world,boolean task)throws ReflectiveOperationException {
            this.task=task;
            playerType=Class.forName("net.minecraft.entity.player.EntityPlayer");
            serverPlayerType=Class.forName("net.minecraft.entity.player.EntityPlayerMP");
            if(player==null||player.getClass()!=serverPlayerType||world==null){throw failure("原生配置仅认证真实标准服务端玩家");}
            this.player=player;expectedWorld=world;
            containerType=Class.forName("net.minecraft.inventory.Container");chestContainerType=Class.forName("net.minecraft.inventory.ContainerChest");
            furnaceContainerType=Class.forName("net.minecraft.inventory.ContainerFurnace");
            chestType=Class.forName("net.minecraft.tileentity.TileEntityChest");furnaceType=Class.forName("net.minecraft.tileentity.TileEntityFurnace");
            slotType=Class.forName("net.minecraft.inventory.Slot");furnaceSlotType=Class.forName("net.minecraft.inventory.SlotFurnace");
            inventoryType=Class.forName("net.minecraft.entity.player.InventoryPlayer");
            inventory=raw(playerType,"inventory","field_71071_by");bag=inventory.get(player);
            if(bag==null||bag.getClass()!=inventoryType){throw failure("原生配置玩家库存类型未认证");}
            open=raw(playerType,"openContainer","field_71070_bA");defaults=raw(playerType,"inventoryContainer","field_71069_bz");
            cursor=raw(inventoryType,"itemStack","field_70457_g");
            dragEvent=raw(containerType,"dragEvent","field_94536_g");dragSlots=raw(containerType,"dragSlots","field_94537_h");
            windowId=raw(containerType,"windowId","field_75152_c");containerSlots=raw(containerType,"inventorySlots","field_75151_b");
            slotInventory=raw(slotType,"inventory","field_75224_c");slotNumber=raw(slotType,"slotNumber","field_75222_d");
            chestInventory=raw(chestContainerType,"lowerChestInventory","field_75155_e");
            furnaceInventory=raw(furnaceContainerType,"tileFurnace","field_75158_e");
            slotIndex=slotType.getDeclaredMethod("getSlotIndex");
            if(slotIndex.getReturnType()!=int.class||!Modifier.isPublic(slotIndex.getModifiers())||Modifier.isStatic(slotIndex.getModifiers())){
                throw failure("Forge物理槽索引接口未认证");
            }
            if(furnaceSlotType.getMethod("getSlotIndex").getDeclaringClass()!=slotType){throw failure("熔炉输出Slot覆盖了物理索引方法");}
            close=method(serverPlayerType,new Class<?>[0],"closeScreen","func_71053_j");
            chestOpen=method(serverPlayerType,new Class<?>[]{Class.forName("net.minecraft.inventory.IInventory")},"displayGUIChest","func_71007_a");
            furnaceOpen=method(serverPlayerType,new Class<?>[]{furnaceType},"displayGUIFurnace","func_146101_a");
            for(Method nativeEntry:new Method[]{close,chestOpen,furnaceOpen}){
                if(nativeEntry.getDeclaringClass()!=serverPlayerType||nativeEntry.getReturnType()!=void.class){throw failure("原生开关窗口方法归属未认证");}
            }
        }
        @Override public Object world()throws Exception {
            if(inventory.get(player)!=bag){throw failure("原生配置玩家背包对象已替换");}
            return value(player,"worldObj","field_70170_p");
        }
        @Override public Object currentContainer()throws Exception{return open.get(player);}
        @Override public Object catalystMachine(Object tile,Endpoint station)throws Exception {
            return NativeCatalystSlot.inputLayout(tile,station).meta;
        }
        @Override public NativeCatalystSlot.InputLayout catalystLayout(Object tile)throws Exception {
            return NativeCatalystSlot.inputLayout(tile);
        }
        @Override public boolean catalystConfigurationContainer(Object container){
            return NativeCatalystSlot.nativeConfigurationContainer(container);
        }
        @Override public boolean catalystConfigurationSlot(Object nativeSlot)throws Exception {
            return NativeCatalystSlot.nativeConfigurationSlot(currentContainer(),nativeSlot);
        }
        @Override public Object defaultContainer()throws Exception {
            Object result=defaults.get(player);
            if(result==null||result.getClass()!=Class.forName("net.minecraft.inventory.ContainerPlayer")){throw failure("玩家默认Container未认证");}
            return result;
        }
        @Override public boolean cursorEmpty()throws Exception{return inventory.get(player)==bag&&cursor.get(bag)==null;}
        @Override public boolean clean(Object container)throws Exception {
            if(container==null||!containerType.isInstance(container)||dragEvent.getInt(container)!=0){return false;}
            Object selected=dragSlots.get(container);
            return selected!=null&&selected.getClass()==HashSet.class&&((HashSet<?>)selected).isEmpty();
        }
        private boolean reachable(int x,int y,int z){
            return task?InteractionReach.canReach(player,x,y,z):InteractionReach.canSee(player,x,y,z);
        }
        private boolean reachable(ConfigurationRead.Request request){
            if(request.expectedDoubleChest==null){return reachable(request.x,request.y,request.z);}
            return task?InteractionReach.canReach(player,request.expectedDoubleChest):InteractionReach.canSee(player,request.expectedDoubleChest);
        }
        private boolean canUsePosition(int x,int y,int z)throws Exception {
            return Boolean.TRUE.equals(coords(expectedWorld,x,y,z,"blockExists","func_72899_e"))
                    &&NativeBlockAccess.allowed(expectedWorld,player,playerType,x,y,z);
        }
        @Override public boolean interactionAllowed(ConfigurationRead.Request request,Object tile,Object window)throws Exception {
            if(world()!=expectedWorld||currentContainer()!=window||integer(value(player,"dimension","field_71093_bK"))!=request.dimension
                    ||!request.playerUuid.equals(String.valueOf(value(player,"entityUniqueID","field_96093_i")))
                    ||!reachable(request)||!canUsePosition(request.x,request.y,request.z)){
                return false;
            }
            Object current=coords(expectedWorld,request.x,request.y,request.z,"getTileEntity","func_147438_o");
            if(openedPair==null){
                if(current!=tile){return false;}
            }else if(!openedPair.samePair(VanillaDoubleChest.find(expectedWorld,current,Endpoint.inventory(request.worldKey,request.dimension,request.x,request.y,request.z,27,0,-1)))
                    ||!canEditChest(openedPair.half(false))||!canEditChest(openedPair.half(true))){return false;}
            return Boolean.TRUE.equals(call(window,new Class<?>[]{playerType},new Object[]{player},"canInteractWith","func_75145_c"))
                    &&world()==expectedWorld&&currentContainer()==window
                    &&coords(expectedWorld,request.x,request.y,request.z,"getTileEntity","func_147438_o")==current;
        }
        @Override public Object validate(ConfigurationRead.Request request)throws Exception {
            Object uuid=value(player,"entityUniqueID","field_96093_i");double[] position=position(player);
            if(world()!=expectedWorld||Boolean.TRUE.equals(value(expectedWorld,"isRemote","field_72995_K"))
                    ||integer(value(player,"dimension","field_71093_bK"))!=request.dimension
                    ||uuid==null||uuid.getClass()!=UUID.class||!request.playerUuid.equals(uuid.toString())){
                throw failure("原生配置窗口玩家或世界身份已变化");
            }
            if(!task&&!reachable(request)){throw failure("当前位置看不到目标或超出原生交互距离");}
            if(request.nativeSlotWindow&&!canUsePosition(request.x,request.y,request.z)){
                throw failure("所选方块已卸载或领地不允许玩家使用");
            }
            if(request.kind==ConfigurationRead.Kind.FLUID){return inventoryPort(request).validateStation(inventoryAnchor(request));}
            if(request.kind==ConfigurationRead.Kind.INVENTORY){
                return request.automaticInventory?inventoryPort(request).validateAutomaticStation(inventoryAnchor(request)):
                        inventoryPort(request).validateStation(inventoryAnchor(request));
            }
            if(request.kind==ConfigurationRead.Kind.GT_STEAM_FURNACE){
                Endpoint station=Endpoint.block(request.worldKey,request.dimension,request.x,request.y,request.z,GtSteamFurnaceInventory.ADAPTER,1,0,-1);
                Object tile=new GtSteamFurnaceInventory(player,request.worldKey).validateStation(station);
                if(world()!=expectedWorld||inventory.get(player)!=bag||value(player,"entityUniqueID","field_96093_i")!=uuid
                        ||!samePosition(position,position(player))){throw failure("GT配置核验期间玩家或世界已变化");}
                return tile;
            }
            boolean furnace=request.kind==ConfigurationRead.Kind.FURNACE;
            for(int[] offset:furnace?new int[][]{{0,0}}:new int[][]{{0,0},{1,0},{-1,0},{0,1},{0,-1}}){
                if(!Boolean.TRUE.equals(coords(expectedWorld,request.x+offset[0],request.y,request.z+offset[1],"blockExists","func_72899_e"))){
                    throw failure("原生配置机器或单箱邻域未加载");
                }
            }
            Object tile=coords(expectedWorld,request.x,request.y,request.z,"getTileEntity","func_147438_o");
            Class<?> expected=furnace?furnaceType:chestType;
            if(tile==null||tile.getClass()!=expected
                    ||value(tile,"worldObj","field_145850_b")!=expectedWorld
                    ||integer(value(tile,"xCoord","field_145851_c"))!=request.x||integer(value(tile,"yCoord","field_145848_d"))!=request.y
                    ||integer(value(tile,"zCoord","field_145849_e"))!=request.z
                    ||Boolean.TRUE.equals(value(tile,"tileEntityInvalid","field_145846_f"))
                    ||integer(call(tile,new Class<?>[0],new Object[0],"getSizeInventory","func_70302_i_"))!=(furnace?3:27)
                    ||!Boolean.TRUE.equals(call(tile,new Class<?>[]{playerType},new Object[]{player},"isUseableByPlayer","func_70300_a"))){
                throw failure("原生机器类型、距离、权限或物理坐标未认证");
            }
            if(request.expectedDoubleChest!=null){
                VanillaDoubleChest found=VanillaDoubleChest.find(expectedWorld,tile,Endpoint.inventory(request.worldKey,request.dimension,request.x,request.y,request.z,27,0,-1));
                if(found==null||!found.anchor.physicalInventoryId().equals(request.expectedDoubleChest.physicalInventoryId())
                        ||openedPair!=null&&!found.samePair(openedPair)){throw failure("双箱两半与选中时不符");}
                for(boolean last:new boolean[]{false,true}){
                    Endpoint half=found.half(last);
                    Object part=last?found.second:found.first;
                    if(!Boolean.TRUE.equals(call(part,new Class<?>[]{playerType},new Object[]{player},"isUseableByPlayer","func_70300_a"))
                            ||!canEditChest(half)){throw failure("无权使用双箱的其中一半");}
                }
                if(world()!=expectedWorld||inventory.get(player)!=bag||!samePosition(position,position(player))
                        ||!found.samePair(VanillaDoubleChest.find(expectedWorld,tile,
                        Endpoint.inventory(request.worldKey,request.dimension,request.x,request.y,request.z,27,0,-1)))){
                    throw failure("核对双箱权限时玩家或箱体改变");
                }
                if(openedPair==null){openedPair=found;}
                return openedPair.inventory;
            }
            if(!furnace){
                Endpoint clicked=Endpoint.inventory(request.worldKey,request.dimension,request.x,request.y,request.z,27,0,-1);
                if(VanillaDoubleChest.find(expectedWorld,tile,clicked)!=null){throw failure("箱子已连为双箱，请重新选择以核对全部 54 格");}
            }
            // 权限钩子可能改变上下文；只在首尾仍同一实体时发布身份校验。
            if(coords(expectedWorld,request.x,request.y,request.z,"getTileEntity","func_147438_o")!=tile
                    ||world()!=expectedWorld||inventory.get(player)!=bag||value(player,"entityUniqueID","field_96093_i")!=uuid
                    ||integer(value(player,"dimension","field_71093_bK"))!=request.dimension||!samePosition(position,position(player))
                    ||value(tile,"worldObj","field_145850_b")!=expectedWorld
                    ||integer(value(tile,"xCoord","field_145851_c"))!=request.x||integer(value(tile,"yCoord","field_145848_d"))!=request.y
                    ||integer(value(tile,"zCoord","field_145849_e"))!=request.z
                    ||Boolean.TRUE.equals(value(tile,"tileEntityInvalid","field_145846_f"))){throw failure("原生窗口核验期间身份改变");}
            return tile;
        }
        private boolean canEditChest(Endpoint at)throws ReflectiveOperationException{
            return org.betterautosteve.inventory.NativeBlockAccess.allowed(expectedWorld,player,playerType,at.x,at.y,at.z)
                    &&Boolean.TRUE.equals(call(player,new Class<?>[]{int.class,int.class,int.class,int.class,Class.forName("net.minecraft.item.ItemStack")},
                    new Object[]{at.x,at.y,at.z,1,null},"canPlayerEdit","func_82247_a"));
        }
        @Override public void read(ConfigurationRead.Request request)throws Exception {
            if(request.kind==ConfigurationRead.Kind.FLUID){
                fluidInput=request.fillDirection;
                if(NativeFluidSlot.target(validate(request),fluidInput)==null){throw failure("没有可核实的原生液格");}
                return;
            }
            if(request.expectedDoubleChest!=null){
                if(openedPair==null||integer(call(openedPair.inventory,new Class<?>[0],new Object[0],"getSizeInventory","func_70302_i_"))!=54){throw failure("原生双箱布局已改变");}
                return;
            }
            if(request.kind==ConfigurationRead.Kind.INVENTORY){
                readLayout=request.automaticInventory?inventoryPort(request).captureAutomatic(inventoryAnchor(request)):inventoryPort(request).capture(inventoryAnchor(request));return;
            }
            Endpoint endpoint=Endpoint.block(request.worldKey,request.dimension,request.x,request.y,request.z,
                    request.kind==ConfigurationRead.Kind.GT_STEAM_FURNACE?GtSteamFurnaceInventory.ADAPTER:request.kind==ConfigurationRead.Kind.FURNACE?FurnaceReader.ADAPTER:NearbyInventoryAdapter.CHEST,1,0,-1);
            if(request.kind==ConfigurationRead.Kind.GT_STEAM_FURNACE){new GtSteamFurnaceInventory(player,request.worldKey).captureInventory(endpoint);}
            else if(request.kind==ConfigurationRead.Kind.FURNACE){new FurnaceReader(player,request.worldKey).captureInventory(endpoint);}
            else{new NearbyInventoryAdapter(player,request.worldKey).readChest(endpoint);}
        }
        @Override public GenericInventoryPort.Layout inventoryLayout(){return readLayout;}
        @Override public Map<Integer,List<Integer>> configurationSides(ConfigurationRead.Request request,int count)throws Exception {
            int side=request.automaticInventory&&readLayout!=null?readLayout.slots.get(0).endpoint.side:request.side;
            return inventoryPort(request).configurationSides(Endpoint.inventory(request.worldKey,request.dimension,request.x,request.y,request.z,count,0,side));
        }
        private GenericInventoryPort inventoryPort(ConfigurationRead.Request request)throws Exception {
            Object current=currentContainer();
            return current==defaultContainer()?new GenericInventoryPort(player,request.worldKey)
                    :GenericInventoryPort.forConfiguration(player,request.worldKey,current);
        }
        private static Endpoint inventoryAnchor(ConfigurationRead.Request request){
            return Endpoint.block(request.worldKey,request.dimension,request.x,request.y,request.z,GenericInventoryPort.ADAPTER,1,0,request.side);
        }
        private InteractionReach.Hit activation;
        private Object activationTile,activationBlock;
        private int activationX,activationZ;
        private InteractionReach.Hit activationHit(ConfigurationRead.Request request)throws ReflectiveOperationException {
            java.util.function.IntPredicate allowed=RemoteGt.clickableFaces(activationTile);
            return task?InteractionReach.taskHit(player,activationX,request.y,activationZ,allowed)
                    :InteractionReach.serverHit(player,activationX,request.y,activationZ,allowed);
        }
        @Override public void checkActivation(ConfigurationRead.Request request)throws Exception {
            activationX=request.x;activationZ=request.z;
            // 授权端口仍由请求和原生槽位决定。双箱只允许改用同一已核验箱体的另一半。
            if(!Boolean.TRUE.equals(coords(expectedWorld,request.x,request.y,request.z,"blockExists","func_72899_e"))){
                throw failure("所选方块已卸载");
            }
            activationTile=coords(expectedWorld,request.x,request.y,request.z,"getTileEntity","func_147438_o");
            activationBlock=coords(expectedWorld,request.x,request.y,request.z,"getBlock","func_147439_a");
            activation=activationHit(request);
            if(activation==null&&request.expectedDoubleChest!=null&&openedPair!=null){
                Endpoint first=openedPair.half(false);
                Endpoint other=first.x==request.x&&first.z==request.z?openedPair.half(true):first;
                activationX=other.x;activationZ=other.z;
                activation=activationHit(request);
            }
            if(activation==null){throw failure(task?"原生距离内没有允许开窗的面":"当前位置看不到目标或超出原生交互距离");}
            int side=activation.side;
            checkInteraction(player,playerType,expectedWorld,activationX,request.y,activationZ,side);
        }
        private static void checkInteraction(Object player,Class<?> playerType,Object expectedWorld,int x,int y,int z,int side)throws Exception {
            // 与原生右键相同，只在实际打开前发一次 Forge 交互事件；领地等监听器可以拒绝。
            Class<?> action=Class.forName("net.minecraftforge.event.entity.player.PlayerInteractEvent$Action");
            Object event=Class.forName("net.minecraftforge.event.ForgeEventFactory").getMethod("onPlayerInteract",playerType,action,
                    int.class,int.class,int.class,int.class,Class.forName("net.minecraft.world.World"))
                    .invoke(null,player,action.getField("RIGHT_CLICK_BLOCK").get(null),x,y,z,side,expectedWorld);
            Object decision=event.getClass().getField("useBlock").get(event);
            if(Boolean.TRUE.equals(event.getClass().getMethod("isCanceled").invoke(event))
                    ||!(decision instanceof Enum<?>)||"DENY".equals(((Enum<?>)decision).name())){
                throw failure("服务器拒绝玩家与所选方块交互");
            }
        }
        @Override public void verifyActivation(ConfigurationRead.Request request)throws Exception {
            if(activation==null||!activation.sameHit(activationHit(request))||world()!=expectedWorld
                    ||!Boolean.TRUE.equals(coords(expectedWorld,request.x,request.y,request.z,"blockExists","func_72899_e"))
                    ||activationBlock!=coords(expectedWorld,request.x,request.y,request.z,"getBlock","func_147439_a")
                    ||activationTile!=coords(expectedWorld,request.x,request.y,request.z,"getTileEntity","func_147438_o")
                    ||openedPair!=null&&!openedPair.samePair(VanillaDoubleChest.find(expectedWorld,activationTile,
                            Endpoint.inventory(request.worldKey,request.dimension,request.x,request.y,request.z,27,0,-1)))){
                throw failure("交互检查期间玩家位置或目标命中点已改变");
            }
        }
        @Override public void open(ConfigurationRead.Request request,Object tile)throws Exception {
            if(request.kind==ConfigurationRead.Kind.FLUID){openGtInventory(tile,player,playerType);return;}
            if(request.kind==ConfigurationRead.Kind.INVENTORY){
                // GT 自己选择原生窗口，不以旧版 ModularUI 接口判定新版机器。
                if(Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity").isInstance(tile)){
                    openGtInventory(tile,player,playerType);return;
                }
                if(!Class.forName("com.gtnewhorizons.modularui.api.screen.ITileWithModularUI").isInstance(tile)){
                    openInventoryBlock(request);return;
                }
                Object entry=Class.forName("com.gtnewhorizons.modularui.api.UIInfos").getField("TILE_MODULAR_UI").get(null);
                Method openTile=Class.forName("com.gtnewhorizons.modularui.common.builder.UIInfo").getMethod("open",
                        playerType,Class.forName("net.minecraft.world.World"),int.class,int.class,int.class);
                openTile.invoke(entry,player,expectedWorld,request.x,request.y,request.z);
                return;
            }
            if(request.kind==ConfigurationRead.Kind.GT_STEAM_FURNACE){
                openGt(tile);return;
            }
            (request.kind==ConfigurationRead.Kind.FURNACE?furnaceOpen:chestOpen).invoke(player,tile);
        }
        @Override public void openCatalystMui1(ConfigurationRead.Request request,Object tile)throws Exception {
            // 仅自动搬运使用已核验点击协议的 MUI1。配置由机器选择原生窗口版本。
            openGt(tile);
        }
        private void openInventoryBlock(ConfigurationRead.Request request)throws Exception {
            Object block=activationBlock;
            Class<?> worldType=Class.forName("net.minecraft.world.World");
            Class<?>[] args={worldType,int.class,int.class,int.class,playerType,int.class,float.class,float.class,float.class};
            Method activate=method(block.getClass(),args,"onBlockActivated","func_149727_a");
            // 只有已核过的开窗实现才可自动调用。其它方块的激活可能翻转机器或使用手持工具。
            if(!knownWindowActivation(activate.getDeclaringClass().getName())){throw failure("这个方块没有已核实的原生开窗接口");}
            if(!Boolean.TRUE.equals(activate.invoke(block,expectedWorld,request.x,request.y,request.z,player,
                    activation.side,(float)(activation.x-request.x),(float)(activation.y-request.y),(float)(activation.z-request.z)))){throw failure("方块拒绝打开原生窗口");}
        }
        private void openGt(Object tile)throws ReflectiveOperationException {
            Method entry=Class.forName("gregtech.api.gui.modularui.GTUIInfos").getDeclaredMethod("openGTTileEntityUI",
                    Class.forName("gregtech.api.interfaces.tileentity.IHasWorldObjectAndCoords"),playerType);
            if(!Modifier.isPublic(entry.getModifiers())||!Modifier.isStatic(entry.getModifiers())||entry.getReturnType()!=void.class){
                throw failure("GT官方MUI1开窗入口未认证");
            }
            entry.invoke(null,tile,player);
        }
        @Override public boolean manualOpen(ConfigurationRead.Request request,Object tile)throws Exception {
            return !request.nativeSlotWindow&&request.kind==ConfigurationRead.Kind.INVENTORY
                    &&!Class.forName("com.gtnewhorizons.modularui.api.screen.ITileWithModularUI").isInstance(tile);
        }
        @Override public boolean owns(Object container,Object tile,ConfigurationRead.Kind kind)throws Exception {
            if(kind==ConfigurationRead.Kind.FLUID){return NativeFluidSlot.owner(container,tile,fluidInput)!=null;}
            if(kind==ConfigurationRead.Kind.INVENTORY){
                if(container==null||!containerType.isInstance(container)){return false;}
                GenericNativeConfigurationSlots.captureServer(container,bag,tile);return true;
            }
            if(kind==ConfigurationRead.Kind.GT_STEAM_FURNACE){return GtNativeConfigurationSlots.owns(container,bag,tile);}
            return container!=null&&container.getClass()==(kind==ConfigurationRead.Kind.FURNACE?furnaceContainerType:chestContainerType)
                    &&(kind==ConfigurationRead.Kind.FURNACE?furnaceInventory:chestInventory).get(container)==tile;
        }
        @Override public Frame frame(Object container,Object tile,ConfigurationRead.Kind kind)throws Exception {
            if(kind==ConfigurationRead.Kind.FLUID){
                return new Frame(windowId.getInt(container),Collections.emptyList(),
                        Collections.singletonList(NativeFluidSlot.owner(container,tile,fluidInput)));
            }
            if(kind==ConfigurationRead.Kind.INVENTORY){
                GenericNativeConfigurationSlots.Snapshot snapshot=GenericNativeConfigurationSlots.captureServer(container,bag,tile);
                List<SlotMapping> mappings=new ArrayList<SlotMapping>();List<Object> refs=new ArrayList<Object>();
                for(GenericNativeConfigurationSlots.Entry entry:snapshot.entries){
                    mappings.add(new SlotMapping(entry.windowSlot,entry.physical,entry.player));refs.add(entry.nativeSlot);
                }
                return new Frame(windowId.getInt(container),mappings,refs,null,snapshot,snapshot.machineSlotCount);
            }
            if(!owns(container,tile,kind)){throw failure("窗口不是已打开机器的精确原生Container");}
            if(kind==ConfigurationRead.Kind.GT_STEAM_FURNACE){
                GtNativeConfigurationSlots.Snapshot snapshot=GtNativeConfigurationSlots.capture(container,bag,tile);
                List<SlotMapping> mappings=new ArrayList<SlotMapping>();List<Object> refs=new ArrayList<Object>();
                for(int index=0;index<snapshot.entries.size();index++){
                    GtNativeConfigurationSlots.Entry slot=snapshot.entries.get(index);mappings.add(new SlotMapping(index,slot.physical,slot.player));refs.add(slot.nativeSlot);
                }
                return new Frame(windowId.getInt(container),mappings,refs,snapshot);
            }
            int count=kind==ConfigurationRead.Kind.FURNACE?3:openedPair!=null?54:27;Object raw=containerSlots.get(container);
            if(raw==null||raw.getClass()!=ArrayList.class||((List<?>)raw).size()!=count+36){throw failure("原生窗口槽列表形状未认证");}
            List<?> nativeList=(List<?>)raw;List<SlotMapping> mappings=new ArrayList<SlotMapping>();List<Object> refs=new ArrayList<Object>();
            for(int index=0;index<count+36;index++){
                Object slot=nativeList.get(index);Class<?> expected=kind==ConfigurationRead.Kind.FURNACE&&index==2?furnaceSlotType:slotType;
                if(slot==null||slot.getClass()!=expected||slotNumber.getInt(slot)!=index){throw failure("窗口Slot实现或窗口序号未认证");}
                Object physical=slotInventory.get(slot);boolean playerSlot=index>=count;
                if(physical!=(playerSlot?bag:tile)){throw failure("窗口Slot没有绑定已核验的机器或玩家库存");}
                mappings.add(new SlotMapping(index,integer(slotIndex.invoke(slot)),playerSlot));refs.add(slot);
            }
            return new Frame(windowId.getInt(container),mappings,refs);
        }
        @Override public boolean closingIdentity(Frame opened,Object container,Object tile,ConfigurationRead.Kind kind)throws Exception {
            if(kind==ConfigurationRead.Kind.FLUID){
                return NativeFluidSlot.target(tile,fluidInput)==opened.nativeSlots.get(0)
                        &&(currentContainer()!=container||NativeFluidSlot.owner(container,tile,fluidInput)==opened.nativeSlots.get(0));
            }
            if(kind==ConfigurationRead.Kind.INVENTORY){
                return opened.generic!=null&&(currentContainer()==defaultContainer()
                        ?opened.generic.stableAfterClose():opened.generic.stablePhysical());
            }
            if(kind!=ConfigurationRead.Kind.GT_STEAM_FURNACE){return Access.super.closingIdentity(opened,container,tile,kind);}
            // 原生关闭会清理context窗口集合；已关闭时仍用原字段核机器、handler、数组和槽对象。
            if(opened.gt==null||!opened.gt.stablePhysical()){return false;}
            return currentContainer()!=container||Access.super.closingIdentity(opened,container,tile,kind);
        }
        @Override public GenericFluidPort.Observation confirmedFluid(ConfigurationRead.Request request)throws Exception {
            GenericFluidPort.Address anchor=new GenericFluidPort.Address(request.worldKey,request.dimension,request.x,request.y,request.z,request.side);
            return request.readAutomaticFluid(new GenericFluidPort(player,request.worldKey),anchor);
        }
        @Override public void close()throws Exception{close.invoke(player);}
    }
    private static Object coords(Object object,int x,int y,int z,String...names)throws Exception {
        return call(object,new Class<?>[]{int.class,int.class,int.class},new Object[]{x,y,z},names);
    }
    private static Object value(Object object,String...names)throws ReflectiveOperationException {
        for(Class<?> type=object.getClass();type!=null;type=type.getSuperclass()){
            for(String name:names){try{return raw(type,name).get(object);}catch(NoSuchFieldException absent){/* 精确发行的继承字段。 */}}
        }
        throw new NoSuchFieldException(names[0]);
    }
    private static Field raw(Class<?> type,String...names)throws ReflectiveOperationException {
        for(String name:names){try{Field field=type.getDeclaredField(name);if(Modifier.isStatic(field.getModifiers())){throw failure("原生实例字段却为static");}field.setAccessible(true);return field;}
            catch(NoSuchFieldException absent){/* 仅接受精确发行别名。 */}}
        throw new NoSuchFieldException(names[0]);
    }
    private static Method method(Class<?> type,Class<?>[] arguments,String...names)throws ReflectiveOperationException {
        for(String name:names){try{Method value=type.getMethod(name,arguments);if(Modifier.isStatic(value.getModifiers())){throw failure("原生实例方法却为static");}return value;}
            catch(NoSuchMethodException absent){/* 仅接受精确发行别名。 */}}
        throw new NoSuchMethodException(names[0]);
    }
    private static Object call(Object object,Class<?>[] arguments,Object[] values,String...names)throws ReflectiveOperationException {
        return method(object.getClass(),arguments,names).invoke(object,values);
    }
    private static int integer(Object value){if(!(value instanceof Integer)){throw failure("原生整数类型不符");}return ((Integer)value).intValue();}
    private static double[] position(Object player)throws ReflectiveOperationException {
        double[] result=new double[3];String[][] names={{"posX","field_70165_t"},{"posY","field_70163_u"},{"posZ","field_70161_v"}};
        for(int index=0;index<3;index++){
            Object coordinate=value(player,names[index]);
            if(!(coordinate instanceof Double)||!Double.isFinite((Double)coordinate)){throw failure("原生玩家位置无效");}
            result[index]=((Double)coordinate).doubleValue();
        }
        return result;
    }
    private static boolean samePosition(double[] first,double[] second){
        for(int index=0;index<3;index++){if(Double.doubleToLongBits(first[index])!=Double.doubleToLongBits(second[index])){return false;}}return true;
    }
}
