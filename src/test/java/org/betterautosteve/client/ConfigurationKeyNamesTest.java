package org.betterautosteve.client;

import java.lang.reflect.InvocationTargetException;

public final class ConfigurationKeyNamesTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        ConfigurationKeyNames combo=new ConfigurationKeyNames(Combo.class);
        check("Shift + E".equals(combo.display(new Binding("Shift + E"),"E")),"组合键显示修饰键，不能只显示主键");
        check("Ctrl + F15".equals(combo.display(new Binding("Ctrl + F15"),"F15")),"直接复用原生组合键名称");
        check("E".equals(combo.display(new Object(),"E")),"未实现组合接口保留原版名称");
        check("未绑定".equals(new ConfigurationKeyNames(null).display(new Object(),"未绑定")),"未安装可选接口时保留原版未绑定名称");
        check("F15".equals(new ConfigurationKeyNames(null).display(new Binding("Shift + F15"),"F15")),"可选接口不存在不猜修饰键");
        boolean failed=false;
        try{combo.display(new ThrowingBinding(),"E");}catch(InvocationTargetException expected){failed=expected.getCause() instanceof IllegalStateException;}
        check(failed,"组合显示读取异常必须传播，不能静默显示错误主键");
        failed=false;try{combo.display(new Binding(null),"E");}catch(IllegalStateException expected){failed=true;}
        check(failed,"组合显示未知时不能假装主键显示正确");
        failed=false;try{combo.display(new Binding(""),"E");}catch(IllegalStateException expected){failed=true;}
        check(failed,"组合显示空字符串明确拒绝");
        failed=false;try{new ConfigurationKeyNames(MissingMethod.class);}catch(NoSuchMethodException expected){failed=true;}
        check(failed,"已安装接口缺少精确方法不走原版fallback");
        System.out.println("ConfigurationKeyNamesTest: "+checks+" checks");
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    public interface Combo { String controlling$getDisplayName(); }
    public interface MissingMethod { }
    public static final class Binding implements Combo {
        private final String name;
        Binding(String name){this.name=name;}
        public String controlling$getDisplayName(){return name;}
    }
    public static final class ThrowingBinding implements Combo {
        public String controlling$getDisplayName(){throw new IllegalStateException("显示读取失败");}
    }
}
