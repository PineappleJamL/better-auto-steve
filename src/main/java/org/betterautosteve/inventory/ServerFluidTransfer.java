package org.betterautosteve.inventory;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.betterautosteve.client.FluidCarrierPlan;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Observation;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.inventory.GenericFluidTransfer.Direction;
import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 专服线程只执行一件原生载体的精确填排。背包与机器的联合事务沿用单人实现。 */
public final class ServerFluidTransfer {
    private ServerFluidTransfer(){}
    // 与单人串行路线一致，玩家开放 36 个主背包槽。其它物品、装备与副手不参与替换。
    private static final List<Integer> RESERVATIONS=Collections.nCopies(36,0);

    public static long move(Object player,Address point,String identity,long amount,boolean intoMachine)throws Exception {
        return move(player,point,identity,amount,intoMachine,Collections.emptyMap());
    }
    public static long move(Object player,Address point,String identity,long amount,boolean intoMachine,
            Map<String,Long> reservedItems)throws Exception {
        GenericFluidTransfer.Result result=transfer(player,point,identity,amount,intoMachine?Direction.CARRIER_TO_TANK:
                Direction.TANK_TO_CARRIER,reservedItems,0,0);
        return result==null?0:result.actualMb;
    }
    public static long cleanup(Object player,Address point,String identity,long amount,Map<String,Long> reservedItems,
            boolean separate)throws Exception {
        return cleanup(player,point,identity,amount,reservedItems,separate,0,0);
    }
    public static long cleanup(Object player,Address point,String identity,long amount,Map<String,Long> reservedItems,
            boolean separate,int expected,int capacity)throws Exception {
        GenericFluidTransfer.Result result=transfer(player,point,identity,amount,separate?Direction.SEPARATE_INPUT_TANK_TO_CARRIER:
                Direction.INPUT_TANK_TO_CARRIER,reservedItems,expected,capacity);
        return result==null?0:result.actualMb;
    }
    /** 返回已持久确认的联合事务。仅在来源暂空或只需重新核对数量时返回 null。 */
    public static GenericFluidTransfer.Result transfer(Object player,Address point,String identity,long amount,Direction direction,
            Map<String,Long> reservedItems,int expected,int capacity)throws Exception {
        return transfer(player,point,identity,amount,direction,reservedItems,expected,capacity,null);
    }
    public interface ExchangeRead {void read()throws Exception;}
    public static final class Recovery {
        private final ExchangeRead before;
        public BackpackFluidExchange.Result exchanged;
        public int maximum,tail;
        private Object sample;
        private void need(GenericFluidTransfer transfer,String identity,int maximum,int tail)throws Exception {
            this.maximum=maximum;this.tail=tail;
            if(!identity.endsWith(":null")){
                sample=transfer.exchangeSample(identity,1);
                if(sample==null){throw new IllegalStateException("本次载体试装缺少真实流体样本");}
            }
        }
        public Object sample(){return sample;}
        private final boolean rereadGrowth;
        public Recovery(ExchangeRead before,boolean rereadGrowth){this.before=before;this.rereadGrowth=rereadGrowth;}
        // 普通取料的请求量是缺口，储罐实量本来就可能更大。仅机器收货增长需要按实量重读。
        boolean needsReceiver(long available,long requested){return !rereadGrowth||available<=requested;}
    }
    public static GenericFluidTransfer.Result transfer(Object player,Address point,String identity,long amount,Direction direction,
            Map<String,Long> reservedItems,int expected,int capacity,Recovery recovery)throws Exception {
        boolean intoMachine=direction==Direction.CARRIER_TO_TANK;
        if(point==null||identity==null||identity.isEmpty()||amount<1){
            throw new IllegalArgumentException("缺少流体目标、身份或正数需求");
        }
        UUID uuid=(UUID)GenericInventoryPort.field(player,"entityUniqueID","field_96093_i");
        if(!Integer.valueOf(point.dimension).equals(GenericInventoryPort.field(player,"dimension","field_71093_bK"))
                ||!InteractionReach.canReach(player,point.x,point.y,point.z)){
            throw new ReflectiveOperationException("流体端口不在当前维度或实际触及范围");
        }
        Object world=GenericInventoryPort.field(player,"worldObj","field_70170_p");
        Object[] position={point.x,point.y,point.z};
        Class<?>[] xyz={int.class,int.class,int.class};
        if(!Boolean.TRUE.equals(GenericInventoryPort.call(world,xyz,position,"blockExists","func_72899_e"))){
            throw new ReflectiveOperationException("流体端口已卸载");
        }
        // GT 原生可用性查询可能认领无主机器；先查原字段，禁止远程请求触发认领。
        Object tile=GenericInventoryPort.call(world,xyz,position,"getTileEntity","func_147438_o");
        if(tile==null){throw new ReflectiveOperationException("流体端口已移除");}
        if(Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity",false,tile.getClass().getClassLoader()).isInstance(tile)){
            GenericInventoryPort.requireRemoteGtOwner(tile,player,uuid);
        }
        GenericFluidPort port=new GenericFluidPort(player,point.worldKey);
        Observation seen=direction.inputCleanup()?ServerStockReader.cleanup(port,point,
                direction==Direction.SEPARATE_INPUT_TANK_TO_CARRIER):select(port,point,identity,intoMachine);
        if(seen==null){return null;}
        // 后续采样、写前记录、实物转移和回执均使用同一个已核实的面。
        point=seen.address;
        int maximum=direction.inputCleanup()?cleanupAmount(seen,identity,amount,expected,capacity):limit(seen,amount,intoMachine);
        if(maximum==0){return null;}
        GenericFluidTransfer transfer=new GenericFluidTransfer(player,point.worldKey);
        if(!intoMachine){transfer.rememberFillSample(point,identity,direction.inputCleanup());}
        Endpoint anchor=Endpoint.player(point.worldKey,point.dimension,uuid.toString(),NearbyInventoryAdapter.BACKPACK,1,0);
        GenericInventoryPort.PlayerRead search=new GenericInventoryPort(player,point.worldKey).beginBackpackSearch(anchor);
        List<Stack> bag=search.pollFresh();
        reservedCarriers(bag,reservedItems);
        FluidCarrierPlan choice=FluidCarrierPlan.choose(bag,reservedItems,maximum,intoMachine,(slot,limit)->
                transfer.inspectBackpackCarrier(search,Endpoint.player(anchor.worldKey,anchor.dimension,anchor.playerUuid,
                        NearbyInventoryAdapter.BACKPACK,1,slot),identity,limit,intoMachine));
        search.requireSearchCurrent();
        int selected=choice.slot,quantity=choice.amount;
        if(selected<0){
            if(recovery!=null&&!choice.noSpace){
                if(choice.exchangeSlot>=0){
                    BackpackFluidExchange exchange=new BackpackFluidExchange(player,point.worldKey,transfer);
                    BackpackFluidExchange.Request swap=exchange.prepare(anchor,protectedSlots(bag,reservedItems),bag,
                            identity,choice.exchangeSlot,choice.tail);
                    if(swap!=null){
                        recovery.before.read();
                        String task=UUID.randomUUID().toString();
                        Path folder=Paths.get("config","gtnhwalking","server-fluid",anchor.playerUuid);
                        Journal pending=new Journal(folder,anchor,task,swap.toData());
                        BackpackFluidExchange.Result result=exchange.execute(swap,pending);
                        pending.finish(result.evidence);
                        if(!result.confirmed){throw new IllegalStateException("换装结果未知，禁止重发");}
                        recovery.exchanged=result;
                    }else if(exchange.lacksSpace()){throw new NoSpace();}
                    else{recovery.need(transfer,identity,choice.amount,choice.tail);}
                    return null;
                }
                if(!intoMachine&&(direction.inputCleanup()||recovery.needsReceiver(seen.matchingAmount(identity),amount))){
                    recovery.need(transfer,identity,maximum,0);
                    return null;
                }
            }
            if(direction.inputCleanup()&&!choice.noSpace){throw new Blocked("缺少能按量取回原输入液的载体");}
            noCarrier(seen,amount,intoMachine,choice.noSpace,choice.keepSlot);
            return null;
        }
        String task=UUID.randomUUID().toString();
        GenericFluidTransfer.Request request=prepare(transfer,task,point,direction,selected,identity,quantity);
        if(!request.compatibleBackpack(bag)||!GenericFluidPort.sameOrdered(seen.tanks,request.tanksBefore)){
            throw new IllegalStateException("选择载体后背包或原罐已改变");
        }
        Path folder=Paths.get("config","gtnhwalking","server-fluid",anchor.playerUuid);
        Journal pending=new Journal(folder,anchor,task,request.toData());
        GenericFluidTransfer.Result result=transfer.execute(request,pending,()->{
            if(!Boolean.TRUE.equals(GenericInventoryPort.call(world,xyz,position,"blockExists","func_72899_e"))
                    ||tile!=GenericInventoryPort.call(world,xyz,position,"getTileEntity","func_147438_o")){
                throw new IllegalStateException("当前流体端口已变化");
            }
        });
        // 输入清理方向由单人的联合事务逐格核对输入差量及其它罐原值，不借用输出方向的检查。
        if(result.confirmed&&!direction.inputCleanup()){verifyDelta(seen,result.tanksAfter,intoMachine?quantity:-quantity);}
        pending.finish(result.evidence);
        if(!result.confirmed||result.actualMb!=quantity){throw new IllegalStateException("流体转移未确认，禁止自动重发");}
        if(intoMachine){merge(player,folder,anchor,task);}
        return result;
    }

