package org.betterautosteve.client;

/** 候选选择只读类型及生命周期，不读远处库存或修改玩家。 */
public final class GenericInventoryCameraTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        World world=new World();world.value.worldObj=world;
        check(select(world,null)==world.value,"未知型号但实现正规库存接口即可选择");
        world.value=new OtherInventory();world.value.worldObj=world;
        check(select(world,null)==world.value,"另一个无关实现无需注册型号");
        Object old=world.value;world.value=new Inventory();world.value.worldObj=world;
        check(select(world,old)==null,"碰撞回调更换tile拒旧命中");
        world.loaded=false;int reads=world.reads;check(select(world,null)==null&&world.reads==reads,"未加载不读tile");
        world.loaded=true;world.value.tileEntityInvalid=true;check(select(world,null)==null,"失效tile拒绝");
        world.value.tileEntityInvalid=false;world.callback=()->world.value.worldObj=new Object();check(select(world,null)==null,"末查询回调换world拒绝");
        System.out.println("GenericInventoryCameraTest: "+checks+" checks");
    }
    private static Object select(World w,Object expected)throws Exception{return ConfigurationCamera.inventoryTarget(w.block,w,1,4,3,expected,InventoryProtocol.class,
            World.class.getMethod("loaded",int.class,int.class,int.class),World.class.getMethod("block",int.class,int.class,int.class),World.class.getMethod("tile",int.class,int.class,int.class));}
    public interface InventoryProtocol {}
    public static class Inventory implements InventoryProtocol {public Object worldObj;public int xCoord=1,yCoord=4,zCoord=3;public boolean tileEntityInvalid;}
    public static final class OtherInventory extends Inventory {}
    public static final class World {
        Object block=new Object();Inventory value=new Inventory();boolean loaded=true;int reads;Runnable callback;
        public boolean loaded(int x,int y,int z){return loaded;}
        public Object block(int x,int y,int z){return block;}
        public Object tile(int x,int y,int z){reads++;if(callback!=null){Runnable f=callback;callback=null;f.run();}return value;}
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
