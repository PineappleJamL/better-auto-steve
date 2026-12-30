package org.betterautosteve.client;

import org.betterautosteve.inventory.VanillaDoubleChest;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.tools.ToolProvider;

/** 联机大箱子使用独立的同步显示库存，方块每次也会重新生成组合库存包装。 */
public final class RemoteChestWindowTest {
    private static final String INV="net.minecraft.inventory.";
    private RemoteChestWindowTest(){}
    public static class Display {
        public int size=54;
        public int getSizeInventory(){return size;}
    }
    public static class Large extends Display { public Object upperChest,lowerChest; }
    public static class Container {
        public Object owner;
        public Object getLowerChestInventory(){return owner;}
    }
    public static class Slot {
        public Object inventory;
        public int index,slotNumber;
        public int getSlotIndex(){return index;}
        public Object getStack(){return null;}
        public int getSlotStackLimit(){return 64;}
    }
    public static class Tile { public int xCoord,yCoord=64,zCoord; }
    public static class Scene {
        public Tile first,second;
        public Object block;
        public boolean blockExists(int x,int y,int z){return true;}
        public Object getBlock(int x,int y,int z){return block;}
        public Object getTileEntity(int x,int y,int z){return x==0?first:second;}
    }
    private static void visibleHalf()throws Exception {
        org.betterautosteve.inventory.InteractionReachTest.Game game=new org.betterautosteve.inventory.InteractionReachTest.Game();
        game.theWorld.isRemote=true;game.thePlayer.posY=65.625;
        Endpoint pair=Endpoint.doubleChest("world",0,4,65,0,1,53);
        Endpoint second=RemoteWindow.visibleChestHalf(game,game.thePlayer,pair);
        if(second==null||second.x!=5||second.z!=0){throw new AssertionError("第二半可见，不应继续寻路");}
        Endpoint alongZ=Endpoint.doubleChest("world",0,5,65,-1,2,53);
        Endpoint south=RemoteWindow.visibleChestHalf(game,game.thePlayer,alongZ);
        if(south==null||south.x!=5||south.z!=0){throw new AssertionError("纵向双箱应允许第二半");}
        Endpoint hidden=Endpoint.doubleChest("world",0,2,65,0,1,0);
        if(RemoteWindow.visibleChestHalf(game,game.thePlayer,hidden)!=null){throw new AssertionError("两半不可见时不得开窗");}
        if(RemoteWindow.visibleChestHalf(game,game.thePlayer,Endpoint.inventory("world",0,4,65,0,27,0,-1))!=null){
            throw new AssertionError("单箱不借用相邻箱子的授权");
        }
        // 双端到站只发服务端核验。客户端应保留整箱授权和原始物理槽，不把可见半箱改成新的绑定。
        RemoteOp read=new RemoteOp(RemoteOp.Kind.READ,pair,null,null,0,null);
        if(read.item!=pair||read.readSlots.get(0)!=53||read.x()!=4){throw new AssertionError("到站只能改变站位");}
    }
    public static void main(String[] args)throws Exception {
        visibleHalf();
        Path root=Files.createTempDirectory(Paths.get("build"),"remote-chest-");
        List<String> sources=new ArrayList<>();
        Collections.addAll(sources,"--release","8","-Xlint:-options","-proc:none","-d",root.toString());
        String test=RemoteChestWindowTest.class.getName();
        source(root,sources,INV+"InventoryBasic","extends "+test+".Display {}");
        source(root,sources,INV+"InventoryLargeChest","extends "+test+".Large {}");
        source(root,sources,INV+"ContainerChest","extends "+test+".Container {}");
        source(root,sources,INV+"Slot","extends "+test+".Slot {}");
        source(root,sources,"net.minecraft.tileentity.TileEntityChest","extends "+test+".Tile {}");
        source(root,sources,"net.minecraft.world.World","extends "+test+".Scene {}");
        source(root,sources,"net.minecraft.block.BlockChest","{ public Object func_149951_m(net.minecraft.world.World w,int x,int y,int z){"
                +INV+"InventoryLargeChest view=new "+INV+"InventoryLargeChest(); view.upperChest=w.first; view.lowerChest=w.second;return view;} }");
        if(ToolProvider.getSystemJavaCompiler().run(null,null,null,sources.toArray(new String[0]))!=0){throw new AssertionError("夹具编译失败");}
        try(URLClassLoader loader=new URLClassLoader(new java.net.URL[]{root.toUri().toURL()},RemoteChestWindowTest.class.getClassLoader())){
            Scene scene=(Scene)create(loader,"net.minecraft.world.World");
            scene.block=create(loader,"net.minecraft.block.BlockChest");
            scene.first=(Tile)create(loader,"net.minecraft.tileentity.TileEntityChest");
            scene.second=(Tile)create(loader,"net.minecraft.tileentity.TileEntityChest");scene.second.xCoord=1;
            Container container=(Container)create(loader,INV+"ContainerChest");
            Display display=(Display)create(loader,INV+"InventoryBasic");
            Object bag=new Object();
            RemoteWindow window=new RemoteWindow(null);
            put(window,"tile",scene.first);put(window,"world",scene);put(window,"container",container);put(window,"bag",bag);
            Endpoint endpoint=Endpoint.doubleChest("world",0,0,64,0,1,0);
            put(window,"expectedItem",endpoint);put(window,"y",64);
            Method verify=RemoteWindow.class.getDeclaredMethod("verifyChestBinding");verify.setAccessible(true);
            verify.invoke(window);
            put(window,"x",1);put(window,"tile",scene.second);verify.invoke(window);
            put(window,"x",2);reject(()->verify.invoke(window));
            put(window,"x",0);put(window,"tile",scene.first);verify.invoke(window);
            List<Slot> slots=new ArrayList<>();
            for(int n=0;n<90;n++){
                Slot slot=(Slot)create(loader,INV+"Slot");slot.slotNumber=n;
                slot.index=n<54?n:(n-54+9)%36;slot.inventory=n<54?display:bag;slots.add(slot);
            }
            container.owner=display;
            put(window,"previous",map(window,slots));
            try{window.click(53,0);throw new AssertionError("显示库存不能写入");}
            catch(IllegalStateException expected){if(!expected.getMessage().contains("服务端执行")){throw expected;}}
            display.size=27;reject(()->map(window,slots));display.size=54;
            slots.get(53).index=26;reject(()->map(window,slots));slots.get(53).index=53;
            slots.get(53).inventory=bag;reject(()->map(window,slots));slots.get(53).inventory=display;
            slots.get(89).index=36;reject(()->map(window,slots));slots.get(89).index=8;
            reject(()->map(window,slots.subList(0,89)));
            replaceOwner(container,slots,new Display());reject(()->map(window,slots));
            Large physical=(Large)VanillaDoubleChest.find(scene,scene.first,endpoint).inventory;
            replaceOwner(container,slots,physical);map(window,slots);
            physical.upperChest=scene.second;physical.lowerChest=scene.first;reject(()->map(window,slots));
            physical.upperChest=scene.first;physical.lowerChest=scene.second;
            scene.second=(Tile)create(loader,"net.minecraft.tileentity.TileEntityChest");scene.second.xCoord=1;
            reject(()->verify.invoke(window));
            replaceOwner(container,slots,display);
            put(window,"expectedChest",null);put(window,"expectedItem",Endpoint.inventory("world",0,0,64,0,27,0,-1));
            reject(()->map(window,slots));
            put(window,"expectedItem",null);map(window,slots);
            display.size=27;
            put(window,"expectedItem",Endpoint.inventory("world",0,0,64,0,27,0,-1));
            slots.subList(27,54).clear();
            for(int n=27;n<slots.size();n++){slots.get(n).slotNumber=n;}
            if(map(window,slots).machineSize()!=27){throw new AssertionError("单箱应保留 27 槽");}
            System.out.println("RemoteChestWindowTest OK");
        }
    }
    private static void replaceOwner(Container container,List<Slot> slots,Object owner){
        container.owner=owner;
        for(int n=0;n<54;n++){slots.get(n).inventory=owner;}
    }
    private static RemoteWindow.Frame map(RemoteWindow window,List<Slot> slots)throws Exception {
        Method map=RemoteWindow.class.getDeclaredMethod("map",List.class,List.class);map.setAccessible(true);
        List<RemoteWindow.Cell> cells=new ArrayList<>();
        int count=(Integer)map.invoke(window,slots,cells);
        RemoteWindow.Frame frame=new RemoteWindow.Frame(window,cells,count,
                Collections.nCopies(36,RemoteWindow.describe(null,64)),RemoteWindow.describe(null,64));
        if(count!=slots.size()-36||frame.machine(count-1)!=cells.get(count-1)||frame.bag(8)!=cells.get(count+35)){
            throw new AssertionError("箱子或背包映射错误");
        }
        return frame;
    }
    private interface Action {void run()throws Exception;}
    private static void reject(Action action)throws Exception {
        try{action.run();throw new AssertionError("失效或越权映射未被拒绝");}
        catch(InvocationTargetException e){if(!(e.getCause() instanceof IllegalStateException)){throw e;}}
    }
    private static void put(RemoteWindow window,String name,Object value)throws Exception {
        Field field=RemoteWindow.class.getDeclaredField(name);field.setAccessible(true);field.set(window,value);
    }
    private static Object create(ClassLoader loader,String name)throws Exception {
        return loader.loadClass(name).getDeclaredConstructor().newInstance();
    }
    private static void source(Path root,List<String> sources,String name,String body)throws Exception {
        int dot=name.lastIndexOf('.');
        Path file=root.resolve(name.replace('.','/')+".java");
        Files.createDirectories(file.getParent());
        Files.write(file,("package "+name.substring(0,dot)+"; public class "+name.substring(dot+1)+" "+body).getBytes(StandardCharsets.UTF_8));
        sources.add(file.toString());
    }
}
