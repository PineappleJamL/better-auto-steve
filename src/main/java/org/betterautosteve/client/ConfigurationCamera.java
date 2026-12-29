package org.betterautosteve.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** 只持有自己开启的镜头；远处射线只产生位置标记，不读取库存。 */
public final class ConfigurationCamera {
    private static final double RANGE=50.0;
    private static final int CELL_LIMIT=256;
    private final Access access;
    private final Thread owner=Thread.currentThread();
    private Lease current;

    public ConfigurationCamera() throws ReflectiveOperationException { this(new ReflectiveAccess()); }
    ConfigurationCamera(Access access) { this.access=access; }
    // Freecam的NONE.toString()实际返回None；显示文案不代表稳定的三脚架身份。
    static boolean noTripod(Object value){return value instanceof Enum<?> && "NONE".equals(((Enum<?>)value).name());}
    /** 点燃和未点燃炉共用精确BlockFurnace类；未知子类仍不能借库存接口进入白名单。 */
    static boolean selectableBlock(Object value,Class<?> chest,Class<?> bench,Class<?> furnace){
        return value!=null&&(value.getClass()==chest||value.getClass()==bench||value.getClass()==furnace);
    }
    static Object inventoryTarget(Object target,Object world,int x,int y,int z,Object expected,Class<?> inventoryType,
            Method loaded,Method block,Method tile)throws ReflectiveOperationException {
        if(target==null||world==null||y<0||y>255||!Boolean.TRUE.equals(loaded.invoke(world,x,y,z))||block.invoke(world,x,y,z)!=target){return null;}
        Object current=tile.invoke(world,x,y,z);
        if(!inventoryType.isInstance(current)||expected!=null&&expected!=current){return null;}
        if(!Boolean.TRUE.equals(loaded.invoke(world,x,y,z))||block.invoke(world,x,y,z)!=target||tile.invoke(world,x,y,z)!=current){return null;}
        return ReflectiveAccess.get(current,"worldObj","field_145850_b")==world
                &&Integer.valueOf(x).equals(ReflectiveAccess.get(current,"xCoord","field_145851_c"))
                &&Integer.valueOf(y).equals(ReflectiveAccess.get(current,"yCoord","field_145848_d"))
                &&Integer.valueOf(z).equals(ReflectiveAccess.get(current,"zCoord","field_145849_e"))
                &&Boolean.FALSE.equals(ReflectiveAccess.get(current,"tileEntityInvalid","field_145846_f"))?current:null;
    }
    static Object[] gtTarget(Object target,Object world,int x,int y,int z,Object[] expected,
            Class<?> blockType,Class<?> baseType,Class<?> metaType,Method loaded,Method block,Method tile)throws ReflectiveOperationException {
        if(target==null||world==null||target.getClass()!=blockType||y<0||y>255
                ||!Boolean.TRUE.equals(loaded.invoke(world,x,y,z))||block.invoke(world,x,y,z)!=target){return null;}
        Object current=tile.invoke(world,x,y,z);
        if(current==null||current.getClass()!=baseType){return null;}
        Object meta=ReflectiveAccess.get(current,"mMetaTileEntity");
        if(meta==null||meta.getClass()!=metaType||expected!=null&&(expected.length!=2||expected[0]!=current||expected[1]!=meta)){return null;}
        // 世界查询先完成，随后只读原字段；查询回调不能在末尾换机器后仍发布旧命中。
        if(!Boolean.TRUE.equals(loaded.invoke(world,x,y,z))||block.invoke(world,x,y,z)!=target||tile.invoke(world,x,y,z)!=current){return null;}
        if(ReflectiveAccess.get(current,"mMetaTileEntity")!=meta||ReflectiveAccess.get(meta,"mBaseMetaTileEntity")!=current
                ||!Short.valueOf((short)103).equals(ReflectiveAccess.get(current,"mID"))
                ||!Boolean.TRUE.equals(ReflectiveAccess.get(current,"mMetaTileEntityValid"))
                ||!Boolean.FALSE.equals(ReflectiveAccess.get(current,"isDead"))
                ||!Boolean.FALSE.equals(ReflectiveAccess.get(current,"tileEntityInvalid","field_145846_f"))
                ||ReflectiveAccess.get(current,"worldObj","field_145850_b")!=world
                ||!Integer.valueOf(x).equals(ReflectiveAccess.get(current,"xCoord","field_145851_c"))
                ||!Integer.valueOf(y).equals(ReflectiveAccess.get(current,"yCoord","field_145848_d"))
                ||!Integer.valueOf(z).equals(ReflectiveAccess.get(current,"zCoord","field_145849_e"))){return null;}
        return new Object[]{current,meta};
    }

