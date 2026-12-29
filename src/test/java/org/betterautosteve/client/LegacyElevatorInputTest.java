package org.betterautosteve.client;


import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;

/** 按精确Controlling修饰键判据与OpenMods legacy双phase顺序核生产反射，不伪造传送确认。 */
public final class LegacyElevatorInputTest {
    private static int checks;
    private LegacyElevatorInputTest(){ }
    public static void main(String[] args)throws Exception {
        Path root=Files.createTempDirectory(Paths.get("build"),"legacy-elevator-native-");
        try(URLClassLoader loader=fixture(root)){
            nativeInput(loader);configurationInput(loader);
            for(String condition:new String[]{"normal","stop","revoked","contextRevoked","escape","failed","unfocused","player","world","screen","binding","injected","modified"}){
                hostEndOrder(loader,root,condition);
            }
        }finally{setStatic(TaskRunInputLock.class,"ownedScreen",null);}
        System.out.println("LegacyElevatorInputTest: "+checks+" checks passed");
    }
    private static void nativeInput(ClassLoader loader)throws Exception {
        Object env=environment(loader),input=get(get(env,"thePlayer"),"movementInput"),settings=get(env,"gameSettings"),binding=get(settings,"keyBindSneak");
        BoundedWalkingNavigator.Access access=adapter(env);
        access.elevator(-1);
        check(Boolean.TRUE.equals(get(binding,"pressed"))&&!((Boolean)binding.getClass().getMethod("getIsKeyPressed").invoke(binding)),
                "旧写pressed=true仍被精确Shift物理态判据过滤，原生读取为false");
        access.prepareElevatorInput();
        check(Boolean.TRUE.equals(get(input,"sneak")),"生产适配器向原生legacy消费点提供一次真实潜行输入");
        access.elevator(0);
        check(Boolean.FALSE.equals(get(input,"sneak"))&&Boolean.FALSE.equals(get(binding,"pressed")),"释放同时归还按键及自有MovementInput");
        access.elevator(-1);access.prepareElevatorInput();
        Object exactField=get(access,"legacyInputField");
        set(access,"legacyInputField",WrongInput.class.getField("sneak"));
        boolean failed=false;
        try{access.elevator(0);}catch(ReflectiveOperationException expected){failed=true;}
        check(failed&&Boolean.TRUE.equals(get(access,"legacyInputOwned")),"输入字段释放失败保持责任，不能误报已归还");
        set(access,"legacyInputField",exactField);access.elevator(0);
        check(Boolean.FALSE.equals(get(input,"sneak"))&&!((Boolean)get(access,"legacyInputOwned")),"释放失败后只补释放，不补发按下");
        set(input,"sneak",true);access.elevator(-1);access.prepareElevatorInput();access.elevator(0);
        check(Boolean.TRUE.equals(get(input,"sneak")),"原值true不取得所有权，也不覆盖其它输入");set(input,"sneak",false);
        access.elevator(1);set(input,"jump",true);access.prepareElevatorInput();
        set(input,"jump",false);access.elevator(0);
        check(Boolean.FALSE.equals(get(input,"jump")),"普通跳跃被原生消费后绝不恢复旧true而重复触发");
    }
    private static void configurationInput(ClassLoader loader)throws Exception {
        Object env=environment(loader),input=get(get(env,"thePlayer"),"movementInput");
        BoundedWalkingNavigator.Access access=adapter(env);
        boolean[] active={true};
        set(access,"configurationApproach",(java.util.function.BooleanSupplier)()->active[0]);
        set(env,"currentScreen",null);
        access.elevator(-1);access.prepareElevatorInput();
        check(Boolean.TRUE.equals(get(input,"sneak")),"有效选机租约在无窗口的配置导航中可下电梯");
        access.elevator(0);check(Boolean.FALSE.equals(get(input,"sneak")),"本帧归还配置下梯输入");
        for(int i=0;i<2;i++){
            active[0]=i==1;set(env,"currentScreen",i==0?null:new Object());
            access.elevator(-1);
            try{access.prepareElevatorInput();throw new AssertionError("已失效的配置资格不得发送按键");}
            catch(IllegalStateException expected){check(Boolean.FALSE.equals(get(input,"sneak")),"租约或界面变化拒绝潜行");}
            access.elevator(0);
        }
        check(ConfigurationClient.class.getMethod("releasePickElevatorInput",TickEvent.ClientTickEvent.class)
                .getAnnotation(SubscribeEvent.class).priority()==EventPriority.LOWEST,"配置导航在 OpenMods 消费后归还键位");
    }
    private static void hostEndOrder(ClassLoader loader,Path root,String condition)throws Exception {
        Object env=environment(loader),player=get(env,"thePlayer"),settings=get(env,"gameSettings");
        World access=new World(env,adapter(env));
        BoundedWalkingNavigator nav=new BoundedWalkingNavigator(access);nav.request(0,0,4,0,"legacy");
        nav.observeServerPosition("legacy",0,1,0.5,12,0.5);
        for(int i=0;i<150&&!nav.hasElevatorPulse();i++){nav.tick();}
        check(nav.hasElevatorPulse(),"正常原生导航已请求一段下梯");
        Path instance=Files.createDirectory(root.resolve("test-instance-"+condition));Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
        try(TaskRuntimeHost host=new TaskRuntimeHost(instance)){
            set(host,"navigator",nav);set(host,"publishedEpisode","legacy");
            Class<?> request=Class.forName(TaskRuntimeHost.class.getName()+"$WalkRequest");
            Object permit=walkRequest(request);
            set(host,"walkRequest",permit);set(host,"clientWalkId",get(permit,"id"));
            set(host,"published",java.util.Collections.singletonMap("serialRouteRunning",true));
            set(host,"clientInputRevoked",new java.util.concurrent.atomic.AtomicBoolean(false));
            if("stop".equals(condition)){pauseDuringLock(host);}
            if("revoked".equals(condition)){set(host,"serialInputRevoked",new java.util.concurrent.atomic.AtomicReference<String>("legacy"));}
            if("contextRevoked".equals(condition)){java.lang.reflect.Method revoke=TaskRuntimeHost.class.getDeclaredMethod("revokeContextAuthority",String.class);revoke.setAccessible(true);revoke.invoke(host,"test");}
            if("escape".equals(condition)||"failed".equals(condition)){
                TaskRunInputLock lock=new TaskRunInputLock(host,null);
                if("escape".equals(condition)){
                    set(lock,"keyDown",LegacyElevatorInputTest.class.getMethod("keyDown"));
                    set(lock,"repeat",LegacyElevatorInputTest.class.getMethod("repeat"));
                    set(lock,"keyCode",LegacyElevatorInputTest.class.getMethod("keyCode"));lock.keyboard();
                }else{lock.failed(new IllegalStateException("test"));}
            }
            if("unfocused".equals(condition)){access.usable=false;}
            if("player".equals(condition)){access.player=new Object();}
            if("world".equals(condition)){access.world=new Object();}
            if("screen".equals(condition)){set(env,"currentScreen",new Object());}
            if("binding".equals(condition)){set(get(settings,"keyBindSneak"),"code",54);}
            if("injected".equals(condition)){setStatic(Class.forName("openmods.movement.PlayerMovementManager",true,loader),"injected",true);}
            if("modified".equals(condition)){
                Class<?> type=Class.forName("com.blamejared.controlling.keybinding.KeyModifier",true,loader);
                set(get(settings,"keyBindSneak"),"modifier",type.getField("SHIFT").get(null));
            }
            NativeLegacy nativeHandler=new NativeLegacy(player);
            sampleBindings(env);
            end(host,nativeHandler);
            boolean accepted="normal".equals(condition);
            check(nativeHandler.downs==(accepted?1:0),"原生legacy优先级消费一次或撤销前拒绝："+condition);
            check(Boolean.FALSE.equals(get(get(player,"movementInput"),"sneak")),"本帧结束不残留自有潜行："+condition);
            nativeHandler.tick(new TickEvent.ClientTickEvent(TickEvent.Phase.START));sampleBindings(env);
            end(host,nativeHandler);
            check(nativeHandler.downs==(accepted?1:0),"下一START/END不重复产生沿："+condition);
        }
        setStatic(Class.forName("openmods.movement.PlayerMovementManager",true,loader),"injected",false);
        check(TaskRuntimeHost.class.getMethod("prepareLegacyElevatorInput",TickEvent.ClientTickEvent.class).getAnnotation(SubscribeEvent.class).priority()==EventPriority.HIGHEST
                &&TaskRuntimeHost.class.getMethod("clientTick",TickEvent.ClientTickEvent.class).getAnnotation(SubscribeEvent.class).priority()==EventPriority.LOWEST,
                "生产Host保证legacy NORMAL前补输入、之后释放");
    }    public static final class NativeLegacy {
        final Object player;boolean wasSneaking;int downs;
        NativeLegacy(Object player){this.player=player;}
        @SubscribeEvent public void tick(TickEvent.ClientTickEvent ignored)throws Exception {
            Object input=get(player,"movementInput");boolean sneak=(Boolean)get(input,"sneak");
            if(sneak&&!wasSneaking){downs++;}
            // 模拟原生事件不取消输入的分支；消费后true也必须由本帧LOWEST归还。
            wasSneaking=(Boolean)get(input,"sneak");
        }
    }

