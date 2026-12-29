package org.betterautosteve.client;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/** 只定义自有固定普通子类；不修改游戏类、不注册transformer，也不接收外部字节码。 */
final class NativeConfigurationManagerClass {
    private static final String GENERATED="org/betterautosteve/client/NativeConfigurationManagerGenerated";
    private static final String MANAGER="codechicken/nei/guihook/GuiContainerManager";
    private static final String GUI="net/minecraft/client/gui/inventory/GuiContainer";
    private static final String SLOT="net/minecraft/inventory/Slot";
    private static final String BRIDGE="org/betterautosteve/client/NativeContainerConfigurationBridge";

    private NativeConfigurationManagerClass(){ }

    static Constructor<?> constructor(Class<?> managerType,Class<?> guiType,Class<?> slotType,Class<?> bridgeType)
            throws ReflectiveOperationException {
        exact(managerType,MANAGER);exact(guiType,GUI);exact(slotType,SLOT);exact(bridgeType,BRIDGE);
        if(Modifier.isFinal(managerType.getModifiers())){throw new IllegalArgumentException("原生manager不能是final");}
        Constructor<?> parent=managerType.getConstructor(guiType);
        if(!Modifier.isPublic(parent.getModifiers())){throw new IllegalArgumentException("原生manager构造器须public");}
        overridable(managerType,"handleMouseHotkey",boolean.class);
        overridable(managerType,"handleKeyboardInput",void.class);
        overridable(managerType,"handleSlotClick",void.class,int.class,int.class,int.class);
        overridable(managerType,"handleMouseClick",void.class,slotType,int.class,int.class,int.class);
        overridable(managerType,"keyTyped",void.class,char.class,int.class);
        bridge(bridgeType,"mouse",boolean.class);bridge(bridgeType,"keyboard",void.class);
        ClassLoader loader=managerType.getClassLoader();
        if(loader==null||Class.forName(managerType.getName(),false,loader)!=managerType
                ||Class.forName(guiType.getName(),false,loader)!=guiType
                ||Class.forName(slotType.getName(),false,loader)!=slotType
                ||Class.forName(bridgeType.getName(),false,loader)!=bridgeType){
            throw new IllegalArgumentException("原生manager加载器不能解析同身份GUI、槽或public桥");
        }
        Class<?> generated=new FixedLoader(loader).define();
        if(generated.getSuperclass()!=managerType){throw new IllegalArgumentException("生成manager的父类身份不符");}
        return generated.getConstructor(Object.class);
    }

    private static void exact(Class<?> type,String internal){
        if(type==null||!internal.replace('/','.').equals(type.getName())||!Modifier.isPublic(type.getModifiers())||type.isInterface()){
            throw new IllegalArgumentException("仅支持精确原生manager、GUI、槽与助手桥类型");
        }
    }
    private static void overridable(Class<?> owner,String name,Class<?> result,Class<?>... parameters)throws NoSuchMethodException {
        Method method=owner.getDeclaredMethod(name,parameters);int access=method.getModifiers();
        if(method.getDeclaringClass()!=owner||method.getReturnType()!=result||!Modifier.isPublic(access)
                ||Modifier.isStatic(access)||Modifier.isFinal(access)||Modifier.isAbstract(access)){
            throw new IllegalArgumentException("原生manager入口不能安全覆盖："+name);
        }
    }
    private static void bridge(Class<?> owner,String name,Class<?> result)throws NoSuchMethodException {
        Method method=owner.getDeclaredMethod(name,Object.class);int access=method.getModifiers();
        if(method.getDeclaringClass()!=owner||method.getReturnType()!=result||!Modifier.isPublic(access)||!Modifier.isStatic(access)){
            throw new IllegalArgumentException("跨加载器桥须是精确public static入口："+name);
        }
    }

