package org.betterautosteve.client;

import java.lang.reflect.Method;

/** 可选Controlling只负责显示组合键，不改变原生计数或按住释放规则。 */
final class ConfigurationKeyNames {
    private final Class<?> comboType;
    private final Method displayName;
    ConfigurationKeyNames()throws ReflectiveOperationException {this(optionalCombo());}
    ConfigurationKeyNames(Class<?> comboType)throws NoSuchMethodException {
        this.comboType=comboType;
        displayName=comboType==null?null:comboType.getMethod("controlling$getDisplayName");
    }
    private static Class<?> optionalCombo() {
        try{return Class.forName("com.blamejared.controlling.keybinding.ComboKeyBinding");}
        catch(ClassNotFoundException absent){return null;}
    }
    String display(Object binding,String fallback)throws ReflectiveOperationException {
        if(comboType==null||!comboType.isInstance(binding)){return fallback;}
        // 已安装接口调用失败必须进入现有安全停止，不用缺失修饰键的主键文案掩盖错误。
        Object value=displayName.invoke(binding);
        if(!(value instanceof String)||((String)value).isEmpty()){throw new IllegalStateException("组合键显示名称不可用");}
        return (String)value;
    }
}
