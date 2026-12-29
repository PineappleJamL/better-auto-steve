package org.betterautosteve.client;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** 反射元数据可复用，字段值、别名顺序和参数Class身份不可复用。 */
public final class PlayerInventoryMetadataTest {
    private static int checks;
    private PlayerInventoryMetadataTest() { }
    public static void main(String[] args)throws Exception {
        Fixture value=new Fixture();
        check(field(value,"preferred","fallback").equals(2),"先当前类后父类，不能让父类首别名覆盖子类后别名");
        value.fallback=3;
        check(field(value,"preferred","fallback").equals(3),"字段热缓存仍读取当次值");
        check(field(value,"missing","other").equals(4),"完整别名组必须进入缓存键");
        check(field(value,"missing","fallback").equals(3),"同缺失首别名不可混淆不同末别名");
        Method selected=method(Fixture.class,new Class<?>[0],"preferredMethod","fallbackMethod");
        check(selected.invoke(value).equals(3),"方法保持当前类与完整别名优先顺序");
        value.fallback=5;
        check(selected.invoke(value).equals(5),"方法元数据热缓存不缓存返回值");
        check(method(Fixture.class,new Class<?>[]{int.class},"overload").invoke(value,1).equals("int"),"精确int签名保持");
        check(method(Fixture.class,new Class<?>[]{long.class},"overload").invoke(value,1L).equals("long"),"精确long签名不能混用");
        field(value,"shared");Fixture.shared=7;
        check(field(value,"shared").equals(7),"静态字段仍每次读取，不改变原反射语义");
        ClassLoader loader=new Copies();Class<?> isolated=loader.loadClass(Isolated.class.getName()),parameter=loader.loadClass(Parameter.class.getName());
        Object copy=isolated.getConstructor().newInstance();
        check(field(copy,"value").equals(9)&&field(new Isolated(),"value").equals(9),"同名异加载器类独立保存Field元数据");
        check(method(isolated,new Class<?>[]{parameter},"echo").getParameterTypes()[0]==parameter,"参数按精确Class身份解析");
        try{method(isolated,new Class<?>[]{Parameter.class},"echo");throw new AssertionError("同名异加载器参数不能继承热方法资格");}
        catch(ReflectiveOperationException expected){checks++;}
        System.out.println("PlayerInventoryMetadataTest: "+checks+" checks passed");
    }
    private static Object field(Object value,String...names)throws Exception {
        Method method=PlayerInventoryReader.class.getDeclaredMethod("field",Object.class,String[].class);method.setAccessible(true);
        try{return method.invoke(null,value,names);}catch(InvocationTargetException error){throw cause(error);}
    }
    private static Method method(Class<?> owner,Class<?>[] parameters,String...names)throws Exception {
        Method method=PlayerInventoryReader.class.getDeclaredMethod("method",Class.class,Class[].class,String[].class);method.setAccessible(true);
        try{return (Method)method.invoke(null,owner,parameters,names);}catch(InvocationTargetException error){throw cause(error);}
    }
    private static Exception cause(InvocationTargetException error){return error.getCause() instanceof Exception?(Exception)error.getCause():error;}
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
    private static class Parent {private int preferred=1;private int preferredMethod(){return preferred;}}
    private static final class Fixture extends Parent {
        private int fallback=2,other=4;private static int shared;
        private int fallbackMethod(){return fallback;}
        private String overload(int value){return "int";}
        private String overload(long value){return "long";}
    }
    public static final class Parameter { }
    public static final class Isolated {private int value=9;public Isolated(){ }public Parameter echo(Parameter value){return value;}}
    private static final class Copies extends ClassLoader {
        Copies(){super(PlayerInventoryMetadataTest.class.getClassLoader());}
        @Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException {
            if(!name.equals(Isolated.class.getName())&&!name.equals(Parameter.class.getName())){return super.loadClass(name,resolve);}
            Class<?> loaded=findLoadedClass(name);
            if(loaded==null){
                try(InputStream input=getParent().getResourceAsStream(name.replace('.','/')+".class")){
                    if(input==null){throw new ClassNotFoundException(name);}ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] chunk=new byte[1024];int size;
                    while((size=input.read(chunk))!=-1){bytes.write(chunk,0,size);}byte[] code=bytes.toByteArray();loaded=defineClass(name,code,0,code.length);
                }catch(java.io.IOException error){throw new ClassNotFoundException(name,error);}
            }
            if(resolve){resolveClass(loaded);}return loaded;
        }
    }
}
