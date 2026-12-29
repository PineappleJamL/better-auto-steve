package org.betterautosteve.client;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** 固定模板的结构及真实虚派发；仅将测试副本重定位到本测试命名空间。 */
public final class NativeConfigurationManagerClassTest {
    private static int checks;
    private static final String GENERATED="org/betterautosteve/client/NativeConfigurationManagerGenerated";
    private static final String MANAGER="codechicken/nei/guihook/GuiContainerManager";
    private static final String GUI="net/minecraft/client/gui/inventory/GuiContainer";
    private static final String SLOT="net/minecraft/inventory/Slot";
    private static final String BRIDGE="org/betterautosteve/client/NativeContainerConfigurationBridge";

    public static void main(String[] args)throws Exception {
        Class<?> template=Class.forName("org.betterautosteve.client.NativeConfigurationManagerClass");
        Method bytes=template.getDeclaredMethod("bytes");bytes.setAccessible(true);
        byte[] original=(byte[])bytes.invoke(null);
        check(original.length>200&&original.length<4096,"模板字节有界");
        Shape shape=new Shape(original);
        check(shape.major==52&&shape.minor==0,"固定Java8字节码");
        check(shape.access==0x31&&GENERATED.equals(shape.name)&&MANAGER.equals(shape.parent),"只有固定普通public final子类");
        check(shape.fields==0&&shape.interfaces==0&&shape.methods.size()==6,"没有状态、接口或任意额外入口");
        shape.expect("<init>(Ljava/lang/Object;)V",1,2,2,new int[]{0x2a,0x2b,0xc0,-1,-1,0xb7,-1,-1,0xb1});
        shape.expect("handleMouseHotkey()Z",1,1,1,new int[]{0x2a,0xb8,-1,-1,0xac});
        shape.expect("handleKeyboardInput()V",1,1,1,new int[]{0x2a,0xb8,-1,-1,0xb1});
        shape.expect("handleSlotClick(III)V",1,0,4,new int[]{0xb1});
        shape.expect("handleMouseClick(L"+SLOT+";III)V",1,0,5,new int[]{0xb1});
        shape.expect("keyTyped(CI)V",1,0,3,new int[]{0xb1});
        check(shape.methodReference(shape.methods.get("<init>(Ljava/lang/Object;)V").code,6)
                .equals(MANAGER+".<init>(L"+GUI+";)V"),"唯一super调用仅是正规构造器");
        check(shape.classReference(shape.methods.get("<init>(Ljava/lang/Object;)V").code,3).equals(GUI),"Object构造参数仅cast真实GuiContainer");
        check(shape.methodReference(shape.methods.get("handleMouseHotkey()Z").code,2).equals(BRIDGE+".mouse(Ljava/lang/Object;)Z"),"鼠标只调用public桥");
        check(shape.methodReference(shape.methods.get("handleKeyboardInput()V").code,2).equals(BRIDGE+".keyboard(Ljava/lang/Object;)V"),"键盘只调用public桥");
        byte[] again=(byte[])bytes.invoke(null);original[0]=0;
        check(again[0]==(byte)0xca,"每次返回独立模板，调用方不能污染后续定义");
        topologyGuards(template);
        virtualDispatch(again);
        Method factory=template.getDeclaredMethod("constructor",Class.class,Class.class,Class.class,Class.class);factory.setAccessible(true);
        boolean rejected=false;try{factory.invoke(null,Manager.class,Gui.class,Slot.class,Bridge.class);}
        catch(InvocationTargetException expected){rejected=expected.getCause() instanceof ReflectiveOperationException||expected.getCause() instanceof IllegalArgumentException;}
        check(rejected,"生产入口拒绝测试类或任意调用方类名");
        rejected=false;try{factory.invoke(null,null,Gui.class,Slot.class,Bridge.class);}
        catch(InvocationTargetException expected){rejected=expected.getCause() instanceof ReflectiveOperationException||expected.getCause() instanceof IllegalArgumentException;}
        check(rejected,"生产入口拒绝缺失类型");
        if(args.length==1){java.nio.file.Files.write(java.nio.file.Paths.get(args[0]),again);}
        System.out.println("NativeConfigurationManagerClassTest: "+checks+" checks");
    }

