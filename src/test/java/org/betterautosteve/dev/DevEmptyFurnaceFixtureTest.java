package org.betterautosteve.dev;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** 不加载游戏的空炉准备与只读观察边界测试。 */
public final class DevEmptyFurnaceFixtureTest {
    private static int checks;
    private DevEmptyFurnaceFixtureTest() {}
    public static void main(String[] arguments)throws Exception {
        if(arguments.length==1&&arguments[0].equals("srg-slots")){nativeSrgSlots();System.out.println("SRG slots checks passed");return;}
        if(arguments.length==1){lateSafeCallback(arguments[0].equals("late-world"));System.out.println("late-safe callback checks passed");return;}
        Fake fake=new Fake();DevEmptyFurnaceFixture fixture=new DevEmptyFurnaceFixture(fake);
        Map<String,Object> prepared=fixture.prepare(fake,"world");
        check(fake.placed==1&&fake.captured==0,"准备只放一炉，不调用Reader或写库存");
        check(Boolean.TRUE.equals(prepared.get("testFixture")),"准备结果标明隔离夹具");
        rejectPrepare(fixture,fake);check(fake.placed==1,"第二次准备零新增写入");
        Map<String,Object> result=fixture.observe(fake,"world");
        check(fake.captured==1&&fake.placed==1,"观察只调用产品Reader，不放置");
        check(result.get("independentBefore").equals(result.get("independentAfter")),"独立槽位与计时前后一致");
        immutable(result);immutable((Map<?,?>)result.get("station"));immutable((Map<?,?>)result.get("independentAfter"));
        fixture.observe(fake,"world");check(fake.placed==1&&fake.captured==2,"重复只读观察不重新准备");
        rejectObserve(fixture,new Object(),"world");rejectObserve(fixture,fake,"other");
        AtomicReference<Throwable> cross=new AtomicReference<Throwable>();final DevEmptyFurnaceFixture owned=fixture;final Fake player=fake;
        Thread thread=new Thread(()->{try{owned.observe(player,"world");}catch(Throwable error){cross.set(error);}});
        thread.start();thread.join(3000);check(cross.get() instanceof ReflectiveOperationException,"跨线程观察拒绝");

        fake=new Fake();fake.loaded=false;fixture=new DevEmptyFurnaceFixture(fake);rejectPrepare(fixture,fake);
        check(fake.reads==0&&fake.placed==0&&fake.exists<=49*3,"先检查loaded，最多49候选");
        fake.loaded=true;rejectPrepare(fixture,fake);check(fake.placed==0,"失败后的prepare不补做");
        fake=new Fake();fake.air=false;fixture=new DevEmptyFurnaceFixture(fake);rejectPrepare(fixture,fake);check(fake.placed==0,"非空气不清障");
        fake=new Fake();fake.support=false;fixture=new DevEmptyFurnaceFixture(fake);rejectPrepare(fixture,fake);check(fake.placed==0,"非白名单地面拒绝");
        fake=new Fake();fake.entities=false;fixture=new DevEmptyFurnaceFixture(fake);rejectPrepare(fixture,fake);check(fake.placed==0,"实体碰撞拒绝");
        fake=new Fake();fake.remote=true;fixture=new DevEmptyFurnaceFixture(fake);rejectPrepare(fixture,fake);check(fake.exists==0,"客户端世界不扫描");
        fake=new Fake();fake.badPosition=true;fixture=new DevEmptyFurnaceFixture(fake);rejectPrepare(fixture,fake);check(fake.exists==0,"NaN位置不扫描");
        fake=new Fake();fake.move=true;fixture=new DevEmptyFurnaceFixture(fake);rejectPrepare(fixture,fake);check(fake.placed==0,"放置前玩家变化拒绝");
        fake=new Fake();fake.race=true;fixture=new DevEmptyFurnaceFixture(fake);rejectPrepare(fixture,fake);check(fake.placed==0,"放置前候选变占位拒绝");
        fake=new Fake();fake.placeResult=false;fixture=new DevEmptyFurnaceFixture(fake);rejectPrepare(fixture,fake);rejectPrepare(fixture,fake);
        check(fake.placed==1,"setBlock失败不试第二处");rejectObserve(fixture,fake,"world");
        for(int index=0;index<6;index++){
            fake=new Fake();fake.values[index]=1;fixture=new DevEmptyFurnaceFixture(fake);rejectPrepare(fixture,fake);
            check(fake.placed==1&&fake.captured==0,"非空槽或非零原生字段拒绝"+index);rejectObserve(fixture,fake,"world");
        }
        fake=new Fake();fake.wrongTile=true;fixture=new DevEmptyFurnaceFixture(fake);rejectPrepare(fixture,fake);check(fake.placed==1,"非精确炉实体拒绝且不删除");
        fake=new Fake();fixture=new DevEmptyFurnaceFixture(fake);fixture.prepare(fake,"world");fake.changedWorld=true;rejectObserve(fixture,fake,"world");check(fake.captured==0,"换世界不调用Reader");
        fake=new Fake();fixture=new DevEmptyFurnaceFixture(fake);fixture.prepare(fake,"world");fake.replaced=true;rejectObserve(fixture,fake,"world");check(fake.captured==0,"原位置换炉不调用Reader");
        fake=new Fake();fixture=new DevEmptyFurnaceFixture(fake);fixture.prepare(fake,"world");fake.lateState=true;rejectObserve(fixture,fake,"world");check(fake.captured==1&&fake.placed==1,"Reader晚变化拒绝，不修库存");
        fake=new Fake();fixture=new DevEmptyFurnaceFixture(fake);fixture.prepare(fake,"world");fake.lateTile=true;rejectObserve(fixture,fake,"world");check(fake.captured==1,"Reader后换tile拒绝");
        fake=new Fake();fixture=new DevEmptyFurnaceFixture(fake);rejectObserve(fixture,fake,"world");check(fake.exists==0,"未prepare观察不扫描");
        fake=new Fake();fake.slowExists=true;fixture=new DevEmptyFurnaceFixture(fake);rejectPrepare(fixture,fake);
        check(fake.exists==1&&fake.reads==0&&fake.placed==0,"单次loaded回调超预算后零后续世界查询");
        for(String field:new String[]{"owner","boundPlayer","boundWorld","boundTile"}){
            check(DevEmptyFurnaceFixture.class.getDeclaredField(field).getType()==java.lang.ref.WeakReference.class,
                    "长期工具不强持已退出游戏对象："+field);
        }
        lateSafeCallback(false);lateSafeCallback(true);nativeSrgSlots();
        System.out.println("DevEmptyFurnaceFixtureTest: "+checks+" checks passed");
    }
    private static void nativeSrgSlots()throws Exception {
        Class<?> access=Class.forName(DevEmptyFurnaceFixture.class.getName()+"$ReflectiveAccess");
        java.lang.reflect.Method slots=access.getDeclaredMethod("nativeSlots",Object.class,Class.class);slots.setAccessible(true);
        SrgOnly tile=new SrgOnly();
        check(slots.invoke(null,tile,Object.class)==tile.field_145957_n,"实际原生字段辅助必须读n三槽，而非k静态侧槽");
        tile.field_145957_n=new Object[2];rejectNativeSlots(slots,tile,"非三槽长度仍拒绝");
        tile.field_145957_n=null;rejectNativeSlots(slots,tile,"空数组仍拒绝");
        tile.field_145957_n=new String[3];rejectNativeSlots(slots,tile,"非精确原生数组类型仍拒绝");
        rejectNativeSlots(slots,new SideOnly(),"只有旧k侧槽字段不能授权观察");
    }
    private static void rejectNativeSlots(java.lang.reflect.Method slots,Object tile,String reason)throws Exception {
        try{slots.invoke(null,tile,Object.class);throw new AssertionError(reason);}
        catch(java.lang.reflect.InvocationTargetException expected){check(expected.getCause() instanceof ReflectiveOperationException,reason);}
    }
    private static final class SrgOnly {
        private Object[] field_145957_n=new Object[3];
        private static final int[] field_145962_k={0};
    }
    private static final class SideOnly {private static final int[] field_145962_k={0};}
    private static void lateSafeCallback(boolean world)throws Exception {
        Fake fake=new Fake();fake.lateWorld=world;fake.lateMove=!world;
        DevEmptyFurnaceFixture fixture=new DevEmptyFurnaceFixture(fake);rejectPrepare(fixture,fake);
        check(fake.safeChecks==2&&fake.placed==0,"安全回调返回true却改变"+(world?"世界":"位置")+"时必须在首写前拒绝");
        rejectPrepare(fixture,fake);check(fake.placed==0,"晚回调拒绝后仍不补做");
    }
    private static void rejectPrepare(DevEmptyFurnaceFixture fixture,Fake fake)throws Exception {
        try{fixture.prepare(fake,"world");throw new AssertionError("应拒绝准备");}catch(ReflectiveOperationException expected){checks++;}
    }
    private static void rejectObserve(DevEmptyFurnaceFixture fixture,Object player,String key)throws Exception {
        try{fixture.observe(player,key);throw new AssertionError("应拒绝观察");}catch(ReflectiveOperationException expected){checks++;}
    }
    private static void immutable(Map<?,?> value){try{value.clear();throw new AssertionError("结果必须不可变");}catch(UnsupportedOperationException expected){checks++;}}
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
    private static final class Fake implements DevEmptyFurnaceFixture.Access {
        final Object world=new Object(),tile=new Object(),otherTile=new Object();
        boolean loaded=true,air=true,support=true,entities=true,placeResult=true,remote,badPosition,move,race,wrongTile,changedWorld,replaced,lateState,lateTile,slowExists,lateMove,lateWorld;
        long nanos;
        int placed,captured,reads,exists,positions,safeChecks;int[] values=new int[6];
        @Override public Object world(Object player){return changedWorld?new Object():world;}
        @Override public boolean remote(Object world){return remote;}
        @Override public int dimension(Object world){return 0;}
        @Override public double[] position(Object player){positions++;return new double[]{badPosition?Double.NaN:move&&positions>1?9.5:8.5,64,8.5,8.5,65.62,8.5};}
        @Override public long nanoTime(){return nanos;}
        @Override public boolean exists(Object world,int x,int y,int z){exists++;if(slowExists){nanos+=60000000L;}return loaded;}
        @Override public boolean air(Object world,int x,int y,int z){reads++;return air;}
        @Override public boolean support(Object world,int x,int y,int z){reads++;return support;}
        @Override public boolean entityFree(Object world,int x,int y,int z){
            reads++;safeChecks++;if(safeChecks==2){if(lateMove){move=true;}if(lateWorld){changedWorld=true;}}
            return entities&&(!race||safeChecks==1);
        }
        @Override public boolean place(Object world,Endpoint station){placed++;return placeResult;}
        @Override public Object tile(Object world,Endpoint station){return wrongTile?null:replaced?otherTile:tile;}
        @Override public int[] state(Object tile){return values.clone();}
        @Override public Map<String,Object> capture(Object player,String worldKey,Endpoint station){
            captured++;if(lateState){values[3]=1;}if(lateTile){replaced=true;}
            return Collections.<String,Object>singletonMap("executable",false);
        }
    }
}
