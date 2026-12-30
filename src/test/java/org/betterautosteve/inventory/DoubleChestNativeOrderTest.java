package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import javax.tools.ToolProvider;

/** 两个方向都从原生组合库存取实际顺序，并模拟卸载、连接被替换与箱盖受阻。 */
public final class DoubleChestNativeOrderTest {
    private DoubleChestNativeOrderTest() { }
    public static class Chest {
        public int xCoord,yCoord=64,zCoord;
        public Scene worldObj;
        public boolean tileEntityInvalid, sealed, allowed=true;
        public int getSizeInventory(){return 27;}
        public int getInventoryStackLimit(){return 64;}
        public boolean isSealed(){return sealed;}
        public boolean isUseableByPlayer(Player player){return true;}
    }
    public static final class Player {
        public final Scene worldObj;
        public final Object inventoryContainer=new Object(),openContainer=inventoryContainer;
        public final Object inventory=this,capabilities=this,itemStack=null;
        public final java.util.UUID entityUniqueID=new java.util.UUID(0,1);
        public final InteractionReachTest.Manager theItemInWorldManager=new InteractionReachTest.Manager();
        public boolean allowEdit=true, editable=true;
        public Object profile;
        public Object getGameProfile(){return profile;}
        public int dimension;
        public double posX=.5,posY=64,posZ=.5;
        Player(Scene world){worldObj=world;}
        public float getEyeHeight(){return 1.62F;}
        public boolean canPlayerEdit(int x,int y,int z,int side,Object item){return editable;}
    }
    public static class View { public Object upperChest,lowerChest; }
    public static class Scene {
        public Object first,second,block; public int endX,endZ;
        public boolean loaded=true,blocked,swapped,isRemote; public int lookups;
        int denied=-1;
        public boolean canMineBlock(Player player,int x,int y,int z){return x+z!=denied;}
        public InteractionReachTest.Hit rayTraceBlocks(InteractionReachTest.Vec eye,InteractionReachTest.Vec end){
            // 只能看到第二半，第一半的射线均未命中。
            if(end.xCoord<1&&end.zCoord<1){return null;}
            return new InteractionReachTest.Hit(endX,64,endZ,new InteractionReachTest.Vec(endX+.5,65,endZ+.5));
        }
        public boolean blockExists(int x,int y,int z){return loaded;}
        public Object getBlock(int x,int y,int z){lookups++;return block;}
        public Object getTileEntity(int x,int y,int z){lookups++;return x==0&&z==0?first:x==endX&&z==endZ?second:null;}
    }
    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory(Paths.get("build"),"double-chest-native-");
        String test=DoubleChestNativeOrderTest.class.getName();
        List<String> compiler=new ArrayList<>();compiler.add("-d");compiler.add(dir.toString());
        String distance="extends "+test+".Chest { public boolean isUseableByPlayer("+test+".Player p){return p.posX<8;} }";
        source(dir,compiler,"net.minecraft.tileentity.TileEntityChest",distance);
        source(dir,compiler,"cpw.mods.ironchest.TileEntityIronChest",distance);
        source(dir,compiler,"cpw.mods.ironchest.TileEntityDiamondChest","extends TileEntityIronChest {}");
        source(dir,compiler,"fixture.OtherChest","extends cpw.mods.ironchest.TileEntityIronChest {}");
        source(dir,compiler,"wanion.avaritiaddons.block.chest.TileEntityAvaritiaddonsChest",distance);
        source(dir,compiler,"wanion.avaritiaddons.block.chest.compressed.TileEntityCompressedChest",
                "extends wanion.avaritiaddons.block.chest.TileEntityAvaritiaddonsChest {}");
        String drawer="com.jaquadro.minecraft.storagedrawers.";
        String protect=drawer+"api.storage.attribute.IProtectable";
        source(dir,compiler,"com.mojang.authlib.GameProfile","{}");
        source(dir,compiler,protect,"{}");
        source(dir,compiler,drawer+"block.tile.TileEntityDrawers","extends "+test+".Chest implements "+protect+
                " { public boolean isUseableByPlayer("+test+".Player p){return p.posX<8;} }");
        source(dir,compiler,drawer+"block.tile.TileEntityDrawersStandard","extends TileEntityDrawers {}");
        source(dir,compiler,drawer+"security.SecurityManager","{ public static boolean hasAccess(com.mojang.authlib.GameProfile p,"
                +protect+" tile){return p!=null&&(("+test+".Chest)tile).allowed;} }");
        source(dir,compiler,"net.minecraft.inventory.InventoryLargeChest","extends "+test+".View {}");
        source(dir,compiler,"net.minecraft.world.World","extends "+test+".Scene {}");
        source(dir,compiler,"net.minecraft.block.BlockChest","{ public Object func_149951_m(net.minecraft.world.World world,int x,int y,int z){"
                +"if(world.blocked)return null; net.minecraft.inventory.InventoryLargeChest v=new net.minecraft.inventory.InventoryLargeChest();"
                +"boolean swap=world.swapped&&(x!=0||z!=0); v.upperChest=swap?world.second:world.first; v.lowerChest=swap?world.first:world.second;return v;} }");
        assert ToolProvider.getSystemJavaCompiler().run(null,null,null,compiler.toArray(new String[0]))==0;
        try(URLClassLoader loader=new URLClassLoader(new java.net.URL[]{dir.toUri().toURL()},DoubleChestNativeOrderTest.class.getClassLoader())){
            Scene world=(Scene)loader.loadClass("net.minecraft.world.World").getDeclaredConstructor().newInstance();
            Class<?> tile=loader.loadClass("net.minecraft.tileentity.TileEntityChest");
            world.block=loader.loadClass("net.minecraft.block.BlockChest").getDeclaredConstructor().newInstance();
            for(int axis=1;axis<=2;axis++){
                Chest first=(Chest)tile.getDeclaredConstructor().newInstance(),second=(Chest)tile.getDeclaredConstructor().newInstance();
                world.first=first;world.second=second;world.endX=second.xCoord=axis==1?1:0;world.endZ=second.zCoord=axis==2?1:0;
                Endpoint firstAt=Endpoint.inventory("w",0,0,64,0,27,0,-1);
                Endpoint secondAt=Endpoint.inventory("w",0,world.endX,64,world.endZ,27,0,-1);
                VanillaDoubleChest a=VanillaDoubleChest.find(world,first,firstAt),b=VanillaDoubleChest.find(world,second,secondAt);
                assert a.samePair(b)&&a.inventory!=b.inventory&&a.anchor.doubleChestAxis==axis&&a.second==second;
                first.worldObj=world;second.worldObj=world;
                Player player=new Player(world);
                GenericInventoryPort.Access access=access(player);
                player.posX=100;
                for(Endpoint old:new Endpoint[]{firstAt,secondAt}){
                    try{
                        ServerStockReader.items(new GenericInventoryPort(access,"w",false,true),old,
                                java.util.Collections.singletonList(1),new java.util.LinkedHashMap<>(),item->null);
                        throw new AssertionError("单箱变为双箱后不可沿用单箱授权");
                    }catch(ReflectiveOperationException expected){assert expected.getMessage().contains("原单箱现已组成双箱"):expected;}
                }
                Object remote=access.resolveRemote(a.anchor);
                assert remote.getClass()==a.inventory.getClass()&&access.passiveRemoteScope(remote,a.anchor);
                for(int denied=0;denied<=1;denied++){
                    world.denied=denied;rejectRemote(access,a.anchor);
                }
                world.denied=-1;
                world.blocked=true;rejectRemote(access,a.anchor);world.blocked=false;
                world.swapped=true;rejectRemote(access,a.anchor);world.swapped=false;
                world.loaded=false;int prior=world.lookups;rejectRemote(access,a.anchor);assert world.lookups==prior;world.loaded=true;
                player.posX=.5;
                assert access.resolve(a.anchor).getClass()==a.inventory.getClass();
                for(int denied=0;denied<=1;denied++){
                    world.denied=denied;
                    try{access.resolve(a.anchor);throw new AssertionError("双箱任一半权限被撤销仍可访问");}
                    catch(IllegalStateException|ReflectiveOperationException expected){assert expected.getMessage().contains("领地");}
                }
                world.denied=-1;
                world.blocked=true;reject(world,first,firstAt);world.blocked=false;
                world.swapped=true;reject(world,first,firstAt);world.swapped=false;
                world.loaded=false;int before=world.lookups;reject(world,first,firstAt);assert world.lookups==before;world.loaded=true;
            }
            Player player=new Player(world);player.posX=100;
            player.profile=loader.loadClass("com.mojang.authlib.GameProfile").getDeclaredConstructor().newInstance();
            GenericInventoryPort.Access access=access(player);
            for(String type:new String[]{"cpw.mods.ironchest.TileEntityIronChest","cpw.mods.ironchest.TileEntityDiamondChest",
                    "wanion.avaritiaddons.block.chest.compressed.TileEntityCompressedChest","fixture.OtherChest",
                    drawer+"block.tile.TileEntityDrawersStandard"}){
                Chest chest=(Chest)loader.loadClass(type).getDeclaredConstructor().newInstance();
                chest.worldObj=world;world.first=chest;
                Endpoint at=Endpoint.inventory("w",0,0,64,0,54,0,-1);
                if(type.startsWith("fixture.")){rejectRemote(access,at);continue;}
                assert access.resolveRemote(at)==chest;
                world.denied=0;rejectRemote(access,at);world.denied=-1;
                player.editable=false;rejectRemote(access,at);player.editable=true;
                if(type.startsWith(drawer)){
                    chest.allowed=false;rejectRemote(access,at);chest.allowed=true;
                    chest.sealed=true;rejectRemote(access,at);
                }
            }
        }
    }
    private static void rejectRemote(GenericInventoryPort.Access access,Endpoint at)throws Exception{
        try{access.resolveRemote(at);throw new AssertionError("不能远读未知类型、失效或未授权的容器");}
        catch(GenericInventoryPort.RemoteUnavailableException expected){ }
    }
    private static GenericInventoryPort.Access access(Player player)throws Exception{
        Class<?> type=Class.forName(GenericInventoryPort.class.getName()+"$ReflectiveAccess");
        Class<?> unsafe=Class.forName("sun.misc.Unsafe");
        java.lang.reflect.Field singleton=unsafe.getDeclaredField("theUnsafe");singleton.setAccessible(true);
        Object access=unsafe.getMethod("allocateInstance",Class.class).invoke(singleton.get(null),type);
        for(Object[] pair:new Object[][]{{"player",player},{"world",player.worldObj},{"uuid",player.entityUniqueID},
                {"bag",player.inventory},{"capabilities",player.capabilities},{"defaults",player.inventoryContainer},
                {"expectedContainer",player.openContainer},{"inventoryType",Chest.class},{"sidedType",Runnable.class},{"stackType",Object.class},{"playerType",Player.class}}){
            java.lang.reflect.Field field=type.getDeclaredField((String)pair[0]);field.setAccessible(true);field.set(access,pair[1]);
        }
        return (GenericInventoryPort.Access)access;
    }
    private static void reject(Scene world,Object tile,Endpoint at)throws Exception{
        try{VanillaDoubleChest.find(world,tile,at);throw new AssertionError("失效的双箱仍获准");}
        catch(ReflectiveOperationException expected){ }
    }
    private static void source(Path dir,List<String> args,String name,String body)throws Exception{
        int dot=name.lastIndexOf('.');Path file=dir.resolve(name.replace('.','/')+".java");Files.createDirectories(file.getParent());
        String declaration=name.endsWith(".IProtectable")?"interface":"class";
        Files.write(file,("package "+name.substring(0,dot)+"; public "+declaration+" "+name.substring(dot+1)+" "+body).getBytes(StandardCharsets.UTF_8));
        args.add(file.toString());
    }
}
