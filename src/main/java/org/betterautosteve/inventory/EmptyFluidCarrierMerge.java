package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 一份已落盘动作只合并一对同身份空流体载体；未知双槽写入不重放。 */
public final class EmptyFluidCarrierMerge {
    interface Context {
        Object[] contents(Object inventory)throws Exception;
        boolean empty(Object unit)throws Exception;
        boolean stackable(Object unit)throws Exception;
    }
    public static final class Request {
        public final int sourceSlot,targetSlot,count;
        private final Endpoint anchor;
        private final List<GenericInventoryPort.Value> before,after;
        private final List<Integer> reserved;
        private final String actionId=UUID.randomUUID().toString();
        private Request(Endpoint anchor,List<GenericInventoryPort.Value> before,List<Integer> reserved,int source,int target,int count){
            this.anchor=anchor;this.before=Collections.unmodifiableList(new ArrayList<>(before));
            this.reserved=Collections.unmodifiableList(new ArrayList<>(reserved));sourceSlot=source;targetSlot=target;this.count=count;
            List<GenericInventoryPort.Value> expected=new ArrayList<>(before);
            expected.set(source,before.get(source).withCount(before.get(source).count-count));
            expected.set(target,before.get(target).withCount(before.get(target).count+count));after=Collections.unmodifiableList(expected);
        }
        public Map<String,Object> toData(){
            return record("kind","EMPTY_FLUID_CARRIER_MERGE","actionId",actionId,"backpack",anchor.toData(),
                    "sourceSlot",sourceSlot,"targetSlot",targetSlot,"count",count,"before",data(before),
                    "expectedAfter",data(after),"privateReserved",reserved);
        }
    }
    public static final class Result {
        public final boolean confirmed;
        public final Map<String,Object> evidence;
        private Result(Request request,boolean confirmed,List<GenericInventoryPort.Value> operationBefore,
                List<GenericInventoryPort.Value> actual,String reason){
            this.confirmed=confirmed;
            evidence=record("request",request.toData(),"confirmed",confirmed,"before",data(request.before),
                    "operationBefore",operationBefore==null?null:data(operationBefore),
                    "after",actual==null?null:data(actual),"reason",reason);
        }
    }
    private final GenericInventoryPort items;
    private final Context context;
    private final String worldKey;
    private final Thread owner=Thread.currentThread();
    private Request prepared;
    private boolean attempted,unknown,discarded;

    public EmptyFluidCarrierMerge(Object player,String worldKey)throws ReflectiveOperationException {
        this(new GenericInventoryPort(player,worldKey),new NativeContext(player),worldKey);
    }
    EmptyFluidCarrierMerge(GenericInventoryPort items,Context context,String worldKey){
        if(items==null||context==null||worldKey==null||worldKey.isEmpty()){throw new IllegalArgumentException("缺少空载体合堆上下文");}
        this.items=items;this.context=context;this.worldKey=worldKey;
    }
    public boolean needsRescan(){return unknown;}
    public void discard(){checkThread();discarded=true;prepared=null;}

    public Request prepare(Endpoint anchor,List<Integer> privateReserved)throws Exception {
        requireActive();
        if(prepared!=null&&!attempted){throw new IllegalStateException("前一合堆动作尚未确认或取消");}
        validate(anchor,privateReserved);items.begin();
        GenericInventoryPort.Frame bag=items.frame(anchor);Object[] contents=context.contents(bag.inventory);
        verify(bag,contents,bag.values,bag.raw);
        prepared=null;attempted=false;
        Request next=scan(bag,privateReserved,null);
        verify(bag,contents,bag.values,bag.raw);
        prepared=next;return prepared;
    }

    /** 只读核实初始背包可通过合堆腾出的格位，不创建、替换或确认真实动作。 */
    public List<Stack> preview(Endpoint anchor,List<Integer> privateReserved,List<Stack> expected)throws Exception {
        requireActive();validate(anchor,privateReserved);
        if(expected==null||expected.size()!=36){return null;}
        items.begin();
        GenericInventoryPort.Frame bag=items.frame(anchor);Object[] contents=context.contents(bag.inventory);
        verify(bag,contents,bag.values,bag.raw);
        List<Stack> projected=new ArrayList<>(36);
        for(int slot=0;slot<36;slot++){
            GenericInventoryPort.Value value=bag.values.get(slot);
            Stack stack=new Stack(value.item,value.count,value.stackLimit,value.slotLimit);
            if(!stack.sameValue(expected.get(slot))){return null;}
            projected.add(stack);
        }
        scan(bag,privateReserved,projected);
        verify(bag,contents,bag.values,bag.raw);
        return projected;
    }

