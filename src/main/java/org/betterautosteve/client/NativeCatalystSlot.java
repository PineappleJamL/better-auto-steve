package org.betterautosteve.client;

import org.betterautosteve.inventory.InteractionReach;

import org.betterautosteve.inventory.NativeBlockAccess;
import org.betterautosteve.inventory.GenericInventoryPort;
import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** 使用已认领的真实 ModularUI 窗口搬运 GT 基础机器的实体输入。 */
final class NativeCatalystSlot {
    private static final Class<?>[] NONE={};
    private static final Class<?>[] XYZ={int.class,int.class,int.class};
    private static final String MODULAR_CONTAINER=ConfigurationContainerHandoff.MODULAR_CONTAINER;
    private static final String WIDGET_SLOT="com.gtnewhorizons.modularui.common.internal.wrapper.BaseSlot";
    private final Thread owner=Thread.currentThread();
    private final Object player,world,tile,bag,container,defaults,meta,playerUuid;
    private final Endpoint station;
    private final String catalystIdentity;
    private final long allowedQuantity;
    private final BooleanSupplier allow;
    private final Class<?> playerType,stackType;
    private final GenericNativeConfigurationSlots.Snapshot opened;
    private final Method click;
    private final int firstInput,lastInput,windowId;
    private final PlayerInventoryReader reader=new PlayerInventoryReader();
    private Move pending;
    private boolean uncertain,executed;

    /** 窗口应已由原生开窗协调器确认，并独占到本次搬运结束。 */
    NativeCatalystSlot(Object player,Object world,Object tile,Object container,Endpoint station,String catalystIdentity,
            long allowedQuantity,BooleanSupplier allow)
            throws ReflectiveOperationException {
        this.player=Objects.requireNonNull(player);this.world=Objects.requireNonNull(world);
        this.tile=Objects.requireNonNull(tile);this.container=Objects.requireNonNull(container);
        this.station=Objects.requireNonNull(station);this.allow=Objects.requireNonNull(allow);
        this.catalystIdentity=Objects.requireNonNull(catalystIdentity);
        if(allowedQuantity<1||allowedQuantity>64){throw failure("催化剂许可数量无效");}
        this.allowedQuantity=allowedQuantity;
        playerType=Class.forName("net.minecraft.entity.player.EntityPlayer");
        stackType=Class.forName("net.minecraft.item.ItemStack");
        if(!Class.forName("net.minecraft.entity.player.EntityPlayerMP").isInstance(player)
                ||!MODULAR_CONTAINER.equals(container.getClass().getName())){
            throw failure("催化剂搬运需要已认领的 GT 基础机器物品窗口");
        }
        bag=value(player,"inventory","field_71071_by");
        defaults=value(player,"inventoryContainer","field_71069_bz");
        playerUuid=call(player,NONE,"getUniqueID","func_110124_au");
        InputLayout inputLayout=inputLayout(tile,station);
        meta=inputLayout.meta;firstInput=inputLayout.first;lastInput=inputLayout.end;
        click=ConfigurationClient.NativeUi.method(container.getClass(),
                new Class<?>[]{int.class,int.class,int.class,playerType},"slotClick","func_75144_a");
        if(click.getDeclaringClass()!=container.getClass()||click.getReturnType()!=stackType){
            throw failure("原生窗口点击协议不符");
        }
        windowId=window();
        requireContext(true);
        opened=GenericNativeConfigurationSlots.captureServer(container,bag,tile);
        if(windowId<1||windowId>100||opened.machineSlotCount!=station.inventorySlots){
            throw failure("催化剂输入布局与已绑定机器不符");
        }
    }

    static final class InputLayout {
        final Object meta;
        final int first,end,count;
        InputLayout(Object meta,int first,int end,int count){this.meta=meta;this.first=first;this.end=end;this.count=count;}
        boolean matches(InputLayout other){
            return other!=null&&meta==other.meta&&first==other.first&&end==other.end&&count==other.count;
        }
    }

    static InputLayout inputLayout(Object tile,Endpoint station)throws ReflectiveOperationException {
        InputLayout layout=inputLayout(tile);
        if(station.playerUuid!=null||station.doubleChestAxis!=0||layout.count!=station.inventorySlots
                ||!matchesBoundInput(station.slot,station.slot,layout.first,layout.end)){
            throw failure("催化剂输入布局与已绑定机器不符");
        }
        return layout;
    }