    static List<Integer> protectedSlots(List<Stack> bag,Map<String,Long> reserved)throws Blocked {
        reservedCarriers(bag,reserved);
        List<Integer> slots=new ArrayList<>(36);
        Map<String,Long> left=new LinkedHashMap<>(reserved);
        for(Stack stack:bag){
            long held=left.getOrDefault(stack.item,0L);
            int locked=(int)Math.min(held,stack.count);
            slots.add(locked);
            if(locked>0){left.put(stack.item,held-locked);}
        }
        return slots;
    }

    public static boolean acceptsBorrow(Object player,Endpoint at,String item,String identity,int maximum,int tail,Object sample)throws Exception {
        GenericFluidTransfer transfer=new GenericFluidTransfer(player,at.worldKey);
        if(!identity.endsWith(":null")){transfer.rememberExchangeSample(identity,sample);}
        org.betterautosteve.task.TaskRuntime.FluidCarrierSelection candidate=transfer.inspectStoredFillCarrier(at,identity,maximum);
        if(candidate==null||!item.equals(candidate.empty.item)||candidate.initialMb!=0){return false;}
        return tail==0||candidate.amountMb==maximum&&new BackpackFluidExchange(player,at.worldKey,transfer)
                .acceptsExchange(at,identity,maximum,tail);
    }

