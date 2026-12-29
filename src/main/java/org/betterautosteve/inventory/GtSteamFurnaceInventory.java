package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Location;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** 精确GT青铜蒸汽炉库存；只认证库存与权限，不读取机器加工状态。 */
public final class GtSteamFurnaceInventory {
    private static final Logger LOG=LogManager.getLogger(GtSteamFurnaceInventory.class);
    public static final String ADAPTER="gregtech-steam-furnace-bronze";
    public static final int INPUT_SLOT=5,OUTPUT_SLOT=6,SLOT_COUNT=8;
    private final Access access;
    private final String worldKey;
    private final Object world;
    private final Thread owner=Thread.currentThread();
    private long started;
    private int work;
    private boolean slowLogged;

    public GtSteamFurnaceInventory(Object player,String worldKey)throws ReflectiveOperationException {
        this(new ReflectiveAccess(player),worldKey);
    }
    GtSteamFurnaceInventory(Access access,String worldKey)throws ReflectiveOperationException {
        if(access==null||worldKey==null||worldKey.isEmpty()){throw new IllegalArgumentException("缺少GT库存上下文");}
        this.access=access;this.worldKey=worldKey;world=access.world();
        if(world==null){throw failure("GT库存世界未就绪");}
    }
    public static boolean logisticsEndpoint(Endpoint endpoint) {
        return endpoint!=null&&ADAPTER.equals(endpoint.adapter)&&endpoint.adapterVersion==1&&endpoint.location==Location.BLOCK
                &&endpoint.playerUuid==null&&(endpoint.slot==INPUT_SLOT&&endpoint.side==1||endpoint.slot==OUTPUT_SLOT&&endpoint.side==0);
    }
    private void context(Endpoint endpoint)throws ReflectiveOperationException {
        boolean station=endpoint!=null&&endpoint.slot==0&&endpoint.side==-1;
        if(Thread.currentThread()!=owner||endpoint==null||!worldKey.equals(endpoint.worldKey)
                ||!ADAPTER.equals(endpoint.adapter)||endpoint.adapterVersion!=1||endpoint.location!=Location.BLOCK
                ||endpoint.playerUuid!=null||!station&&!logisticsEndpoint(endpoint)){throw failure("GT库存线程、世界或槽位未认证");}
    }
    /** 正规原生配置窗口可保持打开；执行器另核默认窗口和空光标，不在此扩权。 */
    public Object validateStation(Endpoint station)throws ReflectiveOperationException {
        if(station==null||station.slot!=0||station.side!=-1){throw failure("GT整机配置端点无效");}
        return inventory(station);
    }
    Object inventory(Endpoint endpoint)throws ReflectiveOperationException {
        context(endpoint);started=access.nanoTime();work=0;slowLogged=false;validateWorld(endpoint);
        if(!access.loaded(world,endpoint)){throw failure("GT库存所在区块未加载");}
        Object tile=access.tile(world,endpoint),guard=access.guard(tile,endpoint);
        // 原生usable可能认领空owner；guard必须先以原字段拒绝未认领机器。
        if(!access.usable(tile)||access.size(tile)!=SLOT_COUNT){throw failure("GT原生库存权限或形状拒绝");}
        int limit=access.limit(tile);if(limit<1||limit>64){throw failure("GT库存上限未认证");}
        validateWorld(endpoint);
        if(!access.loaded(world,endpoint)||access.tile(world,endpoint)!=tile||!access.stable(guard)){throw failure("GT库存权限回调后物理身份或权限结构改变");}
        budget();return tile;
    }
    private void validateWorld(Endpoint endpoint)throws ReflectiveOperationException {
        if(access.world()!=world||!access.serverPlayer()||access.remote(world)||access.dimension()!=endpoint.dimension
                ||!access.reachable(endpoint)){throw failure("GT库存须同世界服务端玩家且真实近距");}
        budget();
    }
    Object guard(Object tile,Endpoint endpoint)throws ReflectiveOperationException {context(endpoint);return access.guard(tile,endpoint);}
    boolean stable(Object guard)throws ReflectiveOperationException {return access.stable(guard);}
    Object[] slots(Object tile)throws ReflectiveOperationException {return access.slots(tile);}
    Object sideGuard(Object tile,Endpoint endpoint)throws ReflectiveOperationException {
        if(!logisticsEndpoint(endpoint)){throw failure("GT库存侧面端点无效");}
        Object guard=guard(tile,endpoint);int[] slots=access.accessible(tile,endpoint.side);
        if(slots==null||slots.length<1||slots.length>SLOT_COUNT){throw failure("GT原生侧槽列表无效");}
        boolean[] seen=new boolean[SLOT_COUNT];boolean found=false;
        for(int slot:slots){if(slot<0||slot>=SLOT_COUNT||seen[slot]){throw failure("GT原生侧槽越界或重复");}seen[slot]=true;found|=slot==endpoint.slot;}
        if(!found||!stable(guard)){throw failure("GT原生侧面不可访问或回调改变权限");}return guard;
    }
    boolean insert(Object tile,Endpoint endpoint,Object subject)throws ReflectiveOperationException {
        Object guard=sideGuard(tile,endpoint);
        boolean result=endpoint.slot==INPUT_SLOT&&access.insert(tile,endpoint.slot,subject,endpoint.side);
        if(!stable(guard)){throw failure("GT插入规则回调改变权限结构");}return result;
    }
    boolean extract(Object tile,Endpoint endpoint,Object subject)throws ReflectiveOperationException {
        Object guard=sideGuard(tile,endpoint);
        boolean result=endpoint.slot==OUTPUT_SLOT&&access.extract(tile,endpoint.slot,subject,endpoint.side);
        if(!stable(guard)){throw failure("GT取出规则回调改变权限结构");}return result;
    }
    Object decr(Object tile,int slot,int count)throws ReflectiveOperationException {
        if(slot!=OUTPUT_SLOT||count<1){throw failure("GT输出拆栈范围无效");}return access.decr(tile,slot,count);
    }
    /** 发布完整八个真实物理槽的纯数据，未选择的槽不因此获得搬运授权。 */
    public Map<String,Object> captureInventory(Endpoint station)throws ReflectiveOperationException {
        Object tile=validateStation(station),guard=guard(tile,station);long begun=started;Object[] array=slots(tile),raw=array.clone();
        if(array.length!=SLOT_COUNT){throw failure("GT整机库存数组无效");}
        Object[] originals=new Object[SLOT_COUNT],copies=new Object[SLOT_COUNT],copyGuards=new Object[SLOT_COUNT];
        for(int i=0;i<SLOT_COUNT;i++){originals[i]=access.freezeStack(raw[i]);}
        for(int i=0;i<SLOT_COUNT;i++){
            copies[i]=access.copy(raw[i]);copyGuards[i]=access.freezeStack(copies[i]);
            if((raw[i]==null?copies[i]!=null:copies[i]==null||copies[i]==raw[i])||!access.equivalent(raw[i],copies[i])){
                throw failure("GT库存原生深拷贝不能保持完整身份、数量和NBT");
            }budget();
        }
        List<Map<String,Object>> result=new ArrayList<Map<String,Object>>();
        for(int i=0;i<SLOT_COUNT;i++){
            Map<String,Object> item=new LinkedHashMap<String,Object>(access.item(copies[i]));
            item.put("slot",i);item.put("slotLimit",access.limit(tile));result.add(Collections.unmodifiableMap(item));budget();
        }
        Object current=inventory(station);started=begun;budget();
        if(current!=tile||slots(tile)!=array||!stable(guard)){throw failure("GT整机读取期间物理身份或权限改变");}
        for(int i=0;i<SLOT_COUNT;i++){
            if(array[i]!=raw[i]||!access.stableStack(originals[i])||!access.stableStack(copyGuards[i])){throw failure("GT整机读取回调改变原槽或副本");}
        }
        if(!stable(guard)||slots(tile)!=array){throw failure("GT整机末尾原字段不稳定");}
        Map<String,Object> data=new LinkedHashMap<String,Object>();data.put("kind","gt-steam-furnace-inventory-observation");data.put("executable",false);
        data.put("station",station.toData());data.put("slots",Collections.unmodifiableList(result));return Collections.unmodifiableMap(data);
    }
    private void budget()throws ReflectiveOperationException {
        if(++work>128){throw failure("GT库存结构工作预算耗尽");}
        long elapsed=access.nanoTime()-started;
        if(elapsed>50000000L&&!slowLogged){slowLogged=true;LOG.warn("event=gt_inventory_atomic_slow elapsedNs={} work={}",elapsed,work);}
    }

