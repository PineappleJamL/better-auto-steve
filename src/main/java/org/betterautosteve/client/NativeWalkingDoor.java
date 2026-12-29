package org.betterautosteve.client;

import org.betterautosteve.inventory.InteractionReach;

import org.betterautosteve.inventory.NativeBlockAccess;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** 逐扇确认原生右键结果。客户端只观察，门的所有权仅保留在一体化服务端。 */
final class NativeWalkingDoor {
    private static final Class<?>[] NONE={};
    private static final Class<?>[] XYZ={int.class,int.class,int.class};
    private static final Class<?>[] VEC_COORDS={double.class,double.class,double.class};
    private static final Class<?>[] BOX_COORDS={double.class,double.class,double.class,double.class,double.class,double.class};
    private static final String MALISIS="net.malisis.doors.door.";
    private static final String ROTATING=MALISIS+"movement.RotatingDoorMovement";
    private static final String TILE=MALISIS+"tileentity.DoorTileEntity";
    private static final ClassValue<Probe> PROBES=new ClassValue<Probe>() {
        @Override protected Probe computeValue(Class<?> world){
            try{return new Probe(world);}
            catch(ReflectiveOperationException failure){throw new IllegalStateException("无法核对原生门接口",failure);}
        }
    };

    enum State { CLOSED, OPENING, OPENED, CLOSING, UNKNOWN }

    static final class Door {
        final int x,y,z,direction;
        final String block;
        final boolean reversed,centered,automatic;
        final State state;

        Door(int x,int y,int z,int direction,String block,boolean reversed,boolean centered,boolean automatic,State state){
            this.x=x;this.y=y;this.z=z;this.direction=direction;this.block=block;
            this.reversed=reversed;this.centered=centered;this.automatic=automatic;this.state=state;
        }

        boolean isOpen(){return state==State.OPENED;}
        boolean canOpen(){return automatic&&state==State.CLOSED;}

        boolean blocks(int dx,int dz){
            return (direction&1)==0?dx!=0:dz!=0;
        }

        boolean sameLayout(Door other){
            return other!=null&&x==other.x&&y==other.y&&z==other.z&&direction==other.direction
                    &&reversed==other.reversed&&centered==other.centered&&block.equals(other.block);
        }
    }

    static final class Ownership {
        private final Object world,player,tile,descriptor,timer;
        private final Door door;
        private long transition;
        private boolean closing;

        private Ownership(Object world,Object player,Snapshot opened){
            this.world=world;this.player=player;tile=opened.tile;descriptor=opened.descriptor;timer=opened.timer;
            door=opened.door;transition=opened.transition;
        }
    }

    static final class Snapshot {
        final Door door;
        final Object tile,descriptor,timer;
        final long transition;

        Snapshot(Door door,Object tile,Object descriptor,Object timer,long transition){
            this.door=door;this.tile=tile;this.descriptor=descriptor;this.timer=timer;this.transition=transition;
        }
        boolean sameDoor(Snapshot other){
            return other!=null&&door.sameLayout(other.door)&&tile==other.tile&&descriptor==other.descriptor&&timer==other.timer;
        }
        boolean confirmedTransitionTo(Snapshot other,State moving,State terminal){
            return sameDoor(other)&&other.door.automatic&&transition!=other.transition
                    &&(other.door.state==moving||other.door.state==terminal);
        }
    }

    private NativeWalkingDoor(){ }

    static Door inspect(Object world,int x,int y,int z)throws ReflectiveOperationException {
        Snapshot snapshot=PROBES.get(world.getClass()).read(world,x,y,z);
        return snapshot==null?null:snapshot.door;
    }

    /** 已被别人打开时返回空所有权，助手后续不得关闭。 */
    static Ownership open(Object serverPlayer,Door expected)throws ReflectiveOperationException {
        Object world=serverWorld(serverPlayer);
        Probe probe=PROBES.get(world.getClass());
        Snapshot before=probe.read(world,expected.x,expected.y,expected.z);
        checkLayout(expected,before);
        if(before.door.isOpen()||before.door.state==State.OPENING){return null;}
        if(!before.door.canOpen()){
            throw failure("门当前不支持原生自动开门");
        }
        if(!probe.clearSweep(world,expected)){throw failure("门口有实体，暂不能开门");}
        probe.activate(world,serverPlayer,before);
        Snapshot after=probe.read(world,expected.x,expected.y,expected.z);
        if(!before.confirmedTransitionTo(after,State.OPENING,State.OPENED)){
            throw failure("服务器未确认这次开门，可能缺少权限或门状态已变");
        }
        return new Ownership(world,serverPlayer,after);
    }

