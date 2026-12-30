package org.betterautosteve.client;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class ConfigurationClientTest {
    public static void main(String[] args)throws Exception {
        List<String> idle=ConfigurationClient.protocolHud(Collections.emptyList(),true,"双端 · 仅已加载配置端口");
        check(idle.size()==1&&idle.get(0).contains("仅已加载"),"联机待命展示加载限制");
        check(ConfigurationClient.protocolHud(idle,true,idle.get(0))==idle,"相同提示复用待命缓存");
        check(ConfigurationClient.protocolHud(idle,true,"仅客户端 · 原生窗口").get(0).contains("仅客户端"),"降级后不保留旧能力");
        check(ConfigurationClient.protocolHud(idle,false,idle.get(0)).isEmpty(),"切回单人清空联机提示");
        ConfigurationDraft draft=ConfigurationDraft.empty("world","episode","00000000-0000-0000-0000-000000000001",0);
        draft=draft.mark(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,1));
        draft=draft.mark(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,3,4,2,1));
        if(ConfigurationClient.selectionIndex(draft,new int[]{0,1,4,2,4})!=0){throw new AssertionError("重新标第一个位置必须展示该位置，不能展示最后项");}
        if(ConfigurationClient.selectionIndex(draft,new int[]{0,3,4,2,4})!=1){throw new AssertionError("第二位置展示正确");}
        ConfigurationClient.InputFailures failures=new ConfigurationClient.InputFailures();
        if(!failures.retry("100:102")){throw new AssertionError("初始输入可读");}
        failures.failed("-100:102");
        for(int i=0;i<40;i++){if(failures.retry("-100:102")){throw new AssertionError("持久不支持绑定不得每tick重复报错");}}
        if(!failures.retry("100:102")){throw new AssertionError("重新绑定合法键后恢复检测");}
        failures.failed("unavailable");
        if(failures.retry("unavailable")){throw new AssertionError("未知反射故障同样保持静默");}
        if(!failures.retry("101:102")){throw new AssertionError("读取恢复且绑定变化后重试");}
        World world=new World();Player player=new Player(world);Hit hit=new Hit();
        int[] selected=ConfigurationClient.nativeBlockHit(world,player,player,true,hit,7);
        check(Arrays.equals(selected,new int[]{7,3,64,-5,2}),"本体准星保留方块位置和命中面");
        check(ConfigurationClient.nativeBlockHit(world,player,new Object(),true,hit,7)==null,"配置镜头命中不能充作本体选点");
        check(ConfigurationClient.nativeBlockHit(world,player,player,false,hit,7)==null,"失焦时不处理选点");
        check(ConfigurationClient.nativeBlockHit(world,player,player,true,hit,0)==null,"维度变化使原选点无效");
        check(ConfigurationClient.nativeBlockHit(new World(),player,player,true,hit,7)==null,"世界变化使原选点无效");
        hit.typeOfHit=HitType.ENTITY;
        check(ConfigurationClient.nativeBlockHit(world,player,player,true,hit,7)==null,"实体遮挡不能绑定");
        hit.typeOfHit=HitType.BLOCK;hit.sideHit=-1;
        check(ConfigurationClient.nativeBlockHit(world,player,player,true,hit,7)==null,"不接受无效命中面");
        hit.sideHit=2;world.loaded=false;
        check(ConfigurationClient.nativeBlockHit(world,player,player,true,hit,7)==null,"不选择未加载方块");
        check(ConfigurationClient.samePlayerTarget(new int[]{7,3,64,-5,0},selected),"同机换一面可重新选槽");
        check(!ConfigurationClient.samePlayerTarget(new int[]{7,4,64,-5,2},selected),"重新选槽不能选另一台机器");
        world.loaded=true;
        Game game=new Game(player);
        check(org.betterautosteve.inventory.InteractionReach.canReachClient(game,player,3,64,-5),"原生可触及近面，中心距超过3.5格也可绑定");
        game.range=3.9;
        check(!org.betterautosteve.inventory.InteractionReach.canReachClient(game,player,3,64,-5),"缩短原生距离后立即拒绝");
        game.range=5;world.occluded=true;
        check(!org.betterautosteve.inventory.InteractionReach.canReachClient(game,player,3,64,-5),"射线被挡时不可绑定");
        check(ConfigurationClient.playerConfigurationWorld(ConfigurationSession.Phase.PLAYER,TreeConfigurationFlow.Phase.WORLD,null),"本体选点期间拦住原生点击");
        check(ConfigurationClient.playerConfigurationWorld(ConfigurationSession.Phase.PLAYER,TreeConfigurationFlow.Phase.GRAPH,null),"原生窗口关闭到关系图恢复之间继续拦点击");
        check(!ConfigurationClient.playerConfigurationWorld(ConfigurationSession.Phase.PLAYER,TreeConfigurationFlow.Phase.GRAPH,new Object()),"已有配置界面时由界面处理点击");
        check(ConfigurationClient.playerSelectionWorld(ConfigurationSession.Phase.PLAYER,TreeConfigurationFlow.Phase.CLOSED,null),"旧位置编辑可用本体左键选择");
        check(ConfigurationClient.playerSelectionWorld(ConfigurationSession.Phase.PLAYER,TreeConfigurationFlow.Phase.WORLD,null),"树配置选点可用本体左键选择");
        check(!ConfigurationClient.playerSelectionWorld(ConfigurationSession.Phase.PLAYER,TreeConfigurationFlow.Phase.GRAPH,null),"关系图恢复间隙只拦截点击，不误标世界对象");
        check(!ConfigurationClient.playerConfigurationWorld(ConfigurationSession.Phase.CLOSED,TreeConfigurationFlow.Phase.CLOSED,null),"退出配置后归还普通世界输入");
        System.out.println("ConfigurationClientTest passed");
    }
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}}
    public static final class World {
        public boolean isRemote=true,loaded=true,occluded;
        public Hit rayTraceBlocks(Point start,Point end){return occluded?null:new Hit();}
        public boolean blockExists(int x,int y,int z){return loaded&&x==3&&y==64&&z==-5;}
    }
    public static final class Player {
        public double posX=8,posY=64.5,posZ=-4.5;
        public final World worldObj;
        public final int dimension=7;
        Player(World world){worldObj=world;}
    }
    public static final class Game {
        public Game playerController=this;
        public Player thePlayer;
        public World theWorld;
        double range=4.5;
        Game(Player player){thePlayer=player;theWorld=player.worldObj;}
        public double getBlockReachDistance(){return range;}
    }
    public static final class Point {
        public double xCoord,yCoord,zCoord;
        public static Point createVectorHelper(double x,double y,double z){
            Point p=new Point();p.xCoord=x;p.yCoord=y;p.zCoord=z;return p;
        }
    }
    public enum HitType { BLOCK, ENTITY }
    public static final class Hit {
        public HitType typeOfHit=HitType.BLOCK;
        public final int blockX=3,blockY=64,blockZ=-5;
        public Point hitVec=Point.createVectorHelper(4,64.5,-4.5);
        public int sideHit=2;
    }
}
