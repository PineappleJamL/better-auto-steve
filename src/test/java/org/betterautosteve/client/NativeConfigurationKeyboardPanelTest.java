package org.betterautosteve.client;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/** 用隔离加载器的精确协议夹具执行生产开关屏障及实际生成面板。 */
public final class NativeConfigurationKeyboardPanelTest {
    private static final String ROOT="com.cleanroommc.modularui.";
    private static int checks;

    public static void main(String[] args)throws Exception {
        rejectsUnknown();template();
        try(Fixture fixture=new Fixture("public boolean shouldAnimate(){return true;}")){
            normal(fixture);nativeDisposal(fixture);topology(fixture);failureCleanup(fixture);threads(fixture);
        }
        for(String invalid:new String[]{"public final boolean shouldAnimate(){return true;}",
                "public static boolean shouldAnimate(){return true;}"}){
            try(Fixture fixture=new Fixture(invalid)){
                Object gui=fixture.window();int before=fixture.panels(gui).size();
                boolean rejected=false;try{NativeConfigurationKeyboardPanel.open(gui);}
                catch(IllegalArgumentException expected){rejected=true;}
                check(rejected&&fixture.panels(gui).size()==before,"拒绝不可覆盖的原生面板入口且不打开面板");
            }
        }
        System.out.println("NativeConfigurationKeyboardPanelTest: "+checks+" checks");
    }

    private static void rejectsUnknown()throws Exception {
        boolean rejected=false;try{NativeConfigurationKeyboardPanel.open(null);}catch(IllegalArgumentException expected){rejected=true;}
        check(rejected,"拒绝缺失GUI");rejected=false;
        try{NativeConfigurationKeyboardPanel.open(new Object());}
        catch(ReflectiveOperationException|IllegalArgumentException expected){rejected=true;}
        check(rejected,"拒绝其它GUI和未知输入协议");
    }

    private static void normal(Fixture f)throws Exception {
        Object gui=f.window(),screen=f.screen(gui),manager=f.manager(gui),main=f.get(manager,"main"),container=f.get(screen,"container");
        NativeConfigurationKeyboardPanel barrier=NativeConfigurationKeyboardPanel.open(gui);
        Object panel=f.panels(gui).get(0);String name=(String)f.call(panel,"getName");
        check(barrier.active()&&f.panels(gui).size()==2,"同次开窗立即接管原屏幕顶层");
        check(barrier.uncoveredMain(gui)==main&&barrier.uncoveredMain(new Object())==null,"只允许当前窗口穿过助手的透明层选槽");
        check(f.screen(gui)==screen&&f.manager(gui)==manager&&f.get(manager,"main")==main
                &&f.get(screen,"container")==container&&f.get(screen,"wrapper")==gui,"不替换原GUI、容器、屏幕或主面板");
        check(Boolean.TRUE.equals(f.get(panel,"invisible"))&&Boolean.FALSE.equals(f.call(panel,"shouldAnimate"))
                &&Boolean.FALSE.equals(f.call(panel,"disablePanelsBelow")),"不可见屏障不触发全屏遮罩且立即关闭");
        for(int i=0;i<16;i++){
            check(Boolean.TRUE.equals(f.call(screen,"key"))&&Boolean.TRUE.equals(f.call(screen,"text")),"原生直达按键和字符全部消费");
        }
        check(((Number)f.get(main,"nativeInputs")).intValue()==0,"抛物品、数字键、Esc和字符均不到原主面板");
        boolean duplicate=false;try{NativeConfigurationKeyboardPanel.open(gui);}catch(IllegalStateException expected){duplicate=true;}
        check(duplicate&&f.panels(gui).size()==2&&barrier.active(),"不重复安装或扰动已有屏障");
        barrier.close();barrier.close();
        check(!barrier.active()&&f.panels(gui).size()==1&&f.panels(gui).get(0)==main,"关闭仅移除自有面板且幂等");
        check(Boolean.TRUE.equals(f.callEvent(panel,"onKeyEvent",f.keyType()))
                &&Boolean.TRUE.equals(f.callEvent(panel,"onTextEvent",f.textType())),"关闭后的迟到回调仍吞掉且不触发原生输入");
        NativeConfigurationKeyboardPanel again=NativeConfigurationKeyboardPanel.open(gui);
        check(again.active()&&!name.equals(f.call(f.panels(gui).get(0),"getName")),"重新开窗使用唯一面板名");again.close();
    }