    /** 返回 false 时只等待通道净空或本次关门结束。归因失效时停止操作，不补发右键。 */
    static boolean close(Object serverPlayer,Ownership owned)throws ReflectiveOperationException {
        Object world=serverWorld(serverPlayer);
        if(owned.world!=world||owned.player!=serverPlayer){throw failure("开门归属的玩家或世界已变");}
        Probe probe=PROBES.get(world.getClass());
        Door door=owned.door;
        Snapshot before=probe.read(world,door.x,door.y,door.z);
        if(before==null||!door.sameLayout(before.door)||owned.tile!=before.tile||owned.descriptor!=before.descriptor
                ||owned.timer!=before.timer){throw failure("原门已经被替换，取消关门");}
        if(before.door.state==State.CLOSED){return true;}
        if(!before.door.automatic||before.transition!=owned.transition){throw failure("开门归属已变，取消关门");}
        if(owned.closing){return false;}
        if(!before.door.isOpen()||!probe.clearSweep(world,door)){return false;}
        probe.activate(world,serverPlayer,before);
        Snapshot after=probe.read(world,door.x,door.y,door.z);
        if(!before.confirmedTransitionTo(after,State.CLOSING,State.CLOSED)){
            throw failure("服务器未确认这次关门，可能缺少权限或门状态已变");
        }
        owned.closing=true;
        owned.transition=after.transition;
        return after.door.state==State.CLOSED;
    }

    private static void checkLayout(Door expected,Snapshot current)throws ReflectiveOperationException {
        if(current==null||!expected.sameLayout(current.door)){throw failure("门已卸载或位置、朝向改变");}
    }

    private static Object serverWorld(Object player)throws ReflectiveOperationException {
        if(player==null||!type(player.getClass(),"net.minecraft.entity.player.EntityPlayerMP").isInstance(player)){
            throw failure("缺少服务端玩家");
        }
        Object world=value(player,"worldObj","field_70170_p");
        if(world==null||flag(value(world,"isRemote","field_72995_K"))){throw failure("门交互只能由服务端确认");}
        return world;
    }

    private static final class Probe {
        final Class<?> blockDoor,worldType,playerType,entityType,itemStack,vec,box;
        final Method exists,blockAt,metadata,registryName,ray,vecFactory,boxFactory,occupants;
        final Object registry;

        Probe(Class<?> world)throws ReflectiveOperationException {
            blockDoor=type(world,"net.minecraft.block.BlockDoor");
            worldType=type(world,"net.minecraft.world.World");
            playerType=type(world,"net.minecraft.entity.player.EntityPlayer");
            entityType=type(world,"net.minecraft.entity.Entity");
            itemStack=type(world,"net.minecraft.item.ItemStack");
            vec=type(world,"net.minecraft.util.Vec3");
            box=type(world,"net.minecraft.util.AxisAlignedBB");
            exists=method(world,XYZ,"blockExists","func_72899_e");
            blockAt=method(world,XYZ,"getBlock","func_147439_a");
            metadata=method(world,XYZ,"getBlockMetadata","func_72805_g");
            registry=field(blockDoor,"blockRegistry","field_149771_c").get(null);
            registryName=method(registry.getClass(),new Class<?>[]{Object.class},"getNameForObject","func_148750_c");
            ray=method(world,new Class<?>[]{vec,vec},"rayTraceBlocks","func_72933_a");
            vecFactory=method(vec,VEC_COORDS,"createVectorHelper","func_72443_a");
            boxFactory=method(box,BOX_COORDS,"getBoundingBox","func_72330_a");
            occupants=method(world,new Class<?>[]{entityType,box},"getEntitiesWithinAABBExcludingEntity","func_72839_b");
        }

