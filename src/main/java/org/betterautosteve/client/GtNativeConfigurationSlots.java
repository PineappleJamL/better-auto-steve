package org.betterautosteve.client;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/** 精确MUI1物理槽图；只读原字段，不调用可暂清槽的getItemStackLimit。 */
final class GtNativeConfigurationSlots {
    private static Types shared;
    private GtNativeConfigurationSlots() { }
    private static synchronized Types types()throws ReflectiveOperationException {if(shared==null){shared=new Types();}return shared;}
    static final class Entry {
        final Object nativeSlot,inventory;
        final int physical,x,y;
        final boolean player;
        private final Object widget;
        private final boolean canInsert,canTake,enabled;
        Entry(Object slot,Object inventory,int physical,int x,int y,boolean player,Object widget,
                boolean canInsert,boolean canTake,boolean enabled){
            nativeSlot=slot;this.inventory=inventory;this.physical=physical;this.x=x;this.y=y;this.player=player;
            this.widget=widget;this.canInsert=canInsert;this.canTake=canTake;this.enabled=enabled;
        }
        private boolean sameIdentity(Entry other){
            return nativeSlot==other.nativeSlot&&inventory==other.inventory&&physical==other.physical&&player==other.player
                    &&widget==other.widget&&canInsert==other.canInsert&&canTake==other.canTake&&enabled==other.enabled;
        }
    }
    static final class Snapshot {
        final Object tile;
        final List<Entry> entries;
        private final Object[] identities;
        private final Object[] properties;
        Snapshot(Object tile,List<Entry> entries,Object...identities){
            this(tile,entries,identities,null);
        }
        private Snapshot(Object tile,List<Entry> entries,Object[] identities,Object[] properties){
            this.tile=tile;this.entries=Collections.unmodifiableList(new ArrayList<Entry>(entries));this.identities=identities.clone();this.properties=properties;
        }
        boolean sameIdentity(Snapshot other){
            if(other==null||tile!=other.tile||identities.length!=other.identities.length||entries.size()!=other.entries.size()){return false;}
            for(int i=0;i<identities.length;i++){if(identities[i]!=other.identities[i]){return false;}}
            for(int i=0;i<entries.size();i++){if(!entries.get(i).sameIdentity(other.entries.get(i))){return false;}}
            if(!java.util.Arrays.equals(properties,other.properties)){return false;}
            return true;
        }
        boolean stablePhysical()throws ReflectiveOperationException {
            if(identities.length!=17||properties==null||entries.size()!=39){return false;}
            Types f=types();Object container=identities[0],bag=identities[1],raw=identities[2],context=identities[3],player=identities[4],world=identities[5],
                    meta=identities[10],handler=identities[11],physical=identities[12],list=identities[13],mainInventory=identities[14],playerHandler=identities[15],compose=identities[16];
            // 世界查询可能执行第三方回调；必须先查询，再以原字段作最终稳定核验。
            if(tileGetter(world.getClass()).invoke(world,f.tileX.getInt(tile),f.tileY.getInt(tile),f.tileZ.getInt(tile))!=tile){return false;}
            // 已关闭的窗口允许context进入关闭态，但原物理所有权不能随关闭被遗忘。
            if(f.slots.get(container)!=raw||f.context.get(container)!=context||f.contextPlayer.get(context)!=player||f.contextContainer.get(context)!=container
                    ||f.playerBag.get(player)!=bag||f.playerWorld.get(player)!=world||f.tileWorld.get(tile)!=world
                    ||f.tileMeta.get(tile)!=meta||f.metaBase.get(meta)!=tile||f.metaHandler.get(meta)!=handler||f.handlerMeta.get(handler)!=meta
                    ||f.physical.get(meta)!=physical||f.stackList.get(handler)!=list||f.listArray.get(list)!=physical||f.mainInventory.get(bag)!=mainInventory
                    ||f.playerInventory.get(playerHandler)!=bag||f.compose.get(playerHandler)!=compose||f.wrappedInventory.get(compose)!=bag
                    ||f.minSlot.getInt(playerHandler)!=0||f.maxSlot.getInt(playerHandler)!=Array.getLength(mainInventory)
                    ||!java.util.Arrays.equals(properties,f.properties(tile,meta))||((List<?>)raw).size()!=39){return false;}
            for(int i=0;i<39;i++){
                Entry entry=entries.get(i);Object slot=((List<?>)raw).get(i);
                if(slot!=entry.nativeSlot||f.handler.get(slot)!=(entry.player?playerHandler:handler)||f.handlerIndex.getInt(slot)!=entry.physical
                        ||f.slotIndex.getInt(slot)!=entry.physical||f.slotNumber.getInt(slot)!=i||f.slotInventory.get(slot)!=(entry.player?bag:f.emptyInventory.get(null))
                        ||f.phantom.getBoolean(slot)||f.canInsert.getBoolean(slot)!=entry.canInsert||f.canTake.getBoolean(slot)!=entry.canTake
                        ||f.enabled.getBoolean(slot)!=entry.enabled||f.parentWidget.get(slot)!=entry.widget
                        ||f.widgetSlot.get(entry.widget)!=slot){return false;}
            }
            return true;
        }
    }
    static Snapshot capture(Object container,Object bag,Object expectedTile)throws ReflectiveOperationException {
        Types fields=types();
        fields.exact(container,fields.container,"GT配置不是精确MUI1原生容器");fields.exact(bag,fields.bag,"GT玩家背包不是原主库存");
        Object raw=fields.slots.get(container);fields.exact(raw,ArrayList.class,"GT原生槽表不是标准ArrayList");
        List<?> slots=(List<?>)raw;if(slots.size()!=39){throw failure("GT配置必须完整显示39槽");}
        Object context=fields.context.get(container);fields.exact(context,fields.contextType,"GT原生context未认证");
        Object player=fields.contextPlayer.get(context),world=fields.playerWorld.get(player);
        if(fields.playerBag.get(player)!=bag||fields.contextContainer.get(context)!=container){throw failure("GT窗口context没有绑定同玩家与容器");}
        Object windows=fields.windows.get(context),synced=fields.synced.get(context),queued=fields.queued.get(context),main=fields.main.get(context);
        fields.exact(windows,LinkedList.class,"GT窗口集合未认证");fields.exact(main,fields.windowType,"GT主窗口未认证");
        fields.exact(synced,Class.forName("com.google.common.collect.HashBiMap"),"GT同步窗口表未认证");
        fields.exact(queued,ArrayList.class,"GT延迟开窗表未认证");
        if(((LinkedList<?>)windows).size()!=1||((LinkedList<?>)windows).getFirst()!=main
                ||((Map<?,?>)synced).size()!=1||((Map<?,?>)synced).get(Integer.valueOf(0))!=main||!((List<?>)queued).isEmpty()
                ||fields.windowContext.get(main)!=context||fields.contextClosing.getBoolean(context)){
            throw failure("GT窗口新增、替换、排队或正在关闭");
        }
        Object machineSlot=slots.get(36);fields.exact(machineSlot,fields.baseSlot,"GT机器槽实现未认证");
        Object handler=fields.handler.get(machineSlot);fields.exact(handler,fields.machineHandler,"GT机器槽handler未认证");
        Object meta=fields.handlerMeta.get(handler);fields.exact(meta,fields.steam,"GT窗口不是精确青铜蒸汽炉");
        Object tile=fields.metaBase.get(meta);fields.exact(tile,fields.baseTile,"GT窗口没有真实BaseMetaTileEntity");
        if(expectedTile!=null&&expectedTile!=tile||fields.tileMeta.get(tile)!=meta||fields.metaHandler.get(meta)!=handler
                ||fields.metaId.getShort(tile)!=103||!fields.metaValid.getBoolean(tile)||fields.dead.getBoolean(tile)
                ||fields.invalid.getBoolean(tile)||fields.tileWorld.get(tile)!=world){throw failure("GT窗口meta/base/ID/生命周期或世界不符");}
        if(world==null||tileGetter(world.getClass()).invoke(world,
                fields.tileX.getInt(tile),fields.tileY.getInt(tile),fields.tileZ.getInt(tile))!=tile){throw failure("GT窗口机器已不是世界当前tile");}
        Object physical=fields.physical.get(meta);fields.exact(physical,fields.stackArray,"GT原库存不是原生ItemStack数组");
        Object stackList=fields.stackList.get(handler);fields.exact(stackList,fields.arraysList,"GT handler不是精确原数组包装");
        // 读取真正的包装数组，不能用八个相同的null或序列化物品来冒充同一物理数组。
        if(Array.getLength(physical)!=8||fields.listArray.get(stackList)!=physical){throw failure("GT handler不再包装同一原八槽数组");}
        Object mainInventory=fields.mainInventory.get(bag);
        fields.exact(mainInventory,fields.stackArray,"GT玩家主库存数组未认证");
        int mainCount=Array.getLength(mainInventory);
        if(mainCount!=36&&mainCount!=37){throw failure("GT玩家主库存长度未认证");}
        List<Entry> entries=new ArrayList<Entry>();Object playerHandler=null,compose=null;
        for(int i=0;i<39;i++){
            Object slot=slots.get(i);fields.exact(slot,fields.baseSlot,"GT显示Slot不是精确BaseSlot");
            for(int j=0;j<i;j++){if(slot==slots.get(j)){throw failure("GT原生槽对象重复");}}
            boolean personal=i<36;int index=physicalIndex(i);Object currentHandler=fields.handler.get(slot),backing=fields.slotInventory.get(slot);
            if(fields.slotNumber.getInt(slot)!=i||fields.handlerIndex.getInt(slot)!=index||fields.slotIndex.getInt(slot)!=index
                    ||fields.phantom.getBoolean(slot)){throw failure("GT窗口槽号、原物理index或phantom不符");}
            Object inventory;
            if(personal){
                fields.exact(currentHandler,fields.playerHandler,"GT玩家槽handler不是PlayerMainInvWrapper");
                if(playerHandler==null){playerHandler=currentHandler;compose=fields.compose.get(currentHandler);}
                fields.exact(compose,fields.invWrapper,"GT玩家handler没有精确InvWrapper");
                if(currentHandler!=playerHandler||fields.playerInventory.get(currentHandler)!=bag||fields.compose.get(currentHandler)!=compose
                        ||fields.wrappedInventory.get(compose)!=bag||fields.minSlot.getInt(currentHandler)!=0
                        ||fields.maxSlot.getInt(currentHandler)!=mainCount||backing!=bag){throw failure("GT玩家槽没有绑定同一真实主背包");}
                inventory=bag;
            }else{
                if(currentHandler!=handler||backing!=fields.emptyInventory.get(null)){throw failure("GT机器槽没有同一handler或原占位库存");}
                inventory=handler;
            }
            Object widget=fields.parentWidget.get(slot);fields.exact(widget,fields.slotWidget,"GT槽widget不是精确原生SlotWidget");
            if(fields.widgetSlot.get(widget)!=slot){throw failure("GT槽widget反向引用不符");}
            entries.add(new Entry(slot,inventory,index,fields.x.getInt(slot),fields.y.getInt(slot),personal,widget,
                    fields.canInsert.getBoolean(slot),fields.canTake.getBoolean(slot),fields.enabled.getBoolean(slot)));
        }
        // 全部字段都是被动读取；末尾再次核首尾引用，不触发handler插入、取出或模拟。
        if(fields.context.get(container)!=context||fields.tileMeta.get(tile)!=meta||fields.metaBase.get(meta)!=tile
                ||fields.metaHandler.get(meta)!=handler||fields.physical.get(meta)!=physical||fields.stackList.get(handler)!=stackList
                ||fields.listArray.get(stackList)!=physical||fields.mainInventory.get(bag)!=mainInventory||fields.playerBag.get(player)!=bag
                ||fields.slots.get(container)!=raw||fields.main.get(context)!=main||fields.windows.get(context)!=windows
                ||fields.synced.get(context)!=synced||fields.queued.get(context)!=queued||fields.contextClosing.getBoolean(context)
                ||((LinkedList<?>)windows).size()!=1||((LinkedList<?>)windows).getFirst()!=main
                ||((Map<?,?>)synced).size()!=1||((Map<?,?>)synced).get(Integer.valueOf(0))!=main||!((List<?>)queued).isEmpty()
                ||fields.windowContext.get(main)!=context||fields.contextPlayer.get(context)!=player
                ||fields.contextContainer.get(context)!=container||fields.playerWorld.get(player)!=world){throw failure("GT槽图认证期间引用或窗口集合已变化");}
        return new Snapshot(tile,entries,new Object[]{container,bag,raw,context,player,world,windows,synced,queued,main,meta,handler,physical,stackList,mainInventory,playerHandler,compose},fields.properties(tile,meta));
    }
    static int physicalIndex(int windowSlot){
        if(windowSlot<0||windowSlot>=39){throw new IllegalArgumentException("GT窗口槽号越界");}
        return windowSlot<27?windowSlot+9:windowSlot<36?windowSlot-27:windowSlot==36?5:windowSlot==37?6:3;
    }
    /** 开窗部分失败时先证明真实机器归属，完整槽图另验，不丢失关闭责任。 */
    static boolean owns(Object container,Object bag,Object tile)throws ReflectiveOperationException {
        Types fields=types();
        if(container==null||container.getClass()!=fields.container||tile==null||tile.getClass()!=fields.baseTile){return false;}
        Object context=fields.context.get(container);
        if(context==null||context.getClass()!=fields.contextType||fields.contextContainer.get(context)!=container
                ||fields.playerBag.get(fields.contextPlayer.get(context))!=bag){return false;}
        Object raw=fields.slots.get(container);
        if(raw==null||raw.getClass()!=ArrayList.class||((List<?>)raw).size()>64){return false;}
        Object meta=fields.tileMeta.get(tile);
        for(Object slot:(List<?>)raw){
            if(slot!=null&&slot.getClass()==fields.baseSlot){
                Object handler=fields.handler.get(slot);
                if(handler!=null&&handler.getClass()==fields.machineHandler&&fields.handlerMeta.get(handler)==meta
                        &&meta!=null&&meta.getClass()==fields.steam&&fields.metaHandler.get(meta)==handler&&fields.metaBase.get(meta)==tile){return true;}
            }
        }
        return false;
    }
    private static final class Types {
        final Class<?> container=type("com.gtnewhorizons.modularui.common.internal.wrapper.ModularUIContainer"),bag=type("net.minecraft.entity.player.InventoryPlayer"),
                contextType=type("com.gtnewhorizons.modularui.api.screen.ModularUIContext"),windowType=type("com.gtnewhorizons.modularui.api.screen.ModularWindow"),
                baseSlot=type("com.gtnewhorizons.modularui.common.internal.wrapper.BaseSlot"),machineHandler=type("gregtech.common.gui.modularui.util.MTEItemStackHandler"),
                steam=type("gregtech.common.tileentities.machines.steam.MTESteamFurnaceBronze"),baseTile=type("gregtech.api.metatileentity.BaseMetaTileEntity"),
                stackArray=type("[Lnet.minecraft.item.ItemStack;"),arraysList=type("java.util.Arrays$ArrayList"),
                playerHandler=type("com.gtnewhorizons.modularui.api.forge.PlayerMainInvWrapper"),invWrapper=type("com.gtnewhorizons.modularui.api.forge.InvWrapper"),
                slotWidget=type("com.gtnewhorizons.modularui.common.widget.SlotWidget");
        final Field slots=field("net.minecraft.inventory.Container","inventorySlots","field_75151_b"),context=field(container,"context"),
                contextPlayer=field(contextType,"playerMP"),contextContainer=field(contextType,"container"),windows=field(contextType,"windows"),
                synced=field(contextType,"syncedWindows"),queued=field(contextType,"queuedOpenWindow"),main=field(contextType,"mainWindow"),
                windowContext=field(windowType,"context"),contextClosing=field(contextType,"isClosing"),
                playerBag=field("net.minecraft.entity.player.EntityPlayer","inventory","field_71071_by"),
                playerWorld=field("net.minecraft.entity.Entity","worldObj","field_70170_p"),
                tileWorld=field("net.minecraft.tileentity.TileEntity","worldObj","field_145850_b"),
                tileX=field("net.minecraft.tileentity.TileEntity","xCoord","field_145851_c"),tileY=field("net.minecraft.tileentity.TileEntity","yCoord","field_145848_d"),
                tileZ=field("net.minecraft.tileentity.TileEntity","zCoord","field_145849_e"),
                invalid=field("net.minecraft.tileentity.TileEntity","tileEntityInvalid","field_145846_f"),
                handler=field("com.gtnewhorizons.modularui.api.forge.SlotItemHandler","itemHandler"),
                handlerIndex=field("com.gtnewhorizons.modularui.api.forge.SlotItemHandler","index"),
                handlerMeta=field(machineHandler,"mte"),metaBase=field("gregtech.api.metatileentity.MetaTileEntity","mBaseMetaTileEntity"),
                tileMeta=field(baseTile,"mMetaTileEntity"),metaHandler=field("gregtech.api.metatileentity.MetaTileEntity","inventoryHandler"),
                metaId=field("gregtech.api.metatileentity.CoverableTileEntity","mID"),metaValid=field("gregtech.api.metatileentity.CommonBaseMetaTileEntity","mMetaTileEntityValid"),
                dead=field("gregtech.api.metatileentity.BaseTileEntity","isDead"),physical=field("gregtech.api.metatileentity.CommonMetaTileEntity","mInventory"),
                stackList=field("com.cleanroommc.modularui.utils.item.ItemStackHandler","stacks"),listArray=field(arraysList,"a"),
                mainInventory=field(bag,"mainInventory","field_70462_a"),slotInventory=field("net.minecraft.inventory.Slot","inventory","field_75224_c"),
                slotNumber=field("net.minecraft.inventory.Slot","slotNumber","field_75222_d"),slotIndex=field("net.minecraft.inventory.Slot","slotIndex","field_75225_a"),
                phantom=field(baseSlot,"phantom"),canInsert=field(baseSlot,"canInsert"),canTake=field(baseSlot,"canTake"),enabled=field(baseSlot,"enabled"),
                x=field("net.minecraft.inventory.Slot","xDisplayPosition","field_75223_e"),y=field("net.minecraft.inventory.Slot","yDisplayPosition","field_75221_f"),
                playerInventory=field(playerHandler,"inventoryPlayer"),compose=field("com.gtnewhorizons.modularui.api.forge.RangedWrapper","compose"),
                minSlot=field("com.gtnewhorizons.modularui.api.forge.RangedWrapper","minSlot"),maxSlot=field("com.gtnewhorizons.modularui.api.forge.RangedWrapper","maxSlot"),
                wrappedInventory=field(invWrapper,"inv"),parentWidget=field(baseSlot,"parentWidget"),widgetSlot=field(slotWidget,"slot"),emptyInventory=staticField("com.gtnewhorizons.modularui.api.forge.SlotItemHandler","emptyInventory");
        final Field[] tileProperties={field(baseTile,"mOwnerName"),field(baseTile,"mOwnerUuid"),field(baseTile,"mFacing"),field(baseTile,"mLockUpgrade"),
                field(baseTile,"mInputDisabled"),field(baseTile,"mOutputDisabled"),metaId,metaValid,dead,invalid,
                field("gregtech.api.metatileentity.CoverableTileEntity","covers"),field("gregtech.api.metatileentity.CoverableTileEntity","validCoversMask")};
        final Field[] metaProperties={field("gregtech.api.metatileentity.implementations.MTEBasicMachine","mMainFacing"),
                field("gregtech.api.metatileentity.implementations.MTEBasicMachine","mAllowInputFromOutputSide"),
                field("gregtech.api.metatileentity.implementations.MTEBasicMachine","mDisableFilter"),field("gregtech.api.metatileentity.implementations.MTEBasicMachine","mDisableMultiStack")};
        Types()throws ReflectiveOperationException { }
        Object[] properties(Object tile,Object meta)throws ReflectiveOperationException {
            Object[] result=new Object[tileProperties.length+metaProperties.length+6];int i=0;
            for(Field field:tileProperties){result[i++]=field.get(tile);}for(Field field:metaProperties){result[i++]=field.get(meta);}
            Object covers=tileProperties[tileProperties.length-2].get(tile);if(covers==null||Array.getLength(covers)!=6){throw failure("GT配置覆盖数组形状已变化");}
            for(int side=0;side<6;side++){result[i++]=Array.get(covers,side);}return result;
        }
        void exact(Object value,Class<?> expected,String reason)throws ReflectiveOperationException{if(value==null||value.getClass()!=expected){throw failure(reason);}}
    }
    private static Class<?> type(String name)throws ClassNotFoundException{return Class.forName(name);}
    private static Method tileGetter(Class<?> owner)throws ReflectiveOperationException {
        for(String name:new String[]{"getTileEntity","func_147438_o"}){try{return owner.getMethod(name,int.class,int.class,int.class);}
            catch(NoSuchMethodException absent){/* 精确MCP/SRG入口。 */}}
        throw new NoSuchMethodException("getTileEntity");
    }
    private static Field field(String owner,String...names)throws ReflectiveOperationException{return field(type(owner),names);}
    private static Field field(Class<?> owner,String...names)throws ReflectiveOperationException{
        for(String name:names){try{Field value=owner.getDeclaredField(name);if(Modifier.isStatic(value.getModifiers())){throw failure("GT实例字段不是原声明："+name);}value.setAccessible(true);return value;}
            catch(NoSuchFieldException absent){/* 仅支持本版MCP/SRG别名。 */}}
        throw new NoSuchFieldException(names[0]);
    }
    private static Field staticField(String owner,String name)throws ReflectiveOperationException{
        Field value=type(owner).getDeclaredField(name);if(!Modifier.isStatic(value.getModifiers())){throw failure("GT静态占位字段声明不符");}value.setAccessible(true);return value;
    }
    private static ReflectiveOperationException failure(String message){return new ReflectiveOperationException(message);}
}
