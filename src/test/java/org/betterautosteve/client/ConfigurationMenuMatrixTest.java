package org.betterautosteve.client;

import java.lang.reflect.InvocationTargetException;

public final class ConfigurationMenuMatrixTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Matrices.reset();int[] loads={0};
        ConfigurationMenuMatrix matrix=new ConfigurationMenuMatrix(name->{
            loads[0]++;
            return "com.gtnewhorizons.angelica.glsm.GLSMMatrices".equals(name)?Matrices.class:NativeTrap.class;
        });
        matrix.draw(2,()->check(Matrices.depth==1&&Matrices.x==2.0&&Matrices.y==2.0&&Matrices.z==1.0,"绘制时处于同一后端的放大矩阵内"));
        check(loads[0]==1&&Matrices.pushes==1&&Matrices.pops==1&&Matrices.depth==0,"只解析一个后端且成功绘制后恢复栈");
        matrix.draw(2,()->{});check(loads[0]==1,"每帧不重新解析矩阵后端");
        matrix.draw(0.4,()->check(Matrices.x==0.4&&Matrices.y==0.4&&Matrices.z==1.0,"关系图小数缩放仍用同一Angelica后端"));
        for(double invalid:new double[]{0,-1,Double.NaN,Double.POSITIVE_INFINITY}){
            int pushes=Matrices.pushes;boolean rejected=false;try{matrix.draw(invalid,()->{throw new AssertionError("无效缩放不能绘制");});}
            catch(IllegalArgumentException expected){rejected=true;}check(rejected&&Matrices.pushes==pushes,"无效缩放不碰矩阵栈");
        }
        Matrices.reset();Matrices.failScale=true;
        boolean failed=false;try{matrix.draw(2,()->{throw new AssertionError("缩放失败不能绘制");});}
        catch(InvocationTargetException expected){failed=expected.getCause() instanceof IllegalStateException;}
        check(failed&&Matrices.pops==1&&Matrices.depth==0,"缩放失败仍恢复已压入的后端矩阵");
        Matrices.reset();
        failed=false;try{matrix.draw(2,()->{throw new ReflectiveOperationException("绘制读取失败");});}
        catch(ReflectiveOperationException expected){failed="绘制读取失败".equals(expected.getMessage());}
        check(failed&&Matrices.pops==1&&Matrices.depth==0,"绘制反射失败仍恢复矩阵并传播原错误");
        Matrices.reset();failed=false;
        try{matrix.draw(2,()->{throw new IllegalStateException("绘制失败");});}
        catch(IllegalStateException expected){failed=true;}
        check(failed&&Matrices.pops==1&&Matrices.depth==0,"绘制运行时失败仍恢复矩阵");
        Matrices.reset();failed=false;
        try{matrix.draw(2,()->{throw new LinkageError("绘制接口失效");});}
        catch(LinkageError expected){failed=true;}
        check(failed&&Matrices.pops==1&&Matrices.depth==0,"绘制链接失败仍恢复矩阵");
        Matrices.reset();Matrices.failPush=true;failed=false;
        try{matrix.draw(2,()->{throw new AssertionError("压栈失败不能绘制");});}
        catch(InvocationTargetException expected){failed=expected.getCause() instanceof IllegalStateException;}
        check(failed&&Matrices.pops==0&&Matrices.depth==0,"压栈失败不弹出调用方原有矩阵");
        int[] missingLoads={0};failed=false;
        try{new ConfigurationMenuMatrix(name->{missingLoads[0]++;throw new ClassNotFoundException(name);});}
        catch(ClassNotFoundException expected){failed=true;}
        check(failed&&missingLoads[0]==1,"已认证矩阵后端缺失时安全失败，不回退到原生GL");
        failed=false;try{new ConfigurationMenuMatrix(name->Object.class);}
        catch(NoSuchMethodException expected){failed=true;}
        check(failed,"已认证后端签名缺失时初始化失败，不尝试原生GL后备");
        System.out.println("ConfigurationMenuMatrixTest: "+checks+" checks");
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    public static final class NativeTrap {
        public static void glPushMatrix(){throw new AssertionError("原生GL矩阵会使Small菜单终止JVM");}
        public static void glPopMatrix(){throw new AssertionError("不能混用原生矩阵栈");}
        public static void glScaled(double x,double y,double z){throw new AssertionError("不能绕过后端缩放");}
    }
    public static final class Matrices {
        static int depth,pushes,pops;static double x,y,z;static boolean failScale,failPush;
        static void reset(){depth=0;pushes=0;pops=0;x=0;y=0;z=0;failScale=false;failPush=false;}
        public static void glPushMatrix(){if(failPush){throw new IllegalStateException("后端压栈失败");}pushes++;depth++;}
        public static void glPopMatrix(){pops++;depth--;}
        public static void glScaled(double a,double b,double c){if(failScale){throw new IllegalStateException("后端缩放失败");}x=a;y=b;z=c;}
    }
}
