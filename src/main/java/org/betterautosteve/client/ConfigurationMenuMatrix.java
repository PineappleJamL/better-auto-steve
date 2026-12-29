package org.betterautosteve.client;

import java.lang.reflect.Method;

/** 菜单矩阵调用使用整合包的同一状态栈，不能绕过渲染后端调用原生兼容矩阵。 */
final class ConfigurationMenuMatrix {
    interface Classes { Class<?> load(String name) throws ClassNotFoundException; }
    interface Drawing { void draw() throws ReflectiveOperationException; }
    private final Method push,pop,scale;
    ConfigurationMenuMatrix()throws ReflectiveOperationException {this(Class::forName);}
    ConfigurationMenuMatrix(Classes classes)throws ReflectiveOperationException {
        // Angelica使用后端矩阵栈；反射原生GL11会绕过重定向，core上下文可直接终止JVM。
        // 当前认证整合包必须提供该公开接口；缺失时失败，不能尝试未经认证的原生后备。
        Class<?> owner=classes.load("com.gtnewhorizons.angelica.glsm.GLSMMatrices");
        push=owner.getMethod("glPushMatrix");pop=owner.getMethod("glPopMatrix");
        scale=owner.getMethod("glScaled",double.class,double.class,double.class);
    }
    void draw(int zoom,Drawing drawing)throws ReflectiveOperationException {
        draw((double)zoom,drawing);
    }
    void draw(double zoom,Drawing drawing)throws ReflectiveOperationException {
        if(!Double.isFinite(zoom)||zoom<=0){throw new IllegalArgumentException("界面缩放无效");}
        push.invoke(null);
        try{scale.invoke(null,zoom,zoom,1.0);drawing.draw();}
        finally{pop.invoke(null);}
    }
}