    static GenericFluidTransfer.Request prepare(GenericFluidTransfer transfer,String task,Address point,Direction direction,
            int selected,String identity,int quantity)throws Exception {
        try{
            return transfer.prepare(task,task,task,task,1,0,0,0,point,direction,selected,identity,quantity,RESERVATIONS);
        }catch(GenericFluidTransfer.ReturnMergeDeniedException denied){
            // 仅此处尚未建立写前记录。权限查询异常、写后变化和未知回执均不得转为腾位重试。
            throw new NoSpace();
        }
    }

    // 一次只搬一件。按服务端实物汇总完整身份，保留数量之外的同种件仍可正常使用。
    static Set<String> reservedCarriers(List<Stack> bag,Map<String,Long> reservedItems)throws Blocked {
        if(reservedItems.isEmpty()){return Collections.emptySet();}
        Map<String,Long> left=new LinkedHashMap<>(reservedItems);
        for(Stack stack:bag){
            if(stack.count>0){left.computeIfPresent(stack.item,(id,need)->need<stack.count?null:need-stack.count);}
        }
        for(Map.Entry<String,Long> item:left.entrySet()){
            if(item.getValue()>0){throw new Blocked("缺料 · "+item.getKey()+" × "+item.getValue());}
        }
        return left.keySet();
    }