    // 正式准备只选第一对。试排只向低槽合并，每个源栈的原生空载与堆叠能力最多查一次。
    private Request scan(GenericInventoryPort.Frame bag,List<Integer> privateReserved,List<Stack> projected)throws Exception {
        Boolean[] empty=new Boolean[36];
        for(int target=0;target<36;target++){
            GenericInventoryPort.Value receiving=bag.values.get(target);
            if(privateReserved.get(target)!=0||receiving.count==0||receiving.stackLimit<=1){continue;}
            int received=projected==null?receiving.count:projected.get(target).count;
            if(received==0){continue;}
            for(int source=target+1;source<36;source++){
                GenericInventoryPort.Value giving=bag.values.get(source);
                if(privateReserved.get(source)!=0||giving.count==0||!receiving.item.equals(giving.item)||receiving.stackLimit!=giving.stackLimit){continue;}
                int capacity=Math.min(receiving.slotLimit,Math.min(receiving.stackLimit,giving.stackLimit))-received;
                int available=projected==null?giving.count:projected.get(source).count;
                int count=Math.min(64,Math.min(available,capacity));
                if(count>0){
                    // 先找同身份和容量匹配的一对，单件或无法合并的普通物品不调用流体注册表。
                    if(empty[target]==null){empty[target]=isEmptyStackable(bag,target);}
                    if(!empty[target]){continue;}
                    if(empty[source]==null){empty[source]=isEmptyStackable(bag,source);}
                    if(!empty[source]){continue;}
                    if(projected==null){return new Request(bag.endpoint,bag.values,privateReserved,source,target,count);}
                    Object subject=items.copy(bag.raw[source],count,giving),guard=items.freeze(subject);
                    if(!items.permitted(at(bag,source),at(bag,target),subject)){throw new IllegalStateException("原生背包拒绝空载体合堆");}
                    stable(guard);
                    received+=count;
                    projected.set(target,new Stack(receiving.item,received,receiving.stackLimit,receiving.slotLimit));
                    projected.set(source,new Stack(available==count?null:giving.item,available-count,
                            available==count?64:giving.stackLimit,giving.slotLimit));
                }
            }
        }
        return null;
    }

