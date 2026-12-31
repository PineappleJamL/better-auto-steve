package org.betterautosteve.inventory;

import org.betterautosteve.inventory.GenericInventoryPort.Frame;
import org.betterautosteve.inventory.GenericInventoryPort.Value;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 整件换装仅改本人背包。精确投液另走原有机器事务，不能把换装量记为投料量。 */
public final class BackpackFluidExchange {
    interface Context {
        Object[] contents(Object inventory)throws Exception;
        Endpoint anchor(Endpoint stored)throws Exception;
        Object taggedSample(String identity,int amount)throws Exception;
        boolean stackable(Object unit)throws Exception;
        GenericFluidPort.Tank describe(Object fluid)throws Exception;
    }
    public static final class Request {
        public final int sourceSlot,targetSlot,filledSlot,shellSlot,amountMb,targetInitialMb,tailMb;
        public final String identity;
        public final List<Stack> before,after;
        private final Endpoint anchor;
        private final List<Integer> reserved;
        private final String actionId=UUID.randomUUID().toString();
        private Request(Frame bag,List<Integer> reserved,String identity,int tail,Plan plan){
            this.anchor=bag.endpoint;this.reserved=Collections.unmodifiableList(new ArrayList<>(reserved));this.identity=identity;
            before=stacks(bag.values);after=stacks(plan.values);
            sourceSlot=plan.source;targetSlot=plan.target;shellSlot=plan.shell;filledSlot=plan.filled;
            tailMb=tail;amountMb=plan.amount;targetInitialMb=plan.initial;
        }
        public Map<String,Object> toData(){
            return record("kind","BACKPACK_FLUID_EXCHANGE","actionId",actionId,"backpack",anchor.toData(),
                    "sourceSlot",sourceSlot,"targetSlot",targetSlot,"filledSlot",filledSlot,"shellSlot",shellSlot,
                    "fluidIdentity",identity,"amountMb",amountMb,"targetInitialMb",targetInitialMb,"tailMb",tailMb,
                    "before",data(before),"expectedAfter",data(after),"privateReserved",reserved);
        }
    }
    public static final class Result {
        public final boolean confirmed;
        public final Map<String,Object> evidence;
        public final List<Stack> operationBefore,backpackAfter;
        private Result(Request request,boolean confirmed,List<Stack> before,List<Stack> actual,String reason){
            this.confirmed=confirmed;operationBefore=before;backpackAfter=actual;
            evidence=record("request",request.toData(),"confirmed",confirmed,"before",data(request.before),
                    "operationBefore",before==null?null:data(before),"after",actual==null?null:data(actual),"reason",reason);
        }
    }
    private static final class Plan {
        final int source,target,amount,initial;
        final List<Value> values;
        final Object[] raw;
        final Map<Integer,Object> guards=new LinkedHashMap<>();
        int shell,filled;
        Plan(Frame bag,int source,int target,int amount,int initial){
            this.source=source;this.target=target;this.amount=amount;this.initial=initial;
            values=new ArrayList<>(bag.values);raw=bag.raw.clone();
        }
    }
    private final GenericInventoryPort items;
    private final GenericFluidContainer api;
    private final Context context;
    private final String worldKey;
    private final Thread owner=Thread.currentThread();
    private Request prepared;
    private boolean unknown,discarded;
    private boolean lacksSpace;
    /** 仅供本次只读准备失败后区分无接收件和已有接收件但无法落位。 */
    public boolean lacksSpace(){return lacksSpace;}

    public BackpackFluidExchange(Object player,String worldKey)throws ReflectiveOperationException {
        this(player,worldKey,null);
    }
    public BackpackFluidExchange(Object player,String worldKey,GenericFluidTransfer transfer)throws ReflectiveOperationException {
        this(new GenericInventoryPort(player,worldKey),new GenericFluidContainer(),new NativeContext(player,transfer),worldKey);
    }
    BackpackFluidExchange(GenericInventoryPort items,GenericFluidContainer api,Context context,String worldKey){
        this.items=items;this.api=api;this.context=context;this.worldKey=worldKey;
    }
    public boolean needsRescan(){return unknown;}
    public void discard(){checkThread();discarded=true;prepared=null;}

