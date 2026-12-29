package org.betterautosteve.dev;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 一次性隔离场景准备；墙和起点不属于产品导航，失败不回滚、不重放。 */
public final class DevWalkingFixture {
    private final Access access;
    private boolean attempted;
    public DevWalkingFixture() { this(new ReflectiveAccess()); }
    DevWalkingFixture(Access access) { this.access=access; }
    public Map<String,Object> prepare(Object player)throws ReflectiveOperationException {
        if(attempted){throw failure("行走夹具已尝试，禁止重放");} attempted=true;
        if(player==null){throw failure("服务端玩家未就绪");}
        Object world=access.world(player);
        if(world==null||access.remote(world)){throw failure("仅允许服务端隔离世界");}
        int dimension=access.dimension(world); double[] position=access.position(player);
        if(position==null||position.length!=3){throw failure("玩家位置无效");}
        for(double value:position){if(!Double.isFinite(value)||Math.abs(value)>29999900){throw failure("玩家位置超界");}}
        int x=(int)Math.floor(position[0]), y=(int)Math.floor(position[1]), z=(int)Math.floor(position[2]);
        if(y<1||y>253||Math.abs(position[1]-y)>0.01){throw failure("需要站稳的安全平面");}
        // 全部182格仍先验证已加载及安全地面；非修改位置的花草、建筑和动物保持原样。
        for(int dx=0;dx<=13;dx++){for(int dz=-6;dz<=6;dz++){
            if(!ground(world,x+dx,y,z+dz)){throw failure("矩形工作区未加载或地面不安全，未准备墙");}
        }}
        // 所有修改位置与远起点必须在首次写入前一次性通过，绝不为夹具清障。
        for(int dz=-3;dz<=3;dz++){if(!safe(world,player,x+5,y,z+dz)){throw failure("墙位置已有方块或实体，未准备墙");}}
        if(!safe(world,player,x+12,y,z)){throw failure("远起点已有方块或实体，未准备墙");}
        for(int dz=-3;dz<=3;dz++){
            if(!safe(world,player,x+5,y,z+dz)){throw failure("墙位置在写前发生变化");}
            for(int dy=0;dy<2;dy++){
                if(!access.place(world,x+5,y+dy,z+dz)){throw failure("墙放置失败，禁止重放");}
                if(!access.stone(world,x+5,y+dy,z+dz)){throw failure("墙读回不符，禁止重放");}
            }
        }
        if(!safe(world,player,x+12,y,z)){throw failure("远起点发生变化，不定位");}
        // 仅夹具准备使用一次定位；真实产品必须靠普通移动输入回到操作区。
        access.move(player,x+12.5,y,z+0.5);
        Map<String,Object> result=new LinkedHashMap<String,Object>();
        result.put("original",Arrays.asList(position[0],position[1],position[2]));
        result.put("start",Arrays.asList(x+12.5,(double)y,z+0.5));
        result.put("wallMin",Arrays.asList(x+5,y,z-3));result.put("wallMax",Arrays.asList(x+5,y+1,z+3));
        result.put("wallBlocks",14);result.put("dimension",dimension);
        result.put("checkedGroundCells",182);result.put("clearedObstacles",false);
        result.put("testFixture",true);result.put("preparationOnly",true);result.put("observedOn","server");
        return result;
    }
    /** 固定蛇形场景为真实中途接管留出行走距离；不执行任何产品导航或库存动作。 */
    public Map<String,Object> prepareTakeover(Object player)throws ReflectiveOperationException {
        if(attempted){throw failure("行走夹具已尝试，禁止重放");} attempted=true;
        if(player==null){throw failure("服务端玩家未就绪");}
        Object world=access.world(player);
        if(world==null||access.remote(world)){throw failure("仅允许服务端隔离世界");}
        int dimension=access.dimension(world);double[] position=access.position(player);
        if(position==null||position.length!=3){throw failure("玩家位置无效");}
        for(double value:position){if(!Double.isFinite(value)||Math.abs(value)>29999900){throw failure("玩家位置超界");}}
        int x=(int)Math.floor(position[0]),y=(int)Math.floor(position[1]),z=(int)Math.floor(position[2]);
        if(y<1||y>253||Math.abs(position[1]-y)>0.01){throw failure("需要站稳的安全平面");}
        int[][] candidates={{2,3,4},{6,7,8},{10,11}};
        int[] wallX=new int[3],minimum={-24,-10,-24},maximum={10,24,10},checked={0};
        // 最多8列候选各35格；花草或实体只会令该候选被跳过，绝不为场景清障。
        for(int index=0;index<3;index++){
            boolean found=false;
            for(int candidate:candidates[index]){
                boolean clear=true;
                for(int dz=minimum[index];dz<=maximum[index];dz++){
                    if(!checkedSafe(world,player,x+candidate,y,z+dz,checked)){clear=false;break;}
                }
                if(clear){wallX[index]=x+candidate;found=true;break;}
            }
            if(!found){throw failure("蛇形墙没有完整安全已加载候选列，未写入");}
        }
        if(!checkedSafe(world,player,x+20,y,z,checked)){throw failure("蛇形远起点不安全，未写入");}
        // 全部选中墙与远起点共同复核后才准许第一笔写入，不能先放前两墙再发现末墙冲突。
        for(int index=0;index<3;index++){for(int dz=minimum[index];dz<=maximum[index];dz++){
            if(!checkedSafe(world,player,wallX[index],y,z+dz,checked)){throw failure("蛇形墙在共同写前复核发生变化");}
        }}
        List<Map<String,Object>> walls=new ArrayList<Map<String,Object>>();
        for(int index=0;index<3;index++){
            for(int dz=minimum[index];dz<=maximum[index];dz++){
                if(!checkedSafe(world,player,wallX[index],y,z+dz,checked)){throw failure("蛇形墙在写入前发生变化，不重放");}
                for(int dy=0;dy<2;dy++){
                    if(!access.place(world,wallX[index],y+dy,z+dz)){throw failure("蛇形墙写入失败，不回滚不重试");}
                    if(!access.stone(world,wallX[index],y+dy,z+dz)){throw failure("蛇形墙读回不符，不回滚不重试");}
                }
            }
            Map<String,Object> wall=new LinkedHashMap<String,Object>();
            wall.put("wallMin",Arrays.asList(wallX[index],y,z+minimum[index]));
            wall.put("wallMax",Arrays.asList(wallX[index],y+1,z+maximum[index]));walls.add(wall);
        }
        if(!checkedSafe(world,player,x+20,y,z,checked)){throw failure("蛇形远起点发生变化，不定位");}
        access.move(player,x+20.5,y,z+0.5);
        Map<String,Object> result=new LinkedHashMap<String,Object>();
        result.put("original",Arrays.asList(position[0],position[1],position[2]));
        result.put("start",Arrays.asList(x+20.5,(double)y,z+0.5));result.put("walls",walls);
        result.put("wallBlocks",210);result.put("checkedCells",checked[0]);result.put("maximumCheckedCells",492);
        result.put("candidateColumns",8);result.put("dimension",dimension);result.put("clearedObstacles",false);
        result.put("testFixture",true);result.put("preparationOnly",true);result.put("takeoverFixture",true);result.put("observedOn","server");
        return result;
    }
    private boolean checkedSafe(Object world,Object player,int x,int y,int z,int[] checked)throws ReflectiveOperationException {
        // 280候选格+106共同复核格+105逐列写前格+末次起点；每格至多7次世界只读调用。
        if(++checked[0]>492){throw failure("蛇形场景检查预算耗尽，禁止继续写入");}
        return safe(world,player,x,y,z);
    }
    private boolean safe(Object world,Object player,int x,int y,int z)throws ReflectiveOperationException {
        return ground(world,x,y,z)&&access.air(world,x,y,z)&&access.air(world,x,y+1,z)
                &&access.entityFree(world,player,x,y,z);
    }
    private boolean ground(Object world,int x,int y,int z)throws ReflectiveOperationException {
        return access.exists(world,x,y-1,z)&&access.exists(world,x,y,z)&&access.exists(world,x,y+1,z)
                &&access.support(world,x,y-1,z);
    }
    interface Access {
        Object world(Object player)throws ReflectiveOperationException;
        boolean remote(Object world)throws ReflectiveOperationException;
        int dimension(Object world)throws ReflectiveOperationException;
        double[] position(Object player)throws ReflectiveOperationException;
        boolean exists(Object world,int x,int y,int z)throws ReflectiveOperationException;
        boolean air(Object world,int x,int y,int z)throws ReflectiveOperationException;
        boolean support(Object world,int x,int y,int z)throws ReflectiveOperationException;
        boolean entityFree(Object world,Object player,int x,int y,int z)throws ReflectiveOperationException;
        boolean place(Object world,int x,int y,int z)throws ReflectiveOperationException;
        boolean stone(Object world,int x,int y,int z)throws ReflectiveOperationException;
        void move(Object player,double x,double y,double z)throws ReflectiveOperationException;
    }
    private static final class ReflectiveAccess implements Access {
        @Override public Object world(Object player)throws ReflectiveOperationException {
            if(!Class.forName("net.minecraft.entity.player.EntityPlayerMP").isInstance(player)){throw failure("需要真实服务端玩家");}
            return field(player,"worldObj","field_70170_p");
        }
        @Override public boolean remote(Object world)throws ReflectiveOperationException{return (Boolean)field(world,"isRemote","field_72995_K");}
        @Override public int dimension(Object world)throws ReflectiveOperationException{return ((Number)field(field(world,"provider","field_73011_w"),"dimensionId","field_76574_g")).intValue();}
        @Override public double[] position(Object player)throws ReflectiveOperationException{
            return new double[]{((Number)field(player,"posX","field_70165_t")).doubleValue(),((Number)field(player,"posY","field_70163_u")).doubleValue(),((Number)field(player,"posZ","field_70161_v")).doubleValue()};
        }
        @Override public boolean exists(Object world,int x,int y,int z)throws ReflectiveOperationException{return (Boolean)coords(world,"blockExists","func_72899_e",x,y,z);}
        @Override public boolean air(Object world,int x,int y,int z)throws ReflectiveOperationException{return coords(world,"getBlock","func_147439_a",x,y,z)==block("air","field_150350_a");}
        @Override public boolean support(Object world,int x,int y,int z)throws ReflectiveOperationException{
            Object value=coords(world,"getBlock","func_147439_a",x,y,z);
            String[][] safe={{"stone","field_150348_b"},{"cobblestone","field_150347_e"},{"grass","field_150349_c"},{"dirt","field_150346_d"},{"planks","field_150344_f"},{"sandstone","field_150322_A"},{"bedrock","field_150357_h"}};
            for(String[] name:safe){if(value==block(name[0],name[1])){return true;}}return false;
        }
        @Override public boolean entityFree(Object world,Object player,int x,int y,int z)throws ReflectiveOperationException{
            Class<?> bounds=Class.forName("net.minecraft.util.AxisAlignedBB"),entity=Class.forName("net.minecraft.entity.Entity");
            Object box=method(bounds,new Class<?>[]{double.class,double.class,double.class,double.class,double.class,double.class},"getBoundingBox","func_72330_a").invoke(null,(double)x,(double)y,(double)z,x+1.0,y+2.0,z+1.0);
            Object found=method(world.getClass(),new Class<?>[]{entity,bounds},"getEntitiesWithinAABBExcludingEntity","func_72839_b").invoke(world,player,box);
            return found instanceof List<?> && ((List<?>)found).isEmpty();
        }
        @Override public boolean place(Object world,int x,int y,int z)throws ReflectiveOperationException{
            return (Boolean)method(world.getClass(),new Class<?>[]{int.class,int.class,int.class,Class.forName("net.minecraft.block.Block"),int.class,int.class},"setBlock","func_147465_d").invoke(world,x,y,z,block("stone","field_150348_b"),0,3);
        }
        @Override public boolean stone(Object world,int x,int y,int z)throws ReflectiveOperationException{return coords(world,"getBlock","func_147439_a",x,y,z)==block("stone","field_150348_b");}
        @Override public void move(Object player,double x,double y,double z)throws ReflectiveOperationException{
            method(player.getClass(),new Class<?>[]{double.class,double.class,double.class},"setPositionAndUpdate","func_70634_a").invoke(player,x,y,z);
        }
        private static Object block(String mcp,String srg)throws ReflectiveOperationException{return findField(Class.forName("net.minecraft.init.Blocks"),mcp,srg).get(null);}
    }
    private static Object coords(Object target,String mcp,String srg,int x,int y,int z)throws ReflectiveOperationException{return method(target.getClass(),new Class<?>[]{int.class,int.class,int.class},mcp,srg).invoke(target,x,y,z);}
    private static Object field(Object target,String... names)throws ReflectiveOperationException{return findField(target.getClass(),names).get(target);}
    private static Field findField(Class<?> type,String... names)throws ReflectiveOperationException{
        for(int depth=0;type!=null&&depth<32;depth++,type=type.getSuperclass()){for(String name:names){try{Field value=type.getDeclaredField(name);value.setAccessible(true);return value;}catch(NoSuchFieldException absent){/* 尝试精确映射别名。 */}}}
        throw failure("夹具字段缺失");
    }
    private static Method method(Class<?> type,Class<?>[] parameters,String... names)throws ReflectiveOperationException{
        for(int depth=0;type!=null&&depth<32;depth++,type=type.getSuperclass()){for(String name:names){try{Method value=type.getDeclaredMethod(name,parameters);value.setAccessible(true);return value;}catch(NoSuchMethodException absent){/* 尝试精确映射别名。 */}}}
        throw failure("夹具方法缺失");
    }
    private static ReflectiveOperationException failure(String reason){return new ReflectiveOperationException(reason);}
}
