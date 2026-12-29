package org.betterautosteve.dev;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Map;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** 只用真实改变假库存的本地端口验证新夹具顺序和未知不补做，不运行游戏。 */
public final class DevFurnaceChainFixtureTest {
    private static int checks;
    private DevFurnaceChainFixtureTest(){}
    public static void main(String[] args)throws Exception {
        Fake fake=new Fake();DevFurnaceChainFixture fixture=new DevFurnaceChainFixture(fake);
        Map<String,Object> result=fixture.prepare(fake.player,"world");
        check(Boolean.TRUE.equals(result.get("testFixture")),"明确隔离初始设施，不是执行结果");
        check(fake.places==2&&fake.seeds==3,"只放箱炉并逐次种两原料和独立煤");
        check(fake.box[0]==fake.materials[0]&&fake.box[1]==fake.materials[1]&&fake.machine[1]==fake.materials[2],"真实端口库存改变");
        check(fake.machine[0]==null&&fake.machine[2]==null,"未投料也未生成产物");
        reject(fixture,fake);check(fake.places==2&&fake.seeds==3,"成功后不补料");
        for(int failure=1;failure<=9;failure++){
            fake=new Fake();fake.failure=failure;fixture=new DevFurnaceChainFixture(fake);
            reject(fixture,fake);int places=fake.places,seeds=fake.seeds;
            fake.failure=0;reject(fixture,fake);
            check(fake.places==places&&fake.seeds==seeds,"失败后不重建、不补料"+failure);
            if(failure==1||failure==2||failure==3){check(places==0&&seeds==0,"首写前变化零写"+failure);}
            if(failure==5){check(places==2&&seeds==0,"首seed前完整空库存门");}
            if(failure==6){check(seeds==1,"部分种料异常保留一件，不继续");}
            if(failure==7){check(seeds==1,"第一setter晚改视角不种第二件");}
        }
        fake=new Fake();fake.noSpace=true;fixture=new DevFurnaceChainFixture(fake);reject(fixture,fake);
        check(fake.places==0&&fake.seeds==0&&fake.safeReads<=100,"安全位搜索有界且不清障");
        fake=new Fake();fake.remote=true;fixture=new DevFurnaceChainFixture(fake);reject(fixture,fake);
        check(fake.places==0,"客户端世界拒");
        for(int late=10;late<=12;late++){
            fake=new Fake();fake.failure=late;fixture=new DevFurnaceChainFixture(fake);reject(fixture,fake);
            check(fake.seeds==0,"第二设施前或首种料前晚换实体不写库存"+late);
        }
        rawFields();
        System.out.println("DevFurnaceChainFixtureTest: "+checks+" checks passed");
    }
    private static void reject(DevFurnaceChainFixture fixture,Fake fake)throws Exception {
        try{fixture.prepare(fake.player,"world");throw new AssertionError("此夹具必须拒绝");}
        catch(ReflectiveOperationException expected){checks++;}
    }
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
    private static final class Fake implements DevFurnaceChainFixture.Access {
        final Object player=new Object(),world=new Object(),chest=new Object(),furnace=new Object(),otherWorld=new Object();
        final Object[] materials={new Object(),new Object(),new Object()},box=new Object[27],machine=new Object[3];
        Endpoint boxPoint,machinePoint;int places,seeds,safeReads,failure,contextReads;boolean noSpace,remote,changedPose;
        @Override public long nanoTime(){return 0;}
        @Override public DevFurnaceChainFixture.Context context(Object who){
            contextReads++;Object actual=failure==1&&contextReads>1||failure==8&&seeds>1?otherWorld:world;
            double yaw=changedPose?1:0;
            return new DevFurnaceChainFixture.Context(actual,0,new double[]{247.5,4,211.5,yaw,0},remote);
        }
        @Override public boolean safe(Object w,Endpoint point,boolean isChest){
            safeReads++;if(noSpace){return false;}
            if(failure==2&&safeReads>2){return false;}
            if(failure==3&&safeReads>2){changedPose=true;}
            return true;
        }
        @Override public boolean place(Object w,Endpoint point,boolean isChest)throws ReflectiveOperationException {
            places++;if(isChest){boxPoint=point;}else{machinePoint=point;}
            if(failure==4&&places==1){throw new ReflectiveOperationException("首块放置结果未知");}return true;
        }
        @Override public Object tile(Object w,Endpoint point,boolean isChest){
            if(failure==9&&places==2||failure==10&&places==2&&isChest||failure==11&&safeReads>3&&isChest
                    ||failure==12&&contextReads>6&&isChest){return null;}return isChest?chest:furnace;
        }
        @Override public Object[] materials(){return materials;}
        @Override public void verify(Object b,Object f,Object[] m,int seeded)throws ReflectiveOperationException {
            if(failure==5&&b!=null&&f!=null){throw new ReflectiveOperationException("完整空库存不符");}
            for(int index=0;index<27;index++){
                Object expected=index==0&&seeded>=1?materials[0]:index==1&&seeded>=2?materials[1]:null;
                if(box[index]!=expected){throw new ReflectiveOperationException("箱差量不符");}
            }
            if(machine[0]!=null||machine[2]!=null||machine[1]!=(seeded>=3?materials[2]:null)){throw new ReflectiveOperationException("炉差量不符");}
        }
        @Override public void seed(Object b,Object f,Object[] m,int stage)throws ReflectiveOperationException {
            seeds++;if(stage<2){box[stage]=m[stage];}else{machine[1]=m[2];}
            if(failure==6&&stage==0){throw new ReflectiveOperationException("首seed未知");}
            if(failure==7&&stage==0){changedPose=true;}
        }
    }
    private static void rawFields()throws Exception {
        Class<?> type=Class.forName("org.betterautosteve.dev.DevFurnaceChainFixture$Raw");
        Constructor<?> constructor=type.getDeclaredConstructor(Object.class,Class.class,Class.class,Class.class);constructor.setAccessible(true);
        Method unchanged=type.getDeclaredMethod("unchanged");unchanged.setAccessible(true);
        for(int mode=0;mode<10;mode++){
            Stack stack=new Stack();Object raw=constructor.newInstance(stack,Stack.class,Item.class,Delegate.class);
            check(Boolean.TRUE.equals(unchanged.invoke(raw)),"原始SRG字段可冻结");
            switch(mode){
                case 0:stack.field_151002_e=new Item();break;
                case 1:stack.field_77994_a=2;break;
                case 2:stack.field_77991_e=1;break;
                case 3:stack.field_77990_d=new Object();break;
                case 4:stack.delegate=new Delegate(stack.field_151002_e);break;
                case 5:stack.delegate.referant=new Item();break;
                case 6:stack.delegate.name=new String("minecraft:porkchop");break;
                case 7:stack.delegate.type=Object.class;break;
                case 8:stack.field_151002_e=null;break;
                default:stack.delegate=null;
            }
            check(Boolean.FALSE.equals(unchanged.invoke(raw)),"晚原地物品/委托/NBT字段变化拒"+mode);
        }
        Stack tagged=new Stack();tagged.field_77990_d=new Object();
        try{constructor.newInstance(tagged,Stack.class,Item.class,Delegate.class);throw new AssertionError("非空NBT必须拒");}
        catch(InvocationTargetException expected){check(expected.getCause() instanceof ReflectiveOperationException,"非空NBT明确拒绝");}
    }
    static final class Item {}
    static final class Delegate {
        Object referant;String name="minecraft:porkchop";Class<?> type=Item.class;
        Delegate(Item item){referant=item;}
    }
    static final class Stack {
        Item field_151002_e=new Item();int field_77994_a=1,field_77991_e;Object field_77990_d;
        Delegate delegate=new Delegate(field_151002_e);
    }
}
