package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import static org.betterautosteve.inventory.GenericInventoryPort.call;
import static org.betterautosteve.inventory.GenericInventoryPort.field;

/** 已核发行库存的取出端点。每份实物只在其原生输出槽计一次，扣料比较底层库存总量。 */
final class DeepStorageSlot {
    private static final String DRAWERS = "com.jaquadro.minecraft.storagedrawers.";
    private static final String STANDARD = DRAWERS + "block.tile.TileEntityDrawersStandard";
    private static final String CONTROLLER = DRAWERS + "block.tile.TileEntityController";
    private static final String BARREL = "mcp.mobius.betterbarrels.common.blocks.TileEntityBarrel";
    private static final Class<?>[] NONE = {};
    private static final Object[] EMPTY = {};
    private static final Class<?>[] INT = {int.class};
    private static final Class<?>[] XYZ = {int.class, int.class, int.class};
    final Object owner, storage, prototype;
    final int count;
    final boolean barrel;
    private final ControllerRoute route;

    private DeepStorageSlot(Object owner, Object storage, Object prototype, int count, boolean barrel, ControllerRoute route)
            throws ReflectiveOperationException {
        if (count < 0 || count > 0 && prototype == null) throw new ReflectiveOperationException("深储原型与数量不一致");
        this.owner = owner;
        this.storage = storage;
        this.prototype = prototype;
        this.count = count;
        this.barrel = barrel;
        this.route = route;
    }

    private static final class ControllerRoute {
        final Object world;
        final Object[] xyz;
        final int local;

        ControllerRoute(Object world,Object coord,int local)throws ReflectiveOperationException {
            this.world=world;
            this.xyz=new Object[]{field(coord,"x"),field(coord,"y"),field(coord,"z")};
            this.local=local;
        }
        Object loadedMember()throws ReflectiveOperationException {
            return Boolean.TRUE.equals(call(world,XYZ,xyz,"blockExists","func_72899_e"))?
                    call(world,XYZ,xyz,"getTileEntity","func_147438_o"):null;
        }
        boolean atMember(Object group)throws ReflectiveOperationException {
            return field(group,"worldObj","field_145850_b")==world
                    &&xyz[0].equals(field(group,"xCoord","field_145851_c"))
                    &&xyz[1].equals(field(group,"yCoord","field_145848_d"))
                    &&xyz[2].equals(field(group,"zCoord","field_145849_e"))
                    &&Boolean.FALSE.equals(field(group,"tileEntityInvalid","field_145846_f"));
        }
        boolean stillRoutes(Object controller,int slot,Object group)throws ReflectiveOperationException {
            // 世界查询可能刷新控制器缓存。放在最前面，后面只读原生路由表和物理字段。
            if(loadedMember()!=group||!atMember(group)){return false;}
            List<?> records=(List<?>)field(controller,"invSlotList");
            if(slot<0||slot>=records.size()){return false;}
            Object record=records.get(slot);
            if(record==null||!Integer.valueOf(local).equals(field(record,"slot"))){return false;}
            Object coord=field(record,"coord");
            if(coord==null||!xyz[0].equals(field(coord,"x"))||!xyz[1].equals(field(coord,"y"))
                    ||!xyz[2].equals(field(coord,"z"))){return false;}
            Object entry=((Map<?,?>)field(controller,"storage")).get(coord);
            return entry!=null&&field(entry,"storage")==group;
        }
    }

    static boolean unsupportedDrawer(Object inventory){
        return inventory.getClass().getName().startsWith(DRAWERS)&&!supported(inventory);
    }

    static boolean supported(Object inventory) {
        String name = inventory.getClass().getName();
        return BARREL.equals(name) || STANDARD.equals(name) || CONTROLLER.equals(name);
    }

    // 同一个输出槽可经直连及多个控制器访问。保留原操作地址，只统一数量与预留的键。
    static Endpoint observed(Endpoint endpoint,Object raw){
        ControllerRoute route=raw instanceof DeepStorageSlot?((DeepStorageSlot)raw).route:null;
        return route==null?endpoint:endpoint.observedDrawer((Integer)route.xyz[0],(Integer)route.xyz[1],
                (Integer)route.xyz[2],route.local);
    }