    static InputLayout inputLayout(Object tile)throws ReflectiveOperationException {
        Class<?> base=Class.forName("gregtech.api.metatileentity.implementations.MTEBasicMachine");
        Class<?> gt=Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity");
        if(!gt.isInstance(tile)){
            throw failure("催化剂需要 GT 基础机器的实体输入槽");
        }
        Object meta=gt.getMethod("getMetaTileEntity").invoke(tile);
        if(!base.isInstance(meta)||call(meta,NONE,"getBaseMetaTileEntity")!=tile){
            throw failure("无法确认 GT 基础机器的输入槽");
        }
        Method input=meta.getClass().getMethod("getInputSlot");
        Method output=meta.getClass().getMethod("getOutputSlot");
        if(input.getDeclaringClass()!=base||output.getDeclaringClass()!=base){throw failure("机器使用自定义输入槽");}
        int first=(Integer)input.invoke(meta),end=(Integer)output.invoke(meta);
        int count=(Integer)call(tile,NONE,"getSizeInventory","func_70302_i_");
        if(first<0||end<=first||end>count||count>256){
            throw failure("催化剂机器输入范围无效");
        }
        return new InputLayout(meta,first,end,count);
    }

    static boolean nativeConfigurationContainer(Object container){
        return container!=null&&(MODULAR_CONTAINER.equals(container.getClass().getName())
                ||ConfigurationContainerHandoff.MUI2_CONTAINER.equals(container.getClass().getName()));
    }

    // 配置只认同一版容器和实体槽。单人自动点击仍限定在已验证的 MUI1 协议。
    static boolean nativeConfigurationSlot(Object container,Object slot)throws ReflectiveOperationException {
        if(slot==null||!nativeConfigurationContainer(container)){return false;}
        String type=slot.getClass().getName();
        if(MODULAR_CONTAINER.equals(container.getClass().getName())){return WIDGET_SLOT.equals(type);}
        if(!"gregtech.common.gui.modularui.util.MachineModularSlot".equals(type)
                &&!"com.cleanroommc.modularui.widgets.slot.ModularSlot".equals(type)){return false;}
        Object sync=call(slot,NONE,"getSyncHandler");
        Object panel=sync==null?null:call(sync,NONE,"getSyncManager");
        return panel!=null&&call(panel,NONE,"getContainer")==container&&call(sync,NONE,"getSlot")==slot
                &&Boolean.FALSE.equals(call(sync,NONE,"isPlayerSlot"))&&Boolean.FALSE.equals(call(sync,NONE,"isPhantom"))
                &&Boolean.FALSE.equals(call(slot,NONE,"isPhantom"))&&Boolean.TRUE.equals(call(slot,NONE,"isEnabled","func_111238_b"))
                &&Boolean.TRUE.equals(call(slot,NONE,"isCanPut"))&&Boolean.TRUE.equals(call(slot,NONE,"isCanTake"));
    }

    static Stack inspectStation(Object player,Object world,Endpoint station)throws ReflectiveOperationException{
        return inspectStation(player,world,station,false);
    }
    static Stack inspectStation(Object player,Object world,Endpoint station,boolean remote)throws ReflectiveOperationException{
        GenericInventoryPort inventory=new GenericInventoryPort(player,station.worldKey,remote);
        Object tile=inventory.validateStation(station);
        Object meta=inputLayout(tile,station).meta;
        Class<?> playerType=Class.forName("net.minecraft.entity.player.EntityPlayer");
        if(!NativeBlockAccess.allowed(world,player,playerType,station.x,station.y,station.z)){
            throw failure("当前玩家无权使用催化剂机器");
        }
        Class<?>[] index={int.class};
        Object[] position={station.slot};
        Object raw=invoke(tile,index,position,"getStackInSlot","func_70301_a");
        PlayerInventoryReader reader=new PlayerInventoryReader();
        Map<String,Object> observed=reader.captureStack(raw);
        int limit=(Integer)call(tile,NONE,"getInventoryStackLimit","func_70297_j_");
        if(inventory.validateStation(station)!=tile||inputLayout(tile,station).meta!=meta
                ||!observed.equals(reader.captureStack(invoke(tile,index,position,"getStackInSlot","func_70301_a")))){
            throw failure("催化剂实物读取期间机器已改变");
        }
        return new Stack((String)observed.get("identity"),(Integer)observed.get("count"),(Integer)observed.get("stackLimit"),limit);
    }