        Snapshot read(Object world,int x,int y,int z)throws ReflectiveOperationException {
            if(!exists(world,x,y,z)){return null;}
            Object block=blockAt.invoke(world,x,y,z);
            if(!blockDoor.isInstance(block)){return null;}
            int lower=(integer(metadata.invoke(world,x,y,z))&8)==0?y:y-1;
            if(!exists(world,x,lower,z)||!exists(world,x,lower+1,z)
                    ||blockAt.invoke(world,x,lower,z)!=block||blockAt.invoke(world,x,lower+1,z)!=block){return null;}
            int lowMeta=integer(metadata.invoke(world,x,lower,z)),highMeta=integer(metadata.invoke(world,x,lower+1,z));
            if((lowMeta&8)!=0||(highMeta&8)==0){return null;}
            Object knownName=registryName.invoke(registry,block);
            if(!(knownName instanceof String)||((String)knownName).isEmpty()){return null;}
            String identity=(String)knownName;
            if(!isType(block,MALISIS+"block.Door")){
                Door door=new Door(x,lower,z,lowMeta&3,identity,(highMeta&1)!=0,false,false,
                        (lowMeta&4)==0?State.CLOSED:State.OPENED);
                return new Snapshot(door,null,null,null,0);
            }
            Object tile=call(world,XYZ,new Object[]{x,lower,z},"getTileEntity","func_147438_o");
            if(!isType(tile,TILE)){return null;}
            State state=state(call(tile,"getState"));
            Object descriptor=call(tile,"getDescriptor");
            Object timer=call(tile,"getTimer");
            long transition=timer==null?0:((Number)call(timer,"getStart")).longValue();
            boolean automatic=block.getClass().getName().equals(MALISIS+"block.Door")
                    &&headingOrdinary(descriptor)&&timer!=null
                    &&!flag(call(tile,"isPowered"))&&neighborhoodLoaded(world,x,lower,z)
                    &&call(tile,"getDoubleDoor")==null;
            Door door=new Door(x,lower,z,integer(call(tile,"getDirection")),identity,
                    flag(call(tile,"isReversed")),flag(call(tile,"isCentered")),automatic,state);
            return new Snapshot(door,tile,descriptor,timer,transition);
        }

        private boolean exists(Object world,int x,int y,int z)throws ReflectiveOperationException {
            return y>=0&&y<256&&flag(exists.invoke(world,x,y,z));
        }

        private boolean neighborhoodLoaded(Object world,int x,int y,int z)throws ReflectiveOperationException {
            for(int dx=-1;dx<=1;dx++){
                for(int dz=-1;dz<=1;dz++){
                    if(!exists(world,x+dx,y,z+dz)||!exists(world,x+dx,y+1,z+dz)){return false;}
                }
            }
            return true;
        }

        boolean clearSweep(Object world,Door door)throws ReflectiveOperationException {
            Object bounds=boxFactory.invoke(null,door.x-0.01,door.y,door.z-0.01,door.x+1.01,door.y+2.0,door.z+1.01);
            Object found=occupants.invoke(world,null,bounds);
            if(!(found instanceof List<?>)){throw failure("无法确认门口是否有人");}
            for(Object entity:(List<?>)found){
                if(playerType.isInstance(entity)||flag(call(entity,"canBeCollidedWith","func_70067_L"))){return false;}
            }
            return true;
        }

