package org.betterautosteve.dev;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** 固定箱料与独立燃料测试；不伪造Minecraft类或启动游戏。 */
public final class DevFurnaceMaterialFixtureTest {
    private static int checks;
    private DevFurnaceMaterialFixtureTest(){}
    public static void main(String[] arguments)throws Exception {
        if(arguments.length==1){if(arguments[0].equals("late-fuel")){lateFuel();}else{nativeShapes();}System.out.println("Native helper checks passed");return;}
        Fake fake=new Fake();DevFurnaceMaterialFixture fixture=new DevFurnaceMaterialFixture(fake);
        Map<String,Object> result=fixture.prepare(fake,"world");
        check(fake.placed==2&&fake.seeded==2,"只准备一箱一炉、牛肉和独立煤各1");
        check(fake.box[0]==1&&fake.furnace[0]==0&&fake.furnace[1]==1&&fake.furnace[2]==0,"原料留箱，炉只有燃料");
        check(Integer.valueOf(900).equals(result.get("nativeFuelBurnTime")),"燃时来自原生查询而非硬写煤常数");
        check(Boolean.FALSE.equals(result.get("executable")),"夹具不授予机器执行");
        immutable(result);rejectPrepare(fixture,fake);check(fake.placed==2&&fake.seeded==2,"成功后不能补料");
        result=fixture.observe(fake,"world");
        check(result.get("independentBefore").equals(result.get("independentAfter")),"完整独立前后快照相等");
        check(fake.captured==1&&fake.placed==2&&fake.seeded==2,"观察只调用Reader");
        fixture.observe(fake,"world");check(fake.captured==2,"只读观察可重复");
        rejectObserve(fixture,new Object(),"world");rejectObserve(fixture,fake,"other");
        AtomicReference<Throwable> cross=new AtomicReference<Throwable>();final DevFurnaceMaterialFixture owned=fixture;final Fake player=fake;
        Thread thread=new Thread(()->{try{owned.observe(player,"world");}catch(Throwable error){cross.set(error);}});thread.start();thread.join(3000);
        check(cross.get() instanceof ReflectiveOperationException,"跨线程观察拒绝");
        for(String mode:new String[]{"unloaded","air","support","entities","neighbor","world","nan","slow","query","bad-fuel"}){
            fake=new Fake();fake.mode=mode;fixture=new DevFurnaceMaterialFixture(fake);rejectPrepare(fixture,fake);
            check(fake.placed==0&&fake.seeded==0,"初始不可信零写："+mode);rejectPrepare(fixture,fake);
        }
        for(String mode:new String[]{"late-move","late-world","late-dimension"}){
            fake=new Fake();fake.mode=mode;fixture=new DevFurnaceMaterialFixture(fake);rejectPrepare(fixture,fake);
            check(fake.placed==0,"最后安全回调改变上下文不得首写："+mode);
        }
        for(String mode:new String[]{"place-fail","wrong-tile","nonempty","seed-fail","seed-race","second-place-world"}){
            fake=new Fake();fake.mode=mode;fixture=new DevFurnaceMaterialFixture(fake);rejectPrepare(fixture,fake);
            int placements=fake.placed,seeds=fake.seeded;rejectPrepare(fixture,fake);
            check(fake.placed==placements&&fake.seeded==seeds,"部分失败不补做："+mode);rejectObserve(fixture,fake,"world");
        }
        for(int index=0;index<3;index++){
            fake=new Fake();fake.timers[index]=1;fixture=new DevFurnaceMaterialFixture(fake);rejectPrepare(fixture,fake);
            check(fake.seeded==0,"原生非零计时不种料："+index);
        }
        for(String mode:new String[]{"observe-world","observe-move","observe-tile","observe-state","observe-box","observe-slow"}){
            fake=new Fake();fixture=new DevFurnaceMaterialFixture(fake);fixture.prepare(fake,"world");fake.mode=mode;rejectObserve(fixture,fake,"world");
            check(fake.seeded==2&&fake.placed==2,"观察失败不修改现场："+mode);
        }
        fake=new Fake();fixture=new DevFurnaceMaterialFixture(fake);rejectObserve(fixture,fake,"world");check(fake.exists==0,"未绑定观察零扫描");
        for(String field:new String[]{"owner","boundPlayer","boundWorld","boundChest","boundFurnace"}){
            check(DevFurnaceMaterialFixture.class.getDeclaredField(field).getType()==java.lang.ref.WeakReference.class,"长期绑定弱引用："+field);
        }
        nativeShapes();lateFuel();
        System.out.println("DevFurnaceMaterialFixtureTest: "+checks+" checks passed");
    }
    private static void lateFuel()throws Exception {
        Class<?> raw=Class.forName(DevFurnaceMaterialFixture.class.getName()+"$Raw");
        java.lang.reflect.Constructor<?> constructor=raw.getDeclaredConstructor(Object.class,Class.class,Class.class,Class.class);constructor.setAccessible(true);
        Class<?> array=java.lang.reflect.Array.newInstance(raw,0).getClass();
        java.lang.reflect.Method verify=DevFurnaceMaterialFixture.class.getDeclaredMethod("verifyMaterialQueries",array);verify.setAccessible(true);
        for(int changed:new int[]{3,4,2,0,1,5}){
            NativeStack[] stacks=new NativeStack[6];Object guards=java.lang.reflect.Array.newInstance(raw,6);
            for(int i=0;i<6;i++){stacks[i]=new NativeStack();java.lang.reflect.Array.set(guards,i,constructor.newInstance(stacks[i],NativeStack.class,NativeItem.class,NativeDelegate.class));}
            verify.invoke(null,guards);
            stacks[changed].field_77994_a=2;
            try{verify.invoke(null,guards);throw new AssertionError("晚fuel callback改变早前配方/共享结果/副本必须拒绝，guard="+changed);}
            catch(java.lang.reflect.InvocationTargetException error){check(error.getCause() instanceof ReflectiveOperationException,"所有已查询栈的终检："+changed);}
        }
    }
    private static final class NativeItem {}
    private static final class NativeDelegate {private Object referant;private String name="fixture";private Class<?> type=NativeItem.class;NativeDelegate(Object item){referant=item;}}
    private static final class NativeStack {
        private final NativeItem field_151002_e=new NativeItem();private int field_77994_a=1,field_77991_e;
        private Object field_77990_d;private final NativeDelegate delegate=new NativeDelegate(field_151002_e);
    }
    private static void nativeShapes()throws Exception {
        Class<?> access=Class.forName(DevFurnaceMaterialFixture.class.getName()+"$ReflectiveAccess");
        java.lang.reflect.Method slots=access.getDeclaredMethod("nativeSlots",Object.class,boolean.class,Class.class);slots.setAccessible(true);
        SrgChest chest=new SrgChest();Object[] observed=(Object[])slots.invoke(null,chest,false,Object.class);
        check(observed.length==27,"真实原版箱构造backing36、可见27，不得把36误拒或发布额外槽");
        chest.field_145985_p=new Object[27];check(((Object[])slots.invoke(null,chest,false,Object.class)).length==27,"真实NBT读回27同样有效");
        chest.field_145985_p=new Object[36];chest.field_145985_p[35]=new Object();rejectNative(slots,chest,false,"不可见尾槽非空必须拒绝");
        chest.field_145985_p=new Object[28];rejectNative(slots,chest,false,"未知箱数组长度拒绝");
        chest.field_145985_p=new String[27];rejectNative(slots,chest,false,"未知箱数组类型拒绝");
        SrgFurnace furnace=new SrgFurnace();check(slots.invoke(null,furnace,true,Object.class)==furnace.field_145957_n,"炉读取n三槽而不是k静态侧槽");
        furnace.field_145957_n=new Object[2];rejectNative(slots,furnace,true,"非三槽炉仍拒绝");
        furnace.field_145957_n=null;rejectNative(slots,furnace,true,"空炉数组拒绝");
        furnace.field_145957_n=new String[3];rejectNative(slots,furnace,true,"未知炉数组类型拒绝");
    }
    private static void rejectNative(java.lang.reflect.Method method,Object tile,boolean furnace,String reason)throws Exception {
        try{method.invoke(null,tile,furnace,Object.class);throw new AssertionError(reason);}
        catch(java.lang.reflect.InvocationTargetException error){check(error.getCause() instanceof ReflectiveOperationException,reason);}
    }
    private static final class SrgChest {private Object[] field_145985_p=new Object[36];}
    private static final class SrgFurnace {private Object[] field_145957_n=new Object[3];private static final int[] field_145962_k={0};}
    private static void rejectPrepare(DevFurnaceMaterialFixture fixture,Fake fake)throws Exception {
        try{fixture.prepare(fake,"world");throw new AssertionError("应拒绝准备："+fake.mode);}catch(ReflectiveOperationException expected){checks++;}
    }
    private static void rejectObserve(DevFurnaceMaterialFixture fixture,Object player,String key)throws Exception {
        try{fixture.observe(player,key);throw new AssertionError("应拒绝观察");}catch(ReflectiveOperationException expected){checks++;}
    }
    private static void immutable(Map<?,?> value){try{value.clear();throw new AssertionError("结果必须不可变");}catch(UnsupportedOperationException expected){checks++;}}
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
    private static final class Fake implements DevFurnaceMaterialFixture.Access {
        final Object world=new Object(),chest=new Object(),tile=new Object(),beef=new Object(),coal=new Object();
        String mode="";int placed,seeded,exists,captured,safeChecks;long nanos;
        final int[] box=new int[27],furnace=new int[3],timers=new int[3];
        @Override public long nanoTime(){return nanos;}
        @Override public Object world(Object player){return mode.equals("observe-world")||mode.equals("late-world")&&safeChecks>=3||mode.equals("second-place-world")&&placed==1?new Object():world;}
        @Override public boolean remote(Object world){return mode.equals("world");}
        @Override public int dimension(Object world){return mode.equals("late-dimension")&&safeChecks>=3?1:0;}
        @Override public double[] position(Object player){return new double[]{mode.equals("nan")?Double.NaN:mode.equals("observe-move")||mode.equals("late-move")&&safeChecks>=3?40:8.5,64,8.5};}
        @Override public boolean exists(Object world,int x,int y,int z){exists++;if(mode.equals("slow")){nanos+=60000000L;}return !mode.equals("unloaded");}
        @Override public boolean air(Object world,int x,int y,int z){return !mode.equals("air");}
        @Override public boolean support(Object world,int x,int y,int z){return !mode.equals("support");}
        @Override public boolean entityFree(Object world,int x,int y,int z){safeChecks++;return !mode.equals("entities");}
        @Override public boolean chest(Object world,int x,int y,int z){return mode.equals("neighbor");}
        @Override public boolean place(Object world,Endpoint station,boolean furnace){placed++;return !mode.equals("place-fail");}
        @Override public Object tile(Object world,Endpoint station,boolean furnace){return mode.equals("wrong-tile")||mode.equals("observe-tile")?null:furnace?tile:chest;}
        @Override public Object[] materials()throws ReflectiveOperationException {if(mode.equals("query")){throw new ReflectiveOperationException("配方查询不符");}return new Object[]{beef,coal};}
        @Override public int fuelTime(){return mode.equals("bad-fuel")?0:900;}
        @Override public Map<String,Object> state(Object chest,Object tile){
            List<Object> slots=new ArrayList<Object>();for(int i=0;i<27;i++){slots.add(item(box[i]==0?null:"14:minecraft:beef:0:null",box[i]));}
            List<Object> machine=new ArrayList<Object>();for(int i=0;i<3;i++){machine.add(item(furnace[i]==0?null:"14:minecraft:coal:0:null",furnace[i]));}
            if(mode.equals("nonempty")){slots.set(6,item("14:minecraft:beef:0:null",1));}
            if(mode.equals("seed-race")&&seeded==1){machine.set(1,item("14:minecraft:coal:0:null",2));}
            Map<String,Object> result=new LinkedHashMap<String,Object>();result.put("chestSlots",Collections.unmodifiableList(slots));result.put("furnaceSlots",Collections.unmodifiableList(machine));
            result.put("burnTime",timers[0]);result.put("currentItemBurnTime",timers[1]);result.put("cookTime",timers[2]);return Collections.unmodifiableMap(result);
        }
        @Override public void seed(Object inventory,int slot,Object material)throws ReflectiveOperationException {
            seeded++;if(mode.equals("seed-fail")){throw new ReflectiveOperationException("种料失败");}
            if(inventory==chest&&material==beef&&slot==0){box[0]=1;}else if(inventory==tile&&material==coal&&slot==1){furnace[1]=1;}else{throw new AssertionError("非法种料");}
        }
        @Override public Map<String,Object> capture(Object player,String key,Endpoint station){
            captured++;if(mode.equals("observe-state")){timers[0]=1;}if(mode.equals("observe-box")){box[2]=1;}if(mode.equals("observe-slow")){nanos+=60000000L;}
            return Collections.<String,Object>singletonMap("executable",false);
        }
        private static Map<String,Object> item(String identity,int count){Map<String,Object> result=new LinkedHashMap<String,Object>();result.put("identity",identity);result.put("count",count);return Collections.unmodifiableMap(result);}
    }
}