    public Request prepare(Endpoint anchor,List<Integer> reserved,List<Stack> expected,String identity,int sourceSlot,int tailMb)throws Exception {
        lacksSpace=false;
        Frame bag=read(anchor,reserved,expected,sourceSlot,tailMb);
        Object[] array=context.contents(bag.inventory);
        Plan plan=scan(bag,reserved,identity,sourceSlot,tailMb,-1);
        verify(bag,array,bag.values,bag.raw);
        if(plan==null){return null;}
        prepared=new Request(bag,reserved,identity,tailMb,plan);
        return prepared;
    }

    /** 只读预演从储罐取整份后的真实背包落位，再用同一换装逻辑证明能留下余液。 */
    public boolean canSplitFill(Endpoint anchor,List<Integer> reserved,List<Stack> before,String identity,
            int emptySlot,int wholeMb,int tailMb)throws Exception {
        Frame bag=read(anchor,reserved,before,emptySlot,tailMb);
        if(wholeMb<=tailMb||reserved.get(emptySlot)!=0||bag.raw[emptySlot]==null){return false;}
        Object[] array=context.contents(bag.inventory);
        Object unit=items.copy(bag.raw[emptySlot],1,bag.values.get(emptySlot)),guard=items.freeze(unit);
        Object fluid=sample(identity,wholeMb);
        Object full=fluid==null?null:fill(unit,fluid,identity,wholeMb,0);
        boolean possible=false;
        if(full!=null){
            Plan projected=new Plan(bag,emptySlot,emptySlot,wholeMb,0);
            remove(projected,emptySlot);
            int location=place(projected,reserved,emptySlot,full,true);
            if(location>=0){
                permit(bag,projected);
                Frame after=new Frame(anchor,bag.inventory,projected.raw,bag.guards,projected.values,bag.limit,bag.accessible,bag.virtualOwner);
                GenericFluidContainer.Result direct=api.probeDrain(full,tailMb);
                possible=direct==null?scan(after,reserved,identity,location,tailMb,-1)!=null
                        :direct.after!=null&&(after.values.get(location).count==1||hasFreeSlot(after,reserved));
            }
        }
        stable(guard);verify(bag,array,bag.values,bag.raw);
        return possible;
    }
    private static boolean hasFreeSlot(Frame bag,List<Integer> reserved){
        for(int i=0;i<36;i++){if(bag.raw[i]==null&&reserved.get(i)==0){return true;}}
        return false;
    }

    /** 调用者已按任务范围筛选仓槽；这里只验证实际单件能完整接收且按缺口排出。 */
    public boolean acceptsExchange(Endpoint stored,String identity,int amountMb,int tailMb)throws Exception {
        requireActive();
        if(!GenericInventoryPort.endpoint(stored)||!worldKey.equals(stored.worldKey)||stored.inventorySlots<=0
                ||tailMb<1||amountMb<=tailMb){return false;}
        items.begin();Frame bag=items.frame(context.anchor(stored));Object[] array=context.contents(bag.inventory);
        Frame storage=items.frame(stored);
        Value value=storage.values.get(stored.slot);
        if(value.count<1){verify(bag,array,bag.values,bag.raw);return false;}
        Object unit=items.copy(storage.raw[stored.slot],1,value),guard=items.freeze(unit);
        boolean allowed=items.permitted(storage,bag,unit);
        Object fluid=allowed?sample(identity,amountMb):null;
        boolean accepted=fluid!=null&&fill(unit,fluid,identity,amountMb,tailMb)!=null;
        if(!items.matches(storage,-1,null)||!items.stableFrames(storage,-1,bag,-1)){
            throw new IllegalStateException("换装接收件核验期间共享仓或背包已变化");
        }
        stable(guard);verify(bag,array,bag.values,bag.raw);
        return accepted;
    }
    private Object sample(String identity,int amount)throws Exception {
        if(identity==null){return null;}
        Object fluid;
        if(identity.endsWith(":null")){
            int start=identity.indexOf(':')+1,end=identity.length()-5;
            if(start<2||start>=end){return null;}
            String name=identity.substring(start,end);
            if(!identity.equals(name.length()+":"+name+":null")){return null;}
            fluid=api.fluid(name,amount);
        }else{
            fluid=context.taggedSample(identity,amount);
        }
        if(fluid==null){return null;}
        GenericFluidPort.Tank actual=context.describe(fluid);
        if(!identity.equals(actual.identity)||amount!=actual.amountMb){throw new IllegalStateException("换装样本流体或数量变化");}
        return fluid;
    }