        void activate(Object world,Object player,Snapshot before)throws ReflectiveOperationException {
            Door door=before.door;
            if(!neighborhoodLoaded(world,door.x,door.y,door.z)){throw failure("门旁区块未加载");}
            if(!emptyHand(player)){
                throw failure("自动开关门需要空手且关闭背包界面");
            }
            Object handler=value(player,"playerNetServerHandler","field_71135_a");
            if(handler==null||value(handler,"playerEntity","field_147369_b")!=player){throw failure("门交互的网络会话已变");}
            Object server=value(handler,"serverController","field_147367_d");
            for(int level=door.y;level<=door.y+1;level++){
                if(flag(call(server,new Class<?>[]{worldType,int.class,int.class,int.class,playerType},
                        new Object[]{world,door.x,level,door.z,player},"isBlockProtected","func_96290_a"))
                        ||!NativeBlockAccess.allowed(world,player,playerType,door.x,level,door.z)){
                    throw failure("服务器保护该门，无法开关");
                }
            }
            Hit hit=hit(world,player,door);
            if(hit==null){throw failure("门不在玩家的实际触及范围或视线被挡");}
            int side=hit.side;
            for(int level=door.y;level<=door.y+1;level++){
                if(!flag(call(player,new Class<?>[]{int.class,int.class,int.class,int.class,itemStack},
                        new Object[]{door.x,level,door.z,side,null},"canPlayerEdit","func_82247_a"))){
                    throw failure("玩家没有开关该门的权限");
                }
            }
            Snapshot current=read(world,door.x,door.y,door.z);
            Hit confirmed=hit(world,player,door);
            if(!before.sameDoor(current)||!current.door.automatic||current.door.state!=door.state
                    ||current.transition!=before.transition||!clearSweep(world,door)
                    ||confirmed==null||confirmed.side!=side||!emptyHand(player)||serverWorld(player)!=world){
                throw failure("原生右键前门口、玩家或门状态已变");
            }
            // 同一服务端刻调用普通右键包入口；原生处理器负责自己的权限、交互事件和同步。
            Class<?> packet=type(world.getClass(),"net.minecraft.network.play.client.C08PacketPlayerBlockPlacement");
            Object request=packet.getConstructor(int.class,int.class,int.class,int.class,itemStack,float.class,float.class,float.class)
                    .newInstance(door.x,confirmed.y,door.z,side,null,confirmed.xOffset,confirmed.yOffset,confirmed.zOffset);
            call(handler,new Class<?>[]{packet},new Object[]{request},"processPlayerBlockPlacement","func_147346_a");
        }

        private boolean emptyHand(Object player)throws ReflectiveOperationException {
            return call(player,"getHeldItem","func_70694_bm")==null
                    &&call(value(player,"inventory","field_71071_by"),"getItemStack","func_70445_o")==null
                    &&value(player,"openContainer","field_71070_bA")==value(player,"inventoryContainer","field_71069_bz");
        }

        private Hit hit(Object world,Object player,Door door)throws ReflectiveOperationException {
            double x=number(value(player,"posX","field_70165_t"));
            double y=number(value(player,"posY","field_70163_u"))+number(call(player,"getEyeHeight","func_70047_e"));
            double z=number(value(player,"posZ","field_70161_v"));
            double reach=InteractionReach.range(player);
            if(!Double.isFinite(x+y+z)||reach<=0||distance(x,y,z,door.x+0.5,door.y+1,door.z+0.5)>(reach+1.25)*(reach+1.25)){return null;}
            double[] insets={0.5,0.09375,0.90625};
            for(double dx:insets){
                for(double dz:insets){
                    double tx=door.x+dx,ty=door.y+1.25,tz=door.z+dz;
                    if(!loadedRay(world,x,y,z,tx,ty,tz)){continue;}
                    Object from=vecFactory.invoke(null,x,y,z),to=vecFactory.invoke(null,tx,ty,tz);
                    Object result=ray.invoke(world,from,to);
                    if(result==null||!"BLOCK".equals(String.valueOf(value(result,"typeOfHit","field_72313_a")))
                            ||integer(value(result,"blockX","field_72311_b"))!=door.x
                            ||integer(value(result,"blockZ","field_72309_d"))!=door.z){continue;}
                    int hitY=integer(value(result,"blockY","field_72312_c"));
                    int side=integer(value(result,"sideHit","field_72310_e"));
                    if(hitY<door.y||hitY>door.y+1||side<0||side>5){continue;}
                    Object vector=value(result,"hitVec","field_72307_f");
                    double hx=number(value(vector,"xCoord","field_72450_a"));
                    double hy=number(value(vector,"yCoord","field_72448_b"));
                    double hz=number(value(vector,"zCoord","field_72449_c"));
                    if(!Double.isFinite(hx+hy+hz)||distance(x,y,z,hx,hy,hz)>reach*reach){continue;}
                    return new Hit(hitY,side,offset(hx-door.x),offset(hy-hitY),offset(hz-door.z));
                }
            }
            return null;
        }

