package org.betterautosteve.client;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/** 固定普通GuiScreen子类，只截获自有页面输入；不改游戏类、注册转换器或接受外部字节码。 */
final class ConfigurationGraphScreenClass {
    private static final String GENERATED="org/betterautosteve/client/ConfigurationGraphScreenGenerated",
            GUI="net/minecraft/client/gui/GuiScreen",BRIDGE="org/betterautosteve/client/ConfigurationGraphInputBridge";
    private ConfigurationGraphScreenClass(){ }
    static Constructor<?> constructor(Class<?> guiType,Class<?> bridgeType)throws ReflectiveOperationException {
        exact(guiType,GUI);exact(bridgeType,BRIDGE);
        if(bridgeType!=ConfigurationGraphInputBridge.class){throw new IllegalArgumentException("关系图仅调用自身输入桥");}
        if(Modifier.isFinal(guiType.getModifiers())||Modifier.isAbstract(guiType.getModifiers())){
            throw new IllegalArgumentException("原生GuiScreen须可构造并继承");
        }
        Constructor<?> parent=guiType.getConstructor();
        if(!Modifier.isPublic(parent.getModifiers())){throw new IllegalArgumentException("GuiScreen须有公共无参构造器");}
        Method mouse=overridable(guiType,void.class,"handleMouseInput","func_146274_d"),
                keyboard=overridable(guiType,void.class,"handleKeyboardInput","func_146282_l"),
                pause=overridable(guiType,boolean.class,"doesGuiPauseGame","func_73868_f");
        bridge(bridgeType,"mouse");bridge(bridgeType,"keyboard");
        ClassLoader loader=guiType.getClassLoader();
        if(loader==null||Class.forName(guiType.getName(),false,loader)!=guiType
                ||Class.forName(bridgeType.getName(),false,loader)!=bridgeType){
            throw new IllegalArgumentException("GuiScreen加载器不能解析同身份屏幕和输入桥");
        }
        Class<?> generated=new FixedLoader(loader).define(mouse.getName(),keyboard.getName(),pause.getName());
        if(generated.getSuperclass()!=guiType){throw new IllegalArgumentException("关系图父类身份不符");}
        return generated.getConstructor();
    }
    private static void exact(Class<?> type,String internal){
        if(type==null||!internal.replace('/','.').equals(type.getName())||!Modifier.isPublic(type.getModifiers())||type.isInterface()){
            throw new IllegalArgumentException("仅支持精确原生GuiScreen和助手输入桥");
        }
    }
    private static Method overridable(Class<?> owner,Class<?> result,String... names)throws NoSuchMethodException {
        for(String name:names){
            Method method;try{method=owner.getDeclaredMethod(name);}catch(NoSuchMethodException absent){continue;}
            int access=method.getModifiers();
            if(method.getDeclaringClass()!=owner||method.getReturnType()!=result||!Modifier.isPublic(access)
                    ||Modifier.isFinal(access)||Modifier.isStatic(access)||Modifier.isAbstract(access)){
                throw new IllegalArgumentException("GuiScreen入口不能安全覆盖："+name);
            }
            return method;
        }
        throw new NoSuchMethodException("GuiScreen缺少原始输入入口");
    }
    private static void bridge(Class<?> owner,String name)throws NoSuchMethodException {
        Method method=owner.getDeclaredMethod(name,Object.class);int access=method.getModifiers();
        if(method.getDeclaringClass()!=owner||method.getReturnType()!=void.class||!Modifier.isPublic(access)||!Modifier.isStatic(access)){
            throw new IllegalArgumentException("关系图桥须是精确public static void入口："+name);
        }
    }
    /** 模板仅允许正式入口，且不暂停本地服务端或调用父类输入。 */
    static byte[] bytes(String mouseName,String keyboardName,String pauseName){
        if(!"handleMouseInput".equals(mouseName)&&!"func_146274_d".equals(mouseName)
                ||!"handleKeyboardInput".equals(keyboardName)&&!"func_146282_l".equals(keyboardName)
                ||!"doesGuiPauseGame".equals(pauseName)&&!"func_73868_f".equals(pauseName)){
            throw new IllegalArgumentException("关系图只覆盖正规输入和暂停判定入口");
        }
        try{
            Pool pool=new Pool();int self=pool.type(GENERATED),parent=pool.type(GUI),code=pool.utf("Code"),bridge=pool.type(BRIDGE);
            int constructor=pool.method(parent,"<init>","()V"),mouse=pool.method(bridge,"mouse","(Ljava/lang/Object;)V"),
                    keyboard=pool.method(bridge,"keyboard","(Ljava/lang/Object;)V");
            Body[] bodies={new Body(pool,"<init>","()V",0x2a,0xb7,constructor>>>8,constructor,0xb1),
                    new Body(pool,mouseName,"()V",0x2a,0xb8,mouse>>>8,mouse,0xb1),
                    new Body(pool,keyboardName,"()V",0x2a,0xb8,keyboard>>>8,keyboard,0xb1),
                    new Body(pool,pauseName,"()Z",0x03,0xac)};
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();DataOutputStream output=new DataOutputStream(buffer);
            output.writeInt(0xcafebabe);output.writeShort(0);output.writeShort(52);pool.write(output);
            output.writeShort(0x31);output.writeShort(self);output.writeShort(parent);output.writeShort(0);output.writeShort(0);output.writeShort(bodies.length);
            for(Body body:bodies){body.write(output,code);}output.writeShort(0);output.flush();return buffer.toByteArray();
        }catch(IOException impossible){throw new AssertionError("内存关系图class模板编码失败",impossible);}
    }
    private static final class FixedLoader extends ClassLoader {
        FixedLoader(ClassLoader parent){super(parent);}
        Class<?> define(String mouse,String keyboard,String pause){byte[] value=bytes(mouse,keyboard,pause);return defineClass(GENERATED.replace('/','.'),value,0,value.length);}
    }
    private static final class Body {
        final int name,descriptor;final byte[] instructions;
        Body(Pool pool,String name,String descriptor,int... instructions)throws IOException {
            this.name=pool.utf(name);this.descriptor=pool.utf(descriptor);this.instructions=new byte[instructions.length];
            for(int i=0;i<instructions.length;i++){this.instructions[i]=(byte)instructions[i];}
        }
        void write(DataOutputStream output,int code)throws IOException {
            output.writeShort(1);output.writeShort(name);output.writeShort(descriptor);output.writeShort(1);output.writeShort(code);
            output.writeInt(12+instructions.length);output.writeShort(1);output.writeShort(1);output.writeInt(instructions.length);
            output.write(instructions);output.writeShort(0);output.writeShort(0);
        }
    }
    private static final class Pool {
        final List<byte[]> entries=new ArrayList<byte[]>();
        int utf(String value)throws IOException {ByteArrayOutputStream buffer=new ByteArrayOutputStream();DataOutputStream output=new DataOutputStream(buffer);output.writeByte(1);output.writeUTF(value);entries.add(buffer.toByteArray());return entries.size();}
        int type(String value)throws IOException {return entry(7,utf(value));}
        int method(int owner,String name,String descriptor)throws IOException {return entry(10,owner,entry(12,utf(name),utf(descriptor)));}
        int entry(int tag,int... values)throws IOException {ByteArrayOutputStream buffer=new ByteArrayOutputStream();DataOutputStream output=new DataOutputStream(buffer);output.writeByte(tag);for(int value:values){output.writeShort(value);}entries.add(buffer.toByteArray());return entries.size();}
        void write(DataOutputStream output)throws IOException {output.writeShort(entries.size()+1);for(byte[] value:entries){output.write(value);}}
    }
}
