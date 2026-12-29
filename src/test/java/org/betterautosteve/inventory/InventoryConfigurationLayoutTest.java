package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.*;
import java.util.*;

/** 远端配置只读结构，绝不将未知内容伪装为空库存。 */
public final class InventoryConfigurationLayoutTest {
    private static int checks;
    private InventoryConfigurationLayoutTest() { }
    public static void main(String[] args)throws Exception {
        Fake fake=new Fake();GenericInventoryPort port=layoutPort(fake);
        Object facade=facade(port),structure=capture(facade);
        check(facade.getClass().getMethods().length<14,"布局门面不暴露库存或执行API");
        List<?> endpoints=(List<?>)field(structure,"endpoints");
        check(endpoints.size()==4&&((Endpoint)endpoints.get(3)).slot==3&&((Endpoint)endpoints.get(0)).side==2,"结构保留完整槽号并自动选覆盖面");
        check(field(structure,"accessible").equals(Arrays.asList(0,1,2)),"主面槽表仅表示布局");
        check(((Map<?,?>)field(structure,"sides")).size()==6,"完整候选面双读后发布");
        reject(()->endpoints.clear());reject(()->((Map<?,?>)field(structure,"sides")).clear());
        reject(()->((List<?>)((Map<?,?>)field(structure,"sides")).get(2)).clear());
        for(String action:Arrays.asList("frame","read","validateStation","validateAutomaticStation","capture","captureAutomatic","configurationSides")){
            reject(()->invoke(port,action,new Class<?>[]{Endpoint.class},anchor()));
        }
        reject(()->invoke(port,"extract",new Class<?>[]{GenericInventoryPort.Frame.class,int.class},null,1));
        reject(()->invoke(port,"insert",new Class<?>[]{GenericInventoryPort.Frame.class,Object.class},null,null));
        reject(()->invoke(port,"dirty",new Class<?>[]{GenericInventoryPort.Frame.class,GenericInventoryPort.Frame.class},null,null));
        reject(()->invoke(port,"permitted",new Class<?>[]{GenericInventoryPort.Frame.class,GenericInventoryPort.Frame.class,Object.class},null,null,null));
        check(fake.contents==0&&fake.writes==0,"所有布局与拒绝路径零物品读取零写入");
        for(String fault:Arrays.asList("size","sides","identity","scope","lateIdentity","lateSize","duplicate","outOfRange")){
            Fake bad=new Fake();bad.fault=fault;reject(()->capture(facade(layoutPort(bad))));
            check(bad.contents==0&&bad.writes==0,"漂移拒绝仍不访问内容："+fault);
        }
        Fake slow=new Fake();slow.fault="budget";check(capture(facade(layoutPort(slow)))!=null&&slow.contents==0&&slow.writes==0,"慢结构读取仍完整复核，不以50ms伪造权限失败");
        Fake threaded=new Fake();Object restricted=facade(layoutPort(threaded));final boolean[] denied={false};
        Thread other=new Thread(()->{try{capture(restricted);}catch(Exception expected){denied[0]=true;}});other.start();other.join();
        check(denied[0],"布局只在创建它的服务端线程读取");
        reject(()->invoke(facade,"captureAutomatic",new Class<?>[]{Endpoint.class},Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,0)));
        reflectiveScope();
        System.out.println("InventoryConfigurationLayoutTest: "+checks+" checks passed");
    }
    private static Endpoint anchor(){return Endpoint.block("world",0,0,0,0,"inventory-api",1,0,1);}
    private static GenericInventoryPort layoutPort(Fake access)throws Exception {
        Constructor<GenericInventoryPort> ctor=GenericInventoryPort.class.getDeclaredConstructor(GenericInventoryPort.Access.class,String.class,boolean.class);
        ctor.setAccessible(true);return ctor.newInstance(access,"world",true);
    }
    private static Object facade(GenericInventoryPort port)throws Exception {
        Class<?> type=Class.forName(GenericInventoryPort.class.getName()+"$LayoutConfiguration");Constructor<?> ctor=type.getDeclaredConstructor(GenericInventoryPort.class);ctor.setAccessible(true);return ctor.newInstance(port);
    }
    private static Object capture(Object value)throws Exception{return invoke(value,"captureAutomatic",new Class<?>[]{Endpoint.class},anchor());}
    private static Object invoke(Object target,String name,Class<?>[] types,Object...args)throws Exception {
        Method method=target.getClass().getDeclaredMethod(name,types);method.setAccessible(true);
        try{return method.invoke(target,args);}catch(InvocationTargetException error){Throwable cause=error.getCause();if(cause instanceof Exception){throw (Exception)cause;}throw (Error)cause;}
    }
    private static Object field(Object value,String name)throws Exception{Field f=value.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(value);}
    private static void set(Object value,String name,Object item)throws Exception{Field f=value.getClass().getDeclaredField(name);f.setAccessible(true);f.set(value,item);}
    private static Object allocate(Class<?> type)throws Exception{Class<?> u=Class.forName("sun.misc.Unsafe");Field f=u.getDeclaredField("theUnsafe");f.setAccessible(true);return u.getMethod("allocateInstance",Class.class).invoke(f.get(null),type);}
    private static void reflectiveScope()throws Exception {
        Class<?> type=Class.forName(GenericInventoryPort.class.getName()+"$ReflectiveAccess");Object access=allocate(type);
        Player player=new Player();player.worldObj.tile=new Inventory(player.worldObj);
        for(Object[] entry:new Object[][]{{"player",player},{"world",player.worldObj},{"bag",player.inventory},{"uuid",player.entityUniqueID},{"capabilities",player.capabilities},{"defaults",player.inventoryContainer},{"expectedContainer",player.inventoryContainer},{"inventoryType",Inventory.class},{"sidedType",Runnable.class},{"stackType",Object.class},{"playerType",Player.class},{"layoutOnly",true}}){set(access,(String)entry[0],entry[1]);}
        player.worldObj.claim=false;
        reject(()->invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor()));
        check(player.edits==0&&player.worldObj.tile.usableCalls==0,"领地拒绝后不能查询通用仓储访问权");
        player.worldObj.claim=true;
        player.posX=50.5;
        check(invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor())==player.worldObj.tile,"生产反射布局允许真实角色恰好50格");
        check(player.worldObj.tile.usableCalls==0&&player.edits>0,"布局不调用库存可用性但保留canPlayerEdit");
        int edits=player.edits,lookupsBefore=player.worldObj.lookups;
        check(invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor())==player.worldObj.tile,"缓存后的生产读取仍返回同一物理库存");
        check(player.edits==edits+1&&player.worldObj.lookups==lookupsBefore+2,"缓存命中仍重新执行权限与双次物理对象解析");
        for(String name:Arrays.asList("limit","freeze","stable","dirty")){
            reject(()->invoke(access,name,new Class<?>[]{Object.class},new Object()));
        }
        reject(()->invoke(access,"stack",new Class<?>[]{Object.class,int.class},new Object(),0));
        reject(()->invoke(access,"describe",new Class<?>[]{Object.class,int.class},new Object(),64));
        reject(()->invoke(access,"copy",new Class<?>[]{Object.class,int.class},new Object(),1));
        reject(()->invoke(access,"decr",new Class<?>[]{Object.class,int.class,int.class},new Object(),0,1));
        reject(()->invoke(access,"put",new Class<?>[]{Object.class,int.class,Object.class},new Object(),0,new Object()));
        for(String name:Arrays.asList("extractAllowed","insertAllowed")){
            reject(()->invoke(access,name,new Class<?>[]{Object.class,Endpoint.class,Object.class},new Object(),anchor(),new Object()));
        }
        player.posX=50.50001;reject(()->invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor()));
        player.posX=40;player.edit=false;reject(()->invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor()));player.edit=true;
        player.worldObj.loaded=false;int lookups=player.worldObj.lookups;reject(()->invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor()));check(player.worldObj.lookups==lookups,"未加载时不解析实体");player.worldObj.loaded=true;
        player.inventory.itemStack=new Object();reject(()->invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor()));player.inventory.itemStack=null;
        player.capabilities.allowEdit=false;reject(()->invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor()));player.capabilities.allowEdit=true;
        player.openContainer=new Object();reject(()->invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor()));player.openContainer=player.inventoryContainer;
        player.dimension=1;reject(()->invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor()));player.dimension=0;
        player.worldObj.isRemote=true;reject(()->invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor()));player.worldObj.isRemote=false;
        player.worldObj.tile.tileEntityInvalid=true;reject(()->invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor()));player.worldObj.tile.tileEntityInvalid=false;
        player.mutateTile=true;reject(()->invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor()));player.mutateTile=false;
        set(access,"layoutOnly",false);reject(()->invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor()));
        player.posX=0.5;reject(()->invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor()));
        check(player.worldObj.tile.usableCalls==1,"普通模式继续服从原生isUseableByPlayer拒绝");
        set(access,"layoutOnly",true);player.posX=40;
        check((Boolean)invoke(access,"passiveScope",new Class<?>[]{Object.class,Endpoint.class},player.worldObj.tile,anchor()),"布局终读使用同一50格边界");
        player.posX=51;check(!(Boolean)invoke(access,"passiveScope",new Class<?>[]{Object.class,Endpoint.class},player.worldObj.tile,anchor()),"终读越界不发布结构");
        player.posX=40;player.worldObj.loaded=false;
        check(!(Boolean)invoke(access,"passiveScope",new Class<?>[]{Object.class,Endpoint.class},player.worldObj.tile,anchor()),"终读卸载不发布结构");
        set(access,"serialLayout",true);player.posX=120.5;player.worldObj.loaded=true;
        check(invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor())==player.worldObj.tile
                &&(Boolean)invoke(access,"passiveScope",new Class<?>[]{Object.class,Endpoint.class},player.worldObj.tile,anchor()),
                "串行点选首读和终读均不受真实角色50格限制");
        check(player.worldObj.tile.usableCalls==1,"远处串行配置不调用原生库存可用性");
        player.edit=false;reject(()->invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor()));player.edit=true;
        player.worldObj.loaded=false;int remoteReads=player.worldObj.lookups;
        reject(()->invoke(access,"resolve",new Class<?>[]{Endpoint.class},anchor()));
        check(player.worldObj.lookups==remoteReads,"远处点选仍不查询未加载区块");
    }
    public static final class Player {
        public final InteractionReachTest.Manager theItemInWorldManager=new InteractionReachTest.Manager();
        public float getEyeHeight(){return 1.62F;}
        public World worldObj=new World();public Bag inventory=new Bag();public Object entityUniqueID=UUID.randomUUID();public Capabilities capabilities=new Capabilities();public Object inventoryContainer=new Object(),openContainer=inventoryContainer;public int dimension;public double posX,posY=0.5,posZ=0.5;boolean edit=true,mutateTile;int edits;public boolean canPlayerEdit(int x,int y,int z,int side,Object stack){edits++;if(mutateTile){worldObj.tile=new Inventory(worldObj);}return edit;}}
    public static final class World {
        public InteractionReachTest.Hit rayTraceBlocks(InteractionReachTest.Vec eye,InteractionReachTest.Vec end){
            return new InteractionReachTest.Hit(0,0,0,new InteractionReachTest.Vec(.5,1,.5));
        }
        boolean claim=true;
        public boolean canMineBlock(Player player,int x,int y,int z){return claim;}
        public boolean isRemote;boolean loaded=true;int lookups;Inventory tile;public boolean blockExists(int x,int y,int z){return loaded;}public Object getTileEntity(int x,int y,int z){lookups++;return tile;}}
    public static final class Bag {public Object itemStack;}
    public static final class Capabilities {public boolean allowEdit=true;}
    public static final class Inventory {public World worldObj;public int xCoord,yCoord,zCoord;public boolean tileEntityInvalid;int usableCalls;Inventory(World world){worldObj=world;}public boolean isUseableByPlayer(Player player){usableCalls++;return false;}}
    private static final class Fake implements GenericInventoryPort.Access {
        final Object tile=new Object();int contents,writes,tables,resolves,sizes;long time;String fault="";
        public long nanoTime(){if("budget".equals(fault)){time+=10000000;}return time;}
        public Object resolve(Endpoint e){resolves++;return "identity".equals(fault)&&resolves>8||"lateIdentity".equals(fault)&&tables>=18?new Object():tile;}
        public boolean passiveScope(Object value,Endpoint e){return !"scope".equals(fault);}
        public int size(Object value){sizes++;return "size".equals(fault)&&sizes>8||"lateSize".equals(fault)&&tables>=18?5:4;}
        public int limit(Object value){contents++;throw new AssertionError("布局不得读取堆叠容量");}
        public boolean sided(Object value){return true;}
        public int[] accessible(Object value,int side,int size){tables++;if("duplicate".equals(fault)){return new int[]{0,0};}if("outOfRange".equals(fault)){return new int[]{4};}return "sides".equals(fault)&&tables>6?new int[]{3}:side==2?new int[]{0,1,2}:new int[]{0};}
        public Object stack(Object i,int s){contents++;throw new AssertionError("布局不得读物品");}
        public GenericInventoryPort.Value describe(Object s,int l){contents++;throw new AssertionError();}
        public Object freeze(Object s){contents++;throw new AssertionError();}
        public boolean stable(Object s){contents++;throw new AssertionError();}
        public Object copy(Object s,int n){contents++;throw new AssertionError();}
        public boolean extractAllowed(Object i,Endpoint e,Object s){writes++;throw new AssertionError();}
        public boolean insertAllowed(Object i,Endpoint e,Object s){writes++;throw new AssertionError();}
        public Object decr(Object i,int s,int n){writes++;throw new AssertionError();}
        public void put(Object i,int s,Object v){writes++;throw new AssertionError();}
        public void dirty(Object i){writes++;throw new AssertionError();}
    }
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception{try{action.run();}catch(ReflectiveOperationException|IllegalArgumentException|IllegalStateException|UnsupportedOperationException expected){checks++;return;}throw new AssertionError("应拒绝");}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
