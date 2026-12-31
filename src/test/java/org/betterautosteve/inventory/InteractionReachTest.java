package org.betterautosteve.inventory;

/** 模拟发行版的控制器、眼高、方块射线、区块可用性，走生产反射入口。 */
public final class InteractionReachTest {
    private static int checks;
    private InteractionReachTest(){ }
    private static void check(boolean value,String label){if(!value){throw new AssertionError(label);}checks++;}
    public static final class Manager {
        boolean creative;
        double range=5;
        public boolean isCreative(){return creative;}
        public double getBlockReachDistance(){return range;}
    }
    public static final class Vec {
        public double xCoord,yCoord,zCoord;
        Vec(double x,double y,double z){xCoord=x;yCoord=y;zCoord=z;}
        public static Vec createVectorHelper(double x,double y,double z){return new Vec(x,y,z);}
    }
    public enum Type { BLOCK,MISS }
    public static final class Hit {
        public final int blockX,blockY,blockZ;
        public final Vec hitVec;
        public Type typeOfHit=Type.BLOCK;
        public int sideHit=4;
        public Hit(int x,int y,int z,Vec vector){blockX=x;blockY=y;blockZ=z;hitVec=vector;}
    }
    public static final class World {
        public boolean isRemote;
        boolean loaded=true,blocked,miss,slit,mutate,alternateFace;
        Runnable onTrace;
        int rays;
        public boolean blockExists(int x,int y,int z){return loaded;}
        public Hit rayTraceBlocks(Vec eye,Vec end){
            rays++;
            if(onTrace!=null){onTrace.run();}

            if(end.xCoord<5||eye.xCoord>=5){return null;}
            double t=(5-eye.xCoord)/(end.xCoord-eye.xCoord);
            Vec point=new Vec(5,eye.yCoord+t*(end.yCoord-eye.yCoord),eye.zCoord+t*(end.zCoord-eye.zCoord));
            if(point.yCoord<65||point.yCoord>66||point.zCoord<0||point.zCoord>1){return null;}
            Hit hit=new Hit(blocked||slit&&Math.abs(point.yCoord-65.2875)>.01?3:5,65,0,point);
            if(alternateFace&&Math.abs(point.yCoord-65.2875)>.01){hit.sideHit=2;}
            if(mutate){eye.xCoord=5;eye.yCoord=point.yCoord;eye.zCoord=point.zCoord;}
            if(miss){hit.typeOfHit=Type.MISS;}
            return hit;
        }
    }
    public static final class Player {
        public World worldObj=new World();
        public Manager theItemInWorldManager=new Manager();
        public double posX=.5,posY=64,posZ=.5;
        public float getEyeHeight(){return 1.625F;}
        public Vec getLook(float partialTick){return new Vec(1,-.075,0);}
    }
    public static final class Game {
        public Player thePlayer=new Player();
        public World theWorld=thePlayer.worldObj;
        public Manager playerController=new Manager();
    }
    public static void main(String[] args)throws ReflectiveOperationException {
        Player behind=new Player();
        behind.worldObj.blocked=true;
        check(InteractionReach.canReach(behind,5,65,0)&&behind.worldObj.rays==0,"隔墙近面在距离内，物流不请求射线");
        check(InteractionReach.canReachFrom(behind.worldObj,8.5,65.625,23.5,4.5,8,66,19),"高处仓储被挡也可到站");
        check(!InteractionReach.canReachFrom(behind.worldObj,8.5,65.625,24.5,4.5,8,66,19),"隔墙不放宽斜距");
        check(!InteractionReach.visibleFrom(behind.worldObj,.5,65.625,.5,4.5,5,65,0),"手动配置仍须可见");
        InteractionReach.Hit face=InteractionReach.taskHit(behind,5,65,0,null);
        check(face!=null&&face.side==4&&face.x==5&&face.y==65.625,"权限事件落在原目标近面");
        check(InteractionReach.taskHit(behind,5,65,0,side->side==5)==null,"远侧面不能超出半径");
        check(InteractionReach.taskHit(behind,5,65,0,side->false)==null,"不放宽原生开窗封面");
        behind.theItemInWorldManager.range=6;
        check(InteractionReach.taskHit(behind,5,65,0,side->side==5).side==5,"范围内只选允许面");
        check(InteractionReach.taskHit(behind,5,65,0,side->{behind.posX+=.1;return true;})==null,"筛选面后复核玩家位置");
        behind.worldObj.loaded=false;
        check(InteractionReach.taskHit(behind,5,65,0,null)==null,"目标区块未加载时拒绝");
        Player player=new Player();
        check(InteractionReach.range(player)==4.5,"Forge 生存控制器扣除半格");
        player.posX=.25;
        check(!InteractionReach.canReach(player,5,65,0),"服务端 5 格不能代替生存玩家 4.5 格的可交互范围");
        player.theItemInWorldManager.creative=true;
        check(InteractionReach.range(player)==5&&InteractionReach.canReach(player,5,65,0),"创造模式使用完整范围");
        player.theItemInWorldManager.creative=false;player.posX=.5;
        check(InteractionReach.canReach(player,5,65,0),"眼睛到近面正好 4.5 格，超过旧中心门槛也允许");
        org.betterautosteve.task.TaskConfiguration.Endpoint pair=
                org.betterautosteve.task.TaskConfiguration.Endpoint.doubleChest("world",0,4,65,0,1,0);
        check(InteractionReach.canSee(player,pair),"双箱仅第二半可见时允许核验两半权限");
        check(!InteractionReach.canSee(player,4,65,0),"单箱不能借用相邻方块的触及");
        player.worldObj.blocked=true;
        check(!InteractionReach.canSee(player,pair),"双箱两半均被遮挡时不可访问");
        check(InteractionReach.canReach(player,pair),"双箱遮挡不影响自动任务距离");
        player.worldObj.blocked=false;
        check(InteractionReach.canReachFrom(player.worldObj,.5,65.625,.5,4.5,5,65,0),"导航可从候选眼位测试");
        check(!InteractionReach.canReachFrom(player.worldObj,.5,65.625,.5,-5,5,65,0),"导航拒绝负范围");
        InteractionReach.Pose pose=InteractionReach.pose(player);
        int rays=player.worldObj.rays;
        check(pose.unchanged(player)&&player.worldObj.rays==rays,"末次位置守卫不进入世界射线回调");
        player.posX+=.25;
        check(!pose.unchanged(player),"核验后玩家移动则终止");
        player.posX=.5;player.theItemInWorldManager=new Manager();
        check(!pose.unchanged(player),"核验后控制器替换则终止");
        player.theItemInWorldManager.range=5.5;player.worldObj.slit=true;
        check(InteractionReach.canSee(player,5,65,0),"准星通过狭缝直接命中时，不因中心和角被挡而拒绝");
        player.worldObj.slit=false;
        player.worldObj.onTrace=()->player.theItemInWorldManager=new Manager();
        player.theItemInWorldManager.range=5;
        check(!InteractionReach.canSee(player,5,65,0),"射线回调更换等距控制器也须拒绝");
        player.worldObj.onTrace=null;
        player.theItemInWorldManager.range=4.99;
        check(!InteractionReach.canReach(player,5,65,0),"实际触及不足时不借用旧许可");
        player.theItemInWorldManager.range=7;player.posX=-1.5;
        check(InteractionReach.canReach(player,5,65,0),"扩展触及距离立即生效");
        player.worldObj.blocked=true;
        check(!InteractionReach.canSee(player,5,65,0),"遮挡时不能越过首个命中方块");
        player.worldObj.blocked=false;player.worldObj.miss=true;
        check(!InteractionReach.canSee(player,5,65,0),"MISS 不能伪装成方块命中");
        player.worldObj.miss=false;player.worldObj.loaded=false;
        int before=player.worldObj.rays;
        check(!InteractionReach.canReach(player,5,65,0)&&player.worldObj.rays==before,"未加载不调用原生射线");
        player.worldObj.loaded=true;player.posY=Double.NaN;
        check(!InteractionReach.canReach(player,5,65,0),"非有限位置拒绝");
        player.posY=64;player.theItemInWorldManager.range=Double.NaN;
        check(!InteractionReach.canReach(player,5,65,0),"未知触及拒绝");
        check(!InteractionReach.canReach(new Object(),5,65,0),"接口缺失不授权");
        Game game=new Game();game.playerController.range=4.5;game.theWorld.isRemote=true;game.thePlayer.posY=65.625;
        check(InteractionReach.canReachClient(game,game.thePlayer,5,65,0),"客户端使用实际射线原点，不重复加眼高");
        game.playerController.range=5;game.theWorld.mutate=true;game.theWorld.slit=true;
        check(InteractionReach.canSeeClient(game,game.thePlayer,5,65,0),"真实准星仍可通过狭缝");
        InteractionReach.Hit hit=InteractionReach.clientHit(game,game.thePlayer,5,65,0,-1);
        check(hit!=null&&hit.side==4&&hit.x==5&&Math.abs(hit.y-65.2875)<.0001,"起点被原生射线修改后仍从眼位选取真实命中点");
        check(InteractionReach.clientHit(game,game.thePlayer,5,65,0,1)==null,"已授权运行端口仍受显式侧面限制");
        check(InteractionReach.clientHit(game,game.thePlayer,5,65,0,4)!=null,"原授权面从同一准星命中");
        game.theWorld.blocked=true;
        check(InteractionReach.clientHit(game,game.thePlayer,5,65,0,-1)==null,"遮挡不可开窗");
        check(InteractionReach.canReachClient(game,game.thePlayer,5,65,0)&&!InteractionReach.canSeeClient(game,game.thePlayer,5,65,0),"自动与手动分开");
        game.theWorld.blocked=false;game.theWorld.loaded=false;
        int count=game.theWorld.rays;
        check(InteractionReach.clientHit(game,game.thePlayer,5,65,0,-1)==null&&game.theWorld.rays==count,"未加载不发射线");
        game.theWorld.loaded=true;game.theWorld.slit=false;
        game.theWorld.alternateFace=true;
        check(InteractionReach.clientHit(game,game.thePlayer,5,65,0,-1).side==4,"优先准星所指面而非中心射线");
        check(InteractionReach.clientHit(game,game.thePlayer,5,65,0,-1,side->side==2).side==2,"封面拒绝时继续找可开窗面");
        check(InteractionReach.clientHit(game,game.thePlayer,5,65,0,4,side->side==2)==null,"不能借封面过滤扩大运行端口");
        check(InteractionReach.clientHit(game,game.thePlayer,5,65,0,-1,side->false)==null,"所有面拒绝不派发");
        game.theWorld.alternateFace=false;
        game.theWorld.onTrace=()->game.thePlayer.posX+=.25;
        check(InteractionReach.clientHit(game,game.thePlayer,5,65,0,-1)==null,"射线回调移位不发右键");
        game.theWorld.onTrace=null;
        Player server=new Player();server.theItemInWorldManager.range=5.5;server.worldObj.mutate=true;server.worldObj.slit=true;
        InteractionReach.Hit authorized=InteractionReach.serverHit(server,5,65,0);
        check(authorized!=null&&authorized.side==4&&authorized.sameHit(InteractionReach.serverHit(server,5,65,0)),"单人同一命中面和位置");
        check(InteractionReach.serverHit(server,5,65,0,side->false)==null,"单人封面拒绝不派发");
        server.posZ+=.125;
        check(!authorized.sameHit(InteractionReach.serverHit(server,5,65,0)),"Forge 回调移位不能复用旧交互许可");
        game.playerController.range=3;
        check(!InteractionReach.canReachClient(game,game.thePlayer,5,65,0),"客户端动态控制器范围");
        check(!InteractionReach.canReachClient(game,new Player(),5,65,0),"拒绝非当前角色");
        System.out.println("InteractionReachTest: "+checks+" checks passed");
    }
}