    public Lease open() throws ReflectiveOperationException {
        checkThread();
        if(current!=null && !current.closed){throw new IllegalStateException("配置镜头尚未关闭");}
        State before=access.state();
        if(before.world==null || before.player==null || before.controller==null || before.render!=before.player
                || before.active || before.control || !before.none){throw new IllegalStateException("已有外部镜头或角色状态不支持配置");}
        // enable可能已经改变游戏状态才抛异常；调用前就保留不可选择的清理上下文。
        current=new Lease(this,before);
        try {
            access.enable(before.controller);
            State after=access.state();
            if(!newlyOwned(before,after)){
                throw new IllegalStateException("Freecam未建立独立配置镜头");
            }
            current.state=after;return current;
        } catch(ReflectiveOperationException | RuntimeException | LinkageError error){
            // 启用方法可能先改变状态再抛异常；只回收仍能精确证明属于此次启用的镜头。
            try{
                current.closing=true;current.revoked=true;
                if(current.state==null){State after=access.state();if(newlyOwned(before,after)){current.state=after;}}
                // 回收失败仍保留可重试句柄，调用方不能因open抛出便释放配置门闩。
                if(current!=null){close(current);}
            }
            catch(ReflectiveOperationException | RuntimeException | LinkageError cleanup){error.addSuppressed(cleanup);}
            throw error;
        }
    }
    private static boolean newlyOwned(State before,State after){
        return after.controller==before.controller && after.world==before.world && after.player==before.player
                && after.dimension==before.dimension && after.active && !after.control && after.none
                && after.exactCamera && after.render!=before.player;
    }
    public boolean valid(Lease lease) {
        checkThread();
        if(lease==null || lease.camera!=this || lease.closed || lease.revoked || lease.state==null || current!=lease){return false;}
        try{
            if(matches(lease,access.state())){return true;}
            lease.lost=true;
        } catch(ReflectiveOperationException | RuntimeException | LinkageError error){
            // 读失败只是未知，不能当成已证外部接管而释放活动镜头的清理门闩。
        }
        lease.revoked=true;lease.closing=true;return false;
    }
    public Lease pendingCleanup(){
        checkThread();return current!=null && current.closing && !current.closed?current:null;
    }
    private static boolean matches(Lease lease,State state){
        return state.controller==lease.state.controller && state.world==lease.state.world
                && state.player==lease.state.player && state.render==lease.state.render
                && state.dimension==lease.state.dimension && state.active && !state.control && state.none && state.exactCamera;
    }
    public void close(Lease lease) throws ReflectiveOperationException {
        checkThread();if(lease==null || lease.camera!=this || lease.closed || current!=lease){return;}
        // 先撤销选择许可；失败不允许旧镜头继续标记。仅同一拥有对象可关闭。
        lease.revoked=true;lease.closing=true;
        // 原生启用的临时偏好未恢复时保留门闩，允许同线程精确重试。
        access.restorePreference();
        State now=access.state();
        if(!sameContext(lease.before,now)) { finishClose(lease);return; }
        if(lease.state==null){
            // 从未读到确切相机对象时不能猜测所有权；只接受原视角恢复或明确第三方渲染实体。
            if((!now.active && now.render==now.player) || (now.render!=now.player && !now.exactCamera)){finishClose(lease);return;}
            throw new IllegalStateException("启用结果仍不明，请先恢复角色视角；保留配置清理门闩");
        }
        if(now.render!=lease.state.render || !now.exactCamera || now.control || !now.none){finishClose(lease);return;}
        if(!lease.lost && now.active){
            access.disable(lease.state.controller);
            State after=access.state();
            if(!sameContext(lease.before,after) || after.render!=lease.state.render){finishClose(lease);return;}
        }
        throw new IllegalStateException("Freecam关闭或所有权尚未确认，继续保留配置清理门闩");
    }
    private static boolean sameContext(State before,State now){
        return before.controller==now.controller && before.world==now.world && before.player==now.player && before.dimension==now.dimension;
    }
    private void finishClose(Lease lease){
        lease.closed=true;current=null;
    }
    public double[] cameraPosition(Lease lease) throws ReflectiveOperationException {
        require(lease);return position(lease.state.render);
    }
    public double[] cameraPosition(Lease lease,float partialTicks)throws ReflectiveOperationException {
        require(lease);return renderPosition(lease.state.render,partialTicks);
    }
    static double[] renderPosition(Object entity,float partialTicks)throws ReflectiveOperationException {
        if(!Float.isFinite(partialTicks)||partialTicks<0||partialTicks>1){throw new IllegalArgumentException("渲染帧比例无效");}
        double[] previous={ReflectiveAccess.number(entity,"lastTickPosX","field_70142_S"),ReflectiveAccess.number(entity,"lastTickPosY","field_70137_T"),ReflectiveAccess.number(entity,"lastTickPosZ","field_70136_U")};
        double[] current={ReflectiveAccess.number(entity,"posX","field_70165_t"),ReflectiveAccess.number(entity,"posY","field_70163_u"),ReflectiveAccess.number(entity,"posZ","field_70161_v")};
        if(!finite(previous)||!finite(current)){throw new IllegalStateException("渲染位置不可用");}
        for(int axis=0;axis<3;axis++){previous[axis]+=(current[axis]-previous[axis])*partialTicks;}return previous;
    }
    public double[] playerPosition(Lease lease) throws ReflectiveOperationException {
        require(lease);return position(lease.state.player);
    }
    public int dimension(Lease lease){require(lease);return lease.state.dimension;}
    private double[] position(Object entity)throws ReflectiveOperationException {
        double[] value=access.position(entity);
        if(value==null || value.length!=3 || !finite(value)){throw new IllegalStateException("位置不可用");}
        return value.clone();
    }
    public int[] pick(Lease lease) throws ReflectiveOperationException {
        require(lease);
        double[] direction=access.ray(lease.state.render);
        if(direction==null || direction.length!=6 || !finite(direction)){return null;}
        double length=Math.sqrt(direction[3]*direction[3]+direction[4]*direction[4]+direction[5]*direction[5]);
        if(!Double.isFinite(length) || length<1.0e-8){return null;}
        double[] ray=direction.clone();
        for(int i=0;i<3;i++){
            if(Math.abs(ray[i])>29999984 || (i==1 && (ray[i]<0 || ray[i]>=256))){return null;}
            ray[i+3]=ray[i]+direction[i+3]/length*RANGE;
        }
        // 实体列表超限或任一实体遮挡均保守拒绝；不从相机位置取得物流授权。
        if(!access.entitiesClear(lease.state.world,lease.state.player,lease.state.render,ray)){return null;}
        int[] cell={floor(ray[0]),floor(ray[1]),floor(ray[2])},step=new int[3];
        double[] next=new double[3];
        for(int i=0;i<3;i++){
            double d=ray[i+3]-ray[i];step[i]=d>0?1:d<0?-1:0;
            next[i]=step[i]==0?Double.POSITIVE_INFINITY:((step[i]>0?cell[i]+1:cell[i])-ray[i])/d;
        }
        int visited=1;
        int initialSide=visit(lease,cell,ray);
        if(initialSide==-2){return null;}
        if(initialSide>=0){return result(lease,cell,initialSide);}
        while(visited<CELL_LIMIT){
            double t=Math.min(next[0],Math.min(next[1],next[2]));if(t>1 || !Double.isFinite(t)){return null;}
            int mask=0;for(int i=0;i<3;i++){if(Math.abs(next[i]-t)<1.0e-10){mask|=1<<i;}}
            // 同时穿过棱/角时检查所有接触格；只走一个轴会漏掉遮挡方块。
            int[] hit=null;
            for(int subset=1;subset<8;subset++){
                if((subset&mask)!=subset){continue;}
                if(++visited>CELL_LIMIT){return null;}
                int[] candidate=cell.clone();for(int i=0;i<3;i++){if((subset&(1<<i))!=0){candidate[i]+=step[i];}}
                int side=visit(lease,candidate,ray);if(side==-2){return null;}
                if(side>=0){if(hit!=null){return null;}hit=result(lease,candidate,side);}
            }
            if(hit!=null){return hit;}
            // 从整数格边界重算，避免累计舍入将恰好50格的接触推到射线之外。
            for(int i=0;i<3;i++){if((mask&(1<<i))!=0){
                cell[i]+=step[i];next[i]=((step[i]>0?cell[i]+1:cell[i])-ray[i])/(ray[i+3]-ray[i]);
            }}
        }
        return null;
    }
    private int visit(Lease lease,int[] cell,double[] ray)throws ReflectiveOperationException {
        if(cell[1]<0 || cell[1]>255 || !access.loaded(lease.state.world,cell[0],cell[1],cell[2])){return -2;}
        return access.side(lease.state.world,cell[0],cell[1],cell[2],ray);
    }
    private int[] result(Lease lease,int[] cell,int side){
        if(side>5 || !valid(lease)){return null;}return new int[]{lease.state.dimension,cell[0],cell[1],cell[2],side};
    }
    private void require(Lease lease){checkThread();if(!valid(lease)){throw new IllegalStateException("配置镜头已失效");}}
    private void checkThread(){if(Thread.currentThread()!=owner){throw new IllegalStateException("配置镜头只能在客户端原线程访问");}}
    private static int floor(double n){return (int)Math.floor(n);}
    private static boolean finite(double[] values){for(double n:values){if(!Double.isFinite(n)){return false;}}return true;}

