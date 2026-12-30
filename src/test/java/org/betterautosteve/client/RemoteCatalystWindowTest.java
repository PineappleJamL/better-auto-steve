package org.betterautosteve.client;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.tools.ToolProvider;

/** 以发行版包名和物理槽协议运行真实联机窗口映射、催化剂输入核验和票据重读。 */
public final class RemoteCatalystWindowTest {
    private static final String OLD="com.gtnewhorizons.modularui.common.internal.wrapper.";
    private static final String NEW="com.cleanroommc.modularui.";
    private static final String GT="gregtech.common.gui.modularui.util.MachineModularSlot";
    private static final String BASE="gregtech.api.metatileentity.implementations.MTEBasicMachine";
    private static final String TILE="gregtech.api.interfaces.tileentity.IGregTechTileEntity";
    private static final String INV="net.minecraft.inventory.";
    private static int checks;

    public static void main(String[] args)throws Exception {
        Path root=Files.createTempDirectory(Paths.get("build"),"catalyst-window-");
        List<String> options=new ArrayList<>();
        Collections.addAll(options,"--release","8","-Xlint:-options","-proc:none","-d",root.toString());
        source(root,options,INV+"IInventory","interface IInventory { int getSizeInventory(); }");
        source(root,options,INV+"Container","class Container { public java.util.List<Object> inventorySlots=new java.util.ArrayList<>(); }");
        source(root,options,INV+"Slot","class Slot { public Object inventory; public int slotNumber,physical,xDisplayPosition,yDisplayPosition;"
                +" public int getSlotIndex(){return physical;} public Object getStack(){return null;} public int getSlotStackLimit(){return 64;}"
                +" public boolean phantom,disabled; public boolean isPhantom(){return phantom;} public boolean isEnabled(){return !disabled;} }");
        source(root,options,TILE,"interface IGregTechTileEntity { Object getMetaTileEntity(); }");
        source(root,options,BASE,"class MTEBasicMachine { public Object base; public Object getBaseMetaTileEntity(){return base;}"
                +" public int getInputSlot(){return 5;} public int getOutputSlot(){return 8;} }");
        source(root,options,"fixture.Inventory","class Inventory implements "+INV+"IInventory,"+TILE+" { public int size=10;"
                +" public "+BASE+" meta=new "+BASE+"(); public Inventory(){meta.base=this;}"
                +" public int getSizeInventory(){return size;} public Object getMetaTileEntity(){return meta;} }");
        source(root,options,OLD+"ModularUIContainer","class ModularUIContainer extends "+INV+"Container {}");
        source(root,options,OLD+"BaseSlot","class BaseSlot extends "+INV+"Slot {}");
        source(root,options,NEW+"screen.ModularContainer","class ModularContainer extends "+INV+"Container {}");
        source(root,options,NEW+"widgets.slot.ModularSlot","class ModularSlot extends "+INV+"Slot {"
                +" public boolean canPut=true,canTake=true; public boolean isCanPut(){return canPut;} public boolean isCanTake(){return canTake;}"
                +" public Object sync=new "+NEW+"value.sync.ItemSlotSH(this); public Object getSyncHandler(){return sync;} }");
        source(root,options,NEW+"value.sync.ItemSlotSH","class ItemSlotSH { public Object slot,container; public ItemSlotSH(Object value){slot=value;}"
                +" public Object getSyncManager(){return this;} public Object getContainer(){return container;}"
                +" public Object getSlot(){return slot;} public boolean isPhantom(){return false;} public boolean isPlayerSlot(){return false;} }");
        source(root,options,GT,"class MachineModularSlot extends "+NEW+"widgets.slot.ModularSlot {}");
        if(ToolProvider.getSystemJavaCompiler().run(null,null,null,options.toArray(new String[0]))!=0){throw new AssertionError("夹具编译失败");}
        List<URL> urls=new ArrayList<>();urls.add(root.toUri().toURL());
        for(String path:System.getProperty("java.class.path").split(File.pathSeparator)){urls.add(Paths.get(path).toUri().toURL());}
        try(URLClassLoader loader=new URLClassLoader(urls.toArray(new URL[0]),RemoteCatalystWindowTest.class.getClassLoader().getParent())){
            loader.loadClass(RemoteCatalystWindowTest.class.getName()).getMethod("exercise").invoke(null);
        }
    }
    private static void source(Path root,List<String> options,String name,String body)throws Exception {
        Path file=root.resolve(name.replace('.','/')+".java");
        Files.createDirectories(file.getParent());
        Files.write(file,("package "+name.substring(0,name.lastIndexOf('.'))+"; public "+body).getBytes(StandardCharsets.UTF_8));
        options.add(file.toString());
    }
    public static void exercise()throws Exception {
        for(boolean modern:new boolean[]{true,false}){
            Object tile=create("fixture.Inventory"),bag=create("fixture.Inventory");
            put(bag,"size",36);
            Object container=create(modern?NEW+"screen.ModularContainer":OLD+"ModularUIContainer");
            List<Object> slots=new ArrayList<>();put(container,"inventorySlots",slots);
            String type=modern?GT:OLD+"BaseSlot";
            add(slots,type,tile,5);add(slots,type,tile,6);put(slots.get(1),"phantom",true);
            add(slots,type,tile,7);put(slots.get(2),"disabled",true);
            add(slots,type,tile,8);add(slots,type,bag,5);
            if(modern){
                for(Object slot:slots){put(slot.getClass().getField("sync").get(slot),"container",container);}
            }
            RemoteWindow session=new RemoteWindow(null);
            put(session,"tile",tile);put(session,"bag",bag);put(session,"container",container);put(session,"id",7);
            List<RemoteWindow.Cell> cells=new ArrayList<>();
            Method map=RemoteWindow.class.getDeclaredMethod("map",List.class,List.class);map.setAccessible(true);
            int count=(Integer)map.invoke(session,slots,cells);
            check(count==10&&cells.get(0).inventory==tile&&cells.get(4).player,"真实机器及背包映射");
            RemoteWindow.Frame frame=new RemoteWindow.Frame(session,cells,count,Collections.nCopies(36,RemoteWindow.describe(null,64)),RemoteWindow.describe(null,64));
            ConfigurationRead.Request request=ConfigurationRead.Request.nativeCatalystConfiguration("t","w","e",
                    "00000000-0000-0000-0000-000000000001","p",0,0,0,0,0,2);
            Object foreign=create(modern?OLD+"BaseSlot":GT);
            check(!NativeCatalystSlot.nativeConfigurationSlot(container,foreign),"不能混用两版容器和槽");
            check(!NativeCatalystSlot.nativeConfigurationContainer(new Object()),"未知容器不可选槽");
            org.betterautosteve.task.TaskConfiguration.Endpoint point=
                    org.betterautosteve.task.TaskConfiguration.Endpoint.inventory("w",0,0,0,0,10,5,2);
            NativeCatalystSlot.InputLayout bound=frame.requireCatalyst(point,null);
            check(bound.matches(frame.requireCatalyst(point,bound)),"催化剂安装及取回前核对同一输入");
            try{frame.requireCatalyst(point.inventorySlot(10,8,2),bound);throw new AssertionError("旧槽号指向输出时应拒绝");}
            catch(ReflectiveOperationException expected){checks++;}
            RemoteConfiguration remote=new RemoteConfiguration(null);
            remote.open(request,3);
            Method capture=RemoteConfiguration.class.getDeclaredMethod("capture",RemoteWindow.Frame.class);capture.setAccessible(true);
            NativeConfigurationWindow.Ticket ticket=(NativeConfigurationWindow.Ticket)capture.invoke(remote,frame);
            check(ticket.catalystInputs.equals(Collections.singletonList(5)),"只签发本机真实输入槽，不含输出、虚拟、禁用和玩家槽");
            put(remote,"ticket",ticket);
            check(NativeConfigurationWindow.acceptsCatalystSelection((NativeConfigurationWindow.Ticket)capture.invoke(remote,frame),ticket,5),"重读同一输入槽");
            check(!NativeConfigurationWindow.acceptsCatalystSelection(ticket,ticket,8),"不可绑定物理输出");
            if(modern){
                for(String flag:new String[]{"canPut","canTake"}){
                    put(slots.get(0),flag,false);reject(capture,remote,frame);put(slots.get(0),flag,true);
                }
                Object sync=slots.get(0).getClass().getField("sync").get(slots.get(0));
                put(sync,"slot",slots.get(3));reject(capture,remote,frame);put(sync,"slot",slots.get(0));
                put(sync,"container",new Object());reject(capture,remote,frame);put(sync,"container",container);
                GenericNativeConfigurationSlots.Snapshot snapshot=GenericNativeConfigurationSlots.captureServer(container,bag,tile);
                put(slots.get(1),"phantom",false);
                check(!snapshot.stablePhysical()&&!snapshot.stableAfterClose(),"活动虚拟槽变为实体必须拒绝");
                for(Object slot:slots){put(slot,"sync",null);}
                check(snapshot.stableAfterClose()&&snapshot.entries.get(1).physical==-1,"原生关闭清理虚拟标志后仍保持无授权");
                put(slots.get(1),"physical",9);
                check(!snapshot.stableAfterClose(),"关闭时虚拟槽改索引不能冒用旧布局");
                put(slots.get(1),"physical",6);
                put(slots.get(0),"physical",9);
                check(!snapshot.stableAfterClose(),"关闭时真实输入槽改索引拒绝保存");
                put(slots.get(0),"physical",5);
                put(slots.get(0),"sync",sync);
            }
            Object meta=create(BASE);put(meta,"base",tile);put(tile,"meta",meta);
            reject(capture,remote,frame);
            try{frame.requireCatalyst(point,bound);throw new AssertionError("同坐标换机器不能继续");}
            catch(IllegalStateException expected){checks++;}
        }
        System.out.println("RemoteCatalystWindowTest: "+checks+" checks passed");
    }
    private static void add(List<Object> slots,String type,Object inventory,int index)throws Exception {
        Object slot=create(type);put(slot,"inventory",inventory);put(slot,"physical",index);put(slot,"slotNumber",slots.size());slots.add(slot);
    }
    private static Object create(String name)throws Exception {return Class.forName(name).getConstructor().newInstance();}
    private static void put(Object owner,String name,Object value)throws Exception {
        Field field;
        try{field=owner.getClass().getField(name);}catch(NoSuchFieldException hidden){field=owner.getClass().getDeclaredField(name);field.setAccessible(true);}
        field.set(owner,value);
    }
    private static void reject(Method method,Object owner,Object frame)throws Exception {
        try{method.invoke(owner,frame);throw new AssertionError("不应继续签发催化剂输入槽");}
        catch(InvocationTargetException expected){if(!(expected.getCause() instanceof IllegalStateException)){throw expected;}checks++;}
    }
    private static void check(boolean ok,String message){if(!ok){throw new AssertionError(message);}checks++;}
}