    private Frame read(Endpoint anchor,List<Integer> reserved,List<Stack> expected,int slot,int tail)throws Exception {
        requireActive();
        if(prepared!=null){throw new IllegalStateException("前一换装请求尚未确认或取消");}
        if(anchor==null||anchor.playerUuid==null||!worldKey.equals(anchor.worldKey)||anchor.slot!=0||anchor.side!=-1
                ||anchor.adapterVersion!=1||!NearbyInventoryAdapter.BACKPACK.equals(anchor.adapter)||anchor.inventorySlots!=0
                ||reserved==null||reserved.size()!=36||expected==null||expected.size()!=36||slot<0||slot>=36||tail<1){
            throw new IllegalArgumentException("换装需要本人完整背包、保留量和精确缺口");
        }
        items.begin();Frame bag=items.frame(anchor);
        List<Stack> actual=stacks(bag.values);
        for(int i=0;i<36;i++){
            Integer count=reserved.get(i);
            if(count==null||count<0||count>64){throw new IllegalArgumentException("换装保留数量无效");}
            Stack old=expected.get(i),current=actual.get(i);
            if(current.sameValue(old)){continue;}
            // 新出现的接收件可能尚未分配保留量，不能按旧计划直接使用。
            if(i==slot||count>0||old.slotLimit!=current.slotLimit||current.count>0&&carrier(bag,i)){
                throw new GenericInventoryPort.BackpackChangedException(i,old.item);
            }
        }
        return bag;
    }

    private boolean carrier(Frame bag,int slot)throws Exception {
        Object unit=items.copy(bag.raw[slot],1,bag.values.get(slot)),guard=items.freeze(unit);
        boolean carrier=api.contained(unit)!=null||api.empty(unit);
        stable(guard);return carrier;
    }

    private Plan scan(Frame bag,List<Integer> reserved,String identity,int source,int tail,int onlyTarget)throws Exception {
        if(bag.values.get(source).count<=reserved.get(source)){return null;}
        Object unit=items.copy(bag.raw[source],1,bag.values.get(source)),guard=items.freeze(unit);
        GenericFluidPort.Tank liquid=contents(unit);
        if(liquid==null||!liquid.identity.equals(identity)||liquid.amountMb<=tail||api.probeDrain(unit,tail)!=null){
            stable(guard);return null;
        }
        GenericFluidContainer.Result drained=api.probeDrain(unit,liquid.amountMb);
        stable(guard);
        if(drained==null||drained.after==null){return null;}
        Object shellGuard=items.freeze(drained.after);
        if(contents(drained.after)!=null||items.describe(drained.after,bag.limit).count!=1){
            throw new IllegalStateException("换装整件排空后的返还物异常");
        }
        for(int target=0;target<36;target++){
            if(target==source||onlyTarget>=0&&target!=onlyTarget||bag.values.get(target).count<=reserved.get(target)){continue;}
            Object receiver=items.copy(bag.raw[target],1,bag.values.get(target)),receiverGuard=items.freeze(receiver);
            Object filled=fill(receiver,drained.fluid,identity,liquid.amountMb,tail);
            stable(receiverGuard);stable(shellGuard);stable(guard);
            if(filled==null){continue;}
            int initial=contents(filled).amountMb-liquid.amountMb;
            Plan plan=new Plan(bag,source,target,liquid.amountMb,initial);
            // 先拆出两件，再分别安置空壳与已装液的单件，绝不把余液并入无法单独排出的堆。
            remove(plan,source);remove(plan,target);
            plan.shell=place(plan,reserved,source,drained.after,true);
            if(plan.shell<0){lacksSpace=true;continue;}
            plan.filled=place(plan,reserved,target,filled,false);
            if(plan.filled<0){lacksSpace=true;continue;}
            permit(bag,plan);
            return plan;
        }
        return null;
    }

