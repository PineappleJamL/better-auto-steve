package org.betterautosteve.dev;

import java.util.Map;
import org.betterautosteve.plan.ExecutionPlan;
import java.util.Collections;

public final class DevFluidLogisticsFixtureTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        initialBattery();
        rainEnvironment();
        Fake fake=new Fake();DevFluidLogisticsFixture fixture=new DevFluidLogisticsFixture(fake);
        Map<String,Object> result=fixture.prepare(fake.player,"world",plan(),()->{});
        check(fake.roofPlaces>0&&fake.roofedBeforeMachine,"GT设施必须在完整防雨顶认证之后才放置");
        check(fake.places==4&&fake.seeds==4,"只放四设施并预置四资源");
        check(fake.box[0]==fake.supplies[0]&&fake.box[1]==fake.supplies[1]&&fake.mixer[1]==fake.supplies[2]&&fake.water==1000,"空桶和材料仅来源箱、电池仅机器槽1、水仅源罐");
        for(Object value:fake.iron){check(value==null,"27槽去向完全空");}
        check(fake.mixer[5]==null&&fake.mixer[11]==null,"不投料或造产物");
        check(Boolean.FALSE.equals(result.get("executable")),"预置不授执行权限");
        reject(fixture,fake);check(fake.places==4&&fake.seeds==4,"成功后不得补料重建");
        for(int failure=1;failure<=8;failure++){
            fake=new Fake();fake.failure=failure;fixture=new DevFluidLogisticsFixture(fake);reject(fixture,fake);
            int places=fake.places,seeds=fake.seeds;fake.failure=0;reject(fixture,fake);
            check(places==fake.places&&seeds==fake.seeds,"失败后不能续做："+failure);
            if(failure==1||failure==2){check(places==0&&seeds==0,"身份或安全首写前变化零写");}
            if(failure==6){check(seeds==1,"部分种料未知不种下一份");}
        }
        fake=new Fake();fake.noSpace=true;fixture=new DevFluidLogisticsFixture(fake);reject(fixture,fake);
        check(fake.places==0&&fake.safeReads<250,"有界找空位，不挖地");
        for(int phase=0;phase<2;phase++){
            final Fake late=new Fake();final int point=phase;DevFluidLogisticsFixture guarded=new DevFluidLogisticsFixture(late);
            try{guarded.prepare(late.player,"world",plan(),()->{if(point==0&&late.places>=1||point==1&&late.seeds>=1){throw new ReflectiveOperationException("epoch changed");}});
                throw new AssertionError("晚scope必须拒绝");}catch(ReflectiveOperationException expected){checks++;}
            check(point==0?late.places==1&&late.seeds==0:late.places==4&&late.seeds==1,"每个写入之间重核scope");reject(guarded,late);
        }
        for(int invalid=0;invalid<15;invalid++){
            fake=new Fake();fixture=new DevFluidLogisticsFixture(fake);
            try{fixture.prepare(fake.player,"world",invalidPlan(invalid),()->{});throw new AssertionError("错误计划必须首写前拒绝："+invalid);}
            catch(ReflectiveOperationException expected){checks++;}
            check(fake.places==0&&fake.seeds==0,"错误计划零世界效果："+invalid);
            reject(fixture,fake);
        }
        Object water=new Object();FluidDelegate delegate=new FluidDelegate(water,"water");
        check(DevFluidLogisticsFixture.matchesWaterDelegate(delegate,water,FluidDelegate.class),"正规流体委托使用fluid/name字段，不套物品referant/type协议");
        delegate.fluid=new Object();check(!DevFluidLogisticsFixture.matchesWaterDelegate(delegate,water,FluidDelegate.class),"正规委托重新绑定其它流体拒绝");
        delegate.fluid=water;delegate.name="other";check(!DevFluidLogisticsFixture.matchesWaterDelegate(delegate,water,FluidDelegate.class),"正规流体委托名称改变拒绝");
        check(!DevFluidLogisticsFixture.matchesWaterDelegate(new Object(),water,FluidDelegate.class),"未知委托类型不读取未知字段");
        System.out.println("DevFluidLogisticsFixtureTest: "+checks+" checks");
    }
    private static void rainEnvironment()throws Exception {
        HeightWorld world=new HeightWorld();world.heights.put("0:0",7);
        check(!DevFluidLogisticsFixture.rainShieldFields(world,0,4,0),"单柱屋顶不能保护GT四邻列");
        for(int[] offset:new int[][]{{0,-1},{0,1},{-1,0},{1,0}}){world.heights.put(offset[0]+":"+offset[1],5);}
        world.heights.put("0:0",6);world.calls=0;
        check(DevFluidLogisticsFixture.rainShieldFields(world,0,4,0)&&world.calls==5,"精确本列Y+2与四邻Y+1阈值只读取五列环境");
        for(String column:new String[]{"0:0","0:-1","0:1","-1:0","1:0"}){
            int old=world.heights.get(column);world.heights.put(column,old-1);
            check(!DevFluidLogisticsFixture.rainShieldFields(world,0,4,0),"任一检查列少一格均拒绝："+column);world.heights.put(column,old);
        }
        for(int failure=1;failure<=10;failure++){
            Fake fake=new Fake();fake.roofFailure=failure;DevFluidLogisticsFixture fixture=new DevFluidLogisticsFixture(fake);reject(fixture,fake);
            int roofs=fake.roofPlaces,places=fake.places,seeds=fake.seeds;fake.roofFailure=0;reject(fixture,fake);
            check(roofs==fake.roofPlaces&&places==fake.places&&seeds==fake.seeds,"屋顶失败/未知不重放或补建："+failure);
            if(failure<=5||failure==8||failure==9||failure==10){check(places==0&&seeds==0,"全屋顶未确认之前零设施/材料："+failure);}
            if(failure==6){check(places==1&&seeds==0,"设施间屋顶改变停止后续放机");}
            if(failure==7){check(seeds==1,"种料间屋顶改变不继续种下一份");}
        }
        final Fake stopped=new Fake();DevFluidLogisticsFixture fixture=new DevFluidLogisticsFixture(stopped);
        try{fixture.prepare(stopped.player,"world",plan(),()->{if(stopped.roofPlaces==1){throw new ReflectiveOperationException("scope changed after roof");}});throw new AssertionError("屋顶之间也核scope");}
        catch(ReflectiveOperationException expected){checks++;}
        check(stopped.roofPlaces==1&&stopped.places==0&&stopped.seeds==0,"第一块屋顶后scope失效不再写");reject(fixture,stopped);
        Fake valid=new Fake();Map<String,Object> report=new DevFluidLogisticsFixture(valid).prepare(valid.player,"world",plan(),()->{});
        check(valid.roofPlaces>=5&&valid.roofPlaces<=10&&valid.roof.size()==valid.roofPlaces,"两十字顶去重、有界且不重写交点");
        check(Integer.valueOf(valid.roofPlaces).equals(report.get("rainShelterBlocks"))&&Integer.valueOf(2).equals(report.get("rainShelterHeightOffset")),"初始报告明确真实屋顶数量及高度");
        for(DevFluidLogisticsFixture.Point roof:valid.roof.values()){check(roof.y==6,"屋顶Y+2保留机器上方一格空气及玩家两格头部空间");}
    }
    public static final class HeightWorld {
        final Map<String,Integer> heights=new java.util.HashMap<String,Integer>();int calls;
        public int getPrecipitationHeight(int x,int z){calls++;Integer value=heights.get(x+":"+z);return value==null?4:value;}
    }
    private static final class FluidDelegate {
        Object fluid;String name;
        FluidDelegate(Object fluid,String name){this.fluid=fluid;this.name=name;}
    }
    private static void initialBattery()throws Exception {
        Battery battery=new Battery();BatteryCharger.calls=0;BatteryCharger.result=32001;
        DevFluidLogisticsFixture.chargeInitialBattery(battery,Battery.class,BatteryCharger.class);
        check(BatteryCharger.calls==1&&battery.charged==32000,"正规GT包装器返回含tier附加值32001，初始实际充入仍32000且只调用一次");
        for(Object rejected:new Object[]{0,32000,32002,32001L,null}){
            BatteryCharger.calls=0;BatteryCharger.result=rejected;
            try{DevFluidLogisticsFixture.chargeInitialBattery(new Battery(),Battery.class,BatteryCharger.class);throw new AssertionError("未知或不完整充电确认拒绝");}
            catch(ReflectiveOperationException expected){checks++;}
            check(BatteryCharger.calls==1,"未知充电结果不重试或补充");
        }
    }
    public static final class Battery {int charged;}
    public static final class BatteryCharger {
        static int calls;static Object result;
        public static Object chargeElectricItem(Battery battery,int amount,int tier,boolean ignoreLimit,boolean simulate){
            calls++;if(amount!=32000||tier!=1||!ignoreLimit||simulate){throw new AssertionError("固定电池API参数不符");}
            battery.charged=amount;return result;
        }
    }
    private static ExecutionPlan plan(){
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"{\"handlerName\":\"gt.recipe.mixer\",\"ingredients\":[],\"result\":{}}","23:gregtech:gt.metaitem.02:32559:null",1,2,Collections.singletonMap("wheat",1L),Collections.<String,Long>emptyMap(),Collections.singletonMap("5:water:null",1000L),Collections.<Integer>emptyList(),true);
        return ExecutionPlan.compile("real-capture",Collections.singletonList(node),Collections.singletonList(0));
    }
    private static ExecutionPlan invalidPlan(int index){
        if(index==8){return null;}
        String key=index==0?"{\"handlerName\":\"other-route\"}":index==9?"gt.recipe.mixer":index==10?"{handlerName:'gt.recipe.mixer'}":index==11?"{\"handlerName\":\"other\",\"handlerName\":\"gt.recipe.mixer\"}":index==12?"{\"handlerName\":\"gt.recipe.mixer\"}{}":index==13?"[]":index==14?"{\"handlerName\":123}":"{\"handlerName\":\"gt.recipe.mixer\"}";
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,key,index==1?"wrong-output":"23:gregtech:gt.metaitem.02:32559:null",
                index==2?3:1,index==3?1:2,Collections.singletonMap(index==4?"wrong-material":"wheat",1L),
                index==5?Collections.singletonMap("bucket",1L):Collections.<String,Long>emptyMap(),Collections.singletonMap("5:water:null",index==6?999L:1000L),
                index==7?Collections.singletonList(1):Collections.<Integer>emptyList(),true);
        if(index!=7){return ExecutionPlan.compile("real-capture",Collections.singletonList(node),Collections.singletonList(0));}
        ExecutionPlan.Node dependency=new ExecutionPlan.Node(1,"other","wheat",1,1,Collections.<String,Long>emptyMap(),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        return ExecutionPlan.compile("real-capture",java.util.Arrays.asList(node,dependency),Collections.singletonList(0));
    }
    private static void reject(DevFluidLogisticsFixture fixture,Fake fake)throws Exception {
        try{fixture.prepare(fake.player,"world",plan(),()->{});throw new AssertionError("必须拒绝");}catch(ReflectiveOperationException expected){checks++;}
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static final class Fake implements DevFluidLogisticsFixture.Access {
        final Object player=new Object(),world=new Object(),other=new Object();
        final Object[] supplies={new Object(),new Object(),new Object(),new Object(),new Object()},tiles={new Object(),new Object(),new Object(),new Object()};
        final Object[] box=new Object[27],iron=new Object[27],mixer=new Object[13];
        final Map<String,DevFluidLogisticsFixture.Point> roof=new java.util.LinkedHashMap<String,DevFluidLogisticsFixture.Point>();
        int water,places,seeds,reads,safeReads,failure,roofPlaces,roofFailure,roofSafeReads,rainChecks;boolean roofBlocked;boolean noSpace,roofedBeforeMachine;
        public long nanoTime(){return failure==8&&places>0?600000000L:0;}
        public DevFluidLogisticsFixture.Context context(Object who){reads++;if(roofFailure==8&&roofSafeReads>=15){roofBlocked=true;}return new DevFluidLogisticsFixture.Context(failure==1&&reads>1?other:world,0,new double[]{247.5,4,211.5,failure==7&&seeds>0?1:0,0},false);}
        public boolean safe(Object w,DevFluidLogisticsFixture.Point point){safeReads++;return !noSpace&&!(failure==2&&safeReads>3);}
        public boolean roofSafe(Object world,DevFluidLogisticsFixture.Point point){roofSafeReads++;return roofFailure!=1&&!roofBlocked&&!roof.containsKey(point.x+":"+point.y+":"+point.z);}
        public boolean placeRoof(Object world,DevFluidLogisticsFixture.Point point)throws ReflectiveOperationException {
            if(places!=0){throw new AssertionError("防雨顶必须先于任何设施");}
            double dx=point.x+0.5-247.5,dy=point.y+0.5-4,dz=point.z+0.5-211.5;
            if(dx*dx+dy*dy+dz*dz>12.25){throw new AssertionError("防雨顶越过3.5格触及");}
            roofPlaces++;roof.put(point.x+":"+point.y+":"+point.z,point);if(roofFailure==2){throw new ReflectiveOperationException("roof unknown");}return roofFailure!=3;
        }
        public boolean verifyRoof(Object world,DevFluidLogisticsFixture.Point point){return roofFailure!=4&&roof.containsKey(point.x+":"+point.y+":"+point.z);}
        public boolean rainShield(Object world,DevFluidLogisticsFixture.Point machine){
            for(int[] offset:new int[][]{{0,0},{0,-1},{0,1},{-1,0},{1,0}}){if(!roof.containsKey((machine.x+offset[0])+":"+(machine.y+2)+":"+(machine.z+offset[1]))){return false;}}
            roofedBeforeMachine=true;
            if(roofFailure==10&&machine.kind==DevFluidLogisticsFixture.Kind.TANK&&++rainChecks==3){roof.clear();return true;}
            return roofFailure!=5;
        }
        public Object[] supplies(){return supplies;}
        public String materialIdentity(Object resource){return "wheat";}
        public boolean place(Object who,Object w,DevFluidLogisticsFixture.Point point,Object[] resources)throws ReflectiveOperationException {
            places++;if(roofFailure==6){roof.clear();}if(failure==3){throw new ReflectiveOperationException("place unknown");}return true;
        }
        public Object tile(Object w,DevFluidLogisticsFixture.Point point){return failure==4&&places>1?other:tiles[point.kind.ordinal()];}
        public void verify(Object[] values,Object[] resources,int seeded)throws ReflectiveOperationException {
            if(failure==5&&places==4){throw new ReflectiveOperationException("机器非空");}
            for(int i=0;i<box.length;i++){if(box[i]!=(i==0&&seeded>=1?supplies[0]:i==1&&seeded>=2?supplies[1]:null)){throw new ReflectiveOperationException("box mismatch");}}
            for(Object value:iron){if(value!=null){throw new ReflectiveOperationException("iron not empty");}}
            for(int i=0;i<mixer.length;i++){if(mixer[i]!=(i==1&&seeded>=4?supplies[2]:null)){throw new ReflectiveOperationException("furnace mismatch");}}
        }
        public void seed(Object[] values,Object[] resources,int stage)throws ReflectiveOperationException {
            seeds++;if(stage==0){box[0]=supplies[0];}else if(stage==1){box[1]=supplies[1];}else if(stage==2){water=1000;}else{mixer[1]=supplies[2];}
            if(roofFailure==7){roof.clear();}
            if(failure==6){throw new ReflectiveOperationException("seed unknown");}
        }
        public void passive(DevFluidLogisticsFixture.Context expected,Object[] values,Object[] resources,int seeded)throws ReflectiveOperationException {
            verify(values,resources,seeded);
            if(roofFailure==9&&roofPlaces>0){throw new ReflectiveOperationException("late passive guard");}
        }
    }
}