    private static void nativeDisposal(Fixture f)throws Exception {
        Object gui=f.window(),manager=f.manager(gui);
        NativeConfigurationKeyboardPanel barrier=NativeConfigurationKeyboardPanel.open(gui);
        Object panel=f.panels(gui).get(0);
        f.call(manager,"dispose");
        f.current(null);
        check(!barrier.active()&&f.panels(gui).isEmpty(),"原生关闭已销毁窗口及其键盘屏障");
        try {
            f.call(panel,"getScreen");
            throw new AssertionError("已销毁面板不能读取屏幕");
        }catch(InvocationTargetException expected){check(expected.getCause() instanceof IllegalStateException,"对照原生已销毁面板的异常");}
        barrier.close();
        barrier.close();
        check(((Number)f.get(panel,"closes")).intValue()==0,"原生已销毁面板时，助手清理可重复并且不再关闭面板");
    }

    private static void topology(Fixture f)throws Exception {
        Object gui=f.window(),screen=f.screen(gui),manager=f.manager(gui);
        NativeConfigurationKeyboardPanel barrier=NativeConfigurationKeyboardPanel.open(gui);Object own=f.panels(gui).get(0);
        Object other=f.panel("other_mod_panel");f.open(manager,other);
        check(barrier.uncoveredMain(gui)==null,"上方另有原生面板时不可选取下面的槽位");
        check(!barrier.active(),"其它面板覆盖后立即失效且不擅自置顶");barrier.close();
        check(f.panels(gui).size()==2&&f.panels(gui).get(0)==other&&!f.panels(gui).contains(own),"关闭不误关其它模组的顶层面板");
        barrier=NativeConfigurationKeyboardPanel.open(gui);
        check(barrier.active()&&barrier.uncoveredMain(gui)==null,"透明层下还有原生弹窗时不能越过弹窗点选主面板");
        barrier.close();

        String[] fields={"container","wrapper","manager","active"};
        for(String field:fields){
            gui=f.window();screen=f.screen(gui);barrier=NativeConfigurationKeyboardPanel.open(gui);
            Object original=f.get(screen,field),replacement="active".equals(field)?Boolean.FALSE:
                    "container".equals(field)?f.instance(ROOT+"screen.ModularContainer"):
                    "wrapper".equals(field)?null:f.instance(ROOT+"screen.PanelManager");
            f.set(screen,field,replacement);check(!barrier.active(),"屏幕身份或状态改变失效："+field);
            barrier.close();f.set(screen,field,original);
        }
        gui=f.window();screen=f.screen(gui);manager=f.manager(gui);barrier=NativeConfigurationKeyboardPanel.open(gui);
        Object original=f.get(manager,"main");f.set(manager,"main",f.panel("new_main"));
        check(!barrier.active(),"主面板身份变化失效");barrier.close();f.set(manager,"main",original);

        gui=f.window();barrier=NativeConfigurationKeyboardPanel.open(gui);Object nextGui=f.window();
        check(!barrier.active(),"实际当前GUI改变失效");barrier.close();
        check(f.panels(gui).size()==1&&f.panels(nextGui).size()==1,"旧窗口仍保留面板时只移除自有屏障");
        gui=f.window();barrier=NativeConfigurationKeyboardPanel.open(gui);screen=f.screen(gui);f.set(gui,"screen",null);
        check(!barrier.active(),"原GUI指向其它屏幕失效");barrier.close();
        check(f.panels(screen,true).size()==1,"窗口已切换仍只移除原屏幕自有屏障");
        gui=f.window();barrier=NativeConfigurationKeyboardPanel.open(gui);own=f.panels(gui).get(0);
        f.panels(gui).remove(own);check(!barrier.active(),"自有面板被移除立即失效");barrier.close();
    }

