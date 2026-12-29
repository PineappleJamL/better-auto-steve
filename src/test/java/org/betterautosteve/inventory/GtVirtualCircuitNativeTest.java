package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Map;
import java.util.UUID;

/** 对真实反射适配层注入原生协议类型，覆盖ghost零数量及完整库存guard。 */
public final class GtVirtualCircuitNativeTest {
    private static final Endpoint TARGET=Endpoint.block("world",0,1,4,0,GtVirtualCircuit.ADAPTER,1,0,-1);
    private static int checks;
    private GtVirtualCircuitNativeTest() { }
    public static void main(String[] args)throws Exception {
        Fixture protectedArea=new Fixture();protectedArea.player.worldObj.claim=false;
        reject(()->protectedArea.port.observe(TARGET),"领地拒绝不能查看或绑定编程电路");
        check(protectedArea.machine.writes==0&&protectedArea.machine.claims==0,"领地拒绝时不认领机器或更改电路");
        Fixture distant=new Fixture();distant.player.posX=-3.0;
        check(Integer.valueOf(0).equals(distant.port.observe(TARGET).get("setting")),"可见的 4 格外机器可以绑定");
        Fixture fixture=new Fixture();
        check(Integer.valueOf(0).equals(fixture.port.observe(TARGET).get("setting"))&&fixture.machine.writes==0,"原生observe不改ghost或实体库存");
        GtVirtualCircuit.Result result=fixture.execute(24);
        check(result.confirmed&&fixture.machine.writes==1&&fixture.machine.meta.stacks[1].stackSize==0
                &&fixture.machine.meta.stacks[1].damage==24,"正规ghost处理器写24号零数量虚拟栈");
        check(fixture.machine.meta.stacks[0].stackSize==3&&fixture.player.inventory.mainInventory[8].stackSize==7,
                "机器实体电路和玩家背包原样保留");
        check(fixture.machine.dirty==1&&fixture.machine.modified==1&&fixture.machine.updates==1,"成功设置调用原生持久与同步通知");
        check(fixture.execute(24).confirmed&&fixture.machine.writes==1,"相同原生设置零setter");
        check(fixture.execute(0).confirmed&&fixture.machine.meta.stacks[1]==null&&fixture.machine.writes==2,"0号清除只清虚拟槽");
        check(fixture.execute(0).confirmed&&fixture.machine.writes==2,"空槽重复清除不能重复写入");
        Fixture zero=new Fixture();
        zero.machine.meta.stacks[1]=new NativeStack(new Circuit(),0,0);
        GtVirtualCircuit.Request clear=pollPrepare(zero,0);
        check(clear.changesSetting()&&occupied(clear.toData(),"before"),"写前记录明确区分虚拟0号栈与空槽");
        GtVirtualCircuit.Result zeroResult=zero.port.execute(clear,data->{
            if(!data.equals(clear.toData())){throw new AssertionError("清除写前记录在分片期间改变");}
            zero.machine.persisted=true;
        });
        check(zeroResult.confirmed&&zero.machine.writes==1&&zero.machine.meta.stacks[1]==null
                &&zero.machine.meta.stacks[0].stackSize==3&&zero.machine.updates==1,"虚拟0号栈仍占槽，清除必须且只能写一次");
        check(occupied(zeroResult.evidence,"operationBefore")&&!occupied(zeroResult.evidence,"after"),
                "清除后回执保留操作前后真实占用状态");
        check(!pollPrepare(zero,0).changesSetting(),"清除后再次准备不请求写入");
        for(int failure:new int[]{20,21}){
            Fixture broken=new Fixture();broken.machine.failure=failure;
            broken.machine.meta.stacks[1]=new NativeStack(new Circuit(),0,7);
            GtVirtualCircuit.Request pending=pollPrepare(broken,0);
            GtVirtualCircuit.Result failed=broken.port.execute(pending,data->broken.machine.persisted=true);
            check(!failed.confirmed&&broken.port.needsRescan()&&broken.machine.writes==1,"清除后必须同时得到空槽和原生-1");
            reject(()->broken.port.execute(pending,data->{}),"清除结果未知不可重试");
            check(broken.machine.writes==1,"清除回执不明时禁止第二次设置");
        }
        for(int failure:new int[]{0,1,2}){
            Fixture invalid=new Fixture();
            NativeStack bad=new NativeStack(failure==2?"other":new Circuit(),failure==0?1:0,0);
            if(failure==1){bad.stackTagCompound="tag";}
            invalid.machine.meta.stacks[1]=bad;
            reject(()->invalid.port.prepare(TARGET,0),"拒绝同步清除实体、含标签或错误物品");
            reject(()->pollPrepare(invalid,0),"拒绝分片清除实体、含标签或错误物品");
            check(invalid.machine.writes==0&&invalid.machine.meta.stacks[1]==bad,"拒绝时原栈未变");
        }
        Fixture changing=new Fixture();
        changing.machine.meta.stacks[1]=new NativeStack(new Circuit(),0,0);
        changing.machine.failure=11;
        reject(()->pollPrepare(changing,0),"原生编号0与已空槽不一致时不得准备清除");
        check(changing.machine.writes==0,"零号栈在读取时消失，禁止写入");
        for(int failure=1;failure<=10;failure++){
            Fixture bad=new Fixture();bad.machine.failure=failure;
            if(failure<=5){
                reject(()->bad.port.prepare(TARGET,3),"无主、私有、权限、距离和能力拒绝："+failure);
                check(bad.machine.writes==0&&bad.machine.claims==0,"配置观察拒绝零setter且不认领机器");
            }else{
                GtVirtualCircuit.Request request=bad.port.prepare(TARGET,3);
                GtVirtualCircuit.Result unknown=bad.port.execute(request,data->bad.machine.persisted=true);
                check(!unknown.confirmed&&bad.port.needsRescan(),"原生setter回调或通知篡改进入UNKNOWN："+failure);
                int writes=bad.machine.writes;reject(()->bad.port.execute(request,data->{}),"原生UNKNOWN不重发");
                check(bad.machine.writes==writes,"原生UNKNOWN重发零setter");
            }
        }
        Fixture entity=new Fixture();entity.machine.meta.stacks[1]=new NativeStack(new Circuit(),1,1);
        reject(()->entity.port.prepare(TARGET,2),"ghost槽放有实体电路不能覆盖");check(entity.machine.writes==0,"实体电路保持原槽");
        Fixture sliced=new Fixture();sliced.items.slow=true;
        GtVirtualCircuit.Request ready=pollPrepare(sliced,6);
        check(sliced.items.clock>50000000L&&sliced.machine.writes==0,"累计超过50ms的只读工作可分片完成且不写机器");
        long preparationClock=sliced.items.clock;GtVirtualCircuit.Result polled=null;int executionPolls=0;
        for(int i=0;i<2000&&polled==null;i++){executionPolls++;polled=sliced.port.pollExecute(ready,data->sliced.machine.persisted=true);check(sliced.machine.writes<=1,"原生分帧执行不重发setter");}
        check(polled!=null&&polled.confirmed&&sliced.machine.meta.stacks[1].damage==6,"原生分帧前后库存及ghost完整确认");
        Fixture moving=new Fixture();moving.items.slow=true;GtVirtualCircuit.Request movingRequest=null;
        for(int i=0;i<2000&&movingRequest==null;i++){
            moving.player.posX=i%2==0?1.25:1.75;movingRequest=moving.port.pollPrepare(TARGET,8);
        }
        check(movingRequest!=null&&moving.machine.writes==0,"每片移动仍可准备电路且不提前写入");
        GtVirtualCircuit.Result movingResult=null;
        for(int i=0;i<2000&&movingResult==null;i++){
            moving.player.posX=i%2==0?1.75:1.25;
            movingResult=moving.port.pollExecute(movingRequest,data->moving.machine.persisted=true);
        }
        check(movingResult!=null&&movingResult.confirmed&&moving.machine.writes==1,"每片移动只写一次并核实电路回执");
        Fixture large=new Fixture();large.machine.meta.stacks=new NativeStack[4096];
        GtVirtualCircuit.Request largeRequest=pollPrepare(large,4);
        check(largeRequest!=null&&large.machine.writes==0,"4096槽完整机器仍可分片准备");
        GtVirtualCircuit.Result largeResult=null;long largestPoll=0;
        for(int i=0;i<18000&&largeResult==null;i++){
            long started=System.nanoTime();largeResult=large.port.pollExecute(largeRequest,data->large.machine.persisted=true);
            largestPoll=Math.max(largestPoll,System.nanoTime()-started);
        }
        check(largeResult!=null&&largeResult.confirmed&&large.machine.writes==1,"4096槽即时提交和分片证据仍最多一个setter");
        Fixture altered=new Fixture();altered.items.slow=true;
        check(altered.port.pollPrepare(TARGET,3)==null,"完整背包未完成时保持等待");
        altered.player.inventory.mainInventory[8].stackSize++;
        reject(()->pollPrepare(altered,3),"分帧期间已读机器或背包变化必须拒绝");
        Fixture ghostChange=new Fixture();ghostChange.machine.meta.stacks[1]=new NativeStack(new Circuit(),0,5);ghostChange.machine.failure=11;
        reject(()->pollPrepare(ghostChange,3),"读取编号后ghost清空不能发布旧编号观察");
        Fixture lateCallback=new Fixture();lateCallback.machine.failure=12;
        reject(()->pollPrepare(lateCallback,3),"最后库存回调改同引用数量仍被终检拒绝");
        Fixture latePermission=new Fixture();latePermission.machine.failure=13;
        reject(()->pollPrepare(latePermission,3),"最后库存回调撤销修改权限仍被终检拒绝");
        Fixture revoked=new Fixture();revoked.items.slow=true;GtVirtualCircuit.Request granted=pollPrepare(revoked,3);
        check(revoked.port.pollExecute(granted,data->revoked.machine.persisted=true)==null,"原生写前观察仍分帧等待");
        revoked.player.capabilities.allowEdit=false;GtVirtualCircuit.Result denied=null;
        for(int i=0;i<2000&&denied==null;i++){denied=revoked.port.pollExecute(granted,data->revoked.machine.persisted=true);}
        check(denied!=null&&!denied.confirmed&&revoked.machine.writes==0,"跨tick撤销修改权限后零setter");
        Fixture working=new Fixture();working.items.slow=true;GtVirtualCircuit.Request workingRequest=null;
        for(int i=0;i<2000&&workingRequest==null;i++){
            working.machine.meta.stacks[2].stackSize=2+i%8;
            workingRequest=working.port.pollPrepare(TARGET,7);
        }
        check(workingRequest!=null&&working.machine.writes==0,"正常加工跨tick改变实体数量仍可准备虚拟电路");
        GtVirtualCircuit.Result workingResult=null;
        for(int i=0;i<2000&&workingResult==null;i++){
            working.machine.meta.stacks[2].stackSize=12+i%8;
            workingResult=working.port.pollExecute(workingRequest,data->working.machine.persisted=true);
        }
        check(workingResult!=null&&workingResult.confirmed&&working.machine.writes==1,"持续加工期间仅提交一次并即时核验设置");
        check(!workingResult.evidence.get("before").equals(workingResult.evidence.get("operationBefore")),"保留原WAL基线并另记实际动作前完整库存");
        for(int failure=6;failure<=10;failure++){
            Fixture callback=new Fixture();callback.items.slow=true;callback.machine.failure=failure;
            GtVirtualCircuit.Request callbackRequest=pollPrepare(callback,9);GtVirtualCircuit.Result callbackResult=null;
            for(int i=0;i<2000&&callbackResult==null;i++){callbackResult=callback.port.pollExecute(callbackRequest,data->callback.machine.persisted=true);}
            check(callbackResult!=null&&!callbackResult.confirmed&&callback.port.needsRescan()&&callback.machine.writes==1,
                    "分片执行setter及通知篡改仍仅一次setter且UNKNOWN："+failure);
        }
        for(int failure=14;failure<=15;failure++){
            Fixture cleared=new Fixture();cleared.machine.failure=failure;
            GtVirtualCircuit.Request clearedRequest=pollPrepare(cleared,9);GtVirtualCircuit.Result clearedResult=null;
            for(int i=0;i<2000&&clearedResult==null;i++){clearedResult=cleared.port.pollExecute(clearedRequest,data->cleared.machine.persisted=true);}
            check(clearedResult!=null&&!clearedResult.confirmed&&cleared.machine.writes==1,
                    "setter或通知后读取编号回调清ghost不能确认非零配置："+failure);
        }
        for(int failure=16;failure<=18;failure++){
            Fixture descriptor=new Fixture();descriptor.machine.failure=failure;
            GtVirtualCircuit.Request descriptorRequest=pollPrepare(descriptor,9);GtVirtualCircuit.Result descriptorResult=null;
            for(int i=0;i<2000&&descriptorResult==null;i++){descriptorResult=descriptor.port.pollExecute(descriptorRequest,data->descriptor.machine.persisted=true);}
            check(descriptorResult!=null&&!descriptorResult.confirmed&&descriptor.machine.writes==1&&descriptor.port.needsRescan(),
                    "隔离副本描述回调不能篡改原机、权限或背包后仍成功："+failure);
        }
        Fixture prepareDescriptor=new Fixture();prepareDescriptor.machine.failure=19;
        prepareDescriptor.machine.meta.stacks=new NativeStack[128];
        for(int slot=0;slot<128;slot++){if(slot!=1){prepareDescriptor.machine.meta.stacks[slot]=new NativeStack("machine",2,0);}}
        reject(()->pollPrepare(prepareDescriptor,2),"机器副本描述跨到新片后仍核本片回调不改原实体");
        check(prepareDescriptor.machine.writes==0,"准备描述回调篡改零setter");
        Fixture stopped=new Fixture();GtVirtualCircuit.Request stoppedRequest=pollPrepare(stopped,2);final int[] permits={0};
        GtVirtualCircuit.Result stoppedResult=null;
        for(int i=0;i<2000&&stoppedResult==null;i++){
            stoppedResult=stopped.port.pollExecute(stoppedRequest,data->{stopped.machine.persisted=true;if(++permits[0]==4){stopped.port.discard();}});
        }
        check(stoppedResult!=null&&!stoppedResult.confirmed&&stopped.machine.writes==0,"最终许可回调停止后零setter且不发布成功");
        Fixture bagChanged=new Fixture();GtVirtualCircuit.Request bagRequest=pollPrepare(bagChanged,2);
        bagChanged.player.inventory.mainInventory[8].stackSize++;
        GtVirtualCircuit.Result bagResult=null;
        for(int i=0;i<2000&&bagResult==null;i++){bagResult=bagChanged.port.pollExecute(bagRequest,data->bagChanged.machine.persisted=true);}
        check(bagResult!=null&&!bagResult.confirmed&&bagChanged.machine.writes==0,"准备后私人物品变化仍阻止设置");
        System.out.println("GtVirtualCircuitNativeTest synthetic clock: prepareMs="+preparationClock/1000000L+" preparePolls="+sliced.preparePolls
                +" executePolls="+executionPolls+" writes="+sliced.machine.writes+" maxSlotsPreparePolls="+large.preparePolls);
        System.out.println("GtVirtualCircuitNativeTest mock4096 maxExecutionPollMs="+largestPoll/1000000.0);
        System.out.println("GtVirtualCircuitNativeTest: "+checks+" checks passed");
    }
    private static boolean occupied(Map<String,Object> evidence,String stage){
        return (Boolean)((Map<?,?>)evidence.get(stage)).get("occupied");
    }
    private static GtVirtualCircuit.Request pollPrepare(Fixture fixture,int setting)throws Exception {
        GtVirtualCircuit.Request request=null;
        for(int i=0;i<18000&&request==null;i++){fixture.preparePolls++;request=fixture.port.pollPrepare(TARGET,setting);}
        check(request!=null,"有界步骤内形成完整电路请求");return request;
    }
    private interface Action {void run()throws Exception;}
    private static void reject(Action action,String message)throws Exception {try{action.run();throw new AssertionError(message);}catch(IllegalStateException|ReflectiveOperationException expected){checks++;}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private static final class Fixture {
        final Player player=new Player();final Machine machine=new Machine(player);final GtVirtualCircuit port;final Items items=new Items(player);int preparePolls;
        Fixture()throws Exception {
            player.worldObj.machine=machine;
            GenericInventoryPort inventoryPort=new GenericInventoryPort(items,"world");
            port=new GtVirtualCircuit(new GtVirtualCircuit.NativeAccess(player,"world",inventoryPort,Player.class,NativeStack.class,
                    MetaApi.class,Support.class,Ghost.class,Circuit.class),"world");
        }
        GtVirtualCircuit.Result execute(int setting)throws Exception {
            return port.execute(port.prepare(TARGET,setting),data->machine.persisted=true);
        }
    }
    public interface MetaApi { Handler getInventoryHandler(); }
    public interface Support { int getCircuitSlot();boolean allowSelectCircuit(); }
    public static final class Meta implements MetaApi,Support {
        final Machine machine;int arrayReads;NativeStack[] stacks={new NativeStack(new Circuit(),3,5),null,new NativeStack("other",2,0)};
        final Handler handler=new Handler(this);
        Meta(Machine machine){this.machine=machine;}
        public Machine getBaseMetaTileEntity(){return machine;}
        @Override public Handler getInventoryHandler(){return handler;}
        @Override public int getCircuitSlot(){return 1;}
        @Override public boolean allowSelectCircuit(){return machine.failure!=5;}
        public boolean isAccessAllowed(Player player){return machine.failure!=3;}
        public NativeStack[] getRealInventory(){
            arrayReads++;
            if(machine.failure==11&&arrayReads==1){stacks[1]=null;}
            if(machine.failure==12&&arrayReads==4){stacks[0].stackSize++;}
            if(machine.failure==13&&arrayReads==4){machine.player.capabilities.allowEdit=false;}
            return stacks;
        }
    }
    public static final class Handler {
        final Meta meta;Handler(Meta meta){this.meta=meta;}
        public int getSlots(){return meta.stacks.length;}
        public int getSlotLimit(int slot){return slot==1?0:64;}
        public NativeStack getStackInSlot(int slot){return meta.stacks[slot];}
        public void setStackInSlot(int slot,NativeStack stack){
            check(meta.machine.persisted,"原生ghostsetter必须有已确认完整写前请求");
            meta.machine.writes++;meta.stacks[slot]=stack;
            if(meta.machine.failure==20){meta.stacks[slot]=new NativeStack(new Circuit(),0,0);}
            if(meta.machine.failure==6){meta.stacks[0].stackSize++;}
            if(meta.machine.failure==7){meta.machine.player.inventory.mainInventory[8].stackSize++;}
            if(meta.machine.failure==8){meta.stacks=meta.stacks.clone();}
            if(meta.machine.failure==9){meta.machine.owner="changed";}
        }
    }
    public static final class Ghost {
        final Handler handler;public Ghost(MetaApi meta){handler=meta.getInventoryHandler();}
        public int getCircuitConfig(){
            NativeStack stack=handler.getStackInSlot(1);
            if(handler.meta.machine.writes>0&&handler.meta.machine.failure==21){return 0;}
            if(handler.meta.machine.writes>0&&(handler.meta.machine.failure==14
                    ||handler.meta.machine.failure==15&&handler.meta.machine.modified>0)){handler.meta.stacks[1]=null;}
            return stack==null?-1:stack.damage;
        }
        public void setCircuitConfig(int setting){handler.setStackInSlot(1,setting==0?null:new NativeStack(new Circuit(),0,setting));}
    }
    public static final class Circuit { }
    public static final class NativeStack {
        final Object item;public int stackSize;final int damage;public Object stackTagCompound;
        NativeStack(Object item,int count,int damage){this.item=item;stackSize=count;this.damage=damage;}
        public Object getItem(){return item;}
        public int getItemDamage(){return damage;}
        public NativeStack copy(){NativeStack copy=new NativeStack(item,stackSize,damage);copy.stackTagCompound=stackTagCompound;return copy;}
    }
    public static final class Machine {
        final Player player;final Meta meta;public final World worldObj;public boolean tileEntityInvalid;
        public int xCoord=1,yCoord=4,zCoord=0;int failure,writes,claims,dirty,modified,updates;boolean persisted;
        String owner="owner";
        Machine(Player player){this.player=player;worldObj=player.worldObj;meta=new Meta(this);}
        public Meta getMetaTileEntity(){return meta;}
        public int getMetaTileID(){return 104;}
        public String getOwnerName(){return failure==1?"":owner;}
        public UUID getOwnerUuid(){return failure==2?new UUID(4,4):player.entityUniqueID;}
        public boolean privateAccess(){return failure==2;}
        public boolean isUseableByPlayer(Player player){if(getOwnerName().isEmpty()){claims++;}return failure!=3;}
        public void markDirty(){dirty++;if(failure==10){player.inventory.mainInventory[8]=new NativeStack("callback",1,0);}}
        public void markInventoryBeenModified(){modified++;}
        public void issueTileUpdate(){updates++;}
    }
    public static final class Player {
        public final InteractionReachTest.Manager theItemInWorldManager=new InteractionReachTest.Manager();
        public float getEyeHeight(){return 1.62F;}
        public final World worldObj=new World();public final Bag inventory=new Bag();
        public final UUID entityUniqueID=new UUID(0,1);public final Capabilities capabilities=new Capabilities();
        public final Object inventoryContainer=new Object();public Object openContainer=inventoryContainer;
        public int dimension;public double posX=1.5,posY=4.5,posZ=.5;
        public boolean canPlayerEdit(int x,int y,int z,int side,NativeStack stack){return true;}
    }
    public static final class Capabilities {public boolean allowEdit=true;}
    public static final class Bag {
        public NativeStack[] mainInventory=new NativeStack[36];public Object itemStack;
        Bag(){mainInventory[8]=new NativeStack("private",7,0);}
    }
    public static final class World {
        public InteractionReachTest.Hit rayTraceBlocks(InteractionReachTest.Vec eye,InteractionReachTest.Vec end){
            return new InteractionReachTest.Hit(1,4,0,new InteractionReachTest.Vec(1,5,.5));
        }
        public boolean isRemote;Machine machine;boolean claim=true;
        public boolean canMineBlock(Player player,int x,int y,int z){return claim;}
        public boolean blockExists(int x,int y,int z){if(machine.failure==4){machine.player.posX=100;}return true;}
        public Machine getTileEntity(int x,int y,int z){return machine;}
    }
    private static final class Items implements GenericInventoryPort.Access {
        final Player player;long clock;boolean slow;int machineDescriptions;Items(Player player){this.player=player;}
        @Override public long nanoTime(){return clock;}
        @Override public Object resolve(Endpoint endpoint){return player.inventory;}
        @Override public int size(Object inventory){return 36;}
        @Override public int limit(Object inventory){return 64;}
        @Override public Object playerArray(Object inventory){return player.inventory.mainInventory;}
        @Override public boolean playerSlotsSame(Object inventory,Object array,Object[] expected){
            if(inventory!=player.inventory||array!=player.inventory.mainInventory){return false;}
            for(int i=0;i<36;i++){if(expected[i]!=player.inventory.mainInventory[i]){return false;}}return true;
        }
        @Override public int[] accessible(Object inventory,int side,int size){int[] slots=new int[36];for(int i=0;i<36;i++){slots[i]=i;}return slots;}
        @Override public Object stack(Object inventory,int slot){return player.inventory.mainInventory[slot];}
        @Override public GenericInventoryPort.Value describe(Object raw,int limit){
            if(slow){clock+=10000000L;}
            Machine machine=player.worldObj.machine;
            if(raw!=null&&"machine".equals(((NativeStack)raw).item)&&machine.failure==19&&++machineDescriptions==12){machine.meta.stacks[0].stackSize++;}
            if(machine.writes>0){
                if(machine.failure==16){machine.meta.stacks[0].stackSize++;}
                if(machine.failure==17){player.capabilities.allowEdit=false;}
                if(machine.failure==18){player.inventory.mainInventory[8].stackSize++;}
            }
            NativeStack stack=(NativeStack)raw;return stack==null?new GenericInventoryPort.Value(null,0,64,limit)
                    :new GenericInventoryPort.Value(stack.item instanceof Circuit?"physical-circuit:"+stack.damage:String.valueOf(stack.item),stack.stackSize,64,limit);
        }
        @Override public Object freeze(Object raw){return raw==null?null:new Object[]{raw,((NativeStack)raw).stackSize,((NativeStack)raw).damage};}
        @Override public boolean stable(Object guard){if(guard==null){return true;}Object[] state=(Object[])guard;NativeStack stack=(NativeStack)state[0];return Integer.valueOf(stack.stackSize).equals(state[1])&&Integer.valueOf(stack.damage).equals(state[2]);}
        @Override public Object copy(Object raw,int count){NativeStack original=(NativeStack)raw;return new NativeStack(original.item,count,original.damage);}
        @Override public boolean extractAllowed(Object inventory,Endpoint endpoint,Object stack){throw new AssertionError("虚拟电路不搬运实体");}
        @Override public boolean insertAllowed(Object inventory,Endpoint endpoint,Object stack){throw new AssertionError("虚拟电路不搬运实体");}
        @Override public Object decr(Object inventory,int slot,int count){throw new AssertionError("虚拟电路不扣实体");}
        @Override public void put(Object inventory,int slot,Object stack){throw new AssertionError("虚拟电路不写实体库存");}
        @Override public void dirty(Object inventory){throw new AssertionError("虚拟电路不整理背包");}
    }
}
