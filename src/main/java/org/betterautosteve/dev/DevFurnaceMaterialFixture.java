package org.betterautosteve.dev;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 独立设施燃料与材料夹具，不执行投料或加工。 */
public final class DevFurnaceMaterialFixture {
    private static final int[][] NEIGHBORS={{1,0},{-1,0},{0,1},{0,-1}};
    private static final String BEEF="14:minecraft:beef:0:null",COAL="14:minecraft:coal:0:null";
    private final Access access;
    private boolean attempted;
    private long started;
    private WeakReference<Thread> owner=new WeakReference<Thread>(null);
    private WeakReference<Object> boundPlayer=new WeakReference<Object>(null),boundWorld=new WeakReference<Object>(null),
            boundChest=new WeakReference<Object>(null),boundFurnace=new WeakReference<Object>(null);
    private Endpoint chestStation,furnaceStation;
    public DevFurnaceMaterialFixture(){this(new ReflectiveAccess());}
    DevFurnaceMaterialFixture(Access access){if(access==null){throw new IllegalArgumentException("缺少设施材料接口");}this.access=access;}
    public synchronized Map<String,Object> prepare(Object player,String key)throws ReflectiveOperationException {
        if(attempted){throw failure("设施材料准备已经尝试，不重建、不补料");}
        attempted=true;started=access.nanoTime();owner=new WeakReference<Thread>(Thread.currentThread());
        if(player==null||key==null||key.isEmpty()){throw failure("缺少服务端玩家或世界身份");}
        Object world=read(()->access.world(player));
        if(world==null||read(()->access.remote(world))){throw failure("设施准备只允许服务端世界");}
        int dimension=read(()->access.dimension(world));double[] position=position(player);
        int baseX=(int)Math.floor(position[0]),y=(int)Math.floor(position[1]),baseZ=(int)Math.floor(position[2]);
        if(y<1||y>254){throw failure("设施高度不支持");}
        // 原料和独立设施燃料均固定1件；原生活跃配方和燃料查询通过后才选位放置。
        Object[] materials=read(()->access.materials());int fuelTime=read(()->access.fuelTime());
        if(materials==null||materials.length!=2||materials[0]==null||materials[1]==null||fuelTime<=0){throw failure("原生配方或独立燃料尚未确认");}
        List<Endpoint> selected=new ArrayList<Endpoint>();
        for(int dx=-3;dx<=3&&selected.size()<2;dx++){
            for(int dz=-3;dz<=3&&selected.size()<2;dz++){
                budget();int x=baseX+dx,z=baseZ+dz;
                if((dx==0&&dz==0)||edge(x)||edge(z)||distance(position,x,y,z)>12.25){continue;}
                if(safe(world,x,y,z,selected.isEmpty())){
                    selected.add(Endpoint.block(key,dimension,x,y,z,selected.isEmpty()?NearbyInventoryAdapter.CHEST:FurnaceReader.ADAPTER,1,0,-1));
                }
            }
        }
        if(selected.size()!=2){throw failure("触及范围没有两处安全已加载空气位，不清障不重试");}
        for(int index=0;index<2;index++){
            Endpoint point=selected.get(index);final boolean machine=index==1;
            // 最后safe可能进入模组回调；其后只读真实字段复核上下文，避免晚换世界后首写。
            if(!safe(world,point.x,point.y,point.z,!machine)){throw failure("设施位置变化，不补建");}
            context(player,world,dimension,position);budget();
            if(!access.place(world,point,machine)){throw failure("原生放置未确认，保留部分现场");}budget();
        }
        Endpoint boxPoint=selected.get(0),machinePoint=selected.get(1);
        Object chest=existing(world,boxPoint,false),furnace=existing(world,machinePoint,true);
        verifyState(read(()->access.state(chest,furnace)),0);
        for(int index=0;index<2;index++){
            // 每次setter之前完整复核两实体及所有30槽；未知部分失败永不补种。
            references(world,boxPoint,machinePoint,chest,furnace);context(player,world,dimension,position);
            verifyState(read(()->access.state(chest,furnace)),index);budget();
            access.seed(index==0?chest:furnace,index==0?0:1,materials[index]);budget();
        }
        references(world,boxPoint,machinePoint,chest,furnace);context(player,world,dimension,position);
        Map<String,Object> state=read(()->access.state(chest,furnace));verifyState(state,2);budget();
        boundPlayer=new WeakReference<Object>(player);boundWorld=new WeakReference<Object>(world);
        boundChest=new WeakReference<Object>(chest);boundFurnace=new WeakReference<Object>(furnace);
        chestStation=boxPoint;furnaceStation=machinePoint;
        return data("testFixture",true,"furnaceMaterialFixture",true,"executable",false,"chest",boxPoint.toData(),
                "station",machinePoint.toData(),"independentState",state,"nativeFuelBurnTime",fuelTime,
                "independentPresetFuel",data("registryName","minecraft:coal","count",1,"treeMaterial",false),"observedOn","server-thread");
    }
    public synchronized Map<String,Object> observe(Object player,String key)throws ReflectiveOperationException {
        Object world=boundWorld.get(),chest=boundChest.get(),furnace=boundFurnace.get();
        if(chestStation==null||player==null||player!=boundPlayer.get()||Thread.currentThread()!=owner.get()
                ||world==null||chest==null||furnace==null||!chestStation.worldKey.equals(key)){throw failure("设施未绑定或会话、线程、玩家、世界身份改变");}
        started=access.nanoTime();double[] position=position(player);
        if(distance(position,chestStation.x,chestStation.y,chestStation.z)>12.25
                ||distance(position,furnaceStation.x,furnaceStation.y,furnaceStation.z)>12.25){throw failure("设施不在真实触及距离内");}
        references(world,chestStation,furnaceStation,chest,furnace);context(player,world,chestStation.dimension,position);
        Map<String,Object> before=read(()->access.state(chest,furnace));verifyState(before,2);
        Map<String,Object> observation=pureMap(read(()->access.capture(player,key,furnaceStation)),0,new int[]{0});
        references(world,chestStation,furnaceStation,chest,furnace);context(player,world,chestStation.dimension,position);
        Map<String,Object> after=read(()->access.state(chest,furnace));verifyState(after,2);
        if(!before.equals(after)){throw failure("Reader观察期间设施库存或计时改变，未发布");}budget();
        return data("testFixture",true,"furnaceMaterialFixture",true,"executable",false,"chest",chestStation.toData(),
                "station",furnaceStation.toData(),"independentBefore",before,"independentAfter",after,
                "observation",observation,"observedOn","server-thread");
    }
    private void context(Object player,Object world,int dimension,double[] position)throws ReflectiveOperationException {
        if(read(()->access.world(player))!=world||read(()->access.dimension(world))!=dimension
                ||read(()->access.remote(world))||!Arrays.equals(position,position(player))){throw failure("真实玩家、世界或维度改变，未授权下一写");}
    }
    private void references(Object world,Endpoint box,Endpoint machine,Object chest,Object furnace)throws ReflectiveOperationException {
        if(existing(world,box,false)!=chest||existing(world,machine,true)!=furnace){throw failure("设施原物理实体改变");}
    }
    private Object existing(Object world,Endpoint point,boolean furnace)throws ReflectiveOperationException {
        if(!read(()->access.exists(world,point.x,point.y,point.z))){throw failure("设施位置未加载");}
        if(!furnace){neighbors(world,point.x,point.y,point.z);}
        Object result=read(()->access.tile(world,point,furnace));if(result==null){throw failure("设施精确实体或槽布局未确认");}return result;
    }
    private boolean safe(Object world,int x,int y,int z,boolean chest)throws ReflectiveOperationException {
        if(!read(()->access.exists(world,x,y,z))||!read(()->access.exists(world,x,y+1,z))||!read(()->access.exists(world,x,y-1,z))){return false;}
        if(chest&&!neighborSafe(world,x,y,z)){return false;}
        return read(()->access.air(world,x,y,z))&&read(()->access.air(world,x,y+1,z))
                &&read(()->access.support(world,x,y-1,z))&&read(()->access.entityFree(world,x,y,z));
    }
    private boolean neighborSafe(Object world,int x,int y,int z)throws ReflectiveOperationException {
        for(int[] offset:NEIGHBORS){if(!read(()->access.exists(world,x+offset[0],y,z+offset[1]))){return false;}}
        for(int[] offset:NEIGHBORS){if(read(()->access.chest(world,x+offset[0],y,z+offset[1]))){return false;}}return true;
    }
    private void neighbors(Object world,int x,int y,int z)throws ReflectiveOperationException {
        if(!neighborSafe(world,x,y,z)){throw failure("单箱邻位未知或有邻箱");}
    }
    private double[] position(Object player)throws ReflectiveOperationException {
        double[] result=read(()->access.position(player));
        if(result==null||result.length!=3){throw failure("真实脚位置缺失");}result=result.clone();
        for(double value:result){if(Double.isNaN(value)||Double.isInfinite(value)||Math.abs(value)>29999996){throw failure("真实脚位置无效");}}return result;
    }
    private static void verifyState(Map<String,Object> state,int stage)throws ReflectiveOperationException {
        if(state==null||!Integer.valueOf(0).equals(state.get("burnTime"))||!Integer.valueOf(0).equals(state.get("currentItemBurnTime"))
                ||!Integer.valueOf(0).equals(state.get("cookTime"))){throw failure("原生计时不是零，不修改现场");}
        verifySlots(state.get("chestSlots"),27,stage>=1?0:-1,BEEF);
        verifySlots(state.get("furnaceSlots"),3,stage>=2?1:-1,COAL);
    }
    private static void verifySlots(Object value,int size,int occupied,String identity)throws ReflectiveOperationException {
        if(!(value instanceof List<?>)||((List<?>)value).size()!=size){throw failure("完整库存槽布局未确认");}
        for(int index=0;index<size;index++){
            Object raw=((List<?>)value).get(index);if(!(raw instanceof Map<?,?>)){throw failure("独立槽事实缺失");}
            Map<?,?> slot=(Map<?,?>)raw;boolean present=index==occupied;
            if(!Integer.valueOf(present?1:0).equals(slot.get("count"))||(present?!identity.equals(slot.get("identity")):slot.get("identity")!=null)){
                throw failure("固定材料、独立燃料或空槽不符，不覆盖不补做");
            }
        }
    }
    private interface Read<T>{T get()throws ReflectiveOperationException;}
    private <T>T read(Read<T> operation)throws ReflectiveOperationException {budget();T result=operation.get();budget();return result;}
    private void budget()throws ReflectiveOperationException {if(access.nanoTime()-started>50000000L){throw failure("设施辅助合作预算耗尽，不派新操作");}}
    private static double distance(double[] p,int x,int y,int z){double dx=x+0.5-p[0],dy=y+0.5-p[1],dz=z+0.5-p[2];return dx*dx+dy*dy+dz*dz;}
    private static boolean edge(int value){int local=Math.floorMod(value,16);return local==0||local==15;}
    private static Map<String,Object> data(Object...pairs){Map<String,Object> result=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2){result.put((String)pairs[i],pairs[i+1]);}return Collections.unmodifiableMap(result);}
    private static Map<String,Object> pureMap(Map<?,?> raw,int depth,int[] count)throws ReflectiveOperationException {
        if(raw==null||depth>12||++count[0]>2048){throw failure("Reader结果规模无效");}Map<String,Object> result=new LinkedHashMap<String,Object>();
        for(Map.Entry<?,?> entry:raw.entrySet()){
            if(!(entry.getKey() instanceof String)){throw failure("Reader键不是字符串");}result.put((String)entry.getKey(),pure(entry.getValue(),depth+1,count));
        }return Collections.unmodifiableMap(result);
    }
    private static Object pure(Object raw,int depth,int[] count)throws ReflectiveOperationException {
        if(depth>12||++count[0]>2048){throw failure("Reader结果规模无效");}
        if(raw==null||raw instanceof String||raw instanceof Boolean||raw instanceof Integer||raw instanceof Long){return raw;}
        if(raw instanceof Map<?,?>){return pureMap((Map<?,?>)raw,depth,count);}
        if(raw instanceof List<?>){List<Object> result=new ArrayList<Object>();for(Object child:(List<?>)raw){result.add(pure(child,depth+1,count));}return Collections.unmodifiableList(result);}
        throw failure("Reader结果含非纯数据");
    }
    private static ReflectiveOperationException failure(String reason){return new ReflectiveOperationException(reason);}
    interface Access {
        default long nanoTime(){return System.nanoTime();}
        Object world(Object player)throws ReflectiveOperationException;
        boolean remote(Object world)throws ReflectiveOperationException;
        int dimension(Object world)throws ReflectiveOperationException;
        double[] position(Object player)throws ReflectiveOperationException;
        boolean exists(Object world,int x,int y,int z)throws ReflectiveOperationException;
        boolean air(Object world,int x,int y,int z)throws ReflectiveOperationException;
        boolean support(Object world,int x,int y,int z)throws ReflectiveOperationException;
        boolean entityFree(Object world,int x,int y,int z)throws ReflectiveOperationException;
        boolean chest(Object world,int x,int y,int z)throws ReflectiveOperationException;
        boolean place(Object world,Endpoint station,boolean furnace)throws ReflectiveOperationException;
        Object tile(Object world,Endpoint station,boolean furnace)throws ReflectiveOperationException;
        Object[] materials()throws ReflectiveOperationException;
        int fuelTime()throws ReflectiveOperationException;
        Map<String,Object> state(Object chest,Object furnace)throws ReflectiveOperationException;
        void seed(Object inventory,int slot,Object stack)throws ReflectiveOperationException;
        Map<String,Object> capture(Object player,String key,Endpoint station)throws ReflectiveOperationException;
    }
    private static final class ReflectiveAccess implements Access {
        private final DevChestFixture.ReflectiveAccess safe=new DevChestFixture.ReflectiveAccess();
        private Object beef,coal,cooked;
        private int nativeFuelTime;
        private long queryStarted;
        @Override public Object world(Object player)throws ReflectiveOperationException{return safe.world(player);}
        @Override public boolean remote(Object world)throws ReflectiveOperationException{return safe.remote(world);}
        @Override public int dimension(Object world)throws ReflectiveOperationException{return safe.dimension(world);}
        @Override public double[] position(Object player)throws ReflectiveOperationException {
            return new double[]{((Number)field(player,"posX","field_70165_t")).doubleValue(),((Number)field(player,"posY","field_70163_u")).doubleValue(),((Number)field(player,"posZ","field_70161_v")).doubleValue()};
        }
        @Override public boolean exists(Object world,int x,int y,int z)throws ReflectiveOperationException{return safe.exists(world,x,y,z);}
        @Override public boolean air(Object world,int x,int y,int z)throws ReflectiveOperationException{return safe.air(world,x,y,z);}
        @Override public boolean support(Object world,int x,int y,int z)throws ReflectiveOperationException{return safe.support(world,x,y,z);}
        @Override public boolean entityFree(Object world,int x,int y,int z)throws ReflectiveOperationException{return safe.entityFree(world,x,y,z);}
        @Override public boolean chest(Object world,int x,int y,int z)throws ReflectiveOperationException{return safe.chest(world,x,y,z);}
        @Override public boolean place(Object world,Endpoint point,boolean furnace)throws ReflectiveOperationException {
            if(!furnace){return safe.place(world,point.x,point.y,point.z);}
            Object block=staticField(Class.forName("net.minecraft.init.Blocks"),"furnace","field_150460_al");
            return (Boolean)method(world.getClass(),new Class<?>[]{int.class,int.class,int.class,Class.forName("net.minecraft.block.Block"),int.class,int.class},"setBlock","func_147465_d").invoke(world,point.x,point.y,point.z,block,0,3);
        }
        @Override public Object tile(Object world,Endpoint point,boolean furnace)throws ReflectiveOperationException {
            Class<?> blocks=Class.forName("net.minecraft.init.Blocks");
            Object block=method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getBlock","func_147439_a").invoke(world,point.x,point.y,point.z);
            if(block!=staticField(blocks,furnace?"furnace":"chest",furnace?"field_150460_al":"field_150486_ae")){return null;}
            Object tile=method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getTileEntity","func_147438_o").invoke(world,point.x,point.y,point.z);
            Class<?> expected=Class.forName(furnace?"net.minecraft.tileentity.TileEntityFurnace":"net.minecraft.tileentity.TileEntityChest");
            if(tile==null||tile.getClass()!=expected||field(tile,"worldObj","field_145850_b")!=world
                    ||!Integer.valueOf(point.x).equals(field(tile,"xCoord","field_145851_c"))||!Integer.valueOf(point.y).equals(field(tile,"yCoord","field_145848_d"))
                    ||!Integer.valueOf(point.z).equals(field(tile,"zCoord","field_145849_e"))){return null;}
            if(!Integer.valueOf(furnace?3:27).equals(method(expected,new Class<?>[0],"getSizeInventory","func_70302_i_").invoke(tile))){return null;}
            nativeSlots(tile,furnace,Class.forName("net.minecraft.item.ItemStack"));return tile;
        }
        @Override public Object[] materials()throws ReflectiveOperationException {
            queryStarted=System.nanoTime();beef=registered("beef");coal=registered("coal");cooked=registered("cooked_beef");
            Object input=make(beef),fuel=make(coal);Raw inputGuard=new Raw(input),fuelGuard=new Raw(fuel);
            Object query=copy(input);Raw queryGuard=new Raw(query);step();
            Class<?> recipes=Class.forName("net.minecraft.item.crafting.FurnaceRecipes");
            Object registry=method(recipes,new Class<?>[0],"smelting","func_77602_a").invoke(null);step();
            if(registry==null||registry.getClass()!=recipes){throw failure("活跃配方表不是精确原生FurnaceRecipes");}
            Object result=method(recipes,new Class<?>[]{Class.forName("net.minecraft.item.ItemStack")},"getSmeltingResult","func_151395_a").invoke(registry,query);step();
            if(!queryGuard.unchanged()||!inputGuard.unchanged()||result==null){throw failure("原生配方查询修改参数或没有产物");}
            Raw shared=new Raw(result);Object resultCopy=copy(result);Raw actual=new Raw(resultCopy);
            if(!shared.unchanged()||!actual.is(cooked,1)||!shared.same(actual)){throw failure("当前真实炉配方不是生牛肉1到熟牛肉1");}
            Object fuelQuery=copy(fuel);Raw fuelQueryGuard=new Raw(fuelQuery);step();
            Object burn=method(Class.forName("net.minecraft.tileentity.TileEntityFurnace"),new Class<?>[]{Class.forName("net.minecraft.item.ItemStack")},"getItemBurnTime","func_145952_a").invoke(null,fuelQuery);step();
            if(!(burn instanceof Integer)||(Integer)burn<=0){
                throw failure("独立煤燃料查询未确认或副本被修改");
            }
            verifyMaterialQueries(new Raw[]{inputGuard,fuelGuard,queryGuard,shared,actual,fuelQueryGuard});
            nativeFuelTime=(Integer)burn;return new Object[]{input,fuel};
        }
        @Override public int fuelTime(){return nativeFuelTime;}
        @Override public Map<String,Object> state(Object chest,Object furnace)throws ReflectiveOperationException {
            Object[] box=nativeSlots(chest,false,Class.forName("net.minecraft.item.ItemStack")),machine=nativeSlots(furnace,true,Class.forName("net.minecraft.item.ItemStack"));
            List<Object> boxSlots=new ArrayList<Object>(),machineSlots=new ArrayList<Object>();
            // 固定无NBT子集直接读字段；最终核查不调用getItem/getDamage/序列化等物品hook。
            for(Object stack:box){boxSlots.add(item(stack));}for(Object stack:machine){machineSlots.add(item(stack));}
            return data("chestSlots",Collections.unmodifiableList(boxSlots),"furnaceSlots",Collections.unmodifiableList(machineSlots),
                    "burnTime",integer(field(furnace,"furnaceBurnTime","field_145956_a")),
                    "currentItemBurnTime",integer(field(furnace,"currentItemBurnTime","field_145963_i")),"cookTime",integer(field(furnace,"furnaceCookTime","field_145961_j")));
        }
        private Map<String,Object> item(Object stack)throws ReflectiveOperationException {
            if(stack==null){return data("identity",null,"count",0);}
            Raw raw=new Raw(stack);String identity=raw.is(beef,raw.count)?BEEF:raw.is(coal,raw.count)?COAL:raw.is(cooked,raw.count)?"21:minecraft:cooked_beef:0:null":null;
            if(identity==null||raw.count<=0||raw.count>64){throw failure("设施出现未知物品或非空NBT，不覆盖现场");}return data("identity",identity,"count",raw.count);
        }
        @Override public void seed(Object inventory,int slot,Object stack)throws ReflectiveOperationException {
            boolean furnace=inventory.getClass()==Class.forName("net.minecraft.tileentity.TileEntityFurnace");
            if(!furnace&&inventory.getClass()!=Class.forName("net.minecraft.tileentity.TileEntityChest")){throw failure("种料目标不是精确设施");}
            Object[] slots=nativeSlots(inventory,furnace,Class.forName("net.minecraft.item.ItemStack"));Raw raw=new Raw(stack);
            if(slot!=(furnace?1:0)||slots[slot]!=null||!raw.is(furnace?coal:beef,1)){throw failure("唯一固定种料目标或材料改变");}
            method(inventory.getClass(),new Class<?>[]{int.class,Class.forName("net.minecraft.item.ItemStack")},"setInventorySlotContents","func_70299_a").invoke(inventory,slot,stack);
            method(inventory.getClass(),new Class<?>[0],"markDirty","func_70296_d").invoke(inventory);
        }
        @Override public Map<String,Object> capture(Object player,String key,Endpoint point)throws ReflectiveOperationException{return new FurnaceReader(player,key).capture(point).toData();}
        private Object registered(String name)throws ReflectiveOperationException {
            step();Object result=Class.forName("cpw.mods.fml.common.registry.GameRegistry").getMethod("findItem",String.class,String.class).invoke(null,"minecraft",name);step();
            if(result==null||!Class.forName("net.minecraft.item.Item").isInstance(result)){throw failure("固定注册物品缺失："+name);}return result;
        }
        private Object make(Object item)throws ReflectiveOperationException {
            step();Object result=Class.forName("net.minecraft.item.ItemStack").getConstructor(Class.forName("net.minecraft.item.Item"),int.class,int.class).newInstance(item,1,0);step();
            if(!new Raw(result).is(item,1)){throw failure("固定原生栈构造不符");}return result;
        }
        private Object copy(Object stack)throws ReflectiveOperationException {
            Raw before=new Raw(stack);step();Object result=method(stack.getClass(),new Class<?>[0],"copy","func_77946_l").invoke(stack);step();
            if(result==null||result==stack||!before.unchanged()||!before.same(new Raw(result))){throw failure("原生复制改变物品或未深拷贝");}return result;
        }
        private void step()throws ReflectiveOperationException {if(System.nanoTime()-queryStarted>50000000L){throw failure("原生材料查询合作预算耗尽");}}
        private static Object[] nativeSlots(Object tile,boolean furnace,Class<?> stack)throws ReflectiveOperationException {
            Object raw=furnace?field(tile,"furnaceItemStacks","field_145957_n"):field(tile,"chestContents","field_145985_p");
            if(raw==null||raw.getClass()!=java.lang.reflect.Array.newInstance(stack,0).getClass()){throw failure("精确设施原生槽数组类型不符");}
            Object[] slots=(Object[])raw;
            if(furnace){if(slots.length!=3){throw failure("原生炉不是三槽");}return slots;}
            // 精确1.7.10箱构造分配36格、公开27格；NBT读回改分配27格，不能把新箱36格误拒。
            if(slots.length!=27&&slots.length!=36){throw failure("原生箱数组布局未认证");}
            for(int slot=27;slot<slots.length;slot++){if(slots[slot]!=null){throw failure("原生箱不可见尾槽非空");}}
            return Arrays.copyOf(slots,27);
        }
    }
    private static final class Raw {
        final Object stack,item,delegate,referant,name,type;final int count,damage;
        final Field itemField,countField,damageField,tagField,delegateField,referantField,nameField,typeField;
        Raw(Object stack)throws ReflectiveOperationException {
            this(stack,Class.forName("net.minecraft.item.ItemStack"),Class.forName("net.minecraft.item.Item"),Class.forName("cpw.mods.fml.common.registry.RegistryDelegate$Delegate"));
        }
        Raw(Object stack,Class<?> stackClass,Class<?> itemClass,Class<?> delegateClass)throws ReflectiveOperationException {
            if(stack==null||stack.getClass()!=stackClass){throw failure("不是精确原生物品栈");}this.stack=stack;
            itemField=findField(stackClass,"item","field_151002_e");countField=findField(stackClass,"stackSize","field_77994_a");damageField=findField(stackClass,"itemDamage","field_77991_e");tagField=findField(stackClass,"stackTagCompound","field_77990_d");
            item=itemField.get(stack);count=integer(countField.get(stack));damage=integer(damageField.get(stack));if(tagField.get(stack)!=null){throw failure("固定设施子集拒绝非空NBT");}
            delegateField=findField(stackClass,"delegate");delegate=delegateField.get(stack);
            if(delegate==null||delegate.getClass()!=delegateClass||!Modifier.isFinal(delegateClass.getModifiers())){throw failure("未知注册委托");}
            referantField=findField(delegateClass,"referant");nameField=findField(delegateClass,"name");typeField=findField(delegateClass,"type");
            referant=referantField.get(delegate);name=nameField.get(delegate);type=typeField.get(delegate);
            if(!itemClass.isInstance(item)||!itemClass.isInstance(referant)||type!=itemClass){throw failure("原生注册物品不符");}
        }
        boolean is(Object expected,int quantity){return expected!=null&&item==expected&&referant==expected&&count==quantity&&damage==0;}
        boolean same(Raw other){return item==other.item&&referant==other.referant&&count==other.count&&damage==other.damage&&type==other.type&&name==other.name;}
        boolean unchanged()throws ReflectiveOperationException {
            return itemField.get(stack)==item&&countField.getInt(stack)==count&&damageField.getInt(stack)==damage&&tagField.get(stack)==null
                    &&delegateField.get(stack)==delegate&&referantField.get(delegate)==referant&&nameField.get(delegate)==name&&typeField.get(delegate)==type;
        }
    }
    private static void verifyMaterialQueries(Raw[] guards)throws ReflectiveOperationException {
        // 燃料事件可能修改早前配方的注册表共享栈；所有查询参数、共享结果及副本都在最后事件之后直读终检。
        for(Raw guard:guards){if(!guard.unchanged()){throw failure("材料查询后原生栈变化");}}
    }
    private static int integer(Object value)throws ReflectiveOperationException {if(!(value instanceof Integer)){throw failure("原生字段不是int");}return (Integer)value;}
    private static Object field(Object target,String...names)throws ReflectiveOperationException{return findField(target.getClass(),names).get(target);}
    private static Object staticField(Class<?> type,String...names)throws ReflectiveOperationException{return findField(type,names).get(null);}
    private static Field findField(Class<?> type,String...names)throws ReflectiveOperationException {
        for(;type!=null;type=type.getSuperclass()){for(String name:names){try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field;}catch(NoSuchFieldException absent){/* 精确本版别名。 */}}}throw failure("原生设施字段缺失");
    }
    private static Method method(Class<?> type,Class<?>[] parameters,String...names)throws ReflectiveOperationException {
        for(String name:names){try{return type.getMethod(name,parameters);}catch(NoSuchMethodException absent){/* 精确本版别名。 */}}throw failure("原生设施方法缺失");
    }
}