    private static void failureCleanup(Fixture f)throws Exception {
        Object gui=f.window(),manager=f.manager(gui);f.set(manager,"failOpen",Boolean.TRUE);
        boolean rejected=false;try{NativeConfigurationKeyboardPanel.open(gui);}catch(InvocationTargetException expected){rejected=true;}
        check(rejected&&f.panels(gui).size()==1,"添加面板后初始化失败会撤销自有面板");
        gui=f.window();f.current(null);rejected=false;try{NativeConfigurationKeyboardPanel.open(gui);}catch(IllegalStateException expected){rejected=true;}
        check(rejected&&f.panels(gui).size()==1,"非当前窗口拒绝接管且不改面板拓扑");
    }

    private static void threads(Fixture f)throws Exception {
        Object gui=f.window();NativeConfigurationKeyboardPanel barrier=NativeConfigurationKeyboardPanel.open(gui);
        AtomicBoolean inactive=new AtomicBoolean(),rejected=new AtomicBoolean();
        Thread other=new Thread(()->{inactive.set(!barrier.active());try{barrier.close();}catch(IllegalStateException expected){rejected.set(true);}});
        other.start();other.join();check(inactive.get()&&rejected.get()&&barrier.active(),"异线程不能认领或关闭客户端屏障");barrier.close();
    }

