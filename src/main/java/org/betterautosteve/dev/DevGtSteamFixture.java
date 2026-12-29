package org.betterautosteve.dev;

import org.betterautosteve.inventory.GtSteamFurnaceInventory;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.client.PlayerInventoryReader;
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

/** 新GT场景一次性初始设施；独立锅炉自然供汽，不投料或生成任务/产物。 */
public final class DevGtSteamFixture {
    public interface Scope { void verify()throws ReflectiveOperationException; }
    enum Kind { CHEST, FURNACE, BOILER }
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
    public DevGtSteamFixture(){this(new ReflectiveAccess());}
    DevGtSteamFixture(Access access){if(access==null){throw new IllegalArgumentException("缺少GT初始设施接口");}this.access=access;}
    public synchronized Map<String,Object> prepare(Object player,String worldKey,Scope scope)throws ReflectiveOperationException {
        if(attempted){throw failure("GT初始设施已尝试，不重建、不补料");}attempted=true;started=access.nanoTime();
        if(player==null||worldKey==null||worldKey.isEmpty()||scope==null){throw failure("缺少真实玩家、当前Host世界键或scope");}
        this.scope=scope;budget();
        Context initial=snapshot(access.context(player));require(initial,snapshot(access.context(player)));
        Object[] supplies=access.supplies();
        if(supplies==null||supplies.length!=5){throw failure("固定五份初始资源缺失");}
        for(Object value:supplies){if(value==null){throw failure("固定初始资源不能缺项");}}
        List<Point> points=find(initial);Object[] tiles=new Object[3];
        for(int index=0;index<3;index++){
            access.verify(tiles,supplies,0);references(initial,points,tiles,index);
            Point point=points.get(index);
            if(!access.safe(initial.world,point)){throw failure("写入前安全空气位改变，不覆盖");}
            references(initial,points,tiles,index);require(initial,snapshot(access.context(player)));access.verify(tiles,supplies,0);budget();
            if(!access.place(player,initial.world,point,supplies)){throw failure("GT原生放置结果未确认，保留部分现场");}
            tiles[index]=access.tile(initial.world,point);
            if(tiles[index]==null){throw failure("新放设施原实体未确认");}
            references(initial,points,tiles,index+1);access.verify(tiles,supplies,0);
            require(initial,snapshot(access.context(player)));budget();
        }
        for(int stage=0;stage<3;stage++){
            references(initial,points,tiles,3);access.verify(tiles,supplies,stage);
            references(initial,points,tiles,3);require(initial,snapshot(access.context(player)));access.verify(tiles,supplies,stage);budget();
            access.seed(tiles,supplies,stage);
            references(initial,points,tiles,3);access.verify(tiles,supplies,stage+1);
            require(initial,snapshot(access.context(player)));budget();
        }
        references(initial,points,tiles,3);access.verify(tiles,supplies,3);require(initial,snapshot(access.context(player)));budget();
        Point chest=points.get(0),machine=points.get(1),boiler=points.get(2);
        Map<String,Object> result=new LinkedHashMap<String,Object>();
        result.put("testFixture",true);result.put("gtSteamFixture",true);result.put("executable",false);
        result.put("chest",Endpoint.block(worldKey,initial.dimension,chest.x,chest.y,chest.z,NearbyInventoryAdapter.CHEST,1,0,-1).toData());
        result.put("station",Endpoint.block(worldKey,initial.dimension,machine.x,machine.y,machine.z,GtSteamFurnaceInventory.ADAPTER,1,0,-1).toData());
        result.put("independentBoiler",Arrays.asList(boiler.x,boiler.y,boiler.z));
        result.put("presetMaterials",Collections.singletonList("minecraft:beef=1"));
        result.put("independentPresetSupplies",Arrays.asList("minecraft:water_bucket=1","minecraft:coal=16"));
        result.put("stationMainFacing","NORTH");result.put("stationBaseFacing","SOUTH");result.put("boilerFacing","NORTH");
        result.put("machineInventoryEmpty",true);result.put("naturalSteamOnly",true);result.put("observedOn","server-thread");
        return Collections.unmodifiableMap(result);
    }
    private List<Point> find(Context context)throws ReflectiveOperationException {
        int x=(int)Math.floor(context.pose[0]),y=(int)Math.floor(context.pose[1]),z=(int)Math.floor(context.pose[2]);
        for(int dx=-3;dx<=2;dx++){for(int dz=-3;dz<=3;dz++){
            Point boiler=new Point(x+dx,y,z+dz,Kind.BOILER),machine=new Point(x+dx+1,y,z+dz,Kind.FURNACE);
            if(!candidate(context,boiler)||!candidate(context,machine)||!access.safe(context.world,boiler)||!access.safe(context.world,machine)){continue;}
            for(int cx=-3;cx<=3;cx++){for(int cz=-3;cz<=3;cz++){
                Point chest=new Point(x+cx,y,z+cz,Kind.CHEST);
                if(chest.x==boiler.x&&chest.z==boiler.z||chest.x==machine.x&&chest.z==machine.z||!candidate(context,chest)){continue;}
                if(access.safe(context.world,chest)){return Arrays.asList(chest,machine,boiler);}
            }}
        }}throw failure("触及范围无三处已加载安全空位置，不挖地清障");
    }
    private boolean candidate(Context context,Point point)throws ReflectiveOperationException {
        budget();double dx=point.x+0.5-context.pose[0],dy=point.y+0.5-context.pose[1],dz=point.z+0.5-context.pose[2];
        return point.y>0&&point.y<255&&Math.floorMod(point.x,16)!=0&&Math.floorMod(point.x,16)!=15
                &&Math.floorMod(point.z,16)!=0&&Math.floorMod(point.z,16)!=15&&dx*dx+dy*dy+dz*dz<=12.25;
    }
    private void references(Context context,List<Point> points,Object[] tiles,int count)throws ReflectiveOperationException {
        for(int index=0;index<count;index++){if(access.tile(context.world,points.get(index))!=tiles[index]){throw failure("初始设施原实体改变");}}
    }
    private void budget()throws ReflectiveOperationException {
        scope.verify();
        if(access.nanoTime()-started>500000000L){throw failure("GT设施准备合作预算耗尽，不继续写入");}
    }
    private static Context snapshot(Context value)throws ReflectiveOperationException {
        if(value==null||value.world==null||value.remote||value.pose==null||value.pose.length!=5){throw failure("须真实服务端世界与完整玩家姿态");}
        double[] pose=value.pose.clone();for(double coordinate:pose){if(!Double.isFinite(coordinate)||Math.abs(coordinate)>29999996){throw failure("玩家姿态无效");}}
        return new Context(value.world,value.dimension,pose,false);
    }
    private static void require(Context expected,Context actual)throws ReflectiveOperationException {
        if(expected.world!=actual.world||expected.dimension!=actual.dimension||!Arrays.equals(expected.pose,actual.pose)){throw failure("玩家世界、维度、脚位或视角改变");}
    }
    private static ReflectiveOperationException failure(String reason){return new ReflectiveOperationException(reason);}
    private static final class ReflectiveAccess implements Access {
        private final DevChestFixture.ReflectiveAccess safe=new DevChestFixture.ReflectiveAccess();
        private final PlayerInventoryReader inventoryReader=new PlayerInventoryReader();
        private final Object[] expectedTiles=new Object[3],expectedMetas=new Object[3],expectedArrays=new Object[3];
        private final Object[] expectedCovers=new Object[3];
        private Object[] originals;
        private Raw[] resourceGuards;
        private Object expectedPlayer,expectedBag,expectedMain,expectedDefaults;
        private Object ownerName,ownerUuid,noCover;
        private Map<String,Object> playerInventory;
        @Override public Context context(Object player)throws ReflectiveOperationException {
            Object world=safe.world(player),bag=field(player,"inventory","field_71071_by");
            Object main=field(bag,"mainInventory","field_70462_a"),defaults=field(player,"inventoryContainer","field_71069_bz");
            Map<String,Object> current=inventoryReader.capture(player);
            if(!Boolean.TRUE.equals(current.get("ready"))||field(player,"openContainer","field_71070_bA")!=defaults
                    ||!Boolean.TRUE.equals(field(field(player,"capabilities","field_71075_bZ"),"allowEdit","field_75099_e"))){throw failure("GT设施只允许默认容器、空cursor且可编辑玩家");}
            if(expectedPlayer==null){
                expectedPlayer=player;expectedBag=bag;expectedMain=main;expectedDefaults=defaults;playerInventory=current;
                ownerName=method(player.getClass(),new Class<?>[0],"getDisplayName").invoke(player);
                ownerUuid=method(player.getClass(),new Class<?>[0],"getUniqueID","func_110124_au").invoke(player);
                noCover=Class.forName("gregtech.api.covers.CoverRegistry").getField("NO_COVER").get(null);
            }
            if(player!=expectedPlayer||bag!=expectedBag||main!=expectedMain||defaults!=expectedDefaults||!playerInventory.equals(current)){
                throw failure("GT初始设施回调期间玩家或完整主背包改变");
            }
            Object dragging=field(defaults,"dragSlots","field_94537_h");
            if(number(field(defaults,"dragEvent","field_94536_g"))!=0||dragging==null||dragging.getClass()!=java.util.HashSet.class
                    ||!((java.util.Set<?>)dragging).isEmpty()){throw failure("默认容器仍有拖拽");}
            return new Context(world,safe.dimension(world),new double[]{number(field(player,"posX","field_70165_t")),
                    number(field(player,"posY","field_70163_u")),number(field(player,"posZ","field_70161_v")),
                    number(field(player,"rotationYaw","field_70177_z")),number(field(player,"rotationPitch","field_70125_A"))},safe.remote(world));
        }
        @Override public boolean safe(Object world,Point point)throws ReflectiveOperationException {
            if(!safe.exists(world,point.x,point.y,point.z)||!safe.exists(world,point.x,point.y+1,point.z)||!safe.exists(world,point.x,point.y-1,point.z)){return false;}
            if(point.kind==Kind.CHEST){for(int[] offset:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}){
                if(!safe.exists(world,point.x+offset[0],point.y,point.z+offset[1])||safe.chest(world,point.x+offset[0],point.y,point.z+offset[1])){return false;}
            }}
            return safe.air(world,point.x,point.y,point.z)&&safe.air(world,point.x,point.y+1,point.z)
                    &&safe.support(world,point.x,point.y-1,point.z)&&safe.entityFree(world,point.x,point.y,point.z);
        }
        @Override public Object[] supplies()throws ReflectiveOperationException {
            Object[] result=new Object[5];Class<?> item=Class.forName("net.minecraft.item.Item"),stack=Class.forName("net.minecraft.item.ItemStack");
            for(int index=0;index<3;index++){
                String name=index==0?"beef":index==1?"coal":"water_bucket";int count=index==1?16:1;
                Object registered=method(Class.forName("cpw.mods.fml.common.registry.GameRegistry"),new Class<?>[]{String.class,String.class},"findItem").invoke(null,"minecraft",name);
                if(!item.isInstance(registered)){throw failure("GT初始资源注册缺失");}
                result[index]=stack.getConstructor(item,int.class,int.class).newInstance(registered,count,0);
                Raw guard=new Raw(result[index]);
                if(guard.item!=registered||guard.referant!=registered||guard.count!=count||guard.damage!=0||!("minecraft:"+name).equals(guard.name)){throw failure("初始物品完整身份不符");}
            }
            Class<?> list=Class.forName("gregtech.api.enums.ItemList");
            for(int index=3;index<5;index++){
                Object registered=list.getField(index==3?"Machine_Bronze_Furnace":"Machine_Bronze_Boiler").get(null);
                result[index]=list.getMethod("get",long.class,Object[].class).invoke(registered,1L,new Object[0]);
                Raw guard=new Raw(result[index]);
                if(guard.item.getClass()!=Class.forName("gregtech.common.blocks.ItemMachines")||guard.count!=1||guard.damage!=(index==3?103:100)
                        ||guard.item!=guard.referant){throw failure("GT原生机器物品不是精确103/100");}
            }
            originals=result.clone();resourceGuards=new Raw[5];for(int i=0;i<5;i++){resourceGuards[i]=new Raw(result[i]);}return result;
        }
        @Override public boolean place(Object player,Object world,Point point,Object[] supplies)throws ReflectiveOperationException {
            if(point.kind==Kind.CHEST){return safe.place(world,point.x,point.y,point.z);}
            Object stack=supplies[point.kind==Kind.FURNACE?3:4],item=field(stack,"item","field_151002_e");
            boolean placed=Boolean.TRUE.equals(method(item.getClass(),new Class<?>[]{Class.forName("net.minecraft.item.ItemStack"),Class.forName("net.minecraft.entity.player.EntityPlayer"),
                    Class.forName("net.minecraft.world.World"),int.class,int.class,int.class,int.class,float.class,float.class,float.class,int.class},"placeBlockAt")
                    .invoke(item,stack,player,world,point.x,point.y,point.z,1,0.5F,0.5F,0.5F,0));
            if(!placed){return false;}
            Object tile=tile(world,point);Class<?> direction=Class.forName("net.minecraftforge.common.util.ForgeDirection");Object north=direction.getField("NORTH").get(null);
            if(point.kind==Kind.FURNACE){
                Object meta=field(tile,"mMetaTileEntity");
                if(!Boolean.TRUE.equals(method(meta.getClass(),new Class<?>[]{direction},"setMainFacing").invoke(meta,north))){throw failure("原生主面设置未确认");}
                method(tile.getClass(),new Class<?>[]{direction},"setFrontFacing").invoke(tile,direction.getField("SOUTH").get(null));
            }else{method(tile.getClass(),new Class<?>[]{direction},"setFrontFacing").invoke(tile,north);}
            return true;
        }
        @Override public Object tile(Object world,Point point)throws ReflectiveOperationException {
            if(!safe.exists(world,point.x,point.y,point.z)){return null;}
            Object tile=method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getTileEntity","func_147438_o").invoke(world,point.x,point.y,point.z);
            Class<?> type=Class.forName(point.kind==Kind.CHEST?"net.minecraft.tileentity.TileEntityChest":"gregtech.api.metatileentity.BaseMetaTileEntity");
            if(tile==null||tile.getClass()!=type||field(tile,"worldObj","field_145850_b")!=world||number(field(tile,"xCoord","field_145851_c"))!=point.x
                    ||number(field(tile,"yCoord","field_145848_d"))!=point.y||number(field(tile,"zCoord","field_145849_e"))!=point.z){throw failure("GT设施不是原坐标精确实体");}
            Object meta=null;
            if(point.kind!=Kind.CHEST){
                meta=field(tile,"mMetaTileEntity");
                if(meta==null||meta.getClass()!=Class.forName(point.kind==Kind.FURNACE?"gregtech.common.tileentities.machines.steam.MTESteamFurnaceBronze":"gregtech.common.tileentities.boilers.MTEBoilerBronze")
                        ||number(field(tile,"mID"))!=(point.kind==Kind.FURNACE?103:100)||field(meta,"mBaseMetaTileEntity")!=tile
                        ||!Boolean.TRUE.equals(field(tile,"mMetaTileEntityValid"))||Boolean.TRUE.equals(field(tile,"isDead"))){throw failure("GT设施meta或生命周期未认证");}
                if(!ownerName.equals(field(tile,"mOwnerName"))||!ownerUuid.equals(field(tile,"mOwnerUuid"))){throw failure("原生放置未设置同一玩家owner");}
                Object[] covers=(Object[])field(tile,"covers");
                if(covers.length!=6||number(field(tile,"validCoversMask"))!=0){throw failure("新GT设施已有cover");}for(Object cover:covers){if(cover!=noCover){throw failure("新GT设施cover不是原空cover");}}
                int index=point.kind.ordinal();if(expectedCovers[index]==null){expectedCovers[index]=covers;}
                if(expectedCovers[index]!=covers){throw failure("新GT设施cover数组改变");}
            }
            int index=point.kind.ordinal();Object[] array=(Object[])field(point.kind==Kind.CHEST?tile:meta,point.kind==Kind.CHEST?"chestContents":"mInventory",point.kind==Kind.CHEST?"field_145985_p":"mInventory");
            if(expectedTiles[index]==null){expectedTiles[index]=tile;expectedMetas[index]=meta;expectedArrays[index]=array;}
            if(expectedTiles[index]!=tile||expectedMetas[index]!=meta||expectedArrays[index]!=array){throw failure("初始设施meta/原数组引用改变");}
            return tile;
        }
        @Override public void verify(Object[] tiles,Object[] supplies,int seeded)throws ReflectiveOperationException {
            if(originals==null||supplies==null||supplies.length!=5){throw failure("初始资源证据缺失");}
            for(int i=0;i<5;i++){if(supplies[i]!=originals[i]||!resourceGuards[i].unchanged()){throw failure("初始资源原栈/注册委托改变");}}
            for(int i=0;i<3;i++){
                if(tiles[i]==null){continue;}if(tiles[i]!=expectedTiles[i]){throw failure("初始设施引用不同");}
                Object actualMeta=i==0?null:field(tiles[i],"mMetaTileEntity");
                if(i>0&&(actualMeta!=expectedMetas[i]||field(actualMeta,"mBaseMetaTileEntity")!=tiles[i]
                        ||number(field(tiles[i],"mID"))!=(i==1?103:100)||!Boolean.TRUE.equals(field(tiles[i],"mMetaTileEntityValid"))
                        ||Boolean.TRUE.equals(field(tiles[i],"isDead")))){throw failure("库存读回后GT原meta或生命周期改变");}
                if(field(i==0?tiles[i]:actualMeta,i==0?"chestContents":"mInventory",i==0?"field_145985_p":"mInventory")!=expectedArrays[i]){
                    throw failure("写前原始库存数组改变");
                }
                Object[] array=(Object[])expectedArrays[i];int size=i==0?27:i==1?8:4;
                if(i==0?array.length!=27&&array.length!=36:array.length!=size){throw failure("设施完整原槽数组布局不符");}
                for(int slot=0;slot<array.length;slot++){
                    Object expected=i==0&&slot==0&&seeded>=1?supplies[0]:i==2&&slot==0&&seeded>=2?supplies[2]:i==2&&slot==2&&seeded>=3?supplies[1]:null;
                    if(array[slot]!=expected){throw failure("设施完整库存不符，不造料补料");}
                }
                if(i>0){
                    Class<?> direction=Class.forName("net.minecraftforge.common.util.ForgeDirection");
                    Object[] covers=(Object[])field(tiles[i],"covers");
                    if(covers!=expectedCovers[i]||covers.length!=6||number(field(tiles[i],"validCoversMask"))!=0
                            ||!ownerName.equals(field(tiles[i],"mOwnerName"))||!ownerUuid.equals(field(tiles[i],"mOwnerUuid"))){throw failure("写前GT原owner或cover改变");}
                    for(Object cover:covers){if(cover!=noCover){throw failure("写前GT有非空cover");}}
                    if(field(tiles[i],"mFacing")!=direction.getField(i==1?"SOUTH":"NORTH").get(null)
                            ||i==1&&field(expectedMetas[i],"mMainFacing")!=direction.getField("NORTH").get(null)){throw failure("GT原生两朝向已改变");}
                }
            }
        }
        @Override public void seed(Object[] tiles,Object[] supplies,int stage)throws ReflectiveOperationException {
            verify(tiles,supplies,stage);Object target=stage==0?tiles[0]:tiles[2];int slot=stage==2?2:0;
            Object resource=supplies[stage==0?0:stage==1?2:1];
            method(target.getClass(),new Class<?>[]{int.class,Class.forName("net.minecraft.item.ItemStack")},"setInventorySlotContents","func_70299_a").invoke(target,slot,resource);
            method(target.getClass(),new Class<?>[0],"markDirty","func_70296_d").invoke(target);
        }
    }
    private static double number(Object value)throws ReflectiveOperationException {if(!(value instanceof Number)){throw failure("原生字段不是数值");}return ((Number)value).doubleValue();}
    private static Object field(Object owner,String...names)throws ReflectiveOperationException{return findField(owner.getClass(),names).get(owner);}
    private static Field findField(Class<?> owner,String...names)throws ReflectiveOperationException {
        for(;owner!=null;owner=owner.getSuperclass()){for(String name:names){try{Field result=owner.getDeclaredField(name);result.setAccessible(true);return result;}catch(NoSuchFieldException absent){/* 精确MCP/SRG别名。 */}}}
        throw failure("GT设施原生字段缺失");
    }
    private static Method method(Class<?> owner,Class<?>[] parameters,String...names)throws ReflectiveOperationException {
        for(String name:names){try{return owner.getMethod(name,parameters);}catch(NoSuchMethodException absent){/* 精确MCP/SRG别名。 */}}throw failure("GT设施原生方法缺失");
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