    static boolean matchesSource(Endpoint endpoint,Object raw){
        if(!(raw instanceof DeepStorageSlot)||((DeepStorageSlot)raw).route==null){return !endpoint.hasDrawerSource();}
        return endpoint.hasDrawerSource()&&endpoint.stockSlotId().equals(observed(endpoint,raw).stockSlotId());
    }

    static boolean samePosition(Object first, Object second) {
        if (!(first instanceof DeepStorageSlot)) return !(second instanceof DeepStorageSlot);
        if (!(second instanceof DeepStorageSlot)) return false;
        DeepStorageSlot a = (DeepStorageSlot) first, b = (DeepStorageSlot) second;
        return a.owner == b.owner && a.storage == b.storage;
    }

    static DeepStorageSlot read(Object inventory, int slot, Object player, Object world) throws ReflectiveOperationException {
        return read(inventory,slot,player,world,false);
    }

    static boolean standardDrawer(Object group){return STANDARD.equals(group.getClass().getName());}

    static boolean remoteDrawer(Object group,Object player)throws ReflectiveOperationException {
        return standardDrawer(group)&&Boolean.FALSE.equals(call(group,NONE,EMPTY,"isSealed"))
                &&drawerAccess(group,player);
    }

    static DeepStorageSlot read(Object inventory, int slot, Object player, Object world,boolean remote) throws ReflectiveOperationException {
        String name = inventory.getClass().getName();
        if(remote&&!remoteDrawer(inventory,player)){
            throw new GenericInventoryPort.RemoteUnavailableException("抽屉封装、未授权或无法核实远端实物来源");
        }
        if (BARREL.equals(name)) return barrel(inventory, slot);
        Object group = inventory;
        int local = slot;
        ControllerRoute route = null;
        if (CONTROLLER.equals(name)) {
            // 控制器的库存槽、抽屉编号分别排序。用该库存槽的原生路由表定位，先查已加载区块再读方块。
            List<?> records = (List<?>) field(inventory, "invSlotList");
            if (slot >= records.size() || records.get(slot) == null) return null;
            Object record = records.get(slot), coord = field(record, "coord");
            if (coord == null) return null;
            local = (Integer)field(record, "slot");
            route = new ControllerRoute(world,coord,local);
            group = route.loadedMember();
            Object cached = ((Map<?,?>)field(inventory,"storage")).get(coord);
            if (cached == null || group == null || field(cached,"storage") != group || !route.atMember(group)) return null;
        }
        if (!STANDARD.equals(group.getClass().getName()) || Boolean.TRUE.equals(field(group, "tileEntityInvalid", "field_145846_f"))
                || field(group,"worldObj","field_145850_b") != world) return null;
        if (group != inventory && (!mayEditMember(group, player, null)
                || !NativeBlockAccess.allowed(world,player,Class.forName("net.minecraft.entity.player.EntityPlayer",false,player.getClass().getClassLoader()),
                (Integer)field(group,"xCoord","field_145851_c"),(Integer)field(group,"yCoord","field_145848_d"),
                (Integer)field(group,"zCoord","field_145849_e")))) return null;
        Object inventoryView = call(group, NONE, EMPTY, "getDrawerInventory");
        if (local < 0 || local >= (Integer)call(inventoryView,NONE,EMPTY,"getSizeInventory","func_70302_i_")) return null;
        Object[] slotArg = {local};
        if (!"OUTPUT".equals(((Enum<?>)call(inventoryView, INT, slotArg, "getInventorySlotType")).name())) return null;
        if (Boolean.TRUE.equals(call(group, NONE, EMPTY, "isSealed")) || !drawerAccess(group, player)) return null;
        int drawerSlot = (Integer)call(inventoryView, INT, slotArg, "getDrawerSlot");
        if (!Boolean.TRUE.equals(call(group, INT, new Object[]{drawerSlot}, "isDrawerEnabled"))) return null;
        Object drawer = call(group, INT, new Object[]{drawerSlot}, "getDrawer");
        if (drawer == null || Boolean.TRUE.equals(call(drawer, NONE, EMPTY, "isVendingUnlimited"))) return null;
        // 2.2.31 的 getStackInSlot 会同步投影，只有到站时允许。远读直接看底层原型和总量。
        if(!remote){call(inventoryView, INT, slotArg, "getStackInSlot", "func_70301_a");}
        return new DeepStorageSlot(group, drawer, call(drawer, NONE, EMPTY, "getStoredItemPrototype"),
                (Integer)call(drawer, NONE, EMPTY, "getStoredItemCount"), false,route);
    }

