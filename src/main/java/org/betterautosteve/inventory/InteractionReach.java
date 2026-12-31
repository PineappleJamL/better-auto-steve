package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Method;
import java.util.function.IntPredicate;
import static org.betterautosteve.inventory.GenericFluidPort.call;
import static org.betterautosteve.inventory.GenericFluidPort.field;

/** 自动任务核实原生触及距离，手动点选另核世界射线，不改变视角，也不替代站点权限与原生可用性检查。 */
public final class InteractionReach {
    private static final Class<?>[] NONE=new Class<?>[0];
    private static final Object[] NO_ARGS=new Object[0];
    private InteractionReach(){ }

    /** 只缓存发行版方法。每次使用都重新读取玩家位置、控制器范围和方块遮挡。 */
    private static final ClassValue<Ray> RAYS=new ClassValue<Ray>(){
        @Override protected Ray computeValue(Class<?> type){
            for(Method method:type.getMethods()){
                if(!"rayTraceBlocks".equals(method.getName())&&!"func_72933_a".equals(method.getName())){continue;}
                Class<?>[] args=method.getParameterTypes();
                if(args.length!=2||args[0]!=args[1]){continue;}
                for(String name:new String[]{"createVectorHelper","func_72443_a"}){
                    try{return new Ray(method,args[0].getMethod(name,double.class,double.class,double.class));}
                    catch(NoSuchMethodException missing){/* 继续核对发行版映射。 */}
                }
            }
            return null;
        }
    };

    // 只留给最后的无回调守卫。每次主动认证仍须按目标执行 canReach，位置一致本身不授予访问权限。
    static Pose pose(Object player)throws ReflectiveOperationException {return new Pose(player);}
    static final class Pose {
        final Object world,controller;
        final double x,y,z;
        private Pose(Object player)throws ReflectiveOperationException {
            world=field(player,"worldObj","field_70170_p");
            controller=field(player,"theItemInWorldManager","field_71134_c");
            x=(Double)field(player,"posX","field_70165_t");y=(Double)field(player,"posY","field_70163_u");
            z=(Double)field(player,"posZ","field_70161_v");
        }
        private boolean sameContext(Object player)throws ReflectiveOperationException {
            return field(player,"worldObj","field_70170_p")==world&&field(player,"theItemInWorldManager","field_71134_c")==controller;
        }
        boolean unchanged(Object player)throws ReflectiveOperationException {
            return sameContext(player)&&samePosition(player);
        }
        boolean movedWithinContext(Object player)throws ReflectiveOperationException {
            return sameContext(player)&&!samePosition(player);
        }
        private boolean samePosition(Object player)throws ReflectiveOperationException {
            return x==(Double)field(player,"posX","field_70165_t")&&y==(Double)field(player,"posY","field_70163_u")
                    &&z==(Double)field(player,"posZ","field_70161_v");
        }
    }