    private static Object walkRequest(Class<?> request)throws ReflectiveOperationException{
        List<int[]> goals=java.util.Collections.singletonList(new int[]{0,4,0});
        try{
            Constructor<?> ctor=request.getDeclaredConstructor(String.class,int.class,List.class,String.class,double.class,double.class);
            ctor.setAccessible(true);
            return ctor.newInstance("legacy",0,goals,"scope",.5,.5);
        }catch(NoSuchMethodException previous){
            Constructor<?> ctor=request.getDeclaredConstructor(String.class,int.class,List.class,String.class);
            ctor.setAccessible(true);
            return ctor.newInstance("legacy",0,goals,"scope");
        }
    }
    public static final class WrongInput {public boolean sneak;}
    private static final class World implements BoundedWalkingNavigator.Access {
        final Object env;final BoundedWalkingNavigator.Access nativeAccess;Object player,world;boolean usable=true;
        World(Object env,BoundedWalkingNavigator.Access nativeAccess)throws Exception {this.env=env;this.nativeAccess=nativeAccess;player=get(env,"thePlayer");world=get(env,"theWorld");}
        @Override public BoundedWalkingNavigator.Context context(){return new BoundedWalkingNavigator.Context(player,world,0,0.5,12,0.5,usable,false);}
        @Override public boolean safe(int x,int y,int z){return x==0&&z==0&&(y==4||y==12);}
        @Override public Integer elevatorColor(int x,int y,int z){return safe(x,y,z)?0:null;}
        @Override public int elevatorRange(){return 16;}
        @Override public void movement(int forward,int strafe)throws Exception {nativeAccess.movement(forward,strafe);}
        @Override public void elevator(int direction)throws Exception {nativeAccess.elevator(direction);}
        @Override public void prepareElevatorInput()throws Exception {nativeAccess.prepareElevatorInput();}
    }
    private static void pauseDuringLock(TaskRuntimeHost host)throws Exception {
        Object lock=get(host,"walkLock");java.util.concurrent.CountDownLatch held=new java.util.concurrent.CountDownLatch(1),release=new java.util.concurrent.CountDownLatch(1);
        Thread server=new Thread(()->{((java.util.concurrent.locks.Lock)lock).lock();try{held.countDown();release.await();}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}finally{((java.util.concurrent.locks.Lock)lock).unlock();}});
        server.start();check(held.await(2,java.util.concurrent.TimeUnit.SECONDS),"Esc前事务锁已被服务端持有");
        try{check(host.enqueuePause()!=null,"服务端持锁时Esc真实发布粘性停止");}finally{release.countDown();server.join(2000);}
    }    public static boolean keyDown(){return true;} public static boolean repeat(){return false;} public static int keyCode(){return 1;}
    private static void end(TaskRuntimeHost host,NativeLegacy handler)throws Exception {TickEvent.ClientTickEvent end=new TickEvent.ClientTickEvent(TickEvent.Phase.END);host.prepareLegacyElevatorInput(end);handler.tick(end);host.clientTick(end);}
    private static Object environment(ClassLoader loader)throws Exception {
        Object env=Class.forName("fixture.Environment",true,loader).getConstructor().newInstance();
        setStatic(TaskRunInputLock.class,"ownedScreen",get(env,"currentScreen"));setStatic(TaskRunInputLock.class,"inputRevoked",false);return env;
    }
    private static BoundedWalkingNavigator.Access adapter(Object env)throws Exception {
        Class<?> type=Class.forName(BoundedWalkingNavigator.class.getName()+"$ReflectiveAccess");
        Constructor<?> ctor=type.getDeclaredConstructor(Object.class,Class.class);ctor.setAccessible(true);
        Object result=ctor.newInstance(env,Object.class);set(result,"currentPlayer",get(env,"thePlayer"));set(result,"currentWorld",get(env,"theWorld"));
        return (BoundedWalkingNavigator.Access)result;
    }
    private static void sampleBindings(Object env)throws Exception {
        Object settings=get(env,"gameSettings"),input=get(get(env,"thePlayer"),"movementInput");
        for(String name:new String[]{"jump","sneak"}){
            Object binding=get(settings,"keyBind"+("jump".equals(name)?"Jump":"Sneak"));
            set(input,name,binding.getClass().getMethod("getIsKeyPressed").invoke(binding));
        }
    }
    private static Object get(Object object,String name)throws Exception {Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
    private static void set(Object object,String name,Object value)throws Exception {Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);f.set(object,value);}
    private static void setStatic(Class<?> type,String name,Object value)throws Exception {Field f=type.getDeclaredField(name);f.setAccessible(true);f.set(null,value);}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private static URLClassLoader fixture(Path root)throws Exception {
        Map<String,String> sources=new LinkedHashMap<String,String>();
        sources.put("com.blamejared.controlling.keybinding.ComboKeyBinding","public interface ComboKeyBinding {KeyModifier controlling$getKeyModifier();}");
        sources.put("com.blamejared.controlling.keybinding.KeyModifier","public enum KeyModifier {NONE,SHIFT; public static boolean isKeyCodeModifier(int code){return code==42||code==54;} }");
        sources.put("openmods.movement.PlayerMovementManager","public class PlayerMovementManager {public static boolean injected;public static boolean isCallbackInjected(){return injected;} }");
        sources.put("fixture.Environment","public class Environment {public Settings gameSettings=new Settings();public Player thePlayer=new Player();public Object theWorld=new Object(),currentScreen=new Object();}");
        sources.put("fixture.Settings","public class Settings {public Binding keyBindForward=new Binding(17),keyBindBack=new Binding(31),keyBindLeft=new Binding(30),keyBindRight=new Binding(32),keyBindJump=new Binding(57),keyBindSneak=new Binding(42);}");
        sources.put("fixture.Binding","public class Binding implements com.blamejared.controlling.keybinding.ComboKeyBinding {public int code;public boolean pressed;public com.blamejared.controlling.keybinding.KeyModifier modifier=com.blamejared.controlling.keybinding.KeyModifier.NONE;public Binding(int code){this.code=code;}public int getKeyCode(){return code;}public com.blamejared.controlling.keybinding.KeyModifier controlling$getKeyModifier(){return modifier;}public boolean getIsKeyPressed(){return pressed&&modifier==com.blamejared.controlling.keybinding.KeyModifier.NONE&&!com.blamejared.controlling.keybinding.KeyModifier.isKeyCodeModifier(code);}}");
        sources.put("fixture.Player","public class Player {public Input movementInput=new Input();}");
        sources.put("fixture.Input","public class Input {public boolean jump,sneak;}");
        List<String> args=new ArrayList<String>();java.util.Collections.addAll(args,"--release","8","-proc:none","-d",root.toString());
        for(Map.Entry<String,String> source:sources.entrySet()){
            String name=source.getKey();Path file=root.resolve(name.replace('.','/')+".java");Files.createDirectories(file.getParent());
            Files.write(file,("package "+name.substring(0,name.lastIndexOf('.'))+"; "+source.getValue()).getBytes(StandardCharsets.UTF_8));args.add(file.toString());
        }
        ByteArrayOutputStream output=new ByteArrayOutputStream();int code=ToolProvider.getSystemJavaCompiler().run(null,output,output,args.toArray(new String[args.size()]));
        if(code!=0){throw new AssertionError(new String(output.toByteArray(),StandardCharsets.UTF_8));}
        return new URLClassLoader(new URL[]{root.toUri().toURL()},null);
    }
}