    private static void template()throws Exception {
        byte[] bytes=NativeConfigurationKeyboardPanel.bytes();DataInputStream input=new DataInputStream(new ByteArrayInputStream(bytes));
        check(input.readInt()==0xcafebabe&&input.readUnsignedShort()==0&&input.readUnsignedShort()==52,"固定普通Java8模板");
        int count=input.readUnsignedShort();String[] strings=new String[count];
        for(int i=1;i<count;i++){
            int tag=input.readUnsignedByte();if(tag==1){strings[i]=input.readUTF();}
            else if(tag==7){input.readUnsignedShort();}
            else if(tag==10||tag==12){input.readUnsignedShort();input.readUnsignedShort();}
            else{throw new AssertionError("模板不应包含字段、外部回调或动态调用tag："+tag);}
        }
        check(input.readUnsignedShort()==0x31,"只有public final普通子类");input.readUnsignedShort();input.readUnsignedShort();
        check(input.readUnsignedShort()==0&&input.readUnsignedShort()==0&&input.readUnsignedShort()==5,"无状态、无接口、仅五个固定入口");
        int inputMethods=0;
        for(int i=0;i<5;i++){
            check(input.readUnsignedShort()==1,"所有入口为public实例方法");String name=strings[input.readUnsignedShort()];input.readUnsignedShort();
            check(input.readUnsignedShort()==1,"每个入口只有Code属性");input.readUnsignedShort();input.readInt();input.readUnsignedShort();input.readUnsignedShort();
            int length=input.readInt();byte[] code=new byte[length];input.readFully(code);
            if(name.startsWith("on")){
                check(Arrays.equals(code,new byte[]{4,(byte)0xac}),"输入入口无条件消费且不通知原生或重复分派："+name);inputMethods++;
            }
            if("disablePanelsBelow".equals(name)){check(Arrays.equals(code,new byte[]{3,(byte)0xac}),"原窗口上不绘制全屏遮罩");}
            if("shouldAnimate".equals(name)){check(Arrays.equals(code,new byte[]{3,(byte)0xac}),"关闭不等待动画");}
            check(input.readUnsignedShort()==0&&input.readUnsignedShort()==0,"无异常表、分支或隐藏属性");
        }
        check(inputMethods==2,"两个直接键盘事件均固定消费");
    }

    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}

    private static final class Fixture implements AutoCloseable {
        final URLClassLoader loader;
        Fixture(String animate)throws Exception {
            Path directory=Files.createTempDirectory(Paths.get("build"),"keyboard-panel-fixture-");List<String> arguments=new ArrayList<String>();
            arguments.addAll(Arrays.asList("--release","8","-proc:none","-d",directory.toString()));
            source(directory,arguments,"net.minecraft.client.gui.GuiScreen","public class GuiScreen {} ");
            source(directory,arguments,ROOT+"api.IMuiScreen","public interface IMuiScreen {}");
            source(directory,arguments,ROOT+"api.IPanelHandler","public interface IPanelHandler {}");
            source(directory,arguments,"me.eigenraven.lwjgl3ify.api.InputEvents","public class InputEvents {public static class KeyEvent{} public static class TextEvent{}}");
            source(directory,arguments,ROOT+"screen.ModularContainer","public class ModularContainer {}");
            source(directory,arguments,ROOT+"screen.GuiContainerWrapper","public class GuiContainerWrapper extends net.minecraft.client.gui.GuiScreen implements com.cleanroommc.modularui.api.IMuiScreen {"
                    +"public ModularScreen screen;public ModularScreen getScreen(){return screen;} }");
            source(directory,arguments,ROOT+"screen.ClientScreenHandler","public class ClientScreenHandler {public static net.minecraft.client.gui.GuiScreen current;"
                    +"public static net.minecraft.client.gui.GuiScreen getMCScreen(){return current;}}");
            source(directory,arguments,ROOT+"screen.ModularPanel","public class ModularPanel {public String name;public ModularScreen screen;public boolean open,invisible,disposed;public int nativeInputs,closes;"
                    +"public ModularPanel(String name){this.name=name;}public String getName(){return name;}"
                    +"public ModularScreen getScreen(){if(disposed)throw new IllegalStateException();return screen;}"
                    +"public boolean isOpen(){return open;}public ModularPanel fullScreenInvisible(){invisible=true;return this;}"
                    +"public void closeIfOpen(){closes++;open=false;if(screen!=null)screen.manager.panels.remove(this);}"
                    +"public boolean onKeyEvent(me.eigenraven.lwjgl3ify.api.InputEvents.KeyEvent event){nativeInputs++;return false;}"
                    +"public boolean onTextEvent(me.eigenraven.lwjgl3ify.api.InputEvents.TextEvent event){nativeInputs++;return false;}"
                    +"public boolean disablePanelsBelow(){return false;}"+animate+"}");
            source(directory,arguments,ROOT+"screen.PanelManager","public class PanelManager {public ModularScreen screen;public ModularPanel main;public boolean failOpen,disposed;"
                    +"public final java.util.List<ModularPanel> panels=new java.util.ArrayList<ModularPanel>();"
                    +"public ModularScreen getScreen(){return screen;}public ModularPanel getMainPanel(){if(disposed)throw new IllegalStateException();return main;}"
                    +"public ModularPanel getTopMostPanel(){return panels.isEmpty()?null:panels.get(0);}"
                    +"public boolean hasOpenPanel(ModularPanel p){return panels.contains(p);}public java.util.List<ModularPanel> getOpenPanels(){return panels;}"
                    +"public void dispose(){for(ModularPanel p:panels){p.open=false;p.disposed=true;p.screen=null;}panels.clear();disposed=true;}"
                    +"public void openPanel(ModularPanel p,com.cleanroommc.modularui.api.IPanelHandler h){panels.add(0,p);p.screen=screen;p.open=true;if(failOpen)throw new IllegalStateException(\"open failed\");}}");
            source(directory,arguments,ROOT+"screen.ModularScreen","public class ModularScreen {public PanelManager manager=new PanelManager();public ModularContainer container=new ModularContainer();"
                    +"public com.cleanroommc.modularui.api.IMuiScreen wrapper;public boolean active=true;public ModularScreen(){manager.screen=this;manager.main=new ModularPanel(\"main\");manager.openPanel(manager.main,null);}"
                    +"public PanelManager getPanelManager(){return manager;}public ModularContainer getContainer(){return container;}"
                    +"public com.cleanroommc.modularui.api.IMuiScreen getScreenWrapper(){return wrapper;}public boolean isActive(){return active;}"
                    +"public boolean key(){for(ModularPanel p:manager.panels){if(p.onKeyEvent(null))return true;if(p.disablePanelsBelow())break;}return false;}"
                    +"public boolean text(){for(ModularPanel p:manager.panels){if(p.onTextEvent(null))return true;if(p.disablePanelsBelow())break;}return false;}}");
            JavaCompiler compiler=ToolProvider.getSystemJavaCompiler();if(compiler==null){throw new AssertionError("协议夹具需要JDK");}
            if(compiler.run(null,null,null,arguments.toArray(new String[arguments.size()]))!=0){throw new AssertionError("协议夹具编译失败");}
            loader=new URLClassLoader(new URL[]{directory.toUri().toURL()},NativeConfigurationKeyboardPanelTest.class.getClassLoader());
        }
        Object window()throws Exception {
            Object gui=instance(ROOT+"screen.GuiContainerWrapper"),screen=instance(ROOT+"screen.ModularScreen");
            set(gui,"screen",screen);set(screen,"wrapper",gui);current(gui);return gui;
        }
        Object instance(String name)throws Exception{return loader.loadClass(name).getConstructor().newInstance();}
        Object screen(Object gui)throws Exception{return get(gui,"screen");}
        Object manager(Object gui)throws Exception{return get(screen(gui),"manager");}
        Object panel(String name)throws Exception{return loader.loadClass(ROOT+"screen.ModularPanel").getConstructor(String.class).newInstance(name);}
        Object get(Object object,String name)throws Exception{return object.getClass().getField(name).get(object);}
        void set(Object object,String name,Object value)throws Exception{object.getClass().getField(name).set(object,value);}
        void current(Object value)throws Exception{loader.loadClass(ROOT+"screen.ClientScreenHandler").getField("current").set(null,value);}
        Object call(Object object,String name)throws Exception{return object.getClass().getMethod(name).invoke(object);}
        Object callEvent(Object object,String name,Class<?> event)throws Exception{return object.getClass().getMethod(name,event).invoke(object,new Object[]{null});}
        Class<?> keyType()throws Exception{return loader.loadClass("me.eigenraven.lwjgl3ify.api.InputEvents$KeyEvent");}
        Class<?> textType()throws Exception{return loader.loadClass("me.eigenraven.lwjgl3ify.api.InputEvents$TextEvent");}
        List<?> panels(Object gui)throws Exception{return panels(screen(gui),true);}
        List<?> panels(Object screen,boolean direct)throws Exception{return (List<?>)get(get(screen,"manager"),"panels");}
        void open(Object manager,Object panel)throws Exception {
            Method method=manager.getClass().getMethod("openPanel",loader.loadClass(ROOT+"screen.ModularPanel"),loader.loadClass(ROOT+"api.IPanelHandler"));method.invoke(manager,panel,null);
        }
        @Override public void close()throws IOException{loader.close();}
        private static void source(Path directory,List<String> arguments,String name,String body)throws Exception {
            int split=name.lastIndexOf('.');Path file=directory.resolve(name.replace('.','/')+".java");Files.createDirectories(file.getParent());
            Files.write(file,("package "+name.substring(0,split)+";\n"+body).getBytes(StandardCharsets.UTF_8));arguments.add(file.toString());
        }
    }
}