    private static final ClassValue<Method> DRAWER_ACCESS = new ClassValue<Method>() {
        @Override protected Method computeValue(Class<?> group) {
            try {
                ClassLoader loader = group.getClassLoader();
                return Class.forName(DRAWERS + "security.SecurityManager", false, loader)
                        .getMethod("hasAccess", Class.forName("com.mojang.authlib.GameProfile", false, loader),
                                Class.forName(DRAWERS + "api.storage.attribute.IProtectable", false, loader));
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("抽屉缺少原生玩家权限接口", error);
            }
        }
    };

    private static boolean drawerAccess(Object group, Object player) throws ReflectiveOperationException {
        Object profile = call(player, NONE, EMPTY, "getGameProfile", "func_146103_bH");
        return Boolean.TRUE.equals(DRAWER_ACCESS.get(group.getClass()).invoke(null, profile, group));
    }

    boolean allowsMember(Object inventory, Object player, Object subject) throws ReflectiveOperationException {
        return owner == inventory || mayEditMember(owner, player, subject);
    }

    private static boolean mayEditMember(Object group, Object player, Object stack) throws ReflectiveOperationException {
        Class<?> stackType = Class.forName("net.minecraft.item.ItemStack", false, player.getClass().getClassLoader());
        Object[] at = {field(group,"xCoord","field_145851_c"), field(group,"yCoord","field_145848_d"),
                field(group,"zCoord","field_145849_e"), 1, stack};
        return Boolean.TRUE.equals(call(player,new Class<?>[]{int.class,int.class,int.class,int.class,stackType},
                at,"canPlayerEdit","func_82247_a"));
    }

    static DeepStorageSlot barrel(Object inventory, int slot) throws ReflectiveOperationException {
        if (slot != 1 || Boolean.TRUE.equals(call(inventory, NONE, EMPTY, "getLinked"))
                || Boolean.TRUE.equals(field(field(inventory, "coreUpgrades"), "hasEnder"))) return null;
        Object store = call(inventory, NONE, EMPTY, "getStorage");
        if (store == null || Boolean.TRUE.equals(call(store, NONE, EMPTY, "isCreative"))) return null;
        call(store, INT, new Object[]{slot}, "getStackInSlot", "func_70301_a");
        return new DeepStorageSlot(inventory, store, call(store, NONE, EMPTY, "getItem"),
                (Integer)call(store, NONE, EMPTY, "getAmount"), true,null);
    }

    Object take(Object inventory, int slot, int amount) throws ReflectiveOperationException {
        if (amount < 1 || amount > count || amount > 64) throw new ReflectiveOperationException("深储单次取出数量无效");
        // JABBA 的库存投影按漏斗环境分流；玩家取出使用同一桶的 getStack(n)，不以绝对数量 setter 扣料。
        if (barrel) return call(storage, INT, new Object[]{amount}, "getStack");
        if (route!=null&&!route.stillRoutes(inventory,slot,owner)) throw new ReflectiveOperationException("控制器槽位指向的抽屉已改变");
        return call(inventory, new Class<?>[]{int.class, int.class}, new Object[]{slot, amount}, "decrStackSize", "func_70298_a");
    }
}
