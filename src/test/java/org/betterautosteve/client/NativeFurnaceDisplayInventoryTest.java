package org.betterautosteve.client;

/** S2DOpenWindow的炉显示库存不是世界Tile；只接受精确GUI/Container的同一显示所有者。 */
public final class NativeFurnaceDisplayInventoryTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Tile physical=new Tile(),display=new Tile();Container container=new Container(display);Gui gui=new Gui(container,display);
        check(resolve(gui,container,physical)==display&&display!=physical,"精确原生炉界面映射客户端独立显示库存，不把它误当世界实体");
        check(resolve(new Object(),new Object(),physical)==physical,"其它正规通用机器仍按原世界实体核槽，不扩展示例外");
        reject(()->resolve(gui,new Container(display),physical),"另一容器不能冒充GUI持有窗口");
        reject(()->resolve(new Gui(container,new Tile()),container,physical),"GUI与Container显示库存必须同一对象");
        reject(()->resolve(gui,container,new Object()),"非原版实体不能借原生炉GUI获取显示例外");
        reject(()->resolve(gui,container,new ChildTile()),"世界炉子类不继承精确原生显示协议授权");
        Object unknown=new Object();Container unknownContainer=new Container(unknown);
        reject(()->resolve(new Gui(unknownContainer,unknown),unknownContainer,physical),"未知显示库存拒绝");
        Container child=new ChildContainer(display);
        reject(()->resolve(new Gui(child,display),child,physical),"容器子类不继承精确协议授权");
        System.out.println("NativeFurnaceDisplayInventoryTest: "+checks+" checks passed");
    }
    private static Object resolve(Object gui,Object container,Object tile)throws Exception{return NativeFurnaceDisplayInventory.resolve(gui,container,tile,Gui.class,Container.class,Tile.class);}
    public static class Tile { }
    public static final class ChildTile extends Tile { }
    public static class Container {public final Object tileFurnace;Container(Object tile){tileFurnace=tile;}}
    public static final class ChildContainer extends Container {ChildContainer(Object tile){super(tile);}}
    public static final class Gui {public final Object inventorySlots,tileFurnace;Gui(Object container,Object tile){inventorySlots=container;tileFurnace=tile;}}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action,String message)throws Exception{try{action.run();throw new AssertionError(message);}catch(ReflectiveOperationException|IllegalArgumentException expected){checks++;}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
