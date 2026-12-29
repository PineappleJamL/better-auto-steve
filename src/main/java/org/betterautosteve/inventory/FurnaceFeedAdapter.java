package org.betterautosteve.inventory;

import org.betterautosteve.task.FurnaceFeedTransaction;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Map;

/** 唯一Runtime在pending持久确认后调用的原版炉投料端口；不推进机器、不操作燃料。 */
public final class FurnaceFeedAdapter {
    private static final org.apache.logging.log4j.Logger LOG=org.apache.logging.log4j.LogManager.getLogger(FurnaceFeedAdapter.class);
    private static volatile long lastSlowReport;
    private final Access access;
    private final String worldKey;
    private final Thread owner=Thread.currentThread();
    private boolean uncertain;
    private long started;
    private int work;
    // 未知时保留原生候选和完整基线；候选可能已经插入，不把这些引用冒称可全额退还的托管余额。
    private Snapshot attempted;
    private Object attemptedSource,attemptedInput;

    public FurnaceFeedAdapter(Object player,String worldKey)throws ReflectiveOperationException {
        this(new ReflectiveAccess(player,worldKey),worldKey);
    }
    FurnaceFeedAdapter(Access access,String worldKey) {
        if(access==null||worldKey==null||worldKey.isEmpty()){throw new IllegalArgumentException("缺少投料上下文");}
        this.access=access;this.worldKey=worldKey;
    }
    public boolean needsRescan(){return uncertain;}
    boolean hasAttemptEvidence(){return attempted!=null&&attemptedInput!=null;}