    private static void topologyGuards(Class<?> template)throws Exception {
        Method override=template.getDeclaredMethod("overridable",Class.class,String.class,Class.class,Class[].class);override.setAccessible(true);
        override.invoke(null,Manager.class,"handleMouseHotkey",boolean.class,new Class<?>[0]);check(true,"精确public实例入口可覆盖");
        Class<?>[] rejected={FinalMouse.class,StaticMouse.class,ProtectedMouse.class,AbstractMouse.class,InheritedMouse.class,WrongMouse.class};
        for(Class<?> type:rejected){
            boolean failed=false;try{override.invoke(null,type,"handleMouseHotkey",boolean.class,new Class<?>[0]);}
            catch(InvocationTargetException expected){failed=expected.getCause() instanceof IllegalArgumentException||expected.getCause() instanceof NoSuchMethodException;}
            check(failed,"拒绝不能精确覆盖的入口："+type.getSimpleName());
        }
        Method bridge=template.getDeclaredMethod("bridge",Class.class,String.class,Class.class);bridge.setAccessible(true);
        bridge.invoke(null,Bridge.class,"mouse",boolean.class);check(true,"允许public static Object桥");
        Class<?>[] bridges={InstanceBridge.class,PrivateBridge.class,WrongBridge.class};
        for(Class<?> type:bridges){
            boolean failed=false;try{bridge.invoke(null,type,"mouse",boolean.class);}
            catch(InvocationTargetException expected){failed=expected.getCause() instanceof IllegalArgumentException||expected.getCause() instanceof NoSuchMethodException;}
            check(failed,"拒绝跨loader不可调用的桥："+type.getSimpleName());
        }
    }

    private static void virtualDispatch(byte[] original)throws Exception {
        Map<String,String> names=new LinkedHashMap<String,String>();
        names.put(GENERATED,"org/betterautosteve/client/NativeConfigurationManagerFixtureGenerated");
        names.put(MANAGER,Manager.class.getName().replace('.','/'));names.put(GUI,Gui.class.getName().replace('.','/'));
        names.put(SLOT,Slot.class.getName().replace('.','/'));names.put(BRIDGE,Bridge.class.getName().replace('.','/'));
        Class<?> generated=new FixtureLoader().define(relocate(original,names));
        check(generated.getSuperclass()==Manager.class&&Modifier.isFinal(generated.getModifiers()),"普通ClassLoader定义真实子类");
        Gui gui=new Gui();Constructor<?> constructor=generated.getConstructor(Object.class);
        Manager instance=(Manager)constructor.newInstance(gui);
        check(instance.window==gui&&Manager.constructed==1,"super构造收到原GUI身份");
        check(instance.getClass().getClassLoader()!=Bridge.class.getClassLoader(),"实际跨loader调用public桥");
        String[] events={"left-down","left-up","right-down","right-up","middle-down","middle-up","move-button-minus-one",
                "drag-button-minus-one","wheel-button-minus-one","double-click","shift-click","unknown-button"};
        for(String event:events){Bridge.event=event;check(instance.handleMouseHotkey(),"鼠标全部消费："+event);check(Bridge.received==instance&&event.equals(Bridge.last),"鼠标桥收到同manager："+event);}
        String[] keys={"digit-1","digit-9","Q","shift","ctrl-Q","repeat","character","escape","inventory"};
        for(String key:keys){Bridge.event=key;instance.handleKeyboardInput();check(Bridge.received==instance&&key.equals(Bridge.last),"键盘只到助手桥："+key);}
        instance.handleSlotClick(1,2,3);instance.handleMouseClick(new Slot(),1,2,3);instance.keyTyped('q',16);
        check(Manager.nativeInputs==0&&Manager.notifications==0,"不调用super输入或任何通知链");
        check(Bridge.mouseCalls==events.length&&Bridge.keyCalls==keys.length,"防御性入口也不转发或重复解码");
        Bridge.fail=true;boolean failed=false;try{instance.handleMouseHotkey();}catch(IllegalStateException expected){failed=true;}
        check(failed&&Manager.nativeInputs==0,"桥失败不能回落原鼠标输入");
        failed=false;try{instance.handleKeyboardInput();}catch(IllegalStateException expected){failed=true;}
        check(failed&&Manager.nativeInputs==0,"桥失败不能回落原键盘输入");Bridge.fail=false;
        failed=false;try{constructor.newInstance(new Object());}catch(InvocationTargetException expected){failed=expected.getCause() instanceof ClassCastException;}
        check(failed&&Manager.constructed==1,"构造器拒绝非GUI对象，不调用super");
    }