    public static double range(Object player){
        try{return reach(field(player,"theItemInWorldManager","field_71134_c"),false);}
        catch(ReflectiveOperationException|RuntimeException|LinkageError invalid){return 0;}
    }
    public static double clientRange(Object minecraft){
        try{return reach(field(minecraft,"playerController","field_71442_b"),true);}
        catch(ReflectiveOperationException|RuntimeException|LinkageError invalid){return 0;}
    }
    private static double reach(Object controller,boolean client)throws ReflectiveOperationException {
        double value=((Number)call(controller,NONE,NO_ARGS,"getBlockReachDistance","func_78757_d")).doubleValue();
        // Forge 1614 的 PlayerControllerMP 已扣除非创造模式的半格，服务端管理器返回原始距离。
        if(!client&&!(Boolean)call(controller,NONE,NO_ARGS,"isCreative","func_73083_d")){value-=0.5;}
        return Double.isFinite(value)&&value>0?value:0;
    }
    /** 自动物流只判定已加载方块的近点距离。双箱的连接、两半所有权和领地权限仍由调用方逐项核验。 */
    public static boolean canReach(Object player,Endpoint target){
        if(target==null||target.playerUuid!=null){return false;}
        return canReach(player,target.x,target.y,target.z)
                ||target.doubleChestAxis!=0&&canReach(player,target.x+(target.doubleChestAxis==1?1:0),
                        target.y,target.z+(target.doubleChestAxis==2?1:0));
    }
    public static boolean canReach(Object player,int x,int y,int z){
        return check(null,player,x,y,z,null,false);
    }
    public static boolean canReachClient(Object minecraft,Object player,int x,int y,int z){
        return minecraft!=null&&check(minecraft,player,x,y,z,null,false);
    }
    public static boolean canSee(Object player,Endpoint target){
        return target!=null&&target.playerUuid==null&&(canSee(player,target.x,target.y,target.z)
                ||target.doubleChestAxis!=0&&canSee(player,target.x+(target.doubleChestAxis==1?1:0),
                        target.y,target.z+(target.doubleChestAxis==2?1:0)));
    }
    public static boolean canSee(Object player,int x,int y,int z){
        return check(null,player,x,y,z,null,true);
    }
    public static boolean canSeeClient(Object game,Object player,int x,int y,int z){
        return game!=null&&check(game,player,x,y,z,null,true);
    }
    /** 自动任务的权限事件使用真实目标上最近的许可面，不能用来代替手动点击或选择端口。 */
    public static Hit taskHit(Object player,int x,int y,int z,IntPredicate allowed){
        Selection selection=new Selection(-1,allowed);
        return check(null,player,x,y,z,selection,false)?selection.hit:null;
    }
    /** 只用于本次原生交互。命中面与物品或流体端口的授权面分开。 */
    public static final class Hit {
        public final int side;
        public final double x,y,z;
        private final double eyeX,eyeY,eyeZ;
        private Hit(int side,double x,double y,double z,double eyeX,double eyeY,double eyeZ){
            this.side=side;this.x=x;this.y=y;this.z=z;this.eyeX=eyeX;this.eyeY=eyeY;this.eyeZ=eyeZ;
        }
        public boolean sameClientPosition(Object player)throws ReflectiveOperationException {
            return eyeX==(Double)field(player,"posX","field_70165_t")&&eyeY==(Double)field(player,"posY","field_70163_u")
                    &&eyeZ==(Double)field(player,"posZ","field_70161_v");
        }
        public boolean sameHit(Hit other){
            return other!=null&&side==other.side&&x==other.x&&y==other.y&&z==other.z
                    &&eyeX==other.eyeX&&eyeY==other.eyeY&&eyeZ==other.eyeZ;
        }
    }
    private static final class Selection {
        final int required;
        Hit hit;
        final IntPredicate allowed;
        Selection(int required,IntPredicate allowed){this.required=required;this.allowed=allowed;}
    }
    public static Hit clientHit(Object game,Object player,int x,int y,int z,int requiredSide){
        return clientHit(game,player,x,y,z,requiredSide,null);
    }
    public static Hit clientHit(Object game,Object player,int x,int y,int z,int requiredSide,IntPredicate allowed){
        if(game==null||requiredSide< -1||requiredSide>5){return null;}
        Selection selection=new Selection(requiredSide,allowed);
        return check(game,player,x,y,z,selection,true)?selection.hit:null;
    }
    public static Hit serverHit(Object player,int x,int y,int z){
        return serverHit(player,x,y,z,null);
    }
    public static Hit serverHit(Object player,int x,int y,int z,IntPredicate allowed){
        Selection selection=new Selection(-1,allowed);
        return check(null,player,x,y,z,selection,true)?selection.hit:null;
    }
    /** 仅供导航预估候选站位，实际操作必须从当前玩家重新认证。 */
    public static boolean canReachFrom(Object world,double px,double eye,double pz,double limit,int x,int y,int z){
        return canReachFrom(world,px,eye,pz,limit,x,y,z,63);
    }
    /** 开窗导航只传递本次已核准的面集合，真正的开窗再次读取封面。 */
    public static boolean canReachFrom(Object world,double px,double eye,double pz,double limit,int x,int y,int z,int faces){
        try{return inRange(world,px,eye,pz,limit,x,y,z,faces==63?null:new Selection(-1,side->(faces&(1<<side))!=0));}
        catch(ReflectiveOperationException|RuntimeException|LinkageError invalid){return false;}
    }
    public static boolean visibleFrom(Object world,double px,double eye,double pz,double limit,int x,int y,int z){
        try{return Double.isFinite(limit)&&limit>0&&visible(world,null,px,eye,pz,limit,x,y,z,null);}
        catch(ReflectiveOperationException|RuntimeException|LinkageError invalid){return false;}
    }
    private static boolean check(Object game,Object player,int x,int y,int z,Selection selection,boolean requireSight){
        try{
            Object world=field(player,"worldObj","field_70170_p");
            boolean client=game!=null;
            if(!Boolean.valueOf(client).equals(field(world,"isRemote","field_72995_K"))){return false;}
            if(client&&(field(game,"theWorld","field_71441_e")!=world||field(game,"thePlayer","field_71439_g")!=player)){return false;}
            Object controller=client?field(game,"playerController","field_71442_b"):field(player,"theItemInWorldManager","field_71134_c");
            double limit=reach(controller,client);
            if(limit<=0){return false;}
            double px=(Double)field(player,"posX","field_70165_t"),py=(Double)field(player,"posY","field_70163_u"),
                    pz=(Double)field(player,"posZ","field_70161_v");
            // 1.7.10 客户端 EntityLivingBase 射线始于 getPosition(1)，服务端玩家坐标为脚底。
            double eye=py+(client?0:((Number)call(player,NONE,NO_ARGS,"getEyeHeight","func_70047_e")).doubleValue());
            if(requireSight?!visible(world,player,px,eye,pz,limit,x,y,z,selection)
                    :!inRange(world,px,eye,pz,limit,x,y,z,selection)){return false;}
            // 原生射线及区块检查可能回调模组。角色移位或切换世界后不能发布旧结论。
            if(limit!=reach(controller,client)||!client&&eye!=py+((Number)call(player,NONE,NO_ARGS,"getEyeHeight","func_70047_e")).doubleValue()){return false;}
            return (client?field(game,"playerController","field_71442_b")==controller&&field(game,"theWorld","field_71441_e")==world
                    &&field(game,"thePlayer","field_71439_g")==player:field(player,"theItemInWorldManager","field_71134_c")==controller)
                    &&field(player,"worldObj","field_70170_p")==world&&px==(Double)field(player,"posX","field_70165_t")
                    &&py==(Double)field(player,"posY","field_70163_u")&&pz==(Double)field(player,"posZ","field_70161_v");
        }catch(ReflectiveOperationException|RuntimeException|LinkageError invalid){return false;}
    }

