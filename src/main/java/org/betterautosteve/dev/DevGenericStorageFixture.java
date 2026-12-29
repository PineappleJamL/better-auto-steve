package org.betterautosteve.dev;

import org.betterautosteve.client.PlayerInventoryReader;
import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 新通用仓储验收设施：原箱27槽、IronChest54槽、原炉及一次性beef1/coal1。 */
public final class DevGenericStorageFixture {
    public interface Scope { void verify()throws ReflectiveOperationException; }
    enum Kind { SOURCE, DEPOSIT, FURNACE }
    static final class Point {
        final int x,y,z;final Kind kind;
        Point(int x,int y,int z,Kind kind){this.x=x;this.y=y;this.z=z;this.kind=kind;}
    }
    static final class Context {
        final Object world;final int dimension;final double[] pose;final boolean remote;
        Context(Object world,int dimension,double[] pose,boolean remote){this.world=world;this.dimension=dimension;this.pose=pose;this.remote=remote;}
    }
    interface Access {
        default long nanoTime(){return System.nanoTime();}
        Context context(Object player)throws ReflectiveOperationException;
        boolean safe(Object world,Point point)throws ReflectiveOperationException;
        Object[] supplies()throws ReflectiveOperationException;
        boolean place(Object player,Object world,Point point,Object[] supplies)throws ReflectiveOperationException;
        Object tile(Object world,Point point)throws ReflectiveOperationException;
        void verify(Object[] tiles,Object[] supplies,int seeded)throws ReflectiveOperationException;
        void seed(Object[] tiles,Object[] supplies,int stage)throws ReflectiveOperationException;
    }
    private final Access access;
    private boolean attempted;
    private long started;
    private Scope scope;
    public DevGenericStorageFixture(){this(new ReflectiveAccess());}
    DevGenericStorageFixture(Access access){if(access==null){throw new IllegalArgumentException("缺少通用仓储初始设施接口");}this.access=access;}
    public synchronized Map<String,Object> prepare(Object player,String worldKey,Scope scope)throws ReflectiveOperationException {
        if(attempted){throw failure("通用仓储设施已尝试，不重建、不补料");}attempted=true;started=access.nanoTime();
        if(player==null||worldKey==null||worldKey.isEmpty()||scope==null){throw failure("缺少真实玩家、当前Host世界键或scope");}
        this.scope=scope;budget();Context initial=snapshot(access.context(player));require(initial,snapshot(access.context(player)));
        Object[] supplies=access.supplies();
        if(supplies==null||supplies.length!=2||supplies[0]==null||supplies[1]==null){throw failure("固定beef1/coal1资源缺失");}
        List<Point> points=find(initial);Object[] tiles=new Object[3];
        for(int index=0;index<3;index++){
            references(initial,points,tiles,index);access.verify(tiles,supplies,0);
            Point point=points.get(index);if(!access.safe(initial.world,point)){throw failure("首写前空气位改变，不覆盖");}
            references(initial,points,tiles,index);access.verify(tiles,supplies,0);require(initial,snapshot(access.context(player)));budget();
            if(!access.place(player,initial.world,point,supplies)){throw failure("原生设施放置结果未知，保留部分现场");}
            tiles[index]=access.tile(initial.world,point);if(tiles[index]==null){throw failure("原实体未知");}
            references(initial,points,tiles,index+1);access.verify(tiles,supplies,0);require(initial,snapshot(access.context(player)));budget();
        }
        for(int stage=0;stage<2;stage++){
            references(initial,points,tiles,3);access.verify(tiles,supplies,stage);
            references(initial,points,tiles,3);access.verify(tiles,supplies,stage);require(initial,snapshot(access.context(player)));budget();
            access.seed(tiles,supplies,stage);
            references(initial,points,tiles,3);access.verify(tiles,supplies,stage+1);require(initial,snapshot(access.context(player)));budget();
        }
        references(initial,points,tiles,3);access.verify(tiles,supplies,2);require(initial,snapshot(access.context(player)));budget();
        Map<String,Object> result=new LinkedHashMap<String,Object>();
        result.put("testFixture",true);result.put("genericStorageFixture",true);result.put("executable",false);
        for(int i=0;i<3;i++){
            Point point=points.get(i);Endpoint endpoint=i<2?Endpoint.inventory(worldKey,initial.dimension,point.x,point.y,point.z,i==0?27:54,0,-1)
                    :Endpoint.block(worldKey,initial.dimension,point.x,point.y,point.z,FurnaceReader.ADAPTER,1,0,-1);
            result.put(i==0?"source":i==1?"deposit":"station",endpoint.toData());
        }
        result.put("presetMaterials",Collections.singletonList("minecraft:beef=1@source26"));
        result.put("independentPresetFuel","minecraft:coal=1@furnace1");result.put("suggestedDepositSlot",53);
        result.put("machineInputEmpty",true);result.put("machineOutputEmpty",true);result.put("observedOn","server-thread");
        return Collections.unmodifiableMap(result);
    }
    private List<Point> find(Context context)throws ReflectiveOperationException {
        List<Point> result=new ArrayList<Point>();int x=(int)Math.floor(context.pose[0]),y=(int)Math.floor(context.pose[1]),z=(int)Math.floor(context.pose[2]);
        for(int dx=-3;dx<=3&&result.size()<3;dx++){for(int dz=-3;dz<=3&&result.size()<3;dz++){
            budget();Point point=new Point(x+dx,y,z+dz,Kind.values()[result.size()]);
            double rx=point.x+0.5-context.pose[0],ry=point.y+0.5-context.pose[1],rz=point.z+0.5-context.pose[2];
            if(y<1||y>254||Math.floorMod(point.x,16)==0||Math.floorMod(point.x,16)==15
                    ||Math.floorMod(point.z,16)==0||Math.floorMod(point.z,16)==15||rx*rx+ry*ry+rz*rz>12.25){continue;}
            if(access.safe(context.world,point)){result.add(point);}
        }}if(result.size()!=3){throw failure("触及范围无三处安全已加载空气位，不挖地");}return result;
    }
    private void references(Context context,List<Point> points,Object[] tiles,int count)throws ReflectiveOperationException {
        for(int index=0;index<count;index++){if(access.tile(context.world,points.get(index))!=tiles[index]){throw failure("初始设施原实体改变");}}
    }
    private void budget()throws ReflectiveOperationException {scope.verify();if(access.nanoTime()-started>500000000L){throw failure("初始设施合作预算耗尽，不继续写入");}}
    private static Context snapshot(Context value)throws ReflectiveOperationException {
        if(value==null||value.world==null||value.remote||value.pose==null||value.pose.length!=5){throw failure("须真实服务端世界与完整姿态");}
        double[] pose=value.pose.clone();for(double coordinate:pose){if(!Double.isFinite(coordinate)||Math.abs(coordinate)>29999996){throw failure("玩家姿态无效");}}
        return new Context(value.world,value.dimension,pose,false);
    }
    private static void require(Context expected,Context actual)throws ReflectiveOperationException {
        if(expected.world!=actual.world||expected.dimension!=actual.dimension||!Arrays.equals(expected.pose,actual.pose)){throw failure("玩家世界、维度、脚位或视角改变");}
    }
    private static ReflectiveOperationException failure(String reason){return new ReflectiveOperationException(reason);}
    private static final class ReflectiveAccess implements Access {
        private final DevChestFixture.ReflectiveAccess safe=new DevChestFixture.ReflectiveAccess();
        private final PlayerInventoryReader reader=new PlayerInventoryReader();
        private final Object[] expectedTiles=new Object[3],expectedArrays=new Object[3];
        private Object[] originals;private Raw[] guards;
        private Object expectedPlayer,expectedBag,expectedMain,expectedDefaults;
        private Map<String,Object> expectedInventory;
        @Override public Context context(Object player)throws ReflectiveOperationException {
            Object world=safe.world(player),bag=field(player,"inventory","field_71071_by"),main=field(bag,"mainInventory","field_70462_a");
            Object defaults=field(player,"inventoryContainer","field_71069_bz");Map<String,Object> current=reader.capture(player);
            if(!Boolean.TRUE.equals(current.get("ready"))||field(player,"openContainer","field_71070_bA")!=defaults
                    ||!Boolean.TRUE.equals(field(field(player,"capabilities","field_71075_bZ"),"allowEdit","field_75099_e"))){throw failure("设施只允许空cursor、默认容器及可编辑玩家");}
            if(expectedPlayer==null){expectedPlayer=player;expectedBag=bag;expectedMain=main;expectedDefaults=defaults;expectedInventory=current;}
            if(player!=expectedPlayer||bag!=expectedBag||main!=expectedMain||defaults!=expectedDefaults||!expectedInventory.equals(current)){throw failure("预置期间完整主背包或身份变化");}
            Object dragging=field(defaults,"dragSlots","field_94537_h");
            if(number(field(defaults,"dragEvent","field_94536_g"))!=0||dragging==null||dragging.getClass()!=java.util.HashSet.class||!((java.util.Set<?>)dragging).isEmpty()){throw failure("默认容器仍有拖拽");}
            return new Context(world,safe.dimension(world),new double[]{number(field(player,"posX","field_70165_t")),number(field(player,"posY","field_70163_u")),
                    number(field(player,"posZ","field_70161_v")),number(field(player,"rotationYaw","field_70177_z")),number(field(player,"rotationPitch","field_70125_A"))},safe.remote(world));
        }
        @Override public boolean safe(Object world,Point point)throws ReflectiveOperationException {
            if(!safe.exists(world,point.x,point.y,point.z)||!safe.exists(world,point.x,point.y+1,point.z)||!safe.exists(world,point.x,point.y-1,point.z)){return false;}
            if(point.kind==Kind.SOURCE){for(int[] offset:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}){if(!safe.exists(world,point.x+offset[0],point.y,point.z+offset[1])||safe.chest(world,point.x+offset[0],point.y,point.z+offset[1])){return false;}}}
            return safe.air(world,point.x,point.y,point.z)&&safe.air(world,point.x,point.y+1,point.z)&&safe.support(world,point.x,point.y-1,point.z)&&safe.entityFree(world,point.x,point.y,point.z);
        }
        @Override public Object[] supplies()throws ReflectiveOperationException {
            Class<?> item=Class.forName("net.minecraft.item.Item"),stack=Class.forName("net.minecraft.item.ItemStack");
            originals=new Object[2];guards=new Raw[2];
            for(int i=0;i<2;i++){
                String name=i==0?"beef":"coal";Object registered=Class.forName("cpw.mods.fml.common.registry.GameRegistry").getMethod("findItem",String.class,String.class).invoke(null,"minecraft",name);
                if(!item.isInstance(registered)){throw failure("初始资源注册缺失");}originals[i]=stack.getConstructor(item,int.class,int.class).newInstance(registered,1,0);guards[i]=new Raw(originals[i]);
                if(guards[i].item!=registered||guards[i].referant!=registered||guards[i].count!=1||guards[i].damage!=0||!("minecraft:"+name).equals(guards[i].name)){throw failure("初始资源身份不符");}
            }
            // 精确发行的公开IRON型为54槽、metadata0；只约束这份验收设施，不约束产品通用端口。
            Class<?> type=Class.forName("cpw.mods.ironchest.IronChestType");Object iron=type.getField("IRON").get(null);
            if(!Boolean.TRUE.equals(type.getMethod("isEnabled").invoke(iron))||((Enum<?>)iron).ordinal()!=0){throw failure("本地IRON设施未启用或metadata不同");}
            return originals.clone();
        }
        @Override public boolean place(Object player,Object world,Point point,Object[] supplies)throws ReflectiveOperationException {
            if(point.kind==Kind.SOURCE){return safe.place(world,point.x,point.y,point.z);}
            Object block=point.kind==Kind.DEPOSIT?Class.forName("cpw.mods.ironchest.IronChest").getField("ironChestBlock").get(null)
                    :findField(Class.forName("net.minecraft.init.Blocks"),"furnace","field_150460_al").get(null);
            return Boolean.TRUE.equals(method(world.getClass(),new Class<?>[]{int.class,int.class,int.class,Class.forName("net.minecraft.block.Block"),int.class,int.class},"setBlock","func_147465_d")
                    .invoke(world,point.x,point.y,point.z,block,0,3));
        }
        @Override public Object tile(Object world,Point point)throws ReflectiveOperationException {
            if(!safe.exists(world,point.x,point.y,point.z)){return null;}
            Object tile=method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getTileEntity","func_147438_o").invoke(world,point.x,point.y,point.z);
            Class<?> type=Class.forName(point.kind==Kind.SOURCE?"net.minecraft.tileentity.TileEntityChest":point.kind==Kind.DEPOSIT?"cpw.mods.ironchest.TileEntityIronChest":"net.minecraft.tileentity.TileEntityFurnace");
            if(tile==null||tile.getClass()!=type||field(tile,"worldObj","field_145850_b")!=world||number(field(tile,"xCoord","field_145851_c"))!=point.x
                    ||number(field(tile,"yCoord","field_145848_d"))!=point.y||number(field(tile,"zCoord","field_145849_e"))!=point.z){throw failure("设施不是原坐标精确实体");}
            int size=((Number)method(type,new Class<?>[0],"getSizeInventory","func_70302_i_").invoke(tile)).intValue(),index=point.kind.ordinal();
            if(size!=(index==0?27:index==1?54:3)){throw failure("预置设施槽数不符");}
            Object[] array=(Object[])field(tile,index==2?"furnaceItemStacks":"chestContents",index==2?"field_145957_n":"field_145985_p");
            if(index==0?array.length!=27&&array.length!=36:array.length!=size){throw failure("预置设施完整数组形状不符");}
            if(expectedTiles[index]==null){expectedTiles[index]=tile;expectedArrays[index]=array;}
            if(expectedTiles[index]!=tile||expectedArrays[index]!=array){throw failure("预置设施原实体或数组改变");}return tile;
        }
        @Override public void verify(Object[] tiles,Object[] supplies,int seeded)throws ReflectiveOperationException {
            if(originals==null||supplies.length!=2){throw failure("初始资源证据缺失");}
            for(int i=0;i<2;i++){if(supplies[i]!=originals[i]||!guards[i].unchanged()){throw failure("初始资源身份变化");}}
            for(int i=0;i<3;i++){
                if(tiles[i]==null){continue;}if(tiles[i]!=expectedTiles[i]){throw failure("设施引用变化");}
                Object[] array=(Object[])expectedArrays[i];for(int slot=0;slot<array.length;slot++){
                    Object expected=i==0&&slot==26&&seeded>=1?supplies[0]:i==2&&slot==1&&seeded>=2?supplies[1]:null;
                    if(array[slot]!=expected){throw failure("设施完整库存不符，不覆盖或补料");}
                }
            }
        }
        @Override public void seed(Object[] tiles,Object[] supplies,int stage)throws ReflectiveOperationException {
            Object target=tiles[stage==0?0:2];int slot=stage==0?26:1;
            method(target.getClass(),new Class<?>[]{int.class,Class.forName("net.minecraft.item.ItemStack")},"setInventorySlotContents","func_70299_a").invoke(target,slot,supplies[stage]);
            method(target.getClass(),new Class<?>[0],"markDirty","func_70296_d").invoke(target);
        }
    }
    private static double number(Object value)throws ReflectiveOperationException {if(!(value instanceof Number)){throw failure("原生字段不是数值");}return ((Number)value).doubleValue();}
    private static Object field(Object owner,String...names)throws ReflectiveOperationException{return findField(owner.getClass(),names).get(owner);}
    private static Field findField(Class<?> owner,String...names)throws ReflectiveOperationException {
        for(;owner!=null;owner=owner.getSuperclass()){for(String name:names){try{Field result=owner.getDeclaredField(name);result.setAccessible(true);return result;}catch(NoSuchFieldException absent){/* 精确MCP/SRG别名。 */}}}
        throw failure("仓储设施原生字段缺失");
    }
    private static Method method(Class<?> owner,Class<?>[] parameters,String...names)throws ReflectiveOperationException {
        for(String name:names){try{return owner.getMethod(name,parameters);}catch(NoSuchMethodException absent){/* 精确MCP/SRG别名。 */}}throw failure("仓储设施原生方法缺失");
    }
    /** 不调用Item/NBT钩子；固定材料必须保持同原始栈和注册委托。 */
    private static final class Raw {
        final Object stack,item,delegate,referant,name,type;
        final int count,damage;
        final Field itemField,countField,damageField,tagField,delegateField,referantField,nameField,typeField;
        Raw(Object stack)throws ReflectiveOperationException {
            this(stack,Class.forName("net.minecraft.item.ItemStack"),Class.forName("net.minecraft.item.Item"),
                    Class.forName("cpw.mods.fml.common.registry.RegistryDelegate$Delegate"));
        }
        Raw(Object stack,Class<?> stackType,Class<?> itemType,Class<?> delegateType)throws ReflectiveOperationException {
            if(stack==null||stack.getClass()!=stackType){throw failure("材料不是精确原生ItemStack");}this.stack=stack;
            itemField=findField(stackType,"item","field_151002_e");countField=findField(stackType,"stackSize","field_77994_a");
            damageField=findField(stackType,"itemDamage","field_77991_e");tagField=findField(stackType,"stackTagCompound","field_77990_d");
            delegateField=findField(stackType,"delegate");item=itemField.get(stack);count=countField.getInt(stack);damage=damageField.getInt(stack);
            delegate=delegateField.get(stack);
            if(tagField.get(stack)!=null||delegate==null||delegate.getClass()!=delegateType||!Modifier.isFinal(delegateType.getModifiers())){throw failure("非空NBT或未知注册委托");}
            referantField=findField(delegateType,"referant");nameField=findField(delegateType,"name");typeField=findField(delegateType,"type");
            referant=referantField.get(delegate);name=nameField.get(delegate);type=typeField.get(delegate);
            if(!itemType.isInstance(item)||!itemType.isInstance(referant)||type!=itemType){throw failure("原生注册物品类型不符");}
        }
        boolean unchanged()throws IllegalAccessException {
            return itemField.get(stack)==item&&countField.getInt(stack)==count&&damageField.getInt(stack)==damage&&tagField.get(stack)==null
                    &&delegateField.get(stack)==delegate&&referantField.get(delegate)==referant&&nameField.get(delegate)==name&&typeField.get(delegate)==type;
        }
    }
}
