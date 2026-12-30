package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** GT正规虚拟电路设置；只有ghost槽可变化，实体库存和背包始终守恒。 */
public final class GtVirtualCircuit {
    public static final String ADAPTER="gt-virtual-circuit";
    public static final int MIN_SETTING=0,MAX_SETTING=24;
    private static final int MAX_READ_RETRIES=2;
    interface Access {
        State capture(Endpoint endpoint)throws Exception;
        default State pollCapture(Endpoint endpoint)throws Exception {return capture(endpoint);}
        default void discardCapture(){ }
        boolean stable(State state)throws Exception;
        default boolean current(State state)throws Exception {return stable(state);}
        void set(State state,int setting)throws Exception;
        void changed(State state)throws Exception;
    }
    static final class State {
        final Object tile,meta;
        final int setting;
        final Map<String,Object> invariant;
        final Object nativeState;
        State(Object tile,Object meta,int setting,Map<String,Object> invariant,Object nativeState){
            if(tile==null||meta==null||setting<0||setting>MAX_SETTING||invariant==null){throw new IllegalArgumentException("虚拟电路状态无效");}
            this.tile=tile;this.meta=meta;this.setting=setting;this.invariant=invariant;this.nativeState=nativeState;
        }
        boolean occupied(){
            if(!(nativeState instanceof NativeState)){return setting!=0;}
            NativeState snapshot=(NativeState)nativeState;
            return snapshot.raw[snapshot.ghost]!=null;
        }
        Map<String,Object> toData(){return data("setting",setting,"occupied",occupied(),"resources",invariant);}
    }
    public static final class Request {
        public final Endpoint endpoint;
        public final int before,setting;
        private final String actionId=UUID.randomUUID().toString();
        private final State observed;
        private Request(Endpoint endpoint,int setting,State observed){this.endpoint=endpoint;this.setting=setting;this.observed=observed;before=observed.setting;}
        // GT 以 -1 表示空槽。界面上的 0 是清除操作，遗留的 0 号虚拟栈仍需真正清空。
        public boolean changesSetting(){return before!=setting||setting==0&&observed.occupied();}
        public Map<String,Object> toData(){return data("kind","GT_VIRTUAL_CIRCUIT","actionId",actionId,
                "endpoint",endpoint.toData(),"before",observed.toData(),"setting",setting);}
    }
    public static final class Result {
        public final boolean confirmed,notWritten;
        public final Map<String,Object> evidence;
        private Result(Request request,boolean confirmed,State after,String reason){this(request,confirmed,request.observed,after,reason);}
        private Result(Request request,boolean confirmed,State operationBefore,State after,String reason){
            this(request,confirmed,operationBefore,after,reason,false);
        }
        private Result(Request request,boolean confirmed,State operationBefore,State after,String reason,boolean notWritten){
            this.confirmed=confirmed;this.notWritten=notWritten;evidence=data("request",request.toData(),"confirmed",confirmed,"notWritten",notWritten,
                    "before",request.observed.toData(),"operationBefore",operationBefore==null?null:operationBefore.toData(),
                    "after",after==null?null:after.toData(),"reason",reason);
        }
    }
    private final Access access;
    private final String worldKey;
    private final Thread owner=Thread.currentThread();
    private Request prepared;
    private Preparation preparation;
    private Execution execution;
    private boolean attempted,unknown,discarded;
    public GtVirtualCircuit(Object player,String worldKey)throws ReflectiveOperationException {this(new NativeAccess(player,worldKey),worldKey);}
    GtVirtualCircuit(Access access,String worldKey){
        if(access==null||worldKey==null||worldKey.isEmpty()){throw new IllegalArgumentException("缺少编程电路执行上下文");}
        this.access=access;this.worldKey=worldKey;
    }
    public boolean needsRescan(){return unknown;}
    public void discard(){checkThread();discarded=true;prepared=null;preparation=null;execution=null;access.discardCapture();}
    /** 配置页只确认能力和现有编号，不创建动作、不写入机器。 */
    public Map<String,Object> observe(Endpoint endpoint)throws Exception {
        requireActive();validate(endpoint,0);
        State first=access.capture(endpoint);verify(first,access.capture(endpoint),first.setting);
        return data("station",endpoint.toData(),"setting",first.setting,"minimum",MIN_SETTING,"maximum",MAX_SETTING,
                "capability","GT virtual configuration circuit");
    }
    public Request prepare(Endpoint endpoint,int setting)throws Exception {
        requireActive();validate(endpoint,setting);
        if(preparation!=null||execution!=null){throw new IllegalStateException("电路分帧观察尚未结束");}
        if(prepared!=null&&!attempted){throw new IllegalStateException("前一电路设置尚未完成或取消");}
        State before=access.capture(endpoint);verify(before,access.capture(endpoint),before.setting);
        prepared=new Request(endpoint,setting,before);attempted=false;return prepared;
    }
    /** null只表示尚无两份完整观察，准备阶段始终不修改机器。 */
    public Request pollPrepare(Endpoint endpoint,int setting)throws Exception {
        requireActive();validate(endpoint,setting);
        if(execution!=null||prepared!=null&&!attempted){throw new IllegalStateException("前一电路设置尚未完成或取消");}
        if(preparation==null){preparation=new Preparation(endpoint,setting);}
        Preparation active=preparation;
        if(active.setting!=setting||!active.endpoint.toData().equals(endpoint.toData())){preparation=null;access.discardCapture();throw new IllegalStateException("分帧准备目标发生变化");}
        try{
            while(true){
                State next=access.pollCapture(endpoint);if(next==null){return null;}
                if(active.first==null){active.first=next;continue;}
                verifyPreparation(active.first,next,active.first.setting);
                prepared=new Request(endpoint,setting,next);attempted=false;preparation=null;return prepared;
            }
        }catch(Exception|LinkageError error){
            access.discardCapture();
            if(error instanceof GenericInventoryPort.BackpackChangedException&&active.retries++<MAX_READ_RETRIES){
                active.first=null;return null;
            }
            preparation=null;throw error;
        }
    }
    private static final class Preparation {
        final Endpoint endpoint;final int setting;State first;int retries;
        Preparation(Endpoint endpoint,int setting){this.endpoint=endpoint;this.setting=setting;}
    }
    private static final class Execution {
        final Request request;int phase,retries;State before,after;NativeAccess.DescriptionRead description;
        Execution(Request request){this.request=request;}
    }
    private void validate(Endpoint endpoint,int setting){
        if(endpoint==null||!worldKey.equals(endpoint.worldKey)||endpoint.playerUuid!=null||!ADAPTER.equals(endpoint.adapter)
                ||endpoint.adapterVersion!=1||endpoint.slot!=0||endpoint.side!=-1||endpoint.inventorySlots!=0
                ||endpoint.y<0||endpoint.y>255||Math.abs((long)endpoint.x)>29999984||Math.abs((long)endpoint.z)>29999984
                ||setting<MIN_SETTING||setting>MAX_SETTING){throw new IllegalArgumentException("编程电路须选择功能方块，编号为0到24（0清除）");}
    }
    public Result execute(Request request,GenericFluidTransfer.PendingScope pending)throws Exception {
        requireActive();
        if(preparation!=null||execution!=null){throw new IllegalStateException("电路分帧观察尚未结束");}
        if(request==null||request!=prepared||attempted||pending==null){throw new IllegalStateException("虚拟电路请求不存在或已执行");}
        if(access instanceof NativeAccess){
            Result result=null;int polls=0;
            while(result==null&&polls++<8*4096+2048){result=pollExecute(request,pending);}
            if(result==null){unknown=true;execution=null;access.discardCapture();throw new IllegalStateException("虚拟电路同步提交超过有限步骤");}
            return result;
        }
        attempted=true;State after=null;boolean entered=false;
        try{
            pending.requireDurablePending(request.toData());requireActive();
            verify(request.observed,access.capture(request.endpoint),request.before);
            pending.requireDurablePending(request.toData());requireActive();
            verify(request.observed,access.capture(request.endpoint),request.before);
            // 读取期间玩家可能停止任务；原生setter前最后再次核对本轮写前许可。
            pending.requireDurablePending(request.toData());requireActive();
            if(!access.current(request.observed)){throw new IllegalStateException("虚拟电路最后许可核对后资源发生变化");}
            if(request.changesSetting()){entered=true;access.set(request.observed,request.setting);}
            after=access.capture(request.endpoint);verify(request.observed,after,request.setting);
            if(request.changesSetting()){access.changed(after);}
            after=access.capture(request.endpoint);verify(request.observed,after,request.setting);
            return new Result(request,true,after,"");
        }catch(Exception|LinkageError error){
            unknown=entered;
            try{after=access.capture(request.endpoint);}catch(Exception|LinkageError unavailable){/* 不能读取时仍保留写前事实。 */}
            String reason=error.getMessage();return new Result(request,false,request.observed,after,reason==null?error.getClass().getSimpleName():reason,!entered);
        }
    }
    /** 写前许可每片重核；setter阶段一旦推进，后续等待绝不再次执行。 */
    public Result pollExecute(Request request,GenericFluidTransfer.PendingScope pending)throws Exception {
        requireActive();
        if(request==null||request!=prepared||pending==null||preparation!=null
                ||execution==null&&attempted||execution!=null&&execution.request!=request){
            throw new IllegalStateException("虚拟电路请求不存在或已执行");
        }
        if(execution==null){attempted=true;execution=new Execution(request);}
        Execution active=execution;
        if(access instanceof NativeAccess){return pollNativeExecute(active,pending,(NativeAccess)access);}
        try{
            while(true){
                pending.requireDurablePending(request.toData());requireActive();
                if(active.phase==2){
                    // setter紧邻完整原生fence，跨tick读取不能代替最终写前许可。
                    pending.requireDurablePending(request.toData());requireActive();
                    if(!access.current(request.observed)){throw new IllegalStateException("虚拟电路最后许可核对后资源发生变化");}
                    active.phase=3;
                    if(request.changesSetting()){access.set(request.observed,request.setting);}
                    continue;
                }
                State next=access.pollCapture(request.endpoint);if(next==null){return null;}
                if(active.phase<2){verify(request.observed,next,request.before);active.phase++;continue;}
                active.after=next;verify(request.observed,next,request.setting);
                if(active.phase==3){
                    active.phase=4;if(request.changesSetting()){access.changed(next);}continue;
                }
                execution=null;return new Result(request,true,next,"");
            }
        }catch(Exception|LinkageError error){
            unknown=active.phase>=3&&request.changesSetting();execution=null;access.discardCapture();
            String reason=error.getMessage();return new Result(request,false,request.observed,active.after,reason==null?error.getClass().getSimpleName():reason,!unknown);
        }
    }
    private Result pollNativeExecute(Execution active,GenericFluidTransfer.PendingScope pending,NativeAccess nativeAccess)throws Exception {
        Request request=active.request;boolean checking=false;
        try{
            NativeAccess.Backpack live=nativeAccess.new Backpack();
            pending.requireDurablePending(request.toData());requireActive();
            if(!live.unchanged()){throw new IllegalStateException("虚拟电路许可回调改变背包");}
            if(active.phase<2){
                checking=true;State next=nativeAccess.pollCapture(request.endpoint);
                if(next==null){return null;}
                verifyPreparation(request.observed,next,request.before);active.phase++;return null;
            }
            if(active.phase==2){
                // 实际提交另拍同tick完整快照，WAL中原观察不因机器正常加工而改写。
                checking=true;active.before=nativeAccess.snapshotCurrent(request.observed);checking=false;
                pending.requireDurablePending(request.toData());requireActive();
                checking=true;
                if(!nativeAccess.current(active.before)){throw new IllegalStateException("虚拟电路最后许可核对后资源发生变化");}
                requireActive();checking=false;active.phase=3;
                if(request.changesSetting()){nativeAccess.set(active.before,request.setting);}
                active.after=nativeAccess.readBack(active.before,request.setting);
                if(request.changesSetting()){nativeAccess.changed(active.after);}
                active.after=nativeAccess.readBack(active.before,request.setting);
                active.description=nativeAccess.new DescriptionRead(active.before,active.after);active.phase=4;
            }
            // 此后只描述已隔离副本；跨tick加工不能污染已完成的即时写后证据。
            State described=active.description.poll();if(described==null){return null;}
            active.before=described;
            active.after=new State(active.after.tile,active.after.meta,active.after.setting,described.invariant,active.after.nativeState);
            execution=null;return new Result(request,true,active.before,active.after,"");
        }catch(Exception|LinkageError error){
            nativeAccess.discardCapture();
            // 只重做未写入的读取，许可拒绝、同片篡改和 setter 以后的任何失败都不能重试。
            if(checking&&active.phase<3&&error instanceof GenericInventoryPort.BackpackChangedException&&active.retries++<MAX_READ_RETRIES){
                active.before=null;active.phase=0;return null;
            }
            unknown=active.phase>=3&&request.changesSetting();execution=null;
            // 副本尚未描述完整时不把旧请求的资源冒充即时动作前后证据。
            String reason=error.getMessage();return new Result(request,false,null,null,reason==null?error.getClass().getSimpleName():reason,!unknown);
        }
    }
    private void verifyPreparation(State before,State actual,int setting)throws Exception {
        if(access instanceof NativeAccess){
            if(before.tile!=actual.tile||before.meta!=actual.meta||actual.setting!=setting
                    ||!((NativeAccess)access).sameScope(before,actual)){
                throw new IllegalStateException("虚拟电路准备期间目标、所有权、权限、背包或配置发生变化");
            }
        }else{verify(before,actual,setting);}
    }
    private void verify(State before,State actual,int setting)throws Exception {
        if(before.tile!=actual.tile||before.meta!=actual.meta||actual.setting!=setting||!before.invariant.equals(actual.invariant)
                ||before.setting==setting&&before.occupied()!=actual.occupied()
                ||!access.stable(before)||!access.current(actual)){
            throw new IllegalStateException("虚拟电路设置期间目标、所有权、权限或完整实体库存发生变化");
        }
    }
    private void checkThread(){if(Thread.currentThread()!=owner){throw new IllegalStateException("编程电路只能在原服务端线程设置");}}
    private void requireActive(){checkThread();if(discarded||unknown){throw new IllegalStateException("虚拟电路轮次已停止或结果未知，不可重放");}}