    static Observation select(GenericFluidPort port,Address anchor,String identity,boolean intoMachine)throws ReflectiveOperationException {
        Observation selected=intoMachine?ServerStockReader.input(port,anchor,identity)
                :port.captureStoredFluids(anchor).get(identity);
        if(selected==null){
            // 来源发现只发布允许抽取的现货。若目标仍在真实输出格，拒绝抽取不能误报为空罐。
            for(int side=0;side<6;side++){
                Address at=new Address(anchor.worldKey,anchor.dimension,anchor.x,anchor.y,anchor.z,side);
                Observation visible=port.frame(at).observation;
                if(visible.tanks.stream().noneMatch(t->identity.equals(t.identity))){continue;}
                Observation output=port.capture(at,identity,false);
                if(output.matchingAmount(identity)>0){throw new Blocked("输出罐已有目标流体，未核实可抽取的访问面");}
            }
            return null;
        }
        Observation live=port.capture(selected.address,identity,intoMachine);
        if(!Boolean.TRUE.equals(live.directionAllowed)){throw new Blocked("流体访问面许可已变化");}
        if(live.directedTank!=selected.directedTank||!GenericFluidPort.sameOrdered(selected.tanks,live.tanks)){
            throw new ReflectiveOperationException("自动选面后储液格或内容变化");
        }
        return live;
    }

    /** 仅在尚未尝试写入时向上层报告可明确判定的缺料。 */
    public static class Blocked extends ReflectiveOperationException {
        private static final long serialVersionUID=1L;
        Blocked(String reason){super(reason);}
    }
    /** 已核实载体与数量匹配，尚未派发任何写入，唯一障碍是返还或装液所需的位置。 */
    public static final class NoSpace extends Blocked {
        private static final long serialVersionUID=1L;
        public final int keepSlot;
        NoSpace(){this(-1);}
        NoSpace(int keepSlot){super("背包没有容纳流体载体或余液的空间");this.keepSlot=keepSlot;}
    }

    static long noCarrier(Observation seen,long amount,boolean fill,boolean noSpace,int keepSlot)throws Blocked {
        if(noSpace){throw new NoSpace(keepSlot);}
        // 实查后新产出的流体可能刚好够装整件。原许可不能扩大，只确认零写入并随回执重读实物。
        if(!fill&&seen.matchingAmount(seen.checkedFluidIdentity)>amount){return 0;}
        throw new Blocked("没有能按请求数量搬运的流体载体");
    }

    static int cleanupAmount(Observation seen,String identity,long amount)throws Blocked {
        return cleanupAmount(seen,identity,amount,0,0);
    }
    static int cleanupAmount(Observation seen,String identity,long amount,int expected,int capacity)throws Blocked {
        Tank input=seen.tanks.get(0);
        if(capacity!=0&&(input.capacityMb!=Math.abs(capacity)||expected>0&&(capacity<0)!=(seen.tanks.size()==2))
                ||!identity.equals(input.identity)||input.amountMb!=(expected>0?expected:amount)
                ||amount<1||amount>input.amountMb||expected<0){
            throw new Blocked("取回前输入罐的流体身份或余量已变化");
        }
        return Math.toIntExact(amount);
    }

    static int limit(Observation seen,long amount,boolean fill)throws Exception {
        String identity=seen.checkedFluidIdentity;
        // GT 空输出时 canDrain 也会返回 false。已确认没有目标液体时只等待。
        if(!fill&&seen.matchingAmount(identity)==0){return 0;}
        if(!Boolean.TRUE.equals(seen.directionAllowed)){throw new IllegalStateException("流体方向未获许可");}
        if(!fill){return (int)Math.min(Integer.MAX_VALUE,Math.min(amount,seen.matchingAmount(identity)));}
        if(seen.directedTank<0){throw new IllegalStateException("无法核实输入液格");}
        Tank target=seen.tanks.get(seen.directedTank);
        if(target.amountMb>0&&!identity.equals(target.identity)){throw new Blocked("输入罐中有其它流体");}
        if(amount>(long)target.capacityMb-target.amountMb){throw new Blocked("输入液格剩余容量不足，无法投入设置的数量");}
        return Math.toIntExact(amount);
    }