    void requireCatalystInputs(CatalystRouteBindings.Stage stage)throws ReflectiveOperationException{
        requireContext(true);
        for(int index=firstInput;index<lastInput;index++){
            if(index==station.slot||!stage.boundInputSlots.contains(index)){continue;}
            Object raw=invoke(tile,new Class<?>[]{int.class},new Object[]{index},"getStackInSlot","func_70301_a");
            if(raw==null){continue;}
            Map<String,Object> current=reader.captureStack(raw);
            String identity=(String)current.get("identity");
            if(!stage.acceptsAt(index,identity)){
                throw failure("输入槽中有未授权材料，催化剂保留原位"
                        +TreeCaptureDiagnostics.slotEvidence(false,index,identity,(Integer)current.get("count")));
            }
        }
        requireContext(true);
    }

    /** 仅在原生派发许可被领取、点击及插入许可回调之前抛出。 */
    static final class BackpackChanged extends ReflectiveOperationException {
        private static final long serialVersionUID=1L;
        BackpackChanged(){super("原生槽写入前背包实物已改变");}
    }

    static final class Move {
        final Map<String,Object> request;
        private final List<Stack> before;
        private final GenericNativeConfigurationSlots.Entry from,to;
        private final Stack source,target;
        private final int quantity;

        private Move(Map<String,Object> request,List<Stack> before,GenericNativeConfigurationSlots.Entry from,
                GenericNativeConfigurationSlots.Entry to,Stack source,Stack target,int quantity) {
            this.request=Collections.unmodifiableMap(request);this.before=before;this.from=from;this.to=to;
            this.source=source;this.target=target;this.quantity=quantity;
        }

        void requireSameUnsentMove(Move previous)throws ReflectiveOperationException {
            Map<String,Object> expected=new LinkedHashMap<>(previous.request);
            expected.put("windowId",request.get("windowId"));
            previous.requireBoundSlots(before);
            if(!CatalystLedger.sameRequest(expected,request)){
                throw failure("重新靠近时原生槽或实物已改变，禁止沿用原请求");
            }
        }

        // 等待落盘或重新靠近期间只依赖指定背包槽和整台机器。点击期间仍核对全部实物。
        private void requireBoundSlots(List<Stack> current)throws ReflectiveOperationException {
            int slot=from.player?from.physical:to.physical;
            if(before.size()!=current.size()||before.size()<=36||slot<0||slot>=36){
                throw failure("原生槽位布局不符");
            }
            for(int i=36;i<before.size();i++){
                if(!before.get(i).sameValue(current.get(i))){throw failure("机器实物已改变，禁止沿用原请求");}
            }
            if(!before.get(slot).sameValue(current.get(slot))){throw new BackpackChanged();}
        }
    }

    Stack inspect(int physical)throws ReflectiveOperationException {
        requireContext(true);
        Stack actual=observe(entry(false,physical));
        requireContext(true);
        return actual;
    }
    boolean needsReview(){return uncertain;}

