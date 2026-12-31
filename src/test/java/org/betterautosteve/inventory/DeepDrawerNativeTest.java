package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;

/** 精确名称的独立发行接口夹具，经生产反射路径核控制器映射、底层玩家权限和已加载检查。 */
public final class DeepDrawerNativeTest {
    private static final String TILE = "com.jaquadro.minecraft.storagedrawers.block.tile.";
    private static final String PROTECT = "com.jaquadro.minecraft.storagedrawers.api.storage.attribute.IProtectable";
    private static int checks;

    private DeepDrawerNativeTest() { }

    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory(Paths.get("build"), "deep-drawer-test-");
        try (URLClassLoader loader = compile(temp)) {
            for(String type:new String[]{"TileEntitySlave","TileEntityDrawersComp"}){
                Object special=loader.loadClass(TILE+type).getDeclaredConstructor().newInstance();
                GenericInventoryPort.Access access=(GenericInventoryPort.Access)java.lang.reflect.Proxy.newProxyInstance(
                        GenericInventoryPort.Access.class.getClassLoader(),new Class<?>[]{GenericInventoryPort.Access.class},
                        (proxy,method,arguments)->{
                            if(method.getName().equals("resolve")){return special;}
                            if(method.getName().equals("nanoTime")){return 0L;}
                            throw new AssertionError(type+" 不得访问代理库存 "+method.getName());
                        });
                GenericInventoryPort port=new GenericInventoryPort(access,"world");
                boolean rejected=false;
                try{port.read(Endpoint.inventory("world",0,5,4,0,3,0,1));}
                catch(InventoryLogisticsAdapter.ProjectedSourceException expected){rejected=true;}
                check(rejected,"在读取远端控制器或压缩映射前拒绝");
            }
            Object player = loader.loadClass("fixture.Player").getDeclaredConstructor().newInstance();
            World world = (World)loader.loadClass("fixture.World").getDeclaredConstructor().newInstance();
            Group first = group(loader, world, 11), second = group(loader, world, 12);
            check(DeepStorageSlot.remoteDrawer(first,player),"标准抽屉通过原生安全权限");
            first.allowed=false;
            check(!DeepStorageSlot.remoteDrawer(first,player),"原生拒绝后不能远读");
            first.allowed=true;first.sealed=true;
            check(!DeepStorageSlot.remoteDrawer(first,player),"封装抽屉不能远读");
            first.sealed=false;
            check(DeepStorageSlot.read(first,1,player,world,true).count==130&&first.view.syncs==0,
                    "远读只读底层总量，不调用可能回写的投影同步");
            Controller controller = (Controller)loader.loadClass(TILE+"TileEntityController").getDeclaredConstructor().newInstance();
            controller.link(first, 1);
            controller.link(second, 1);
            controller.link(first, 0);
            check(DeepStorageSlot.read(first, 0, player, world) == null, "输入投影不重复计数");
            DeepStorageSlot direct = DeepStorageSlot.read(first, 1, player, world);
            check(direct.owner == first && direct.count == 130, "点击单抽屉只定位本地槽");
            DeepStorageSlot routed = DeepStorageSlot.read(controller, 1, player, world);
            check(routed.owner == second && routed.storage == second.drawer && routed.count == 130, "控制器全局槽映射到第二个成员");
            check(DeepStorageSlot.read(controller, 2, player, world) == null, "控制器不拿成员输入投影");
            Endpoint local=Endpoint.inventory("world",0,11,0,0,2,1,1);
            Endpoint remote=Endpoint.inventory("world",0,41,0,0,3,0,3);
            DeepStorageSlot alias=DeepStorageSlot.read(controller,0,player,world);
            Endpoint observed=DeepStorageSlot.observed(remote,alias);
            serverRead(local,direct,true);
            serverRead(remote,alias,false);
            check(observed.stockSlotId().equals(DeepStorageSlot.observed(local,direct).stockSlotId())
                    &&observed.sameInventorySlot(remote)&&!observed.sameInventorySlot(local)
                    &&observed.toData().equals(remote.toData()),"实物键统一，权限和序列化仍指向控制器");
            check(DeepStorageSlot.matchesSource(observed,alias)&&!DeepStorageSlot.matchesSource(observed,routed)
                    &&!DeepStorageSlot.matchesSource(observed,null),"同物同量更换抽屉后原路径不能继续取料");
            check(!DeepStorageSlot.observed(remote,routed).stockSlotId().equals(observed.stockSlotId()),
                    "不同成员的同种实物必须分开统计");
            check(routed.take(controller, 1, 3).equals(3) && second.drawer.count == 127
                    && first.drawer.count == 130 && controller.takes == 1, "通过控制器扣料，另一抽屉保持原数");
            DeepStorageSlot after = DeepStorageSlot.read(controller, 1, player, world);
            check(DeepStorageSlot.samePosition(routed, after) && after.count == 127, "控制器回执仍为原成员");
            Record original = controller.invSlotList.get(1);
            second.drawer.onRead = () -> controller.invSlotList.set(1,controller.invSlotList.get(0));
            DeepStorageSlot obsolete = DeepStorageSlot.read(controller, 1, player, world);
            boolean refused = obsolete == null;
            if(!refused){
                try{obsolete.take(controller,1,1);}catch(ReflectiveOperationException changed){refused=true;}
            }
            check(refused && controller.takes==1 && first.drawer.count==130 && second.drawer.count==127,
                    "读原型回调改写全局路由时不能调用原生扣料");
            controller.invSlotList.set(1,original);
            original.slot=0;
            try{after.take(controller,1,1);throw new AssertionError("成员内槽位已替换");}
            catch(ReflectiveOperationException expected){check(controller.takes==1,"末端同时核对成员内槽位");}
            original.slot=1;
            second.xCoord=99;
            check(DeepStorageSlot.read(controller,1,player,world)==null,"成员物理坐标必须与控制器路由相同");
            second.xCoord=12;
            controller.invSlotList.set(1, controller.invSlotList.get(0));
            check(!DeepStorageSlot.samePosition(routed, DeepStorageSlot.read(controller, 1, player, world)), "缓存重排后识别成员替换");
            first.allowed = false;
            check(DeepStorageSlot.read(controller, 0, player, world) == null, "经控制器不能绕过成员安全提供方");
            first.allowed = true;
            loader.loadClass("fixture.Player").getField("editable").setBoolean(player, false);
            check(DeepStorageSlot.read(controller, 0, player, world) == null, "成员区域不可编辑时不读内容");
            loader.loadClass("fixture.Player").getField("editable").setBoolean(player, true);
            world.claim=false;
            check(DeepStorageSlot.read(controller, 0, player, world)==null, "成员领地拒绝交互时停止");
            world.claim=true;
            first.sealed = true;
            check(DeepStorageSlot.read(first, 1, player, world) == null, "包装抽屉不抽取");
            first.sealed = false;
            first.drawer.vending = true;
            check(DeepStorageSlot.read(first, 1, player, world) == null, "无限售货抽屉不按真实总量计数");
            first.drawer.vending = false;
            world.members.remove(11);
            check(DeepStorageSlot.read(controller, 0, player, world) == null, "未加载成员绝不查询 tile");
            group(loader, world, 11);
            check(DeepStorageSlot.read(controller, 0, player, world) == null, "同坐标更换抽屉后不能沿用控制器旧缓存");
        }
        System.out.println("DeepDrawerNativeTest: "+checks+" checks passed");
    }

    private static void check(boolean value, String why) { checks++; if(!value) throw new AssertionError(why); }

    private static void serverRead(Endpoint at,DeepStorageSlot source,boolean direct)throws Exception {
        GenericInventoryPort.Access access=(GenericInventoryPort.Access)java.lang.reflect.Proxy.newProxyInstance(
                GenericInventoryPort.Access.class.getClassLoader(),new Class<?>[]{GenericInventoryPort.Access.class},
                (proxy,method,args)->{
                    switch(method.getName()){
                        case "resolve":return source.owner;
                        case "nanoTime":return 0L;
                        case "projectedInventory":case "moved":return false;
                        case "size":return at.inventorySlots;
                        case "limit":return Integer.MAX_VALUE;
                        case "virtualSlot":return -1;
                        case "accessible":return new int[]{at.slot};
                        case "stack":return source;
                        case "freeze":return args[0];
                        case "describe":return new GenericInventoryPort.Value("ore",
                                args[0]==source?source.count:1,64,Integer.MAX_VALUE);
                        case "copy":return source.prototype;
                        case "stable":case "sameFrozenContents":case "passiveScope":case "extractAllowed":return true;
                        default:throw new AssertionError(method.getName());
                    }
                });
        try{
            int total=ServerStockReader.items(new GenericInventoryPort(access,"world"),at,Arrays.asList(at.slot),
                    new HashMap<>(),item->null).get(at.slot).count;
            check(direct&&total==130,"不能把未去重的控制器投影当作另一份实物");
        }catch(ServerItemTransfer.Blocked denied){check(!direct,"直连标准抽屉可按底层实数核验");}
    }
    private static Group group(ClassLoader loader, World world, int x) throws Exception {
        Group group = (Group)loader.loadClass(TILE+"TileEntityDrawersStandard").getDeclaredConstructor().newInstance();
        group.worldObj = world; group.xCoord = x;
        world.members.put(x, group);
        return group;
    }

    public static class World {
        public boolean claim=true;
        final Map<Integer,Group> members = new HashMap<Integer,Group>();
        public boolean blockExists(int x, int y, int z) { return members.containsKey(x); }
        public Object getTileEntity(int x, int y, int z) {
            if(!blockExists(x,y,z)) throw new AssertionError("未加载区块");
            return members.get(x);
        }
    }
    public static class Group {
        public World worldObj;
        public boolean tileEntityInvalid, sealed;
        public boolean allowed = true;
        public int xCoord, yCoord, zCoord;
        public final Drawer drawer = new Drawer();
        public boolean isSealed() { return sealed; }
        final View view=new View();
        public View getDrawerInventory() { return view; }
        public boolean isDrawerEnabled(int slot) { return slot == 0; }
        public Drawer getDrawer(int slot) { return slot == 0 ? drawer : null; }
    }
    public enum Type { INPUT, OUTPUT }
    public static final class View {
        int syncs;
        public int getSizeInventory() { return 2; }
        public int getDrawerSlot(int slot) { return 0; }
        public Type getInventorySlotType(int slot) { return slot == 1 ? Type.OUTPUT : Type.INPUT; }
        public Object getStackInSlot(int slot) { syncs++;return null; }
    }
    public static final class Drawer {
        public int count = 130;
        public boolean vending;
        Runnable onRead;
        public boolean isVendingUnlimited() { return vending; }
        public Object getStoredItemPrototype() { if(onRead!=null){onRead.run();onRead=null;}return "ore"; }
        public int getStoredItemCount() { return count; }
    }
    public static class Controller {
        public final List<Record> invSlotList = new ArrayList<Record>();
        public final Map<Coord,Entry> storage = new HashMap<Coord,Entry>();
        int takes;
        void link(Group group, int slot) {
            Record record = new Record(); record.coord = new Coord(); record.coord.x = group.xCoord; record.slot = slot;
            invSlotList.add(record);
            Entry entry = new Entry(); entry.storage = group; storage.put(record.coord, entry);
        }
        public Object decrStackSize(int slot, int n) {
            takes++;storage.get(invSlotList.get(slot).coord).storage.drawer.count -= n;return n;
        }
    }
    public static final class Record { public Coord coord; public int slot; }
    public static final class Coord { private int x,y,z; }
    public static final class Entry { public Group storage; }

    private static URLClassLoader compile(Path temp) throws Exception {
        String here = DeepDrawerNativeTest.class.getName();
        List<String> args = new ArrayList<String>(Arrays.asList("--release","8","-proc:none","-classpath",
                System.getProperty("java.class.path"),"-d",temp.toString()));
        source(temp,args,"com.mojang.authlib.GameProfile","public class GameProfile {}");
        source(temp,args,"net.minecraft.item.ItemStack","public class ItemStack {}");
        source(temp,args,PROTECT,"public interface IProtectable {}");
        String group="com.jaquadro.minecraft.storagedrawers.api.storage.IDrawerGroup";
        source(temp,args,group,"public interface IDrawerGroup {}");
        for(String type:new String[]{"TileEntitySlave","TileEntityDrawersComp"}){
            source(temp,args,TILE+type,"public class "+type+" implements "+group+" {}");
        }
        source(temp,args,TILE+"TileEntityDrawersStandard","public class TileEntityDrawersStandard extends "+here+".Group implements "+PROTECT+" {}");
        source(temp,args,TILE+"TileEntityController","public class TileEntityController extends "+here+".Controller {}");
        source(temp,args,"com.jaquadro.minecraft.storagedrawers.security.SecurityManager",
                "public class SecurityManager { public static boolean hasAccess(com.mojang.authlib.GameProfile p, "+PROTECT+
                " d) { return p!=null && (("+here+".Group)d).allowed; } }");
        source(temp,args,"net.minecraft.entity.player.EntityPlayer","public class EntityPlayer {}");
        source(temp,args,"fixture.World","public class World extends "+here+".World { public boolean canMineBlock(net.minecraft.entity.player.EntityPlayer p,int x,int y,int z){return claim;} }");
        source(temp,args,"fixture.Player","public class Player extends net.minecraft.entity.player.EntityPlayer { public boolean editable=true; "+
                "public boolean canPlayerEdit(int x,int y,int z,int s,net.minecraft.item.ItemStack i){return editable;} "+
                "public com.mojang.authlib.GameProfile getGameProfile(){return new com.mojang.authlib.GameProfile();} }");
        if(ToolProvider.getSystemJavaCompiler().run(null,null,null,args.toArray(new String[0]))!=0) throw new AssertionError("夹具编译失败");
        return new URLClassLoader(new URL[]{temp.toUri().toURL()},DeepDrawerNativeTest.class.getClassLoader());
    }

    private static void source(Path temp,List<String> args,String name,String body)throws Exception {
        Path file=temp.resolve(name.replace('.','/')+".java");Files.createDirectories(file.getParent());
        Files.write(file,("package "+name.substring(0,name.lastIndexOf('.'))+"; "+body).getBytes(StandardCharsets.UTF_8));
        args.add(file.toString());
    }
}