    public TransferReceipt feed(FurnaceFeedTransaction.Request request,String episode,long sequence)throws ReflectiveOperationException {
        if(Thread.currentThread()!=owner||uncertain||request==null||!worldKey.equals(request.transfer.target.worldKey)
                ||!request.transfer.episode.equals(episode)||sequence<=request.transfer.serverSequence){
            throw failure("投料线程、代次、序号或上次未知结果不允许执行");
        }
        started=access.nanoTime();work=0;TransferIntent transfer=request.transfer;
        Object tile=access.validate(request.permit.station,transfer.source);budget();
        Snapshot before=new Snapshot(tile,request);
        if(before.furnace[0]!=null||before.furnace[2]!=null||before.timers[2]!=0){throw failure("首投前原料、产物须空且无未解释加工进度");}
        if(transfer.sourceLimit!=before.bagLimit||transfer.targetLimit!=before.furnaceLimit||before.timers[0]<0||before.timers[1]<0){
            throw failure("真实槽容量或燃时基线无效");
        }
        for(int i=0;i<36;i++){
            if(!request.before.get(i).toData().equals(before.bagItems[i].toData())){throw failure("完整背包或私人基线已变化");}
        }
        int source=transfer.source.slot;Object raw=before.bag[source];
        Object sourceLimitGuard=access.freezeLimit(raw,before.bagItems[source].stackLimit);
        Object candidate=copy(raw,(int)transfer.count,before.bagItems[source]);Object candidateGuard=access.freeze(candidate);
        Object result=access.recipe(candidate);budget();
        if(!access.stable(candidateGuard)){throw failure("配方查询修改了原料副本");}
        Object resultGuard=access.freeze(result);Stack output=describe(result,before.furnaceLimit);
        Object outputLimitGuard=access.freezeLimit(result,output.stackLimit);
        Object resultCopy=copy(result,output.count,output);Object resultCopyGuard=access.freeze(resultCopy);
        if(!request.permit.outputItem.equals(output.item)||request.permit.outputPerRun!=output.count){throw failure("当前原生配方结果完整身份或产率与冻结路线不符");}
        long produced=Math.multiplyExact(transfer.count,output.count);
        if(produced>Math.min(output.stackLimit,before.furnaceLimit)||transfer.count>Math.min(before.bagItems[source].stackLimit,before.furnaceLimit)){
            throw failure("当前整批输入或实际产物超过原生单槽容量");
        }
        // 首片不整理私人栈：为全部产物及全部原料收尾分别保留真实可用空槽。
        int empty=0;for(int i=0;i<36;i++){if(before.bagItems[i].count-(i==source?transfer.count:0)==0){empty++;}}
        long outputSlots=(produced+Math.min(output.stackLimit,before.bagLimit)-1)/Math.min(output.stackLimit,before.bagLimit);
        long materialSlots=(transfer.count+Math.min(before.bagItems[source].stackLimit,before.bagLimit)-1)/Math.min(before.bagItems[source].stackLimit,before.bagLimit);
        if(empty<outputSlots+materialSlots){throw failure("真实产物及全部未转换原料收尾空槽不足");}
        int[] accessible=access.accessible(tile,1);budget();
        if(accessible==null||accessible.length!=1||accessible[0]!=0){throw failure("真实顶面可接收槽不是唯一input0");}
        int[] topSlots=accessible.clone();
        requireRule(raw,before.bagItems[source],tile,source,(int)transfer.count,0);
        requireRule(raw,before.bagItems[source],tile,source,(int)transfer.count,1);
        requireRule(raw,before.bagItems[source],tile,source,(int)transfer.count,2);
        Object remaining=copy(raw,(int)transfer.sourceExpectedAfter,before.bagItems[source]);
        Object inserted=copy(raw,(int)transfer.count,before.bagItems[source]);
        Object remainingGuard=access.freeze(remaining),insertedGuard=access.freeze(inserted);
        // 最后一轮权限/世界回调之后只读直接原字段守卫；不再序列化物品或运行配方钩子。
        if(access.validate(request.permit.station,transfer.source)!=tile||!before.unchanged(-1,null,null)
                ||!access.stable(candidateGuard)||!access.stable(resultGuard)||!access.stable(resultCopyGuard)
                ||!access.stable(remainingGuard)||!access.stable(insertedGuard)
                ||!access.stableLimit(sourceLimitGuard)||!access.stableLimit(outputLimitGuard)
                ||!access.sideUnchanged(tile,accessible,topSlots)){throw failure("首次写入前候选、完整39槽、计时或物理上下文变化");}
        budget();
        // 写调用可能只执行部分；一旦尝试就粘性未知，只有所有即时和dirty后终检通过才解除。
        uncertain=true;attempted=before;attemptedSource=remaining;attemptedInput=inserted;
        try {
            access.putBag(source,remaining);access.putInput(tile,inserted);
            if(!before.unchanged(source,remaining,inserted)||!access.stable(remainingGuard)||!access.stable(insertedGuard)
                    ||!access.stableLimit(sourceLimitGuard)||!access.stableLimit(outputLimitGuard)||!access.sideUnchanged(tile,accessible,topSlots)){
                throw failure("投料后完整双端或旁槽守恒失败");
            }
            access.dirty(tile);
            if(access.validate(request.permit.station,transfer.source)!=tile||!before.unchanged(source,remaining,inserted)
                    ||!access.stable(remainingGuard)||!access.stable(insertedGuard)||!access.stable(resultGuard)
                    ||!access.stable(resultCopyGuard)||!access.stable(candidateGuard)
                    ||!access.stableLimit(sourceLimitGuard)||!access.stableLimit(outputLimitGuard)
                    ||!access.sideUnchanged(tile,accessible,topSlots)){throw failure("投料通知后物品、计时或上下文被改变");}
            TransferReceipt receipt=new TransferReceipt(transfer,episode,sequence,
                    transfer.sourceExpectedAfter==0?null:transfer.item,transfer.sourceExpectedAfter,transfer.item,transfer.targetExpectedAfter);
            uncertain=false;attempted=null;attemptedSource=null;attemptedInput=null;return receipt;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            throw new ReflectiveOperationException("熔炉投料已尝试，完整结果待核对；不得重发或盲回滚",error);
        }
    }
    private void requireRule(Object raw,Stack original,Object tile,int source,int count,int rule)throws ReflectiveOperationException {
        Object subject=copy(raw,count,original);Object guard=access.freeze(subject);
        boolean allowed=rule==0?access.valid(tile,subject):rule==1?access.insert(tile,subject):access.canTake(source,subject);
        budget();if(!allowed||!access.stable(guard)){throw failure("实际槽规则、权限或查询材料副本未保持");}
    }
    private Object copy(Object raw,int count,Stack expected)throws ReflectiveOperationException {
        Object guard=access.freeze(raw);Object value=access.copy(raw,count);budget();
        Stack actual=describe(value,expected.slotLimit);
        if(!access.stable(guard)||(count==0?value!=null:!expected.item.equals(actual.item)||actual.count!=count
                ||actual.stackLimit!=expected.stackLimit||raw==value)){throw failure("原生复制改变原栈或副本身份、数量、上限");}
        return value;
    }
    private Stack describe(Object raw,int limit)throws ReflectiveOperationException {
        Object guard=access.freeze(raw);Stack result=access.describe(raw,limit);budget();
        if(result==null||!access.stable(guard)){throw failure("原生物品身份读取期间变化");}return result;
    }
    private void budget()throws ReflectiveOperationException {
        if(++work>4096){throw failure("投料核验超过有限步骤");}
        long elapsed=access.nanoTime()-started,now=System.nanoTime();
        if(elapsed>50000000L&&now-lastSlowReport>1000000000L){
            lastSlowReport=now;LOG.warn("event=furnace_feed_slow elapsedNs={}",elapsed);
        }
    }
    private final class Snapshot {
        final Object tile,bagObject;final Object[] bagArray,furnaceArray,bag,furnace,bagGuards,furnaceGuards;
        final int[] timers;final int bagLimit,furnaceLimit;final Stack[] bagItems=new Stack[36];
        final FurnaceFeedTransaction.Request request;
        Snapshot(Object tile,FurnaceFeedTransaction.Request request)throws ReflectiveOperationException {
            this.tile=tile;this.request=request;bagObject=access.bag();bagArray=access.bagSlots();furnaceArray=access.furnaceSlots(tile);
            if(bagArray==null||(bagArray.length!=36&&bagArray.length!=37)||furnaceArray==null||furnaceArray.length!=3){throw failure("完整主背包或三炉槽布局改变");}
            bag=Arrays.copyOf(bagArray,36);furnace=furnaceArray.clone();bagGuards=new Object[36];furnaceGuards=new Object[3];
            timers=access.timers(tile);if(timers==null||timers.length!=3){throw failure("炉计时字段未适配");}
            // 先收齐所有原栈引用并直接冻结，再允许任何Item/copy/权限回调。
            for(int i=0;i<36;i++){bagGuards[i]=access.freeze(bag[i]);}for(int i=0;i<3;i++){furnaceGuards[i]=access.freeze(furnace[i]);}
            bagLimit=access.bagLimit();furnaceLimit=access.furnaceLimit(tile);budget();
            if(bagLimit<1||bagLimit>64||furnaceLimit<1||furnaceLimit>64){throw failure("实际背包或炉槽容量未适配");}
            for(int i=0;i<36;i++){bagItems[i]=describe(bag[i],bagLimit);}
            for(Object value:furnace){describe(value,furnaceLimit);}
            if(!unchanged(-1,null,null)){throw failure("完整初读期间原栈、上下文或计时变化");}
        }
        boolean unchanged(int changed,Object remaining,Object inserted)throws ReflectiveOperationException {
            if(!access.contextUnchanged(tile,bagObject,bagArray,furnaceArray,request.permit.station,request.transfer.source)
                    ||!Arrays.equals(timers,access.timers(tile))){return false;}
            Object[] nowBag=access.bagSlots(),nowFurnace=access.furnaceSlots(tile);
            if(nowBag!=bagArray||nowFurnace!=furnaceArray){return false;}
            for(int i=0;i<36;i++){
                if(nowBag[i]!=(i==changed?remaining:bag[i])||!access.stable(bagGuards[i])){return false;}
            }
            for(int i=0;i<3;i++){
                if(nowFurnace[i]!=(changed>=0&&i==0?inserted:furnace[i])||!access.stable(furnaceGuards[i])){return false;}
            }
            return Arrays.equals(timers,access.timers(tile));
        }
    }
    interface Access {
        default long nanoTime(){return System.nanoTime();}
        Object validate(Endpoint station,Endpoint source)throws ReflectiveOperationException;
        Object bag()throws ReflectiveOperationException;
        Object[] bagSlots()throws ReflectiveOperationException;
        Object[] furnaceSlots(Object tile)throws ReflectiveOperationException;
        int[] timers(Object tile)throws ReflectiveOperationException;
        int bagLimit()throws ReflectiveOperationException;
        int furnaceLimit(Object tile)throws ReflectiveOperationException;
        Stack describe(Object value,int limit)throws ReflectiveOperationException;
        Object freeze(Object value)throws ReflectiveOperationException;
        boolean stable(Object guard)throws ReflectiveOperationException;
        Object freezeLimit(Object value,int expected)throws ReflectiveOperationException;
        boolean stableLimit(Object guard)throws ReflectiveOperationException;
        Object copy(Object value,int count)throws ReflectiveOperationException;
        Object recipe(Object subject)throws ReflectiveOperationException;
        int[] accessible(Object tile,int side)throws ReflectiveOperationException;
        boolean sideUnchanged(Object tile,int[] captured,int[] expected)throws ReflectiveOperationException;
        boolean valid(Object tile,Object subject)throws ReflectiveOperationException;
        boolean insert(Object tile,Object subject)throws ReflectiveOperationException;
        boolean canTake(int slot,Object subject)throws ReflectiveOperationException;
        boolean contextUnchanged(Object tile,Object bag,Object[] bagSlots,Object[] furnaceSlots,Endpoint station,Endpoint source)throws ReflectiveOperationException;
        void putBag(int slot,Object value)throws ReflectiveOperationException;
        void putInput(Object tile,Object value)throws ReflectiveOperationException;
        void dirty(Object tile)throws ReflectiveOperationException;
    }
    private static final class ReflectiveAccess implements Access {
        private final Object player,world,bag;
        private final Class<?> playerType,stackType,inventoryType;
        private final FurnaceReader.ReflectiveAccess reader;
        private final String worldKey,uuid;
        private final Object nativeUuid,capabilities;
        ReflectiveAccess(Object player,String worldKey)throws ReflectiveOperationException {
            this.player=player;this.worldKey=worldKey;reader=new FurnaceReader.ReflectiveAccess(player);
            if(player==null||player.getClass()!=Class.forName("net.minecraft.entity.player.EntityPlayerMP")){throw failure("仅认证精确原生服务端玩家");}
            world=reader.world();bag=field(player,"inventory","field_71071_by");
            playerType=Class.forName("net.minecraft.entity.player.EntityPlayer");stackType=Class.forName("net.minecraft.item.ItemStack");
            inventoryType=Class.forName("net.minecraft.inventory.IInventory");
            uuid=String.valueOf(call(player,new Class<?>[0],new Object[0],"getUniqueID","func_110124_au"));
            nativeUuid=field(player,"entityUniqueID","field_96093_i");
            if(nativeUuid==null||nativeUuid.getClass()!=java.util.UUID.class||!uuid.equals(nativeUuid.toString())){throw failure("真实玩家UUID字段与接口不符");}
            capabilities=field(player,"capabilities","field_71075_bZ");
            if(capabilities==null||capabilities.getClass()!=Class.forName("net.minecraft.entity.player.PlayerCapabilities")){throw failure("原生玩家能力对象未认证");}
        }
        @Override public Object validate(Endpoint station,Endpoint source)throws ReflectiveOperationException {
            activeStation=station;
            if(!worldKey.equals(station.worldKey)||!worldKey.equals(source.worldKey)||!uuid.equals(source.playerUuid)
                    ||!NearbyInventoryAdapter.BACKPACK.equals(source.adapter)||source.adapterVersion!=1||source.side!=-1
                    ||source.slot<0||source.slot>=36||source.dimension!=station.dimension||reader.world()!=world
                    ||reader.dimension()!=station.dimension||reader.remote(world)||field(player,"inventory","field_71071_by")!=bag
                    ||field(player,"capabilities","field_71075_bZ")!=capabilities||!Boolean.TRUE.equals(field(capabilities,"allowEdit","field_75099_e"))){throw failure("投料玩家、编辑许可或世界上下文不符");}
            if(!reader.loaded(world,station)){throw failure("熔炉未加载，不远读或强加载");}
            Object tile=reader.tile(world,station);
            if(tile==null||!reader.exactFurnace(tile)||reader.size(tile)!=3||!reader.usable(tile)
                    ||!reader.reachable(station)){throw failure("同炉实体、权限或真实距离不符");}
            // 复用精确原版/Backhand 1.8.18的普通主背包布局认证，非泛化额外库存。
            validateBag();
            if(field(bag,"itemStack","field_70457_g")!=null||field(player,"openContainer","field_71070_bA")!=field(player,"inventoryContainer","field_71069_bz")){
                throw failure("光标非空或原生窗口未关闭");}
            if(!reader.loaded(world,station)||reader.tile(world,station)!=tile){throw failure("权限查询之后加载状态或熔炉实体已改变");}
            return tile;
        }
        private void validateBag()throws ReflectiveOperationException {
            if(bag.getClass()!=Class.forName("net.minecraft.entity.player.InventoryPlayer")){throw failure("未知主背包实现");}
            Object[] main=bagSlots();if(main.length==36){return;}
            if(main.length!=37){throw failure("背包扩展布局未适配");}
            Class<?> contract=Class.forName("xonin.backhand.api.core.IOffhandInventory");
            Object loader=Class.forName("cpw.mods.fml.common.Loader").getMethod("instance").invoke(null);
            Object indexed=call(loader,new Class<?>[0],new Object[0],"getIndexedModList");
            Object mod=indexed instanceof Map<?,?>?((Map<?,?>)indexed).get("backhand"):null;
            if(!contract.isInstance(bag)||mod==null||!"1.8.18".equals(call(mod,new Class<?>[0],new Object[0],"getVersion"))
                    ||!Integer.valueOf(36).equals(contract.getMethod("backhand$getOffhandSlot").invoke(bag))){throw failure("副手布局未核实");}
        }
        @Override public Object bag(){return bag;}
        @Override public Object[] bagSlots()throws ReflectiveOperationException {
            Object value=field(bag,"mainInventory","field_70462_a");
            if(value==null||value.getClass()!=java.lang.reflect.Array.newInstance(stackType,0).getClass()){throw failure("普通背包原字段类型不符");}
            return (Object[])value;
        }
        @Override public Object[] furnaceSlots(Object tile)throws ReflectiveOperationException{return FurnaceReader.nativeSlots(tile,stackType);}
        @Override public int[] timers(Object tile)throws ReflectiveOperationException{return reader.timers(tile);}
        @Override public int bagLimit()throws ReflectiveOperationException{return integer(call(bag,new Class<?>[0],new Object[0],"getInventoryStackLimit","func_70297_j_"));}
        @Override public int furnaceLimit(Object tile)throws ReflectiveOperationException{return reader.limit(tile);}
        @Override public Stack describe(Object value,int limit)throws ReflectiveOperationException {
            Map<String,Object> data=reader.item(value);return new Stack((String)data.get("identity"),integer(data.get("count")),integer(data.get("stackLimit")),limit);
        }
        @Override public Object freeze(Object value)throws ReflectiveOperationException{return reader.freeze(value);}
        @Override public boolean stable(Object guard)throws ReflectiveOperationException{return reader.stable(guard);}
        @Override public Object freezeLimit(Object value,int expected)throws ReflectiveOperationException {
            return new StackLimitState(value,stackType,Class.forName("net.minecraft.item.Item"),expected);
        }
        @Override public boolean stableLimit(Object guard)throws ReflectiveOperationException{return ((StackLimitState)guard).unchanged();}
        @Override public Object copy(Object value,int count)throws ReflectiveOperationException {
            if(count==0){return null;}Object result=reader.copy(value);
            Object tag=field(value,"stackTagCompound","field_77990_d");
            if(tag!=null&&field(result,"stackTagCompound","field_77990_d")==tag){throw failure("原生副本与原栈共享可变NBT根，不能交给机器");}
            rawField(result,"stackSize","field_77994_a").setInt(result,count);return result;
        }
        @Override public Object recipe(Object subject)throws ReflectiveOperationException{return reader.recipe(subject);}
        @Override public int[] accessible(Object tile,int side)throws ReflectiveOperationException{return reader.accessible(tile,side);}
        @Override public boolean sideUnchanged(Object tile,int[] captured,int[] expected)throws ReflectiveOperationException {
            // 精确本版k是静态顶面int[]；n才是库存。终检直接核数组归属/引用/值，不再触发侧面接口。
            Field field=rawField(tile,"slots_top","field_145962_k");
            if(field.getDeclaringClass()!=tile.getClass()||field.getType()!=int[].class
                    ||!Modifier.isStatic(field.getModifiers())||!Modifier.isFinal(field.getModifiers())){throw failure("原生顶面侧槽字段未认证");}
            return field.get(null)==captured&&Arrays.equals(captured,expected);
        }
        @Override public boolean valid(Object tile,Object subject)throws ReflectiveOperationException{return reader.valid(tile,0,subject);}
        @Override public boolean insert(Object tile,Object subject)throws ReflectiveOperationException{return reader.insert(tile,0,subject,1);}
        @Override public boolean canTake(int slot,Object subject)throws ReflectiveOperationException {
            Object from=Class.forName("net.minecraft.inventory.Slot").getConstructor(inventoryType,int.class,int.class,int.class).newInstance(bag,slot,0,0);
            if(!Boolean.TRUE.equals(call(from,new Class<?>[]{playerType},new Object[]{player},"canTakeStack","func_82869_a"))){return false;}
            // canPlayerEdit的材料为独立受守卫副本，不把原背包栈交给权限钩子。
            return Boolean.TRUE.equals(call(player,new Class<?>[]{int.class,int.class,int.class,int.class,stackType},
                    new Object[]{activeStation.x,activeStation.y,activeStation.z,1,subject},"canPlayerEdit","func_82247_a"));
        }
        private Endpoint activeStation;
        @Override public boolean contextUnchanged(Object tile,Object capturedBag,Object[] capturedBagSlots,Object[] capturedFurnaceSlots,Endpoint station,Endpoint source)throws ReflectiveOperationException {
            activeStation=station;
            return capturedBag==bag&&field(player,"inventory","field_71071_by")==bag&&reader.world()==world
                    &&field(player,"entityUniqueID","field_96093_i")==nativeUuid&&reader.pose!=null&&reader.pose.unchanged(player)
                    &&field(player,"capabilities","field_71075_bZ")==capabilities&&Boolean.TRUE.equals(field(capabilities,"allowEdit","field_75099_e"))
                    &&reader.dimension()==station.dimension&&!reader.remote(world)&&bagSlots()==capturedBagSlots
                    &&furnaceSlots(tile)==capturedFurnaceSlots&&field(bag,"itemStack","field_70457_g")==null
                    &&field(player,"openContainer","field_71070_bA")==field(player,"inventoryContainer","field_71069_bz")
                    &&field(tile,"worldObj","field_145850_b")==world&&!Boolean.TRUE.equals(field(tile,"tileEntityInvalid","field_145846_f"))
                    &&integer(field(tile,"xCoord","field_145851_c"))==station.x&&integer(field(tile,"yCoord","field_145848_d"))==station.y
                    &&integer(field(tile,"zCoord","field_145849_e"))==station.z;
        }
        @Override public void putBag(int slot,Object value)throws ReflectiveOperationException{put(bag,slot,value);}
        @Override public void putInput(Object tile,Object value)throws ReflectiveOperationException{put(tile,0,value);}
        private void put(Object inventory,int slot,Object value)throws ReflectiveOperationException {
            call(inventory,new Class<?>[]{int.class,stackType},new Object[]{slot,value},"setInventorySlotContents","func_70299_a");
        }
        @Override public void dirty(Object tile)throws ReflectiveOperationException {
            call(bag,new Class<?>[0],new Object[0],"markDirty","func_70296_d");call(tile,new Class<?>[0],new Object[0],"markDirty","func_70296_d");
            call(field(player,"inventoryContainer","field_71069_bz"),new Class<?>[0],new Object[0],"detectAndSendChanges","func_75142_b");
        }
    }
    /** Forge本版带栈上限走虚方法→无参虚方法→Item字段；任何覆写均不属于本片已证子集。 */
    static final class StackLimitState {
        private final Object stack,delegate,item;
        private final Field delegateField,referantField,limitField;
        private final int expected;
        StackLimitState(Object stack,Class<?> stackType,Class<?> itemType,int expected)throws ReflectiveOperationException {
            if(stack==null||stack.getClass()!=stackType){throw failure("缺少精确原生栈的上限证明");}
            this.stack=stack;this.expected=expected;
            delegateField=rawField(stack,"delegate");delegate=delegateField.get(stack);
            if(delegate==null){throw failure("上限证明缺少已认证注册委托");}
            referantField=rawField(delegate,"referant");item=referantField.get(delegate);
            if(item==null||!itemType.isInstance(item)){throw failure("上限证明的Item引用无效");}
            Method withStack=item.getClass().getMethod("getItemStackLimit",stackType);
            Method withoutStack=method(item.getClass(),new Class<?>[0],"getItemStackLimit","func_77639_j");
            if(withStack.getDeclaringClass()!=itemType||withoutStack.getDeclaringClass()!=itemType
                    ||withStack.getReturnType()!=int.class||withoutStack.getReturnType()!=int.class
                    ||Modifier.isStatic(withStack.getModifiers())||Modifier.isStatic(withoutStack.getModifiers())){
                throw failure("动态或自定义物品堆叠上限尚未认证");
            }
            Field found=null;
            for(String name:new String[]{"maxStackSize","field_77777_bU"}){
                try{found=itemType.getDeclaredField(name);break;}catch(NoSuchFieldException absent){/* 精确字段MCP/SRG别名。 */}
            }
            if(found==null||found.getType()!=int.class||Modifier.isStatic(found.getModifiers())){throw failure("原生Item上限字段未认证");}
            found.setAccessible(true);limitField=found;
            if(!unchanged()){throw failure("真实物品上限与已观察metadata不符");}
        }
        boolean unchanged()throws IllegalAccessException {
            return delegateField.get(stack)==delegate&&referantField.get(delegate)==item&&limitField.getInt(item)==expected;
        }
    }
    private static ReflectiveOperationException failure(String text){return new ReflectiveOperationException(text);}
    private static int integer(Object value)throws ReflectiveOperationException{if(!(value instanceof Integer)){throw failure("实际整数接口类型不符");}return (Integer)value;}
    private static Field rawField(Object target,String...names)throws ReflectiveOperationException {
        for(Class<?> type=target.getClass();type!=null;type=type.getSuperclass()){
            for(String name:names){try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field;}catch(NoSuchFieldException absent){/* 本版字段别名。 */}}
        }throw new NoSuchFieldException(names[0]);
    }
    private static Object field(Object target,String...names)throws ReflectiveOperationException{return rawField(target,names).get(target);}
    private static Object call(Object target,Class<?>[] types,Object[] args,String...names)throws ReflectiveOperationException {
        return method(target.getClass(),types,names).invoke(target,args);
    }
    private static Method method(Class<?> type,Class<?>[] types,String...names)throws ReflectiveOperationException {
        for(String name:names){try{return type.getMethod(name,types);}catch(NoSuchMethodException absent){/* 本版方法别名。 */}}
        throw new NoSuchMethodException(names[0]);
    }
}