    /** 从一个明确的真实背包槽搬运，或从绑定输入槽取回。先返回纯请求供写前日志保存。 */
    Move prepare(String actionId,boolean install,int machineSlot,int backpackSlot,String identity,int amount,boolean cleanup,Move previous)
            throws ReflectiveOperationException {
        requireContext(true);
        if(uncertain||executed||pending!=null){throw failure("原催化剂操作尚未确认或窗口额度已用完");}
        if(!catalystIdentity.equals(identity)||amount>allowedQuantity){throw failure("物品或件数不属于本次催化剂绑定");}
        GenericNativeConfigurationSlots.Entry machine=entry(false,machineSlot),main=entry(true,backpackSlot);
        GenericNativeConfigurationSlots.Entry from=install?main:machine,to=install?machine:main;
        List<Stack> before=snapshot();
        if(previous!=null){previous.requireBoundSlots(before);}
        Stack source=observe(from),target=observe(to);
        if(install?source.count<amount||!identity.equals(source.item)
                :identity.equals(source.item)&&source.count>=amount&&!canMove(source,target,identity,amount)){
            // 初次开窗时旧背包目标可能已被占用。机器端或权限异常仍按原路径停止。
            requireContext(true);
            if(!same(before,snapshot())){throw failure("预检期间机器或背包已经改变");}
            throw new BackpackChanged();
        }
        if(!canMove(source,target,identity,amount)
                ||!Boolean.TRUE.equals(invoke(from.nativeSlot,new Class<?>[]{playerType},
                        new Object[]{player},"canTakeStack","func_82869_a"))){
            throw failure("催化剂身份、数量、背包容量或原生取出权限不符");
        }
        requireContext(true);
        if(!same(before,snapshot())){throw failure("预检期间机器或背包已经改变");}
        Map<String,Object> action=new LinkedHashMap<>();
        action.put("kind",cleanup?"GT_INPUT_CLEANUP":"GT_CATALYST");action.put("action",Objects.requireNonNull(actionId));
        action.put("station",station.toData());action.put("windowId",windowId);action.put("install",install);
        action.put("machineSlot",machineSlot);action.put("backpackSlot",backpackSlot);action.put("item",identity);
        action.put("count",amount);action.put("source",source.toData());action.put("target",target.toData());
        pending=new Move(action,before,from,to,source,target,amount);
        return pending;
    }

    /** 只接受原请求的写前记录确认。不在未知结果上点击重试或恢复。 */
    Map<String,Object> execute(Move move,Map<String,Object> durable,Runnable claimDispatch)throws ReflectiveOperationException {
        requireContext(true);
        if(move==null||pending!=move||!CatalystLedger.sameRequest(move.request,durable)){
            throw failure("催化剂写前记录或实际库存已变化");
        }
        List<Stack> before=snapshot();
        move.requireBoundSlots(before);
        if(!move.source.sameValue(observe(move.from))||!move.target.sameValue(observe(move.to))
                ||!Boolean.TRUE.equals(invoke(move.from.nativeSlot,new Class<?>[]{playerType},
                        new Object[]{player},"canTakeStack","func_82869_a"))){
            throw failure("催化剂写前记录或实际库存已变化");
        }
        claimDispatch.run();
        pending=null;
        executed=true;
        try{
            // MUI1 的 isItemValid 可能临时借用自己的槽，必须放在原请求持久确认之后。
            Object sample=copySingle(call(move.from.nativeSlot,NONE,"getStack","func_75211_c"));
            if(!Boolean.TRUE.equals(invoke(move.to.nativeSlot,new Class<?>[]{stackType},new Object[]{sample},
                    "isItemValid","func_75214_a"))){
                throw failure("原生目标槽拒绝该催化剂");
            }
            if(move.quantity<move.source.count
                    &&!Boolean.TRUE.equals(invoke(move.from.nativeSlot,new Class<?>[]{stackType},new Object[]{sample},
                            "isItemValid","func_75214_a"))){
                throw failure("原生来源槽拒绝放回分出的余量");
            }
            requireContext(true);
            if(!same(before,snapshot())){throw failure("原生插入许可回调改变了库存");}
            nativeClick(move.from,0);
            requireCursor(move.source.item,move.source.count);
            int unplaced=move.source.count;
            if(move.quantity==move.source.count){
                nativeClick(move.to,0);
                unplaced=0;
                requireCursor(null,0);
            }else{
                for(int index=0;index<move.quantity;index++){
                    nativeClick(move.to,1);
                    requireCursor(move.source.item,--unplaced);
                }
                nativeClick(move.from,0);
                requireCursor(null,0);
            }
            requireContext(true);
            List<Stack> after=snapshot();
            Stack sourceAfter=observe(move.from),targetAfter=observe(move.to);
            if(!changedOnly(before,after,move.from,move.to)||sourceAfter.count!=unplaced
                    ||unplaced>0&&!move.source.item.equals(sourceAfter.item)
                    ||targetAfter.count!=move.target.count+move.quantity||!move.source.item.equals(targetAfter.item)){
                throw failure("催化剂搬运后的真实库存不守恒");
            }
            Map<String,Object> receipt=new LinkedHashMap<>();
            receipt.put("request",move.request);receipt.put("sourceAfter",sourceAfter.toData());
            receipt.put("targetAfter",targetAfter.toData());
            return Collections.unmodifiableMap(receipt);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            uncertain=true;
            throw new ReflectiveOperationException("催化剂搬运结果待核对，禁止重发；请检查原生窗口及光标",error);
        }
    }

