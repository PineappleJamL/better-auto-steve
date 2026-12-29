package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Location;
import org.betterautosteve.client.PlayerInventoryReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 真实熔炉的按需只读观察；观察不证明加工归属，也不授予取放权限。 */
public final class FurnaceReader {
    private static final org.apache.logging.log4j.Logger LOG=org.apache.logging.log4j.LogManager.getLogger(FurnaceReader.class);
    private static volatile long lastSlowReport;
    public static final String ADAPTER = "minecraft-furnace";
    private final Access access;
    private final String worldKey;
    private final Object world;
    private final Thread owner=Thread.currentThread();
    private final String stateLifetime=UUID.randomUUID().toString();
    private Object stateTile;
    private String stateInventory;
    private boolean stateRevoked;
    private long started;
    private int work;
    public static final class Observation {
        private final Map<String,Object> data;
        private Observation(Map<String,Object> data){this.data=data;}
        public Map<String,Object> toData(){return data;}
    }
    public FurnaceReader(Object player,String worldKey)throws ReflectiveOperationException{this(new ReflectiveAccess(player),worldKey);}
    FurnaceReader(Access access,String worldKey)throws ReflectiveOperationException{
        if(access==null||worldKey==null||worldKey.isEmpty()){throw new IllegalArgumentException("缺少熔炉观察上下文");}
        this.access=access;this.worldKey=worldKey;world=access.world();
        if(world==null){throw failure("熔炉观察世界未就绪");}
    }
    /** 产品配置只读真实库存；不读取计时、配方、燃料或槽规则，不要求加工来源。 */
    public Observation captureInventory(Endpoint station)throws ReflectiveOperationException {
        if(Thread.currentThread()!=owner||station==null||!worldKey.equals(station.worldKey)
                ||station.location!=Location.BLOCK||!ADAPTER.equals(station.adapter)||station.adapterVersion!=1
                ||station.slot!=0||station.side!=-1){throw failure("熔炉库存观察线程、世界或端点不匹配");}
        started=access.nanoTime();work=0;Object tile=validate(world,station);
        int limit=read(()->access.limit(tile));if(limit<1||limit>64){throw failure("熔炉库存槽上限未适配");}
        Object[] raw=new Object[3],frozen=new Object[3],rawGuards=new Object[3],frozenGuards=new Object[3];
        // 先收齐全部原引用与直接守卫，再复制全部原生栈，最后才允许物品元数据钩子。
        for(int slot=0;slot<3;slot++){final int selected=slot;raw[slot]=read(()->access.stack(tile,selected));}
        for(int slot=0;slot<3;slot++){rawGuards[slot]=freeze(raw[slot]);}
        for(int slot=0;slot<3;slot++){frozen[slot]=copy(raw[slot]);frozenGuards[slot]=freeze(frozen[slot]);}
        List<Object> slots=new ArrayList<Object>(3);
        for(int slot=0;slot<3;slot++){
            Map<String,Object> original=item(raw[slot]),observed=item(frozen[slot]);
            if(!original.equals(observed)||((Integer)observed.get("count"))>limit){throw failure("库存物品深副本、身份或容量不一致");}
            slots.add(data("slot",slot,"slotLimit",limit,"identity",observed.get("identity"),
                    "count",observed.get("count"),"stackLimit",observed.get("stackLimit")));
        }
        if(validate(world,station)!=tile||read(()->access.world())!=world||!read(()->access.serverPlayer())
                ||read(()->access.remote(world))||read(()->access.dimension())!=station.dimension
                ||!read(()->access.loaded(world,station))||read(()->access.tile(world,station))!=tile){
            throw failure("库存读取期间世界、权限、加载或物理熔炉变化");
        }
        // 最后的世界/权限回调之后只做原始三槽与委托/NBT守卫；不重新运行Item或机器状态查询。
        if(!stable(rawGuards)||!stable(frozenGuards)
                ||!read(()->access.inventoryUnchanged(tile,raw,frozen,limit))
                ||!stable(rawGuards)||!stable(frozenGuards)){throw failure("库存读取最终原槽、副本或容量变化");}
        budget(started);
        return new Observation(data("kind","furnace-inventory-observation","executable",false,
                "station",station.toData(),"slots",Collections.unmodifiableList(slots)));
    }
    public Observation capture(Endpoint station) throws ReflectiveOperationException {
        if(Thread.currentThread()!=owner||station==null||!worldKey.equals(station.worldKey)
                ||station.location!=Location.BLOCK||!ADAPTER.equals(station.adapter)||station.adapterVersion!=1
                ||station.slot!=0||station.side!=-1){throw failure("熔炉观察线程、世界或端点不匹配");}
        started=access.nanoTime();work=0;
        Object tile=validate(world,station);
        Frame before=frame(tile);
        Object result=null,resultGuard=null,resultCopyGuard=null;Integer fuelTime=null;
        if(before.items.get(0).get("identity")!=null){
            Object input=subject(tile,0,before);Map<String,Object> query=item(input);
            Object queryGuard=freeze(input);
            Object nativeResult=read(()->access.recipe(input));
            if(nativeResult!=null){resultGuard=freeze(nativeResult);}
            if(!read(()->access.stable(queryGuard))||!query.equals(item(input))){throw failure("配方查询修改了材料副本，结果归属未确认");}
            if(nativeResult!=null){
                // 注册表结果是共享栈；燃料或后续权限回调结束前，原栈与读取副本都必须保持。
                Object resultCopy=copy(nativeResult);resultCopyGuard=freeze(resultCopy);result=item(resultCopy);
            }
        }
        if(before.items.get(1).get("identity")!=null){
            Object fuel=subject(tile,1,before);Map<String,Object> query=item(fuel);
            Object queryGuard=freeze(fuel);
            fuelTime=read(()->access.fuel(fuel));
            if(!read(()->access.stable(queryGuard))||!query.equals(item(fuel))){throw failure("燃料查询修改了材料副本，结果归属未确认");}
            if(fuelTime<0){throw failure("原生燃料查询返回负值");}
        }
        Boolean[] validItems=new Boolean[3];
        for(int slot=0;slot<3;slot++){
            if(before.items.get(slot).get("identity")!=null){validItems[slot]=rule(tile,slot,0,before,0);}
        }
        List<Object> sides=new ArrayList<Object>();
        for(int side=0;side<6;side++){
            budget(started);
            final int selectedSide=side;int[] raw=read(()->access.accessible(tile,selectedSide));
            if(raw==null||raw.length>3){throw failure("熔炉侧面槽布局未适配");}
            int[] selected=raw.clone();boolean[] seen=new boolean[3];List<Integer> slots=new ArrayList<Integer>();
            for(int slot:selected){if(slot<0||slot>=3||seen[slot]){throw failure("熔炉侧面槽号越界或重复");}seen[slot]=true;slots.add(slot);}
            List<Object> rules=new ArrayList<Object>();
            for(int slot=0;slot<3;slot++){
                boolean queried=before.items.get(slot).get("identity")!=null;
                // 三个权限查询各用独立副本；第三方查询修改其参数不能污染后续查询。
                Boolean valid=null,insert=null,extract=null;
                if(queried){
                    budget(started);valid=validItems[slot];
                    insert=rule(tile,slot,side,before,1);
                    extract=rule(tile,slot,side,before,2);
                }
                rules.add(data("subjectSlot",slot,"subject",before.items.get(slot),"queried",queried,
                        "itemValid",valid,"canInsert",insert,"canExtract",extract));
            }
            sides.add(data("side",side,"accessibleSlots",Collections.unmodifiableList(slots),"rules",Collections.unmodifiableList(rules)));
        }
        // FuelBurnTimeEvent、物品序列化及权限钩子可能改变世界；不发布半份或过期观察。
        if(validate(world,station)!=tile||!unchanged(tile,before)||!stable(new Object[]{resultGuard,resultCopyGuard})){
            throw failure("熔炉观察期间物理对象、槽位或计时变化，状态未确认");
        }
        budget(started);
        return new Observation(data("kind","furnace-observation","executable",false,"station",station.toData(),
                "slots",before.slots(),"burnTime",before.timers[0],"currentItemBurnTime",before.timers[1],
                "cookTime",before.timers[2],"recipeResult",result,"fuelBurnTime",fuelTime,"sides",Collections.unmodifiableList(sides)));
    }
    /** 只读自然状态，不触发配方、燃料事件或槽规则；失败后的已发布lifetime不能跨缺口复用。 */
    public Observation captureState(Endpoint station)throws ReflectiveOperationException {
        if(Thread.currentThread()!=owner){throw failure("被动熔炉观察仅允许原服务端线程");}
        try {
            if(stateRevoked||station==null||!worldKey.equals(station.worldKey)
                    ||station.location!=Location.BLOCK||!ADAPTER.equals(station.adapter)||station.adapterVersion!=1
                    ||station.slot!=0||station.side!=-1){throw failure("被动熔炉观察代次已撤销或端点不匹配");}
            String inventory=station.physicalInventoryId();
            if(stateInventory!=null&&!stateInventory.equals(inventory)){throw failure("同一被动观察不能重新绑定物理站点");}
            started=access.nanoTime();work=0;Object tile=validate(world,station);
            if(stateTile!=null&&stateTile!=tile){throw failure("被动观察绑定的熔炉实体已被替换");}
            Frame before=frame(tile);
            if(validate(world,station)!=tile||!unchanged(tile,before)
                    ||read(()->access.world())!=world||!read(()->access.serverPlayer())||read(()->access.remote(world))
                    ||read(()->access.dimension())!=station.dimension||!read(()->access.loaded(world,station))
                    ||read(()->access.tile(world,station))!=tile){
                throw failure("被动观察期间实体、权限、世界、槽位或计时变化");
            }
            // 世界身份回调本身也可触发机器自然变化；最后只读原始槽/委托/NBT/计时守卫，之后不再调用外部权限钩子。
            if(!unchanged(tile,before)){throw failure("被动观察最终原始状态变化，未发布旧帧");}
            Observation result=new Observation(data("kind","furnace-state-observation","executable",false,
                    "station",station.toData(),"lifetime",stateLifetime,"slots",before.slots(),
                    "burnTime",before.timers[0],"currentItemBurnTime",before.timers[1],"cookTime",before.timers[2]));
            budget(started);
            // 完整不可变帧通过全部终检后才pin；首次失败不留下可发布的半帧或旧实体身份。
            if(stateTile==null){stateTile=tile;stateInventory=inventory;}
            return result;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            if(stateTile!=null){stateRevoked=true;}throw error;
        }
    }
    private interface Read<T>{T get()throws ReflectiveOperationException;}
    private <T>T read(Read<T> operation)throws ReflectiveOperationException{
        budget(started);T result=operation.get();budget(started);return result;
    }
    private void budget(long started)throws ReflectiveOperationException{
        // 三槽及六面核验必须同刻完成；工作量有界，慢回调不代表观察失效。
        if(++work>16384){throw failure("熔炉观察超过有限核验步骤");}
        long elapsed=access.nanoTime()-started,now=System.nanoTime();
        if(elapsed>50000000L&&now-lastSlowReport>1000000000L){
            lastSlowReport=now;LOG.warn("event=furnace_read_slow elapsedNs={}",elapsed);
        }
    }
    private boolean rule(Object tile,int slot,int side,Frame before,int query)throws ReflectiveOperationException{
        Object subject=subject(tile,slot,before);Map<String,Object> original=item(subject);
        Object guard=freeze(subject);
        boolean result=read(()->query==0?access.valid(tile,slot,subject):query==1?access.insert(tile,slot,subject,side):access.extract(tile,slot,subject,side));
        if(!read(()->access.stable(guard))||!original.equals(item(subject))){throw failure("槽权限查询修改了材料副本，规则归属未确认");}return result;
    }
    private Object validate(Object world,Endpoint station)throws ReflectiveOperationException{
        if(world==null||read(()->access.world())!=world||!read(()->access.serverPlayer())||read(()->access.remote(world))||read(()->access.dimension())!=station.dimension){throw failure("必须同世界服务端真实玩家");}
        if(!read(()->access.loaded(world,station))){throw failure("熔炉所在位置未加载");}
        Object tile=read(()->access.tile(world,station));
        boolean reachable=read(()->access.reachable(station));
        if(tile==null||!read(()->access.exactFurnace(tile))||read(()->access.size(tile))!=3||!read(()->access.usable(tile))
                ||!reachable){throw failure("熔炉类型、三槽、权限或真实距离未认证");}
        return tile;
    }
    private Frame frame(Object tile)throws ReflectiveOperationException{
        int[] timers=read(()->access.timers(tile));
        if(timers==null||timers.length!=3){throw failure("熔炉原生计时字段缺失");}
        int limit=read(()->access.limit(tile));if(limit<1||limit>64){throw failure("熔炉槽上限未适配");}
        Object[] raw=new Object[3],frozen=new Object[3],rawGuards=new Object[3],frozenGuards=new Object[3];
        // 任一槽的物品钩子都可能改另一槽；全部原栈委托在首个物品钩子前直接冻结。
        for(int slot=0;slot<3;slot++){
            final int selected=slot;raw[slot]=read(()->access.stack(tile,selected));rawGuards[slot]=freeze(raw[slot]);
        }
        List<Map<String,Object>> items=new ArrayList<Map<String,Object>>();
        for(int slot=0;slot<3;slot++){
            final int selected=slot;Map<String,Object> original=item(raw[slot]);
            frozen[slot]=copy(raw[slot]);frozenGuards[slot]=freeze(frozen[slot]);Map<String,Object> observed=item(frozen[slot]);
            if(raw[slot]!=read(()->access.stack(tile,selected))||!original.equals(observed)||!original.equals(item(raw[slot]))){throw failure("原生复制或身份读取期间炉槽变化");}
            if(((Integer)observed.get("count"))>limit){throw failure("熔炉真实堆叠超过槽上限");}items.add(observed);
        }
        Frame result=new Frame(timers.clone(),limit,items,raw,frozen,rawGuards,frozenGuards);
        if(!unchanged(tile,result)){throw failure("熔炉读取晚回调改变计时或已读取槽");}return result;
    }
    private boolean unchanged(Object tile,Frame frame)throws ReflectiveOperationException{
        // 此终检只读原生字段并比较已冻结栈，不再序列化物品或重跑物品钩子。
        if(!stable(frame.rawGuards)||!stable(frame.frozenGuards)){return false;}
        return read(()->access.unchanged(tile,frame.raw,frame.frozen,frame.timers,frame.limit))
                &&stable(frame.rawGuards)&&stable(frame.frozenGuards);
    }
    private Object freeze(Object stack)throws ReflectiveOperationException{return read(()->access.freeze(stack));}
    private boolean stable(Object[] guards)throws ReflectiveOperationException{
        for(Object guard:guards){if(!read(()->access.stable(guard))){return false;}}return true;
    }
    private Object subject(Object tile,int slot,Frame before)throws ReflectiveOperationException{
        Object raw=read(()->access.stack(tile,slot)),value=copy(raw);
        if(!before.items.get(slot).equals(item(value))){throw failure("熔炉查询前材料已变化或原生副本不符");}
        return value;
    }
    private Object copy(Object stack)throws ReflectiveOperationException{
        Object guard=freeze(stack);
        Object value=read(()->access.copy(stack));
        if(!read(()->access.stable(guard))){throw failure("原生复制期间物品注册委托变化");}
        if(stack==null?value!=null:value==null||value==stack){throw failure("原生物品深拷贝未认证");}return value;
    }
    private Map<String,Object> item(Object stack)throws ReflectiveOperationException{
        Object guard=freeze(stack);
        Map<String,Object> value=read(()->access.item(stack));
        if(!read(()->access.stable(guard))){throw failure("物品身份读取期间注册委托变化");}
        if(value==null||!(value.get("count") instanceof Integer)||!(value.get("stackLimit") instanceof Integer)){
            throw failure("熔炉物品纯数据缺失");
        }
        Object identity=value.get("identity");int count=(Integer)value.get("count"),limit=(Integer)value.get("stackLimit");
        if(identity!=null&&!(identity instanceof String)||count<0||limit<1||limit>64||count>limit
                ||(count==0)!=(identity==null)){throw failure("熔炉物品身份或数量无效");}
        return data("identity",identity,"count",count,"stackLimit",limit);
    }
    private static Map<String,Object> data(Object...pairs){
        Map<String,Object> value=new LinkedHashMap<String,Object>();
        for(int index=0;index<pairs.length;index+=2){value.put((String)pairs[index],pairs[index+1]);}
        return Collections.unmodifiableMap(value);
    }
    private static final class Frame{
        final int[] timers;final int limit;final List<Map<String,Object>> items;final Object[] raw,frozen,rawGuards,frozenGuards;
        Frame(int[] timers,int limit,List<Map<String,Object>> items,Object[] raw,Object[] frozen,Object[] rawGuards,Object[] frozenGuards){this.timers=timers;this.limit=limit;this.items=items;this.raw=raw;this.frozen=frozen;this.rawGuards=rawGuards;this.frozenGuards=frozenGuards;}
        List<Object> slots(){List<Object> result=new ArrayList<Object>();for(int slot=0;slot<3;slot++){result.add(data("slot",slot,"slotLimit",limit,
                "identity",items.get(slot).get("identity"),"count",items.get(slot).get("count"),"stackLimit",items.get(slot).get("stackLimit")));}return Collections.unmodifiableList(result);}
    }
    interface Access {
        default long nanoTime(){return System.nanoTime();}
        boolean serverPlayer() throws ReflectiveOperationException;
        Object world() throws ReflectiveOperationException;
        boolean remote(Object world) throws ReflectiveOperationException;
        int dimension() throws ReflectiveOperationException;
        boolean loaded(Object world,Endpoint station) throws ReflectiveOperationException;
        Object tile(Object world,Endpoint station) throws ReflectiveOperationException;
        boolean exactFurnace(Object tile) throws ReflectiveOperationException;
        boolean reachable(Endpoint station) throws ReflectiveOperationException;
        boolean usable(Object tile) throws ReflectiveOperationException;
        int size(Object tile) throws ReflectiveOperationException;
        int limit(Object tile) throws ReflectiveOperationException;
        Object stack(Object tile,int slot) throws ReflectiveOperationException;
        Object copy(Object stack) throws ReflectiveOperationException;
        Map<String,Object> item(Object stack) throws ReflectiveOperationException;
        Object freeze(Object stack)throws ReflectiveOperationException;
        boolean stable(Object guard)throws ReflectiveOperationException;
        default boolean inventoryUnchanged(Object tile,Object[] raw,Object[] frozen,int limit)throws ReflectiveOperationException {
            throw failure("未适配无机器状态查询的原始库存终检");
        }
        int[] timers(Object tile) throws ReflectiveOperationException;
        boolean unchanged(Object tile,Object[] raw,Object[] frozen,int[] timers,int limit)throws ReflectiveOperationException;
        Object recipe(Object input) throws ReflectiveOperationException;
        int fuel(Object fuel) throws ReflectiveOperationException;
        int[] accessible(Object tile,int side) throws ReflectiveOperationException;
        boolean valid(Object tile,int slot,Object stack) throws ReflectiveOperationException;
        boolean insert(Object tile,int slot,Object stack,int side) throws ReflectiveOperationException;
        boolean extract(Object tile,int slot,Object stack,int side) throws ReflectiveOperationException;
    }
    static final class ReflectiveAccess implements Access{
        InteractionReach.Pose pose;
        private final Object player;
        private final Class<?> playerClass,serverClass,furnaceClass,stackClass,itemClass,tagClass,delegateType,delegateClass;
        ReflectiveAccess(Object player)throws ReflectiveOperationException{
            this.player=player;playerClass=Class.forName("net.minecraft.entity.player.EntityPlayer");
            serverClass=Class.forName("net.minecraft.entity.player.EntityPlayerMP");furnaceClass=Class.forName("net.minecraft.tileentity.TileEntityFurnace");
            stackClass=Class.forName("net.minecraft.item.ItemStack");
            itemClass=Class.forName("net.minecraft.item.Item");tagClass=Class.forName("net.minecraft.nbt.NBTTagCompound");delegateType=Class.forName("cpw.mods.fml.common.registry.RegistryDelegate");
            delegateClass=Class.forName("cpw.mods.fml.common.registry.RegistryDelegate$Delegate");
            if(!serverClass.isInstance(player)){throw failure("必须服务端真实玩家");}
        }
        @Override public boolean serverPlayer(){return serverClass.isInstance(player);}
        @Override public Object world()throws ReflectiveOperationException{return field(player,"worldObj","field_70170_p");}
        @Override public boolean remote(Object world)throws ReflectiveOperationException{return bool(field(world,"isRemote","field_72995_K"));}
        @Override public int dimension()throws ReflectiveOperationException{return integer(field(player,"dimension","field_71093_bK"));}
        @Override public boolean loaded(Object world,Endpoint e)throws ReflectiveOperationException{return bool(call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{e.x,e.y,e.z},"blockExists","func_72899_e"));}
        @Override public Object tile(Object world,Endpoint e)throws ReflectiveOperationException{return call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{e.x,e.y,e.z},"getTileEntity","func_147438_o");}
        @Override public boolean exactFurnace(Object tile){return tile.getClass()==furnaceClass;}
        @Override public boolean reachable(Endpoint e)throws ReflectiveOperationException {
            pose=InteractionReach.pose(player);
            return InteractionReach.canReach(player,e.x,e.y,e.z)
                    &&NativeBlockAccess.allowed(world(),player,playerClass,e.x,e.y,e.z)&&pose.unchanged(player);
        }
        @Override public boolean usable(Object tile)throws ReflectiveOperationException{return bool(call(tile,new Class<?>[]{playerClass},new Object[]{player},"isUseableByPlayer","func_70300_a"));}
        @Override public int size(Object tile)throws ReflectiveOperationException{return integer(call(tile,new Class<?>[0],new Object[0],"getSizeInventory","func_70302_i_"));}
        @Override public int limit(Object tile)throws ReflectiveOperationException{return integer(call(tile,new Class<?>[0],new Object[0],"getInventoryStackLimit","func_70297_j_"));}
        @Override public Object stack(Object tile,int slot)throws ReflectiveOperationException{return call(tile,new Class<?>[]{int.class},new Object[]{slot},"getStackInSlot","func_70301_a");}
        @Override public Object copy(Object stack)throws ReflectiveOperationException{
            if(stack==null){return null;}if(stack.getClass()!=stackClass){throw failure("不是精确原生ItemStack");}
            Object copy=call(stack,new Class<?>[0],new Object[0],"copy","func_77946_l");
            if(copy==null||copy.getClass()!=stackClass){throw failure("原生副本类型异常");}return copy;
        }
        @Override public Map<String,Object> item(Object stack)throws ReflectiveOperationException{return new PlayerInventoryReader().captureStack(stack);}
        @Override public Object freeze(Object stack)throws ReflectiveOperationException{
            return stack==null?null:nativeStackFields(stack,stackClass,itemClass,tagClass,delegateType,delegateClass);
        }
        @Override public boolean stable(Object guard)throws ReflectiveOperationException{return guard==null||((NativeStackState)guard).unchanged();}
        @Override public boolean inventoryUnchanged(Object tile,Object[] raw,Object[] frozen,int expectedLimit)throws ReflectiveOperationException{
            // 精确原版炉三槽直接字段与标准NBT等值，不调用任何计时/配方/燃料/插取规则方法。
            Object[] slots=nativeSlots(tile,stackClass);
            if(limit(tile)!=expectedLimit){return false;}
            Method equal=method(stackClass,new Class<?>[]{stackClass,stackClass},"areItemStacksEqual","func_77989_b");
            if(equal.getDeclaringClass()!=stackClass||equal.getReturnType()!=Boolean.TYPE||!Modifier.isStatic(equal.getModifiers())){throw failure("原生库存栈等值方法归属不符");}
            for(int slot=0;slot<3;slot++){
                if(slots[slot]!=raw[slot]){return false;}
                for(Object stack:new Object[]{slots[slot],frozen[slot]}){
                    if(stack!=null){
                        if(stack.getClass()!=stackClass){throw failure("库存终检不是精确原生栈");}
                        plainTag(field(stack,"stackTagCompound","field_77990_d"),0,new int[]{0,0});
                    }
                }
                if(!bool(equal.invoke(null,slots[slot],frozen[slot]))){return false;}
            }
            return nativeSlots(tile,stackClass)==slots;
        }
        @Override public int[] timers(Object tile)throws ReflectiveOperationException{
            // getBurnTimeRemainingScaled在0总燃时会写字段；这里只直接读取原生int。
            return new int[]{integer(field(tile,"furnaceBurnTime","field_145956_a")),integer(field(tile,"currentItemBurnTime","field_145963_i")),integer(field(tile,"furnaceCookTime","field_145961_j"))};
        }
        @Override public boolean unchanged(Object tile,Object[] raw,Object[] frozen,int[] expected,int limit)throws ReflectiveOperationException{
            Object[] slots=nativeSlots(tile,stackClass);
            if(limit(tile)!=limit||!Arrays.equals(expected,timers(tile))){return false;}
            Method equal=method(stackClass,new Class<?>[]{stackClass,stackClass},"areItemStacksEqual","func_77989_b");
            if(equal.getDeclaringClass()!=stackClass||equal.getReturnType()!=Boolean.TYPE||!Modifier.isStatic(equal.getModifiers())){throw failure("原生栈等值方法归属不符");}
            for(int slot=0;slot<3;slot++){
                if(slots[slot]!=raw[slot]){return false;}
                for(Object stack:new Object[]{slots[slot],frozen[slot]}){
                    if(stack!=null){
                        if(stack.getClass()!=stackClass){throw failure("终检不是精确原生栈");}
                        plainTag(field(stack,"stackTagCompound","field_77990_d"),0,new int[]{0,0});
                    }
                }
                // Forge本版此方法直接比原始item/damage/count，再走已认证原生NBT等值；不调Item.getDamage。
                if(!bool(equal.invoke(null,slots[slot],frozen[slot]))){return false;}
            }
            return Arrays.equals(expected,timers(tile));
        }
        @Override public Object recipe(Object input)throws ReflectiveOperationException{
            Class<?> recipesClass=Class.forName("net.minecraft.item.crafting.FurnaceRecipes");
            Object recipes=method(recipesClass,new Class<?>[0],"smelting","func_77602_a").invoke(null);
            if(recipes==null||recipes.getClass()!=recipesClass){throw failure("熔炼配方表类型不符");}
            return call(recipes,new Class<?>[]{stackClass},new Object[]{input},"getSmeltingResult","func_151395_a");
        }
        @Override public int fuel(Object fuel)throws ReflectiveOperationException{return integer(method(furnaceClass,new Class<?>[]{stackClass},"getItemBurnTime","func_145952_a").invoke(null,fuel));}
        @Override public int[] accessible(Object tile,int side)throws ReflectiveOperationException{
            Object value=call(tile,new Class<?>[]{int.class},new Object[]{side},"getAccessibleSlotsFromSide","func_94128_d");
            if(!(value instanceof int[])){throw failure("侧面槽接口类型不符");}return (int[])value;
        }
        @Override public boolean valid(Object tile,int slot,Object stack)throws ReflectiveOperationException{return bool(call(tile,new Class<?>[]{int.class,stackClass},new Object[]{slot,stack},"isItemValidForSlot","func_94041_b"));}
        @Override public boolean insert(Object tile,int slot,Object stack,int side)throws ReflectiveOperationException{return bool(call(tile,new Class<?>[]{int.class,stackClass,int.class},new Object[]{slot,stack,side},"canInsertItem","func_102007_a"));}
        @Override public boolean extract(Object tile,int slot,Object stack,int side)throws ReflectiveOperationException{return bool(call(tile,new Class<?>[]{int.class,stackClass,int.class},new Object[]{slot,stack,side},"canExtractItem","func_102008_b"));}
    }
    static Object[] nativeSlots(Object tile,Class<?> stackClass)throws ReflectiveOperationException{
        // 本版n才是ItemStack[]；k是static int[]侧面槽，不能用其SRG别名读取库存。
        Object value=field(tile,"furnaceItemStacks","field_145957_n");
        if(value==null||value.getClass()!=java.lang.reflect.Array.newInstance(stackClass,0).getClass()
                ||((Object[])value).length!=3){throw failure("熔炉原生三槽字段类型或长度不符");}
        return (Object[])value;
    }
    static DelegateState delegateFields(Object stack,Class<?> stackClass,Class<?> itemClass,
            Class<?> delegateType,Class<?> delegateClass)throws ReflectiveOperationException{
        return new DelegateState(stack,stackClass,itemClass,delegateType,delegateClass);
    }
    static NativeStackState nativeStackFields(Object stack,Class<?> stackClass,Class<?> itemClass,Class<?> tagClass,
            Class<?> delegateType,Class<?> delegateClass)throws ReflectiveOperationException{
        return new NativeStackState(stack,stackClass,itemClass,tagClass,delegateType,delegateClass);
    }
    static final class NativeStackState{
        final Object stack,item,tag,tagCopy;final int count,damage;final DelegateState delegate;
        final Field itemField,countField,damageField,tagField;
        NativeStackState(Object stack,Class<?> stackClass,Class<?> itemClass,Class<?> tagClass,Class<?> delegateType,Class<?> delegateClass)
                throws ReflectiveOperationException{
            delegate=delegateFields(stack,stackClass,itemClass,delegateType,delegateClass);this.stack=stack;
            itemField=DelegateState.directField(stackClass,itemClass,"item","field_151002_e");countField=DelegateState.directField(stackClass,int.class,"stackSize","field_77994_a");
            damageField=DelegateState.directField(stackClass,int.class,"itemDamage","field_77991_e");tagField=DelegateState.directField(stackClass,tagClass,"stackTagCompound","field_77990_d");
            item=itemField.get(stack);count=countField.getInt(stack);damage=damageField.getInt(stack);tag=tagField.get(stack);
            // 仅认证过的标准NBT树可复制并保留作直接等值；不调用ItemStack.copy或物品身份钩子来建立守卫。
            plainTag(tag,0,new int[]{0,0});
            tagCopy=tag==null?null:call(tag,new Class<?>[0],new Object[0],"copy","func_74737_b");
            if(tag!=null&&(tagCopy==null||tagCopy==tag||tagCopy.getClass()!=tag.getClass())){throw failure("原生NBT冻结副本未认证");}
            if(!unchanged()){throw failure("原生NBT冻结期间栈或委托变化");}
        }
        boolean unchanged()throws ReflectiveOperationException{
            if(!delegate.unchanged()||itemField.get(stack)!=item||countField.getInt(stack)!=count
                    ||damageField.getInt(stack)!=damage||tagField.get(stack)!=tag){return false;}
            plainTag(tag,0,new int[]{0,0});plainTag(tagCopy,0,new int[]{0,0});
            return (tag==null||tag.equals(tagCopy))&&delegate.unchanged();
        }
        boolean sameContents(NativeStackState other){
            return item==other.item&&count==other.count&&damage==other.damage&&delegate.delegate==other.delegate.delegate
                    &&delegate.referant==other.delegate.referant&&delegate.name==other.delegate.name&&delegate.type==other.delegate.type
                    &&java.util.Objects.equals(tagCopy,other.tagCopy);
        }
    }
    static final class DelegateState{
        private final Object stack,delegate,referant,name,type;
        private final Field delegateField,referantField,nameField,typeField;
        DelegateState(Object stack,Class<?> stackClass,Class<?> itemClass,Class<?> delegateType,Class<?> delegateClass)
                throws ReflectiveOperationException{
            if(stack==null||stack.getClass()!=stackClass){throw failure("熔炉委托冻结只接受精确原生栈");}
            this.stack=stack;delegateField=directField(stackClass,delegateType,"delegate");delegate=delegateField.get(stack);
            // 精确Forge的getItem走委托；终检不调用get/getItem或未知equals。
            if(!delegateType.isInterface()||!Modifier.isFinal(delegateClass.getModifiers())
                    ||!delegateType.isAssignableFrom(delegateClass)||delegate==null||delegate.getClass()!=delegateClass){
                throw failure("熔炉物品注册委托实现未认证");
            }
            referantField=directField(delegateClass,Object.class,"referant");nameField=directField(delegateClass,String.class,"name");
            typeField=directField(delegateClass,Class.class,"type");referant=referantField.get(delegate);name=nameField.get(delegate);type=typeField.get(delegate);
            if(!itemClass.isInstance(referant)||type!=itemClass){throw failure("熔炉物品委托指向或类型不符");}
        }
        boolean unchanged()throws IllegalAccessException{
            return delegateField.get(stack)==delegate&&referantField.get(delegate)==referant
                    &&nameField.get(delegate)==name&&typeField.get(delegate)==type;
        }
        private static Field directField(Class<?> owner,Class<?> type,String...names)throws ReflectiveOperationException{
            // 只共用按实际 Class 缓存的 MCP/SRG 元数据。栈字段必须直接声明，委托和 NBT 仍逐次读取。
            Field field=GenericFluidContainer.findField(owner,names);
            if(field.getDeclaringClass()!=owner||field.getType()!=type||Modifier.isStatic(field.getModifiers())){
                throw failure("熔炉物品委托字段类型或归属不符");
            }
            return field;
        }
    }
    /** 复制物品标签前，按调用方确认的原生加载器校验整个NBT树。 */
    public static void verifyStackTag(Object tag,Class<?> compound)throws ReflectiveOperationException{
        if(compound==null||!"net.minecraft.nbt.NBTTagCompound".equals(compound.getName())
                ||tag!=null&&tag.getClass()!=compound){throw failure("物品NBT不是精确原生compound");}
        plainTag(tag,0,new int[]{0,0},compound.getClassLoader());
    }
    private static void plainTag(Object tag,int depth,int[] budget)throws ReflectiveOperationException{
        plainTag(tag,depth,budget,FurnaceReader.class.getClassLoader());
    }
    private static void plainTag(Object tag,int depth,int[] budget,ClassLoader nativeLoader)throws ReflectiveOperationException{
        if(tag==null){return;}
        if(depth>32||++budget[0]>8192){throw failure("终检NBT深度或节点超限");}
        String name=tag.getClass().getName(),prefix="net.minecraft.nbt.NBTTag";
        if(!name.startsWith(prefix)||!sameNativeType(tag,name,nativeLoader)){throw failure("终检NBT类型未知");}
        String kind=name.substring(prefix.length());
        if(kind.equals("Compound")){
            Object map=field(tag,"tagMap","field_74784_a");
            if(!org.betterautosteve.client.NativeNbtMap.isSupportedExact(map,nativeLoader)){throw failure("终检NBT映射实现未认证："+(map==null?"null":map.getClass().getName()));}
            for(Map.Entry<?,?> entry:((Map<?,?>)map).entrySet()){
                if(!(entry.getKey() instanceof String)||entry.getValue()==null){throw failure("终检NBT键值无效");}
                budget[1]+=((String)entry.getKey()).length();plainTag(entry.getValue(),depth+1,budget,nativeLoader);
            }
        }else if(kind.equals("List")){
            Object list=field(tag,"tagList","field_74747_a");
            if(list==null||list.getClass()!=ArrayList.class||((List<?>)list).size()>8192){throw failure("终检NBT列表实现未认证");}
            for(Object child:(List<?>)list){if(child==null){throw failure("终检NBT列表含空元素");}plainTag(child,depth+1,budget,nativeLoader);}
        }else if(kind.equals("String")){
            Object text=field(tag,"data","field_74751_a");if(!(text instanceof String)){throw failure("终检NBT字符串无效");}budget[1]+=((String)text).length();
        }else if(kind.equals("ByteArray")){
            Object bytes=field(tag,"byteArray","field_74754_a");if(!(bytes instanceof byte[])){throw failure("终检NBT字节数组无效");}budget[1]+=((byte[])bytes).length;
        }else if(kind.equals("IntArray")){
            Object ints=field(tag,"intArray","field_74749_a");if(!(ints instanceof int[])||((int[])ints).length>8192){throw failure("终检NBT整数数组无效");}budget[1]+=((int[])ints).length*4;
        }else if(!kind.equals("Byte")&&!kind.equals("Short")&&!kind.equals("Int")&&!kind.equals("Long")&&!kind.equals("Float")&&!kind.equals("Double")&&!kind.equals("End")){
            throw failure("终检NBT子类未认证");
        }
        if(budget[1]>65536){throw failure("终检NBT内容超限");}
    }
    static boolean sameNativeType(Object value,String name,ClassLoader nativeLoader)throws ClassNotFoundException{
        // 用Reader实际原生加载器认证，不能让未知对象通过自己的加载器反查同名类。
        return value.getClass()==Class.forName(name,false,nativeLoader);
    }
    private static Object field(Object target,String...names)throws ReflectiveOperationException{
        try{return GenericFluidContainer.findField(target.getClass(),names).get(target);}
        catch(NoSuchFieldException absent){throw failure("缺少熔炉观察字段");}
    }
    private static Method method(Class<?> type,Class<?>[] args,String...names)throws ReflectiveOperationException{
        try{return GenericFluidContainer.findMethod(type,args,names);}
        catch(NoSuchMethodException absent){throw failure("缺少熔炉观察方法");}
    }
    private static Object call(Object target,Class<?>[] types,Object[] args,String...names)throws ReflectiveOperationException{return method(target.getClass(),types,names).invoke(target,args);}
    private static int integer(Object value)throws ReflectiveOperationException{if(!(value instanceof Integer)){throw failure("熔炉整数接口类型不符");}return (Integer)value;}
    private static boolean bool(Object value)throws ReflectiveOperationException{if(!(value instanceof Boolean)){throw failure("熔炉布尔接口类型不符");}return (Boolean)value;}
    private static ReflectiveOperationException failure(String message){return new ReflectiveOperationException(message);}
}
