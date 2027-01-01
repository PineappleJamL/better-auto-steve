package org.betterautosteve.client;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.embedded.EmbeddedChannel;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TaskRuntimeStore;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** 只在临时Host和纯对象测试原处恢复/停止世界重绑；不打开游戏、不改真实WAL。 */
public final class TaskHostWorldLifecycleTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        try(Fixture f=new Fixture()){
            Object original=get(f.host,"runtime");String token=f.host.beginConfiguration();check(token!=null,"原配置租约");
            Object command=f.host.enqueuePause();check(command==null,"配置期间命令仍拒绝");
            invoke(f.host,"invalidate");
            check(get(f.host,"runtime")==original&&get(f.host,"ready")==f.ready,"live暂离保Runtime及原持久引用，不清内存未知任务");
            check(Boolean.TRUE.equals(get(f.host,"contextRecovery"))&&get(f.host,"configurationLease")==null,"暂离仍轮询恢复且撤旧租约，动作门保持关闭");
            check(invokeBoolean(f.host,"recoverLiveContext",f.server,f.player,f.player.worldObj),"同server/player/world条件纠正后原处自动READY");
            check("READY".equals(get(f.host,"hostState"))&&get(f.host,"runtime")==original,"就地恢复不另建Runtime或继承自动执行许可");
            check(!f.host.configurationReady(token),"原token永久失效，不自动续跑");
        }
        try(Fixture f=new Fixture()){
            invoke(f.host,"invalidate");f.player.openContainer=new Object();
            check(!invokeBoolean(f.host,"recoverLiveContext",f.server,f.player,f.player.worldObj),"外来窗口尚未关不能假READY");
            f.player.openContainer=f.player.inventoryContainer;
            check(invokeBoolean(f.host,"recoverLiveContext",f.server,f.player,f.player.worldObj),"合法默认窗口恢复后无需标题/重启");
        }
        try(Fixture f=new Fixture()){
            invoke(f.host,"invalidate");set(f.host,"feedbackUnavailable",true);
            check(!invokeBoolean(f.host,"recoverLiveContext",f.server,f.player,f.player.worldObj),"反馈故障无成功证据不能自动解除");
            check(!invokeBoolean(f.host,"recoverLiveContext",f.server,new Player(),f.player.worldObj),"live陌生player不能继承旧任务");
            check(!invokeBoolean(f.host,"recoverLiveContext",f.server,f.player,new Object()),"live陌生world不能继承旧任务");
        }
        try(Fixture f=new Fixture()){
            byte[] before=Files.readAllBytes(f.wal);Object original=get(f.host,"runtime");
            check(!invokeBoolean(f.host,"resetStoppedWorld",new Server()),"未停旧server不准换运行器");
            f.server.stopped=true;check(!invokeBoolean(f.host,"resetStoppedWorld",f.server),"同server即使标stopped也不重置当前对象");
            ThreadPoolExecutor executor=(ThreadPoolExecutor)get(f.host,"files");CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
            Future<?> busy=executor.submit(()->{entered.countDown();try{release.await(2,TimeUnit.SECONDS);}catch(InterruptedException error){Thread.currentThread().interrupt();}});check(entered.await(1,TimeUnit.SECONDS),"文件门启动");
            check(!invokeBoolean(f.host,"resetStoppedWorld",new Server())&&get(f.host,"runtime")==original,"在途文件未确认前不丢原Runtime");
            release.countDown();busy.get(2,TimeUnit.SECONDS);
            boolean reset=false;long resetDeadline=System.nanoTime()+1000000000L;Server nextServer=new Server();while(!reset&&System.nanoTime()<resetDeadline){reset=invokeBoolean(f.host,"resetStoppedWorld",nextServer);if(!reset){Thread.yield();}}
            check(reset,"旧server已停且文件排空才可重绑");
            check(get(f.host,"ready")==null&&get(f.host,"server")==null&&get(f.host,"configurationLease")==null&&get(f.host,"epochArchive")==null,"重绑清旧授权与世界引用");
            check(Arrays.equals(before,Files.readAllBytes(f.wal)),"重置不删除、覆盖或新写旧未知WAL");
            final Throwable[] failure={null};Thread next=new Thread(()->{try{Object runtime=invoke(f.host,"createRuntime");set(f.host,"runtime",runtime);set(f.host,"owner",Thread.currentThread());check(((TaskRuntime)runtime).status().get("taskId")==null,"新server owner创建空Runtime，不继承旧任务许可");}catch(Throwable error){failure[0]=error;}},"new-server-owner");next.start();next.join(2000);if(failure[0]!=null){throw new AssertionError(failure[0]);}check(!next.isAlive(),"新线程构造完成");
        }
        try(Fixture f=new Fixture()){
            invoke(f.host,"fail",new Class<?>[]{String.class},"IOException: 原WAL读取失败");
            check(!invokeBoolean(f.host,"recoverLiveContext",f.server,f.player,f.player.worldObj),"硬IO错误不能用空默认窗口冒充已修复");
        }
        pendingTaskSurvives();replacementCommitsOnlyValidatedFiles();actualServerTick();
        System.out.println("TaskHostWorldLifecycleTest: "+checks+" checks passed");
    }
    /** 用子加载器隔离精确名称的最小原生壳，真正调用serverTick、LoadWorld和自动恢复分支。 */
    private static void actualServerTick()throws Exception {
        Path base=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/host-world-lifecycle")),"native-shell-").toRealPath();Path classes=Files.createDirectories(base.resolve("classes"));
        Map<String,String> sources=new LinkedHashMap<String,String>();
        sources.put("net.minecraft.inventory.Container","package net.minecraft.inventory; public class Container { public short transactionID; public int windowId,dragEvent; public final java.util.Set<Object> dragSlots=new java.util.HashSet<Object>();"
                +" public boolean pending; public boolean func_75129_b(net.minecraft.entity.player.EntityPlayer p){return !pending;} }");
        sources.put("net.minecraft.client.gui.inventory.GuiContainer","package net.minecraft.client.gui.inventory; public class GuiContainer { public Object inventorySlots,draggedStack,returningStack; public boolean dragSplitting;"
                +" public final java.util.Set<Object> dragSplittingSlots=new java.util.HashSet<Object>(); }");
        sources.put("codechicken.nei.recipe.GuiCraftingRecipe","package codechicken.nei.recipe; public class GuiCraftingRecipe extends net.minecraft.client.gui.inventory.GuiContainer { public Object prevGui; }");
        sources.put("example.Machine","package example; public class Machine extends net.minecraft.inventory.Container { public Machine(){windowId=9;} }");
        sources.put("net.minecraft.inventory.ContainerPlayer","package net.minecraft.inventory; public class ContainerPlayer extends Container { }");
        sources.put("net.minecraft.inventory.ContainerChest","package net.minecraft.inventory; public class ContainerChest extends Container { public ContainerChest(){windowId=9;} }");
        sources.put("net.minecraft.inventory.ContainerFurnace","package net.minecraft.inventory; public class ContainerFurnace extends Container { }");
        sources.put("net.minecraft.inventory.IInventory","package net.minecraft.inventory; public interface IInventory { }");
        sources.put("net.minecraft.item.ItemStack","package net.minecraft.item; public class ItemStack { }");
        sources.put("net.minecraft.entity.player.InventoryPlayer","package net.minecraft.entity.player; public class InventoryPlayer { public Object itemStack; }");
        sources.put("net.minecraft.entity.player.EntityPlayer","package net.minecraft.entity.player; public class EntityPlayer { public Object worldObj; public final InventoryPlayer inventory=new InventoryPlayer(); public final net.minecraft.inventory.ContainerPlayer inventoryContainer=new net.minecraft.inventory.ContainerPlayer(); public Object openContainer=inventoryContainer; public int dimension; public double posX,posY,posZ; public float rotationYaw,rotationPitch; public java.util.UUID getUniqueID(){return java.util.UUID.fromString(\"00000000-0000-0000-0000-000000000001\");} }");
        sources.put("net.minecraft.entity.player.EntityPlayerMP","package net.minecraft.entity.player; public class EntityPlayerMP extends EntityPlayer { public int closes,syncs; public boolean isDead; public Object playerNetServerHandler; public void func_71120_a(net.minecraft.inventory.Container c){if(c!=inventoryContainer)throw new AssertionError();syncs++;} public EntityPlayerMP(Object world){worldObj=world;} public void closeContainer(){closes++;openContainer=inventoryContainer;} }");
        sources.put("com.gtnewhorizons.modularui.api.screen.ModularUIContext","package com.gtnewhorizons.modularui.api.screen; public class ModularUIContext { private final Object player; public ModularUIContext(Object value){player=value;} public Object getPlayer(){return player;} public boolean isClient(){return false;} public boolean isClientOnly(){return false;} }");
        sources.put("com.gtnewhorizons.modularui.common.internal.wrapper.ModularUIContainer","package com.gtnewhorizons.modularui.common.internal.wrapper; public class ModularUIContainer extends net.minecraft.inventory.Container { private final com.gtnewhorizons.modularui.api.screen.ModularUIContext context; public ModularUIContainer(Object player){windowId=7;context=new com.gtnewhorizons.modularui.api.screen.ModularUIContext(player);} public com.gtnewhorizons.modularui.api.screen.ModularUIContext getContext(){return context;} }");
        sources.put("com.cleanroommc.modularui.screen.ModularContainer","package com.cleanroommc.modularui.screen; public class ModularContainer extends net.minecraft.inventory.Container {"
                +" private final net.minecraft.entity.player.EntityPlayer player; private final boolean client; public Object screen; public final Sync sync=new Sync();"
                +" public ModularContainer(net.minecraft.entity.player.EntityPlayer p){this(p,false);} public ModularContainer(net.minecraft.entity.player.EntityPlayer p,boolean c){windowId=7;player=p;client=c;}"
                +" public Object getPlayer(){return player;} public Object getScreen(){return screen;} public boolean isClient(){return client;} public boolean isClientOnly(){return false;} public Sync getSyncManager(){return sync;}"
                +" public class Sync { public boolean disposed; public boolean isDisposed(){return disposed;} public boolean isOpen(){return !disposed;} public Object getPlayer(){return player;} public Object getContainer(){return ModularContainer.this;} public boolean isClient(){return client;} } }");
        sources.put("com.cleanroommc.modularui.network.ModularNetwork","package com.cleanroommc.modularui.network; import java.util.*; import net.minecraft.entity.player.*; import com.cleanroommc.modularui.screen.ModularContainer;"
                +" public class ModularNetwork { public static final Side SIDE=new Side(false),CLIENT=new Side(true); public static Side get(boolean client){return client?CLIENT:SIDE;}"
                +" public static class Side { public final Map<Integer,ModularContainer.Sync> activeScreens=new HashMap<Integer,ModularContainer.Sync>(); public final Map<ModularContainer.Sync,Integer> inverseActiveScreens=new IdentityHashMap<ModularContainer.Sync,Integer>();"
                +" private final boolean client; public Side(boolean c){client=c;} public Side get(EntityPlayer p){return this;} public boolean isClient(){return client;} public void register(int id,ModularContainer.Sync s){activeScreens.put(id,s);inverseActiveScreens.put(s,id);}"
                +" public int sent; public void closeContainer(int id,boolean dispose,EntityPlayer p,boolean send){ModularContainer.Sync s=activeScreens.get(id);if(!dispose||s==null||(!client&&(send||s.getContainer()!=p.openContainer)))throw new AssertionError();if(send)sent++;"
                +" if(client)p.openContainer=p.inventoryContainer;else ((EntityPlayerMP)p).closeContainer();activeScreens.remove(id);inverseActiveScreens.remove(s);s.disposed=true;} } }");
        sources.put("net.minecraft.client.multiplayer.WorldClient","package net.minecraft.client.multiplayer; public class WorldClient { }");
        sources.put("net.minecraft.client.entity.EntityClientPlayerMP","package net.minecraft.client.entity; public class EntityClientPlayerMP extends net.minecraft.entity.player.EntityPlayer {"
                +" public net.minecraft.client.Minecraft mc; public int localCloses; public void closeScreenAndDropStack(){localCloses++;mc.currentScreen=null;openContainer=inventoryContainer;} public void closeScreen(){throw new AssertionError();} }");
        sources.put("net.minecraft.network.Packet","package net.minecraft.network; public class Packet {}");
        sources.put("net.minecraft.network.play.client.C0DPacketCloseWindow","package net.minecraft.network.play.client; public class C0DPacketCloseWindow extends net.minecraft.network.Packet {"
                +" private final int field_149556_a; public C0DPacketCloseWindow(int id){field_149556_a=id;} }");
        sources.put("net.minecraft.network.play.client.C0EPacketClickWindow","package net.minecraft.network.play.client; public class C0EPacketClickWindow extends net.minecraft.network.Packet {"
                +" public int func_149548_c(){return 9;} public short func_149547_f(){return 17;} }");
        sources.put("net.minecraft.network.play.server.S2DPacketOpenWindow","package net.minecraft.network.play.server; public class S2DPacketOpenWindow extends net.minecraft.network.Packet { public int func_148901_c(){return 9;} }");
        sources.put("net.minecraft.network.play.server.S2EPacketCloseWindow","package net.minecraft.network.play.server; public class S2EPacketCloseWindow extends net.minecraft.network.Packet { private final int field_148896_a=9; }");
        sources.put("net.minecraft.network.play.server.S07PacketRespawn","package net.minecraft.network.play.server; public class S07PacketRespawn extends net.minecraft.network.Packet {}");
        sources.put("net.minecraft.network.play.server.S30PacketWindowItems","package net.minecraft.network.play.server; public class S30PacketWindowItems extends net.minecraft.network.Packet { public int window=9; public int func_148911_c(){return window;} }");
        sources.put("net.minecraft.network.play.server.S32PacketConfirmTransaction","package net.minecraft.network.play.server; public class S32PacketConfirmTransaction extends net.minecraft.network.Packet {"
                +" public int func_148889_c(){return 9;} public short func_148890_d(){return 17;} public boolean func_148888_e(){return true;} }");
        sources.put("net.minecraft.client.Minecraft","package net.minecraft.client; public class Minecraft { public final net.minecraft.client.multiplayer.WorldClient theWorld=new net.minecraft.client.multiplayer.WorldClient();"
                +" public io.netty.channel.embedded.EmbeddedChannel field_150746_k; public Minecraft func_147114_u(){return this;} public Minecraft func_147298_b(){return this;}"
                +" public void func_147297_a(net.minecraft.network.Packet packet){field_150746_k.writeOutbound(packet);}"
                +" public final net.minecraft.client.entity.EntityClientPlayerMP thePlayer=new net.minecraft.client.entity.EntityClientPlayerMP(); public Object currentScreen; public Minecraft(){thePlayer.mc=this;thePlayer.worldObj=theWorld;} }");
        sources.put("codechicken.nei.util.EmptyContainer","package codechicken.nei.util; public class EmptyContainer extends net.minecraft.inventory.Container { }");
        sources.put("codechicken.nei.bookmark.tree.GuiCraftingTree","package codechicken.nei.bookmark.tree; public class GuiCraftingTree { public Object prevGui,draggedStack,returningStack; public boolean dragSplitting;"
                +" public final Object inventorySlots=new codechicken.nei.util.EmptyContainer(); public final java.util.Set<Object> dragSplittingSlots=new java.util.HashSet<Object>(); }");
        sources.put("com.cleanroommc.modularui.screen.GuiContainerWrapper","package com.cleanroommc.modularui.screen; public class GuiContainerWrapper extends net.minecraft.client.gui.inventory.GuiContainer { public final ModularContainer inventorySlots;"
                +" public boolean dragSplitting; public Object draggedStack,returningStack; public final java.util.Set<Object> dragSplittingSlots=new java.util.HashSet<Object>(); private final Screen screen=new Screen();"
                +" public GuiContainerWrapper(ModularContainer c){inventorySlots=c;c.screen=screen;} public Screen getScreen(){return screen;} public class Screen {"
                +" public boolean dragging; public Screen getContext(){return this;} public boolean hasDraggable(){return dragging;} public Object getFocusedWidget(){return null;}"
                +" public Object getScreenWrapper(){return GuiContainerWrapper.this;} public Object getContainer(){return inventorySlots;} public Object getSyncManager(){return inventorySlots.sync;} } }");
        sources.put("net.minecraft.world.World","package net.minecraft.world; public class World { public boolean isRemote; public final Handler handler; public World(java.io.File save){handler=new Handler(save);} public Handler getSaveHandler(){return handler;} public long getTotalWorldTime(){return 1L;} public static class Handler { final java.io.File save; public Handler(java.io.File value){save=value;} public java.io.File getWorldDirectory(){return save;} } }");
        sources.put("net.minecraft.server.MinecraftServer","package net.minecraft.server; public class MinecraftServer { public static MinecraftServer current; public boolean stopped; public final Manager manager=new Manager(); public static MinecraftServer getServer(){return current;} public boolean isServerStopped(){return stopped;} public Manager getConfigurationManager(){return manager;} public static class Manager { public final java.util.List<Object> playerEntityList=new java.util.ArrayList<Object>(); } }");
        java.util.List<String> compilerArgs=new java.util.ArrayList<String>(Arrays.asList("--release","8","-encoding","UTF-8","-d",classes.toString()));
        for(Map.Entry<String,String> source:sources.entrySet()){Path file=base.resolve("src/"+source.getKey().replace('.', '/')+".java");Files.createDirectories(file.getParent());Files.write(file,source.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8));compilerArgs.add(file.toString());}
        javax.tools.JavaCompiler compiler=javax.tools.ToolProvider.getSystemJavaCompiler();check(compiler!=null&&compiler.run(null,null,null,compilerArgs.toArray(new String[0]))==0,"离线原生壳编译成功，不替换真实运行jar");
        java.net.URL code=TaskRuntimeHost.class.getProtectionDomain().getCodeSource().getLocation();
        java.net.URL fixtures=TaskHostWorldLifecycleTest.class.getProtectionDomain().getCodeSource().getLocation();
        // 全量构建将main与test分目录，反射夹具须和其运行器由同一加载器解析。
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new java.net.URL[]{classes.toUri().toURL(),code,fixtures},TaskHostWorldLifecycleTest.class.getClassLoader()){
            @Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException {synchronized(getClassLoadingLock(name)){Class<?> found=findLoadedClass(name);if(found==null&&(name.startsWith("org.betterautosteve.")||name.startsWith("net.minecraft."))){try{found=findClass(name);}catch(ClassNotFoundException absent){/* 其余依赖交父加载器。 */}}if(found==null){found=super.loadClass(name,false);}if(resolve){resolveClass(found);}return found;}}
        }){
            actualClientMui2(loader);
            // 入口与夹具必须在同一子加载器中使用包内 API，Netty 则由父加载器提供真实发行版本。
            Method remote=loader.loadClass(TaskHostWorldLifecycleTest.class.getName()).getDeclaredMethod("embeddedTreeEntry");
            remote.setAccessible(true);checks+=(Integer)remote.invoke(null);
            Class<?> hostType=loader.loadClass("org.betterautosteve.client.TaskRuntimeHost"),serverType=loader.loadClass("net.minecraft.server.MinecraftServer"),playerType=loader.loadClass("net.minecraft.entity.player.EntityPlayerMP"),worldType=loader.loadClass("net.minecraft.world.World");
            Path instance=Files.createDirectory(base.resolve("GT New Horizons 2.9.1"));
            Path save=Files.createDirectories(instance.resolve("saves/WalkingCurrent"));
            Object server=serverType.getConstructor().newInstance(),world=worldType.getConstructor(java.io.File.class).newInstance(save.toFile()),player=playerType.getConstructor(Object.class).newInstance(world);
            checkServerSync(loader,player);
            serverType.getField("current").set(null,server);Object manager=serverType.getField("manager").get(server);list(manager,"playerEntityList").add(player);
            Object host=hostType.getConstructor(Path.class).newInstance(instance);Method tick=hostType.getMethod("serverTick",cpw.mods.fml.common.gameevent.TickEvent.ServerTickEvent.class);cpw.mods.fml.common.gameevent.TickEvent.ServerTickEvent event=new cpw.mods.fml.common.gameevent.TickEvent.ServerTickEvent(cpw.mods.fml.common.gameevent.TickEvent.Phase.END);
            try{
                untilReady(host,tick,event);Object original=get(host,"runtime");String episode=(String)get(host,"episode");
                list(manager,"playerEntityList").clear();tick.invoke(host,event);check("CONTEXT_RECOVERY".equals(get(host,"hostState"))&&get(host,"runtime")==original,"真实serverTick暂离不再永久blocked，不丢原Runtime");
                list(manager,"playerEntityList").add(player);tick.invoke(host,event);check("READY".equals(get(host,"hostState"))&&get(host,"runtime")==original&&episode.equals(get(host,"episode")),"同live对象恢复一次serverTick自动恢复原处入口");
                Object chest=loader.loadClass("net.minecraft.inventory.ContainerChest").getConstructor().newInstance();setHierarchy(player,"openContainer",chest);
                Method request=hostType.getMethod("requestTreeContainerClose",String.class,String.class,String.class,int.class),status=hostType.getMethod("treeContainerCloseStatus",String.class);String worldKey=(String)get(get(host,"ready"),"worldKey");
                String id=(String)request.invoke(host,worldKey,episode,"00000000-0000-0000-0000-000000000001",0);tick.invoke(host,event);check("READY".equals(((Map<?,?>)status.invoke(host,id)).get("state")),"原箱window9经真实serverTick只读metadata READY");
                check(getHierarchy(player,"openContainer")==chest,"READY没有关闭窗口或清cursor");
                hostType.getMethod("cancelTreeContainerClose",String.class).invoke(host,id);
                check("REJECTED".equals(((Map<?,?>)status.invoke(host,id)).get("state")),"客户端导入失败可撤销已就绪的关闭请求");
                id=(String)request.invoke(host,worldKey,episode,"00000000-0000-0000-0000-000000000001",0);tick.invoke(host,event);
                check("READY".equals(((Map<?,?>)status.invoke(host,id)).get("state")),"取消后同一原窗口可重新请求");
                Object bag=getHierarchy(player,"inventory");setHierarchy(bag,"itemStack",new Object());tick.invoke(host,event);check("REJECTED".equals(((Map<?,?>)status.invoke(host,id)).get("state")),"服务端cursor后来非空立即作废关闭票据，不清物品");setHierarchy(bag,"itemStack",null);
                id=(String)request.invoke(host,worldKey,episode,"00000000-0000-0000-0000-000000000001",0);setHierarchy(bag,"itemStack",new Object());tick.invoke(host,event);check("REJECTED".equals(((Map<?,?>)status.invoke(host,id)).get("state")),"首次cursor不空不得READY，即使client光标为空");setHierarchy(bag,"itemStack",null);
                id=(String)request.invoke(host,worldKey,episode,"00000000-0000-0000-0000-000000000001",0);tick.invoke(host,event);setHierarchy(player,"openContainer",getHierarchy(player,"inventoryContainer"));tick.invoke(host,event);check("REJECTED".equals(((Map<?,?>)status.invoke(host,id)).get("state")),"原容器替换作废旧票据，不能借默认窗口保留旧关闭授权");
                Class<?> originType=loader.loadClass("org.betterautosteve.client.ConfigurationContainerHandoff$ModularOrigin");
                Constructor<?> originConstructor=originType.getDeclaredConstructor(String.class,int.class,int.class);originConstructor.setAccessible(true);
                Method modularRequest=hostType.getDeclaredMethod("requestTreeContainerClose",String.class,String.class,String.class,int.class,originType);
                modularRequest.setAccessible(true);
                Method confirm=hostType.getDeclaredMethod("confirmModularTreeClose",String.class,originType);confirm.setAccessible(true);
                Class<?> modularType=loader.loadClass("com.gtnewhorizons.modularui.common.internal.wrapper.ModularUIContainer");
                Class<?> mui2Type=loader.loadClass("com.cleanroommc.modularui.screen.ModularContainer");
                Object mui1Origin=originConstructor.newInstance(modularType.getName(),7,-1),mui2Origin=originConstructor.newInstance(mui2Type.getName(),7,109);
                Object machine=modularType.getConstructor(Object.class).newInstance(player);
                setHierarchy(player,"openContainer",machine);
                id=(String)modularRequest.invoke(host,worldKey,episode,"00000000-0000-0000-0000-000000000001",0,mui1Origin);
                tick.invoke(host,event);
                check("CONFIRM_ORIGIN".equals(((Map<?,?>)status.invoke(host,id)).get("state"))
                        &&getHierarchy(player,"openContainer")==machine,"机器名和编号匹配仍需原树确认后才关闭");
                check(Boolean.FALSE.equals(confirm.invoke(host,id,originConstructor.newInstance(modularType.getName(),8,-1)))
                        &&Boolean.FALSE.equals(confirm.invoke(host,id,mui2Origin))&&Boolean.TRUE.equals(confirm.invoke(host,id,mui1Origin)),"只接受同一版本与窗口编号确认");
                Object replacementMachine=modularType.getConstructor(Object.class).newInstance(player);
                setHierarchy(player,"openContainer",replacementMachine);
                tick.invoke(host,event);
                check("REJECTED".equals(((Map<?,?>)status.invoke(host,id)).get("state"))
                        &&getHierarchy(player,"openContainer")==replacementMachine&&Integer.valueOf(0).equals(get(player,"closes")),
                        "同类同窗口号的另一实例仍拒绝关闭");
                id=(String)modularRequest.invoke(host,worldKey,episode,"00000000-0000-0000-0000-000000000001",0,mui1Origin);
                tick.invoke(host,event);check(Boolean.TRUE.equals(confirm.invoke(host,id,mui1Origin)),"新请求可重新授权正确窗口");
                tick.invoke(host,event);tick.invoke(host,event);
                Map<?,?> closed=(Map<?,?>)status.invoke(host,id);
                check("READY".equals(closed.get("state"))&&Integer.valueOf(7).equals(closed.get("closedModularWindow"))
                        &&getHierarchy(player,"openContainer")==getHierarchy(player,"inventoryContainer")&&Integer.valueOf(1).equals(get(player,"closes")),
                        "已确认机器正规关闭一次，后续只等待客户端回默认");
                hostType.getMethod("cancelTreeContainerClose",String.class).invoke(host,id);
                Object mui2=mui2Type.getConstructor(playerType.getSuperclass()).newInstance(player);
                setHierarchy(player,"openContainer",mui2);
                id=(String)modularRequest.invoke(host,worldKey,episode,"00000000-0000-0000-0000-000000000001",0,mui1Origin);
                tick.invoke(host,event);
                check("REJECTED".equals(((Map<?,?>)status.invoke(host,id)).get("state"))&&getHierarchy(player,"openContainer")==mui2,
                        "同号不同版本不能进入关窗握手");
                id=(String)modularRequest.invoke(host,worldKey,episode,"00000000-0000-0000-0000-000000000001",0,mui2Origin);
                tick.invoke(host,event);
                check("REJECTED".equals(((Map<?,?>)status.invoke(host,id)).get("state"))&&getHierarchy(player,"openContainer")==mui2,
                        "未注册的 MUI2 容器不能关闭");
                Object sync=get(mui2,"sync"),network=loader.loadClass("com.cleanroommc.modularui.network.ModularNetwork").getField("SIDE").get(null);
                network.getClass().getMethod("register",int.class,sync.getClass()).invoke(network,109,sync);
                id=(String)modularRequest.invoke(host,worldKey,episode,"00000000-0000-0000-0000-000000000001",0,originConstructor.newInstance(mui2Type.getName(),7,110));
                tick.invoke(host,event);
                check("REJECTED".equals(((Map<?,?>)status.invoke(host,id)).get("state"))&&getHierarchy(player,"openContainer")==mui2,
                        "MUI2 原版窗口号相同但同步编号不符时拒绝");
                id=(String)modularRequest.invoke(host,worldKey,episode,"00000000-0000-0000-0000-000000000001",0,mui2Origin);
                tick.invoke(host,event);
                check("CONFIRM_ORIGIN".equals(((Map<?,?>)status.invoke(host,id)).get("state"))&&getHierarchy(player,"openContainer")==mui2,
                        "MUI2 原窗必须等待客户端确认");
                check(Boolean.TRUE.equals(confirm.invoke(host,id,mui2Origin)),"确认精确 MUI2 来源");
                tick.invoke(host,event);tick.invoke(host,event);
                closed=(Map<?,?>)status.invoke(host,id);
                check("READY".equals(closed.get("state"))&&mui2Type.getName().equals(closed.get("closedModularType"))
                        &&Integer.valueOf(7).equals(closed.get("closedModularWindow"))&&Integer.valueOf(109).equals(closed.get("closedModularNetwork"))
                        &&Integer.valueOf(2).equals(get(player,"closes"))
                        &&Boolean.TRUE.equals(get(sync,"disposed"))&&getHierarchy(player,"openContainer")==getHierarchy(player,"inventoryContainer"),
                        "MUI2 用独立同步编号正规注销，再回执原版窗口编号，后续不重关");
                hostType.getMethod("cancelTreeContainerClose",String.class).invoke(host,id);
                Method taskRequest=hostType.getDeclaredMethod("requestTreeContainerClose",String.class,String.class,String.class,int.class,originType,boolean.class);
                taskRequest.setAccessible(true);
                startFromContainer(loader,host,player,tick,event,worldKey,episode,taskRequest,confirm,status);
                // 同server重生和换维度完整走真实LoadWorld，再认证原生适配器，保持任务未自动运行。
                Object replacement=playerType.getConstructor(Object.class).newInstance(world);setHierarchy(replacement,"dimension",1);list(manager,"playerEntityList").clear();list(manager,"playerEntityList").add(replacement);tick.invoke(host,event);untilReady(host,tick,event);
                check(get(host,"player")==replacement&&get(host,"runtime")!=original&&!episode.equals(get(host,"episode")),"真实serverTick同UUID新实体/维度完整重绑，不等旧对象回来");
                check(invoke(get(host,"runtime"),"status") instanceof Map<?,?>&&((Map<?,?>)invoke(get(host,"runtime"),"status")).get("taskId")==null,"重绑仅恢复配置入口，未自动创建或续跑任务");
                Object taskFixtureType=loader.loadClass("org.betterautosteve.task.TaskRuntimeLogisticsTest$Fixture");Class<?> fixtureClass=(Class<?>)taskFixtureType;Constructor<?> fixtureConstructor=fixtureClass.getDeclaredConstructor(long.class,int.class);fixtureConstructor.setAccessible(true);Object pendingFixture=fixtureConstructor.newInstance(1L,1);
                Object pendingRuntime=get(pendingFixture,"runtime");Class<?> runtimeClass=loader.loadClass("org.betterautosteve.task.TaskRuntime"),planClass=loader.loadClass("org.betterautosteve.plan.ExecutionPlan"),configClass=loader.loadClass("org.betterautosteve.task.TaskConfiguration"),modeClass=loader.loadClass("org.betterautosteve.plan.ExecutionPlan$Mode");
                Object one=modeClass.getField("ONE_RECIPE").get(null);invoke(pendingRuntime,"startLogistics",new Class<?>[]{planClass,configClass,String.class,String.class,modeClass,java.util.List.class},get(pendingFixture,"plan"),get(pendingFixture,"config"),"server-tick-unknown",get(host,"episode"),one,Collections.singletonList(get(pendingFixture,"edit")));invoke(pendingFixture,"scan");
                Class<?> logisticsTest=loader.loadClass("org.betterautosteve.task.TaskRuntimeLogisticsTest");Method sourceMethod=logisticsTest.getDeclaredMethod("source"),bagMethod=logisticsTest.getDeclaredMethod("bag",int.class);sourceMethod.setAccessible(true);bagMethod.setAccessible(true);Class<?> kindClass=loader.loadClass("org.betterautosteve.task.TaskSession$Kind"),endpointClass=loader.loadClass("org.betterautosteve.task.TaskConfiguration$Endpoint");
                invoke(pendingRuntime,"transfer",new Class<?>[]{kindClass,String.class,long.class,endpointClass,endpointClass},kindClass.getField("TAKE").get(null),"ore",1L,sourceMethod.invoke(null),bagMethod.invoke(null,0));set(host,"runtime",pendingRuntime);
                Object pendingPort=get(pendingFixture,"port");java.util.concurrent.CompletableFuture<?> pendingFuture=(java.util.concurrent.CompletableFuture<?>)get(pendingPort,"pending");String pendingId=(String)((Map<?,?>)invoke(pendingRuntime,"status")).get("pendingActionId");
                invoke(host,"fail",new Class<?>[]{String.class},"temporary protocol issue");tick.invoke(host,event);check("CONTEXT_RECOVERY".equals(get(host,"hostState"))&&Integer.valueOf(0).equals(get(pendingPort,"moves")),"actual serverTick fail期间pending未确认不假READY不派动作");
                pendingFuture.completeExceptionally(new IllegalStateException("disk failure"));untilReady(host,tick,event);
                check(get(host,"runtime")==pendingRuntime&&pendingId.equals(((Map<?,?>)invoke(pendingRuntime,"status")).get("pendingActionId"))&&Integer.valueOf(0).equals(get(pendingPort,"moves")),"actual fail文件异常后入口恢复，保原unknown Runtime且零重发");
                Object nextServer=serverType.getConstructor().newInstance();Object nextManager=serverType.getField("manager").get(nextServer);list(nextManager,"playerEntityList").add(replacement);serverType.getField("current").set(null,nextServer);
                final Throwable[] threadFailure={null};Thread nextThread=new Thread(()->{try{
                    tick.invoke(host,event);check(get(host,"server")==server,"旧server未停时新owner不能夺取原Runtime");
                    serverType.getField("stopped").setBoolean(server,true);untilReady(host,tick,event);
                    check(get(host,"server")==nextServer&&get(host,"runtime")!=pendingRuntime&&get(host,"retiredContext")!=null,"old stopped后新owner重建，同时有界保留未持久旧Runtime事实");
                    check(((Map<?,?>)invoke(get(host,"runtime"),"status")).get("taskId")==null,"新owner不继承未知任务或自动许可");
                }catch(Throwable failure){threadFailure[0]=failure;}},"actual-new-server-owner");nextThread.start();nextThread.join(4000);if(threadFailure[0]!=null){throw new AssertionError(threadFailure[0]);}check(!nextThread.isAlive(),"actual新owner生命周期有界完成");
            }finally{((AutoCloseable)host).close();serverType.getField("current").set(null,null);}
        }
    }
    private static void startFromContainer(ClassLoader loader,Object host,Object server,Method tick,Object event,String world,
            String episode,Method request,Method confirm,Method status)throws Exception {
        Class<?> handoffType=loader.loadClass("org.betterautosteve.client.ConfigurationContainerHandoff");
        Class<?> gui=loader.loadClass("net.minecraft.client.gui.inventory.GuiContainer");
        Method origin=handoffType.getDeclaredMethod("modularOrigin",Object.class);origin.setAccessible(true);
        for(String name:new String[]{"net.minecraft.inventory.ContainerChest","net.minecraft.inventory.ContainerFurnace","example.Machine"}){
            Class<?> type=loader.loadClass(name);
            Object mc=loader.loadClass("net.minecraft.client.Minecraft").getConstructor().newInstance(),player=get(mc,"thePlayer");
            Object tree=loader.loadClass("codechicken.nei.bookmark.tree.GuiCraftingTree").getConstructor().newInstance();
            Object previous=gui.getConstructor().newInstance(),container=type.getConstructor().newInstance();
            setHierarchy(container,"windowId",9);set(previous,"inventorySlots",container);
            Object detail=loader.loadClass("codechicken.nei.recipe.GuiCraftingRecipe").getConstructor().newInstance();
            setHierarchy(detail,"inventorySlots",loader.loadClass("codechicken.nei.util.EmptyContainer").getConstructor().newInstance());
            set(detail,"prevGui",previous);set(tree,"prevGui",detail);set(mc,"currentScreen",tree);
            setHierarchy(player,"openContainer",get(tree,"inventorySlots"));
            Class<?> tracker=loader.loadClass("org.betterautosteve.client.TreeWindowTransactions");
            Constructor<?> constructor=tracker.getDeclaredConstructor();constructor.setAccessible(true);
            Object transactions=constructor.newInstance();
            Method forTask=handoffType.getDeclaredMethod("forEntry",Object.class,tracker);forTask.setAccessible(true);
            Object handoff=forTask.invoke(null,mc,transactions);
            Object found=origin.invoke(handoff,tree);
            check(found!=null&&Integer.valueOf(9).equals(get(found,"windowId"))&&name.equals(get(found,"type")),
                    "原树须绑定实际来源容器及窗口号 "+name);
            Object other=type.getConstructor().newInstance();setHierarchy(other,"windowId",9);set(previous,"inventorySlots",other);
            try{origin.invoke(handoff,tree);throw new AssertionError("同号替换不应取得许可");}
            catch(InvocationTargetException expected){check(expected.getCause() instanceof IllegalStateException,"同号不同父容器不能关闭");}
            set(previous,"inventorySlots",container);
            for(Object page:new Object[]{tree,detail,previous}){
                setHierarchy(page,"dragSplitting",true);
                try{origin.invoke(handoff,tree);throw new AssertionError("拖拽时不能关闭");}
                catch(InvocationTargetException expected){check(expected.getCause() instanceof IllegalStateException,"任一层拖拽均拒绝");}
                setHierarchy(page,"dragSplitting",false);
            }
            Object bag=getHierarchy(player,"inventory");setHierarchy(bag,"itemStack",new Object());
            try{origin.invoke(handoff,tree);throw new AssertionError("客户端持物时不能关闭");}
            catch(InvocationTargetException expected){check(getHierarchy(bag,"itemStack")!=null&&get(mc,"currentScreen")==tree,"保留光标物品和当前树");}
            setHierarchy(bag,"itemStack",null);
            String cfg=(String)request.invoke(host,world,episode,"00000000-0000-0000-0000-000000000001",0,found,false);
            tick.invoke(host,event);
            check("READY".equals(((Map<?,?>)status.invoke(host,cfg)).get("state"))
                    &&getHierarchy(server,"openContainer")==getHierarchy(server,"inventoryContainer"),"普通父窗口已关闭时不重关、不阻止配置");
            host.getClass().getMethod("cancelTreeContainerClose",String.class).invoke(host,cfg);
            Object nativeContainer=type.getConstructor().newInstance();setHierarchy(server,"openContainer",nativeContainer);
            setHierarchy(nativeContainer,"windowId",9);
            for(boolean pending:new boolean[]{true,false}){
                setHierarchy(nativeContainer,"pending",pending);
                cfg=(String)request.invoke(host,world,episode,"00000000-0000-0000-0000-000000000001",0,found,false);
                tick.invoke(host,event);
                check((pending?"REJECTED":"CONFIRM_ORIGIN").equals(((Map<?,?>)status.invoke(host,cfg)).get("state")),
                        "配置与启动同样确认真实原窗和待确认交易");
                host.getClass().getMethod("cancelTreeContainerClose",String.class).invoke(host,cfg);
            }
            int before=(Integer)get(server,"closes");
            String unknown=(String)request.invoke(host,world,episode,"00000000-0000-0000-0000-000000000001",0,null,true);
            tick.invoke(host,event);
            check("REJECTED".equals(((Map<?,?>)status.invoke(host,unknown)).get("state"))&&(Integer)get(server,"closes")==before,
                    "来源未知时不能以默认容器名义关闭原箱或机器");
            setHierarchy(nativeContainer,"windowId",9);
            String expired=(String)request.invoke(host,world,episode,"00000000-0000-0000-0000-000000000001",0,found,true);
            tick.invoke(host,event);
            set(get(host,"treeClose"),"created",System.nanoTime()-6000000000L);
            check(Boolean.FALSE.equals(confirm.invoke(host,expired,found)),"过期回调不能确认关闭");
            tick.invoke(host,event);
            check("REJECTED".equals(((Map<?,?>)status.invoke(host,expired)).get("state"))&&(Integer)get(server,"closes")==before,
                    "过期许可未关闭原容器");
            String cancelled=(String)request.invoke(host,world,episode,"00000000-0000-0000-0000-000000000001",0,found,true);
            tick.invoke(host,event);host.getClass().getMethod("cancelTreeContainerClose",String.class).invoke(host,cancelled);
            check(Boolean.FALSE.equals(confirm.invoke(host,cancelled,found)),"撤销请求后迟到确认无效");
            for(int change=0;change<4;change++){
                setHierarchy(nativeContainer,"windowId",change==0?8:9);setHierarchy(nativeContainer,"pending",change==1);
                String id=(String)request.invoke(host,world,episode,"00000000-0000-0000-0000-000000000001",0,found,true);
                tick.invoke(host,event);
                if(change<2){
                    check("REJECTED".equals(((Map<?,?>)status.invoke(host,id)).get("state"))&&(Integer)get(server,"closes")==before,
                            "同类不同窗口号或未完成事务不能关闭");continue;
                }
                check("CONFIRM_ORIGIN".equals(((Map<?,?>)status.invoke(host,id)).get("state"))&&
                        Boolean.TRUE.equals(confirm.invoke(host,id,origin.invoke(handoff,tree))),"只确认本次原树关联窗口");
                if(change==2){
                    setHierarchy(server,"openContainer",type.getConstructor().newInstance());tick.invoke(host,event);
                    check("REJECTED".equals(((Map<?,?>)status.invoke(host,id)).get("state"))&&(Integer)get(server,"closes")==before,
                            "服务端对象替换后不关闭");setHierarchy(server,"openContainer",nativeContainer);continue;
                }
                tick.invoke(host,event);tick.invoke(host,event);
                Map<?,?> result=(Map<?,?>)status.invoke(host,id);
                check("READY".equals(result.get("state"))&&(Integer)get(server,"closes")==before+1
                        &&getHierarchy(server,"openContainer")==getHierarchy(server,"inventoryContainer"),"恢复默认后仍保留本次许可且只关闭一次");
                Method receipt=handoffType.getDeclaredMethod("closedModularWindow",Map.class);receipt.setAccessible(true);
                Method close=handoffType.getDeclaredMethod("close",Object.class,found.getClass());close.setAccessible(true);
                Object ticket=close.invoke(handoff,tree,receipt.invoke(null,result));
                check(Boolean.TRUE.equals(handoffType.getMethod("valid",ticket.getClass()).invoke(handoff,ticket))
                        &&Integer.valueOf(1).equals(get(player,"localCloses"))&&get(mc,"currentScreen")==null,
                        "服务端已关闭时本地只关闭占位一次");
                Method revoke=host.getClass().getDeclaredMethod("revokeTreeContainerClose",String.class);revoke.setAccessible(true);
                check(Boolean.TRUE.equals(revoke.invoke(host,id)),"服务端已关后取消仍须清理失效父页");
                Method detach=handoffType.getDeclaredMethod("detachTaskParent",Object.class);detach.setAccessible(true);
                set(tree,"prevGui",previous);detach.invoke(handoff,tree);
                check(get(tree,"prevGui")==previous,"不清理另一个界面的新返回目标");
                set(tree,"prevGui",detail);detach.invoke(handoff,tree);
                check(get(tree,"prevGui")==null,"任务报告返回原树不得重新打开失效容器");
                host.getClass().getMethod("cancelTreeContainerClose",String.class).invoke(host,id);
                set(mc,"currentScreen",tree);setHierarchy(player,"openContainer",get(tree,"inventorySlots"));
                handoff=forTask.invoke(null,mc,transactions);
                check(origin.invoke(handoff,tree)==null,"没有父页时仍允许从玩家默认容器进入");
                String fromBag=(String)request.invoke(host,world,episode,"00000000-0000-0000-0000-000000000001",0,null,true);
                tick.invoke(host,event);
                check("READY".equals(((Map<?,?>)status.invoke(host,fromBag)).get("state")),"默认容器无须关闭实体窗口");
                close.invoke(handoff,tree,null);
                check(Integer.valueOf(2).equals(get(player,"localCloses"))&&(Integer)get(server,"closes")==before+1,
                        "默认背包只关闭客户端树，不发送额外关闭包");
                host.getClass().getMethod("cancelTreeContainerClose",String.class).invoke(host,fromBag);
            }
        }
    }
    public static final class SyncHandler {public Object playerEntity;}
    private static void checkServerSync(ClassLoader loader,Object player)throws Exception {
        Class<?> type=loader.loadClass("org.betterautosteve.network.TreeInventorySync");
        Method sync=type.getDeclaredMethod("synchronize",Object.class,Object.class,int.class);sync.setAccessible(true);
        SyncHandler handler=new SyncHandler();handler.playerEntity=player;
        set(player,"playerNetServerHandler",handler);
        Object bag=getHierarchy(player,"inventoryContainer"),cursor=getHierarchy(player,"inventory");
        check(Boolean.FALSE.equals(sync.invoke(null,handler,player,1)),"跨维度请求不重同步");
        check(Boolean.FALSE.equals(sync.invoke(null,new SyncHandler(),player,0)),"其它连接不能使用旧请求");
        setHierarchy(player,"openContainer",new Object());
        check(Boolean.FALSE.equals(sync.invoke(null,handler,player,0)),"非默认窗口禁止背包同步");
        setHierarchy(player,"openContainer",bag);
        setHierarchy(bag,"pending",true);
        check(Boolean.FALSE.equals(sync.invoke(null,handler,player,0)),"未处理的原生拒绝不允许同步");
        setHierarchy(bag,"pending",false);
        setHierarchy(bag,"dragEvent",1);
        check(Boolean.FALSE.equals(sync.invoke(null,handler,player,0)),"服务端拖动中不允许同步");
        setHierarchy(bag,"dragEvent",0);
        set(cursor,"itemStack",new Object());
        check(Boolean.FALSE.equals(sync.invoke(null,handler,player,0)),"服务端光标持物不允许同步");
        set(cursor,"itemStack",null);
        check(Integer.valueOf(0).equals(get(player,"syncs"))&&Boolean.TRUE.equals(sync.invoke(null,handler,player,0))
                &&Integer.valueOf(1).equals(get(player,"syncs"))&&Integer.valueOf(0).equals(get(player,"closes")),
                "只对本人默认容器同步一次，未关窗");
    }
    private static int embeddedTreeEntry()throws Exception {
        int before=checks;
        ClassLoader loader=TaskHostWorldLifecycleTest.class.getClassLoader();
        for(String source:new String[]{"chest","closed","inventory","mui2"}){
            EmbeddedChannel channel=new EmbeddedChannel(new ChannelDuplexHandler());
            try{
                channel.pipeline().addFirst("packet_handler",new ChannelDuplexHandler());
                Object mc=loader.loadClass("net.minecraft.client.Minecraft").getConstructor().newInstance(),player=get(mc,"thePlayer");
                set(mc,"field_150746_k",channel);
                TreeWindowTransactions.attach(mc);
                TreeWindowTransactions transactions=TreeWindowTransactions.current(mc);
                TreeWindowTransactions.attach(mc);
                check(transactions==TreeWindowTransactions.current(mc),"同一连接只添加一个回执监听器");
                Object parent,container,network=null;
                if("mui2".equals(source)){
                    Class<?> type=loader.loadClass("com.cleanroommc.modularui.screen.ModularContainer");
                    container=type.getConstructor(player.getClass().getSuperclass(),boolean.class).newInstance(player,true);
                    parent=loader.loadClass("com.cleanroommc.modularui.screen.GuiContainerWrapper").getConstructor(type).newInstance(container);
                    network=loader.loadClass("com.cleanroommc.modularui.network.ModularNetwork").getField("CLIENT").get(null);
                    Object sync=get(container,"sync");network.getClass().getMethod("register",int.class,sync.getClass()).invoke(network,109,sync);
                }else{
                    parent=loader.loadClass("net.minecraft.client.gui.inventory.GuiContainer").getConstructor().newInstance();
                    container="inventory".equals(source)?getHierarchy(player,"inventoryContainer")
                            :loader.loadClass("net.minecraft.inventory.ContainerChest").getConstructor().newInstance();
                    set(parent,"inventorySlots",container);
                }
                set(mc,"currentScreen",parent);setHierarchy(player,"openContainer",container);
                if("inventory".equals(source)){
                    transactions.click(0,(short)23);
                    inbound(channel,loader,"S07PacketRespawn");
                    rejectTree(mc,parent,transactions,"重生后旧点击尚未完成同步");
                    check(ConfigurationContainerHandoff.idleInventory(player,parent)==container,"原生背包可核验");
                    set(parent,"dragSplitting",true);
                    check(ConfigurationContainerHandoff.idleInventory(player,parent)==null,"本地正在拖拽不能重同步");
                    set(parent,"dragSplitting",false);
                    long token=transactions.recover(container,(short)0);
                    Object sync=loader.loadClass("net.minecraft.network.play.server.S30PacketWindowItems").getConstructor().newInstance();
                    set(sync,"window",0);
                    check(channel.writeInbound(sync)&&channel.readInbound()==sync,"S30 原样交给游戏");
                    rejectTree(mc,parent,transactions,"仅收到 S30 不代表当前点击已结束");
                    TreeWindowTransactions.received(mc,token);
                    rejectTree(mc,parent,transactions,"网络回调后仍须客户端 END 核对");
                    check(transactions.recover(container,(short)0)==0&&!transactions.recovering(),"当前背包已同步，自动恢复原树");
                }
                if("chest".equals(source)||"closed".equals(source)){
                    inbound(channel,loader,"S2DPacketOpenWindow");
                    Object cursor=getHierarchy(player,"inventory");set(cursor,"itemStack",new Object());
                    rejectTree(mc,parent,transactions,"光标持物");set(cursor,"itemStack",null);
                    set(parent,"dragSplitting",true);rejectTree(mc,parent,transactions,"正在拖放");set(parent,"dragSplitting",false);
                    Object click=loader.loadClass("net.minecraft.network.play.client.C0EPacketClickWindow").getConstructor().newInstance();
                    setHierarchy(container,"transactionID",(short)17);
                    check(channel.writeOutbound(click)&&channel.readOutbound()==click,"C0E 原样转交");
                    rejectTree(mc,parent,transactions,"C0E 尚无回执");
                    inbound(channel,loader,"S32PacketConfirmTransaction");
                }
                if(network!=null){
                    Object screen=get(parent,"screen");set(screen,"dragging",true);
                    rejectTree(mc,parent,transactions,"MUI2 控件拖动");set(screen,"dragging",false);
                }
                ConfigurationContainerHandoff.beforeTree(mc,parent,transactions);
                Object tree=loader.loadClass("codechicken.nei.bookmark.tree.GuiCraftingTree").getConstructor().newInstance();
                ConfigurationContainerHandoff.rememberTree(mc,tree,transactions);
                set(tree,"prevGui",parent);set(mc,"currentScreen",tree);setHierarchy(player,"openContainer",get(tree,"inventorySlots"));
                if("closed".equals(source)){
                    inbound(channel,loader,"S2EPacketCloseWindow");
                    inbound(channel,loader,"S30PacketWindowItems");
                }
                ConfigurationContainerHandoff handoff=ConfigurationContainerHandoff.forEntry(mc,transactions);
                handoff.modularOrigin(tree);
                Map<String,Object> permit=Collections.singletonMap("state","CLIENT_CLOSE");
                ConfigurationContainerHandoff.Ticket ticket=handoff.closeEntry(tree,permit,true);
                check(handoff.valid(ticket)&&getHierarchy(player,"openContainer")==getHierarchy(player,"inventoryContainer")
                        &&get(mc,"currentScreen")==null&&Integer.valueOf(1).equals(get(player,"localCloses")),"只归还一次 NEI 占位 "+source);
                try{handoff.closeEntry(tree,permit,true);throw new AssertionError("同一票据不可重发关闭");}
                catch(IllegalStateException expected){checks++;}
                if("chest".equals(source)){
                    Object packet=channel.readOutbound();
                    check(packet!=null&&packet.getClass().getName().equals("net.minecraft.network.play.client.C0DPacketCloseWindow")
                            &&Integer.valueOf(9).equals(get(packet,"field_149556_a")),"C0D 只发送真实箱子编号 9");
                }
                if(network!=null){
                    check(Integer.valueOf(1).equals(get(network,"sent"))&&Boolean.TRUE.equals(get(get(container,"sync"),"disposed")),
                            "联机 MUI2 只发送一次原生注销");
                }
                check(channel.readOutbound()==null&&channel.readInbound()==null,"不重复关窗，不发送占位编号 0 "+source);
                inbound(channel,loader,"S2DPacketOpenWindow");
                check(!handoff.valid(ticket),"关窗后新窗口到达使旧票据失效 "+source);
            }finally{channel.finish();}
        }
        return checks-before;
    }
    private static void inbound(EmbeddedChannel channel,ClassLoader loader,String name)throws Exception {
        Object packet=loader.loadClass("net.minecraft.network.play.server."+name).getConstructor().newInstance();
        check(channel.writeInbound(packet)&&channel.readInbound()==packet,name+" 原样转交");
    }
    private static void rejectTree(Object mc,Object parent,TreeWindowTransactions transactions,String reason)throws Exception {
        try{ConfigurationContainerHandoff.beforeTree(mc,parent,transactions);throw new AssertionError(reason+" 必须阻止切换");}
        catch(IllegalStateException expected){check(get(mc,"currentScreen")==parent,reason+" 保留原窗口");}
    }
    private static void actualClientMui2(ClassLoader loader)throws Exception {
        Class<?> mcType=loader.loadClass("net.minecraft.client.Minecraft"),handoffType=loader.loadClass("org.betterautosteve.client.ConfigurationContainerHandoff");
        Class<?> containerType=loader.loadClass("com.cleanroommc.modularui.screen.ModularContainer");
        Object mc=mcType.getConstructor().newInstance(),player=get(mc,"thePlayer");
        Constructor<?> containerConstructor=containerType.getConstructor(player.getClass().getSuperclass(),boolean.class);
        Object machine=containerConstructor.newInstance(player,true),sync=get(machine,"sync");
        Object wrapper=loader.loadClass("com.cleanroommc.modularui.screen.GuiContainerWrapper").getConstructor(containerType).newInstance(machine);
        Object tree=loader.loadClass("codechicken.nei.bookmark.tree.GuiCraftingTree").getConstructor().newInstance();
        set(tree,"prevGui",wrapper);set(mc,"currentScreen",tree);setHierarchy(player,"openContainer",get(tree,"inventorySlots"));
        Object network=loader.loadClass("com.cleanroommc.modularui.network.ModularNetwork").getField("CLIENT").get(null);
        Method register=network.getClass().getMethod("register",int.class,sync.getClass());
        register.invoke(network,109,sync);
        Object handoff=handoffType.getConstructor(Object.class).newInstance(mc);
        Method origin=handoffType.getDeclaredMethod("modularOrigin",Object.class);origin.setAccessible(true);
        Object found=origin.invoke(handoff,tree);
        check(Integer.valueOf(7).equals(get(found,"windowId"))&&Integer.valueOf(109).equals(get(found,"networkId")),
                "客户端用原 NEI 来源识别 MUI2 原版窗口号和同步编号");
        Method close=handoffType.getDeclaredMethod("close",Object.class,found.getClass());close.setAccessible(true);
        Object extraSync=get(containerConstructor.newInstance(player,true),"sync");register.invoke(network,110,extraSync);
        try{close.invoke(handoff,tree,found);throw new AssertionError("不能触发其它 MUI2 会话的关闭");}
        catch(InvocationTargetException expected){check(expected.getCause() instanceof IllegalStateException
                &&get(mc,"currentScreen")==tree&&!Boolean.TRUE.equals(get(sync,"disposed")),"其它会话存在时不关闭树或原窗口");}
        ((Map<?,?>)get(network,"activeScreens")).remove(110);((Map<?,?>)get(network,"inverseActiveScreens")).remove(extraSync);
        Object ticket=close.invoke(handoff,tree,found);
        check(Boolean.TRUE.equals(handoffType.getMethod("valid",ticket.getClass()).invoke(handoff,ticket))
                &&Boolean.TRUE.equals(get(sync,"disposed"))&&Integer.valueOf(1).equals(get(player,"localCloses"))&&Integer.valueOf(0).equals(get(network,"sent")),
                "MUI2 客户端原生注销与树占位关闭只执行一次，且不发送关闭包");
    }
    private static void untilReady(Object host,Method tick,cpw.mods.fml.common.gameevent.TickEvent.ServerTickEvent event)throws Exception {long deadline=System.nanoTime()+3000000000L;do{tick.invoke(host,event);if("READY".equals(get(host,"hostState"))){return;}Thread.yield();}while(System.nanoTime()<deadline);throw new AssertionError("serverTick未恢复READY："+get(host,"hostState")+"："+get(host,"hostError"));}
    @SuppressWarnings("unchecked") private static java.util.List<Object> list(Object target,String name)throws Exception{return (java.util.List<Object>)getHierarchy(target,name);}
    private static Object getHierarchy(Object target,String name)throws Exception{for(Class<?> type=target.getClass();type!=null;type=type.getSuperclass()){try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field.get(target);}catch(NoSuchFieldException missing){/* 查父类。 */}}throw new NoSuchFieldException(name);}
    private static void setHierarchy(Object target,String name,Object value)throws Exception{for(Class<?> type=target.getClass();type!=null;type=type.getSuperclass()){try{Field field=type.getDeclaredField(name);field.setAccessible(true);field.set(target,value);return;}catch(NoSuchFieldException missing){/* 查父类。 */}}throw new NoSuchFieldException(name);}
    private static void replacementCommitsOnlyValidatedFiles()throws Exception {
        try(Fixture f=new Fixture()){
            Object original=get(f.host,"runtime");String oldEpisode=(String)get(f.host,"episode");invoke(f.host,"invalidate");check(((TaskRuntime)original).serviceContextRecovery(),"替换前收妥原上下文文件确认");
            Path isolated=(Path)get(f.host,"instance");Path save=Files.createDirectories(isolated.resolve("saves/WalkingCurrent"));org.betterautosteve.task.StableWorldIdentity.loadOrCreate(save);
            Class<?> loaderType=Class.forName("org.betterautosteve.client.TaskRuntimeHost$LoadWorld");Constructor<?> loader=loaderType.getDeclaredConstructor(Path.class,Path.class);loader.setAccessible(true);
            Object verified=invoke(loader.newInstance(save,isolated),"call");set(f.host,"ready",verified);
            Player next=new Player(new World(save));next.dimension=1;
            check(!invokeBoolean(f.host,"replaceLiveContext",f.server,next,next.worldObj)&&get(f.host,"runtime")==original,"同UUID维度切换先真实LoadWorld文件核验，未完成不换Runtime");
            Future<?> loading=(Future<?>)get(f.host,"loading");Object loaded=loading.get(2,TimeUnit.SECONDS);ThreadPoolExecutor executor=(ThreadPoolExecutor)get(f.host,"files");long idleDeadline=System.nanoTime()+1000000000L;while(executor.getActiveCount()!=0&&System.nanoTime()<idleDeadline){Thread.yield();}
            check(((Path)get(loaded,"save")).equals(save.toRealPath())&&get(verified,"worldKey").equals(get(loaded,"worldKey")),"新上下文文件来自真实save handler路径，世界身份重读一致");
            try{invokeBoolean(f.host,"replaceLiveContext",f.server,next,next.worldObj);throw new AssertionError("离线环境没有原生Minecraft玩家类");}catch(ClassNotFoundException expected){checks++;}
            check(get(f.host,"runtime")==original&&get(f.host,"player")==f.player,"原生适配认证失败不能丢原内存任务或假READY");
            Class<?> access=Class.forName("org.betterautosteve.inventory.NearbyInventoryAdapter$Access");Object proxy=java.lang.reflect.Proxy.newProxyInstance(access.getClassLoader(),new Class<?>[]{access},(object,method,values)->{throw new AssertionError("重建上下文不能提前读取或搬运库存");});
            Constructor<?> inventory=org.betterautosteve.inventory.NearbyInventoryAdapter.class.getDeclaredConstructor(access,String.class);inventory.setAccessible(true);Object adapter=inventory.newInstance(proxy,"world");
            Class<?> benchAccess=Class.forName("org.betterautosteve.inventory.WorkbenchAdapter$Access");Object benchProxy=java.lang.reflect.Proxy.newProxyInstance(benchAccess.getClassLoader(),new Class<?>[]{benchAccess},(object,method,values)->{throw new AssertionError("重建上下文不能加工");});
            Constructor<?> workbench=org.betterautosteve.inventory.WorkbenchAdapter.class.getDeclaredConstructor(benchAccess,String.class);workbench.setAccessible(true);Object bench=workbench.newInstance(benchProxy,"world");
            Class<?>[] signature={Object.class,Object.class,f.ready.getClass(),org.betterautosteve.inventory.NearbyInventoryAdapter.class,org.betterautosteve.inventory.WorkbenchAdapter.class};
            // 世界文件的读回在正式replaceLiveContext中完成；此处只隔离安装边界，不用伪造Minecraft类。
            invoke(f.host,"installReplacementContext",signature,next,next.worldObj,loaded,adapter,bench);
            TaskRuntime fresh=(TaskRuntime)get(f.host,"runtime");
            check(fresh!=original&&get(f.host,"player")==next&&get(f.host,"world")==next.worldObj,"同server重生/维度改变可原处换新owner上下文，无需旧实体回来");
            check(!oldEpisode.equals(get(f.host,"episode"))&&fresh.status().get("taskId")==null&&"READY".equals(get(f.host,"hostState")),"新episode只恢复入口，旧WAL仍由真实LoadWorld提供持久任务，不自动续跑");
            check("".equals(get(f.host,"hostError"))&&"".equals(get(f.host,"commandError")),"成功恢复不把成功文案留作错误原因");
            check(new String(Files.readAllBytes(f.wal),java.nio.charset.StandardCharsets.UTF_8).equals("unknown pending preserved"),"就地重绑不改旧WAL");
        }
    }
    private static void pendingTaskSurvives()throws Exception {
        Class<?> type=Class.forName("org.betterautosteve.task.TaskRuntimeLogisticsTest$Fixture");Constructor<?> constructor=type.getDeclaredConstructor(long.class,int.class);constructor.setAccessible(true);Object fixture=constructor.newInstance(1L,1);
        TaskRuntime runtime=(TaskRuntime)get(fixture,"runtime");ExecutionPlan plan=(ExecutionPlan)get(fixture,"plan");TaskConfiguration config=(TaskConfiguration)get(fixture,"config");
        runtime.startLogistics(plan,config,"unknown-live-task","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.singletonList((MachineInputConfiguration)get(fixture,"edit")));invoke(fixture,"scan");
        Class<?> test=Class.forName("org.betterautosteve.task.TaskRuntimeLogisticsTest");Method source=test.getDeclaredMethod("source");source.setAccessible(true);Method bag=test.getDeclaredMethod("bag",int.class);bag.setAccessible(true);
        runtime.transfer(TaskSession.Kind.TAKE,"ore",1,(TaskConfiguration.Endpoint)source.invoke(null),(TaskConfiguration.Endpoint)bag.invoke(null,0));
        Object port=get(fixture,"port");java.util.concurrent.CompletableFuture<?> future=(java.util.concurrent.CompletableFuture<?>)get(port,"pending");TaskRuntimeStore.Envelope saved=(TaskRuntimeStore.Envelope)get(port,"last");
        try(Fixture f=new Fixture()){
            set(f.host,"runtime",runtime);set(f.ready,"saved",saved);TaskRuntimeStore.write(f.wal,saved);byte[] original=Files.readAllBytes(f.wal);String pending=(String)runtime.status().get("pendingActionId");
            String queued=f.host.enqueuePause();check(queued!=null,"故障前普通命令在队列");invoke(f.host,"invalidate");
            check(get(f.host,"runtime")==runtime&&get(f.ready,"saved")==saved&&pending.equals(runtime.status().get("pendingActionId")),"原处故障保同Runtime、真实pending及原持久Envelope");
            check(!invokeBoolean(f.host,"recoverLiveContext",f.server,f.player,f.player.worldObj),"pending文件未确认前入口恢复也等原文件，不新派动作");
            future.complete(null);check(invokeBoolean(f.host,"recoverLiveContext",f.server,f.player,f.player.worldObj),"原文件确认后入口自动恢复，无需标题或重启");
            check(runtime.phase()==TaskRuntime.Phase.PAUSED&&pending.equals(runtime.status().get("pendingActionId"))&&Integer.valueOf(0).equals(get(port,"moves")),"未知动作保留且零重发，任务保持暂停");
            check(Arrays.equals(original,Files.readAllBytes(f.wal))&&queued.equals(get(f.host,"completedCommandId")),"原WAL不修改、旧队列命令取消确认，不能自动续跑");
            try{runtime.recheckConfiguredTask("world");throw new AssertionError("unknown开始不应通过");}catch(IllegalStateException expected){checks++;}
            f.host.stopForMissingFeedback();invoke(f.host,"invalidate");check(!invokeBoolean(f.host,"recoverLiveContext",f.server,f.player,f.player.worldObj),"HUD失败未实际draw成功前门不解除");f.host.confirmFeedbackAvailable();
            check(invokeBoolean(f.host,"recoverLiveContext",f.server,f.player,f.player.worldObj)&&runtime.phase()==TaskRuntime.Phase.PAUSED,"真实反馈成功证据只恢复入口，不恢复未知任务");
        }
    }
    private static final class Fixture implements AutoCloseable {
        final Path wal;final TaskRuntimeHost host;final Server server=new Server();final Player player=new Player();final Object ready;
        Fixture()throws Exception{
            Path instance=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/host-world-lifecycle")),"test-instance-").toRealPath();Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
            wal=instance.resolve("old-task-wal.json");Files.write(wal,"unknown pending preserved".getBytes(java.nio.charset.StandardCharsets.UTF_8));host=new TaskRuntimeHost(instance);
            set(host,"owner",Thread.currentThread());set(host,"runtime",invoke(host,"createRuntime"));set(host,"server",server);set(host,"player",player);set(host,"world",player.worldObj);set(host,"episode","episode");set(host,"publishedEpisode","episode");set(host,"hostState","READY");
            Class<?> type=Class.forName("org.betterautosteve.client.TaskRuntimeHost$WorldFiles");Constructor<?> constructor=type.getDeclaredConstructor(Path.class,String.class);constructor.setAccessible(true);ready=constructor.newInstance(instance,"world");set(host,"ready",ready);
            Map<String,Object> state=new LinkedHashMap<String,Object>();state.put("hostState","READY");state.put("episode","episode");state.put("worldKey","world");set(host,"published",Collections.unmodifiableMap(state));
        }
        public void close(){host.close();}
    }
    public static final class Server {boolean stopped;public boolean isServerStopped(){return stopped;}}
    public static final class Container {public int dragEvent;public final java.util.Set<Object> dragSlots=new java.util.HashSet<Object>();}
    public static final class Inventory {public Object itemStack;}
    public static final class World {final Path save;World(Path save){this.save=save;}public SaveHandler getSaveHandler(){return new SaveHandler(save);}}
    public static final class SaveHandler {final Path save;SaveHandler(Path save){this.save=save;}public java.io.File getWorldDirectory(){return save.toFile();}}
    public static final class Player {public final Object worldObj;public Player(){worldObj=new Object();}public Player(Object world){worldObj=world;}public final Container inventoryContainer=new Container();public Object openContainer=inventoryContainer;public final Inventory inventory=new Inventory();public int dimension;public UUID getUniqueID(){return UUID.fromString("00000000-0000-0000-0000-000000000001");}}
    private static boolean invokeBoolean(Object target,String method,Object...args)throws Exception{Class<?>[] types=new Class<?>[args.length];Arrays.fill(types,Object.class);return (Boolean)invoke(target,method,types,args);}
    private static Object invoke(Object target,String name)throws Exception{return invoke(target,name,new Class<?>[0]);}
    private static Object invoke(Object target,String name,Class<?>[] types,Object...args)throws Exception{Method method=target.getClass().getDeclaredMethod(name,types);method.setAccessible(true);try{return method.invoke(target,args);}catch(InvocationTargetException error){Throwable cause=error.getCause();if(cause instanceof Exception){throw (Exception)cause;}if(cause instanceof Error){throw (Error)cause;}throw error;}}
    private static Object get(Object target,String name)throws Exception{Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);}
    private static void set(Object target,String name,Object value)throws Exception{Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
