package org.betterautosteve.inventory;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** 元数据可复用；实际字段值、权限回调及调用失败不得缓存。 */
public final class InventoryReflectionCacheTest {
    private static int checks;
    private InventoryReflectionCacheTest(){ }
    public static void main(String[] args)throws Exception {
        Subject subject=new Subject();String[] aliases={"absent","field_srg"};
        Field first=find(subject,aliases);
        check(first==find(subject,aliases),"同Class及完整别名复用同一Field元数据");
        check(first.getDeclaringClass()==Parent.class,"SRG字段仍逐层继承查找");
        aliases[1]="other";
        check(first==find(subject,"absent","field_srg"),"缓存键不受调用方别名数组修改");
        check(field(subject,"field_srg").equals(7),"读取初始值");
        subject.field_srg=9;check(field(subject,"field_srg").equals(9),"缓存后仍重新读取值");
        check(field(new Subject(),"field_srg").equals(7),"不同实例不共享值");
        check(field(subject,"other","field_srg").equals(11)&&field(subject,"field_srg","other").equals(9),"完整别名及顺序参与键");
        check(find(new ChildAlias(),"inherited","field_srg").getDeclaringClass()==ChildAlias.class,"本层次选别名优先于父层首选别名");
        Method integer=method(subject,new Class<?>[]{int.class},"absent","permission");
        check(integer==method(subject,new Class<?>[]{int.class},"absent","permission"),"重复方法查找复用元数据");
        check(integer!=method(subject,new Class<?>[]{String.class},"absent","permission"),"同参数个数的重载按参数Class区分");
        Class<?>[] parameters={int.class};String[] methodNames={"absent","permission"};
        check(integer==method(subject,parameters,methodNames),"等值参数和别名数组命中同一方法");
        parameters[0]=String.class;methodNames[1]="first";
        check(integer==method(subject,new Class<?>[]{int.class},"absent","permission"),"方法缓存键不受调用方数组修改");
        check(call(subject,new Class<?>[0],new Object[0],"inheritedMethod").equals(13),"getMethod继续支持继承公有方法");
        check(call(subject,new Class<?>[]{int.class},new Object[]{1},"absent","permission").equals(true),"首次权限允许");
        subject.allowed=false;
        check(call(subject,new Class<?>[]{int.class},new Object[]{1},"absent","permission").equals(false)&&subject.calls==2,"缓存命中仍调用真实权限且不记结果");
        check(call(subject,new Class<?>[]{String.class},new Object[]{"x"},"permission").equals("x"),"正确调用同名重载");
        check(call(subject,new Class<?>[0],new Object[0],"second","first").equals(2)
                &&call(subject,new Class<?>[0],new Object[0],"first","second").equals(1),"方法别名顺序参与键");
        for(int i=0;i<2;i++){
            try{call(subject,new Class<?>[0],new Object[0],"throwsNow","fallback");throw new AssertionError("应抛出原生错误");}
            catch(InvocationTargetException expected){check(expected.getCause() instanceof IllegalStateException,"原生异常保留不尝试下一别名");}
        }
        check(subject.throwsCalls==2&&subject.fallbackCalls==0,"异常不缓存且不调用备用方法");
        byte[] bytes;String resource="/"+LoaderSubject.class.getName().replace('.','/')+".class";
        try(InputStream input=InventoryReflectionCacheTest.class.getResourceAsStream(resource);ByteArrayOutputStream output=new ByteArrayOutputStream()){
            if(input==null){throw new AssertionError(resource);}byte[] buffer=new byte[4096];int count;
            while((count=input.read(buffer))!=-1){output.write(buffer,0,count);}bytes=output.toByteArray();
        }
        Object a=new IsolatedLoader(bytes).loadClass(LoaderSubject.class.getName()).getDeclaredConstructor().newInstance();
        Object b=new IsolatedLoader(bytes).loadClass(LoaderSubject.class.getName()).getDeclaredConstructor().newInstance();
        check(a.getClass()!=b.getClass()&&a.getClass().getName().equals(b.getClass().getName()),"构造同名异loader真实Class");
        check(find(a,"value")!=find(b,"value"),"字段缓存不跨ClassLoader混用");
        check(method(a,new Class<?>[0],"read")!=method(b,new Class<?>[0],"read"),"方法缓存不跨ClassLoader混用");
        find(a,"value").setInt(a,23);
        check(call(a,new Class<?>[0],new Object[0],"read").equals(23)&&call(b,new Class<?>[0],new Object[0],"read").equals(5),"异loader调用和值独立");
        System.out.println("InventoryReflectionCacheTest: "+checks+" checks passed");
    }
    private static Object invoke(String name,Class<?>[] types,Object...args)throws Exception {
        Method method=GenericInventoryPort.class.getDeclaredMethod(name,types);method.setAccessible(true);
        try{return method.invoke(null,args);}catch(InvocationTargetException error){throw (Exception)error.getCause();}
    }
    private static Field find(Object value,String...names)throws Exception{return (Field)invoke("findField",new Class<?>[]{Object.class,String[].class},value,names);}
    private static Object field(Object value,String...names)throws Exception{return invoke("field",new Class<?>[]{Object.class,String[].class},value,names);}
    private static Method method(Object value,Class<?>[] types,String...names)throws Exception{return (Method)invoke("findMethod",new Class<?>[]{Class.class,Class[].class,String[].class},value.getClass(),types,names);}
    private static Object call(Object value,Class<?>[] types,Object[] args,String...names)throws Exception{return invoke("call",new Class<?>[]{Object.class,Class[].class,Object[].class,String[].class},value,types,args,names);}
    public static class Parent {public int field_srg=7;public int other=11;public int inherited=13;public int inheritedMethod(){return inherited;}}
    public static final class ChildAlias extends Parent {public int field_srg=17;}
    public static final class Subject extends Parent {
        boolean allowed=true;int calls,throwsCalls,fallbackCalls;
        public boolean permission(int value){calls++;return allowed;}
        public String permission(String value){return value;}
        public int first(){return 1;}public int second(){return 2;}
        public void throwsNow(){throwsCalls++;throw new IllegalStateException("native failure");}
        public void fallback(){fallbackCalls++;}
    }
    public static final class LoaderSubject {public int value=5;public int read(){return value;}}
    private static final class IsolatedLoader extends ClassLoader {
        private final byte[] bytes;
        IsolatedLoader(byte[] bytes){super(InventoryReflectionCacheTest.class.getClassLoader());this.bytes=bytes;}
        @Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException {
            if(!name.equals(LoaderSubject.class.getName())){return super.loadClass(name,resolve);}
            Class<?> result=findLoadedClass(name);if(result==null){result=defineClass(name,bytes,0,bytes.length);}if(resolve){resolveClass(result);}return result;
        }
    }
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
}