    private static double nearest(double eye,int block){return Math.max(block,Math.min(eye,block+1.0));}
    private static double distanceSq(double x,double y,double z){return x*x+y*y+z*z;}

    // 不查沿途方块，不加载目标区块。逻辑方块距离与手动射线、角色碰撞以及箱盖检查相互独立。
    private static boolean inRange(Object world,double px,double py,double pz,double limit,int x,int y,int z,Selection selection)
            throws ReflectiveOperationException {
        if(!(limit>0)||!Double.isFinite(limit)||!Double.isFinite(px+py+pz)||Math.abs(px)>30000000
                ||Math.abs(pz)>30000000||y<0||y>255||Math.abs((long)x)>30000000||Math.abs((long)z)>30000000){return false;}
        double ax=nearest(px,x),ay=nearest(py,y),az=nearest(pz,z);
        if(distanceSq(px-ax,py-ay,pz-az)>limit*limit){return false;}
        if(!Boolean.TRUE.equals(call(world,XYZ,new Object[]{x,y,z},"blockExists","func_72899_e"))){return false;}
        if(selection==null){return true;}
        double best=Double.POSITIVE_INFINITY;
        for(int side=0;side<6;side++){
            double hx=side==4?x:side==5?x+1:ax;
            double hy=side==0?y:side==1?y+1:ay;
            double hz=side==2?z:side==3?z+1:az;
            double distance=distanceSq(px-hx,py-hy,pz-hz);
            if(distance>limit*limit||distance>=best||selection.allowed!=null&&!selection.allowed.test(side)){continue;}
            selection.hit=new Hit(side,hx,hy,hz,px,py,pz);
            best=distance;
        }
        return selection.hit!=null;
    }
    private static final Class<?>[] XYZ={int.class,int.class,int.class};