    private Object fill(Object receiver,Object fluid,String identity,int amount,int tail)throws Exception {
        GenericFluidPort.Tank prior=contents(receiver);
        if(prior==null?!api.empty(receiver):!identity.equals(prior.identity)){return null;}
        int initial=prior==null?0:prior.amountMb;
        int remaining=api.capacity(fluid,receiver)-initial;
        GenericFluidPort.Tank sample=context.describe(fluid);
        if(!identity.equals(sample.identity)||sample.amountMb!=amount){throw new IllegalStateException("容量查询改变换装流体");}
        if(remaining<amount){return null;}
        Object filled=api.probeFill(fluid,receiver);
        if(filled==null){return null;}
        Object guard=items.freeze(filled);
        GenericFluidPort.Tank actual=contents(filled);
        stable(guard);
        if(actual==null||!identity.equals(actual.identity)||actual.amountMb<=initial||actual.amountMb-initial>amount){
            throw new IllegalStateException("换装结果身份或数量不守恒");
        }
        if(actual.amountMb-initial!=amount){return null;}
        if(tail>0){
            GenericFluidContainer.Result split=api.probeDrain(filled,tail);
            stable(guard);
            if(split==null||split.after==null){return null;}
        }
        return filled;
    }

    private GenericFluidPort.Tank contents(Object unit)throws Exception {
        Object fluid=api.contained(unit);return fluid==null?null:context.describe(fluid);
    }
    private void remove(Plan plan,int slot)throws Exception {
        Value old=plan.values.get(slot);
        plan.raw[slot]=items.copy(plan.raw[slot],old.count-1,old);
        plan.values.set(slot,old.withCount(old.count-1));plan.guards.put(slot,items.freeze(plan.raw[slot]));
    }
    private int place(Plan plan,List<Integer> reserved,int original,Object result,boolean merge)throws Exception {
        Value unit=items.describe(result,plan.values.get(original).slotLimit);
        if(unit.count!=1){throw new IllegalStateException("换装只能返回单件容器");}
        int slot=-1;
        if(merge){
            for(int i=0;i<36;i++){
                Value v=plan.values.get(i);
                if(i!=original&&reserved.get(i)==0&&unit.item.equals(v.item)&&unit.stackLimit==v.stackLimit&&v.count<Math.min(v.stackLimit,v.slotLimit)){
                    // 整份取液预演沿用联合事务的落位。真正换装合并空壳还需核实原生堆叠许可。
                    if(plan.source!=plan.target){
                        Object other=items.copy(plan.raw[i],1,v),guard=items.freeze(other),resultGuard=items.freeze(result);
                        boolean allowed=context.stackable(result)&&context.stackable(other);
                        stable(guard);stable(resultGuard);
                        if(!allowed){continue;}
                    }
                    slot=i;break;
                }
            }
        }
        if(slot<0&&plan.values.get(original).count==0){slot=original;}
        if(slot<0){
            for(int i=0;i<36;i++){if(reserved.get(i)==0&&plan.values.get(i).count==0){slot=i;break;}}
        }
        if(slot<0){return -1;}
        Value next=unit.withCount(plan.values.get(slot).count+1);
        plan.raw[slot]=items.copy(result,next.count,unit);
        plan.values.set(slot,next);plan.guards.put(slot,items.freeze(plan.raw[slot]));
        return slot;
    }
    private void permit(Frame bag,Plan plan)throws Exception {
        for(int slot:plan.guards.keySet()){
            Frame endpoint=at(bag,slot);
            for(Object subject:new Object[]{bag.raw[slot],plan.raw[slot]}){
                if(subject==null){continue;}
                Value value=items.describe(subject,bag.limit);
                Object copy=items.copy(subject,1,value),guard=items.freeze(copy);
                if(!items.permitted(endpoint,endpoint,copy)){throw new IllegalStateException("原生背包不允许换装");}
                stable(guard);
            }
        }
        for(Object guard:plan.guards.values()){stable(guard);}
    }

