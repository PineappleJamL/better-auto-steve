package org.betterautosteve.client;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** 本版NEI声明LinkedList，实际以固定final包装类委托给CopyOnWriteArrayList。 */
final class NativeConfigurationHandlerList {
    final List<?> list;
    private final Field backingField;
    private final List<?> backing;
    NativeConfigurationHandlerList(Object value,Class<?> type)throws ReflectiveOperationException {
        if(type==null||!"codechicken.nei.guihook.HideousLinkedList".equals(type.getName())
                ||type.getSuperclass()!=java.util.LinkedList.class||!Modifier.isPublic(type.getModifiers())||!Modifier.isFinal(type.getModifiers())
                ||value==null||value.getClass()!=type){throw invalid();}
        backingField=type.getDeclaredField("backing");int flags=backingField.getModifiers();
        if(backingField.getType()!=List.class||!Modifier.isPrivate(flags)||!Modifier.isFinal(flags)||Modifier.isStatic(flags)){throw invalid();}
        backingField.setAccessible(true);Object raw=backingField.get(value);
        if(raw==null||raw.getClass()!=CopyOnWriteArrayList.class){throw invalid();}
        backing=(List<?>)raw;
        list=(List<?>)value;
    }
    boolean valid()throws IllegalAccessException {return backingField.get(list)==backing;}
    /** 清理只操作先前认证的标准COW对象，不调用第三方替换后的未知List。 */
    void removeOwned(Object handler){
        for(int removed=0;removed<512&&backing.remove(handler);removed++){/* 只调用自有handler的equals，清理次数有界。 */}
        if(backing.contains(handler)){throw new IllegalStateException("自有load处理器重复超过清理预算");}
    }
    private static IllegalArgumentException invalid(){return new IllegalArgumentException("NEI load列表不是精确HideousLinkedList/CopyOnWrite拓扑");}
}