        private boolean loadedRay(Object world,double x,double y,double z,double tx,double ty,double tz)
                throws ReflectiveOperationException {
            for(int bx=(int)Math.floor(Math.min(x,tx));bx<=(int)Math.floor(Math.max(x,tx));bx++){
                for(int by=(int)Math.floor(Math.min(y,ty));by<=(int)Math.floor(Math.max(y,ty));by++){
                    for(int bz=(int)Math.floor(Math.min(z,tz));bz<=(int)Math.floor(Math.max(z,tz));bz++){
                        if(!exists(world,bx,by,bz)){return false;}
                    }
                }
            }
            return true;
        }
    }

    private static final class Hit {
        final int y,side;
        final float xOffset,yOffset,zOffset;
        Hit(int y,int side,float xOffset,float yOffset,float zOffset){
            this.y=y;this.side=side;this.xOffset=xOffset;this.yOffset=yOffset;this.zOffset=zOffset;
        }
    }

    private static boolean headingOrdinary(Object descriptor)throws ReflectiveOperationException {
        if(descriptor==null){return false;}
        String name=descriptor.getClass().getName();
        if(!name.equals(MALISIS+"descriptor.VanillaDoor")&&!name.equals(MALISIS+"descriptor.WoodDoor")){return false;}
        Object movement=call(descriptor,"getMovement");
        return movement!=null&&movement.getClass().getName().equals(ROTATING)
                &&!flag(call(descriptor,"requireRedstone"))&&!flag(call(descriptor,"hasCode"))
                &&integer(call(descriptor,"getAutoCloseTime"))==0;
    }

    private static State state(Object value) {
        if(value instanceof Enum<?>){
            String name=((Enum<?>)value).name();
            for(State state:State.values()){if(state.name().equals(name)){return state;}}
        }
        return State.UNKNOWN;
    }

    private static float offset(double value)throws ReflectiveOperationException {
        if(!Double.isFinite(value)||value< -0.00001||value>1.00001){throw failure("门的原生命中坐标异常");}
        return (float)Math.max(0,Math.min(1,value));
    }

    private static double distance(double x,double y,double z,double tx,double ty,double tz){
        double dx=x-tx,dy=y-ty,dz=z-tz;
        return dx*dx+dy*dy+dz*dz;
    }
    private static boolean isType(Object object,String type){
        for(Class<?> current=object==null?null:object.getClass();current!=null;current=current.getSuperclass()){
            if(current.getName().equals(type)){return true;}
        }
        return false;
    }
    private static Class<?> type(Class<?> owner,String name)throws ClassNotFoundException {
        return Class.forName(name,false,owner.getClassLoader());
    }
    private static boolean flag(Object value){return Boolean.TRUE.equals(value);}
    private static int integer(Object value){return ((Number)value).intValue();}
    private static double number(Object value){return ((Number)value).doubleValue();}
    private static Object call(Object owner,String... names)throws ReflectiveOperationException {
        return call(owner,NONE,new Object[0],names);
    }
    private static Object call(Object owner,Class<?>[] args,Object[] values,String... names)throws ReflectiveOperationException {
        return method(owner.getClass(),args,names).invoke(owner,values);
    }
    private static Method method(Class<?> owner,Class<?>[] args,String... names)throws NoSuchMethodException {
        for(String name:names){
            try{return owner.getMethod(name,args);}
            catch(NoSuchMethodException ignored){ /* MCP 与 SRG 名称兼容。 */ }
        }
        throw new NoSuchMethodException(names[0]);
    }
    private static Object value(Object owner,String... names)throws ReflectiveOperationException {
        return field(owner.getClass(),names).get(owner);
    }
    private static Field field(Class<?> owner,String... names)throws NoSuchFieldException {
        for(Class<?> current=owner;current!=null;current=current.getSuperclass()){
            for(String name:names){
                try{
                    Field field=current.getDeclaredField(name);
                    field.setAccessible(true);
                    return field;
                }catch(NoSuchFieldException ignored){ /* 查找继承字段。 */ }
            }
        }
        throw new NoSuchFieldException(names[0]);
    }
    private static ReflectiveOperationException failure(String reason){return new ReflectiveOperationException(reason);}
}