    public Result execute(Request request,GenericFluidTransfer.PendingScope pending)throws Exception {
        requireActive();
        if(request==null||request!=prepared||attempted||pending==null){throw new IllegalStateException("合堆请求不存在、已使用或不属于当前轮次");}
        attempted=true;items.begin();
        GenericInventoryPort.Frame bag=null;
        Object[] contents;
        try{
            // 允许等待落盘期间的无关变化。首个许可回调也必须处于同刻守卫内。
            bag=items.frame(request.anchor);contents=context.contents(bag.inventory);
            pending.requireDurablePending(request.toData());requireActive();
            verify(bag,contents,bag.values,bag.raw);
        }catch(Exception|LinkageError error){return unknown(request,bag,error);}
        // 只有这一处能证明未写。回调抛出的同名异常不能作为重新派发的依据。
        for(int slot=0;slot<36;slot++){
            GenericInventoryPort.Value old=request.before.get(slot),current=bag.values.get(slot);
            if(!old.equals(current)&&(slot==request.sourceSlot||slot==request.targetSlot||request.reserved.get(slot)>0
                    ||old.slotLimit!=current.slotLimit)){
                throw new GenericInventoryPort.BackpackChangedException(slot,old.item);
            }
        }
        try{
            if(!isEmptyStackable(bag,request.sourceSlot)||!isEmptyStackable(bag,request.targetSlot)){
                throw new IllegalStateException("当前两槽已不是可堆叠的正规空载体");
            }
            GenericInventoryPort.Frame source=at(bag,request.sourceSlot),target=at(bag,request.targetSlot);
            Object subject=items.copy(bag.raw[request.sourceSlot],request.count,bag.values.get(request.sourceSlot));
            Object subjectGuard=items.freeze(subject);
            Object remainder=items.copy(bag.raw[request.sourceSlot],request.after.get(request.sourceSlot).count,bag.values.get(request.sourceSlot));
            Object combined=items.copy(bag.raw[request.targetSlot],request.after.get(request.targetSlot).count,bag.values.get(request.targetSlot));
            Object remainderGuard=items.freeze(remainder),combinedGuard=items.freeze(combined);
            if(!items.permitted(source,target,subject)){throw new IllegalStateException("原生背包拒绝空载体合堆");}
            verify(bag,contents,bag.values,bag.raw);
            pending.requireDurablePending(request.toData());requireActive();
            verify(bag,contents,bag.values,bag.raw);
            stable(subjectGuard,remainderGuard,combinedGuard);
            // 两次setter分别核完整背包；首写回调有任何额外副作用就停止，绝不覆盖现场补齐。
            List<GenericInventoryPort.Value> middle=new ArrayList<>(bag.values);
            middle.set(request.sourceSlot,request.after.get(request.sourceSlot));
            Object[] expectedRaw=bag.raw.clone();expectedRaw[request.sourceSlot]=remainder;
            items.insert(source,remainder);
            verify(bag,contents,middle,expectedRaw);stable(subjectGuard,remainderGuard,combinedGuard);
            pending.requireDurablePending(request.toData());requireActive();
            if(!items.permitted(source,target,subject)){throw new IllegalStateException("合堆首写后原生权限变化");}
            verify(bag,contents,middle,expectedRaw);stable(subjectGuard,remainderGuard,combinedGuard);
            expectedRaw[request.targetSlot]=combined;items.insert(target,combined);
            middle.set(request.targetSlot,request.after.get(request.targetSlot));
            verify(bag,contents,middle,expectedRaw);stable(subjectGuard,remainderGuard,combinedGuard);
            items.dirty(source,target);
            verify(bag,contents,middle,expectedRaw);stable(subjectGuard,remainderGuard,combinedGuard);
            return new Result(request,true,bag.values,middle,"");
        }catch(Exception|LinkageError error){return unknown(request,bag,error);}
    }
    private Result unknown(Request request,GenericInventoryPort.Frame bag,Throwable error){
        unknown=true;List<GenericInventoryPort.Value> actual=null;
        try{actual=items.frame(request.anchor).values;}catch(Exception|LinkageError unavailable){/* 保留原请求和无法重读的未知结果。 */}
        String message=error.getMessage();
        return new Result(request,false,bag==null?null:bag.values,actual,message==null?error.getClass().getSimpleName():message);
    }
    private boolean isEmptyStackable(GenericInventoryPort.Frame bag,int slot)throws Exception {
        GenericInventoryPort.Value value=bag.values.get(slot);
        Object unit=items.copy(bag.raw[slot],1,value),guard=items.freeze(unit);
        boolean empty=context.empty(unit),stackable=context.stackable(unit);
        if(!items.stable(guard)){throw new IllegalStateException("空载体或可堆叠查询改变隔离副本");}
        return empty&&stackable;
    }
    private void verify(GenericInventoryPort.Frame original,Object[] contents,List<GenericInventoryPort.Value> expected,Object[] raw)throws Exception {
        GenericInventoryPort.Frame fresh=items.frame(original.endpoint);
        if(fresh.inventory!=original.inventory||fresh.limit!=original.limit||!Arrays.equals(fresh.accessible,original.accessible)
                ||fresh.raw.length!=36||!fresh.values.equals(expected)||context.contents(original.inventory)!=contents){
            throw new IllegalStateException("合堆期间完整背包、原数组、布局或权限变化");
        }
        for(int slot=0;slot<36;slot++){
            if(fresh.raw[slot]!=raw[slot]||!items.stable(original.guards[slot])||!items.stable(fresh.guards[slot])){
                throw new IllegalStateException("合堆回调改变原生物品或其它槽引用");
            }
        }
        if(!items.stableFrames(original,-1,original,-1)){throw new IllegalStateException("合堆原始物品或玩家权限变化");}
        // 所有原生回调结束后只读原数组引用；不得再调用可能修改现场的物品接口。
        if(context.contents(original.inventory)!=contents){throw new IllegalStateException("合堆最后原数组变化");}
        for(int slot=0;slot<36;slot++){if(contents[slot]!=raw[slot]){throw new IllegalStateException("合堆最后原槽引用变化");}}
    }
    private void stable(Object... guards)throws Exception {
        for(Object guard:guards){if(!items.stable(guard)){throw new IllegalStateException("合堆派生副本发生变化");}}
    }
    private void validate(Endpoint anchor,List<Integer> reserved){
        if(anchor==null||anchor.playerUuid==null||!worldKey.equals(anchor.worldKey)||anchor.slot!=0||anchor.side!=-1
                ||anchor.adapterVersion!=1||!NearbyInventoryAdapter.BACKPACK.equals(anchor.adapter)||anchor.inventorySlots!=0
                ||reserved==null||reserved.size()!=36){throw new IllegalArgumentException("合堆须明确本人完整36槽背包和私人物品保留量");}
        for(Integer count:reserved){if(count==null||count<0||count>64){throw new IllegalArgumentException("私人物品保留量无效");}}
    }
    private void checkThread(){if(Thread.currentThread()!=owner){throw new IllegalStateException("空载体合堆只能在原服务端线程执行");}}
    private void requireActive(){checkThread();if(discarded||unknown){throw new IllegalStateException("合堆轮次已终止或结果未知，不可重发");}}
    private static GenericInventoryPort.Frame at(GenericInventoryPort.Frame bag,int slot){
        Endpoint endpoint=Endpoint.player(bag.endpoint.worldKey,bag.endpoint.dimension,bag.endpoint.playerUuid,NearbyInventoryAdapter.BACKPACK,1,slot);
        return new GenericInventoryPort.Frame(endpoint,bag.inventory,bag.raw,bag.guards,bag.values,bag.limit,bag.accessible,bag.virtualOwner);
    }
    private static List<Map<String,Object>> data(List<GenericInventoryPort.Value> values){
        List<Map<String,Object>> result=new ArrayList<>();
        for(GenericInventoryPort.Value value:values){
            // UNKNOWN现场可能已被外部回调造出超物品上限栈，证据仍须保留实际数量。
            result.add(record("item",value.item,"count",value.count,"stackLimit",value.stackLimit,"slotLimit",value.slotLimit));
        }
        return Collections.unmodifiableList(result);
    }
    private static Map<String,Object> record(Object... pairs){
        Map<String,Object> result=new LinkedHashMap<>();
        for(int index=0;index<pairs.length;index+=2){result.put((String)pairs[index],pairs[index+1]);}
        return Collections.unmodifiableMap(result);
    }
    private static final class NativeContext implements Context {
        final Object player,inventory;final GenericFluidContainer containers=new GenericFluidContainer();
        NativeContext(Object player)throws ReflectiveOperationException {this.player=player;inventory=field(player,"inventory","field_71071_by");}
        @Override public Object[] contents(Object expected)throws Exception {
            if(expected!=inventory||field(player,"inventory","field_71071_by")!=inventory){throw new IllegalStateException("合堆玩家背包对象变化");}
            Object value=field(inventory,"mainInventory","field_70462_a");
            if(!(value instanceof Object[])||((Object[])value).length!=36&&((Object[])value).length!=37){throw new IllegalStateException("合堆缺少已认证主背包数组");}
            return (Object[])value;
        }
        @Override public boolean empty(Object unit)throws Exception {return containers.contained(unit)==null&&containers.empty(unit);}
        @Override public boolean stackable(Object unit)throws Exception {
            for(String name:new String[]{"isStackable","func_77985_e"}){
                try{Method method=unit.getClass().getMethod(name);return Boolean.TRUE.equals(method.invoke(unit));}
                catch(NoSuchMethodException absent){/* MCP/SRG别名。 */}
            }
            throw new NoSuchMethodException("isStackable");
        }
    }
    private static Object field(Object target,String... names)throws ReflectiveOperationException {
        for(Class<?> type=target.getClass();type!=null;type=type.getSuperclass()){
            for(String name:names){try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field.get(target);}catch(NoSuchFieldException absent){/* MCP/SRG别名。 */}}
        }
        throw new NoSuchFieldException(names[0]);
    }
}