    private static byte[] relocate(byte[] source,Map<String,String> names)throws Exception {
        DataInputStream input=new DataInputStream(new ByteArrayInputStream(source));ByteArrayOutputStream buffer=new ByteArrayOutputStream();DataOutputStream output=new DataOutputStream(buffer);
        output.writeInt(input.readInt());output.writeShort(input.readUnsignedShort());output.writeShort(input.readUnsignedShort());
        int count=input.readUnsignedShort();output.writeShort(count);
        for(int i=1;i<count;i++){int tag=input.readUnsignedByte();output.writeByte(tag);switch(tag){
            case 1:String value=input.readUTF();for(Map.Entry<String,String> entry:names.entrySet()){value=value.replace(entry.getKey(),entry.getValue());}output.writeUTF(value);break;
            case 7:output.writeShort(input.readUnsignedShort());break;
            case 10:case 12:output.writeShort(input.readUnsignedShort());output.writeShort(input.readUnsignedShort());break;
            default:throw new AssertionError("模板包含未知常量池tag "+tag);
        }}
        byte[] rest=new byte[input.available()];input.readFully(rest);output.write(rest);return buffer.toByteArray();
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    public static final class Gui { }
    public static final class Slot { }
    public static class Manager {
        static int constructed,nativeInputs,notifications;
        public final Gui window;
        public Manager(Gui window){this.window=window;constructed++;}
        public boolean handleMouseHotkey(){nativeInputs++;notifications++;return false;}
        public void handleKeyboardInput(){nativeInputs++;notifications++;}
        public void handleSlotClick(int slot,int button,int mode){nativeInputs++;notifications++;}
        public void handleMouseClick(Slot slot,int button,int mode,int click){nativeInputs++;notifications++;}
        public void keyTyped(char value,int code){nativeInputs++;notifications++;}
    }
    public static final class Bridge {
        static Object received;static String event,last;static int mouseCalls,keyCalls;static boolean fail;
        public static boolean mouse(Object value){if(fail){throw new IllegalStateException("桥失败");}received=value;last=event;mouseCalls++;return true;}
        public static void keyboard(Object value){if(fail){throw new IllegalStateException("桥失败");}received=value;last=event;keyCalls++;}
    }
    public static final class FinalMouse {public final boolean handleMouseHotkey(){return false;}}
    public static final class StaticMouse {public static boolean handleMouseHotkey(){return false;}}
    public static final class ProtectedMouse {protected boolean handleMouseHotkey(){return false;}}
    public abstract static class AbstractMouse {public abstract boolean handleMouseHotkey();}
    public static final class InheritedMouse extends Manager {public InheritedMouse(){super(new Gui());}}
    public static final class WrongMouse {public void handleMouseHotkey(){ }}
    public static final class InstanceBridge {public boolean mouse(Object value){return false;}}
    public static final class PrivateBridge {private static boolean mouse(Object value){return false;}}
    public static final class WrongBridge {public static void mouse(Object value){ }}
    private static final class FixtureLoader extends ClassLoader {
        FixtureLoader(){super(NativeConfigurationManagerClassTest.class.getClassLoader());}
        Class<?> define(byte[] bytes){return defineClass(null,bytes,0,bytes.length);}
    }
    private static final class Code {
        final int access,stack,locals;final byte[] code;
        Code(int access,int stack,int locals,byte[] code){this.access=access;this.stack=stack;this.locals=locals;this.code=code;}
    }
    private static final class Shape {
        final int minor,major,access,interfaces,fields;final String name,parent;final Object[] pool;
        final Map<String,Code> methods=new LinkedHashMap<String,Code>();
        Shape(byte[] bytes)throws Exception {
            DataInputStream input=new DataInputStream(new ByteArrayInputStream(bytes));check(input.readInt()==0xcafebabe,"class魔数");
            minor=input.readUnsignedShort();major=input.readUnsignedShort();int count=input.readUnsignedShort();check(count<128,"常量池有界");pool=new Object[count];
            for(int i=1;i<count;i++){int tag=input.readUnsignedByte();switch(tag){case 1:pool[i]=input.readUTF();break;
                case 7:pool[i]=new int[]{tag,input.readUnsignedShort()};break;
                case 10:case 12:pool[i]=new int[]{tag,input.readUnsignedShort(),input.readUnsignedShort()};break;
                default:throw new AssertionError("不允许额外常量池tag "+tag);
            }}
            access=input.readUnsignedShort();name=className(input.readUnsignedShort());parent=className(input.readUnsignedShort());
            interfaces=input.readUnsignedShort();check(interfaces==0,"不能注入额外接口");fields=input.readUnsignedShort();check(fields==0,"无字段");
            int methodCount=input.readUnsignedShort();
            for(int i=0;i<methodCount;i++){
                int flags=input.readUnsignedShort();String key=utf(input.readUnsignedShort())+utf(input.readUnsignedShort());check(input.readUnsignedShort()==1,"每方法仅一个Code属性");
                check("Code".equals(utf(input.readUnsignedShort())),"只含Code属性");int length=input.readInt();int before=input.available();
                int stack=input.readUnsignedShort(),locals=input.readUnsignedShort(),size=input.readInt();check(size>0&&size<32,"方法指令有界");byte[] code=new byte[size];input.readFully(code);
                check(input.readUnsignedShort()==0&&input.readUnsignedShort()==0,"无catch或嵌套属性隐藏额外路径");check(before-input.available()==length,"Code长度精确");
                check(methods.put(key,new Code(flags,stack,locals,code))==null,"方法唯一");
            }
            check(input.readUnsignedShort()==0&&input.available()==0,"无class属性或尾随数据");
        }
        String utf(int index){return (String)pool[index];}
        String className(int index){return utf(((int[])pool[index])[1]);}
        String classReference(byte[] code,int offset){return className(((code[offset]&255)<<8)|(code[offset+1]&255));}
        String methodReference(byte[] code,int offset){int[] ref=(int[])pool[((code[offset]&255)<<8)|(code[offset+1]&255)];check(ref[0]==10,"调用目标须是普通方法引用");int[] type=(int[])pool[ref[2]];return className(ref[1])+"."+utf(type[1])+utf(type[2]);}
        void expect(String key,int flags,int stack,int locals,int[] expected){
            Code value=methods.get(key);check(value!=null&&value.access==flags&&value.stack==stack&&value.locals==locals,"方法签名及帧布局："+key);
            check(value.code.length==expected.length,"精确指令长度："+key);boolean same=true;
            for(int i=0;i<expected.length;i++){if(expected[i]>=0&&(value.code[i]&255)!=expected[i]){same=false;}}
            check(same,"只有指定直线指令："+key+Arrays.toString(value.code));
        }
    }
}