    public static final class Lease {
        private final ConfigurationCamera camera;private final State before;private State state;private boolean closed,revoked,closing,lost;
        private Lease(ConfigurationCamera camera,State before){this.camera=camera;this.before=before;}
    }
    interface Access {
        State state()throws ReflectiveOperationException;
        void enable(Object controller)throws ReflectiveOperationException;
        default void restorePreference()throws ReflectiveOperationException { }
        void disable(Object controller)throws ReflectiveOperationException;
        double[] position(Object entity)throws ReflectiveOperationException;
        double[] ray(Object entity)throws ReflectiveOperationException;
        boolean entitiesClear(Object world,Object player,Object camera,double[] ray)throws ReflectiveOperationException;
        boolean loaded(Object world,int x,int y,int z)throws ReflectiveOperationException;
        /** -2为不可认证遮挡，-1为未命中，0..5为真实命中面。 */
        int side(Object world,int x,int y,int z,double[] ray)throws ReflectiveOperationException;
    }
    static final class State {
        final Object controller,world,player,render;final boolean active,control,none,exactCamera;final int dimension;
        State(Object controller,Object world,Object player,Object render,boolean active,boolean control,boolean none,boolean exactCamera,int dimension){
            this.controller=controller;this.world=world;this.player=player;this.render=render;this.active=active;this.control=control;this.none=none;this.exactCamera=exactCamera;this.dimension=dimension;
        }
    }
    static final class FirstPersonEnable {
        private final Field perspective;private final Object firstPerson;private final Method enable;
        private Object previous;private boolean pending;
        FirstPersonEnable(Field perspective,Object firstPerson,Method enable){this.perspective=perspective;this.firstPerson=firstPerson;this.enable=enable;}
        void enable(Object controller)throws ReflectiveOperationException {
            if(pending){throw new IllegalStateException("Freecam初始视角偏好尚未恢复");}
            previous=perspective.get(null);pending=true;
            Throwable failure=null;
            try{
                // 仅同步原生enable期间覆盖公开字段；不调用配置管理器，不落盘，不写真实玩家姿态。
                perspective.set(null,firstPerson);enable.invoke(controller);
            }catch(ReflectiveOperationException | RuntimeException | LinkageError error){failure=error;throw error;}
            finally{
                try{restore();}
                catch(ReflectiveOperationException | RuntimeException | LinkageError error){
                    if(failure==null){throw error;}failure.addSuppressed(error);
                }
            }
        }
        void restore()throws ReflectiveOperationException {
            if(pending){
                // 跨帧重试只能撤销自己的临时值；原值或外部新偏好均保留，读失败仍保留债务。
                Object current=perspective.get(null);
                if(current==firstPerson && current!=previous){perspective.set(null,previous);}
                pending=false;previous=null;
            }
        }
    }
    private static final class ReflectiveAccess implements Access {
        private final Object minecraft,air;
        private final Class<?> cameraType,controllerType,worldType,vectorType,chestType,benchType,furnaceType;
        private final Method instance,disable,active,control,slot,exists,block,tile,vector,collision;
        private final Class<?> inventoryType=Class.forName("net.minecraft.inventory.IInventory");
        private final FirstPersonEnable firstPerson;
        ReflectiveAccess()throws ReflectiveOperationException {
            Class<?> mc=Class.forName("net.minecraft.client.Minecraft");minecraft=method(mc,new Class<?>[0],"getMinecraft","func_71410_x").invoke(null);
            controllerType=Class.forName("com.caedis.freecam.camera.FreecamController");cameraType=Class.forName("com.caedis.freecam.camera.CameraEntity");
            instance=controllerType.getMethod("instance");disable=controllerType.getMethod("disable");
            Class<?> misc=Class.forName("com.caedis.freecam.config.MiscConfig",true,controllerType.getClassLoader());
            Field perspective=misc.getField("initialPerspective");
            firstPerson=new FirstPersonEnable(perspective,perspective.getType().getField("FIRST_PERSON").get(null),controllerType.getMethod("enable"));
            active=controllerType.getMethod("isActive");control=controllerType.getMethod("isPlayerControlled");slot=controllerType.getMethod("getActiveSlot");
            worldType=Class.forName("net.minecraft.world.World");vectorType=Class.forName("net.minecraft.util.Vec3");
            chestType=Class.forName("net.minecraft.block.BlockChest");benchType=Class.forName("net.minecraft.block.BlockWorkbench");
            furnaceType=Class.forName("net.minecraft.block.BlockFurnace");
            exists=method(worldType,new Class<?>[]{int.class,int.class,int.class},"blockExists","func_72899_e");
            block=method(worldType,new Class<?>[]{int.class,int.class,int.class},"getBlock","func_147439_a");
            tile=method(worldType,new Class<?>[]{int.class,int.class,int.class},"getTileEntity","func_147438_o");
            vector=method(vectorType,new Class<?>[]{double.class,double.class,double.class},"createVectorHelper","func_72443_a");
            collision=method(Class.forName("net.minecraft.block.Block"),new Class<?>[]{worldType,int.class,int.class,int.class,vectorType,vectorType},"collisionRayTrace","func_149731_a");
            air=get(Class.forName("net.minecraft.init.Blocks"),(Object)null,"air","field_150350_a");
        }
        @Override public State state()throws ReflectiveOperationException {
            Object c=instance.invoke(null),world=get(minecraft,"theWorld","field_71441_e"),player=get(minecraft,"thePlayer","field_71439_g"),render=get(minecraft,"renderViewEntity","field_71451_h");
            boolean same=world!=null && player!=null && get(player,"worldObj","field_70170_p")==world
                    && render!=null && get(render,"worldObj","field_70170_p")==world;
            int dimension=player==null?0:((Number)get(player,"dimension","field_71093_bK")).intValue();
            return new State(c,same?world:null,player,render,c!=null && Boolean.TRUE.equals(active.invoke(c)),
                    c!=null && Boolean.TRUE.equals(control.invoke(c)),c!=null && noTripod(slot.invoke(c)),render!=null && render.getClass()==cameraType,dimension);
        }
        @Override public void enable(Object c)throws ReflectiveOperationException {firstPerson.enable(c);}
        @Override public void restorePreference()throws ReflectiveOperationException {firstPerson.restore();}
        @Override public void disable(Object c)throws ReflectiveOperationException {disable.invoke(c);}
        @Override public double[] position(Object e)throws ReflectiveOperationException {
            return new double[]{number(e,"posX","field_70165_t"),number(e,"posY","field_70163_u"),number(e,"posZ","field_70161_v")};
        }
        @Override public double[] ray(Object e)throws ReflectiveOperationException {
            double[] p=position(e);Object look=method(e.getClass(),new Class<?>[]{float.class},"getLook","func_70676_i").invoke(e,1.0f);
            p[1]+=((Number)method(e.getClass(),new Class<?>[0],"getEyeHeight","func_70047_e").invoke(e)).doubleValue();
            return new double[]{p[0],p[1],p[2],number(look,"xCoord","field_72450_a"),number(look,"yCoord","field_72448_b"),number(look,"zCoord","field_72449_c")};
        }
        @Override public boolean entitiesClear(Object w,Object player,Object camera,double[] ray)throws ReflectiveOperationException {
            Object value=get(w,"loadedEntityList","field_72996_f");if(!(value instanceof List<?>)){return false;}
            List<?> entities=(List<?>)value;if(entities.size()>256){return false;}
            for(Object e:entities){
                if(e==player || e==camera){continue;}
                if(e==null || get(e,"worldObj","field_70170_p")!=w){return false;}
                Object box=get(e,"boundingBox","field_70121_D");if(box==null){return false;}
                double[] bounds={number(box,"minX","field_72340_a"),number(box,"minY","field_72338_b"),number(box,"minZ","field_72339_c"),number(box,"maxX","field_72336_d"),number(box,"maxY","field_72337_e"),number(box,"maxZ","field_72334_f")};
                if(!finite(bounds) || intersects(ray,bounds)){return false;}
            }
            return true;
        }
        private static boolean intersects(double[] ray,double[] bounds){
            double low=0,high=1;
            for(int i=0;i<3;i++){
                if(bounds[i]>bounds[i+3]){return true;}
                double d=ray[i+3]-ray[i];
                if(Math.abs(d)<1.0e-12){if(ray[i]<bounds[i]-0.1 || ray[i]>bounds[i+3]+0.1){return false;}}
                else{double a=(bounds[i]-0.1-ray[i])/d,b=(bounds[i+3]+0.1-ray[i])/d;low=Math.max(low,Math.min(a,b));high=Math.min(high,Math.max(a,b));if(low>high){return false;}}
            }
            return true;
        }
        @Override public boolean loaded(Object w,int x,int y,int z)throws ReflectiveOperationException {return Boolean.TRUE.equals(exists.invoke(w,x,y,z));}
        @Override public int side(Object w,int x,int y,int z,double[] ray)throws ReflectiveOperationException {
            Object target=block.invoke(w,x,y,z);if(target==air){return -1;}
            // 正规库存能力可成为候选；仅核类型和当前实体，不借配置镜头远读库存。
            boolean original=selectableBlock(target,chestType,benchType,furnaceType);Object inventory=null;
            if(!original){
                inventory=inventoryTarget(target,w,x,y,z,null,inventoryType,exists,block,tile);
                if(inventory==null){return -2;}
            }
            // 原版箱体会查询相邻箱；先认证整个邻域已加载，再调用原生形状方法。
            for(int dx=-1;dx<=1;dx++){for(int dy=-1;dy<=1;dy++){for(int dz=-1;dz<=1;dz++){
                if(y+dy<0 || y+dy>255 || !loaded(w,x+dx,y+dy,z+dz)){return -2;}
            }}}
            Object start=vector.invoke(null,ray[0],ray[1],ray[2]),end=vector.invoke(null,ray[3],ray[4],ray[5]);
            Object hit=collision.invoke(target,w,x,y,z,start,end);
            if(inventory!=null&&inventoryTarget(target,w,x,y,z,inventory,inventoryType,exists,block,tile)==null){return -2;}
            if(hit==null){return -1;}
            if(((Number)get(hit,"blockX","field_72311_b")).intValue()!=x || ((Number)get(hit,"blockY","field_72312_c")).intValue()!=y
                    || ((Number)get(hit,"blockZ","field_72309_d")).intValue()!=z){return -2;}
            int side=((Number)get(hit,"sideHit","field_72310_e")).intValue();return side>=0 && side<=5?side:-2;
        }
        private static double number(Object o,String... names)throws ReflectiveOperationException {return ((Number)get(o,names)).doubleValue();}
        private static Object get(Object o,String... names)throws ReflectiveOperationException {return get(o.getClass(),o,names);}
        private static Object get(Class<?> type,Object o,String... names)throws ReflectiveOperationException {
            for(Class<?> c=type;c!=null;c=c.getSuperclass()){for(String name:names){try{Field f=c.getDeclaredField(name);f.setAccessible(true);return f.get(o);}catch(NoSuchFieldException ignored){/* 检查另一映射。 */}}}
            throw new NoSuchFieldException(type.getName()+":"+names[0]);
        }
        private static Method method(Class<?> c,Class<?>[] args,String... names)throws NoSuchMethodException {
            for(String name:names){try{return c.getMethod(name,args);}catch(NoSuchMethodException ignored){/* 检查另一映射。 */}}
            throw new NoSuchMethodException(c.getName()+":"+names[0]);
        }
    }
}
