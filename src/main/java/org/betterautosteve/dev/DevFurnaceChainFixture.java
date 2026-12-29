package org.betterautosteve.dev;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 只准备独立双目标原料和设施；不投料、加工或创建任务。 */
public final class DevFurnaceChainFixture {
    private final Access access;
    private boolean attempted;
    private long started;
    public DevFurnaceChainFixture(){this(new ReflectiveAccess());}
    DevFurnaceChainFixture(Access access){if(access==null){throw new IllegalArgumentException("缺少双目标设施接口");}this.access=access;}
    public synchronized Map<String,Object> prepare(Object player,String key)throws ReflectiveOperationException {
        if(attempted){throw failure("双目标设施已尝试，不重建、不补料");}
        attempted=true;started=access.nanoTime();
        if(player==null||key==null||key.isEmpty()){throw failure("缺少真实玩家或世界身份");}
        Context initial=snapshot(access.context(player));require(initial,initial);
        Object[] materials=access.materials();
        if(materials==null||materials.length!=3||materials[0]==null||materials[1]==null||materials[2]==null){throw failure("固定两原料及独立燃料缺失");}
        List<Endpoint> points=new ArrayList<Endpoint>();
        int baseX=(int)Math.floor(initial.pose[0]),y=(int)Math.floor(initial.pose[1]),baseZ=(int)Math.floor(initial.pose[2]);
        for(int dx=-3;dx<=3&&points.size()<2;dx++){
            for(int dz=-3;dz<=3&&points.size()<2;dz++){
                budget();int x=baseX+dx,z=baseZ+dz;
                if(y<1||y>254||dx==0&&dz==0||edge(x)||edge(z)||distance(initial.pose,x,y,z)>12.25){continue;}
                Endpoint point=Endpoint.block(key,initial.dimension,x,y,z,points.isEmpty()?NearbyInventoryAdapter.CHEST:FurnaceReader.ADAPTER,1,0,-1);
                if(access.safe(initial.world,point,points.isEmpty())){points.add(point);}
            }
        }
        if(points.size()!=2){throw failure("触及范围缺少两处安全已加载空气位，不清障");}
        Object[] created=new Object[2];
        for(int index=0;index<2;index++){
            Endpoint point=points.get(index);boolean chest=index==0;
            access.verify(created[0],null,materials,0);
            if(!access.safe(initial.world,point,chest)){throw failure("首写前安全空气位改变，不改现场");}
            require(initial,snapshot(access.context(player)));
            if(index==1&&access.tile(initial.world,points.get(0),true)!=created[0]){throw failure("原新箱实体改变，不放第二设施");}
            require(initial,snapshot(access.context(player)));budget();
            if(!access.place(initial.world,point,chest)){throw failure("设施放置结果未确认，保留部分现场");}
            created[index]=access.tile(initial.world,point,chest);
            if(created[index]==null){throw failure("新放设施的精确原实体未知");}
            require(initial,snapshot(access.context(player)));budget();
        }
        Object chest=created[0],furnace=created[1];
        if(chest==null||furnace==null){throw failure("新设施精确原实体未知，不种料");}
        for(int stage=0;stage<3;stage++){
            references(initial,points,chest,furnace);
            access.verify(chest,furnace,materials,stage);
            require(initial,snapshot(access.context(player)));
            references(initial,points,chest,furnace);
            // 生产context只直读服务端玩家字段；所有可能回调的库存/实体查询结束后才作最后身份终检。
            require(initial,snapshot(access.context(player)));budget();
            access.seed(chest,furnace,materials,stage);
            access.verify(chest,furnace,materials,stage+1);
            require(initial,snapshot(access.context(player)));budget();
        }
        references(initial,points,chest,furnace);access.verify(chest,furnace,materials,3);
        require(initial,snapshot(access.context(player)));budget();
        Map<String,Object> result=new LinkedHashMap<String,Object>();
        result.put("testFixture",true);result.put("furnaceChainFixture",true);result.put("executable",false);
        result.put("chest",points.get(0).toData());result.put("station",points.get(1).toData());
        result.put("presetMaterials",Arrays.asList("minecraft:porkchop=1","minecraft:chicken=1"));
        result.put("independentPresetFuel","minecraft:coal=1");result.put("inputEmpty",true);result.put("outputEmpty",true);
        result.put("observedOn","server-thread");return Collections.unmodifiableMap(result);
    }
    private void references(Context context,List<Endpoint> points,Object chest,Object furnace)throws ReflectiveOperationException {
        if(access.tile(context.world,points.get(0),true)!=chest||access.tile(context.world,points.get(1),false)!=furnace){throw failure("设施原实体改变");}
    }
    private void budget()throws ReflectiveOperationException {if(access.nanoTime()-started>500000000L){throw failure("设施合作预算耗尽，不继续写入");}}
    private static Context snapshot(Context context)throws ReflectiveOperationException {
        if(context==null||context.pose==null||context.pose.length!=5){throw failure("完整脚位和视角缺失");}
        double[] pose=context.pose.clone();for(double value:pose){if(!Double.isFinite(value)||Math.abs(value)>29999996){throw failure("玩家位置或视角无效");}}
        return new Context(context.world,context.dimension,pose,context.remote);
    }
    private static void require(Context expected,Context current)throws ReflectiveOperationException {
        if(expected.world==null||current.world!=expected.world||current.remote||expected.remote
                ||current.dimension!=expected.dimension||!Arrays.equals(current.pose,expected.pose)){throw failure("玩家世界、维度、脚位或视角改变");}
    }
    private static boolean edge(int coordinate){int local=Math.floorMod(coordinate,16);return local==0||local==15;}
    private static double distance(double[] pose,int x,int y,int z){double dx=x+0.5-pose[0],dy=y+0.5-pose[1],dz=z+0.5-pose[2];return dx*dx+dy*dy+dz*dz;}
    private static ReflectiveOperationException failure(String reason){return new ReflectiveOperationException(reason);}
    static final class Context {
        final Object world;
        final int dimension;
        final double[] pose;
        final boolean remote;
        Context(Object world,int dimension,double[] pose,boolean remote){this.world=world;this.dimension=dimension;this.pose=pose;this.remote=remote;}
    }
    interface Access {
        default long nanoTime(){return System.nanoTime();}
        Context context(Object player)throws ReflectiveOperationException;
        boolean safe(Object world,Endpoint point,boolean chest)throws ReflectiveOperationException;
        boolean place(Object world,Endpoint point,boolean chest)throws ReflectiveOperationException;
        Object tile(Object world,Endpoint point,boolean chest)throws ReflectiveOperationException;
        Object[] materials()throws ReflectiveOperationException;
        void verify(Object chest,Object furnace,Object[] materials,int seeded)throws ReflectiveOperationException;
        void seed(Object chest,Object furnace,Object[] materials,int stage)throws ReflectiveOperationException;
    }
    private static final class ReflectiveAccess implements Access {
        private static final String[] NAMES={"porkchop","chicken","coal"};
        private final DevChestFixture.ReflectiveAccess safe=new DevChestFixture.ReflectiveAccess();
        private Object[] originalMaterials;
        private Raw[] materialGuards;
        private Object expectedChest,expectedFurnace,expectedBoxArray,expectedMachineArray;
        @Override public Context context(Object player)throws ReflectiveOperationException {
            Object world=safe.world(player);
            return new Context(world,safe.dimension(world),new double[]{number(field(player,"posX","field_70165_t")),
                    number(field(player,"posY","field_70163_u")),number(field(player,"posZ","field_70161_v")),
                    number(field(player,"rotationYaw","field_70177_z")),number(field(player,"rotationPitch","field_70125_A"))},safe.remote(world));
        }
        @Override public boolean safe(Object world,Endpoint point,boolean chest)throws ReflectiveOperationException {
            if(!safe.exists(world,point.x,point.y,point.z)||!safe.exists(world,point.x,point.y+1,point.z)
                    ||!safe.exists(world,point.x,point.y-1,point.z)){return false;}
            if(chest){for(int[] offset:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}){
                if(!safe.exists(world,point.x+offset[0],point.y,point.z+offset[1])||safe.chest(world,point.x+offset[0],point.y,point.z+offset[1])){return false;}
            }}
            return safe.air(world,point.x,point.y,point.z)&&safe.air(world,point.x,point.y+1,point.z)
                    &&safe.support(world,point.x,point.y-1,point.z)&&safe.entityFree(world,point.x,point.y,point.z);
        }
        @Override public boolean place(Object world,Endpoint point,boolean chest)throws ReflectiveOperationException {
            if(chest){return safe.place(world,point.x,point.y,point.z);}
            Object block=staticField(Class.forName("net.minecraft.init.Blocks"),"furnace","field_150460_al");
            return Boolean.TRUE.equals(method(world.getClass(),new Class<?>[]{int.class,int.class,int.class,Class.forName("net.minecraft.block.Block"),int.class,int.class},"setBlock","func_147465_d")
                    .invoke(world,point.x,point.y,point.z,block,0,3));
        }
        @Override public Object tile(Object world,Endpoint point,boolean chest)throws ReflectiveOperationException {
            if(!safe.exists(world,point.x,point.y,point.z)){return null;}
            Object block=method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getBlock","func_147439_a").invoke(world,point.x,point.y,point.z);
            if(block!=staticField(Class.forName("net.minecraft.init.Blocks"),chest?"chest":"furnace",chest?"field_150486_ae":"field_150460_al")){return null;}
            Object tile=method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getTileEntity","func_147438_o").invoke(world,point.x,point.y,point.z);
            Class<?> expected=Class.forName(chest?"net.minecraft.tileentity.TileEntityChest":"net.minecraft.tileentity.TileEntityFurnace");
            if(tile==null||tile.getClass()!=expected||field(tile,"worldObj","field_145850_b")!=world
                    ||!Integer.valueOf(point.x).equals(field(tile,"xCoord","field_145851_c"))
                    ||!Integer.valueOf(point.y).equals(field(tile,"yCoord","field_145848_d"))
                    ||!Integer.valueOf(point.z).equals(field(tile,"zCoord","field_145849_e"))){return null;}
            if(chest){for(int[] offset:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}){
                if(!safe.exists(world,point.x+offset[0],point.y,point.z+offset[1])||safe.chest(world,point.x+offset[0],point.y,point.z+offset[1])){return null;}
            }}
            Object[] array=slots(tile,chest);
            if(chest){
                if(expectedChest==null){expectedChest=tile;expectedBoxArray=array;}
                if(expectedChest!=tile||expectedBoxArray!=array){throw failure("原箱实体或槽数组替换");}
            }else{
                if(expectedFurnace==null){expectedFurnace=tile;expectedMachineArray=array;}
                if(expectedFurnace!=tile||expectedMachineArray!=array){throw failure("原炉实体或槽数组替换");}
            }
            return tile;
        }
        @Override public Object[] materials()throws ReflectiveOperationException {
            Class<?> item=Class.forName("net.minecraft.item.Item"),stack=Class.forName("net.minecraft.item.ItemStack");
            originalMaterials=new Object[3];materialGuards=new Raw[3];
            for(int index=0;index<3;index++){
                Object registered=Class.forName("cpw.mods.fml.common.registry.GameRegistry").getMethod("findItem",String.class,String.class).invoke(null,"minecraft",NAMES[index]);
                if(registered==null||!item.isInstance(registered)){throw failure("固定原料或独立燃料注册缺失");}
                Object created=stack.getConstructor(item,int.class,int.class).newInstance(registered,1,0);
                Raw guard=new Raw(created);
                if(guard.item!=registered||guard.referant!=registered||guard.count!=1||guard.damage!=0||!("minecraft:"+NAMES[index]).equals(guard.name)){
                    throw failure("原生固定物品栈身份不符");
                }
                originalMaterials[index]=created;materialGuards[index]=guard;
            }
            return originalMaterials.clone();
        }
        @Override public void verify(Object chest,Object furnace,Object[] materials,int seeded)throws ReflectiveOperationException {
            if(materials==null||materials.length!=3||originalMaterials==null){throw failure("原料证据缺失");}
            for(int index=0;index<3;index++){
                if(materials[index]!=originalMaterials[index]||!materialGuards[index].unchanged()){throw failure("原料原始字段或注册委托变化");}
            }
            if(chest!=null){
                Object[] box=slots(chest,true);
                if(chest!=expectedChest||box!=expectedBoxArray){throw failure("箱原实体或完整槽数组改变");}
                for(int index=0;index<box.length;index++){
                    Object expected=index==0&&seeded>=1?materials[0]:index==1&&seeded>=2?materials[1]:null;
                    if(box[index]!=expected){throw failure("箱完整库存不符，不覆盖或补料");}
                }
            }
            if(furnace!=null){
                Object[] machine=slots(furnace,false);
                if(furnace!=expectedFurnace||machine!=expectedMachineArray){throw failure("炉原实体或完整槽数组改变");}
                if(machine[0]!=null||machine[2]!=null||machine[1]!=(seeded==3?materials[2]:null)){throw failure("炉完整库存不符，不投料或造产物");}
            }
        }
        @Override public void seed(Object chest,Object furnace,Object[] materials,int stage)throws ReflectiveOperationException {
            verify(chest,furnace,materials,stage);
            Object target=stage<2?chest:furnace;int slot=stage<2?stage:1;
            method(target.getClass(),new Class<?>[]{int.class,Class.forName("net.minecraft.item.ItemStack")},"setInventorySlotContents","func_70299_a")
                    .invoke(target,slot,materials[stage]);
            method(target.getClass(),new Class<?>[0],"markDirty","func_70296_d").invoke(target);
        }
        private static Object[] slots(Object tile,boolean chest)throws ReflectiveOperationException {
            Class<?> type=Class.forName("net.minecraft.item.ItemStack");
            Object raw=field(tile,chest?"chestContents":"furnaceItemStacks",chest?"field_145985_p":"field_145957_n");
            if(raw==null||raw.getClass()!=java.lang.reflect.Array.newInstance(type,0).getClass()){throw failure("原生完整槽数组类型未知");}
            Object[] array=(Object[])raw;
            if(chest?array.length!=27&&array.length!=36:array.length!=3){throw failure("原生完整槽数组布局未知");}
            for(int index=27;index<array.length;index++){if(array[index]!=null){throw failure("新箱不可见尾槽非空");}}
            return array;
        }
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
    private static double number(Object value)throws ReflectiveOperationException {if(!(value instanceof Number)){throw failure("原生位置字段不是数值");}return ((Number)value).doubleValue();}
    private static Object field(Object owner,String...names)throws ReflectiveOperationException {return findField(owner.getClass(),names).get(owner);}
    private static Object staticField(Class<?> type,String...names)throws ReflectiveOperationException {return findField(type,names).get(null);}
    private static Field findField(Class<?> type,String...names)throws ReflectiveOperationException {
        for(;type!=null;type=type.getSuperclass()){for(String name:names){try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field;}
            catch(NoSuchFieldException absent){/* 只查精确MCP/SRG别名。 */}}}throw failure("原生设施字段缺失");
    }
    private static Method method(Class<?> type,Class<?>[] parameters,String...names)throws ReflectiveOperationException {
        for(String name:names){try{return type.getMethod(name,parameters);}catch(NoSuchMethodException absent){/* 只查精确MCP/SRG别名。 */}}
        throw failure("原生设施方法缺失");
    }
}
