package org.betterautosteve.client;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;

/** 镜头授权与射线先验证加载状态，测试不需要游戏对象。 */
public final class ConfigurationCameraTest {
    private static int checks;
    private ConfigurationCameraTest() { }
    public static void main(String[] args) throws Exception {
        check(ConfigurationCamera.noTripod(Slot.NONE),"三脚架NONE显示为None仍按枚举常量识别");
        check(!ConfigurationCamera.noTripod(Slot.ONE),"其他三脚架即使显示为NONE也不能通过");
        check(!ConfigurationCamera.noTripod("NONE")&&!ConfigurationCamera.noTripod(null),"字符串或未知槽位不能冒充枚举");
        firstPersonPreference();
        Fake a=new Fake(); ConfigurationCamera camera=new ConfigurationCamera(a);
        ConfigurationCamera.Lease lease=camera.open();
        check(a.enables==1 && camera.valid(lease),"只启用自己取得的镜头");
        check(camera.dimension(lease)==0 && camera.playerPosition(lease)[0]==2 && camera.cameraPosition(lease)[0]==0.5,"相机与真实位置独立");
        int[] hit=camera.pick(lease);check(hit[1]==4 && hit[2]==5 && hit[3]==0 && hit[4]==4,"有界射线命中允许方块");
        check(a.reads==5 && a.loadedCalls==5,"每格先加载检查再读方块");
        camera.close(lease);camera.close(lease);check(a.disables==1 && !camera.valid(lease),"关闭幂等不残留许可");
        a=new Fake();a.active=true;rejected(new ConfigurationCamera(a));check(a.enables==0,"不接管外部Freecam");
        a=new Fake();a.render=new Object();rejected(new ConfigurationCamera(a));check(a.enables==0,"不覆盖其它渲染实体");
        a=new Fake();a.none=false;rejected(new ConfigurationCamera(a));
        a=new Fake();a.control=true;rejected(new ConfigurationCamera(a));
        a=new Fake();camera=new ConfigurationCamera(a);lease=camera.open();a.control=true;
        check(!camera.valid(lease),"玩家控制模式撤销配置");camera.close(lease);check(a.disables==0,"不关闭已被用户改变的控制模式");
        a=new Fake();camera=new ConfigurationCamera(a);lease=camera.open();a.controller=new Object();camera.close(lease);check(a.disables==0,"重连控制器不误关");
        a=new Fake();camera=new ConfigurationCamera(a);lease=camera.open();a.world=new Object();check(!camera.valid(lease),"跨世界失效");camera.close(lease);check(a.disables==0,"跨世界不关闭外部镜头");
        a=new Fake();camera=new ConfigurationCamera(a);lease=camera.open();a.player=new Object();check(!camera.valid(lease),"玩家替换失效");
        a=new Fake();camera=new ConfigurationCamera(a);lease=camera.open();a.render=new Object();camera.close(lease);check(a.disables==0,"第三方渲染实体不能覆盖");
        a=new Fake();a.unloaded=2;camera=new ConfigurationCamera(a);lease=camera.open();check(camera.pick(lease)==null && a.reads==2 && a.loadedCalls==3,"未知区块不读取不穿透");
        a=new Fake();a.obstruct=true;camera=new ConfigurationCamera(a);lease=camera.open();check(camera.pick(lease)==null && a.reads==0,"实体遮挡不穿透");
        a=new Fake();a.ray=new double[]{0.5,5.5,0.5,1,1,1};a.target=100;camera=new ConfigurationCamera(a);lease=camera.open();check(camera.pick(lease)==null && a.reads<=256,"对角射线有界");
        a=new Fake();a.ray=new double[]{0.5,5.5,0.5,Double.NaN,0,1};camera=new ConfigurationCamera(a);lease=camera.open();check(camera.pick(lease)==null && a.reads==0,"非有限射线不触世界");
        a=new Fake();a.ray=new double[]{0.5,5.5,0.5,0,0,0};camera=new ConfigurationCamera(a);lease=camera.open();check(camera.pick(lease)==null,"零方向拒绝");
        a=new Fake();a.refuseEnable=true;rejected(new ConfigurationCamera(a));check(a.disables==0,"启用被模组拒绝不假装成功");
        a=new Fake();a.throwAfterEnable=true;rejected(new ConfigurationCamera(a));check(a.disables==1 && !a.active,"启用后抛异常只回收本次拥有镜头");
        a=new Fake();a.throwAfterEnable=true;a.disableFails=true;camera=new ConfigurationCamera(a);rejected(camera);
        ConfigurationCamera.Lease cleanup=camera.pendingCleanup();
        check(cleanup!=null && !camera.valid(cleanup) && a.active,"启用后异常且回收失败保留句柄和清理门闩");
        a.disableFails=false;camera.close(cleanup);check(camera.pendingCleanup()==null && !a.active,"调用方取得失败句柄后可以精确重试清理");
        a=new Fake();camera=new ConfigurationCamera(a);lease=camera.open();a.disableNoop=true;
        boolean noopFailed=false;try{camera.close(lease);}catch(IllegalStateException expected){noopFailed=true;}
        check(noopFailed && camera.pendingCleanup()==lease && a.active && !camera.valid(lease),"disable无效不能假装关闭或释放门闩");
        a.disableNoop=false;camera.close(lease);check(camera.pendingCleanup()==null && !a.active,"disable无效后精确重试读回成功才能清理");
        a=new Fake();camera=new ConfigurationCamera(a);lease=camera.open();a.stateFails=true;
        boolean readFailed=false;try{camera.close(lease);}catch(IllegalStateException expected){readFailed=true;}
        check(readFailed && camera.pendingCleanup()==lease && !camera.valid(lease),"关闭前状态读取失败也先撤销许可并保留句柄");
        a.stateFails=false;camera.close(lease);check(camera.pendingCleanup()==null && !a.active,"状态读取恢复后精确清理");
        a=new Fake();camera=new ConfigurationCamera(a);lease=camera.open();a.stateFails=true;
        check(!camera.valid(lease),"valid读取异常只撤销选择不证明外部接管");
        boolean unknownHeld=false;try{camera.close(lease);}catch(IllegalStateException expected){unknownHeld=true;}
        check(unknownHeld && camera.pendingCleanup()==lease && a.active,"valid读取失败后close不能静默丢掉活动镜头");
        a.stateFails=false;camera.close(lease);check(camera.pendingCleanup()==null && !a.active,"未知读状态恢复后可清理已知原镜头");
        a=new Fake();a.failStateAfterEnable=true;camera=new ConfigurationCamera(a);rejected(camera);
        cleanup=camera.pendingCleanup();check(cleanup!=null && a.active,"启用后连续读失败保留不可选择的尝试上下文");
        a.stateFails=false;boolean unprovenHeld=false;try{camera.close(cleanup);}catch(IllegalStateException expected){unprovenHeld=true;}
        check(unprovenHeld && camera.pendingCleanup()==cleanup && a.disables==0,"从未取得确切镜头身份不能猜测关闭当前Freecam");
        a.active=false;a.render=a.player;camera.close(cleanup);check(camera.pendingCleanup()==null,"人工恢复原视角后才释放未知启用门闩");
        a=new Fake();a.failStateAfterEnable=true;a.throwAfterEnable=true;camera=new ConfigurationCamera(a);rejected(camera);
        cleanup=camera.pendingCleanup();check(cleanup!=null && a.active && !camera.valid(cleanup),"enable本身失败并连续读失败仍保留启用尝试");
        a.stateFails=false;a.controller=new Object();camera.close(cleanup);check(camera.pendingCleanup()==null && a.disables==0,"明确控制器更换才释放未知尝试且不关闭新控制器");
        a=new Fake();camera=new ConfigurationCamera(a);lease=camera.open();a.disableFails=true;
        boolean failed=false;try{camera.close(lease);}catch(IllegalStateException expected){failed=true;}
        check(failed && !camera.valid(lease),"关闭失败撤销选择但保留清理重试");a.disableFails=false;camera.close(lease);check(a.disables==2 && !a.active,"仅原拥有相机可以重试关闭");
        a=new Fake();camera=new ConfigurationCamera(a);lease=camera.open();a.control=true;check(!camera.valid(lease),"控制权变化立即撤销");a.control=false;
        check(!camera.valid(lease),"控制权恢复不复活旧许可");boolean restoredHeld=false;try{camera.close(lease);}catch(IllegalStateException expected){restoredHeld=true;}
        check(restoredHeld && a.disables==0 && camera.pendingCleanup()==lease,"控制权归属曾改变后不猜测夺回镜头或提前释放门闩");
        a=new Fake();camera=new ConfigurationCamera(a);lease=camera.open();a.none=false;check(!camera.valid(lease),"切换三脚架撤销许可");
        a=new Fake();camera=new ConfigurationCamera(a);lease=camera.open();a.dimension=1;check(!camera.valid(lease),"同对象切换维度也撤销许可");
        a=new Fake();a.ray=new double[]{0.5,5.5,0.5,-1,0,0};a.target=-4;camera=new ConfigurationCamera(a);lease=camera.open();check(camera.pick(lease)[1]==-4,"负坐标方向正确步进");
        a=new Fake();a.ray=new double[]{0.5,5.5,0.5,1,1,0};a.blocked="0,6,0";camera=new ConfigurationCamera(a);lease=camera.open();check(camera.pick(lease)==null,"对角交界不漏掉另一个接触格遮挡");
        longRangeSelection();
        a=new Fake();camera=new ConfigurationCamera(a);lease=camera.open();double[] display=camera.cameraPosition(lease);display[0]=100;
        check(camera.cameraPosition(lease)[0]==0.5,"显示位置不暴露内部可变数组");
        a=new Fake();ConfigurationCamera foreign=new ConfigurationCamera(a);check(!foreign.valid(lease),"其它适配器不能使用镜头许可");
        a=new Fake();camera=new ConfigurationCamera(a);lease=camera.open();final ConfigurationCamera owner=camera;final ConfigurationCamera.Lease token=lease;
        final List<Throwable> errors=new ArrayList<Throwable>();Thread other=new Thread(()->{try{owner.valid(token);}catch(Throwable e){errors.add(e);}});other.start();other.join();check(errors.size()==1,"只允许原客户端线程访问");
        System.out.println("ConfigurationCameraTest: "+checks+" checks");
    }
    private static void rejected(ConfigurationCamera c)throws Exception {boolean fail=false;try{c.open();}catch(IllegalStateException expected){fail=true;}check(fail,"无授权入口拒绝");}
    private static void firstPersonPreference()throws Exception {
        Field preference=PerspectiveFixture.class.getField("initialPerspective");
        for(Perspective original:Perspective.values()){
            PerspectiveFixture.initialPerspective=original;
            PerspectiveController controller=new PerspectiveController(preference);
            ConfigurationCamera.FirstPersonEnable scoped=new ConfigurationCamera.FirstPersonEnable(preference,Perspective.FIRST_PERSON,PerspectiveController.class.getMethod("enable"));
            scoped.enable(controller);
            check(controller.seen==Perspective.FIRST_PERSON,"原偏好为"+original+"时仅原生启用期间使用第一人称偏移");
            check(PerspectiveFixture.initialPerspective==original,"启用返回前恢复原偏好"+original);
            controller.fail=true;
            boolean failed=false;try{scoped.enable(controller);}catch(InvocationTargetException expected){failed=expected.getCause() instanceof IllegalStateException;}
            check(failed && PerspectiveFixture.initialPerspective==original,"原生启用异常也恢复原偏好"+original);
        }
        Field restricted=RestoreFailureFixture.class.getDeclaredField("initialPerspective");
        for(boolean enableFails:new boolean[]{false,true}){
            restricted.setAccessible(true);restricted.set(null,Perspective.THIRD_PERSON_MIRROR);
            PerspectiveController controller=new PerspectiveController(restricted);controller.breakRestore=true;controller.fail=enableFails;
            ConfigurationCamera.FirstPersonEnable scoped=new ConfigurationCamera.FirstPersonEnable(restricted,Perspective.FIRST_PERSON,PerspectiveController.class.getMethod("enable"));
            Fake a=new Fake();a.controller=controller;a.perspective=scoped;
            ConfigurationCamera camera=new ConfigurationCamera(a);
            ReflectiveOperationException failure=null;try{camera.open();}catch(ReflectiveOperationException expected){failure=expected;}
            check(failure!=null,"恢复失败不能返回成功镜头许可");
            check(!enableFails || failure instanceof InvocationTargetException && failure.getSuppressed().length>0,"启用与恢复同时失败保留原异常和恢复证据");
            ConfigurationCamera.Lease cleanup=camera.pendingCleanup();
            check(cleanup!=null && !camera.valid(cleanup),"偏好未恢复时保留不可选择的清理门闩");
            boolean held=false;try{camera.close(cleanup);}catch(IllegalAccessException expected){held=true;}
            check(held && camera.pendingCleanup()==cleanup,"再次恢复失败不能释放清理门闩");
            restricted.setAccessible(true);camera.close(cleanup);
            check(restricted.get(null)==Perspective.THIRD_PERSON_MIRROR && camera.pendingCleanup()==null && !a.active,"恢复权限后重试原偏好并回收自有镜头");
        }
        restricted.setAccessible(true);restricted.set(null,Perspective.THIRD_PERSON_MIRROR);
        PerspectiveController controller=new PerspectiveController(restricted);controller.breakRestore=true;
        ConfigurationCamera.FirstPersonEnable scoped=new ConfigurationCamera.FirstPersonEnable(restricted,Perspective.FIRST_PERSON,PerspectiveController.class.getMethod("enable"));
        Fake a=new Fake();a.controller=controller;a.perspective=scoped;
        ConfigurationCamera camera=new ConfigurationCamera(a);
        boolean restoreFailed=false;try{camera.open();}catch(IllegalAccessException expected){restoreFailed=true;}
        ConfigurationCamera.Lease cleanup=camera.pendingCleanup();
        check(restoreFailed && cleanup!=null,"首次恢复失败留下偏好债务及镜头清理上下文");
        restricted.setAccessible(true);restricted.set(null,Perspective.INSIDE);
        camera.close(cleanup);
        check(restricted.get(null)==Perspective.INSIDE,"重试保留外部后来设置的第三种偏好");
        check(camera.pendingCleanup()==null && !a.active && a.disables==1,"保留外部偏好后仍独立清理自有镜头");
        restricted.set(null,Perspective.THIRD_PERSON);scoped.restore();
        check(restricted.get(null)==Perspective.THIRD_PERSON,"外部接管偏好后清除旧债务不反复覆盖");
        restricted.setAccessible(false);
    }
    public enum Perspective { INSIDE,FIRST_PERSON,THIRD_PERSON,THIRD_PERSON_MIRROR }
    public static final class PerspectiveFixture { public static Perspective initialPerspective=Perspective.INSIDE; private PerspectiveFixture(){ } }
    private static final class RestoreFailureFixture { private static Perspective initialPerspective=Perspective.INSIDE; private RestoreFailureFixture(){ } }
    public static final class PerspectiveController {
        private final Field preference;private Perspective seen;private boolean fail,breakRestore;
        PerspectiveController(Field preference){this.preference=preference;}
        public void enable()throws IllegalAccessException {
            seen=(Perspective)preference.get(null);
            // 真实反射访问失败发生在返回后的恢复阶段，不用伪造异常替代Field.set。
            if(breakRestore){preference.setAccessible(false);}
            if(fail){throw new IllegalStateException("原生启用失败");}
        }
    }
    private static void longRangeSelection()throws Exception {
        Fake a=new Fake();a.target=50;
        ConfigurationCamera camera=new ConfigurationCamera(a);ConfigurationCamera.Lease lease=camera.open();
        int[] hit=camera.pick(lease);
        check(hit!=null&&hit[1]==50,"50格内目标可标记");
        check(camera.playerPosition(lease)[0]==2&&a.enables==1&&a.disables==0,"远端标记不移动真实玩家或改变镜头所有权");
        a=new Fake();a.ray=new double[]{0,5.5,0.5,1,0,0};a.target=50;camera=new ConfigurationCamera(a);lease=camera.open();
        hit=camera.pick(lease);check(hit!=null&&hit[1]==50,"射线恰好50格接触的方块可标记");
        a=new Fake();a.ray=new double[]{-0.000001,5.5,0.5,1,0,0};a.target=50;camera=new ConfigurationCamera(a);lease=camera.open();
        check(camera.pick(lease)==null,"超过50格的接触面不可标记");
        a=new Fake();a.target=51;camera=new ConfigurationCamera(a);lease=camera.open();
        check(camera.pick(lease)==null&&a.reads<=256,"50格外目标不读取且遍历有界");
        a=new Fake();a.ray=new double[]{0.5,5.5,0.5,-1,0,0};a.target=-50;camera=new ConfigurationCamera(a);lease=camera.open();
        hit=camera.pick(lease);check(hit!=null&&hit[1]==-50,"负向50格内目标可标记");
        a=new Fake();a.ray=new double[]{0.5,5.5,0.5,-1,0,0};a.target=-51;camera=new ConfigurationCamera(a);lease=camera.open();
        check(camera.pick(lease)==null,"负向50格外目标不可标记");
        a=longDiagonal();camera=new ConfigurationCamera(a);lease=camera.open();hit=camera.pick(lease);
        check(hit!=null&&hit[1]==28&&hit[2]==33&&hit[3]==28&&a.reads>64&&a.reads<=256,"长三轴对角不会被旧64格预算截断");
        for(int subset=1;subset<8;subset++){
            a=longDiagonal();a.blocked=(19+((subset&1)==0?0:1))+","+(24+((subset&2)==0?0:1))+","+(19+((subset&4)==0?0:1));
            camera=new ConfigurationCamera(a);lease=camera.open();
            check(camera.pick(lease)==null,"长三轴交界的接触格遮挡不可穿透："+subset);
        }
        a=longDiagonal();a.unloadedCell="20,24,19";camera=new ConfigurationCamera(a);lease=camera.open();
        check(camera.pick(lease)==null&&a.loadedCalls==a.reads+1,"长对角遇未加载接触格立即停止且不读取");
        a=new Fake();a.target=50;a.unloaded=40;camera=new ConfigurationCamera(a);lease=camera.open();
        check(camera.pick(lease)==null&&a.reads==40&&a.loadedCalls==41,"远端直线未加载格不读取不穿透");
    }
    private static Fake longDiagonal(){
        Fake value=new Fake();value.ray=new double[]{0.5,5.5,0.5,1,1,1};value.targetCell="28,33,28";return value;
    }
    private static void check(boolean ok,String message){checks++;if(!ok){throw new AssertionError(message);}}
    private enum Slot {
        NONE { @Override public String toString(){return "None";} },
        ONE { @Override public String toString(){return "NONE";} }
    }
    private static final class Fake implements ConfigurationCamera.Access {
        Object controller=new Object(),world=new Object(),player=new Object(),render=player,camera=new Object();
        boolean active,control,none=true,obstruct,refuseEnable,throwAfterEnable,disableFails,disableNoop,stateFails,failStateAfterEnable;int enables,disables,reads,loadedCalls,unloaded=-100,target=4,dimension;String blocked,targetCell,unloadedCell;
        double[] ray={0.5,5.5,0.5,1,0,0};
        ConfigurationCamera.FirstPersonEnable perspective;
        @Override public ConfigurationCamera.State state(){if(stateFails){throw new IllegalStateException("状态读取失败");}return new ConfigurationCamera.State(controller,world,player,render,active,control,none,render==camera,dimension);}
        @Override public void enable(Object c)throws ReflectiveOperationException {enables++;if(!refuseEnable){active=true;render=camera;}if(perspective!=null){perspective.enable(c);}if(failStateAfterEnable){stateFails=true;}if(throwAfterEnable){throw new IllegalStateException("启用后失败");}}
        @Override public void restorePreference()throws ReflectiveOperationException {if(perspective!=null){perspective.restore();}}
        @Override public void disable(Object c){disables++;if(disableFails){throw new IllegalStateException("关闭瞬时失败");}if(!disableNoop){active=false;render=player;}}
        @Override public double[] position(Object e){return e==player?new double[]{2,5,0}:new double[]{0.5,5.5,0.5};}
        @Override public double[] ray(Object e){return ray.clone();}
        @Override public boolean entitiesClear(Object w,Object p,Object c,double[] r){return !obstruct;}
        @Override public boolean loaded(Object w,int x,int y,int z){loadedCalls++;return x!=unloaded&&!(x+","+y+","+z).equals(unloadedCell);}
        @Override public int side(Object w,int x,int y,int z,double[] r){reads++;String cell=x+","+y+","+z;if(x==unloaded||cell.equals(unloadedCell)){throw new AssertionError("未加载读取");}if(cell.equals(blocked)){return -2;}return (targetCell==null?x==target:cell.equals(targetCell))?4:-1;}
    }
}