    public Result execute(Request request,GenericFluidTransfer.PendingScope pending)throws Exception {
        requireActive();
        if(request==null||request!=prepared||pending==null){throw new IllegalStateException("换装请求无效、已使用或不属于当前轮次");}
        prepared=null;items.begin();
        Frame bag;Object[] array;List<Stack> before=null;
        try{
            bag=items.frame(request.anchor);array=context.contents(bag.inventory);before=stacks(bag.values);
            pending.requireDurablePending(request.toData());requireActive();
            verify(bag,array,bag.values,bag.raw);
        }catch(Exception|LinkageError failure){return unknown(request,before,failure);}
        // 已落盘的源件、接收件、返还物位置与保留量不能替换。其他槽只沿用当刻实物。
        List<Stack> expected=new ArrayList<>(before);
        int[] affected={request.sourceSlot,request.targetSlot,request.shellSlot,request.filledSlot};
        for(int slot:affected){expected.set(slot,request.after.get(slot));}
        for(int slot=0;slot<36;slot++){
            Stack old=request.before.get(slot),current=before.get(slot);
            if(old.sameValue(current)){continue;}
            boolean earlierEmpty=old.count>0&&current.count==0
                    &&(slot<request.shellSlot&&request.before.get(request.shellSlot).count==0
                    ||slot<request.filledSlot&&request.before.get(request.filledSlot).count==0);
            if(request.reserved.get(slot)>0||old.slotLimit!=current.slotLimit||earlierEmpty||related(request,affected,slot,current)){
                throw new GenericInventoryPort.BackpackChangedException(slot,old.item);
            }
        }
        try{
            Plan plan=scan(bag,request.reserved,request.identity,request.sourceSlot,request.tailMb,request.targetSlot);
            if(plan==null||plan.amount!=request.amountMb||plan.initial!=request.targetInitialMb||plan.shell!=request.shellSlot
                    ||plan.filled!=request.filledSlot||!same(plan.values,expected)){
                throw new IllegalStateException("换装前重新试排的空壳、余液或落位变化");
            }
            List<Value> middle=new ArrayList<>(bag.values);Object[] raw=bag.raw.clone();
            for(int slot:plan.guards.keySet()){
                pending.requireDurablePending(request.toData());requireActive();permit(bag,plan);
                verify(bag,array,middle,raw);requireActive();
                for(Object guard:plan.guards.values()){stable(guard);}
                items.insert(at(bag,slot),plan.raw[slot]);
                middle.set(slot,plan.values.get(slot));raw[slot]=plan.raw[slot];
                verify(bag,array,middle,raw);
            }
            items.dirty(at(bag,plan.source),at(bag,plan.target));
            verify(bag,array,plan.values,plan.raw);requireActive();
            return new Result(request,true,before,stacks(plan.values),"");
        }catch(Exception|LinkageError failure){return unknown(request,before,failure);}
    }
    private static boolean related(Request request,int[] affected,int slot,Stack current){
        Stack previous=request.before.get(slot);
        for(int bound:affected){
            if(slot==bound){return true;}
            String input=request.before.get(bound).item,output=request.after.get(bound).item;
            if(input!=null&&(input.equals(previous.item)||input.equals(current.item))
                    ||output!=null&&(output.equals(previous.item)||output.equals(current.item))){return true;}
        }
        return false;
    }
    private Result unknown(Request request,List<Stack> before,Throwable failure){
        unknown=true;List<Stack> actual=null;
        try{actual=stacks(items.frame(request.anchor).values);}catch(Exception|LinkageError unavailable){/* 无法重读仍保留未知。 */}
        return new Result(request,false,before,actual,failure.getMessage()==null?failure.getClass().getSimpleName():failure.getMessage());
    }
    private void verify(Frame original,Object[] array,List<Value> expected,Object[] raw)throws Exception {
        Frame fresh=items.frame(original.endpoint);
        if(fresh.inventory!=original.inventory||fresh.limit!=original.limit||!Arrays.equals(fresh.accessible,original.accessible)
                ||fresh.raw.length!=36||!fresh.values.equals(expected)||context.contents(original.inventory)!=array){
            throw new IllegalStateException("换装期间完整背包、数组、布局或权限变化");
        }
        for(int i=0;i<36;i++){
            if(fresh.raw[i]!=raw[i]||!items.stable(fresh.guards[i])){throw new IllegalStateException("换装期间原生槽位变化");}
        }
        if(!items.stableFrames(original,-1,original,-1)||context.contents(original.inventory)!=array){
            throw new IllegalStateException("换装回调改变原始物品、背包数组或权限");
        }
        for(int i=0;i<36;i++){if(array[i]!=raw[i]){throw new IllegalStateException("换装期间背包引用变化");}}
    }
    private void stable(Object guard)throws Exception {
        if(!items.stable(guard)){throw new IllegalStateException("换装隔离副本已变化");}
    }
    private void checkThread(){if(Thread.currentThread()!=owner){throw new IllegalStateException("换装只能在原服务端线程执行");}}
    private void requireActive(){checkThread();if(discarded||unknown){throw new IllegalStateException("换装轮次已终止或未知，禁止重发");}}
    private static Frame at(Frame bag,int slot){
        Endpoint endpoint=Endpoint.player(bag.endpoint.worldKey,bag.endpoint.dimension,bag.endpoint.playerUuid,NearbyInventoryAdapter.BACKPACK,1,slot);
        return new Frame(endpoint,bag.inventory,bag.raw,bag.guards,bag.values,bag.limit,bag.accessible,bag.virtualOwner);
    }
    private static List<Stack> stacks(List<Value> values){
        List<Stack> result=new ArrayList<>(values.size());
        for(Value v:values){result.add(new Stack(v.item,v.count,v.stackLimit,v.slotLimit));}
        return Collections.unmodifiableList(result);
    }
    private static boolean same(List<Value> values,List<Stack> expected){
        List<Stack> actual=stacks(values);
        for(int i=0;i<36;i++){if(!actual.get(i).sameValue(expected.get(i))){return false;}}
        return true;
    }
    private static List<Map<String,Object>> data(List<Stack> values){
        List<Map<String,Object>> data=new ArrayList<>(values.size());
        for(Stack stack:values){data.add(stack.toData());}
        return Collections.unmodifiableList(data);
    }
    private static Map<String,Object> record(Object... pairs){
        Map<String,Object> data=new LinkedHashMap<>();
        for(int i=0;i<pairs.length;i+=2){data.put((String)pairs[i],pairs[i+1]);}
        return Collections.unmodifiableMap(data);
    }
    private static final class NativeContext implements Context {
        final Object player,inventory;
        final GenericFluidTransfer transfer;
        final Class<?> fluidType=Class.forName("net.minecraftforge.fluids.FluidStack");
        final Class<?> registry=Class.forName("net.minecraftforge.fluids.FluidRegistry");
        final Method fluidOf=fluidType.getMethod("getFluid"),fluidName=registry.getMethod("getFluidName",Class.forName("net.minecraftforge.fluids.Fluid")),
                fluidByName=registry.getMethod("getFluid",String.class);
        NativeContext(Object player,GenericFluidTransfer transfer)throws ReflectiveOperationException {
            this.player=player;this.transfer=transfer;inventory=GenericInventoryPort.field(player,"inventory","field_71071_by");
        }
        @Override public Object taggedSample(String identity,int amount)throws Exception {
            return transfer==null?null:transfer.exchangeSample(identity,amount);
        }
        @Override public boolean stackable(Object unit)throws Exception {
            return Boolean.TRUE.equals(GenericInventoryPort.call(unit,new Class<?>[0],new Object[0],"isStackable","func_77985_e"));
        }
        @Override public Endpoint anchor(Endpoint stored)throws Exception {
            String uuid=String.valueOf(GenericInventoryPort.field(player,"entityUniqueID","field_96093_i"));
            return Endpoint.player(stored.worldKey,stored.dimension,uuid,NearbyInventoryAdapter.BACKPACK,1,0);
        }
        @Override public Object[] contents(Object expected)throws Exception {
            if(expected!=inventory||GenericInventoryPort.field(player,"inventory","field_71071_by")!=inventory){
                throw new IllegalStateException("换装玩家背包对象变化");
            }
            Object value=GenericInventoryPort.field(inventory,"mainInventory","field_70462_a");
            if(!(value instanceof Object[])||((Object[])value).length!=36&&((Object[])value).length!=37){
                throw new IllegalStateException("换装缺少已认证主背包数组");
            }
            return (Object[])value;
        }
        @Override public GenericFluidPort.Tank describe(Object fluid)throws Exception {
            if(fluid==null||fluid.getClass()!=fluidType){throw new IllegalArgumentException("缺少完整流体样本");}
            Object registered=fluidOf.invoke(fluid);String name=(String)fluidName.invoke(null,registered);
            if(name==null||fluidByName.invoke(null,name)!=registered){throw new IllegalArgumentException("换装流体注册身份变化");}
            int amount=(Integer)GenericInventoryPort.field(fluid,"amount");
            return new GenericFluidPort.Tank(name,GenericFluidPort.canonicalTag(GenericInventoryPort.field(fluid,"tag")),amount,amount);
        }
    }
}
