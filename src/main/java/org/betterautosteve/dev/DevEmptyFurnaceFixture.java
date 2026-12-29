package org.betterautosteve.dev;

import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 空炉验收夹具；外层必须先取得持久一次性准备许可。 */
public final class DevEmptyFurnaceFixture {
    private final Access access;
    private boolean attempted;
    private WeakReference<Thread> owner=new WeakReference<Thread>(null);
    private WeakReference<Object> boundPlayer=new WeakReference<Object>(null),boundWorld=new WeakReference<Object>(null),boundTile=new WeakReference<Object>(null);
    private Endpoint boundStation;
    private long started;
    public DevEmptyFurnaceFixture() {this(new ReflectiveAccess());}
    DevEmptyFurnaceFixture(Access access) {
        if(access==null){throw new IllegalArgumentException("缺少空炉接口");}this.access=access;
    }
    public synchronized Map<String,Object> prepare(Object player,String worldKey)throws ReflectiveOperationException {
        if(attempted){throw failure("空炉准备已经尝试，不重建、不补做");}
        attempted=true;owner=new WeakReference<Thread>(Thread.currentThread());started=access.nanoTime();
        if(player==null||worldKey==null||worldKey.isEmpty()){throw failure("缺少空炉玩家或世界身份");}
        Object world=read(()->access.world(player));
        if(world==null||read(()->access.remote(world))){throw failure("空炉准备只允许服务端世界");}
        int dimension=read(()->access.dimension(world));double[] position=position(player);
        int baseX=(int)Math.floor(position[0]),y=(int)Math.floor(position[1]),baseZ=(int)Math.floor(position[2]);
        if(y<1||y>254){throw failure("空炉位置高度不支持");}
        Endpoint selected=null;
        // 固定49个平层候选；所有世界查询前先确认三个位置均已加载，不生成区块。
        for(int dx=-3;dx<=3&&selected==null;dx++){
            for(int dz=-3;dz<=3&&selected==null;dz++){
                budget();int x=baseX+dx,z=baseZ+dz;
                if((dx==0&&dz==0)||edge(x)||edge(z)||distance(position,x,y,z)>12.25){continue;}
                if(safe(world,x,y,z)){selected=Endpoint.block(worldKey,dimension,x,y,z,FurnaceReader.ADAPTER,1,0,-1);}
            }
        }
        if(selected==null){throw failure("触及范围没有安全已加载空气位，不清障不重试");}
        // 安全查询可能经过其它模组回调；最后再直接核玩家／世界字段，不能让晚回调沿用旧位置首写。
        if(!safe(world,selected.x,selected.y,selected.z)||read(()->access.world(player))!=world
                ||read(()->access.dimension(world))!=dimension||!Arrays.equals(position,position(player))){
            throw failure("放置前世界、玩家或候选变化，未放置");
        }
        budget();
        // 唯一写入口仅放一个原生空炉；回调失败或部分事实均保留，不删除或尝试第二处。
        if(!access.place(world,selected)){throw failure("原生空炉放置未确认，不补建");}
        budget();Object tile=existing(world,selected);Map<String,Object> state=emptyState(tile);
        if(existing(world,selected)!=tile||read(()->access.world(player))!=world||!Arrays.equals(position,position(player))){
            throw failure("空炉放置后物理对象或玩家改变，未绑定");
        }
        emptyState(tile);
        // 工具由客户端长期持有；退出世界后不得通过测试绑定保活服务端世界与玩家。
        budget();boundPlayer=new WeakReference<Object>(player);boundWorld=new WeakReference<Object>(world);boundTile=new WeakReference<Object>(tile);boundStation=selected;
        return data("testFixture",true,"emptyFurnaceFixture",true,"station",selected.toData(),"independentState",state,"observedOn","server-thread");
    }
    public synchronized Map<String,Object> observe(Object player,String worldKey)throws ReflectiveOperationException {
        Object world=boundWorld.get(),tile=boundTile.get(),expectedPlayer=boundPlayer.get();
        if(boundStation==null||Thread.currentThread()!=owner.get()||player==null||player!=expectedPlayer||world==null||tile==null||!boundStation.worldKey.equals(worldKey)){
            throw failure("空炉尚未绑定或观察线程、玩家、世界身份改变");
        }
        started=access.nanoTime();double[] position=position(player);
        if(read(()->access.world(player))!=world||read(()->access.remote(world))||read(()->access.dimension(world))!=boundStation.dimension
                ||distance(position,boundStation.x,boundStation.y,boundStation.z)>12.25||existing(world,boundStation)!=tile){
            throw failure("空炉观察世界、原实体或真实触及距离改变");
        }
        Map<String,Object> before=emptyState(tile);budget();
        // Reader在所属服务端回调内构造；不复用客户端构造的owner或世界对象。
        Map<String,Object> observation=pureMap(access.capture(player,worldKey,boundStation),0,new int[]{0});
        budget();
        if(read(()->access.world(player))!=world||existing(world,boundStation)!=tile||!Arrays.equals(position,position(player))){
            throw failure("只读观察期间世界、原实体或玩家变化，未发布");
        }
        Map<String,Object> after=emptyState(tile);budget();
        if(!before.equals(after)){throw failure("只读观察前后空炉字段变化，未发布");}
        return data("testFixture",true,"emptyFurnaceFixture",true,"station",boundStation.toData(),
                "independentBefore",before,"independentAfter",after,"observation",observation,"observedOn","server-thread");
    }
    private boolean safe(Object world,int x,int y,int z)throws ReflectiveOperationException {
        if(!read(()->access.exists(world,x,y,z))||!read(()->access.exists(world,x,y+1,z))||!read(()->access.exists(world,x,y-1,z))){return false;}
        budget();if(!access.air(world,x,y,z)){budget();return false;}
        budget();if(!access.air(world,x,y+1,z)){budget();return false;}
        budget();if(!access.support(world,x,y-1,z)){budget();return false;}
        budget();boolean result=access.entityFree(world,x,y,z);budget();return result;
    }
    private Object existing(Object world,Endpoint station)throws ReflectiveOperationException {
        if(!read(()->access.exists(world,station.x,station.y,station.z))){throw failure("原空炉位置未加载");}
        budget();Object tile=access.tile(world,station);budget();if(tile==null){throw failure("原空炉精确实体未确认");}return tile;
    }
    private Map<String,Object> emptyState(Object tile)throws ReflectiveOperationException {
        budget();int[] state=access.state(tile);budget();
        if(state==null||state.length!=6){throw failure("空炉独立字段布局未确认");}
        for(int value:state){if(value!=0){throw failure("原空炉三槽非全空或三个计时非零，未修改现场");}}
        return data("inputPresent",false,"fuelPresent",false,"outputPresent",false,"burnTime",state[3],"currentItemBurnTime",state[4],"cookTime",state[5]);
    }
    private double[] position(Object player)throws ReflectiveOperationException {
        budget();double[] value=access.position(player);budget();
        if(value==null||value.length!=6){throw failure("真实玩家位置缺失");}value=value.clone();
        for(double coordinate:value){if(Double.isNaN(coordinate)||Double.isInfinite(coordinate)||Math.abs(coordinate)>29999996){throw failure("真实玩家位置越界");}}
        return value;
    }
    private void budget()throws ReflectiveOperationException {
        if(access.nanoTime()-started>50000000L){throw failure("空炉辅助合作预算耗尽，不派新操作");}
    }
    private interface Read<T>{T get()throws ReflectiveOperationException;}
    private <T>T read(Read<T> operation)throws ReflectiveOperationException{budget();T result=operation.get();budget();return result;}
    private static double distance(double[] p,int x,int y,int z){double dx=x+0.5-p[0],dy=y+0.5-p[1],dz=z+0.5-p[2];return dx*dx+dy*dy+dz*dz;}
    private static boolean edge(int coordinate){int local=Math.floorMod(coordinate,16);return local==0||local==15;}
    private static Map<String,Object> data(Object...pairs){Map<String,Object> value=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2){value.put((String)pairs[i],pairs[i+1]);}return Collections.unmodifiableMap(value);}
    private static Map<String,Object> pureMap(Map<?,?> raw,int depth,int[] count)throws ReflectiveOperationException {
        if(raw==null||depth>12||++count[0]>512){throw failure("空炉观察结果规模无效");}
        Map<String,Object> value=new LinkedHashMap<String,Object>();
        for(Map.Entry<?,?> entry:raw.entrySet()){
            if(!(entry.getKey() instanceof String)){throw failure("空炉结果键不是字符串");}
            value.put((String)entry.getKey(),pure(entry.getValue(),depth+1,count));
        }return Collections.unmodifiableMap(value);
    }
    private static Object pure(Object raw,int depth,int[] count)throws ReflectiveOperationException {
        if(depth>12||++count[0]>512){throw failure("空炉观察结果规模无效");}
        if(raw==null||raw instanceof String||raw instanceof Boolean||raw instanceof Integer||raw instanceof Long){return raw;}
        if(raw instanceof Map<?,?>){return pureMap((Map<?,?>)raw,depth,count);}
        if(raw instanceof List<?>){List<Object> value=new ArrayList<Object>();for(Object child:(List<?>)raw){value.add(pure(child,depth+1,count));}return Collections.unmodifiableList(value);}
        throw failure("空炉结果包含非纯数据");
    }
    private static ReflectiveOperationException failure(String reason){return new ReflectiveOperationException(reason);}
    interface Access {
        default long nanoTime(){return System.nanoTime();}
        Object world(Object player)throws ReflectiveOperationException;
        boolean remote(Object world)throws ReflectiveOperationException;
        int dimension(Object world)throws ReflectiveOperationException;
        double[] position(Object player)throws ReflectiveOperationException;
        boolean exists(Object world,int x,int y,int z)throws ReflectiveOperationException;
        boolean air(Object world,int x,int y,int z)throws ReflectiveOperationException;
        boolean support(Object world,int x,int y,int z)throws ReflectiveOperationException;
        boolean entityFree(Object world,int x,int y,int z)throws ReflectiveOperationException;
        boolean place(Object world,Endpoint station)throws ReflectiveOperationException;
        Object tile(Object world,Endpoint station)throws ReflectiveOperationException;
        int[] state(Object tile)throws ReflectiveOperationException;
        Map<String,Object> capture(Object player,String worldKey,Endpoint station)throws ReflectiveOperationException;
    }
    private static final class ReflectiveAccess implements Access {
        private final DevChestFixture.ReflectiveAccess safe=new DevChestFixture.ReflectiveAccess();
        @Override public Object world(Object player)throws ReflectiveOperationException{return safe.world(player);}
        @Override public boolean remote(Object world)throws ReflectiveOperationException{return safe.remote(world);}
        @Override public int dimension(Object world)throws ReflectiveOperationException{return safe.dimension(world);}
        @Override public double[] position(Object player)throws ReflectiveOperationException {
            // 此工具只用真实脚位置判距；直接读字段，避免末次复核触发getEyeHeight等实体虚钩子。
            double x=((Number)field(player.getClass(),player,"posX","field_70165_t")).doubleValue();
            double y=((Number)field(player.getClass(),player,"posY","field_70163_u")).doubleValue();
            double z=((Number)field(player.getClass(),player,"posZ","field_70161_v")).doubleValue();
            return new double[]{x,y,z,x,y,z};
        }
        @Override public boolean exists(Object world,int x,int y,int z)throws ReflectiveOperationException{return safe.exists(world,x,y,z);}
        @Override public boolean air(Object world,int x,int y,int z)throws ReflectiveOperationException{return safe.air(world,x,y,z);}
        @Override public boolean support(Object world,int x,int y,int z)throws ReflectiveOperationException{return safe.support(world,x,y,z);}
        @Override public boolean entityFree(Object world,int x,int y,int z)throws ReflectiveOperationException{return safe.entityFree(world,x,y,z);}
        @Override public boolean place(Object world,Endpoint station)throws ReflectiveOperationException {
            Object furnace=field(Class.forName("net.minecraft.init.Blocks"),null,"furnace","field_150460_al");
            return (Boolean)method(world.getClass(),new Class<?>[]{int.class,int.class,int.class,Class.forName("net.minecraft.block.Block"),int.class,int.class},"setBlock","func_147465_d")
                    .invoke(world,station.x,station.y,station.z,furnace,0,3);
        }
        @Override public Object tile(Object world,Endpoint station)throws ReflectiveOperationException {
            Object block=method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getBlock","func_147439_a").invoke(world,station.x,station.y,station.z);
            if(block!=field(Class.forName("net.minecraft.init.Blocks"),null,"furnace","field_150460_al")){return null;}
            Object tile=method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getTileEntity","func_147438_o").invoke(world,station.x,station.y,station.z);
            if(tile==null||tile.getClass()!=Class.forName("net.minecraft.tileentity.TileEntityFurnace")
                    ||field(tile.getClass(),tile,"worldObj","field_145850_b")!=world
                    ||!Integer.valueOf(station.x).equals(field(tile.getClass(),tile,"xCoord","field_145851_c"))
                    ||!Integer.valueOf(station.y).equals(field(tile.getClass(),tile,"yCoord","field_145848_d"))
                    ||!Integer.valueOf(station.z).equals(field(tile.getClass(),tile,"zCoord","field_145849_e"))){return null;}
            return tile;
        }
        @Override public int[] state(Object tile)throws ReflectiveOperationException {
            Object[] slots=nativeSlots(tile,Class.forName("net.minecraft.item.ItemStack"));
            return new int[]{slots[0]==null?0:1,slots[1]==null?0:1,slots[2]==null?0:1,
                    integer(field(tile.getClass(),tile,"furnaceBurnTime","field_145956_a")),
                    integer(field(tile.getClass(),tile,"currentItemBurnTime","field_145963_i")),
                    integer(field(tile.getClass(),tile,"furnaceCookTime","field_145961_j"))};
        }
        private static Object[] nativeSlots(Object tile,Class<?> stack)throws ReflectiveOperationException {
            // Forge1614：n为原生三槽；k是静态侧槽int[]，不能作为库存数组读取。
            Object raw=field(tile.getClass(),tile,"furnaceItemStacks","field_145957_n");
            if(raw==null||raw.getClass()!=java.lang.reflect.Array.newInstance(stack,0).getClass()||((Object[])raw).length!=3){throw failure("原生空炉三槽字段未确认");}
            return (Object[])raw;
        }
        @Override public Map<String,Object> capture(Object player,String worldKey,Endpoint station)throws ReflectiveOperationException {
            return new FurnaceReader(player,worldKey).capture(station).toData();
        }
        private static int integer(Object value)throws ReflectiveOperationException {if(!(value instanceof Integer)){throw failure("原生空炉计时非int");}return (Integer)value;}
        private static Object field(Class<?> type,Object target,String...names)throws ReflectiveOperationException {
            for(;type!=null;type=type.getSuperclass()){for(String name:names){try{Field value=type.getDeclaredField(name);value.setAccessible(true);return value.get(target);}catch(NoSuchFieldException absent){/* 本版原生别名。 */}}}
            throw failure("原生空炉字段缺失");
        }
        private static Method method(Class<?> type,Class<?>[] parameters,String...names)throws ReflectiveOperationException {
            for(String name:names){try{return type.getMethod(name,parameters);}catch(NoSuchMethodException absent){/* 本版原生别名。 */}}throw failure("原生空炉方法缺失");
        }
    }
}
