package org.betterautosteve.dev;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class DevWalkingFixtureTest {
    private static int checks;
    public static void main(String[] args) throws Exception {
        Fake fake=new Fake(); DevWalkingFixture fixture=new DevWalkingFixture(fake);
        Map<String,Object> result=fixture.prepare(new Object());
        check(fake.placed==14 && fake.readbacks==14,"14块墙全部真实读回");
        check(fake.moved==1 && fake.toX==20.5 && fake.toY==4 && fake.toZ==8.5,"仅准备阶段定位一次到远起点");
        check(Boolean.TRUE.equals(result.get("preparationOnly"))&&Boolean.TRUE.equals(result.get("testFixture")),"夹具不冒充产品导航");
        fake=new Fake();fake.preservedObstacles=true;
        Map<String,Object> preserved=new DevWalkingFixture(fake).prepare(new Object());
        check(fake.placed==14&&fake.moved==1&&fake.queriedObstacleAir==0&&fake.queriedObstacleEntity==0,"墙与起点外花草动物保留，不要求清场");
        check(Integer.valueOf(182).equals(preserved.get("checkedGroundCells"))&&Boolean.FALSE.equals(preserved.get("clearedObstacles")),"返回完整地面检查与未清障事实");
        fake=new Fake();fixture=new DevWalkingFixture(fake);fixture.prepare(new Object());
        reject(fixture); check(fake.moved==1&&fake.placed==14,"成功不重放");
        fake=new Fake();fake.loaded=false;fixture=new DevWalkingFixture(fake);reject(fixture);reject(fixture);
        check(fake.reads==0&&fake.placed==0&&fake.moved==0,"未加载不读块不写不定位");
        fake=new Fake();fake.air=false;reject(new DevWalkingFixture(fake));check(fake.placed==0,"不覆盖方块");
        fake=new Fake();fake.support=false;reject(new DevWalkingFixture(fake));check(fake.placed==0,"未知地面拒绝");
        fake=new Fake();fake.entities=false;reject(new DevWalkingFixture(fake));check(fake.placed==0,"不覆盖其他实体");
        fake=new Fake();fake.remote=true;reject(new DevWalkingFixture(fake));check(fake.reads==0&&fake.placed==0,"客户端世界拒绝");
        fake=new Fake();fake.lateBlocked=true;reject(new DevWalkingFixture(fake));check(fake.placed==0,"整个矩形预检成功前不写");
        fake=new Fake();fake.startBlocked=true;reject(new DevWalkingFixture(fake));check(fake.placed==0&&fake.moved==0,"远起点有障碍在放墙前拒绝");
        fake=new Fake();fake.placeOk=false;fixture=new DevWalkingFixture(fake);reject(fixture);reject(fixture);check(fake.placed==1&&fake.moved==0,"写失败不重放不定位");
        fake=new Fake();fake.matches=false;fixture=new DevWalkingFixture(fake);reject(fixture);reject(fixture);check(fake.placed==1&&fake.moved==0,"读回异常不重放");
        fake=new Fake();fake.moveOk=false;fixture=new DevWalkingFixture(fake);reject(fixture);reject(fixture);check(fake.placed==14&&fake.moved==1,"定位异常不重放");
        java.lang.reflect.Method takeover=DevWalkingFixture.class.getMethod("prepareTakeover",Object.class);
        fake=new Fake();fixture=new DevWalkingFixture(fake);result=takeover(fixture,takeover);
        check(fake.placed==210&&fake.readbacks==210,"三道35列双层墙全部真实读回");
        check(fake.moved==1&&fake.toX==28.5&&fake.toY==4&&fake.toZ==8.5,"接管场景仅准备时定位到东侧20格");
        check(fake.firstWriteVisited>=106,"全部105墙列和远起点在首次写入前共同校验");
        check(Boolean.TRUE.equals(result.get("takeoverFixture"))&&Integer.valueOf(210).equals(result.get("wallBlocks"))
                &&((Number)result.get("checkedCells")).intValue()<=492,"明确仅准备证据与有限检查预算");
        java.util.List<?> walls=(java.util.List<?>)result.get("walls");
        check(walls.size()==3&&fake.wall.contains("10:4:-16")&&fake.wall.contains("10:5:18")
                &&fake.wall.contains("14:4:-2")&&fake.wall.contains("14:5:32")
                &&fake.wall.contains("18:4:-16")&&fake.wall.contains("18:5:18"),"三墙按南北南交替延伸");
        reject(fixture);check(fake.placed==210&&fake.moved==1,"蛇形与旧夹具共用one-shot锁");
        fake=new Fake();fake.blockedColumns.add(10);fake.blockedColumns.add(14);fake.blockedColumns.add(18);
        result=takeover(new DevWalkingFixture(fake),takeover);
        check(fake.wall.contains("11:4:-16")&&fake.wall.contains("15:4:32")&&fake.wall.contains("19:4:-16")
                &&!fake.wall.contains("10:4:-16"),"候选列有障碍时只选安全列，不清障");
        fake=new Fake();fake.loaded=false;fixture=new DevWalkingFixture(fake);rejectTakeover(fixture,takeover);
        check(fake.reads==0&&fake.placed==0&&fake.moved==0,"蛇形未加载不读块不写不定位");
        fake.loaded=true;rejectTakeover(fixture,takeover);check(fake.placed==0,"蛇形失败锁定不能补做");
        fake=new Fake();fake.takeoverStartBlocked=true;rejectTakeover(new DevWalkingFixture(fake),takeover);
        check(fake.placed==0&&fake.moved==0,"蛇形远起点阻挡在任何放墙前拒绝");
        fake=new Fake();fake.lastWallRace=true;rejectTakeover(new DevWalkingFixture(fake),takeover);
        check(fake.placed==0,"最后一道墙写前共同复核变化不得先写前两道");
        fake=new Fake();fake.placeOk=false;fixture=new DevWalkingFixture(fake);rejectTakeover(fixture,takeover);rejectTakeover(fixture,takeover);
        check(fake.placed==1&&fake.moved==0,"蛇形部分写失败不回滚不重试不定位");
        System.out.println("DevWalkingFixtureTest: "+checks+" checks passed");
    }
    @SuppressWarnings("unchecked")
    private static Map<String,Object> takeover(DevWalkingFixture fixture,java.lang.reflect.Method method)throws Exception {
        try{return (Map<String,Object>)method.invoke(fixture,new Object());}
        catch(java.lang.reflect.InvocationTargetException error){
            if(error.getCause() instanceof ReflectiveOperationException){throw (ReflectiveOperationException)error.getCause();}throw error;
        }
    }
    private static void rejectTakeover(DevWalkingFixture fixture,java.lang.reflect.Method method)throws Exception {
        try{takeover(fixture,method);throw new AssertionError("接管准备应拒绝");}catch(ReflectiveOperationException expected){checks++;}
    }
    private static void reject(DevWalkingFixture fixture)throws Exception {
        try { fixture.prepare(new Object()); throw new AssertionError("应拒绝"); } catch(ReflectiveOperationException expected){checks++;}
    }
    private static void check(boolean value,String text){if(!value){throw new AssertionError(text);}checks++;}
    private static final class Fake implements DevWalkingFixture.Access {
        boolean loaded=true,air=true,support=true,entities=true,remote,lateBlocked,placeOk=true,matches=true,moveOk=true,preservedObstacles,startBlocked;
        int reads,placed,readbacks,moved,queriedObstacleAir,queriedObstacleEntity,firstWriteVisited,lastWallReads;
        boolean takeoverStartBlocked,lastWallRace;
        double toX,toY,toZ; final Set<String> wall=new HashSet<String>();
        final Set<Integer> blockedColumns=new HashSet<Integer>(); final Set<String> airVisits=new HashSet<String>();
        @Override public Object world(Object player){return this;}
        @Override public boolean remote(Object world){return remote;}
        @Override public int dimension(Object world){return 0;}
        @Override public double[] position(Object player){return new double[]{8.5,4,8.5};}
        @Override public boolean exists(Object world,int x,int y,int z){return loaded;}
        @Override public boolean air(Object world,int x,int y,int z){
            reads++;if(y==4){airVisits.add(x+":"+z);}
            if(preservedObstacles&&x==21&&z==14){queriedObstacleAir++;return false;}
            if(lastWallRace&&x==18&&y==4&&z==18&&++lastWallReads>1){return false;}
            return air&&!blockedColumns.contains(x)&&!(startBlocked&&x==20&&z==8)&&!(takeoverStartBlocked&&x==28&&z==8);
        }
        @Override public boolean support(Object world,int x,int y,int z){reads++;return support&&y==3&&!(lateBlocked&&x==21&&z==14);}
        @Override public boolean entityFree(Object world,Object player,int x,int y,int z){reads++;if(preservedObstacles&&x==21&&z==14){queriedObstacleEntity++;return false;}return entities;}
        @Override public boolean place(Object world,int x,int y,int z){if(placed==0){firstWriteVisited=airVisits.size();}placed++;wall.add(x+":"+y+":"+z);return placeOk;}
        @Override public boolean stone(Object world,int x,int y,int z){readbacks++;return matches&&wall.contains(x+":"+y+":"+z);}
        @Override public void move(Object player,double x,double y,double z)throws ReflectiveOperationException {
            moved++;toX=x;toY=y;toZ=z;if(!moveOk){throw new ReflectiveOperationException("move uncertain");}
        }
    }
}