    private void nativeClick(GenericNativeConfigurationSlots.Entry slot,int button)throws ReflectiveOperationException {
        requireContext(false);
        click.invoke(container,slot.windowSlot,button,0,player);
    }

    private void requireCursor(String item,int count)throws ReflectiveOperationException {
        Map<String,Object> cursor=reader.captureStack(value(bag,"itemStack","field_70457_g"));
        if(!Objects.equals(item,cursor.get("identity"))||!Integer.valueOf(count).equals(cursor.get("count"))){
            throw failure("原生催化剂点击结果与光标数量不符");
        }
    }

    private GenericNativeConfigurationSlots.Entry entry(boolean backpack,int index)throws ReflectiveOperationException {
        if(backpack?index<0||index>=36:!matchesBoundInput(station.slot,index,firstInput,lastInput)){
            throw failure("催化剂槽不是本次操作绑定的原生输入槽");
        }
        Object inventory=backpack?bag:tile;
        for(GenericNativeConfigurationSlots.Entry slot:opened.entries){
            if(slot.inventory==inventory&&slot.physical==index&&slot.player==backpack&&supported(slot)){return slot;}
        }
        throw failure("原生窗口没有此可交互的催化剂或背包槽");
    }
    static boolean matchesBoundInput(int bound,int actual,int first,int end){
        return actual==bound&&actual>=first&&actual<end;
    }
    private static boolean supported(GenericNativeConfigurationSlots.Entry slot) {
        String type=slot.nativeSlot.getClass().getName();
        return WIDGET_SLOT.equals(type)||slot.player&&"net.minecraft.inventory.Slot".equals(type);
    }

    static boolean canMove(Stack source,Stack target,String identity,int amount) {
        return identity!=null&&identity.equals(source.item)&&(target.item==null||identity.equals(target.item))
                &&amount>=1&&amount<=source.count&&target.count+amount<=Math.min(target.slotLimit,source.stackLimit)
                &&(target.count==0||target.stackLimit==source.stackLimit);
    }

    private Stack observe(GenericNativeConfigurationSlots.Entry slot)throws ReflectiveOperationException {
        Object physical=invoke(slot.inventory,new Class<?>[]{int.class},new Object[]{slot.physical},"getStackInSlot","func_70301_a");
        Object visible=call(slot.nativeSlot,NONE,"getStack","func_75211_c");
        if(visible!=physical){throw failure("原生催化剂槽与机器物理槽物品不同");}
        int limit=(Integer)call(slot.nativeSlot,NONE,"getSlotStackLimit","func_75219_a");
        return stack(physical,limit);
    }
    private Stack stack(Object raw,int limit)throws ReflectiveOperationException {
        Map<String,Object> data=reader.captureStack(raw);
        return new Stack((String)data.get("identity"),(Integer)data.get("count"),(Integer)data.get("stackLimit"),limit);
    }
    private List<Stack> snapshot()throws ReflectiveOperationException {
        List<Stack> result=new ArrayList<>(36+opened.machineSlotCount);
        for(Object inventory:new Object[]{bag,tile}){
            int size=inventory==bag?36:opened.machineSlotCount;
            int limit=(Integer)call(inventory,NONE,"getInventoryStackLimit","func_70297_j_");
            for(int slot=0;slot<size;slot++){
                Object raw=invoke(inventory,new Class<?>[]{int.class},new Object[]{slot},"getStackInSlot","func_70301_a");
                if(raw!=null&&inventory==tile&&(Integer)value(raw,"stackSize","field_77994_a")==0){
                    // 电路以 ghost 栈保留身份。改动或移除该栈同样会使观察失败。
                    Map<String,Object> state=reader.captureStack(copySingle(raw));
                    result.add(new Stack("ghost:"+state.get("identity"),1,(Integer)state.get("stackLimit"),limit));
                }else{result.add(stack(raw,limit));}
            }
        }
        return result;
    }

