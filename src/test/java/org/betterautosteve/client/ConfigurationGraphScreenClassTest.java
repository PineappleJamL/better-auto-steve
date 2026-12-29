package org.betterautosteve.client;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.Map;

/** 固定普通GuiScreen子类的真实虚派发，不依赖Forge不存在的输入事件。 */
public final class ConfigurationGraphScreenClassTest {
    private static final String GENERATED="org/betterautosteve/client/ConfigurationGraphScreenGenerated",
            GUI="net/minecraft/client/gui/GuiScreen",BRIDGE="org/betterautosteve/client/ConfigurationGraphInputBridge";
    private static int checks;
    private ConfigurationGraphScreenClassTest(){ }
    public static void main(String[] args)throws Exception {
        byte[] bytes=ConfigurationGraphScreenClass.bytes("handleMouseInput","handleKeyboardInput","doesGuiPauseGame");
        check(bytes.length>150&&bytes.length<2048,"固定class模板有界");
        check((bytes[6]&255)==0&&(bytes[7]&255)==52,"Java8字节码");
        byte[] second=ConfigurationGraphScreenClass.bytes("handleMouseInput","handleKeyboardInput","doesGuiPauseGame");bytes[0]=0;
        check((second[0]&255)==0xca,"模板每次独立，外部修改不污染后续定义");
        virtualDispatch(second,false);
        virtualDispatch(ConfigurationGraphScreenClass.bytes("func_146274_d","func_146282_l","func_73868_f"),true);
        reject(()->ConfigurationGraphScreenClass.bytes("mouseClicked","handleKeyboardInput","doesGuiPauseGame"));
        reject(()->ConfigurationGraphScreenClass.bytes("handleMouseInput","keyTyped","doesGuiPauseGame"));
        reject(()->ConfigurationGraphScreenClass.bytes("handleMouseInput","handleKeyboardInput","pauses"));
        reject(()->ConfigurationGraphScreenClass.constructor(Gui.class,Bridge.class));
        reject(()->ConfigurationGraphScreenClass.constructor(null,Bridge.class));
        guards();
        exactFactory(Gui.class);exactFactory(SrgGui.class);
        System.out.println("ConfigurationGraphScreenClassTest: "+checks+" checks passed");
    }
    private static void virtualDispatch(byte[] bytes,boolean srg)throws Exception {
        Map<String,String> names=new LinkedHashMap<String,String>();names.put(GENERATED,GENERATED+(srg?"SrgFixture":"McpFixture"));
        names.put(GUI,(srg?SrgGui.class:Gui.class).getName().replace('.','/'));names.put(BRIDGE,Bridge.class.getName().replace('.','/'));
        Class<?> generated=new FixtureLoader().define(relocate(bytes,names));
        check(Modifier.isPublic(generated.getModifiers())&&Modifier.isFinal(generated.getModifiers())&&!generated.isSynthetic(),"仅普通public final子类");
        check(generated.getSuperclass()==(srg?SrgGui.class:Gui.class)&&generated.getDeclaredFields().length==0,"固定父类且无隐藏状态");
        check(generated.getDeclaredMethods().length==3&&generated.getConstructors().length==1,"只覆盖原始输入和暂停判定入口");
        Object instance=generated.getConstructor().newInstance();
        check(instance.getClass().getClassLoader()!=Bridge.class.getClassLoader(),"真实跨loader调用公共桥");
        Bridge.mouse=0;Bridge.keyboard=0;Bridge.fail=false;
        if(srg){SrgGui gui=(SrgGui)instance;gui.func_146274_d();gui.func_146282_l();}
        else{Gui gui=(Gui)instance;gui.handleMouseInput();gui.handleKeyboardInput();}
        check(!(srg?((SrgGui)instance).func_73868_f():((Gui)instance).doesGuiPauseGame()),"自有输入屏不暂停本地运行");
        check(Bridge.received==instance&&Bridge.mouse==1&&Bridge.keyboard==1,"实际虚派发仅交给桥且保屏幕身份");
        check(Gui.nativeInputs==0&&SrgGui.nativeInputs==0,"不回落super鼠标或键盘输入");
        Bridge.fail=true;boolean failed=false;
        try{generated.getMethod(srg?"func_146274_d":"handleMouseInput").invoke(instance);}catch(InvocationTargetException expected){failed=expected.getCause() instanceof IllegalStateException;}
        check(failed&&Gui.nativeInputs==0&&SrgGui.nativeInputs==0,"桥失效不执行父类输入");
        Bridge.fail=false;
    }
    private static void guards()throws Exception {
        Method method=ConfigurationGraphScreenClass.class.getDeclaredMethod("overridable",Class.class,Class.class,String[].class);method.setAccessible(true);
        String[] names={"handleMouseInput","func_146274_d"};
        check("handleMouseInput".equals(((Method)method.invoke(null,Gui.class,void.class,names)).getName()),"解析MCP精确入口");
        check("func_146274_d".equals(((Method)method.invoke(null,SrgGui.class,void.class,names)).getName()),"解析SRG精确入口");
        Class<?>[] invalid={FinalMouse.class,StaticMouse.class,ProtectedMouse.class,AbstractMouse.class,InheritedMouse.class,WrongMouse.class};
        for(Class<?> type:invalid){reject(()->method.invoke(null,type,void.class,names));}
        Method bridge=ConfigurationGraphScreenClass.class.getDeclaredMethod("bridge",Class.class,String.class);bridge.setAccessible(true);
        bridge.invoke(null,Bridge.class,"mouse");check(true,"只允许public static Object void桥");
        Class<?>[] bridges={PrivateBridge.class,InstanceBridge.class,WrongBridge.class};
        for(Class<?> type:bridges){reject(()->bridge.invoke(null,type,"mouse"));}
    }
    private static void exactFactory(Class<?> fixture)throws Exception {
        Map<String,String> names=new LinkedHashMap<String,String>();names.put(fixture.getName().replace('.','/'),GUI);
        byte[] guiBytes=relocate(classBytes(fixture),names);
        ExactGuiLoader loader=new ExactGuiLoader(guiBytes,null);Class<?> gui=loader.gui;
        Object screen=ConfigurationGraphScreenClass.constructor(gui,ConfigurationGraphInputBridge.class).newInstance();
        check(screen.getClass().getSuperclass()==gui,"生产factory按真实同loader父类身份构造");
        final int[] delivered={0,0};
        ConfigurationGraphInputBridge.attach(screen,new ConfigurationGraphInputBridge.Handler(){
            public boolean valid(Object value){return value==screen;}
            public void mouse(){delivered[0]++;}
            public void keyboard(){delivered[1]++;}
            public void failed(Throwable error){throw new AssertionError(error);}
        });
        gui.getMethod(fixture==Gui.class?"handleMouseInput":"func_146274_d").invoke(screen);
        gui.getMethod(fixture==Gui.class?"handleKeyboardInput":"func_146282_l").invoke(screen);
        check(Boolean.FALSE.equals(gui.getMethod(fixture==Gui.class?"doesGuiPauseGame":"func_73868_f").invoke(screen)),"生产factory不暂停服务端");
        ConfigurationGraphInputBridge.detach(screen);
        check(delivered[0]==1&&delivered[1]==1,"生产factory生成实例真实调用自身桥，双命名均有效");
        ExactGuiLoader split=new ExactGuiLoader(guiBytes,classBytes(ConfigurationGraphInputBridge.class));
        reject(()->ConfigurationGraphScreenClass.constructor(split.gui,ConfigurationGraphInputBridge.class));
        Class<?> duplicate=Class.forName(ConfigurationGraphInputBridge.class.getName(),false,split);
        reject(()->ConfigurationGraphScreenClass.constructor(split.gui,duplicate));
    }
    private static byte[] classBytes(Class<?> type)throws Exception {
        try(InputStream input=type.getResourceAsStream("/"+type.getName().replace('.','/')+".class")){
            if(input==null){throw new AssertionError("缺少测试class资源");}
            ByteArrayOutputStream output=new ByteArrayOutputStream();byte[] buffer=new byte[1024];int count;
            while((count=input.read(buffer))!=-1){output.write(buffer,0,count);}return output.toByteArray();
        }
    }
    private static byte[] relocate(byte[] source,Map<String,String> names)throws Exception {
        DataInputStream input=new DataInputStream(new ByteArrayInputStream(source));ByteArrayOutputStream buffer=new ByteArrayOutputStream();DataOutputStream output=new DataOutputStream(buffer);
        output.writeInt(input.readInt());output.writeShort(input.readUnsignedShort());output.writeShort(input.readUnsignedShort());
        int count=input.readUnsignedShort();output.writeShort(count);
        for(int i=1;i<count;i++){int tag=input.readUnsignedByte();output.writeByte(tag);switch(tag){
            case 1:String value=input.readUTF();for(Map.Entry<String,String> entry:names.entrySet()){value=value.replace(entry.getKey(),entry.getValue());}output.writeUTF(value);break;
            case 7:case 8:output.writeShort(input.readUnsignedShort());break;
            case 9:case 10:case 12:output.writeShort(input.readUnsignedShort());output.writeShort(input.readUnsignedShort());break;
            default:throw new AssertionError("固定模板出现额外常量池tag "+tag);
        }}
        byte[] rest=new byte[input.available()];input.readFully(rest);output.write(rest);return buffer.toByteArray();
    }
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception {
        try{action.run();throw new AssertionError("非法生成类型、入口或桥应拒绝");}
        catch(InvocationTargetException wrapper){Throwable cause=wrapper.getCause();if(!(cause instanceof IllegalArgumentException)&&!(cause instanceof ReflectiveOperationException)){throw wrapper;}checks++;}
        catch(IllegalArgumentException|ReflectiveOperationException expected){checks++;}
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    public static class Gui {static int nativeInputs;public Gui(){ }public void handleMouseInput(){nativeInputs++;}public void handleKeyboardInput(){nativeInputs++;}public boolean doesGuiPauseGame(){return true;}}
    public static class SrgGui {static int nativeInputs;public SrgGui(){ }public void func_146274_d(){nativeInputs++;}public void func_146282_l(){nativeInputs++;}public boolean func_73868_f(){return true;}}
    public static final class Bridge {static Object received;static int mouse,keyboard;static boolean fail;
        public static void mouse(Object screen){if(fail){throw new IllegalStateException("mouse");}received=screen;mouse++;}
        public static void keyboard(Object screen){if(fail){throw new IllegalStateException("keyboard");}received=screen;keyboard++;}}
    public static final class FinalMouse {public final void handleMouseInput(){ }}
    public static final class StaticMouse {public static void handleMouseInput(){ }}
    public static final class ProtectedMouse {protected void handleMouseInput(){ }}
    public abstract static class AbstractMouse {public abstract void handleMouseInput();}
    public static final class InheritedMouse extends Gui { }
    public static final class WrongMouse {public boolean handleMouseInput(){return false;}}
    public static final class PrivateBridge {private static void mouse(Object screen){ }}
    public static final class InstanceBridge {public void mouse(Object screen){ }}
    public static final class WrongBridge {public static boolean mouse(Object screen){return false;}}
    private static final class FixtureLoader extends ClassLoader {FixtureLoader(){super(ConfigurationGraphScreenClassTest.class.getClassLoader());}Class<?> define(byte[] bytes){return defineClass(null,bytes,0,bytes.length);}}
    private static final class ExactGuiLoader extends ClassLoader {
        final Class<?> gui;final byte[] splitBridge;
        ExactGuiLoader(byte[] bytes,byte[] splitBridge){super(ConfigurationGraphScreenClassTest.class.getClassLoader());this.splitBridge=splitBridge;gui=defineClass(GUI.replace('/','.'),bytes,0,bytes.length);}
        @Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException {
            if(splitBridge!=null&&BRIDGE.replace('/','.').equals(name)){
                synchronized(getClassLoadingLock(name)){Class<?> value=findLoadedClass(name);if(value==null){value=defineClass(name,splitBridge,0,splitBridge.length);}if(resolve){resolveClass(value);}return value;}
            }
            return super.loadClass(name,resolve);
        }
    }
}
