package org.betterautosteve.client;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.URLClassLoader;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class NativeConfigurationHandlerListTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        // 直接加载精确发行包装类；不编译Minecraft/NEI替身，也不启动游戏。
        String neiJar=System.getProperty("gtnh.neiJar",System.getProperty("gtnhwalking.test.neiJar","../../.minecraft/versions/GT New Horizons 2.9.1/mods/NotEnoughItems-2.8.175-GTNH.jar"));
        try(URLClassLoader loader=new URLClassLoader(new java.net.URL[]{Paths.get(neiJar).toRealPath().toUri().toURL()},NativeConfigurationHandlerListTest.class.getClassLoader())){
            Class<?> type=Class.forName("codechicken.nei.guihook.HideousLinkedList",true,loader);
            Constructor<?> constructor=type.getConstructor(List.class);
            Object first=new Object(),second=new Object(),own=new Object();List<Object> backing=new CopyOnWriteArrayList<Object>();backing.add(first);backing.add(second);
            Object raw=constructor.newInstance(backing);
            NativeConfigurationHandlerList registry=new NativeConfigurationHandlerList(raw,type);
            check(registry.valid()&&registry.list.size()==2,"精确NEI包装类与CopyOnWrite backing通过");
            List.class.getMethod("add",Object.class).invoke(registry.list,own);
            check(registry.list.get(2)==own&&backing.get(2)==own,"公开List追加和load backing一致");
            List<?> snapshot=new ArrayList<Object>(registry.list);
            check(snapshot.size()==3&&snapshot.get(0)==first&&snapshot.get(2)==own,"包装toArray保持完整身份与顺序");
            List.class.getMethod("remove",int.class).invoke(registry.list,2);
            check(registry.list.size()==2&&backing.size()==2,"仅自有handler按索引移除");
            reject(()->new NativeConfigurationHandlerList(new LinkedList<Object>(),type));
            reject(()->new NativeConfigurationHandlerList(constructor.newInstance(new ArrayList<Object>()),type));
            reject(()->new NativeConfigurationHandlerList(raw,LinkedList.class));
            Field field=type.getDeclaredField("backing");field.setAccessible(true);field.set(raw,new CopyOnWriteArrayList<Object>(backing));
            check(!registry.valid(),"同形backing替换也撤销拓扑身份");
            field.set(raw,backing);check(registry.valid(),"纯检查不修改backing");
            backing.add(own);field.set(raw,new UnknownList());registry.removeOwned(own);
            check(!backing.contains(own)&&backing.size()==2,"清理只删原认证COW中的自有身份，不调用未知backing");
        }
        System.out.println("NativeConfigurationHandlerListTest: "+checks+" checks");
    }
    private interface Action{void run()throws Exception;}
    private static final class UnknownList extends java.util.AbstractList<Object>{
        @Override public int size(){throw new AssertionError("未知List不应被调用");}
        @Override public Object get(int index){throw new AssertionError("未知List不应被调用");}
    }
    private static void reject(Action action)throws Exception{checks++;try{action.run();}catch(IllegalArgumentException expected){return;}throw new AssertionError("必须拒绝未知列表拓扑");}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
