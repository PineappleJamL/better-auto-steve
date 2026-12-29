package org.betterautosteve.client;

import java.lang.reflect.Method;

/** 真实射线目标先认证精确GT类型；远处标记不读取库存或授执行权。 */
public final class GtConfigurationCameraTest {
    private static int checks;
    private GtConfigurationCameraTest() {}
    public static void main(String[] args)throws Exception {
        Fixture f=new Fixture();Object[] selected=f.select(null);
        check(selected!=null&&selected[0]==f.tile&&selected[1]==f.tile.mMetaTileEntity,"精确GT蒸汽炉103可标记");
        check(f.select(selected)!=null,"同对象复核通过");
        f.tile.mID=104;check(f.select(null)==null,"其它GT ID拒绝");f.tile.mID=103;
        f.tile.mMetaTileEntity=new MetaSubclass();f.tile.mMetaTileEntity.mBaseMetaTileEntity=f.tile;check(f.select(null)==null,"元机器子类不扩大支持");
        f.reset();f.tile=new BaseSubclass();f.tile.worldObj=f.world;f.tile.mMetaTileEntity.mBaseMetaTileEntity=f.tile;f.world.tile=f.tile;check(f.select(null)==null,"Base子类拒绝");
        f.reset();f.world.block=new BlockSubclass();check(f.select(null)==null,"GT BlockMachines子类拒绝");
        f.reset();f.tile.mMetaTileEntity.mBaseMetaTileEntity=new Base();check(f.select(null)==null,"错误反向base拒绝");
        f.reset();f.tile.worldObj=new Object();check(f.select(null)==null,"跨world拒绝");
        f.reset();f.tile.xCoord=2;check(f.select(null)==null,"错坐标拒绝");
        f.reset();f.tile.tileEntityInvalid=true;check(f.select(null)==null,"invalid拒绝");
        f.reset();f.tile.isDead=true;check(f.select(null)==null,"dead拒绝");
        f.reset();f.tile.mMetaTileEntityValid=false;check(f.select(null)==null,"meta失效拒绝");
        f.reset();f.world.loaded=false;check(f.select(null)==null&&f.world.tileReads==0,"未加载不读tile");
        f.reset();selected=f.select(null);f.tile.mMetaTileEntity=new Meta();f.tile.mMetaTileEntity.mBaseMetaTileEntity=f.tile;check(f.select(selected)==null,"射线回调换meta不能接受旧命中");
        f.reset();f.world.onTile=()->f.tile.mID=104;check(f.select(null)==null,"末tile回调改ID拒绝");
        f.reset();f.world.onBlock=()->f.tile.worldObj=new Object();check(f.select(null)==null,"block回调换world拒绝");
        f.reset();final Base before=f.tile;f.world.onTile=()->{f.world.tile=new Base();f.world.tile.worldObj=f.world;f.world.tile.mMetaTileEntity.mBaseMetaTileEntity=f.world.tile;};
        check(f.select(null)==null,"首次取到旧tile、末复核当前tile已换时拒绝");check(before!=f.world.tile,"替换回调确实执行");
        check(ConfigurationCamera.selectableBlock(new Vanilla(),Vanilla.class,Other.class,Third.class),"原白名单保持");
        check(!ConfigurationCamera.selectableBlock(new Block(),Vanilla.class,Other.class,Third.class),"旧入口未直接放开任意GT方块");
        System.out.println("GtConfigurationCameraTest: "+checks+" checks passed");
    }
    public static class Block {} public static final class BlockSubclass extends Block {}
    public static class Base {public Object worldObj;public int xCoord=1,yCoord=4,zCoord=3;public short mID=103;public boolean tileEntityInvalid,isDead,mMetaTileEntityValid=true;public Meta mMetaTileEntity=new Meta();}
    public static final class BaseSubclass extends Base {}
    public static class Meta {public Base mBaseMetaTileEntity;}
    public static final class MetaSubclass extends Meta {}
    public static final class Vanilla {} public static final class Other {} public static final class Third {}
    public static final class World {
        public boolean loaded=true;public Object block=new Block();public Base tile;int tileReads;Runnable onTile,onBlock;
        public boolean loaded(int x,int y,int z){return loaded;}
        public Object block(int x,int y,int z){if(onBlock!=null){Runnable callback=onBlock;onBlock=null;callback.run();}return block;}
        public Object tile(int x,int y,int z){tileReads++;Base before=tile;if(onTile!=null){Runnable callback=onTile;onTile=null;callback.run();}return before;}
    }
    private static final class Fixture {
        World world;Base tile;
        Fixture(){reset();}
        void reset(){world=new World();tile=new Base();world.tile=tile;tile.worldObj=world;tile.mMetaTileEntity.mBaseMetaTileEntity=tile;}
        Object[] select(Object[] expected)throws Exception {
            Method loaded=World.class.getMethod("loaded",int.class,int.class,int.class),block=World.class.getMethod("block",int.class,int.class,int.class),get=World.class.getMethod("tile",int.class,int.class,int.class);
            return ConfigurationCamera.gtTarget(world.block,world,1,4,3,expected,Block.class,Base.class,Meta.class,loaded,block,get);
        }
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