    interface Access {
        default long nanoTime(){return System.nanoTime();}
        Object world()throws ReflectiveOperationException;
        boolean serverPlayer()throws ReflectiveOperationException;
        boolean remote(Object world)throws ReflectiveOperationException;
        int dimension()throws ReflectiveOperationException;
        boolean reachable(Endpoint endpoint)throws ReflectiveOperationException;
        boolean loaded(Object world,Endpoint endpoint)throws ReflectiveOperationException;
        Object tile(Object world,Endpoint endpoint)throws ReflectiveOperationException;
        Object guard(Object tile,Endpoint endpoint)throws ReflectiveOperationException;
        boolean stable(Object guard)throws ReflectiveOperationException;
        boolean usable(Object tile)throws ReflectiveOperationException;
        int size(Object tile)throws ReflectiveOperationException;
        int limit(Object tile)throws ReflectiveOperationException;
        Object[] slots(Object tile)throws ReflectiveOperationException;
        int[] accessible(Object tile,int side)throws ReflectiveOperationException;
        boolean insert(Object tile,int slot,Object stack,int side)throws ReflectiveOperationException;
        boolean extract(Object tile,int slot,Object stack,int side)throws ReflectiveOperationException;
        Object decr(Object tile,int slot,int count)throws ReflectiveOperationException;
        Object copy(Object stack)throws ReflectiveOperationException;
        boolean equivalent(Object original,Object copy)throws ReflectiveOperationException;
        Object freezeStack(Object stack)throws ReflectiveOperationException;
        boolean stableStack(Object guard)throws ReflectiveOperationException;
        Map<String,Object> item(Object stack)throws ReflectiveOperationException;
    }
    private static final class ReflectiveAccess implements Access {
        final Object player,world,uuid,capabilities,noCover;
        final Class<?> baseType,steamType,stackType,playerType,directionType;
        final FurnaceReader.ReflectiveAccess stacks;
        final Field metaField,idField,validField,deadField,inventoryField,baseField,ownerField,ownerUuidField,facingField,mainFacingField;
        final Field coversField,coverMaskField,lockField,inputDisabledField,outputDisabledField,inputCountField,allowSideField,filterField,multiField,noCoverField;
        final Field worldField,remoteField,xField,yField,zField,invalidField,playerWorldField,playerUuidField,playerDimensionField,capabilitiesField,allowEditField;
        final Field delegateField,referantField;
        final Method usable,size,limit,accessible,insert,extract,decr;
        ReflectiveAccess(Object player)throws ReflectiveOperationException {
            this.player=player;playerType=Class.forName("net.minecraft.entity.player.EntityPlayer");
            if(player==null||player.getClass()!=Class.forName("net.minecraft.entity.player.EntityPlayerMP")){throw failure("GT库存只认证原生服务端玩家");}
            stacks=new FurnaceReader.ReflectiveAccess(player);stackType=Class.forName("net.minecraft.item.ItemStack");
            delegateField=direct(stackType,Class.forName("cpw.mods.fml.common.registry.RegistryDelegate"),"delegate");
            referantField=direct(Class.forName("cpw.mods.fml.common.registry.RegistryDelegate$Delegate"),Object.class,"referant");
            baseType=Class.forName("gregtech.api.metatileentity.BaseMetaTileEntity");
            steamType=Class.forName("gregtech.common.tileentities.machines.steam.MTESteamFurnaceBronze");
            Class<?> commonBase=Class.forName("gregtech.api.metatileentity.CommonBaseMetaTileEntity"),baseTile=Class.forName("gregtech.api.metatileentity.BaseTileEntity");
            Class<?> metaType=Class.forName("gregtech.api.metatileentity.MetaTileEntity"),commonMeta=Class.forName("gregtech.api.metatileentity.CommonMetaTileEntity");
            Class<?> coverType=Class.forName("gregtech.api.metatileentity.CoverableTileEntity"),basicType=Class.forName("gregtech.api.metatileentity.implementations.MTEBasicMachine");
            directionType=Class.forName("net.minecraftforge.common.util.ForgeDirection");
            metaField=direct(baseType,metaType,"mMetaTileEntity");idField=direct(coverType,short.class,"mID");validField=direct(commonBase,boolean.class,"mMetaTileEntityValid");deadField=direct(baseTile,boolean.class,"isDead");
            inventoryField=direct(commonMeta,Array.newInstance(stackType,0).getClass(),"mInventory");
            baseField=direct(metaType,Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity"),"mBaseMetaTileEntity");
            ownerField=direct(baseType,String.class,"mOwnerName");ownerUuidField=direct(baseType,UUID.class,"mOwnerUuid");
            facingField=direct(baseType,directionType,"mFacing");mainFacingField=direct(basicType,directionType,"mMainFacing");
            coversField=direct(coverType,Array.newInstance(Class.forName("gregtech.common.covers.Cover"),0).getClass(),"covers");coverMaskField=direct(coverType,byte.class,"validCoversMask");
            lockField=direct(baseType,boolean.class,"mLockUpgrade");inputDisabledField=direct(baseType,boolean.class,"mInputDisabled");outputDisabledField=direct(baseType,boolean.class,"mOutputDisabled");
            inputCountField=direct(basicType,int.class,"mInputSlotCount");allowSideField=direct(basicType,boolean.class,"mAllowInputFromOutputSide");filterField=direct(basicType,boolean.class,"mDisableFilter");multiField=direct(basicType,boolean.class,"mDisableMultiStack");
            noCoverField=Class.forName("gregtech.api.covers.CoverRegistry").getDeclaredField("NO_COVER");
            if(!Modifier.isStatic(noCoverField.getModifiers())||!Modifier.isFinal(noCoverField.getModifiers())){throw failure("GT无覆盖单例归属无效");}noCoverField.setAccessible(true);noCover=noCoverField.get(null);
            if(noCover==null){throw failure("GT无覆盖单例未就绪");}
            Class<?> tileType=Class.forName("net.minecraft.tileentity.TileEntity"),entityType=Class.forName("net.minecraft.entity.Entity"),worldType=Class.forName("net.minecraft.world.World");
            worldField=aliases(tileType,worldType,"worldObj","field_145850_b");remoteField=aliases(worldType,boolean.class,"isRemote","field_72995_K");xField=aliases(tileType,int.class,"xCoord","field_145851_c");yField=aliases(tileType,int.class,"yCoord","field_145848_d");zField=aliases(tileType,int.class,"zCoord","field_145849_e");invalidField=aliases(tileType,boolean.class,"tileEntityInvalid","field_145846_f");
            playerWorldField=aliases(entityType,Class.forName("net.minecraft.world.World"),"worldObj","field_70170_p");playerUuidField=aliases(entityType,UUID.class,"entityUniqueID","field_96093_i");playerDimensionField=aliases(entityType,int.class,"dimension","field_71093_bK");
            capabilitiesField=aliases(playerType,Class.forName("net.minecraft.entity.player.PlayerCapabilities"),"capabilities","field_71075_bZ");allowEditField=aliases(capabilitiesField.getType(),boolean.class,"allowEdit","field_75099_e");
            world=playerWorldField.get(player);uuid=playerUuidField.get(player);capabilities=capabilitiesField.get(player);
            if(uuid==null||uuid.getClass()!=UUID.class||capabilities==null||capabilities.getClass()!=capabilitiesField.getType()){throw failure("GT真实玩家身份或权限结构无效");}
            usable=method(baseType,boolean.class,new Class<?>[]{playerType},"isUseableByPlayer","func_70300_a");
            size=method(baseType,int.class,new Class<?>[0],"getSizeInventory","func_70302_i_");limit=method(baseType,int.class,new Class<?>[0],"getInventoryStackLimit","func_70297_j_");
            accessible=method(baseType,int[].class,new Class<?>[]{int.class},"getAccessibleSlotsFromSide","func_94128_d");
            insert=method(baseType,boolean.class,new Class<?>[]{int.class,stackType,int.class},"canInsertItem","func_102007_a");extract=method(baseType,boolean.class,new Class<?>[]{int.class,stackType,int.class},"canExtractItem","func_102008_b");
            decr=method(baseType,stackType,new Class<?>[]{int.class,int.class},"decrStackSize","func_70298_a");
            // 只支持本轮已逐方法核对的发行；未知版本不借同名类自动扩权。
            Object loader=Class.forName("cpw.mods.fml.common.Loader").getMethod("instance").invoke(null);
            Object indexed=loader.getClass().getMethod("getIndexedModList").invoke(loader);Object mod=indexed instanceof Map<?,?>?((Map<?,?>)indexed).get("gregtech"):null;
            if(mod==null||!"5.09.54.275".equals(mod.getClass().getMethod("getVersion").invoke(mod))){throw failure("GT库存发行版本未认证");}
        }
        @Override public Object world()throws ReflectiveOperationException{return stacks.world();}
        @Override public boolean serverPlayer(){return stacks.serverPlayer();}
        @Override public boolean remote(Object value)throws ReflectiveOperationException{return stacks.remote(value);}
        @Override public int dimension()throws ReflectiveOperationException{return stacks.dimension();}
        @Override public boolean reachable(Endpoint endpoint)throws ReflectiveOperationException{return stacks.reachable(endpoint);}
        @Override public boolean loaded(Object value,Endpoint endpoint)throws ReflectiveOperationException{return stacks.loaded(value,endpoint);}
        @Override public Object tile(Object value,Endpoint endpoint)throws ReflectiveOperationException{return stacks.tile(value,endpoint);}
        @Override public Object guard(Object tile,Endpoint endpoint)throws ReflectiveOperationException{return new RawGuard(tile,endpoint);}
        @Override public boolean stable(Object guard)throws ReflectiveOperationException{return guard instanceof RawGuard&&((RawGuard)guard).unchanged();}
        @Override public boolean usable(Object tile)throws ReflectiveOperationException{return Boolean.TRUE.equals(usable.invoke(tile,player));}
        @Override public int size(Object tile)throws ReflectiveOperationException{return (Integer)size.invoke(tile);}
        @Override public int limit(Object tile)throws ReflectiveOperationException{return (Integer)limit.invoke(tile);}
        @Override public Object[] slots(Object tile)throws ReflectiveOperationException {
            if(tile==null||tile.getClass()!=baseType){throw failure("GT库存不是精确Base");}Object meta=metaField.get(tile);
            if(meta==null||meta.getClass()!=steamType){throw failure("GT库存不是精确青铜蒸汽炉");}Object value=inventoryField.get(meta);
            if(value==null||value.getClass()!=inventoryField.getType()||Array.getLength(value)!=SLOT_COUNT){throw failure("GT库存原数组不是八槽");}return (Object[])value;
        }
        @Override public int[] accessible(Object tile,int side)throws ReflectiveOperationException{return (int[])accessible.invoke(tile,side);}
        @Override public boolean insert(Object tile,int slot,Object stack,int side)throws ReflectiveOperationException {
            return !inputDisabledField.getBoolean(tile)&&Boolean.TRUE.equals(insert.invoke(tile,slot,stack,side));
        }
        @Override public boolean extract(Object tile,int slot,Object stack,int side)throws ReflectiveOperationException {
            return !outputDisabledField.getBoolean(tile)&&Boolean.TRUE.equals(extract.invoke(tile,slot,stack,side));
        }
        @Override public Object decr(Object tile,int slot,int count)throws ReflectiveOperationException{return decr.invoke(tile,slot,count);}
        @Override public Object copy(Object stack)throws ReflectiveOperationException{return stack==null?null:stacks.copy(stack);}
        @Override public boolean equivalent(Object original,Object copy)throws ReflectiveOperationException {
            if(original==null||copy==null){return original==copy;}
            FurnaceReader.NativeStackState a=(FurnaceReader.NativeStackState)stacks.freeze(original),b=(FurnaceReader.NativeStackState)stacks.freeze(copy);
            // 只比较已认证原生字段与标准NBT；不再执行物品身份钩子来证明copy保真。
            return a.item==b.item&&a.count==b.count&&a.damage==b.damage&&java.util.Objects.equals(a.tagCopy,b.tagCopy)
                    &&(a.tag==null||a.tag!=b.tag)&&referantField.get(delegateField.get(original))==referantField.get(delegateField.get(copy))
                    &&a.unchanged()&&b.unchanged();
        }
        @Override public Object freezeStack(Object stack)throws ReflectiveOperationException{return stacks.freeze(stack);}
        @Override public boolean stableStack(Object guard)throws ReflectiveOperationException{return stacks.stable(guard);}
        @Override public Map<String,Object> item(Object stack)throws ReflectiveOperationException{return stacks.item(stack);}

        private final class RawGuard {
            final Object tile,meta,array,covers,ownerName,ownerUuid,front,main;
            final Endpoint endpoint;
            final boolean locked,inputDisabled,outputDisabled,allowSide,filter,multi;
            RawGuard(Object tile,Endpoint endpoint)throws ReflectiveOperationException {
                if(tile==null||tile.getClass()!=baseType){throw failure("GT物理类型未认证");}this.tile=tile;this.endpoint=endpoint;
                meta=metaField.get(tile);if(meta==null||meta.getClass()!=steamType){throw failure("GT元机器类型未认证");}
                ownerName=ownerField.get(tile);ownerUuid=ownerUuidField.get(tile);
                if(!(ownerName instanceof String)||((String)ownerName).isEmpty()||ownerUuid==null||ownerUuid.getClass()!=UUID.class){throw failure("GT机器尚未明确认领，请先正常放置或打开认领");}
                array=slots(tile);covers=coversField.get(tile);front=facingField.get(tile);main=mainFacingField.get(meta);
                locked=lockField.getBoolean(tile);inputDisabled=inputDisabledField.getBoolean(tile);outputDisabled=outputDisabledField.getBoolean(tile);
                allowSide=allowSideField.getBoolean(meta);filter=filterField.getBoolean(meta);multi=multiField.getBoolean(meta);
                if(front==null||front.getClass()!=directionType||main==null||main.getClass()!=directionType||!unchanged()){throw failure("GT机器原字段、覆盖或生命周期未认证");}
            }
            boolean unchanged()throws ReflectiveOperationException {
                if(metaField.get(tile)!=meta||inventoryField.get(meta)!=array||baseField.get(meta)!=tile||idField.getShort(tile)!=103
                        ||!validField.getBoolean(tile)||deadField.getBoolean(tile)||invalidField.getBoolean(tile)||inputCountField.getInt(meta)!=1
                        ||ownerField.get(tile)!=ownerName||ownerUuidField.get(tile)!=ownerUuid||facingField.get(tile)!=front||mainFacingField.get(meta)!=main
                        ||coversField.get(tile)!=covers||covers==null||covers.getClass()!=coversField.getType()||Array.getLength(covers)!=6||coverMaskField.getByte(tile)!=0
                        ||noCoverField.get(null)!=noCover||lockField.getBoolean(tile)!=locked||inputDisabledField.getBoolean(tile)!=inputDisabled||outputDisabledField.getBoolean(tile)!=outputDisabled
                        ||allowSideField.getBoolean(meta)!=allowSide||filterField.getBoolean(meta)!=filter||multiField.getBoolean(meta)!=multi
                        ||worldField.get(tile)!=world||remoteField.getBoolean(world)||xField.getInt(tile)!=endpoint.x||yField.getInt(tile)!=endpoint.y||zField.getInt(tile)!=endpoint.z
                        ||playerWorldField.get(player)!=world||playerUuidField.get(player)!=uuid||playerDimensionField.getInt(player)!=endpoint.dimension
                        ||capabilitiesField.get(player)!=capabilities||!allowEditField.getBoolean(capabilities)){return false;}
                for(int i=0;i<6;i++){if(Array.get(covers,i)!=noCover){return false;}}
                return stacks.pose!=null&&stacks.pose.unchanged(player);
            }
        }
    }
    private static Field direct(Class<?> owner,Class<?> type,String name)throws ReflectiveOperationException {
        Field field=owner.getDeclaredField(name);
        if(field.getType()!=type||Modifier.isStatic(field.getModifiers())){throw failure("GT原字段声明归属或类型不符："+name);}field.setAccessible(true);return field;
    }
    private static Field aliases(Class<?> owner,Class<?> type,String...names)throws ReflectiveOperationException {
        for(String name:names){try{return direct(owner,type,name);}catch(NoSuchFieldException absent){/* 精确本版MCP/SRG别名。 */}}throw new NoSuchFieldException(names[0]);
    }
    private static Method method(Class<?> owner,Class<?> result,Class<?>[] arguments,String...names)throws ReflectiveOperationException {
        for(String name:names){try{Method method=owner.getMethod(name,arguments);if(method.getDeclaringClass()!=owner||method.getReturnType()!=result||Modifier.isStatic(method.getModifiers())){throw failure("GT库存方法声明不符："+name);}return method;}catch(NoSuchMethodException absent){/* 精确本版MCP/SRG别名。 */}}throw new NoSuchMethodException(names[0]);
    }
    private static ReflectiveOperationException failure(String reason){return new ReflectiveOperationException(reason);}
}
