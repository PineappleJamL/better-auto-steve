package org.betterautosteve.inventory;

import org.betterautosteve.client.PlayerInventoryReader;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 服务端单线程原版单箱/主背包适配；不打开窗口，不持有跨线程世界对象。 */
public final class NearbyInventoryAdapter {
    public static final String CHEST = "minecraft-chest";
    public static final String BACKPACK = "player-main";
    private final Access access;
    private final String worldKey;
    private final Thread owner = Thread.currentThread();
    private boolean uncertain;
    private Object held;

    public static class Item {
        public final String item;
        public final long count;
        public final int stackLimit;
        Item(String item, long count, int stackLimit) {
            this(item,count,stackLimit,false);
        }
        private Item(String item,long count,int stackLimit,boolean storage){
            if (count < 0 || stackLimit < 1 || stackLimit > 64 || !storage&&count > stackLimit ||count>Integer.MAX_VALUE|| (count == 0) != (item == null)) {
                throw new IllegalArgumentException("槽物品数据无效");
            }
            this.item = item; this.count = count; this.stackLimit = stackLimit;
        }
    }
    public static final class Observation extends Item {
        public final Endpoint endpoint;
        public final int slotLimit;
        Observation(Endpoint endpoint, Item item, int limit) {
            super(item.item, item.count, item.stackLimit);
            if (limit < 1 || limit > 64 || count > limit) { throw new IllegalArgumentException("槽上限无效"); }
            this.endpoint = endpoint; this.slotLimit = limit;
        }
        private Observation(Endpoint endpoint,String identity,long count,int stackLimit,int limit){
            super(identity,count,stackLimit,true);
            if(endpoint==null||endpoint.playerUuid!=null||!"inventory-api".equals(endpoint.adapter)||endpoint.adapterVersion!=1
                    ||endpoint.inventorySlots<1||limit<0||count>limit){throw new IllegalArgumentException("通用配置库存观察无效");}
            this.endpoint=endpoint;slotLimit=limit;
        }
        public static Observation configuration(org.betterautosteve.task.TaskRuntime.Slot slot){
            if(slot==null){throw new IllegalArgumentException("缺少通用槽观察");}
            return new Observation(slot.endpoint,slot.item,slot.count,slot.stackLimit,slot.slotLimit);
        }
    }
    public static final class TransferFailure extends ReflectiveOperationException {
        private static final long serialVersionUID = 1L;
        public final boolean mutationAttempted;
        public final boolean heldPresent;
        TransferFailure(String reason, Throwable cause, boolean attempted, boolean heldPresent) {
            super(reason, cause); this.mutationAttempted = attempted; this.heldPresent = heldPresent;
        }
    }
    public NearbyInventoryAdapter(Object serverPlayer, String worldKey) throws ReflectiveOperationException {
        this(new ReflectiveAccess(serverPlayer), worldKey);
    }
    NearbyInventoryAdapter(Access access, String worldKey) {
        if (access == null || worldKey == null || worldKey.isEmpty()) { throw new IllegalArgumentException("适配上下文缺失"); }
        this.access = access; this.worldKey = worldKey;
    }
    public boolean needsRescan() { return uncertain; }
    public boolean hasHeld() { return held != null; }
    private void context(Endpoint endpoint) throws ReflectiveOperationException {
        if (Thread.currentThread() != owner || endpoint == null || !worldKey.equals(endpoint.worldKey)) {
            throw failure("世界或服务端线程不匹配");
        }
    }
    public Observation read(Endpoint endpoint) throws ReflectiveOperationException {
        context(endpoint);
        Object inventory = access.inventory(endpoint);
        try { return new Observation(endpoint, access.item(access.stack(inventory, endpoint.slot)), access.limit(inventory, endpoint.slot)); }
        catch (IllegalArgumentException invalid) { throw new ReflectiveOperationException("真实槽物品或上限未适配", invalid); }
    }
    /** 配置只读单箱完整布局；首尾认证同一对象，任何失败都不发布部分结果。 */
    public List<Observation> readChest(Endpoint endpoint)throws ReflectiveOperationException {
        context(endpoint);
        if(!CHEST.equals(endpoint.adapter)||endpoint.adapterVersion!=1||endpoint.playerUuid!=null||endpoint.slot!=0||endpoint.side!=-1){
            throw failure("配置布局仅认证原版单箱及无侧面适配");
        }
        Object inventory=access.inventory(endpoint);
        List<Observation> result=new ArrayList<Observation>();
        try {
            for(int slot=0;slot<27;slot++){
                Endpoint selected=Endpoint.block(worldKey,endpoint.dimension,endpoint.x,endpoint.y,endpoint.z,CHEST,1,slot,-1);
                result.add(new Observation(selected,access.item(access.stack(inventory,slot)),access.limit(inventory,slot)));
            }
        }catch(IllegalArgumentException invalid){throw new ReflectiveOperationException("配置单箱槽位布局未适配",invalid);}
        // 读取可能经过第三方物品钩子；权限、距离、邻接和实体均重新核实。
        if(access.inventory(endpoint)!=inventory){throw failure("配置读取期间单箱实体已替换");}
        return Collections.unmodifiableList(result);
    }
    public TransferReceipt transfer(TransferIntent intent, String episode, long sequence) throws ReflectiveOperationException {
        if (intent == null || !intent.episode.equals(episode) || sequence <= intent.serverSequence || uncertain) {
            throw failure("转移已过期或存在未核对结果");
        }
        context(intent.source); context(intent.target);
        Object source = access.inventory(intent.source), target = access.inventory(intent.target);
        if (source == target && intent.source.slot == intent.target.slot) { throw failure("源目标为同一物理槽"); }
        Object originalSource = access.stack(source, intent.source.slot), originalTarget = access.stack(target, intent.target.slot);
        Observation beforeSource = read(intent.source), beforeTarget = read(intent.target);
        if (!intent.item.equals(beforeSource.item) || beforeSource.count != intent.sourceBefore
                || beforeTarget.count != intent.targetBefore || (beforeTarget.item != null && !intent.item.equals(beforeTarget.item))
                || beforeSource.slotLimit != intent.sourceLimit || beforeTarget.slotLimit != intent.targetLimit
                || intent.count > beforeSource.count || beforeSource.count - intent.count < intent.sourceReserved
                || beforeTarget.count + intent.count > Math.min(beforeTarget.slotLimit, Math.min(beforeSource.stackLimit, beforeTarget.stackLimit))
                || !access.permitted(source, intent.source.slot, target, intent.target.slot, originalSource)) {
            throw failure("真实双端观察、容量或槽权限改变");
        }
        // 临界段前完成原生copy与全部身份读取；副本保留完整NBT，绝不由身份字符串重建物品。
        Object sourceAfter = access.copy(originalSource, (int)(beforeSource.count - intent.count));
        Object targetAfter = access.copy(originalSource, (int)(beforeTarget.count + intent.count));
        Object sourceRestore = access.copy(originalSource, (int)beforeSource.count);
        Object candidateHeld = access.copy(originalSource, (int)intent.count);
        // copy/NBT/权限钩子可能执行第三方代码；最后核对仍是相同物理对象和数量后才首次写入。
        if (access.inventory(intent.source) != source || access.inventory(intent.target) != target
                || access.stack(source,intent.source.slot) != originalSource || access.stack(target,intent.target.slot) != originalTarget
                || !matches(access.item(originalSource),intent.item,beforeSource.count)
                || !matches(access.item(originalTarget),beforeTarget.item,beforeTarget.count)) { throw failure("临界段前双端已改变"); }
        held = candidateHeld;
        try {
            access.put(source, intent.source.slot, sourceAfter);
            access.put(target, intent.target.slot, targetAfter);
            Observation afterSource = read(intent.source), afterTarget = read(intent.target);
            if ((afterSource.item != null && !intent.item.equals(afterSource.item)) || !intent.item.equals(afterTarget.item)) {
                throw failure("转移后身份变化");
            }
            TransferReceipt result = new TransferReceipt(intent, episode, sequence, afterSource.item, afterSource.count, afterTarget.item, afterTarget.count);
            held = null;
            access.dirty(source, target);
            return result;
        } catch (ReflectiveOperationException | RuntimeException error) {
            uncertain = true;
            // 仅确知源已扣且目标完全未变的中间态才归还；目标已写或读失败绝不盲回滚。
            try {
                Item s = access.item(access.stack(source, intent.source.slot)), t = access.item(access.stack(target, intent.target.slot));
                if (matches(s, intent.item, beforeSource.count - intent.count) && matches(t, beforeTarget.item, beforeTarget.count)) {
                    try { access.put(source, intent.source.slot, sourceRestore); }
                    catch (ReflectiveOperationException | RuntimeException restoreError) { error.addSuppressed(restoreError); }
                    if (matches(access.item(access.stack(source,intent.source.slot)), intent.item, beforeSource.count)) { held = null; }
                } else if (matches(s, intent.item, beforeSource.count) && matches(t, beforeTarget.item, beforeTarget.count)
                        || matches(s, intent.item, beforeSource.count - intent.count) && matches(t, intent.item, beforeTarget.count + intent.count)) {
                    held = null;
                }
            } catch (ReflectiveOperationException | RuntimeException observationError) { error.addSuppressed(observationError); }
            throw new TransferFailure("真实转移结果待核对；不得重发", error, true, held != null);
        }
    }
    private static boolean matches(Item observed, String item, long count) {
        return observed.count == count && (count == 0 ? observed.item == null : item != null && item.equals(observed.item));
    }
    interface Access {
        Object inventory(Endpoint endpoint) throws ReflectiveOperationException;
        Object stack(Object inventory, int slot) throws ReflectiveOperationException;
        Item item(Object stack) throws ReflectiveOperationException;
        int limit(Object inventory, int slot) throws ReflectiveOperationException;
        boolean permitted(Object source, int sourceSlot, Object target, int targetSlot, Object stack) throws ReflectiveOperationException;
        Object copy(Object stack, int count) throws ReflectiveOperationException;
        void put(Object inventory, int slot, Object stack) throws ReflectiveOperationException;
        void dirty(Object source, Object target) throws ReflectiveOperationException;
    }
    static final class ReflectiveAccess implements Access {
        private final Object player, world, bag;
        private final Class<?> playerClass, stackClass, inventoryClass;
        ReflectiveAccess(Object player) throws ReflectiveOperationException {
            playerClass = Class.forName("net.minecraft.entity.player.EntityPlayer");
            if (!Class.forName("net.minecraft.entity.player.EntityPlayerMP").isInstance(player)) { throw failure("必须服务端真实玩家"); }
            this.player = player; world = field(player,"worldObj","field_70170_p"); bag = field(player,"inventory","field_71071_by");
            if (Boolean.TRUE.equals(field(world,"isRemote","field_72995_K")) || !"net.minecraft.entity.player.InventoryPlayer".equals(bag.getClass().getName())) { throw failure("库存布局未适配"); }
            stackClass = Class.forName("net.minecraft.item.ItemStack"); inventoryClass = Class.forName("net.minecraft.inventory.IInventory");
        }
        @Override public Object inventory(Endpoint e) throws ReflectiveOperationException {
            if (field(player,"worldObj","field_70170_p") != world || field(player,"inventory","field_71071_by") != bag
                    || number(field(player,"dimension","field_71093_bK")) != e.dimension || e.adapterVersion != 1 || e.side != -1) { throw failure("物理上下文或适配版本改变"); }
            Object inventory;
            if (e.playerUuid != null) {
                if (!BACKPACK.equals(e.adapter) || e.slot < 0 || e.slot >= 36
                        || !e.playerUuid.equals(String.valueOf(call(player,new Class<?>[0],new Object[0],"getUniqueID","func_110124_au")))) { throw failure("玩家背包绑定不符"); }
                // 复用精确Backhand布局校验；不读取盔甲或副手。
                validateBag(); inventory = bag;
            } else {
                if (!CHEST.equals(e.adapter) || e.slot < 0 || e.slot >= 27) { throw failure("仅支持原版单箱槽"); }
                for (int[] offset : new int[][] {{0,0},{1,0},{-1,0},{0,1},{0,-1}}) {
                    if (!Boolean.TRUE.equals(call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{e.x+offset[0],e.y,e.z+offset[1]},"blockExists","func_72899_e"))) { throw failure("箱或邻域未加载"); }
                }
                inventory = call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{e.x,e.y,e.z},"getTileEntity","func_147438_o");
                if (inventory == null || !"net.minecraft.tileentity.TileEntityChest".equals(inventory.getClass().getName())
                        || number(call(inventory,new Class<?>[0],new Object[0],"getSizeInventory","func_70302_i_")) != 27) { throw failure("箱类型或形状未适配"); }
                for (int[] offset : new int[][] {{1,0},{-1,0},{0,1},{0,-1}}) {
                    Object neighbor = call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{e.x+offset[0],e.y,e.z+offset[1]},"getTileEntity","func_147438_o");
                    if (neighbor != null && "net.minecraft.tileentity.TileEntityChest".equals(neighbor.getClass().getName())) { throw failure("双箱尚未适配"); }
                }
                if (!InteractionReach.canReach(player,e.x,e.y,e.z)) { throw failure("箱被遮挡或超出实际触及范围"); }
                if (!NativeBlockAccess.allowed(world,player,playerClass,e.x,e.y,e.z)) { throw failure("领地或世界规则拒绝使用该箱子"); }
            }
            if (Class.forName("net.minecraft.inventory.ISidedInventory").isInstance(inventory)
                    || !Boolean.TRUE.equals(call(inventory,new Class<?>[]{playerClass},new Object[]{player},"isUseableByPlayer","func_70300_a"))) { throw failure("库存权限或侧面规则未适配"); }
            return inventory;
        }
        private void validateBag() throws ReflectiveOperationException {
            Object[] main = (Object[])field(bag,"mainInventory","field_70462_a");
            if (main.length == 36) { return; }
            if (main.length != 37) { throw failure("背包扩展布局未适配"); }
            Class<?> contract = Class.forName("xonin.backhand.api.core.IOffhandInventory");
            Object loader = Class.forName("cpw.mods.fml.common.Loader").getMethod("instance").invoke(null);
            Object indexed = call(loader,new Class<?>[0],new Object[0],"getIndexedModList");
            Object mod = indexed instanceof Map<?,?> ? ((Map<?,?>)indexed).get("backhand") : null;
            if (!contract.isInstance(bag) || mod == null || !"1.8.18".equals(call(mod,new Class<?>[0],new Object[0],"getVersion"))
                    || number(contract.getMethod("backhand$getOffhandSlot").invoke(bag)) != 36) { throw failure("副手布局未核实"); }
        }
        @Override public Object stack(Object inventory,int slot) throws ReflectiveOperationException {
            return call(inventory,new Class<?>[]{int.class},new Object[]{slot},"getStackInSlot","func_70301_a");
        }
        @Override public Item item(Object stack) throws ReflectiveOperationException {
            Map<String,Object> data = new PlayerInventoryReader().captureStack(stack);
            return new Item((String)data.get("identity"),number(data.get("count")),number(data.get("stackLimit")));
        }
        @Override public int limit(Object inventory,int slot) throws ReflectiveOperationException {
            return number(call(inventory,new Class<?>[0],new Object[0],"getInventoryStackLimit","func_70297_j_"));
        }
        @Override public boolean permitted(Object source,int sourceSlot,Object target,int targetSlot,Object stack) throws ReflectiveOperationException {
            Class<?> slotClass = Class.forName("net.minecraft.inventory.Slot");
            Object from = slotClass.getConstructor(inventoryClass,int.class,int.class,int.class).newInstance(source,sourceSlot,0,0);
            Object to = slotClass.getConstructor(inventoryClass,int.class,int.class,int.class).newInstance(target,targetSlot,0,0);
            return Boolean.TRUE.equals(call(from,new Class<?>[]{playerClass},new Object[]{player},"canTakeStack","func_82869_a"))
                    && Boolean.TRUE.equals(call(to,new Class<?>[]{stackClass},new Object[]{stack},"isItemValid","func_75214_a"))
                    && Boolean.TRUE.equals(call(target,new Class<?>[]{int.class,stackClass},new Object[]{targetSlot,stack},"isItemValidForSlot","func_94041_b"));
        }
        @Override public Object copy(Object stack,int count) throws ReflectiveOperationException {
            if (count == 0) { return null; }
            Object result = call(stack,new Class<?>[0],new Object[0],"copy","func_77946_l");
            setField(result,count,"stackSize","field_77994_a"); return result;
        }
        @Override public void put(Object inventory,int slot,Object stack) throws ReflectiveOperationException {
            call(inventory,new Class<?>[]{int.class,stackClass},new Object[]{slot,stack},"setInventorySlotContents","func_70299_a");
        }
        @Override public void dirty(Object source,Object target) throws ReflectiveOperationException {
            call(source,new Class<?>[0],new Object[0],"markDirty","func_70296_d"); call(target,new Class<?>[0],new Object[0],"markDirty","func_70296_d");
            call(field(player,"inventoryContainer","field_71069_bz"),new Class<?>[0],new Object[0],"detectAndSendChanges","func_75142_b");
        }
    }
    private static int number(Object value) throws ReflectiveOperationException {
        if (!(value instanceof Number)) { throw failure("整数接口异常"); } return ((Number)value).intValue();
    }
    private static ReflectiveOperationException failure(String message) { return new ReflectiveOperationException(message); }
    private static Object field(Object object,String... names) throws ReflectiveOperationException {
        return findField(object,names).get(object);
    }
    private static void setField(Object object,Object value,String... names) throws ReflectiveOperationException {
        findField(object,names).set(object,value);
    }
    private static Field findField(Object object,String... names) throws ReflectiveOperationException {
        for (Class<?> type = object.getClass(); type != null; type = type.getSuperclass()) {
            for (String name : names) { try { Field f = type.getDeclaredField(name); f.setAccessible(true); return f; } catch (NoSuchFieldException absent) { /* 当前版本别名。 */ } }
        }
        throw new NoSuchFieldException(names[0]);
    }
    private static Object call(Object object,Class<?>[] types,Object[] args,String... names) throws ReflectiveOperationException {
        for (String name : names) { try { Method m = object.getClass().getMethod(name,types); return m.invoke(object,args); } catch (NoSuchMethodException absent) { /* 当前版本别名。 */ } }
        throw new NoSuchMethodException(names[0]);
    }
}
