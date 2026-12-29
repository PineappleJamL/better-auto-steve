package org.betterautosteve.dev;

import java.util.Map;

public final class DevGtSteamFixtureTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Fake fake=new Fake();DevGtSteamFixture fixture=new DevGtSteamFixture(fake);
        Map<String,Object> result=fixture.prepare(fake.player,"world",()->{});
        check(fake.places==3&&fake.seeds==3,"恰好三设施与三份初始资源");
        check(fake.box[0]==fake.supplies[0]&&fake.boiler[0]==fake.supplies[2]&&fake.boiler[2]==fake.supplies[1],"初始牛肉只在箱、水桶煤只在独立锅炉");
        for(Object value:fake.machine){check(value==null,"炉全8槽空，不投料造产物");}
        check(Boolean.TRUE.equals(result.get("testFixture"))&&Boolean.FALSE.equals(result.get("executable")),"初始设施不是物流执行证明");
        check(fake.points[1].x==fake.points[2].x+1&&fake.points[1].z==fake.points[2].z,"锅炉西侧相邻自然供汽");
        reject(fixture,fake);check(fake.places==3&&fake.seeds==3,"成功后不得重建补料");
        for(int failure=1;failure<=8;failure++){
            fake=new Fake();fake.failure=failure;fixture=new DevGtSteamFixture(fake);reject(fixture,fake);
            int places=fake.places,seeds=fake.seeds;fake.failure=0;reject(fixture,fake);
            check(fake.places==places&&fake.seeds==seeds,"任何失败/未知后均不补做："+failure);
            if(failure==1||failure==2){check(places==0&&seeds==0,"首写前身份或安全位变化不写");}
            if(failure==6){check(seeds==1,"部分种料异常不种下一份");}
        }
        fake=new Fake();fake.noSpace=true;fixture=new DevGtSteamFixture(fake);reject(fixture,fake);
        check(fake.places==0&&fake.safeReads<250,"搜索有界且不挖地清障");
        fake=new Fake();fake.remote=true;fixture=new DevGtSteamFixture(fake);reject(fixture,fake);check(fake.places==0,"客户端世界拒绝");
        for(int phase=0;phase<2;phase++){
            final Fake late=new Fake();DevGtSteamFixture guarded=new DevGtSteamFixture(late);final int point=phase;
            try{guarded.prepare(late.player,"world",()->{if(point==0&&late.places>=1||point==1&&late.seeds>=1){throw new ReflectiveOperationException("epoch changed");}});
                throw new AssertionError("晚scope必须拒绝");}catch(ReflectiveOperationException expected){checks++;}
            check(point==0?late.places==1&&late.seeds==0:late.places==3&&late.seeds==1,"每个初始写入之间重新认证epoch");
            reject(guarded,late);
        }
        System.out.println("DevGtSteamFixtureTest: "+checks+" checks");
    }
    private static void reject(DevGtSteamFixture fixture,Fake fake)throws Exception {
        try{fixture.prepare(fake.player,"world",()->{});throw new AssertionError("必须拒绝");}catch(ReflectiveOperationException expected){checks++;}
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static final class Fake implements DevGtSteamFixture.Access {
        final Object player=new Object(),world=new Object(),other=new Object();
        final Object[] supplies={new Object(),new Object(),new Object(),new Object(),new Object()};
        final Object[] tiles={new Object(),new Object(),new Object()},box=new Object[27],machine=new Object[8],boiler=new Object[4];
        final DevGtSteamFixture.Point[] points=new DevGtSteamFixture.Point[3];
        int places,seeds,reads,safeReads,failure;boolean noSpace,remote;
        public long nanoTime(){return failure==8&&places>0?600000000L:0;}
        public DevGtSteamFixture.Context context(Object who){reads++;return new DevGtSteamFixture.Context(failure==1&&reads>1?other:world,0,new double[]{247.5,4,211.5,failure==7&&seeds>0?1:0,0},remote);}
        public boolean safe(Object w,DevGtSteamFixture.Point point){safeReads++;return !noSpace&&!(failure==2&&safeReads>3);}
        public Object[] supplies(){return supplies;}
        public boolean place(Object who,Object w,DevGtSteamFixture.Point point,Object[] resources)throws ReflectiveOperationException{
            points[places]=point;places++;if(failure==3){throw new ReflectiveOperationException("place unknown");}return true;
        }
        public Object tile(Object w,DevGtSteamFixture.Point point){return failure==4&&places>1?other:tiles[point.kind.ordinal()];}
        public void verify(Object[] values,Object[] resources,int seeded)throws ReflectiveOperationException {
            if(failure==5&&places==3){throw new ReflectiveOperationException("机器非空");}
            for(int i=0;i<box.length;i++){if(box[i]!=(i==0&&seeded>=1?supplies[0]:null)){throw new ReflectiveOperationException("box mismatch");}}
            for(Object value:machine){if(value!=null){throw new ReflectiveOperationException("furnace not empty");}}
            for(int i=0;i<boiler.length;i++){Object expected=i==0&&seeded>=2?supplies[2]:i==2&&seeded>=3?supplies[1]:null;if(boiler[i]!=expected){throw new ReflectiveOperationException("boiler mismatch");}}
        }
        public void seed(Object[] values,Object[] resources,int stage)throws ReflectiveOperationException {
            seeds++;if(stage==0){box[0]=supplies[0];}else if(stage==1){boiler[0]=supplies[2];}else{boiler[2]=supplies[1];}
            if(failure==6){throw new ReflectiveOperationException("seed unknown");}
        }
    }
}
