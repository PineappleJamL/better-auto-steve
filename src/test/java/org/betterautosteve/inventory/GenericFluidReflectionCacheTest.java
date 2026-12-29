package org.betterautosteve.inventory;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** 元数据缓存只减查找，真实值/回调仍逐次访问；耗时仅报告，不作环境敏感门槛。 */
public final class GenericFluidReflectionCacheTest {
    private static int checks;
    private GenericFluidReflectionCacheTest() { }
    public static void main(String[] args)throws Exception {
        Method field=method("field",Object.class,String[].class);
        Method call=method("call",Object.class,Class[].class,Object[].class,String[].class);
        Method findField=method("findField",Class.class,String[].class);
        Method findMethod=method("findMethod",Class.class,Class[].class,String[].class);
        Child sample=new Child();String[] fields={"missingMcp","field_123"},methods={"missingMcp","func_123"};
        long cold=System.nanoTime();
        check(((Integer)field.invoke(null,sample,fields))==7,"继承SRG字段可读取");
        check(((Integer)call.invoke(null,sample,new Class<?>[]{int.class},new Object[]{2},methods))==9,"继承SRG回调可调用");
        cold=System.nanoTime()-cold;
        Object first=findField.invoke(null,Child.class,fields);
        check(first==findField.invoke(null,Child.class,fields.clone()),"相同Class及别名复用Field身份");
        Object callback=findMethod.invoke(null,Child.class,new Class<?>[]{int.class},methods);
        check(callback==findMethod.invoke(null,Child.class,new Class<?>[]{int.class},methods.clone()),"相同签名复用Method身份");
        sample.field_123=31;
        check(((Integer)field.invoke(null,sample,fields))==31,"缓存不保留旧字段值");
        int before=sample.calls;
        for(int n=0;n<10;n++){call.invoke(null,sample,new Class<?>[]{int.class},new Object[]{1},methods);}
        check(sample.calls-before==10,"每次仍调用真实权限式回调");
        check(findField.invoke(null,Other.class,fields)!=first&&((Integer)field.invoke(null,new Other(),fields))==99,"不同真实Class字段不串用");
        check(findMethod.invoke(null,Other.class,new Class<?>[]{int.class},methods)!=callback,"不同Class方法不串用");
        check(((Integer)call.invoke(null,new Other(),new Class<?>[]{int.class},new Object[]{1},methods))==100,"另一Class真实回调保持");
        check(findMethod.invoke(null,Child.class,new Class<?>[0],methods)!=callback,"重载签名不串用");
        for(int n=0;n<2;n++){
            try{findField.invoke(null,Child.class,new String[]{"absent"});throw new AssertionError("不存在字段必须失败");}
            catch(InvocationTargetException rejected){check(rejected.getCause() instanceof NoSuchFieldException,"不存在结果不冒充成功缓存");}
        }
        int rounds=2000;
        long direct=System.nanoTime();
        for(int n=0;n<rounds;n++){
            Field read=directField(Child.class,fields);Method invoke=directMethod(Child.class,new Class<?>[]{int.class},methods);
            read.get(sample);invoke.invoke(sample,n);
        }
        direct=System.nanoTime()-direct;
        long warm=System.nanoTime();
        for(int n=0;n<rounds;n++){
            field.invoke(null,sample,fields);call.invoke(null,sample,new Class<?>[]{int.class},new Object[]{n},methods);
        }
        warm=System.nanoTime()-warm;
        System.out.println("GenericFluidReflectionCacheTest: "+checks+" checks passed; synthetic rounds="+rounds
                +", coldNs="+cold+", directAliasNs="+direct+", cachedAliasNs="+warm+" (diagnostic only)");
    }
    private static Method method(String name,Class<?>...params)throws Exception {Method value=GenericFluidPort.class.getDeclaredMethod(name,params);value.setAccessible(true);return value;}
    private static Field directField(Class<?> target,String[] names)throws Exception {
        for(Class<?> type=target;type!=null;type=type.getSuperclass()){
            for(String name:names){try{Field value=type.getDeclaredField(name);value.setAccessible(true);return value;}catch(NoSuchFieldException absent){/* 与冷查找一致。 */}}
        }
        throw new NoSuchFieldException(names[0]);
    }
    private static Method directMethod(Class<?> target,Class<?>[] params,String[] names)throws Exception {
        for(Class<?> type=target;type!=null;type=type.getSuperclass()){
            for(String name:names){try{Method value=type.getDeclaredMethod(name,params);value.setAccessible(true);return value;}catch(NoSuchMethodException absent){/* 与冷查找一致。 */}}
        }
        throw new NoSuchMethodException(names[0]);
    }
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
    public static class Base {
        public int field_123=7,calls;
        public int func_123(int value){calls++;return field_123+value;}
        public int func_123(){calls++;return field_123;}
    }
    public static final class Child extends Base { }
    public static final class Other {
        public int field_123=99;
        public int func_123(int value){return field_123+value;}
    }
}