    /** 返回新数组供结构核查；固定直线指令没有异常表、分支或原生输入通知。 */
    static byte[] bytes(){
        try {
            Pool pool=new Pool();int self=pool.type(GENERATED),parent=pool.type(MANAGER),gui=pool.type(GUI),code=pool.utf("Code");
            int parentConstructor=pool.method(parent,"<init>","(L"+GUI+";)V");int bridge=pool.type(BRIDGE);
            int mouse=pool.method(bridge,"mouse","(Ljava/lang/Object;)Z"),keyboard=pool.method(bridge,"keyboard","(Ljava/lang/Object;)V");
            Body[] bodies={
                new Body(pool,"<init>","(Ljava/lang/Object;)V",2,2,0x2a,0x2b,0xc0,gui>>>8,gui,0xb7,parentConstructor>>>8,parentConstructor,0xb1),
                new Body(pool,"handleMouseHotkey","()Z",1,1,0x2a,0xb8,mouse>>>8,mouse,0xac),
                new Body(pool,"handleKeyboardInput","()V",1,1,0x2a,0xb8,keyboard>>>8,keyboard,0xb1),
                new Body(pool,"handleSlotClick","(III)V",0,4,0xb1),
                new Body(pool,"handleMouseClick","(L"+SLOT+";III)V",0,5,0xb1),
                new Body(pool,"keyTyped","(CI)V",0,3,0xb1)
            };
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();DataOutputStream output=new DataOutputStream(buffer);
            output.writeInt(0xcafebabe);output.writeShort(0);output.writeShort(52);pool.write(output);
            output.writeShort(0x31);output.writeShort(self);output.writeShort(parent);
            output.writeShort(0);output.writeShort(0);output.writeShort(bodies.length);
            for(Body body:bodies){body.write(output,code);}output.writeShort(0);output.flush();return buffer.toByteArray();
        }catch(IOException impossible){throw new AssertionError("内存class模板编码失败",impossible);}
    }
    private static final class FixedLoader extends ClassLoader {
        FixedLoader(ClassLoader parent){super(parent);}
        Class<?> define(){byte[] value=bytes();return defineClass(GENERATED.replace('/','.'),value,0,value.length);}
    }
    private static final class Body {
        final int name,descriptor,stack,locals;final byte[] instructions;
        Body(Pool pool,String name,String descriptor,int stack,int locals,int... instructions)throws IOException {
            this.name=pool.utf(name);this.descriptor=pool.utf(descriptor);this.stack=stack;this.locals=locals;
            this.instructions=new byte[instructions.length];for(int i=0;i<instructions.length;i++){this.instructions[i]=(byte)instructions[i];}
        }
        void write(DataOutputStream output,int code)throws IOException {
            output.writeShort(1);output.writeShort(name);output.writeShort(descriptor);output.writeShort(1);output.writeShort(code);
            output.writeInt(12+instructions.length);output.writeShort(stack);output.writeShort(locals);
            output.writeInt(instructions.length);output.write(instructions);output.writeShort(0);output.writeShort(0);
        }
    }
    private static final class Pool {
        final List<byte[]> entries=new ArrayList<byte[]>();
        int utf(String value)throws IOException {
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();DataOutputStream output=new DataOutputStream(buffer);
            output.writeByte(1);output.writeUTF(value);entries.add(buffer.toByteArray());return entries.size();
        }
        int type(String value)throws IOException {return entry(7,utf(value));}
        int method(int owner,String name,String descriptor)throws IOException {
            return entry(10,owner,entry(12,utf(name),utf(descriptor)));
        }
        int entry(int tag,int... values)throws IOException {
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();DataOutputStream output=new DataOutputStream(buffer);
            output.writeByte(tag);for(int value:values){output.writeShort(value);}entries.add(buffer.toByteArray());return entries.size();
        }
        void write(DataOutputStream output)throws IOException {output.writeShort(entries.size()+1);for(byte[] value:entries){output.write(value);}}
    }
}
