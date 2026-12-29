package org.betterautosteve.dev;

import java.util.Map;

public final class DevGenericStorageFixtureTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Fake fake=new Fake();DevGenericStorageFixture fixture=new DevGenericStorageFixture(fake);
        Map<String,Object> result=fixture.prepare(fake.player,"world",()->{});
        check(fake.places==3&&fake.seeds==2,"只放三设施并预置两资源");
        check(fake.box[26]==fake.supplies[0]&&fake.furnace[1]==fake.supplies[1],"beef1仅在来源末槽，coal1仅在炉燃料槽");
        for(Object value:fake.iron){check(value==null,"54槽去向完全空");}
        check(fake.furnace[0]==null&&fake.furnace[2]==null,"不投料或造产物");
        check(Boolean.FALSE.equals(result.get("executable")),"预置不授执行权限");
        reject(fixture,fake);check(fake.places==3&&fake.seeds==2,"成功后不得补料重建");
        for(int failure=1;failure<=8;failure++){
            fake=new Fake();fake.failure=failure;fixture=new DevGenericStorageFixture(fake);reject(fixture,fake);
            int places=fake.places,seeds=fake.seeds;fake.failure=0;reject(fixture,fake);
            check(places==fake.places&&seeds==fake.seeds,"失败后不能续做："+failure);
            if(failure==1||failure==2){check(places==0&&seeds==0,"身份或安全首写前变化零写");}
            if(failure==6){check(seeds==1,"部分种料未知不种下一份");}
        }
        fake=new Fake();fake.noSpace=true;fixture=new DevGenericStorageFixture(fake);reject(fixture,fake);
        check(fake.places==0&&fake.safeReads<250,"有界找空位，不挖地");
        for(int phase=0;phase<2;phase++){
            final Fake late=new Fake();final int point=phase;DevGenericStorageFixture guarded=new DevGenericStorageFixture(late);
            try{guarded.prepare(late.player,"world",()->{if(point==0&&late.places>=1||point==1&&late.seeds>=1){throw new ReflectiveOperationException("epoch changed");}});
                throw new AssertionError("晚scope必须拒绝");}catch(ReflectiveOperationException expected){checks++;}
            check(point==0?late.places==1&&late.seeds==0:late.places==3&&late.seeds==1,"每个写入之间重核scope");reject(guarded,late);
        }
        System.out.println("DevGenericStorageFixtureTest: "+checks+" checks");
    }
    private static void reject(DevGenericStorageFixture fixture,Fake fake)throws Exception {
        try{fixture.prepare(fake.player,"world",()->{});throw new AssertionError("必须拒绝");}catch(ReflectiveOperationException expected){checks++;}
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static final class Fake implements DevGenericStorageFixture.Access {
        final Object player=new Object(),world=new Object(),other=new Object();
        final Object[] supplies={new Object(),new Object()},tiles={new Object(),new Object(),new Object()};
        final Object[] box=new Object[27],iron=new Object[54],furnace=new Object[3];
        int places,seeds,reads,safeReads,failure;boolean noSpace;
        public long nanoTime(){return failure==8&&places>0?600000000L:0;}
        public DevGenericStorageFixture.Context context(Object who){reads++;return new DevGenericStorageFixture.Context(failure==1&&reads>1?other:world,0,new double[]{247.5,4,211.5,failure==7&&seeds>0?1:0,0},false);}
        public boolean safe(Object w,DevGenericStorageFixture.Point point){safeReads++;return !noSpace&&!(failure==2&&safeReads>3);}
        public Object[] supplies(){return supplies;}
        public boolean place(Object who,Object w,DevGenericStorageFixture.Point point,Object[] resources)throws ReflectiveOperationException {
            places++;if(failure==3){throw new ReflectiveOperationException("place unknown");}return true;
        }
        public Object tile(Object w,DevGenericStorageFixture.Point point){return failure==4&&places>1?other:tiles[point.kind.ordinal()];}
        public void verify(Object[] values,Object[] resources,int seeded)throws ReflectiveOperationException {
            if(failure==5&&places==3){throw new ReflectiveOperationException("机器非空");}
            for(int i=0;i<box.length;i++){if(box[i]!=(i==26&&seeded>=1?supplies[0]:null)){throw new ReflectiveOperationException("box mismatch");}}
            for(Object value:iron){if(value!=null){throw new ReflectiveOperationException("iron not empty");}}
            for(int i=0;i<furnace.length;i++){if(furnace[i]!=(i==1&&seeded>=2?supplies[1]:null)){throw new ReflectiveOperationException("furnace mismatch");}}
        }
        public void seed(Object[] values,Object[] resources,int stage)throws ReflectiveOperationException {
            seeds++;if(stage==0){box[26]=supplies[0];}else{furnace[1]=supplies[1];}
            if(failure==6){throw new ReflectiveOperationException("seed unknown");}
        }
    }
}