    /** 单人联合事务先核总量守恒。已知物理液格时再排除相同液体在相邻液格间误动。 */
    static void verifyDelta(Observation before,List<Tank> after,int delta){
        if(before.directedTank<0){return;}
        List<Tank> expected=new ArrayList<>(before.tanks);
        Tank target=expected.get(before.directedTank);
        int amount=Math.addExact(target.amountMb,delta);
        expected.set(before.directedTank,Tank.fromIdentity(amount==0?null:before.checkedFluidIdentity,amount,target.capacityMb));
        if(!GenericFluidPort.sameOrdered(expected,after)){throw new IllegalStateException("输入或输出液格变化不符，禁止自动重发");}
    }

    /** 单独腾位只操作请求玩家的 36 个主背包槽，与注液后整理共用逐笔写前记录。 */
    public static int mergeEmptyCarriers(Object player,String worldKey,int dimension)throws Exception {
        if(!Integer.valueOf(dimension).equals(GenericInventoryPort.field(player,"dimension","field_71093_bK"))){
            throw new IllegalStateException("空载体合堆时玩家维度已变化");
        }
        UUID uuid=(UUID)GenericInventoryPort.field(player,"entityUniqueID","field_96093_i");
        Endpoint anchor=Endpoint.player(worldKey,dimension,uuid.toString(),NearbyInventoryAdapter.BACKPACK,1,0);
        return merge(player,Paths.get("config","gtnhwalking","server-fluid",anchor.playerUuid),anchor,UUID.randomUUID().toString());
    }

    private static int merge(Object player,Path folder,Endpoint anchor,String task)throws Exception {
        EmptyFluidCarrierMerge merger=new EmptyFluidCarrierMerge(player,anchor.worldKey);
        // 每次合堆至少腾空一格或填满一个目标，背包只有 36 个主槽。
        for(int count=0;count<36;count++){
            EmptyFluidCarrierMerge.Request next=merger.prepare(anchor,RESERVATIONS);
            if(next==null){return count;}
            Journal pending=new Journal(folder,anchor,task,next.toData());
            EmptyFluidCarrierMerge.Result result=merger.execute(next,pending);
            pending.finish(result.evidence);
            if(!result.confirmed){throw new IllegalStateException("空载体合堆未确认，禁止自动重发");}
        }
        throw new IllegalStateException("空载体合堆未在主背包槽数范围内结束");
    }

    /** 每个动作单独留证，含服务端实际选择的载体槽和前态。旧记录不参与新一轮调度。 */
    static final class Journal implements GenericFluidTransfer.PendingScope {
        private final Path file;
        private final Map<String,Object> row=new LinkedHashMap<>();
        private final String world;
        Journal(Path folder,Endpoint anchor,String task,Map<String,Object> request)throws Exception {
            Files.createDirectories(folder);
            if(!Files.isDirectory(folder,LinkOption.NOFOLLOW_LINKS)){throw new IllegalStateException("流体记录目录不可用");}
            world=anchor.worldKey;
            file=folder.resolve(UUID.randomUUID()+".json");
            row.put("worldKey",world);row.put("player",anchor.playerUuid);row.put("dimension",anchor.dimension);
            row.put("task",task);row.put("node",request.get("actionId"));row.put("action",request);
            row.put("receipt",null);row.put("fed",false);row.put("cargo",Collections.emptyList());
            SerialRuntimeJournal.write(file,world,row);
        }
        @Override public void requireDurablePending(Map<String,Object> request)throws Exception {
            if(!request.equals(row.get("action"))||!CatalystLedger.sameRequest(row,SerialRuntimeJournal.evidence(file,world))){
                throw new IllegalStateException("流体写前记录与本次服务端动作不符");
            }
        }
        void finish(Map<String,Object> receipt)throws Exception {
            if(row.get("action")==null||!row.get("action").equals(receipt.get("request"))
                    ||!CatalystLedger.sameRequest(row,SerialRuntimeJournal.evidence(file,world))){
                throw new IllegalStateException("流体回执或原写前记录与原请求不一致");
            }
            row.put("action",null);row.put("receipt",receipt);
            SerialRuntimeJournal.write(file,world,row);
        }
    }
}