    private static boolean visible(Object world,Object player,double px,double py,double pz,double limit,int x,int y,int z,Selection selection)
            throws ReflectiveOperationException {
        if(y<0||y>255||!Double.isFinite(px+py+pz)||Math.abs(px)>30000000||Math.abs(pz)>30000000){return false;}
        double ax=nearest(px,x),ay=nearest(py,y),az=nearest(pz,z);
        if(distanceSq(px-ax,py-ay,pz-az)>limit*limit){return false;}
        // 原版射线最多遍历 200 步。先核对沿途区块，绝不为了探测遮挡加载世界。
        int ox=(int)Math.floor(px),oz=(int)Math.floor(pz);
        if(Math.abs((long)ox-x)>201||Math.abs((long)oz-z)>201||Math.abs(py-y)>202){return false;}
        Ray ray=RAYS.get(world.getClass());
        if(ray==null){return false;}
        for(int cx=Math.min(ox,x)>>4;cx<=Math.max(ox,x)>>4;cx++){
            for(int cz=Math.min(oz,z)>>4;cz<=Math.max(oz,z)>>4;cz++){
                if(!Boolean.TRUE.equals(ray.loaded.invoke(world,cx==x>>4?x:cx<<4,y,cz==z>>4?z:cz<<4))){return false;}
            }
        }
        // 开窗优先沿玩家准星复核。普通距离检查仍从中心开始，不额外读取视线。
        if(selection!=null&&lookHit(ray,world,player,px,py,pz,limit,x,y,z,selection)){return true;}
        // 常见整方块只查一次。边界按实际近面命中判断，部分遮挡时再有限探测边角。
        if(ray.hit(world,px,py,pz,limit,x,y,z,selection,x+.5,y+.5,z+.5)){return true;}
        if(ray.hit(world,px,py,pz,limit,x,y,z,selection,inset(ax,x),inset(ay,y),inset(az,z))){return true;}
        for(int n=0;n<8;n++){
            if(ray.hit(world,px,py,pz,limit,x,y,z,selection,x+((n&1)==0?.0625:.9375),
                    y+((n&2)==0?.0625:.9375),z+((n&4)==0?.0625:.9375))){return true;}
        }
        return selection==null&&player!=null&&lookHit(ray,world,player,px,py,pz,limit,x,y,z,null);
    }
    private static boolean lookHit(Ray ray,Object world,Object player,double px,double py,double pz,double limit,
            int x,int y,int z,Selection selection)throws ReflectiveOperationException {
        // 射线止于目标格内，不能越出上面确认过的区块。
        Object look=call(player,new Class<?>[]{float.class},new Object[]{1F},"getLook","func_70676_i");
        double dx=(Double)field(look,"xCoord","field_72450_a"),dy=(Double)field(look,"yCoord","field_72448_b"),
                dz=(Double)field(look,"zCoord","field_72449_c");
        double t=Math.min(exit(px,dx,x),Math.min(exit(py,dy,y),exit(pz,dz,z)))-1e-6;
        double tx=px+t*dx,ty=py+t*dy,tz=pz+t*dz;
        return t>0&&tx>=x&&tx<x+1&&ty>=y&&ty<y+1&&tz>=z&&tz<z+1
                &&ray.hit(world,px,py,pz,limit,x,y,z,selection,tx,ty,tz);
    }
    private static double exit(double origin,double direction,int block){
        return direction==0?Double.POSITIVE_INFINITY:((direction>0?block+1:block)-origin)/direction;
    }
    private static double inset(double a,int block){return Math.max(block+1e-6,Math.min(a,block+1-1e-6));}

    private static final class Ray {
        final Method trace,vector,loaded;
        Ray(Method trace,Method vector)throws NoSuchMethodException {
            this.trace=trace;this.vector=vector;
            Method exists;
            try{exists=trace.getDeclaringClass().getMethod("blockExists",int.class,int.class,int.class);}
            catch(NoSuchMethodException absent){exists=trace.getDeclaringClass().getMethod("func_72899_e",int.class,int.class,int.class);}
            loaded=exists;
        }
        boolean hit(Object world,double px,double py,double pz,double limit,int x,int y,int z,Selection selection,double tx,double ty,double tz)
                throws ReflectiveOperationException {
            // 1.7.10 的 rayTraceBlocks 会原地推进起点。每次探测都从同一个真实眼位新建向量。
            Object hit=trace.invoke(world,vector.invoke(null,px,py,pz),vector.invoke(null,tx,ty,tz));
            if(hit==null||!"BLOCK".equals(String.valueOf(field(hit,"typeOfHit","field_72313_a")))
                    ||(Integer)field(hit,"blockX","field_72311_b")!=x||(Integer)field(hit,"blockY","field_72312_c")!=y
                    ||(Integer)field(hit,"blockZ","field_72309_d")!=z){return false;}
            Object point=field(hit,"hitVec","field_72307_f");
            double hx=(Double)field(point,"xCoord","field_72450_a"),hy=(Double)field(point,"yCoord","field_72448_b"),
                    hz=(Double)field(point,"zCoord","field_72449_c");
            if(!(hx>=x-1e-6&&hx<=x+1+1e-6&&hy>=y-1e-6&&hy<=y+1+1e-6&&hz>=z-1e-6&&hz<=z+1+1e-6
                    &&distanceSq(px-hx,py-hy,pz-hz)<=limit*limit+1e-10)){return false;}
            if(selection!=null){
                int side=(Integer)field(hit,"sideHit","field_72310_e");
                if(side<0||side>5||selection.required>=0&&side!=selection.required){return false;}
                if(selection.allowed!=null&&!selection.allowed.test(side)){return false;}
                selection.hit=new Hit(side,hx,hy,hz,px,py,pz);
            }
            return true;
        }
    }
}