    static final class NativeAccess implements Access {
        final Object player,world,inventory,uuid,capabilities,defaults;
        final String worldKey;
        final GenericInventoryPort items;
        final Class<?> playerType,stackType,metaType,supportType,ghostType,circuitType;
        private final Method copyMethod,equalMethod;
        private final Field stackTag;
        final Thread owner=Thread.currentThread();
        private CaptureRead reading;
        private InteractionReach.Pose pose;
        private Object knownMeta;private Object[] knownArray;
        NativeAccess(Object player,String worldKey)throws ReflectiveOperationException {
            this(player,worldKey,new GenericInventoryPort(player,worldKey),Class.forName("net.minecraft.entity.player.EntityPlayer"),
                    Class.forName("net.minecraft.item.ItemStack"),Class.forName("gregtech.api.interfaces.metatileentity.IMetaTileEntity"),
                    Class.forName("gregtech.api.interfaces.IConfigurationCircuitSupport"),
                    Class.forName("gregtech.api.util.item.GhostCircuitItemStackHandler"),Class.forName("gregtech.common.items.ItemIntegratedCircuit"));
        }
        NativeAccess(Object player,String worldKey,GenericInventoryPort items,Class<?> playerType,Class<?> stackType,
                Class<?> metaType,Class<?> supportType,Class<?> ghostType,Class<?> circuitType)throws ReflectiveOperationException {
            this.player=player;this.worldKey=worldKey;
            world=field(player,"worldObj","field_70170_p");inventory=field(player,"inventory","field_71071_by");
            uuid=field(player,"entityUniqueID","field_96093_i");capabilities=field(player,"capabilities","field_71075_bZ");
            defaults=field(player,"inventoryContainer","field_71069_bz");this.items=items;this.playerType=playerType;this.stackType=stackType;
            this.metaType=metaType;this.supportType=supportType;this.ghostType=ghostType;this.circuitType=circuitType;
            copyMethod=stackMethod("copy","func_77946_l");
            equalMethod=stackMethod("areItemStacksEqual","func_77989_b",stackType,stackType);
            Field tag;
            try{tag=stackType.getField("stackTagCompound");}
            catch(NoSuchFieldException absent){tag=stackType.getField("field_77990_d");}
            stackTag=tag;
        }
        private Method stackMethod(String mcp,String srg,Class<?>... parameters)throws NoSuchMethodException {
            try{return stackType.getMethod(mcp,parameters);}
            catch(NoSuchMethodException absent){return stackType.getMethod(srg,parameters);}
        }
        private void verifyGhost(Object ghost,int config)throws Exception {
            if(ghost==null){
                if(config!=-1){throw new IllegalStateException("GT空虚拟槽与原生电路编号不符");}
                return;
            }
            if(config<0||config>MAX_SETTING
                    ||!circuitType.isInstance(call(ghost,"getItem","func_77973_b"))
                    ||integer(field(ghost,"stackSize","field_77994_a"))!=0
                    ||integer(call(ghost,"getItemDamage","func_77960_j"))!=config
                    ||field(ghost,"stackTagCompound","field_77990_d")!=null){
                throw new IllegalStateException("虚拟电路槽含实体物品或非正规配置，不能覆盖");
            }
        }
        @Override public State capture(Endpoint endpoint)throws Exception {
            if(Thread.currentThread()!=owner){throw new IllegalStateException("GT电路读取线程不符");}
            items.begin();Backpack bag=new Backpack();Object tile=resolve(endpoint),meta=call(tile,"getMetaTileEntity");
            if(!metaType.isInstance(meta)||!supportType.isInstance(meta)||!Boolean.TRUE.equals(call(meta,"allowSelectCircuit"))
                    ||call(meta,"getBaseMetaTileEntity")!=tile){throw new IllegalStateException("该功能方块未开放GT虚拟编程电路");}
            Object handler=call(meta,"getInventoryHandler");int slots=integer(call(handler,"getSlots")),ghost=integer(call(meta,"getCircuitSlot"));
            if(slots<1||slots>4096||ghost<0||ghost>=slots){throw new IllegalStateException("GT虚拟电路槽或库存布局无效");}
            Object ghostHandler=ghostType.getConstructor(metaType).newInstance(meta);
            int setting=integer(call(ghostHandler,"getCircuitConfig"));
            Object arrayValue=call(meta,"getRealInventory");
            if(!(arrayValue instanceof Object[])||((Object[])arrayValue).length!=slots){throw new IllegalStateException("GT虚拟槽缺少正规完整库存观察");}
            Object[] array=(Object[])arrayValue,raw=new Object[slots],guards=new Object[slots];
            List<Map<String,Object>> real=new ArrayList<>();
            for(int slot=0;slot<slots;slot++){
                raw[slot]=call(handler,new Class<?>[]{int.class},new Object[]{slot},"getStackInSlot");
                if(raw[slot]!=array[slot]){throw new IllegalStateException("GT库存处理器与原生库存不一致");}
                guards[slot]=items.freeze(raw[slot]);
                if(slot==ghost){
                    verifyGhost(raw[slot],setting);
                    if(setting==-1){setting=0;}
                    real.add(data("ghostSlot",true));
                }else{
                    int limit=integer(call(handler,new Class<?>[]{int.class},new Object[]{slot},"getSlotLimit"));
                    if(limit<1){throw new IllegalStateException("GT实体槽容量无效");}
                    GenericInventoryPort.Value value=items.describe(raw[slot],limit);
                    real.add(data("item",value.item,"count",value.count,"stackLimit",value.stackLimit,"slotLimit",value.slotLimit));
                }
                items.checkBudget();
            }
            Endpoint anchor=Endpoint.player(worldKey,endpoint.dimension,uuid.toString(),NearbyInventoryAdapter.BACKPACK,1,0);
            GenericInventoryPort.Frame frame=items.frame(anchor);bag.limit=frame.limit;
            List<Map<String,Object>> backpack=new ArrayList<>();
            for(GenericInventoryPort.Value value:frame.values){backpack.add(description(value));}
            Map<String,Object> identity=identity(tile,meta,handler,endpoint,ghost,slots);
            if(resolve(endpoint)!=tile||call(tile,"getMetaTileEntity")!=meta||call(meta,"getInventoryHandler")!=handler
                    ||!identity.equals(identity(tile,meta,handler,endpoint,ghost,slots))){throw new IllegalStateException("GT电路读取后目标能力或权限变化");}
            State result=new State(tile,meta,setting,data("target",identity,"machineInventory",Collections.unmodifiableList(real),
                    "backpack",Collections.unmodifiableList(backpack)),new NativeState(endpoint,handler,ghostHandler,ghost,array,raw,guards,bag));
            if(!stable(result)||!items.stable(guards[ghost])){throw new IllegalStateException("GT电路观察回调改变原库存或玩家");}
            return result;
        }
        private static Map<String,Object> description(GenericInventoryPort.Value value){
            return data("item",value.item,"count",value.count,"stackLimit",value.stackLimit,"slotLimit",value.slotLimit);
        }
        // 原引用和冻结守卫只约束当前服务端调用。跨片描述只访问本次从 36 个主槽复制的独立栈。
        private final class Backpack {
            final Object[] array=mainInventory(),raw=java.util.Arrays.copyOf(array,36),guards=new Object[36];
            Object[] copies;int limit;
            Backpack()throws Exception {
                for(int i=0;i<36;i++){guards[i]=items.freeze(raw[i]);}
            }
            int layout(Endpoint endpoint)throws Exception {
                Endpoint anchor=Endpoint.player(worldKey,endpoint.dimension,uuid.toString(),NearbyInventoryAdapter.BACKPACK,1,0);
                return items.verifyPlayerLayout(anchor,inventory,array,raw);
            }
            void snapshot(Endpoint endpoint)throws Exception {
                limit=layout(endpoint);copies=new Object[36];
                for(int i=0;i<36;i++){copies[i]=copyStack(raw[i],guards[i]);}
                if(!unchanged()){throw new IllegalStateException("电路背包快照回调改变原物品");}
            }
            boolean unchanged()throws Exception {
                if(mainInventory()!=array){return false;}
                for(int i=0;i<36;i++){if(array[i]!=raw[i]||!items.stable(guards[i])){return false;}}
                return true;
            }
        }
        @Override public void discardCapture(){reading=null;}
        @Override public State pollCapture(Endpoint endpoint)throws Exception {
            if(Thread.currentThread()!=owner){throw new IllegalStateException("GT电路读取线程不符");}
            if(reading==null){reading=new CaptureRead(endpoint);}
            CaptureRead active=reading;
            if(!active.endpoint.toData().equals(endpoint.toData())){discardCapture();throw new IllegalStateException("GT电路分帧目标变化");}
            try{
                State result=active.poll();if(result!=null){reading=null;}return result;
            }catch(Exception|LinkageError error){discardCapture();throw error;}
        }
        private final class CaptureRead {
            final Endpoint endpoint;
            Object tile,meta,handler,ghostHandler;Object[] array,raw,guards,copies;
            int phase,slots,ghost,setting,slot,limit,polls;int[] slotLimits;
            final ResolutionRead resolution;
            Backpack bag;
            Map<String,Object> targetIdentity;
            final List<Map<String,Object>> real=new ArrayList<>(),backpack=new ArrayList<>();
            Object[] pollRaw,pollGuards;
            CaptureRead(Endpoint endpoint){this.endpoint=endpoint;resolution=new ResolutionRead(endpoint);}
            State poll()throws Exception {
                // 达到本片工作量或时间即让出；总步数覆盖4096槽，慢回调完成后不因累计耗时拒绝。
                if(++polls>4*4096+512){throw new IllegalStateException("GT电路分帧观察超过有限步骤");}
                items.begin();long started=System.nanoTime();int work=0;Backpack live=new Backpack();
                if(phase>=9){guardPoll();}else{pollRaw=null;pollGuards=null;}
                try{
                while(work<32){
                    if(work>0&&System.nanoTime()-started>=2000000L){return null;}
                    switch(phase){
                        case 0:if(resolution.advance()){tile=resolution.tile;phase++;}break;
                        case 1:
                            meta=call(tile,"getMetaTileEntity");
                            if(!metaType.isInstance(meta)||!supportType.isInstance(meta)){throw new IllegalStateException("该功能方块未开放GT虚拟编程电路");}
                            phase++;break;
                        case 2:
                            if(!Boolean.TRUE.equals(call(meta,"allowSelectCircuit"))||call(meta,"getBaseMetaTileEntity")!=tile){throw new IllegalStateException("该功能方块未开放GT虚拟编程电路");}
                            phase++;break;
                        case 3:handler=call(meta,"getInventoryHandler");phase++;break;
                        case 4:
                            slots=integer(call(handler,"getSlots"));ghost=integer(call(meta,"getCircuitSlot"));
                            if(slots<1||slots>4096||ghost<0||ghost>=slots){throw new IllegalStateException("GT虚拟电路槽或库存布局无效");}
                            phase++;break;
                        case 5:ghostHandler=ghostType.getConstructor(metaType).newInstance(meta);phase++;break;
                        case 6:
                            setting=integer(call(ghostHandler,"getCircuitConfig"));
                            phase++;break;
                        case 7:
                            Object contents=readRealInventory(meta);
                            if(!(contents instanceof Object[])||((Object[])contents).length!=slots){throw new IllegalStateException("GT虚拟槽缺少正规完整库存观察");}
                            array=(Object[])contents;raw=new Object[slots];guards=new Object[slots];phase++;break;
                        case 8:
                            targetIdentity=identity(tile,meta,handler,endpoint,ghost,slots);
                            copies=new Object[slots];slotLimits=new int[slots];
                            // 一次服务端调用拍全机快照；昂贵的物品描述随后在副本上分片完成。
                            for(int index=0;index<slots;index++){
                                raw[index]=call(handler,new Class<?>[]{int.class},new Object[]{index},"getStackInSlot");
                                if(raw[index]!=array[index]){throw new IllegalStateException("GT库存处理器与原生库存不一致");}
                                guards[index]=items.freeze(raw[index]);copies[index]=copyStack(raw[index],guards[index]);
                                if(index!=ghost){slotLimits[index]=integer(call(handler,new Class<?>[]{int.class},new Object[]{index},"getSlotLimit"));
                                    if(slotLimits[index]<1){throw new IllegalStateException("GT实体槽容量无效");}}
                            }
                            for(int index=0;index<slots;index++){
                                if(raw[index]!=array[index]||!items.stable(guards[index])){throw new IllegalStateException("GT库存快照回调改变实体物品");}
                            }
                            guardPoll();phase++;break;
                        case 9:
                            phase++;break;
                        case 10:
                            if(slot==ghost){
                                verifyGhost(raw[slot],setting);
                                if(setting==-1){setting=0;}
                                real.add(data("ghostSlot",true));phase=12;
                            }else{
                                limit=slotLimits[slot];phase++;
                            }
                            break;
                        case 11:
                            GenericInventoryPort.Value value=items.describe(copies[slot],limit);
                            real.add(data("item",value.item,"count",value.count,"stackLimit",value.stackLimit,"slotLimit",value.slotLimit));phase++;break;
                        case 12:phase=++slot==slots?13:9;break;
                        case 13:
                            bag=live;bag.snapshot(endpoint);phase++;break;
                        case 14:
                            backpack.add(description(items.describe(bag.copies[backpack.size()],bag.limit)));
                            if(backpack.size()==36){phase++;}break;
                        case 15:
                            phase++;break;
                        case 16:
                            if(resolve(endpoint)!=tile||call(tile,"getMetaTileEntity")!=meta||call(meta,"getInventoryHandler")!=handler
                                    ||!targetIdentity.equals(identity(tile,meta,handler,endpoint,ghost,slots))){throw new IllegalStateException("GT电路读取后目标能力或权限变化");}
                            phase++;break;
                        case 17:
                            State result=new State(tile,meta,setting,data("target",targetIdentity,"machineInventory",Collections.unmodifiableList(real),
                                    "backpack",Collections.unmodifiableList(backpack)),new NativeState(endpoint,handler,ghostHandler,ghost,array,raw,guards,bag));
                            // stable故意忽略ghost供写后对照；发布观察必须同时证明ghost原引用与完整内容。
                            if(!scopeCurrent(result)){throw new IllegalStateException("GT电路观察回调改变原配置或玩家");}
                            return result;
                        default:throw new IllegalStateException("GT电路分帧阶段无效");
                    }
                    work++;
                }
                return null;
                }finally{
                    if(!live.unchanged()){throw new IllegalStateException("GT电路分片读取回调改变背包");}
                    if(pollRaw!=null){for(int index=0;index<pollRaw.length;index++){
                        if(pollRaw[index]!=array[index]||!items.stable(pollGuards[index])){throw new IllegalStateException("GT电路分片读取回调改变原库存");}
                    }}
                }
            }
            private void guardPoll()throws Exception {
                if(array==null){pollRaw=null;pollGuards=null;return;}
                pollRaw=array.clone();pollGuards=new Object[pollRaw.length];
                for(int index=0;index<pollRaw.length;index++){pollGuards[index]=items.freeze(pollRaw[index]);}
            }
        }
        @Override public boolean stable(State state)throws Exception {return stable(state,true);}
        private boolean stable(State state,boolean machineContents)throws Exception {
            NativeState nativeState=(NativeState)state.nativeState;
            Backpack live=machineContents?nativeState.bag:new Backpack();
            if(resolve(nativeState.endpoint)!=state.tile||call(state.tile,"getMetaTileEntity")!=state.meta
                    ||!Boolean.TRUE.equals(call(state.meta,"allowSelectCircuit"))||call(state.meta,"getInventoryHandler")!=nativeState.handler
                    ||integer(call(state.meta,"getCircuitSlot"))!=nativeState.ghost
                    ||!state.invariant.get("target").equals(identity(state.tile,state.meta,nativeState.handler,nativeState.endpoint,nativeState.ghost,nativeState.raw.length))
                    ||call(state.meta,"getRealInventory")!=nativeState.array||live.array!=nativeState.bag.array
                    ||live.layout(nativeState.endpoint)!=nativeState.bag.limit){return false;}
            for(int slot=0;slot<nativeState.raw.length;slot++){
                if(machineContents&&slot!=nativeState.ghost&&(nativeState.array[slot]!=nativeState.raw[slot]||!items.stable(nativeState.guards[slot]))){return false;}
            }
            if(call(state.meta,"getRealInventory")!=nativeState.array){return false;}
            playerScope(nativeState.endpoint);
            // 最后一个机器回调之后只核原生guard与数组，防止同引用内容被回调改写。
            if(!live.unchanged()){return false;}
            for(int slot=0;slot<nativeState.raw.length;slot++){if(machineContents&&slot!=nativeState.ghost&&(nativeState.array[slot]!=nativeState.raw[slot]||!items.stable(nativeState.guards[slot]))){return false;}}
            return true;
        }
        private boolean scopeCurrent(State state)throws Exception {
            NativeState nativeState=(NativeState)state.nativeState;
            Object[] raw=nativeState.array.clone(),guards=new Object[raw.length];
            for(int slot=0;slot<raw.length;slot++){guards[slot]=items.freeze(raw[slot]);}
            boolean valid=stable(state,false)&&nativeState.array[nativeState.ghost]==nativeState.raw[nativeState.ghost]
                    &&items.stable(nativeState.guards[nativeState.ghost]);
            // 允许两次调用之间正常加工，但本次权限/身份回调不得改写任何实体槽。
            for(int slot=0;slot<raw.length;slot++){
                if(raw[slot]!=nativeState.array[slot]||!items.stable(guards[slot])){return false;}
            }
            return valid;
        }
        private boolean sameScope(State before,State actual)throws Exception {
            NativeState first=(NativeState)before.nativeState,next=(NativeState)actual.nativeState;
            return before.invariant.get("target").equals(actual.invariant.get("target"))
                    &&first.handler==next.handler&&first.array==next.array&&first.bag.array==next.bag.array&&first.bag.limit==next.bag.limit
                    &&scopeCurrent(before)&&scopeCurrent(actual);
        }
        private Object copyStack(Object raw,Object guard)throws Exception {
            if(raw==null){return null;}
            if(raw.getClass()!=stackType){throw new IllegalStateException("GT库存快照不是原生栈");}
            Object copy=copyMethod.invoke(raw),tag=stackTag.get(raw);
            if(copy==null||copy==raw||copy.getClass()!=stackType||tag!=null&&tag==stackTag.get(copy)){
                throw new IllegalStateException("GT实体库存快照不是隔离原生副本");
            }
            // 先核副本标签树，再用原生等值比较物品、数量、元数据和 NBT。零数量 ghost 仍需完整复制。
            Object copied=items.freeze(copy);
            if(!Boolean.TRUE.equals(equalMethod.invoke(null,raw,copy))||!items.stable(guard)||!items.stable(copied)){
                throw new IllegalStateException("GT库存快照副本与原栈内容不符");
            }
            return copy;
        }
        private Object readRealInventory(Object meta)throws Exception {
            Object[] raw=knownMeta==meta&&knownArray!=null?knownArray.clone():null;
            Object[] guards=raw==null?null:new Object[raw.length];
            if(raw!=null){for(int slot=0;slot<raw.length;slot++){guards[slot]=items.freeze(raw[slot]);}}
            Object contents=call(meta,"getRealInventory");
            if(raw!=null){for(int slot=0;slot<raw.length;slot++){
                if(knownArray[slot]!=raw[slot]||!items.stable(guards[slot])){throw new IllegalStateException("GT原生库存读取回调改变实体物品");}
            }}
            if(contents instanceof Object[]){knownMeta=meta;knownArray=(Object[])contents;}return contents;
        }
        private State snapshotCurrent(State observed)throws Exception {
            Backpack bag=new Backpack();
            if(!scopeCurrent(observed)){throw new IllegalStateException("虚拟电路写前目标、背包或配置变化");}
            NativeState source=(NativeState)observed.nativeState;int size=source.raw.length;
            Object[] raw=new Object[size],guards=new Object[size],copies=new Object[size];int[] limits=new int[size];
            for(int slot=0;slot<size;slot++){
                raw[slot]=call(source.handler,new Class<?>[]{int.class},new Object[]{slot},"getStackInSlot");
                if(raw[slot]!=source.array[slot]){throw new IllegalStateException("GT库存处理器与原生库存不一致");}
                guards[slot]=items.freeze(raw[slot]);copies[slot]=copyStack(raw[slot],guards[slot]);
                if(slot!=source.ghost){limits[slot]=integer(call(source.handler,new Class<?>[]{int.class},new Object[]{slot},"getSlotLimit"));
                    if(limits[slot]<1){throw new IllegalStateException("GT实体槽容量无效");}}
            }
            bag.snapshot(source.endpoint);
            if(bag.array!=source.bag.array||bag.limit!=source.bag.limit){throw new IllegalStateException("虚拟电路写前背包布局变化");}
            NativeState snapshot=new NativeState(source.endpoint,source.handler,source.ghostHandler,source.ghost,
                    source.array,raw,guards,bag);snapshot.copies=copies;snapshot.limits=limits;
            State result=new State(observed.tile,observed.meta,observed.setting,observed.invariant,snapshot);
            if(raw[source.ghost]!=source.raw[source.ghost]||!items.stable(source.guards[source.ghost])||!current(result)){
                throw new IllegalStateException("虚拟电路即时写前快照变化");
            }
            return result;
        }
        private State readBack(State before,int expected)throws Exception {
            NativeState source=(NativeState)before.nativeState;
            int setting=integer(call(source.ghostHandler,"getCircuitConfig"));
            Object ghost=call(source.handler,new Class<?>[]{int.class},new Object[]{source.ghost},"getStackInSlot");
            if(setting!=(expected==0?-1:expected)||ghost!=source.array[source.ghost]){
                throw new IllegalStateException("虚拟电路即时读回不符");
            }
            verifyGhost(ghost,setting);
            Object[] raw=source.raw.clone(),guards=source.guards.clone();raw[source.ghost]=ghost;guards[source.ghost]=items.freeze(ghost);
            NativeState snapshot=new NativeState(source.endpoint,source.handler,source.ghostHandler,source.ghost,
                    source.array,raw,guards,source.bag);
            State result=new State(before.tile,before.meta,expected,before.invariant,snapshot);
            if(!stable(before)||!current(result)){throw new IllegalStateException("虚拟电路setter或通知改变完整实体库存、背包或权限");}
            return result;
        }
        private final class DescriptionRead {
            final State state,committed;final NativeState snapshot;final List<Map<String,Object>> values=new ArrayList<>(),backpack=new ArrayList<>();int slot;
            DescriptionRead(State state,State committed){this.state=state;this.committed=committed;snapshot=(NativeState)state.nativeState;}
            State poll()throws Exception {
                int work=0;long started=System.nanoTime();items.begin();
                Object[] live=snapshot.array.clone(),liveGuards=new Object[live.length];Backpack bag=new Backpack();
                for(int index=0;index<live.length;index++){liveGuards[index]=items.freeze(live[index]);}
                try{
                if(!scopeCurrent(committed)){throw new IllegalStateException("电路证据描述前上下文或配置变化");}
                while(slot<snapshot.copies.length&&work++<32){
                    if(slot==snapshot.ghost){values.add(data("ghostSlot",true));}
                    else{
                        GenericInventoryPort.Value value=items.describe(snapshot.copies[slot],snapshot.limits[slot]);
                        values.add(data("item",value.item,"count",value.count,"stackLimit",value.stackLimit,"slotLimit",value.slotLimit));
                    }
                    slot++;if(System.nanoTime()-started>=2000000L){return null;}
                }
                if(slot<snapshot.copies.length){return null;}
                while(backpack.size()<36&&work++<32){
                    backpack.add(description(items.describe(snapshot.bag.copies[backpack.size()],snapshot.bag.limit)));
                    if(System.nanoTime()-started>=2000000L){return null;}
                }
                if(backpack.size()<36){return null;}
                return new State(state.tile,state.meta,state.setting,data("target",state.invariant.get("target"),
                        "machineInventory",Collections.unmodifiableList(values),"backpack",Collections.unmodifiableList(backpack)),snapshot);
                }finally{
                    // 跨片重拍允许正常加工；同片物品描述回调仍不得修改原机、背包或权限。
                    boolean valid=scopeCurrent(committed)&&bag.unchanged();
                    for(int index=0;index<live.length;index++){
                        if(live[index]!=snapshot.array[index]||!items.stable(liveGuards[index])){valid=false;}
                    }
                    playerScope(snapshot.endpoint);
                    if(!valid){throw new IllegalStateException("电路证据描述回调改变原库存、背包或配置");}
                }
            }
        }
        @Override public boolean current(State state)throws Exception {
            NativeState nativeState=(NativeState)state.nativeState;
            return stable(state)&&nativeState.array[nativeState.ghost]==nativeState.raw[nativeState.ghost]
                    &&items.stable(nativeState.guards[nativeState.ghost]);
        }
        @Override public void set(State state,int setting)throws Exception {
            NativeState nativeState=(NativeState)state.nativeState;
            call(nativeState.ghostHandler,new Class<?>[]{int.class},new Object[]{setting},"setCircuitConfig");
        }
        @Override public void changed(State state)throws Exception {
            call(state.tile,"markInventoryBeenModified");call(state.tile,"markDirty","func_70296_d");call(state.tile,"issueTileUpdate");
        }
        private Object resolve(Endpoint endpoint)throws Exception {
            ResolutionRead read=new ResolutionRead(endpoint);while(!read.advance()){/* 同步调用仍保留完整原生权限顺序。 */}return read.tile;
        }
        private final class ResolutionRead {
            final Endpoint endpoint;Object tile,meta;int phase;
            ResolutionRead(Endpoint endpoint){this.endpoint=endpoint;}
            boolean advance()throws Exception {
                switch(phase++){
                    case 0:
                        pose=InteractionReach.pose(player);playerScope(endpoint);
                        if(!InteractionReach.canReach(player,endpoint.x,endpoint.y,endpoint.z)){
                            throw new IllegalStateException("编程电路目标未加载、被遮挡或超出实际触及范围");
                        }
                        return false;
                    case 1:
                        if(!loaded(endpoint)){throw new IllegalStateException("编程电路目标未加载、被遮挡或超出实际触及范围");}
                        if(!NativeBlockAccess.allowed(world,player,playerType,endpoint.x,endpoint.y,endpoint.z)){denied();}
                        tile=tile(endpoint);
                        if(tile==null||field(tile,"worldObj","field_145850_b")!=world||Boolean.TRUE.equals(field(tile,"tileEntityInvalid","field_145846_f"))
                                ||integer(field(tile,"xCoord","field_145851_c"))!=endpoint.x||integer(field(tile,"yCoord","field_145848_d"))!=endpoint.y
                                ||integer(field(tile,"zCoord","field_145849_e"))!=endpoint.z){throw new IllegalStateException("编程电路功能方块物理身份变化");}
                        return false;
                    case 2:
                        // 正规可用性回调会认领无主机器，必须先核所有权再调用。
                        Object owner=call(tile,"getOwnerName");meta=call(tile,"getMetaTileEntity");
                        if(!(owner instanceof String)||((String)owner).isEmpty()){throw new IllegalStateException("请先正常打开该GT机器完成所有权认领");}
                        if(Boolean.TRUE.equals(call(tile,"privateAccess"))&&!uuid.equals(call(tile,"getOwnerUuid"))){throw new IllegalStateException("私有GT机器不属于当前玩家");}
                        return false;
                    case 3:
                        if(meta==null||!Boolean.TRUE.equals(call(meta,new Class<?>[]{playerType},new Object[]{player},"isAccessAllowed"))){denied();}
                        return false;
                    case 4:
                        Object ownerNow=call(tile,"getOwnerName");
                        if(!(ownerNow instanceof String)||((String)ownerNow).isEmpty()){throw new IllegalStateException("请先正常打开该GT机器完成所有权认领");}
                        if(!Boolean.TRUE.equals(call(tile,new Class<?>[]{playerType},new Object[]{player},"isUseableByPlayer","func_70300_a"))){denied();}
                        return false;
                    case 5:
                        if(!Boolean.TRUE.equals(call(player,new Class<?>[]{int.class,int.class,int.class,int.class,stackType},
                                new Object[]{endpoint.x,endpoint.y,endpoint.z,1,null},"canPlayerEdit","func_82247_a"))){denied();}
                        return false;
                    case 6:if(!loaded(endpoint)||tile(endpoint)!=tile){denied();}return true;
                    default:throw new IllegalStateException("GT电路权限读取阶段无效");
                }
            }
            private void denied(){throw new IllegalStateException("GT机器原生访问或修改权限拒绝设置电路");}
        }
        private void playerScope(Endpoint endpoint)throws Exception {
            if(field(player,"worldObj","field_70170_p")!=world||field(player,"inventory","field_71071_by")!=inventory
                    ||field(player,"entityUniqueID","field_96093_i")!=uuid||field(player,"capabilities","field_71075_bZ")!=capabilities
                    ||!Boolean.TRUE.equals(field(capabilities,"allowEdit","field_75099_e"))||Boolean.TRUE.equals(field(world,"isRemote","field_72995_K"))
                    ||integer(field(player,"dimension","field_71093_bK"))!=endpoint.dimension||field(player,"inventoryContainer","field_71069_bz")!=defaults
                    ||field(player,"openContainer","field_71070_bA")!=defaults||field(inventory,"itemStack","field_70457_g")!=null){
                throw new IllegalStateException("编程电路玩家、维度或默认容器权限变化");
            }
            if(pose==null||!pose.unchanged(player)){throw new IllegalStateException("编程电路核验期间玩家位置变化");}
        }
        private Map<String,Object> identity(Object tile,Object meta,Object handler,Endpoint endpoint,int ghost,int slots)throws Exception {
            return data("endpoint",endpoint.toData(),"tileClass",tile.getClass().getName(),"metaClass",meta.getClass().getName(),
                    "handlerClass",handler.getClass().getName(),"metaId",call(tile,"getMetaTileID"),"ownerName",call(tile,"getOwnerName"),
                    "ownerUuid",String.valueOf(call(tile,"getOwnerUuid")),"private",call(tile,"privateAccess"),"ghostSlot",ghost,"slots",slots,
                    "playerUuid",uuid.toString(),"dimension",endpoint.dimension);
        }
        private boolean loaded(Endpoint endpoint)throws Exception {return Boolean.TRUE.equals(call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{endpoint.x,endpoint.y,endpoint.z},"blockExists","func_72899_e"));}
        private Object tile(Endpoint endpoint)throws Exception {return call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{endpoint.x,endpoint.y,endpoint.z},"getTileEntity","func_147438_o");}
        private Object[] mainInventory()throws Exception {
            Object raw=field(inventory,"mainInventory","field_70462_a");
            if(!(raw instanceof Object[])||((Object[])raw).length!=36&&((Object[])raw).length!=37){throw new IllegalStateException("GT电路缺少完整主背包原数组");}
            return (Object[])raw;
        }
    }
    private static final class NativeState {
        final Endpoint endpoint;final Object handler,ghostHandler;final int ghost;
        final Object[] array,raw,guards;final NativeAccess.Backpack bag;
        Object[] copies;
        int[] limits;
        NativeState(Endpoint endpoint,Object handler,Object ghostHandler,int ghost,Object[] array,Object[] raw,Object[] guards,NativeAccess.Backpack bag){
            this.endpoint=endpoint;this.handler=handler;this.ghostHandler=ghostHandler;this.ghost=ghost;
            this.array=array;this.raw=raw;this.guards=guards;this.bag=bag;
        }
    }
    private static int integer(Object value){if(!(value instanceof Integer)){throw new IllegalStateException("原生整数类型无效");}return (Integer)value;}
    private static Map<String,Object> data(Object... pairs){
        Map<String,Object> result=new LinkedHashMap<>();for(int index=0;index<pairs.length;index+=2){result.put((String)pairs[index],pairs[index+1]);}
        return Collections.unmodifiableMap(result);
    }
    private static Object field(Object target,String... names)throws ReflectiveOperationException {
        for(Class<?> type=target.getClass();type!=null;type=type.getSuperclass()){
            for(String name:names){try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field.get(target);}catch(NoSuchFieldException absent){/* MCP/SRG别名。 */}}
        }
        throw new NoSuchFieldException(names[0]);
    }
    private static Object call(Object target,String... names)throws ReflectiveOperationException {return call(target,new Class<?>[0],new Object[0],names);}
    private static Object call(Object target,Class<?>[] parameters,Object[] arguments,String... names)throws ReflectiveOperationException {
        for(String name:names){try{Method method=target.getClass().getMethod(name,parameters);return method.invoke(target,arguments);}catch(NoSuchMethodException absent){/* MCP/SRG别名。 */}}
        throw new NoSuchMethodException(names[0]);
    }
}