    private Object copySingle(Object stack)throws ReflectiveOperationException {
        Object copy=call(stack,NONE,"copy","func_77946_l");
        if(copy==null||copy==stack){throw failure("无法隔离原生电路占位");}
        ConfigurationClient.NativeUi.field(stackType,"stackSize","field_77994_a").setInt(copy,1);
        return copy;
    }
    private static boolean changedOnly(List<Stack> before,List<Stack> after,GenericNativeConfigurationSlots.Entry from,
            GenericNativeConfigurationSlots.Entry to) {
        int first=from.physical+(from.player?0:36),second=to.physical+(to.player?0:36);
        if(before.size()!=after.size()){return false;}
        for(int index=0;index<before.size();index++){
            if(index!=first&&index!=second&&!before.get(index).sameValue(after.get(index))){return false;}
        }
        return true;
    }
    private static boolean same(List<Stack> first,List<Stack> second) {
        if(first.size()!=second.size()){return false;}
        for(int index=0;index<first.size();index++){if(!first.get(index).sameValue(second.get(index))){return false;}}
        return true;
    }

    private void requireContext(boolean emptyCursor)throws ReflectiveOperationException {
        if(Thread.currentThread()!=owner||!allow.getAsBoolean()||value(player,"worldObj","field_70170_p")!=world
                ||Boolean.TRUE.equals(value(world,"isRemote","field_72995_K"))
                ||!Objects.equals(playerUuid,call(player,NONE,"getUniqueID","func_110124_au"))
                ||!Integer.valueOf(station.dimension).equals(value(player,"dimension","field_71093_bK"))
                ||!referencesUnchanged()||emptyCursor&&value(bag,"itemStack","field_70457_g")!=null
                ||!Integer.valueOf(0).equals(value(container,"dragEvent","field_94536_g"))
                ||!((java.util.Set<?>)value(container,"dragSlots","field_94537_h")).isEmpty()){
            throw failure("催化剂原生窗口、玩家或执行许可已变化");
        }
        Object[] position={station.x,station.y,station.z};
        GenericInventoryPort.requireExistingGtOwner(tile,playerUuid);
        if(!InteractionReach.canReach(player,station.x,station.y,station.z)
                ||!Boolean.TRUE.equals(invoke(world,XYZ,position,"blockExists","func_72899_e"))
                ||invoke(world,XYZ,position,"getTileEntity","func_147438_o")!=tile
                ||call(tile,NONE,"getMetaTileEntity")!=meta
                ||!NativeBlockAccess.allowed(world,player,playerType,station.x,station.y,station.z)
                ||!Boolean.TRUE.equals(invoke(player,new Class<?>[]{int.class,int.class,int.class,int.class,stackType},
                        new Object[]{station.x,station.y,station.z,Math.max(0,station.side),null},"canPlayerEdit","func_82247_a"))
                ||!Boolean.TRUE.equals(invoke(tile,new Class<?>[]{playerType},new Object[]{player},"isUseableByPlayer","func_70300_a"))
                ||!Boolean.TRUE.equals(invoke(container,new Class<?>[]{playerType},new Object[]{player},"canInteractWith","func_75145_c"))
                ||!referencesUnchanged()||!allow.getAsBoolean()){
            throw failure("催化剂所在机器超距、卸载、更换或不允许原生交互");
        }
        if(opened!=null&&!opened.stablePhysical()){throw failure("催化剂原生窗口槽身份已变化");}
    }

    private boolean referencesUnchanged()throws ReflectiveOperationException {
        return value(player,"inventory","field_71071_by")==bag&&value(player,"openContainer","field_71070_bA")==container
                &&value(player,"inventoryContainer","field_71069_bz")==defaults&&window()==windowId;
    }
    private int window()throws ReflectiveOperationException {return (Integer)value(container,"windowId","field_75152_c");}
    private static Object value(Object owner,String...names)throws ReflectiveOperationException {
        return ConfigurationClient.NativeUi.field(owner.getClass(),names).get(owner);
    }
    private static Object call(Object owner,Class<?>[] types,String...names)throws ReflectiveOperationException {
        return invoke(owner,types,new Object[0],names);
    }
    private static Object invoke(Object owner,Class<?>[] types,Object[] args,String...names)throws ReflectiveOperationException {
        return ConfigurationClient.NativeUi.method(owner.getClass(),types,names).invoke(owner,args);
    }
    private static ReflectiveOperationException failure(String reason){return new ReflectiveOperationException(reason);}
}
