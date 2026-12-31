package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import org.betterautosteve.task.TaskRuntime.FluidCarrierSelection;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** 单件正规流体容器与侧面端口的联合转移；唯一Runtime负责先持久pending，再调用此内核。 */
public final class GenericFluidTransfer {
    /** 正规接口读取的单件净含量。只作为盘点证据，实际注液仍核真实载体及隔离排液结果。 */
    public static final class Contents {
        public final String identity;
        public final int amountMb;
        public final boolean partial;
        public Contents(String identity,int amountMb,boolean partial){
            if(identity==null||identity.isEmpty()||amountMb<1){throw new IllegalArgumentException("容器流体身份或单件量无效");}
            this.identity=identity;this.amountMb=amountMb;this.partial=partial;
        }
        public void record(Map<String,Contents> contents,String item){
            Contents other=contents.putIfAbsent(item,this);
            if(other!=null&&(!identity.equals(other.identity)||amountMb!=other.amountMb||partial!=other.partial)){
                throw new IllegalStateException("同一完整物品身份的容器内容不一致");
            }
        }
    }
    public enum Direction {
        CARRIER_TO_TANK, TANK_TO_CARRIER, INPUT_TANK_TO_CARRIER, SEPARATE_INPUT_TANK_TO_CARRIER;
        public boolean inputCleanup(){return this==INPUT_TANK_TO_CARRIER||this==SEPARATE_INPUT_TANK_TO_CARRIER;}
    }
    /** 必须查询已落盘的同action/episode/config及完整request；不能以布尔值或缓存模拟持久成功。 */
    public interface PendingScope {void requireDurablePending(Map<String,Object> request)throws Exception;}
    private final Access access;
    private final Thread owner=Thread.currentThread();
    private final Set<String> used=new HashSet<String>();
    private boolean unknown;
    private Preparation preparation;
    public GenericFluidTransfer(Object player,String worldKey)throws ReflectiveOperationException {this(new ReflectiveAccess(player,worldKey));}
    GenericFluidTransfer(Access access){if(access==null){throw new IllegalArgumentException("缺少流体联合转移端口");}this.access=access;}
    public boolean needsRescan(){return unknown;}
    /** null 仅表示分片读未结束。完成后发布确认为输入的液罐，包括空罐。 */
    public GenericFluidPort.Tank pollInputCleanupTank(GenericFluidPort.Address address,boolean requireSeparateOutput)throws Exception {
        thread();
        if(unknown||preparation!=null){throw new IllegalStateException("上一笔流体转移未确认；无法核对输入罐");}
        return access.pollInputCleanupTank(address,requireSeparateOutput);
    }
    /** 只核当前共享仓储单件的正规可逆容器资格；不取物、不访问罐体、不建立任务所有权。 */
    public Stack inspectCarrier(Endpoint source,String fluidIdentity,int amountMb)throws Exception {
        thread();if(unknown){throw new IllegalStateException("前次流体结果未知，禁止取得新载体资格");}
        return access.inspectCarrier(source,fluidIdentity,amountMb);
    }
    public FluidCarrierSelection inspectCarrierAmount(Endpoint source,String fluidIdentity,int maxMb)throws Exception {
        thread();if(unknown){throw new IllegalStateException("前次流体结果未知，禁止发现新载体");}
        FluidCarrierSelection result=access.inspectCarrierAmount(source,fluidIdentity,maxMb);
        return source.playerUuid==null&&result!=null&&result.initialMb>0?null:result;
    }
    /** 仅发现可整件取回背包的载体。实际续装前必须按背包现状重新核验。 */
    public FluidCarrierSelection inspectStoredFillCarrier(Endpoint source,String fluidIdentity,int maxMb)throws Exception {
        thread();if(unknown){throw new IllegalStateException("前次流体结果未知，禁止发现新载体");}
        if(!GenericInventoryPort.endpoint(source)||source.playerUuid!=null||source.inventorySlots<=0){return null;}
        return access.inspectCarrierAmount(source,fluidIdentity,maxMb);
    }
    /** 样本只从已到达的罐或已核实的容器复制，不能替代搬运时的权限及源液复核。 */
    Object exchangeSample(String identity,int amount)throws Exception {
        thread();
        if(unknown||amount<1){throw new IllegalStateException("无法为换装提供已核实的流体样本");}
        if(!(access instanceof ReflectiveAccess)){return null;}
        return ((ReflectiveAccess)access).carrierRegistry().taggedFluid(identity,amount);
    }
    void rememberExchangeSample(String identity,Object sample)throws Exception {
        thread();
        if(unknown||sample==null||!identity.equals(GenericFluidPort.sampleIdentity(sample))||!(access instanceof ReflectiveAccess)){
            throw new IllegalStateException("本轮借用试装样本身份无效");
        }
        ((ReflectiveAccess)access).carrierRegistry().rememberTagged(identity,sample);
    }
    public void rememberFillSample(GenericFluidPort.Address address,String identity,boolean inputOnly)throws Exception {
        thread();if(unknown){throw new IllegalStateException("前次流体结果未知，禁止发现新载体");}
        if(!identity.endsWith(":null")){access.rememberFillSample(address,identity,inputOnly);}
    }
    public FluidCarrierSelection inspectFilledCarrierAmount(Endpoint source,String fluidIdentity,int maxMb)throws Exception {
        thread();if(unknown){throw new IllegalStateException("前次流体结果未知，禁止发现新满载材料");}
        return access.inspectFilledCarrierAmount(source,fluidIdentity,maxMb);
    }
    public Map<String,Long> inspectBackpackFluid(Endpoint anchor,List<Stack> expected)throws Exception {
        thread();
        if(unknown){throw new IllegalStateException("前次流体结果未知，须先核对原动作");}
        return access.inspectBackpackFluid(anchor,expected);
    }
    /** null表示完整主背包及正规流体接口仍在逐片核验。 */
    public Map<String,Long> pollInspectBackpackFluid(Endpoint anchor,List<Stack> expected)throws Exception {
        thread();if(unknown){throw new IllegalStateException("前次流体结果未知，须先核对原动作");}
        return access.pollInspectBackpackFluid(anchor,expected);
    }
    /** 只读候选探查复用任务当前主背包，不签发填排许可。 */
    public FluidCarrierSelection inspectBackpackCarrier(GenericInventoryPort.PlayerRead search,Endpoint source,
            String identity,int maximum,boolean filled)throws Exception {
        thread();if(unknown){throw new IllegalStateException("前次流体结果未知，须先核对原动作");}
        return access.inspectBackpackCarrier(search,source,identity,maximum,filled);
    }
    public Map<String,Long> pollInspectBackpackFluid(GenericInventoryPort.PlayerRead search,Endpoint anchor,List<Stack> expected)throws Exception {
        thread();if(unknown){throw new IllegalStateException("前次流体结果未知，须先核对原动作");}
        return access.pollInspectBackpackFluid(search,anchor,expected);
    }
    public Map<String,Long> pollInspectBackpackFluid(GenericInventoryPort.PlayerRead search,Endpoint anchor,List<Stack> expected,
            Map<String,Contents> contents)throws Exception {
        thread();if(unknown){throw new IllegalStateException("前次流体结果未知，须先核对原动作");}
        return access.pollInspectBackpackFluid(search,anchor,expected,contents);
    }
    /** 仅供预检重查。沿用物品双读的同一快照，每片至少核一槽，最后一片复核副本与真实背包。 */
    public Map<String,Long> inspectFreshBackpackFluid(GenericInventoryPort.PlayerRead search,Endpoint anchor,List<Stack> expected,
            Map<String,Contents> contents)throws Exception {
        thread();
        if(unknown||preparation!=null||search==null){throw new IllegalStateException("无法在未确认的流体事务中重查背包");}
        search.requireSearchCurrent();
        for(int slice=0;slice<=36;slice++){
            Map<String,Long> observed=pollInspectBackpackFluid(search,anchor,expected,contents);
            search.checkFreshBudget();
            if(observed!=null){return observed;}
        }
        access.discardRead();
        throw new IllegalStateException("流体背包即时复核超过有限步骤");
    }
    /** 仓储调用方负责建立授权、隔离单件及回调前后的原栈和副本稳定性证明。 */
    Contents inspectContents(Object isolated)throws ReflectiveOperationException {
        thread();if(unknown){throw new IllegalStateException("前次流体结果未知，须先核对原动作");}
        try{return access.inspectContents(isolated);}
        catch(ReflectiveOperationException|RuntimeException failure){throw failure;}
        catch(Exception failure){throw new ReflectiveOperationException("仓储流体容器读取失败",failure);}
    }
    public void discardRead(){thread();preparation=null;access.discardRead();}
    public static final class Request {
        public final String taskId,snapshotId,actionId,episode,fluidIdentity;
        public final long generation,bindingRevision,sequence;public final int node,carrierSlot,sourceSlot,amountMb,schemaVersion;
        public final GenericFluidPort.Address address;public final Direction direction;
        public final List<Stack> backpackBefore;public final List<Integer> privateReserved;
        public final List<GenericFluidPort.Tank> tanksBefore;public final Stack carrierAfter;
        // 现场资格只在本进程保留；历史纯数据只能核对事实，不能重新绑定另一物理端口。
        private final Object observedTile,observedStorage;
        private final Candidate preparedCandidate;
        private final Set<String> carriers;
        private Request(String taskId,String snapshotId,String actionId,String episode,long generation,long revision,long sequence,int node,
                GenericFluidPort.Address address,Direction direction,int slot,String fluidIdentity,int amountMb,List<Integer> reserved,State before,Stack after){
            this(taskId,snapshotId,actionId,episode,generation,revision,sequence,node,address,direction,slot,slot,fluidIdentity,amountMb,reserved,before,after,1);
        }
        private Request(String taskId,String snapshotId,String actionId,String episode,long generation,long revision,long sequence,int node,
                GenericFluidPort.Address address,Direction direction,int slot,int source,String fluidIdentity,int amountMb,List<Integer> reserved,State before,Stack after,int version){
            this(taskId,snapshotId,actionId,episode,generation,revision,sequence,node,address,direction,slot,source,fluidIdentity,amountMb,reserved,before,after,version,null,Collections.emptySet());
        }
        private Request(String taskId,String snapshotId,String actionId,String episode,long generation,long revision,long sequence,int node,
                GenericFluidPort.Address address,Direction direction,int slot,int source,String fluidIdentity,int amountMb,List<Integer> reserved,State before,Stack after,int version,Candidate candidate,Set<String> carriers){
            this.carriers=carriers;
            observedTile=candidate==null?null:before.tile;observedStorage=before.storage;preparedCandidate=candidate;
            this.taskId=text(taskId);this.snapshotId=text(snapshotId);this.actionId=text(actionId);this.episode=text(episode);this.fluidIdentity=text(fluidIdentity);
            if(generation<1||revision<0||sequence<0||sequence==Long.MAX_VALUE||node<0||node>=512||address==null||direction==null||slot<0||slot>=36||amountMb<1){throw new IllegalArgumentException("流体联合请求身份或数量无效");}
            this.generation=generation;bindingRevision=revision;this.sequence=sequence;this.node=node;this.address=address;this.direction=direction;carrierSlot=slot;this.amountMb=amountMb;
            backpackBefore=before.backpack;tanksBefore=before.tanks;privateReserved=privateCounts(reserved,backpackBefore);
            schemaVersion=version;sourceSlot=source;
            if(direction.inputCleanup()&&(tanksBefore.size()>2
                    ||direction==Direction.SEPARATE_INPUT_TANK_TO_CARRIER&&tanksBefore.size()!=2
                    ||available(before,direction,fluidIdentity)<amountMb)){
                throw new IllegalArgumentException("输入罐清理请求的液量或独立罐布局无效");
            }
            if(source<0||source>=36||after==null||after.count>1||privateReserved.get(source)!=0||privateReserved.get(slot)!=0
                    ||direction!=Direction.CARRIER_TO_TANK&&after.count!=1
                    ||backpackBefore.get(source).count<1||java.util.Objects.equals(backpackBefore.get(source).item,after.item)
                    ||version==1&&(source!=slot||backpackBefore.get(slot).count!=1||after.count!=1)
                    ||version==2&&(source==slot?backpackBefore.get(source).count!=1&&after.count!=0:backpackBefore.get(source).count<2||backpackBefore.get(slot).count!=0)
                    ||version==3&&(direction==Direction.CARRIER_TO_TANK||source==slot||!mergeable(backpackBefore.get(slot),after))
                    ||version==4&&(direction!=Direction.CARRIER_TO_TANK||source==slot||backpackBefore.get(source).count<2
                            ||!returnMergeable(backpackBefore.get(slot),after))) {
                throw new IllegalArgumentException("容器来源、返还槽或private基线不符");}
            carrierAfter=after;
        }
        public Map<String,Object> toData(){
            Map<String,Object> result=new LinkedHashMap<String,Object>();result.put("schemaVersion",schemaVersion);result.put("kind","fluid-carrier-joint-request");
            if(schemaVersion>=2){result.put("sourceSlot",sourceSlot);}
            result.put("taskId",taskId);result.put("snapshotId",snapshotId);result.put("actionId",actionId);result.put("episode",episode);result.put("generation",generation);result.put("bindingRevision",bindingRevision);
            result.put("sequence",sequence);result.put("node",node);result.put("address",address.toData());result.put("direction",direction.name());result.put("carrierSlot",carrierSlot);
            result.put("fluidIdentity",fluidIdentity);result.put("amountMb",amountMb);result.put("backpackBefore",bagData(backpackBefore));result.put("privateReserved",privateReserved);
            result.put("tanksBefore",tankData(tanksBefore));result.put("carrierAfter",Collections.unmodifiableMap(carrierAfter.toData()));return Collections.unmodifiableMap(result);
        }
        public static Request fromData(Map<String,Object> data){
            int version=integer(data,"schemaVersion");
            Map<String,Object> original=data;
            if(version>=2){data=new LinkedHashMap<String,Object>(data);data.remove("sourceSlot");}
            fields(data,"schemaVersion","kind","taskId","snapshotId","actionId","episode","generation","bindingRevision","sequence","node","address","direction","carrierSlot","fluidIdentity","amountMb","backpackBefore","privateReserved","tanksBefore","carrierAfter");
            if((version<1||version>4)||!"fluid-carrier-joint-request".equals(data.get("kind"))){throw new IllegalArgumentException("未知流体联合请求版本");}
            List<Stack> bag=readBag(data.get("backpackBefore"));List<GenericFluidPort.Tank> tanks=readTanks(data.get("tanksBefore"));
            List<Integer> reserved=new ArrayList<Integer>();for(Object value:list(data.get("privateReserved"),36,36)){reserved.add(exactInt(value));}
            return new Request(string(data,"taskId"),string(data,"snapshotId"),string(data,"actionId"),string(data,"episode"),number(data,"generation"),number(data,"bindingRevision"),number(data,"sequence"),integer(data,"node"),
                    GenericFluidPort.Address.fromData(map(data.get("address"))),Direction.valueOf(string(data,"direction")),integer(data,"carrierSlot"),version>=2?integer(original,"sourceSlot"):integer(data,"carrierSlot"),string(data,"fluidIdentity"),integer(data,"amountMb"),reserved,
                    new State(new Object(),bag,tanks,null),readStack(data.get("carrierAfter")),version);
        }
        public Stack unitBefore(){Stack value=backpackBefore.get(sourceSlot);return new Stack(value.item,1,value.stackLimit,value.slotLimit);}
        /** 仅供在场请求核对前一轮组合。调用方还须保留前一轮已核实的其它容器身份。 */
        public boolean compatibleBackpack(List<Stack> earlier){
            return preparedCandidate!=null&&earlier!=null&&earlier.size()==36
                    &&GenericFluidTransfer.compatibleBackpack(this,earlier)&&sameCarriers(backpackBefore,earlier,carriers);
        }
        public List<Stack> expectedBackpack(){
            return expectedBackpack(backpackBefore);
        }
        private List<Stack> expectedBackpack(List<Stack> operationBefore){
            List<Stack> bag=new ArrayList<Stack>(operationBefore);
            Stack source=bag.get(sourceSlot);
            if(sourceSlot==carrierSlot&&source.count>1&&carrierAfter.count==0){bag.set(sourceSlot,new Stack(source.item,source.count-1,source.stackLimit,source.slotLimit));}
            else{
                if(sourceSlot!=carrierSlot){
                    // 新合堆事务的单件源实际写null；空槽描述不继承已消耗物品的堆叠上限。
                    int sourceLimit=schemaVersion==3&&source.count==1?64:source.stackLimit;
                    bag.set(sourceSlot,new Stack(source.count==1?null:source.item,source.count-1,sourceLimit,source.slotLimit));
                }
                Stack target=backpackBefore.get(carrierSlot);
                bag.set(carrierSlot,schemaVersion>=3?new Stack(target.item,target.count+1,target.stackLimit,target.slotLimit):carrierAfter);
            }
            return Collections.unmodifiableList(bag);
        }
    }
    /** 纯前后事实供Store持久；不是现有物品TransferReceipt，不能据此跳过联合WAL版本扩展。 */
    public static final class Result {
        public final Request request;public final boolean confirmed;public final int actualMb;public final Map<String,Object> evidence;
        public final List<Stack> operationBefore,backpackAfter;public final List<GenericFluidPort.Tank> tanksAfter;
        private Result(Request request,boolean confirmed,int actualMb,State after,String reason,List<Stack> operationBefore){
            this.request=request;this.confirmed=confirmed;this.actualMb=actualMb;backpackAfter=after==null?null:after.backpack;tanksAfter=after==null?null:after.tanks;
            this.operationBefore=Collections.unmodifiableList(new ArrayList<Stack>(operationBefore));
            Map<String,Object> data=new LinkedHashMap<String,Object>();
            data.put("kind","fluid-carrier-joint-result");data.put("schemaVersion",1);data.put("request",request.toData());data.put("status",confirmed?"CONFIRMED":"UNKNOWN");
            if(!sameBag(request.backpackBefore,operationBefore)){data.put("schemaVersion",2);data.put("operationBefore",bagData(operationBefore));}
            data.put("actualMb",actualMb);data.put("reason",reason);data.put("backpackAfter",after==null?null:bagData(after.backpack));data.put("tanksAfter",after==null?null:tankData(after.tanks));
            evidence=Collections.unmodifiableMap(data);
        }
        public static Result fromData(Map<String,Object> data){
            int version=integer(data,"schemaVersion");
            if(version==2){fields(data,"kind","schemaVersion","request","status","actualMb","reason","backpackAfter","tanksAfter","operationBefore");}
            else{fields(data,"kind","schemaVersion","request","status","actualMb","reason","backpackAfter","tanksAfter");}
            if((version!=1&&version!=2)||!"fluid-carrier-joint-result".equals(data.get("kind"))){throw new IllegalArgumentException("未知流体联合结果版本");}
            Request request=Request.fromData(map(data.get("request")));String status=string(data,"status"),reason=stringAllowEmpty(data,"reason");int actual=integer(data,"actualMb");
            List<Stack> operationBefore=version==1?request.backpackBefore:readBag(data.get("operationBefore"));
            if(version==2&&(sameBag(request.backpackBefore,operationBefore)||!compatibleBackpack(request,operationBefore))){
                throw new IllegalArgumentException("流体操作基线与已授权载体、返还槽或预留不符");
            }
            if(!"CONFIRMED".equals(status)&&!"UNKNOWN".equals(status)||actual< -1||reason.length()>512
                    ||(data.get("backpackAfter")==null)!=(data.get("tanksAfter")==null)){throw new IllegalArgumentException("流体联合结果状态或证据无效");}
            State after=data.get("backpackAfter")==null?null:new State(new Object(),readBag(data.get("backpackAfter")),readTanks(data.get("tanksAfter")),null);
            boolean confirmed="CONFIRMED".equals(status);
            if(confirmed&&(actual!=request.amountMb||after==null||!reason.isEmpty()||!completed(request,after,operationBefore))
                    ||!confirmed&&reason.isEmpty()){throw new IllegalArgumentException("流体确认缺少完整联合守恒或未知原因");}
            return new Result(request,confirmed,actual,after,reason,operationBefore);
        }
    }
    /** 规划仅建立可观察before及正规注册容器结果；不simulate、不填排、不建立WAL。 */
    public Request prepare(String taskId,String snapshotId,String actionId,String episode,long generation,long revision,long sequence,int node,
            GenericFluidPort.Address address,Direction direction,int carrierSlot,String fluidIdentity,int amountMb,List<Integer> reserved)throws Exception {
        thread();if(unknown){throw new IllegalStateException("前次流体结果未知，禁止新转移");}
        if(preparation!=null){throw new IllegalStateException("流体分片准备尚未结束");}
        if(address==null||direction==null||carrierSlot<0||carrierSlot>=36||fluidIdentity==null||amountMb<1){throw new IllegalArgumentException("缺少明确流体计划");}
        State before=access.capture(address);List<Integer> counts=privateCounts(reserved,before.backpack);
        if(before.backpack.get(carrierSlot).count<1||counts.get(carrierSlot)!=0){throw new IllegalArgumentException("容器为空或属于private");}
        if(available(before,direction,fluidIdentity)<amountMb){throw new IllegalArgumentException("完整可观察端口数量或容量不足，不尝试填排");}
        Candidate candidate=access.candidate(before,address,direction,carrierSlot,fluidIdentity,amountMb);
        requireCandidate(candidate,fluidIdentity,amountMb);Set<String> carriers=access.carriers(before,null);
        int resultSlot=resultSlot(before,counts,carrierSlot,candidate,direction);
        State fresh=access.capture(address);
        if(!same(before,fresh,direction)||!access.stable(before)||!access.candidateStable(candidate)){throw new IllegalStateException("流体容器规划期间联合资源变化");}
        int version=resultVersion(before,carrierSlot,resultSlot,direction);
        return new Request(taskId,snapshotId,actionId,episode,generation,revision,sequence,node,address,direction,resultSlot,carrierSlot,fluidIdentity,amountMb,counts,before,candidate.after,version,candidate,carriers);
    }
    /** 只读准备持有同一请求身份；准备未完成时绝不建立WAL或真实填排。 */
    public Request pollPrepare(String taskId,String snapshotId,String actionId,String episode,long generation,long revision,long sequence,int node,
            GenericFluidPort.Address address,Direction direction,int carrierSlot,String fluidIdentity,int amountMb,List<Integer> reserved)throws Exception {
        thread();if(unknown){throw new IllegalStateException("前次流体结果未知，禁止新转移");}
        if(address==null||direction==null||carrierSlot<0||carrierSlot>=36||fluidIdentity==null||amountMb<1||reserved==null){throw new IllegalArgumentException("缺少明确流体计划");}
        List<Object> key=java.util.Arrays.<Object>asList(taskId,snapshotId,actionId,episode,generation,revision,sequence,node,
                address==null?null:address.toData(),direction,carrierSlot,fluidIdentity,amountMb,new ArrayList<Integer>(reserved));
        if(preparation==null){preparation=new Preparation(key);}
        Preparation current=preparation;if(!current.key.equals(key)){discardRead();throw new IllegalStateException("流体分片准备身份变化");}
        try{
            if(current.before==null){
                State first=access.pollCapture(address);if(first==null){return null;}
                List<Integer> counts=privateCounts(reserved,first.backpack);
                if(first.backpack.get(carrierSlot).count<1||counts.get(carrierSlot)!=0){throw new IllegalArgumentException("容器为空或属于private");}
                if(available(first,direction,fluidIdentity)<amountMb){
                    // 首次分片返回时已不足只结束本轮观察；未取得执行资格，不构造缺失流体样本。
                    State gate=access.capture(address);
                    if(!same(first,gate,direction)||!access.stable(first)){throw new IllegalStateException("流体首次不足观察末次回调改变联合资源");}
                    throw new CandidateChangedException();
                }
                Candidate candidate=access.candidate(first,address,direction,carrierSlot,fluidIdentity,amountMb);
                requireCandidate(candidate,fluidIdentity,amountMb);
                current.carriers=access.carriers(first,null);
                State gate=access.capture(address);
                if(!same(first,gate,direction)||!access.stable(first)||!access.candidateStable(candidate)){throw new IllegalStateException("初始流体候选派生期间联合资源变化");}
                current.before=first;current.candidate=candidate;return null;
            }
            State fresh=access.pollCapture(address);if(fresh==null){return null;}
            State previous=current.before;
            if(!previous.samePort(fresh)||!access.sameBagLayout(previous,fresh)
                    ||!GenericFluidPort.sameLayout(previous.tanks,fresh.tanks)||!access.stable(fresh)){
                throw new IllegalStateException("流体分片规划期间端口或容量布局变化");
            }
            if(!compatibleBackpack(previous.backpack,fresh.backpack,reserved,carrierSlot,-1,current.candidate.after)
                    ||!sameCarriers(previous.backpack,fresh.backpack,current.carriers)||!unchangedCarriers(previous.backpack,fresh)){throw new CandidateChangedException();}
            privateCounts(reserved,fresh.backpack);
            if(available(fresh,direction,fluidIdentity)<amountMb){
                // 空罐/满罐也会使原生方向检查返回false；此处只取消零动作候选，不授予执行许可。
                Candidate candidate=current.candidate;requireCandidate(candidate,fluidIdentity,amountMb);
                access.permitted(fresh,address,direction,candidate);
                if(!access.candidateStable(candidate)){throw new IllegalStateException("流体准备期间隔离候选变化");}
                State gate=access.capture(address);
                if(!same(fresh,gate,direction)||!access.stable(fresh)){throw new IllegalStateException("流体准备末次回调改变联合资源");}
                throw new CandidateChangedException();
            }
            // 候选派生和最后完整核对在同tick完成，不能固定较早机器流体数量。
            State before=fresh;
            Candidate candidate;
            {
                List<Integer> counts=privateCounts(reserved,before.backpack);
                if(carrierSlot<0||carrierSlot>=36||before.backpack.get(carrierSlot).count<1||counts.get(carrierSlot)!=0){throw new IllegalArgumentException("容器为空或属于private");}
                if(amountMb<1||available(before,direction,fluidIdentity)<amountMb){throw new IllegalArgumentException("完整可观察端口数量或容量不足，不尝试填排");}
                candidate=access.candidate(before,address,direction,carrierSlot,fluidIdentity,amountMb);
                requireCandidate(candidate,fluidIdentity,amountMb);
            }
            List<Integer> counts=privateCounts(reserved,before.backpack);
            int resultSlot=resultSlot(before,counts,carrierSlot,candidate,direction);
            State gate=access.capture(address);
            if(!same(before,gate,direction)||!access.stable(before)||!access.candidateStable(candidate)
                    ||!access.sameCandidateScope(current.candidate,candidate)){
                throw new IllegalStateException("流体容器分片规划期间联合资源变化");
            }
            int version=resultVersion(before,carrierSlot,resultSlot,direction);
            Request result=new Request(taskId,snapshotId,actionId,episode,generation,revision,sequence,node,address,direction,resultSlot,carrierSlot,fluidIdentity,amountMb,counts,before,candidate.after,version,candidate,current.carriers);
            preparation=null;return result;
        }catch(Exception|LinkageError error){preparation=null;access.discardRead();throw error;}
    }
    private static final class Preparation {
        final List<Object> key;State before;Candidate candidate;Set<String> carriers;
        Preparation(List<Object> key){this.key=key;}
    }
    /** 仅表示原请求尚未进行任何真实填排；调用方须先持久记作未执行，再观察新候选。 */
    public static final class CandidateChangedException extends IllegalStateException {
        private static final long serialVersionUID=1L;
        private CandidateChangedException(){super("流体候选数量或身份已正常变化，需要重新观察");}
    }
    /** 真正填排前的最后一项只读检查；抛错时尚未触及罐体或载体。 */
    @FunctionalInterface public interface BeforeMutation {void verify()throws Exception;}

    public Result execute(Request request,PendingScope pending)throws Exception {
        return execute(request,pending,null);
    }

    public Result execute(Request request,PendingScope pending,BeforeMutation guard)throws Exception {
        thread();if(request==null||pending==null){throw new IllegalArgumentException("缺少流体请求及真实持久pending scope");}
        if(preparation!=null){throw new IllegalStateException("流体分片准备尚未结束");}
        if(request.observedTile==null||request.preparedCandidate==null){throw new IllegalStateException("历史流体请求没有本进程现场执行资格");}
        if(unknown||used.contains(request.actionId)||used.size()>=4096){throw new IllegalStateException("流体动作已使用、结果未知或会话动作预算耗尽，不重发");}
        int actual=-1;State latest=null;boolean started=false,checkingGuard=false;
        List<Stack> operationBefore=request.backpackBefore;
        String operation="写前核验";
        try {
            State before=access.capture(request.address);latest=before;
            // 调用方必须等待自己的pending Future成功；回调在任何容器派生/真实填排之前验证完整请求。
            // 先冻结本刻实物，不能把本次回调造成的变化混入等待落盘期间的自然更新。
            checkingGuard=true;pending.requireDurablePending(request.toData());checkingGuard=false;
            if(before.tile!=request.observedTile||before.storage!=request.observedStorage||!GenericFluidPort.sameLayout(request.tanksBefore,before.tanks)
                    ||!access.stable(before)){
                throw new IllegalStateException("持久pending与原物理端口、完整背包或罐体容量布局不符");
            }
            if(!request.compatibleBackpack(before.backpack)||!unchangedCarriers(request.backpackBefore,before)){throw new CandidateChangedException();}
            operationBefore=before.backpack;
            boolean obsolete=!sameTanks(request.tanksBefore,before.tanks,request.direction);
            // 原液已耗尽或换种时不能重新sample；只用先前隔离候选核当前许可，随后零动作取消。
            Candidate candidate=obsolete?request.preparedCandidate:access.candidate(before,request.address,request.direction,request.sourceSlot,request.fluidIdentity,request.amountMb);
            requireCandidate(candidate,request.fluidIdentity,request.amountMb);
            if(!sameStack(candidate.after,request.carrierAfter)||!access.sameCandidateScope(request.preparedCandidate,candidate)){
                throw new IllegalStateException("已落盘容器结果或输入罐身份已改变");
            }
            pending.requireDurablePending(request.toData());
            boolean permitted=access.permitted(before,request.address,request.direction,candidate);
            if(request.schemaVersion==4&&!access.allowReturnMerge(before,request.sourceSlot,request.carrierSlot,candidate)){
                throw new IllegalStateException("返还空载体的合堆权限或载体状态已变化");
            }
            if(!access.candidateStable(candidate)||!obsolete&&!permitted){throw new IllegalStateException("正规流体侧面规则或载体副本已变化");}
            State gate=access.capture(request.address);
            if(!same(before,gate,request.direction)||!access.stable(before)){throw new IllegalStateException("最后pending回调后联合资源或容器副本变化");}
            // WAL等待中的自然变化仅使尚未动手的候选过时；实际填排后仍一律未知不重发。
            if(!sameTanks(request.tanksBefore,gate.tanks,request.direction)){throw new CandidateChangedException();}
            if(guard!=null){
                checkingGuard=true;guard.verify();checkingGuard=false;
                if(!same(gate,access.capture(request.address),request.direction)||!access.stable(gate)||!access.candidateStable(candidate)){
                    throw new IllegalStateException("投料复核回调改变联合资源或容器");
                }
            }
            used.add(request.actionId);unknown=true;started=true;
            operation=request.direction==Direction.CARRIER_TO_TANK?"原生注液":"原生抽液";
            if(request.direction==Direction.CARRIER_TO_TANK){actual=access.fill(gate,request.address,candidate);}
            else {
                GenericFluidPort.Tank drained=access.drain(gate,request.address,candidate);
                actual=drained==null?0:drained.amountMb;
                if(drained!=null&&!request.fluidIdentity.equals(drained.identity)){throw new IllegalStateException("正规排出流体完整身份不符");}
            }
            operation="填排后读回";
            latest=access.capture(request.address);
            if(!latest.samePort(before)||actual!=request.amountMb||!sameBag(operationBefore,latest.backpack)
                    ||!requestTankDelta(request,latest.tanks)
                    ||!access.candidateStable(candidate)){
                throw new IllegalStateException("正规填排实际数量、完整罐体或载体不守恒");
            }
            // 只有罐体实际整份转移确认后才把同一非private槽变形；部分结果绝不猜造半桶或回滚。
            operation="容器替换前核验";
            pending.requireDurablePending(request.toData());
            if(!access.candidateStable(candidate)){throw new IllegalStateException("容器变形前副本变化");}State carrierGate=access.capture(request.address);
            if(!same(latest,carrierGate,request.direction)||!access.stable(latest)){throw new IllegalStateException("容器变形前pending回调改变联合资源");}
            latest=carrierGate;
            operation="返还载体及读回";
            access.replaceCarrier(latest,request,candidate);latest=access.capture(request.address);
            if(!latest.samePort(before)||!completed(request,latest,operationBefore)||!access.candidateStable(candidate)){throw new IllegalStateException("容器变形后完整联合资源不守恒");}
            operation="库存通知及读回";
            access.dirty(latest);latest=access.capture(request.address);
            if(!latest.samePort(before)||!completed(request,latest,operationBefore)||!access.candidateStable(candidate)){throw new IllegalStateException("通知后完整联合资源不守恒");}
            unknown=false;return new Result(request,true,actual,latest,"",operationBefore);
        }catch(Exception|LinkageError error){
            if(checkingGuard){throw error;}
            if(!started&&error instanceof CandidateChangedException){throw (CandidateChangedException)error;}
            used.add(request.actionId);unknown=true;
            try{latest=access.capture(request.address);}catch(Exception|LinkageError unreadable){latest=null;}
            Throwable cause=error;
            while(cause instanceof java.lang.reflect.InvocationTargetException&&cause.getCause()!=null){cause=cause.getCause();}
            String reason=operation+" · "+cause.getClass().getSimpleName()+(cause.getMessage()==null?"":"："+cause.getMessage());
            return new Result(request,false,actual,latest,reason.substring(0,Math.min(reason.length(),512)),operationBefore);
        }
    }
    private static long available(State state,Direction direction,String identity){
        if(direction.inputCleanup()){
            if(state.tanks.isEmpty()){return 0;}
            GenericFluidPort.Tank input=state.tanks.get(0);
            return identity.equals(input.identity)?input.amountMb:0;
        }
        long amount=0;
        for(GenericFluidPort.Tank tank:state.tanks){
            if(direction==Direction.TANK_TO_CARRIER&&identity.equals(tank.identity)){amount=Math.addExact(amount,(long)tank.amountMb);}
            if(direction==Direction.CARRIER_TO_TANK&&(tank.amountMb==0||identity.equals(tank.identity))){amount=Math.addExact(amount,(long)tank.capacityMb-tank.amountMb);}
        }
        return amount;
    }
    private static boolean compatibleBackpack(Request request,List<Stack> actual){
        return compatibleBackpack(request.backpackBefore,actual,request.privateReserved,request.sourceSlot,request.carrierSlot,request.carrierAfter);
    }
    private boolean unchangedCarriers(List<Stack> before,State current)throws Exception {
        if(sameBag(before,current.backpack)){return true;}
        Set<String> changed=access.carriers(current,before);
        if(!access.stable(current)){throw new IllegalStateException("复核变化的容器期间背包或端口变化");}
        return changed.isEmpty();
    }
    private static boolean sameCarriers(List<Stack> before,List<Stack> current,Set<String> carriers){
        for(int i=0;i<36;i++){
            if(!sameStack(before.get(i),current.get(i))&&carriers.contains(before.get(i).item)){return false;}
        }
        return true;
    }
    // 只刷新与本次载体无关、仍占原位且不受预留保护的物品。同种载体和空位变化必须先重新规划。
    private static boolean compatibleBackpack(List<Stack> before,List<Stack> actual,List<Integer> reserved,int source,int target,Stack after){
        String carrier=before.get(source).item;
        for(int slot=0;slot<36;slot++){
            Stack prior=before.get(slot),current=actual.get(slot);
            if(sameStack(prior,current)){continue;}
            if(slot==source||slot==target||reserved.get(slot)!=0||prior.slotLimit!=current.slotLimit||prior.count==0||current.count==0
                    ||carrier.equals(prior.item)||carrier.equals(current.item)||prior.item.equals(after.item)||current.item.equals(after.item)){return false;}
        }
        return true;
    }
    private static boolean completed(Request request,State state,List<Stack> operationBefore){
        if(!requestTankDelta(request,state.tanks)){return false;}
        if(!sameBag(request.expectedBackpack(operationBefore),state.backpack)){return false;}
        return true;
    }
    private static boolean same(State a,State b,Direction direction){
        return a.samePort(b)&&sameBag(a.backpack,b.backpack)&&sameTanks(a.tanks,b.tanks,direction);
    }
    private static boolean sameTanks(List<GenericFluidPort.Tank> a,List<GenericFluidPort.Tank> b,Direction direction){
        return direction.inputCleanup()?GenericFluidPort.sameOrdered(a,b):GenericFluidPort.same(a,b);
    }
    private static boolean sameBag(List<Stack> a,List<Stack> b){if(a.size()!=b.size()){return false;}for(int i=0;i<a.size();i++){if(!sameStack(a.get(i),b.get(i))){return false;}}return true;}
    private static boolean sameStack(Stack a,Stack b){return a.sameValue(b);}
    private static boolean mergeable(Stack target,Stack unit){
        return unit.count==1&&target.count>0&&java.util.Objects.equals(target.item,unit.item)
                &&target.count<Math.min(target.slotLimit,Math.min(target.stackLimit,unit.stackLimit));
    }
    private static boolean returnMergeable(Stack target,Stack unit){
        return unit!=null&&target.stackLimit==unit.stackLimit&&mergeable(target,unit);
    }
    /** 仅作已核实空载体的容量试排。真实事务仍须检查私人份额、原生堆叠和插入许可。 */
    public static int returnMergeSlot(List<Stack> bag,int source,Stack unit){
        for(int slot=0;slot<bag.size();slot++){
            if(slot!=source&&returnMergeable(bag.get(slot),unit)){return slot;}
        }
        return -1;
    }
    private static int resultVersion(State before,int source,int result,Direction direction){
        if(source==result||before.backpack.get(result).count==0){return 2;}
        // schema 3 只记录装液合堆。单列排空返还，旧记录不得改变方向语义。
        return direction==Direction.CARRIER_TO_TANK?4:3;
    }
    /** 仅写前试排时，原生明确拒绝所有可合堆的空载体且没有备用空位。 */
    static final class ReturnMergeDeniedException extends IllegalArgumentException {
        private static final long serialVersionUID=1L;
        private ReturnMergeDeniedException(){super("背包缺少容器返还或余液的可用槽位");}
    }
    private int resultSlot(State before,List<Integer> reserved,int source,Candidate candidate,Direction direction)throws Exception {
        List<Stack> bag=before.backpack;
        Stack after=candidate.after;
        boolean mergeDenied=false;
        if(direction!=Direction.CARRIER_TO_TANK){
            for(int slot=0;slot<36;slot++){
                if(slot!=source&&reserved.get(slot)==0&&mergeable(bag.get(slot),after)){return slot;}
            }
        }else if(bag.get(source).count>1&&after.count==1){
            for(int slot=0;slot<36;slot++){
                if(slot!=source&&reserved.get(slot)==0&&returnMergeable(bag.get(slot),after)){
                    if(access.allowReturnMerge(before,source,slot,candidate)){return slot;}
                    mergeDenied=true;
                }
            }
        }
        if(bag.get(source).count==1||after.count==0){return source;}
        for(int slot=0;slot<36;slot++){if(bag.get(slot).count==0&&reserved.get(slot)==0){return slot;}}
        if(mergeDenied){throw new ReturnMergeDeniedException();}
        throw new IllegalArgumentException("背包缺少容器返还或余液的可用槽位");
    }
    private static void requireCandidate(Candidate candidate,String identity,int amount){
        if(candidate==null||candidate.after==null||candidate.after.count>1||candidate.fluid==null||candidate.fluid.amountMb!=amount||!identity.equals(candidate.fluid.identity)){
            throw new IllegalArgumentException("载体不支持完整已选流体与整件数量");
        }
    }
    private static boolean tankDelta(List<GenericFluidPort.Tank> before,List<GenericFluidPort.Tank> after,String identity,int delta){
        if(before.size()!=after.size()){return false;}List<Integer> capacityA=new ArrayList<Integer>(),capacityB=new ArrayList<Integer>();
        Map<String,Long> amounts=new TreeMap<String,Long>();
        for(GenericFluidPort.Tank tank:before){capacityA.add(tank.capacityMb);if(tank.amountMb>0){amounts.put(tank.identity,Math.addExact(amounts.containsKey(tank.identity)?amounts.get(tank.identity):0L,(long)tank.amountMb));}}
        for(GenericFluidPort.Tank tank:after){capacityB.add(tank.capacityMb);if(tank.amountMb>0){amounts.put(tank.identity,Math.subtractExact(amounts.containsKey(tank.identity)?amounts.get(tank.identity):0L,(long)tank.amountMb));}}
        Collections.sort(capacityA);Collections.sort(capacityB);if(!capacityA.equals(capacityB)){return false;}
        for(Map.Entry<String,Long> entry:amounts.entrySet()){if(entry.getValue()!=(entry.getKey().equals(identity)?-(long)delta:0L)){return false;}}
        return delta==0||amounts.containsKey(identity);
    }
    private static boolean requestTankDelta(Request request,List<GenericFluidPort.Tank> after){
        List<GenericFluidPort.Tank> before=request.tanksBefore;
        if(!request.direction.inputCleanup()){
            return tankDelta(before,after,request.fluidIdentity,request.direction==Direction.CARRIER_TO_TANK?request.amountMb:-request.amountMb);
        }
        if(before.isEmpty()||before.size()!=after.size()){return false;}
        GenericFluidPort.Tank input=before.get(0),remaining=after.get(0);
        return request.fluidIdentity.equals(input.identity)&&remaining.capacityMb==input.capacityMb
                &&remaining.amountMb==input.amountMb-request.amountMb
                &&(remaining.amountMb==0&&remaining.identity==null||request.fluidIdentity.equals(remaining.identity))
                &&GenericFluidPort.sameOrdered(before.subList(1,before.size()),after.subList(1,after.size()));
    }
    private static List<Integer> privateCounts(List<Integer> values,List<Stack> bag){
        if(values==null||values.size()!=36){throw new IllegalArgumentException("缺少完整36槽private基线");}List<Integer> copy=new ArrayList<Integer>();
        for(int i=0;i<36;i++){Integer count=values.get(i);if(count==null||count<0||count>bag.get(i).count){throw new IllegalArgumentException("private数量不符");}copy.add(count);}return Collections.unmodifiableList(copy);
    }
    private static List<Map<String,Object>> bagData(List<Stack> values){List<Map<String,Object>> rows=new ArrayList<Map<String,Object>>();for(Stack value:values){rows.add(Collections.unmodifiableMap(value.toData()));}return Collections.unmodifiableList(rows);}
    private static List<Map<String,Object>> tankData(List<GenericFluidPort.Tank> values){List<Map<String,Object>> rows=new ArrayList<Map<String,Object>>();for(GenericFluidPort.Tank value:values){rows.add(value.toData());}return Collections.unmodifiableList(rows);}
    private static Stack readStack(Object raw){Map<String,Object> data=map(raw);fields(data,"item","count","stackLimit","slotLimit");Object item=data.get("item");if(item!=null&&!(item instanceof String)){throw new IllegalArgumentException("载体物品身份无效");}return new Stack((String)item,integer(data,"count"),integer(data,"stackLimit"),integer(data,"slotLimit"));}
    private static List<Stack> readBag(Object raw){List<Stack> result=new ArrayList<Stack>();for(Object value:list(raw,36,36)){result.add(readStack(value));}return result;}
    private static List<GenericFluidPort.Tank> readTanks(Object raw){
        List<GenericFluidPort.Tank> result=new ArrayList<GenericFluidPort.Tank>();long characters=0;
        for(Object value:list(raw,0,4096)){Map<String,Object> data=map(value);fields(data,"registryName","nbt","identity","amountMb","capacityMb");
            Object name=data.get("registryName"),nbt=data.get("nbt");if(name!=null&&!(name instanceof String)||nbt!=null&&!(nbt instanceof String)){throw new IllegalArgumentException("流体完整身份字段无效");}
            GenericFluidPort.Tank tank=new GenericFluidPort.Tank((String)name,(String)nbt,integer(data,"amountMb"),integer(data,"capacityMb"));
            if(!java.util.Objects.equals(tank.identity,data.get("identity"))){throw new IllegalArgumentException("流体规范身份与注册名/NBT不符");}
            characters+=tank.identity==null?0:tank.identity.length();if(characters>1048576){throw new IllegalArgumentException("流体完整身份累计超限");}result.add(tank);
        }return result;
    }
    @SuppressWarnings("unchecked") private static Map<String,Object> map(Object value){if(!(value instanceof Map<?,?>)){throw new IllegalArgumentException("流体证据必须为Map");}return (Map<String,Object>)value;}
    private static List<?> list(Object value,int minimum,int maximum){if(!(value instanceof List<?>)||((List<?>)value).size()<minimum||((List<?>)value).size()>maximum){throw new IllegalArgumentException("流体证据列表长度无效");}return (List<?>)value;}
    private static void fields(Map<String,Object> data,String...names){if(data.size()!=names.length){throw new IllegalArgumentException("流体证据字段缺失或未知");}for(String name:names){if(!data.containsKey(name)){throw new IllegalArgumentException("流体证据字段缺失："+name);}}}
    private static long number(Map<String,Object> data,String name){Object value=data.get(name);if(!(value instanceof Integer)&&!(value instanceof Long)){throw new IllegalArgumentException("流体证据须精确整数");}return ((Number)value).longValue();}
    private static int integer(Map<String,Object> data,String name){return exactInt(data.get(name));}
    private static int exactInt(Object value){if(!(value instanceof Integer)&&!(value instanceof Long)){throw new IllegalArgumentException("流体证据须精确整数");}long number=((Number)value).longValue();if(number<Integer.MIN_VALUE||number>Integer.MAX_VALUE){throw new IllegalArgumentException("流体证据整数越界");}return (int)number;}
    private static String string(Map<String,Object> data,String name){return text(stringAllowEmpty(data,name));}
    private static String stringAllowEmpty(Map<String,Object> data,String name){Object value=data.get(name);if(!(value instanceof String)){throw new IllegalArgumentException("流体证据字符串缺失");}return (String)value;}
    private static String text(String text){if(text==null||text.isEmpty()||text.length()>1048576){throw new IllegalArgumentException("缺少流体联合身份");}return text;}
    private void thread(){if(Thread.currentThread()!=owner){throw new IllegalStateException("联合流体转移只能在创建线程访问");}}
    static final class State {
        final Object tile,storage,nativeState;final List<Stack> backpack;final List<GenericFluidPort.Tank> tanks;
        boolean samePort(State other){return tile==other.tile&&storage==other.storage;}
        State(Object tile,List<Stack> backpack,List<GenericFluidPort.Tank> tanks,Object nativeState){this(tile,tile,backpack,tanks,nativeState);}
        State(Object tile,Object storage,List<Stack> backpack,List<GenericFluidPort.Tank> tanks,Object nativeState){
            this.storage=storage;
            if(tile==null||backpack==null||backpack.size()!=36||tanks==null||tanks.size()>4096){throw new IllegalArgumentException("缺少完整联合资源");}
            this.tile=tile;this.backpack=Collections.unmodifiableList(new ArrayList<Stack>(backpack));this.tanks=Collections.unmodifiableList(new ArrayList<GenericFluidPort.Tank>(tanks));this.nativeState=nativeState;
        }
    }
    static final class Candidate {
        final Stack after;final GenericFluidPort.Tank fluid;final Object nativeCandidate;
        Candidate(Stack after,GenericFluidPort.Tank fluid,Object nativeCandidate){this.after=after;this.fluid=fluid;this.nativeCandidate=nativeCandidate;}
    }
    interface CarrierWriter {void write(int slot,boolean remainder)throws Exception;}
    /** 源叠与结果槽之间保留可验证的中间状态；首次setter有副作用时不继续覆写。 */
    static void replacePlannedCarrier(Access access,State state,Request request,Candidate candidate,CarrierWriter writer)throws Exception {
        boolean stacked=request.backpackBefore.get(request.sourceSlot).count>1;
        if(request.sourceSlot!=request.carrierSlot){
            writer.write(request.sourceSlot,true);
            if(!access.candidateStable(candidate)){throw new IllegalStateException("拆栈后容器副本变化，不继续写返还槽");}
            State intermediate=access.capture(request.address);List<Stack> expected=new ArrayList<Stack>(request.expectedBackpack(state.backpack));
            expected.set(request.carrierSlot,request.backpackBefore.get(request.carrierSlot));
            if(!intermediate.samePort(state)||!sameBag(expected,intermediate.backpack)||!sameTanks(state.tanks,intermediate.tanks,request.direction)||!access.stable(intermediate)){
                throw new IllegalStateException("拆栈后联合资源变化，不覆盖返还槽");
            }
            if(request.schemaVersion==4&&(!access.allowReturnMerge(intermediate,request.sourceSlot,request.carrierSlot,candidate)
                    ||!same(intermediate,access.capture(request.address),request.direction)||!access.stable(intermediate)||!access.candidateStable(candidate))){
                throw new IllegalStateException("拆栈后合堆权限或载体状态变化，不覆盖返还槽");
            }
        }
        writer.write(request.carrierSlot,stacked&&candidate.after.count==0);
    }
    interface Access {
        default void rememberFillSample(GenericFluidPort.Address address,String identity,boolean inputOnly)throws Exception {
            throw new IllegalStateException("无法确认带标签的流体样本");
        }
        default Contents inspectContents(Object isolated)throws Exception {throw new UnsupportedOperationException("仓储容器检查未适配");}
        default Stack inspectCarrier(Endpoint source,String fluidIdentity,int amountMb)throws Exception {throw new UnsupportedOperationException("共享仓储载体检查未适配");}
        default FluidCarrierSelection inspectCarrierAmount(Endpoint source,String fluidIdentity,int maxMb)throws Exception {throw new UnsupportedOperationException("正规载体容量发现未适配");}
        default FluidCarrierSelection inspectFilledCarrierAmount(Endpoint source,String fluidIdentity,int maxMb)throws Exception {throw new UnsupportedOperationException("背包满载材料发现未适配");}
        default Map<String,Long> inspectBackpackFluid(Endpoint anchor,List<Stack> expected)throws Exception {
            throw new UnsupportedOperationException("背包流体现货观察未适配");
        }
        State capture(GenericFluidPort.Address address)throws Exception;
        default GenericFluidPort.Tank pollInputCleanupTank(GenericFluidPort.Address address,boolean requireSeparateOutput)throws Exception {
            throw new UnsupportedOperationException("该输入罐尚未适配原位取回");
        }
        default State pollCapture(GenericFluidPort.Address address)throws Exception {return capture(address);}
        default Map<String,Long> pollInspectBackpackFluid(Endpoint anchor,List<Stack> expected)throws Exception {return inspectBackpackFluid(anchor,expected);}
        default Map<String,Long> pollInspectBackpackFluid(GenericInventoryPort.PlayerRead search,Endpoint anchor,List<Stack> expected)throws Exception {
            return pollInspectBackpackFluid(anchor,expected);
        }
        default Map<String,Long> pollInspectBackpackFluid(GenericInventoryPort.PlayerRead search,Endpoint anchor,List<Stack> expected,
                Map<String,Contents> contents)throws Exception {
            return pollInspectBackpackFluid(search,anchor,expected);
        }
        default FluidCarrierSelection inspectBackpackCarrier(GenericInventoryPort.PlayerRead search,Endpoint source,
                String identity,int maximum,boolean filled)throws Exception {
            return filled?inspectFilledCarrierAmount(source,identity,maximum):inspectCarrierAmount(source,identity,maximum);
        }
        default void discardRead(){ }
        Candidate candidate(State before,GenericFluidPort.Address address,Direction direction,int slot,String fluidIdentity,int amountMb)throws Exception;
        boolean stable(State state)throws Exception;
        default boolean sameBagLayout(State before,State current)throws Exception{return stable(before);}
        default Set<String> carriers(State state,List<Stack> previous)throws Exception{return Collections.emptySet();}
        boolean candidateStable(Candidate candidate)throws Exception;
        default boolean sameCandidateScope(Candidate first,Candidate second){return true;}
        default boolean allowReturnMerge(State state,int source,int target,Candidate candidate)throws Exception {return false;}
        boolean permitted(State state,GenericFluidPort.Address address,Direction direction,Candidate candidate)throws Exception;
        int fill(State state,GenericFluidPort.Address address,Candidate candidate)throws Exception;
        GenericFluidPort.Tank drain(State state,GenericFluidPort.Address address,Candidate candidate)throws Exception;
        void replaceCarrier(State state,int slot,Candidate candidate)throws Exception;
        default void replaceCarrier(State state,Request request,Candidate candidate)throws Exception {
            if(request.sourceSlot!=request.carrierSlot){throw new UnsupportedOperationException("堆叠容器联合变形未适配");}
            replaceCarrier(state,request.carrierSlot,candidate);
        }
        void dirty(State state)throws Exception;
    }
    /** 正规注册表协议仅接隔离物品副本；不提供真实库存或罐体写接口。 */
    interface CarrierRegistry {
        Object fluid(String registryName,int amountMb)throws Exception;
        default Object taggedFluid(String identity,int amountMb)throws Exception {return null;}
        default void rememberTagged(String identity,Object sample)throws Exception { }
        boolean empty(Object carrier)throws Exception;
        Object fill(Object fluid,Object carrier)throws Exception;
        default Object probeFill(Object fluid,Object carrier)throws Exception {return fill(fluid,carrier);}
        Object drain(Object carrier)throws Exception;
        default Object drain(Object carrier,int amount)throws Exception {return drain(carrier);}
        default boolean flexible(){return false;}
        boolean dynamic(Object carrier)throws Exception;
        boolean partial(Object carrier)throws Exception;
        boolean partialFill(Object unit,Object carrier)throws Exception;
        GenericFluidContainer.Result probeDrain(Object carrier,int amount)throws Exception;
        Object contained(Object carrier)throws Exception;
        GenericFluidPort.Tank describeFluid(Object fluid)throws Exception;
        default int capacity(Object fluid,Object carrier)throws Exception {throw new UnsupportedOperationException("正规载体容量未提供");}
    }
    @FunctionalInterface
    private interface CarrierFence {void verify(Object guard)throws Exception;}
    static Stack inspectCarrier(Object player,String worldKey,GenericInventoryPort items,Endpoint source,
            String fluidIdentity,int amountMb,CarrierRegistry registry)throws Exception {
        return inspectCarrierSelection(player,worldKey,items,source,fluidIdentity,amountMb,registry,false).empty;
    }
    static FluidCarrierSelection inspectCarrierAmount(Object player,String worldKey,GenericInventoryPort items,Endpoint source,
            String fluidIdentity,int maxMb,CarrierRegistry registry)throws Exception {
        return inspectCarrierSelection(player,worldKey,items,source,fluidIdentity,maxMb,registry,true);
    }
    /** 满载材料只在本人原槽检查，精确试排与返还物核验均使用隔离单件。 */
    static FluidCarrierSelection inspectFilledCarrierAmount(Object player,String worldKey,GenericInventoryPort items,Endpoint source,
            String fluidIdentity,int maxMb,CarrierRegistry registry)throws Exception {
        if(source==null||source.playerUuid==null||!worldKey.equals(source.worldKey)||!ownBackpackSource(player,source)
                ||fluidIdentity==null||fluidIdentity.isEmpty()||maxMb<1||registry==null){
            throw new IllegalArgumentException("满载材料须为本人主背包明确槽与正mB额度");
        }
        Endpoint backpack=Endpoint.player(worldKey,source.dimension,source.playerUuid,NearbyInventoryAdapter.BACKPACK,1,0);
        Object inventory=field(player,"inventory","field_71071_by");Object[] contents=mainInventory(inventory);
        items.begin();GenericInventoryPort.Frame bag=items.frame(backpack),storage=items.frame(source);
        if(inventory!=bag.inventory||!stableBag(player,items,bag,contents)){throw new IllegalStateException("满载检查前完整背包已改变");}
        return inspectFilled(items,source,fluidIdentity,maxMb,registry,bag,storage,false,
                guard->verifyCarrierInspection(player,items,storage,bag,contents,source,backpack,guard));
    }
    private static FluidCarrierSelection inspectFilled(GenericInventoryPort items,Endpoint source,String fluidIdentity,int maxMb,
            CarrierRegistry registry,GenericInventoryPort.Frame bag,GenericInventoryPort.Frame storage,boolean planSpace,CarrierFence fence)throws Exception {
        boolean accessible=false;for(int slot:storage.accessible){if(slot==source.slot){accessible=true;}}
        GenericInventoryPort.Value original=storage.values.get(source.slot);
        if(!accessible||original.count<1){throw new IllegalArgumentException("满载材料须公开的主背包槽");}
        Object full=items.copy(storage.raw[source.slot],1,original),fullGuard=items.freeze(full);
        Object fluid=registry.contained(full);GenericFluidPort.Tank actual=fluid==null?null:registry.describeFluid(fluid);
        if(actual==null||!fluidIdentity.equals(actual.identity)||actual.amountMb<1||actual.amountMb>maxMb&&!registry.flexible()){
            // 不适用同样执行完整终检，不能吞掉注册回调对真实背包的改动。
            fence.verify(fullGuard);return null;
        }
        if(!fluidIdentity.endsWith(":null")){registry.rememberTagged(fluidIdentity,fluid);}
        int selectedAmount=Math.min(actual.amountMb,maxMb);
        if(registry.flexible()){
            // 固定、分量和按步长排液的容器可能实现同一接口。只把该次精确试排作为尾量证据。
            GenericFluidContainer.Result probe=registry.probeDrain(full,selectedAmount);
            if(probe==null){fence.verify(fullGuard);return null;}
            GenericFluidPort.Tank received=registry.describeFluid(probe.fluid);
            if(received==null||!fluidIdentity.equals(received.identity)||received.amountMb<1||received.amountMb>selectedAmount){
                throw new IllegalStateException("容器试排回执数量或流体身份异常");
            }
            selectedAmount=received.amountMb;
            Object empty=probe.after;
            boolean partial=selectedAmount<actual.amountMb||registry.partial(full);
            if(!items.stable(fullGuard)){throw new IllegalStateException("排液检查改变原容器副本");}
            Object emptyGuard=empty==null?null:items.freeze(empty);
            Stack returnedCarrier=null;
            boolean returnedCarrierEmpty=false;
            if(empty!=null){
                GenericInventoryPort.Value returned=items.describe(empty,64);
                if(returned.count!=1){throw new IllegalArgumentException("排液结果不是单件容器");}
                returnedCarrier=new Stack(returned.item,1,returned.stackLimit,returned.slotLimit);
                returnedCarrierEmpty=registry.empty(empty);
            }
            fence.verify(fullGuard);
            if(emptyGuard!=null&&!items.stable(emptyGuard)){throw new IllegalStateException("排液结果在终检时改变");}
            if(!planSpace&&original.count>1&&empty!=null&&!hasEmptySlot(bag)
                    &&(!returnedCarrierEmpty||!hasMergeSlot(bag,source.slot,returnedCarrier))){return null;}
            return new FluidCarrierSelection(new Stack(original.item,1,original.stackLimit,original.slotLimit),selectedAmount,actual.amountMb,
                    partial,empty!=null,original.count>1&&empty!=null,null,returnedCarrier,returnedCarrierEmpty,true);
        }
        Object empty=registry.drain(full,selectedAmount);
        if(empty==null||empty==full||!items.stable(fullGuard)){throw new IllegalStateException("注册排空没有隔离结果或改变满载副本");}
        GenericInventoryPort.Value drained=items.describe(empty,64);Object emptyGuard=items.freeze(empty);
        boolean returnedCarrierEmpty=registry.empty(empty);
        if(drained.count!=1||drained.item==null||drained.item.equals(original.item)||!returnedCarrierEmpty){
            throw new IllegalArgumentException("满载材料没有正规单件空容器返还");
        }
        Object refilled=registry.fill(fluid,empty);
        if(refilled==null||refilled==empty||refilled==full||!items.stable(emptyGuard)){throw new IllegalStateException("注册回填改变隔离容器副本");}
        GenericInventoryPort.Value round=items.describe(refilled,64);Object roundGuard=items.freeze(refilled);
        GenericFluidPort.Tank roundFluid=registry.describeFluid(registry.contained(refilled)),freshFluid=registry.describeFluid(fluid);
        if(round.count!=1||!java.util.Objects.equals(original.item,round.item)||original.stackLimit!=round.stackLimit
                ||roundFluid==null||freshFluid==null||!fluidIdentity.equals(roundFluid.identity)
                ||!fluidIdentity.equals(freshFluid.identity)||roundFluid.amountMb!=actual.amountMb||freshFluid.amountMb!=actual.amountMb
                ||!items.stable(fullGuard)||!items.stable(emptyGuard)||!items.stable(roundGuard)){
            throw new IllegalArgumentException("满载材料不能完整可逆保存原身份和整份流体");
        }
        fence.verify(fullGuard);
        if(!items.stable(emptyGuard)||!items.stable(roundGuard)){throw new IllegalStateException("满载最后查询改变派生副本");}
        Stack returned=new Stack(drained.item,1,drained.stackLimit,drained.slotLimit);
        if(!planSpace&&original.count>1&&!hasEmptySlot(bag)&&!hasMergeSlot(bag,source.slot,returned)){return null;}
        return new FluidCarrierSelection(new Stack(original.item,1,original.stackLimit,original.slotLimit),actual.amountMb,actual.amountMb,
                false,true,original.count>1,null,returned,returnedCarrierEmpty,true);
    }
    private static FluidCarrierSelection inspectCarrierSelection(Object player,String worldKey,GenericInventoryPort items,Endpoint source,
            String fluidIdentity,int amountMb,CarrierRegistry registry,boolean discover)throws Exception {
        boolean playerSource=source!=null&&source.playerUuid!=null;
        if(source==null||!worldKey.equals(source.worldKey)||amountMb<1||registry==null
                ||(playerSource?!ownBackpackSource(player,source):!GenericInventoryPort.endpoint(source)||source.inventorySlots<1)){
            throw new IllegalArgumentException("载体来源须明确仓储槽或本人主背包槽");
        }
        Endpoint backpack=Endpoint.player(worldKey,source.dimension,String.valueOf(field(player,"entityUniqueID","field_96093_i")),NearbyInventoryAdapter.BACKPACK,1,0);
        Object inventory=field(player,"inventory","field_71071_by");Object[] contents=mainInventory(inventory);
        items.begin();GenericInventoryPort.Frame bag=items.frame(backpack),storage=items.frame(source);
        if(inventory!=bag.inventory||!stableBag(player,items,bag,contents)){throw new IllegalStateException("载体检查前完整背包已改变");}
        return inspectEmpty(items,source,fluidIdentity,amountMb,registry,discover,bag,storage,false,
                guard->verifyCarrierInspection(player,items,storage,bag,contents,source,backpack,guard));
    }
    private static FluidCarrierSelection inspectEmpty(GenericInventoryPort items,Endpoint source,String fluidIdentity,int amountMb,
            CarrierRegistry registry,boolean discover,GenericInventoryPort.Frame bag,GenericInventoryPort.Frame storage,boolean planSpace,CarrierFence fence)throws Exception {
        String name=discover&&!fluidIdentity.endsWith(":null")?null:untaggedFluidName(fluidIdentity);
        boolean accessible=false;for(int slot:storage.accessible){if(slot==source.slot){accessible=true;}}
        GenericInventoryPort.Value original=storage.values.get(source.slot);
        // 只读隔离一件核容器资格；真实拆栈与返还位置由后续联合pending记录。
        if(!accessible||original.count<1){throw new IllegalArgumentException("载体源槽为空或未公开");}
        Object empty=items.copy(storage.raw[source.slot],1,original),emptyGuard=items.freeze(empty);
        Object fluid=fillSample(registry,name,fluidIdentity,amountMb);
        boolean dynamic=registry.dynamic(empty);
        int initialMb=0;
        if(!registry.empty(empty)){
            if(!discover){throw new IllegalArgumentException("载体不是正规注册空容器");}
            // 仅发现能分次装入同种流体的容器。旧仓储调用仍只签发空件。
            if(!dynamic||!registry.flexible()){fence.verify(emptyGuard);return null;}
            Object existing=registry.contained(empty);
            GenericFluidPort.Tank prior=existing==null?null:registry.describeFluid(existing);
            if(prior==null||prior.amountMb<1||!fluidIdentity.equals(prior.identity)){fence.verify(emptyGuard);return null;}
            initialMb=prior.amountMb;
        }
        if(discover){
            int capacity=registry.capacity(fluid,empty)-initialMb;
            // 动态接口可按需少装，固定注册容器仍须满足完整容量。
            fence.verify(emptyGuard);
            if(capacity<1||capacity>amountMb&&!dynamic){return null;}
            amountMb=Math.min(capacity,amountMb);fluid=fillSample(registry,name,fluidIdentity,amountMb);
        }
        Object filled=discover?registry.probeFill(fluid,empty):registry.fill(fluid,empty);
        if(filled==null&&discover){fence.verify(emptyGuard);return null;}
        if(filled==null||filled==empty||!items.stable(emptyGuard)){throw new IllegalStateException("注册填充没有隔离单件结果或改变原空容器");}
        GenericInventoryPort.Value full=items.describe(filled,64);Object fullGuard=items.freeze(filled);
        Object contents=registry.contained(filled);
        GenericFluidPort.Tank actual=contents==null?null:registry.describeFluid(contents);
        GenericFluidPort.Tank requested=registry.describeFluid(fluid);
        if(full.count!=1||full.item==null||full.item.equals(original.item)||actual==null
                ||!fluidIdentity.equals(actual.identity)||actual.amountMb<=initialMb||actual.amountMb-initialMb>amountMb
                ||requested==null||!fluidIdentity.equals(requested.identity)||requested.amountMb!=amountMb
                ||!items.stable(emptyGuard)||!items.stable(fullGuard)){
            throw new IllegalArgumentException("容器试装未保存完整流体身份或合法数量");
        }
        if(actual.amountMb-initialMb!=amountMb){
            if(!discover){throw new IllegalArgumentException("容器不能精确保存所需流体");}
            // 最大值只是一轮试装；按实际接收量再试一次，不能把少接收回执当精确能力。
            int accepted=actual.amountMb-initialMb;Object priorGuard=fullGuard;
            Object exactFluid=fillSample(registry,name,fluidIdentity,accepted),exactFilled=registry.probeFill(exactFluid,empty);
            fence.verify(emptyGuard);
            if(!items.stable(priorGuard)){throw new IllegalStateException("再次试装改变上次容器结果");}
            if(exactFilled==null){return null;}
            if(exactFilled==empty||!items.stable(emptyGuard)){throw new IllegalStateException("再次试装改变原空容器");}
            filled=exactFilled;full=items.describe(filled,64);fullGuard=items.freeze(filled);
            Object exactContents=registry.contained(filled);
            actual=exactContents==null?null:registry.describeFluid(exactContents);
            requested=registry.describeFluid(exactFluid);
            if(full.count!=1||full.item==null||full.item.equals(original.item)||actual==null
                    ||!fluidIdentity.equals(actual.identity)||actual.amountMb<=initialMb||actual.amountMb-initialMb>accepted
                    ||requested==null||!fluidIdentity.equals(requested.identity)||requested.amountMb!=accepted){
                throw new IllegalArgumentException("再次试装流体身份或数量无效");
            }
            fence.verify(emptyGuard);
            if(!items.stable(fullGuard)){throw new IllegalStateException("再次试装结果在终检时改变");}
            if(actual.amountMb-initialMb!=accepted){return null;}
            amountMb=accepted;fluid=exactFluid;
        }
        if(registry.flexible()){
            if(full.count!=1||full.item==null||full.item.equals(original.item)||actual==null
                    ||!fluidIdentity.equals(actual.identity)||actual.amountMb-initialMb!=amountMb){throw new IllegalArgumentException("容器不能精确保存所需流体");}
            // 能按量排液不代表能按量装液。试装前保留原有液体与标签，单独检查装液方向。
            boolean partial=dynamic&&(amountMb==1||registry.partialFill(fillSample(registry,name,fluidIdentity,1),empty));
            fence.verify(emptyGuard);
            if(!items.stable(fullGuard)){throw new IllegalStateException("容器结果在终检时改变");}
            Stack filledResult=new Stack(full.item,1,full.stackLimit,full.slotLimit);
            if(!planSpace&&source.playerUuid!=null&&original.count>1&&!hasEmptySlot(bag)&&!hasMergeSlot(bag,source.slot,filledResult)){return null;}
            return new FluidCarrierSelection(new Stack(original.item,1,original.stackLimit,Math.min(64,original.slotLimit)),amountMb,amountMb,
                    partial,true,source.playerUuid!=null&&original.count>1,filledResult,initialMb);
        }
        Object roundtrip=registry.drain(filled);GenericInventoryPort.Value round=items.describe(roundtrip,64);Object roundGuard=items.freeze(roundtrip);
        actual=registry.describeFluid(registry.contained(filled));requested=registry.describeFluid(fluid);
        if(full.count!=1||round.count!=1||full.item==null||full.item.equals(original.item)
                ||!original.item.equals(round.item)||round.stackLimit!=original.stackLimit
                ||actual==null||requested==null||!fluidIdentity.equals(actual.identity)||!fluidIdentity.equals(requested.identity)
                ||actual.amountMb!=amountMb||requested.amountMb!=amountMb
                ||!items.stable(emptyGuard)||!items.stable(fullGuard)||!items.stable(roundGuard)){
            throw new IllegalArgumentException("正规容器不能可逆保存完整空载体身份或整份流体");
        }
        // 仓储getter可合法返回copy；完整语义和拓扑必须相同，玩家背包另保留原始引用终检。
        fence.verify(emptyGuard);
        if(!items.stable(fullGuard)||!items.stable(roundGuard)){throw new IllegalStateException("载体最后完整查询改变派生副本");}
        Stack filledResult=new Stack(full.item,1,full.stackLimit,full.slotLimit);
        if(!planSpace&&source.playerUuid!=null&&original.count>1&&!hasEmptySlot(bag)&&!hasMergeSlot(bag,source.slot,filledResult)){return null;}
        return new FluidCarrierSelection(new Stack(original.item,1,original.stackLimit,Math.min(64,original.slotLimit)),amountMb,amountMb,
                false,true,source.playerUuid!=null&&original.count>1,filledResult);
    }
    private static boolean hasMergeSlot(GenericInventoryPort.Frame bag,int source,Stack unit){
        for(int slot=0;slot<bag.values.size();slot++){
            GenericInventoryPort.Value value=bag.values.get(slot);
            if(slot!=source&&mergeable(new Stack(value.item,value.count,value.stackLimit,value.slotLimit),unit)){return true;}
        }
        return false;
    }
    private static void verifyCarrierInspection(Object player,GenericInventoryPort items,GenericInventoryPort.Frame storage,
            GenericInventoryPort.Frame bag,Object[] contents,Endpoint source,Endpoint backpack,Object emptyGuard)throws Exception {
        GenericInventoryPort.Frame freshSource=items.frame(source),freshBag=items.frame(backpack);
        if(source.playerUuid!=null&&!ownBackpackSource(player,source)
                ||!sameCarrierFrame(storage,freshSource,source.playerUuid!=null)||!sameCarrierFrame(bag,freshBag,true)
                ||!items.stable(emptyGuard)
                ||!items.stableFrames(storage,-1,bag,-1)||!items.matches(storage,-1,null)
                ||!guardsStable(items,storage)||!guardsStable(items,bag)
                ||!sameBagSlots(player,bag,contents)){
            throw new IllegalStateException("载体检查最后回调后源库存、完整背包或隔离副本改变");
        }
    }
    static Map<String,Long> inspectBackpackFluid(Object player,String worldKey,GenericInventoryPort items,Endpoint anchor,
            List<Stack> expected,CarrierRegistry registry)throws Exception {
        if(anchor==null||anchor.playerUuid==null||!worldKey.equals(anchor.worldKey)||!ownBackpackSource(player,anchor)
                ||expected==null||expected.size()!=36){
            throw new IllegalArgumentException("流体现货须核对本人完整主背包");
        }
        Object inventory=field(player,"inventory","field_71071_by");
        Object[] contents=mainInventory(inventory);
        items.begin();
        GenericInventoryPort.Frame bag=items.frame(anchor);
        if(inventory!=bag.inventory||!stableBag(player,items,bag,contents)){
            throw new IllegalStateException("流体核对前背包已改变");
        }
        Map<String,Long> totals=new LinkedHashMap<String,Long>();
        List<Object> guards=new ArrayList<Object>();
        for(int slot=0;slot<36;slot++){
            GenericInventoryPort.Value value=bag.values.get(slot);
            if(!new Stack(value.item,value.count,value.stackLimit,value.slotLimit).sameValue(expected.get(slot))){
                throw new IllegalStateException("背包已改变，请重新开始核对流体现货");
            }
            if(value.count==0){continue;}
            // 正规接口查询隔离单件，堆叠量使用原槽件数在 long 范围内累计。
            items.checkBudget();
            Object carrier=items.copy(bag.raw[slot],1,value);
            guards.add(items.freeze(carrier));
            Object fluid=registry.contained(carrier);
            if(fluid==null){continue;}
            GenericFluidPort.Tank observed=registry.describeFluid(fluid);
            if(observed.amountMb>0){
                totals.merge(observed.identity,(long)observed.amountMb*value.count,Math::addExact);
            }
        }
        for(Object guard:guards){
            if(!items.stable(guard)){throw new IllegalStateException("流体查询改变了容器副本");}
        }
        if(!ownBackpackSource(player,anchor)||!stableBag(player,items,bag,contents)){
            throw new IllegalStateException("流体核对期间背包已改变");
        }
        items.checkBudget();
        return Collections.unmodifiableMap(totals);
    }
    private static boolean ownBackpackSource(Object player,Endpoint source)throws ReflectiveOperationException {
        return NearbyInventoryAdapter.BACKPACK.equals(source.adapter)&&source.adapterVersion==1&&source.side==-1
                &&source.slot<36&&source.inventorySlots==0
                &&source.playerUuid.equals(String.valueOf(field(player,"entityUniqueID","field_96093_i")))
                &&Integer.valueOf(source.dimension).equals(field(player,"dimension","field_71093_bK"));
    }
    private static Object fillSample(CarrierRegistry registry,String name,String identity,int amount)throws Exception {
        if(name!=null){return registry.fluid(name,amount);}
        Object sample=registry.taggedFluid(identity,amount);
        GenericFluidPort.Tank actual=sample==null?null:registry.describeFluid(sample);
        if(actual==null||actual.amountMb!=amount||!identity.equals(actual.identity)){
            throw new IllegalArgumentException("无法核实带标签流体的完整试装样本");
        }
        return sample;
    }
    private static String untaggedFluidName(String identity){
        if(identity==null||identity.length()>1048576){throw new IllegalArgumentException("缺少规范流体身份");}
        int colon=identity.indexOf(':');if(colon<1){throw new IllegalArgumentException("缺少流体身份长度前缀");}
        int length;try{length=Integer.parseInt(identity.substring(0,colon));}catch(NumberFormatException invalid){throw new IllegalArgumentException("流体身份长度无效",invalid);}
        if(length<1||length>identity.length()-colon-1){throw new IllegalArgumentException("流体身份长度越界");}
        String name=identity.substring(colon+1,colon+1+length);
        if(!identity.equals(name.length()+":"+name+":null")){throw new IllegalArgumentException("载体首片只接受明确无NBT的规范流体身份");}
        return name;
    }
    private static boolean sameCarrierFrame(GenericInventoryPort.Frame expected,GenericInventoryPort.Frame actual,boolean sameReferences){
        if(expected.inventory!=actual.inventory||expected.limit!=actual.limit||!java.util.Arrays.equals(expected.accessible,actual.accessible)
                ||expected.raw.length!=actual.raw.length||!expected.values.equals(actual.values)){return false;}
        if(sameReferences){for(int slot=0;slot<expected.raw.length;slot++){if(expected.raw[slot]!=actual.raw[slot]){return false;}}}return true;
    }
    private static boolean guardsStable(GenericInventoryPort items,GenericInventoryPort.Frame frame)throws Exception {
        for(Object guard:frame.guards){if(!items.stable(guard)){return false;}}return true;
    }
    private static boolean hasEmptySlot(GenericInventoryPort.Frame bag){for(GenericInventoryPort.Value value:bag.values){if(value.count==0){return true;}}return false;}
    static FluidCarrierSelection inspectBackpackCarrier(GenericInventoryPort.PlayerRead search,Endpoint source,
            String identity,int maximum,boolean filled,CarrierRegistry registry)throws Exception {
        if(identity==null||identity.isEmpty()||maximum<1){throw new IllegalArgumentException("缺少流体候选身份或数量");}
        GenericInventoryPort.Frame bag=search.searchFrame(source);
        GenericInventoryPort port=search.searchPort();
        port.begin();
        CarrierFence fence=guard->{
            if(!port.stable(guard)){throw new IllegalStateException("流体查询改变隔离容器副本");}
            requireUnchangedAfterProbe(search);
        };
        // 输入规划可先消耗另一件载体腾位，真正拆栈仍由正式联合准备核验。
        return filled?inspectFilled(port,source,identity,maximum,registry,bag,bag,true,fence)
                :inspectEmpty(port,source,identity,maximum,registry,true,bag,bag,true,fence);
    }
    private static void requireUnchangedAfterProbe(GenericInventoryPort.PlayerRead search)throws ReflectiveOperationException {
        try{search.requireSearchCurrent();}
        catch(GenericInventoryPort.BackpackChangedException changed){
            throw new IllegalStateException("容器回调改变了真实背包",changed);
        }
    }
    /** 生产联合读取顺序；协议端口可独立验证最后原生回调后的完整背包终检。 */
    static State captureJoint(Object player,String worldKey,GenericInventoryPort items,GenericFluidPort fluids,GenericFluidPort.Address address)throws Exception {
        String uuid=String.valueOf(field(player,"entityUniqueID","field_96093_i"));Endpoint endpoint=Endpoint.player(worldKey,address.dimension,uuid,NearbyInventoryAdapter.BACKPACK,1,0);
        Object inventory=field(player,"inventory","field_71071_by");Object[] contents=mainInventory(inventory);
        items.begin();GenericInventoryPort.Frame bag=items.frame(endpoint);GenericFluidPort.Frame first=fluids.frame(address);
        if(!items.matches(bag,-1,null)){throw new IllegalStateException("读取罐体期间完整背包变化");}GenericFluidPort.Frame last=fluids.frame(address);
        if(inventory!=bag.inventory||!first.samePort(last)||!GenericFluidPort.same(first.observation.tanks,last.observation.tanks)
                ||!stableBag(player,items,bag,contents)){throw new IllegalStateException("读取联合资源期间端点或完整资源变化");}
        List<Stack> backpack=new ArrayList<Stack>();for(GenericInventoryPort.Value value:bag.values){backpack.add(new Stack(value.item,value.count,value.stackLimit,value.slotLimit));}
        return new State(last.tile,last.storage,backpack,last.observation.tanks,new Object[]{bag,address,contents});
    }
    static boolean stableJoint(Object player,GenericInventoryPort items,GenericFluidPort fluids,State state)throws Exception {
        Object[] data=(Object[])state.nativeState;GenericInventoryPort.Frame bag=(GenericInventoryPort.Frame)data[0];
        return fluids.passive(state.tile,state.storage,(GenericFluidPort.Address)data[1])&&stableBag(player,items,bag,(Object[])data[2]);
    }
    private static Object[] mainInventory(Object inventory)throws ReflectiveOperationException {
        Object raw=field(inventory,"mainInventory","field_70462_a");
        // 37项布局的副手资格由库存端口逐次核验；本层仍只观察36主槽并守住同一原数组。
        if(!(raw instanceof Object[])||((Object[])raw).length!=36&&((Object[])raw).length!=37){throw new IllegalStateException("流体载体缺少已认证36主槽原数组");}
        return (Object[])raw;
    }
    private static boolean stableBag(Object player,GenericInventoryPort items,GenericInventoryPort.Frame bag,Object[] contents)throws Exception {
        if(!sameBagSlots(player,bag,contents)||!items.stableFrames(bag,-1,bag,-1)){return false;}
        // 原生栈guard与scope核对完成后只读已知玩家数组，不再调用物品、库存或流体回调。
        return sameBagSlots(player,bag,contents)&&guardsStable(items,bag);
    }
    private static boolean sameBagSlots(Object player,GenericInventoryPort.Frame bag,Object[] contents)throws ReflectiveOperationException {
        if(field(player,"inventory","field_71071_by")!=bag.inventory||mainInventory(bag.inventory)!=contents
                ||bag.raw.length!=36){return false;}
        for(int slot=0;slot<36;slot++){if(contents[slot]!=bag.raw[slot]){return false;}}
        return true;
    }
    static final class JointRead {
            final GenericFluidPort.Address address;final Endpoint endpoint;final Object inventory;final Object[] contents;
            GenericInventoryPort.FrameRead bagRead;GenericInventoryPort.Frame bag,fresh;
            GenericFluidPort.FrameRead tankRead;GenericFluidPort.Frame first,last;int phase;
            final GenericInventoryPort.BackpackFence fence;
            boolean refreshBag;
            final Object player;final GenericInventoryPort items;final GenericFluidPort fluids;
            JointRead(Object player,String worldKey,GenericInventoryPort items,GenericFluidPort fluids,GenericFluidPort.Address address)throws Exception {
                this.player=player;this.items=items;this.fluids=fluids;
                this.address=address;endpoint=Endpoint.player(worldKey,address.dimension,String.valueOf(field(player,"entityUniqueID","field_96093_i")),NearbyInventoryAdapter.BACKPACK,1,0);
                inventory=field(player,"inventory","field_71071_by");contents=mainInventory(inventory);bagRead=items.beginFluidBackpackFrameRead(endpoint);
                fence=items.new BackpackFence(endpoint);
            }
            void discard(){if(bagRead!=null){bagRead.discard();}}
            State poll()throws Exception {
                refreshBag|=fence.refresh();
                State result=pollFrames();
                fence.verify();
                return result;
            }
            private State pollFrames()throws Exception {
                long deadline=items.frameReadNanoTime()+2000000L;
                // 仅推进固定五阶段，共用合作截止；原生回调及完整安全终检不可抢占，结束后不再启动下一阶段。
                for(int stages=0;stages<5&&items.frameReadNanoTime()<deadline;stages++){
                switch(phase){
                    case 0:
                        if(!refreshBag){if(bagRead.pollUntil(deadline)==null){return null;}bag=bagRead.completedFrame();}
                        tankRead=fluids.beginFrameRead(address);phase++;break;
                    case 1:first=tankRead.pollUntil(deadline);if(first==null){return null;}bagRead=items.beginFluidBackpackFrameRead(endpoint);phase++;break;
                    case 2:
                        if(!refreshBag){
                            if(bagRead.pollUntil(deadline)==null){return null;}fresh=bagRead.completedFrame();
                            if(!sameCarrierFrame(bag,fresh,true)){throw new IllegalStateException("读取罐体期间完整背包变化");}
                        }
                        tankRead=fluids.beginFrameRead(address);phase++;break;
                    case 3:last=tankRead.pollUntil(deadline);if(last==null){return null;}phase++;break;
                    case 4:
                        if(refreshBag){
                            // 不续用跨刻过时的主槽。保留两轮罐体观察，再于同刻完整核对背包和物理端口。
                            State current=captureJoint(player,endpoint.worldKey,items,fluids,address);
                            if(!first.samePort(last)||current.tile!=last.tile||current.storage!=last.storage
                                    ||!GenericFluidPort.sameLayout(first.observation.tanks,last.observation.tanks)
                                    ||!GenericFluidPort.sameLayout(current.tanks,last.observation.tanks)){
                                throw new IllegalStateException("流体重查期间物理端口或容量变化");
                            }
                            return current;
                        }
                        GenericFluidPort.Frame finalFrame=fluids.frame(address);
                        if(inventory!=bag.inventory||!first.samePort(last)||!GenericFluidPort.sameLayout(first.observation.tanks,last.observation.tanks)
                                ||!finalFrame.samePort(last)||!GenericFluidPort.sameLayout(finalFrame.observation.tanks,last.observation.tanks)
                                ||!stableBag(player,items,bag,contents)||!guardsStable(items,fresh)){throw new IllegalStateException("流体分片联合资源变化");}
                        List<Stack> values=new ArrayList<Stack>();for(GenericInventoryPort.Value value:bag.values){values.add(new Stack(value.item,value.count,value.stackLimit,value.slotLimit));}
                        return new State(finalFrame.tile,finalFrame.storage,values,finalFrame.observation.tanks,new Object[]{bag,address,contents});
                    default:throw new IllegalStateException("流体联合分片阶段无效");
                }
                }
                return null;
            }
        }
    private static final class ReflectiveAccess implements Access {
        final Object player;final String worldKey;final GenericInventoryPort items;final GenericFluidPort fluids;
        final GenericFluidContainer containerApi=new GenericFluidContainer();
        final Class<?> stackType=Class.forName("net.minecraft.item.ItemStack"),fluidType=Class.forName("net.minecraftforge.fluids.FluidStack");
        final Class<?> registeredFluidType=Class.forName("net.minecraftforge.fluids.Fluid"),registry=Class.forName("net.minecraftforge.fluids.FluidRegistry");
        final Class<?> directionType=Class.forName("net.minecraftforge.common.util.ForgeDirection");
        final Method fluidOf=fluidType.getMethod("getFluid"),fluidName=registry.getMethod("getFluidName",registeredFluidType),
                fluidByName=registry.getMethod("getFluid",String.class),copyFluidStack=fluidType.getMethod("copy"),
                orientation=directionType.getMethod("getOrientation",int.class);
        private JointRead jointRead;
        private BackpackRead backpackRead;
        ReflectiveAccess(Object player,String worldKey)throws ReflectiveOperationException {this.player=player;this.worldKey=worldKey;items=new GenericInventoryPort(player,worldKey);fluids=new GenericFluidPort(player,worldKey);}
        @Override public Stack inspectCarrier(Endpoint source,String fluidIdentity,int amountMb)throws Exception {
            return GenericFluidTransfer.inspectCarrier(player,worldKey,items,source,fluidIdentity,amountMb,carrierRegistry());
        }
        @Override public FluidCarrierSelection inspectCarrierAmount(Endpoint source,String fluidIdentity,int maxMb)throws Exception {
            return GenericFluidTransfer.inspectCarrierAmount(player,worldKey,items,source,fluidIdentity,maxMb,carrierRegistry());
        }
        @Override public FluidCarrierSelection inspectFilledCarrierAmount(Endpoint source,String fluidIdentity,int maxMb)throws Exception {
            return GenericFluidTransfer.inspectFilledCarrierAmount(player,worldKey,items,source,fluidIdentity,maxMb,carrierRegistry());
        }
        @Override public FluidCarrierSelection inspectBackpackCarrier(GenericInventoryPort.PlayerRead search,Endpoint source,
                String identity,int maximum,boolean filled)throws Exception {
            return GenericFluidTransfer.inspectBackpackCarrier(search,source,identity,maximum,filled,carrierRegistry());
        }
        @Override public Map<String,Long> inspectBackpackFluid(Endpoint anchor,List<Stack> expected)throws Exception {
            return GenericFluidTransfer.inspectBackpackFluid(player,worldKey,items,anchor,expected,carrierRegistry());
        }
        @Override public Map<String,Long> pollInspectBackpackFluid(Endpoint anchor,List<Stack> expected)throws Exception {
            return pollInspectBackpackFluid(null,anchor,expected);
        }
        @Override public Map<String,Long> pollInspectBackpackFluid(GenericInventoryPort.PlayerRead search,Endpoint anchor,List<Stack> expected)throws Exception {
            return pollInspectBackpackFluid(search,anchor,expected,null);
        }
        @Override public Contents inspectContents(Object isolated)throws Exception {
            Object fluid=containerApi.contained(isolated);
            if(fluid==null){return null;}
            GenericFluidPort.Tank observed=fluidValue(fluid);
            return observed.amountMb>0?new Contents(observed.identity,observed.amountMb,containerApi.partial(isolated)):null;
        }
        @Override public Map<String,Long> pollInspectBackpackFluid(GenericInventoryPort.PlayerRead search,Endpoint anchor,List<Stack> expected,
                Map<String,Contents> contents)throws Exception {
            if(backpackRead==null){backpackRead=new BackpackRead(search,anchor,expected);}
            if(backpackRead.search!=search||!backpackRead.anchor.toData().equals(anchor.toData())||!sameBag(backpackRead.expected,expected)){discardRead();throw new IllegalStateException("流体现货分片核对身份变化");}
            try{
                Map<String,Long> result=backpackRead.poll();
                if(result!=null){
                    if(contents!=null){backpackRead.carriers.forEach((item,value)->value.record(contents,item));}
                    backpackRead=null;
                }
                return result;
            }
            catch(Exception|LinkageError error){discardRead();throw error;}
        }
        @Override public void discardRead(){
            if(jointRead!=null){jointRead.discard();jointRead=null;}
            if(backpackRead!=null){if(backpackRead.read!=null){backpackRead.read.discard();}backpackRead=null;}
            fluids.discardRead();
        }
        private Object fillSample;
        private String fillIdentity;
        @Override public void rememberFillSample(GenericFluidPort.Address address,String identity,boolean inputOnly)throws Exception {
            if(identity.equals(fillIdentity)){return;}
            GenericFluidPort.Frame before=fluids.frame(address);
            Object copy=sample(before.tile,address,identity,1,inputOnly);
            GenericFluidPort.Frame after=fluids.frame(address);
            if(!before.samePort(after)||!GenericFluidPort.same(before.observation.tanks,after.observation.tanks)
                    ||!identity.equals(fluidValue(copy).identity)){
                throw new IllegalStateException("流体取样期间端口或内容改变");
            }
            fillSample=copy;fillIdentity=identity;
        }
        private CarrierRegistry carrierRegistry(){
            return new CarrierRegistry(){
                public Object fluid(String name,int amount)throws Exception {return containerApi.fluid(name,amount);}
                @Override public void rememberTagged(String identity,Object sample)throws Exception {
                    if(!identity.equals(fillIdentity)){fillSample=copyFluid(sample);fillIdentity=identity;}
                }
                public Object taggedFluid(String identity,int amount)throws Exception {
                    if(!identity.equals(fillIdentity)){return null;}
                    Object copy=copyFluid(fillSample);
                    fieldRef(copy,"amount").setInt(copy,amount);
                    return copy;
                }
                public boolean empty(Object carrier)throws Exception {return containerApi.empty(carrier);}
                public Object fill(Object fluid,Object carrier)throws Exception {return containerApi.fill(fluid,carrier);}
                public Object probeFill(Object fluid,Object carrier)throws Exception {return containerApi.probeFill(fluid,carrier);}
                public Object drain(Object carrier)throws Exception {return containerApi.drain(carrier);}
                public Object drain(Object carrier,int amount)throws Exception {return containerApi.drain(carrier,amount);}
                public boolean flexible(){return true;}
                public boolean dynamic(Object carrier)throws Exception {return containerApi.dynamic(carrier);}
                public boolean partial(Object carrier)throws Exception {return containerApi.partial(carrier);}
                public boolean partialFill(Object unit,Object carrier)throws Exception {return containerApi.probeFill(unit,carrier)!=null;}
                public GenericFluidContainer.Result probeDrain(Object carrier,int amount)throws Exception {return containerApi.probeDrainUpTo(carrier,amount);}
                public Object contained(Object carrier)throws Exception {return containerApi.contained(carrier);}
                public GenericFluidPort.Tank describeFluid(Object fluid)throws Exception {return fluidValue(fluid);}
                public int capacity(Object fluid,Object carrier)throws Exception {return containerApi.capacity(fluid,carrier);}
            };
        }
        @Override public State capture(GenericFluidPort.Address address)throws Exception {
            return captureJoint(player,worldKey,items,fluids,address);
        }
        @Override public GenericFluidPort.Tank pollInputCleanupTank(GenericFluidPort.Address address,boolean requireSeparateOutput)throws Exception {
            return fluids.pollInputCleanupTank(address,requireSeparateOutput);
        }
        @Override public State pollCapture(GenericFluidPort.Address address)throws Exception {
            if(jointRead==null){jointRead=new JointRead(player,worldKey,items,fluids,address);}
            if(!jointRead.address.toData().equals(address.toData())){discardRead();throw new IllegalStateException("流体联合分片地址变化");}
            try{State result=jointRead.poll();if(result!=null){jointRead=null;}return result;}
            catch(Exception|LinkageError error){discardRead();throw error;}
        }
        private final class BackpackRead {
            final Map<String,Contents> carriers=new LinkedHashMap<>();
            final Endpoint anchor;final List<Stack> expected;final GenericInventoryPort.FrameRead read;
            final GenericInventoryPort.PlayerRead search;
            final Map<String,Long> totals=new LinkedHashMap<String,Long>();final List<Object> guards=new ArrayList<Object>();
            final Object inventory;final Object[] contents;GenericInventoryPort.Frame bag;int slot;
            BackpackRead(GenericInventoryPort.PlayerRead search,Endpoint anchor,List<Stack> expected)throws Exception {
                if(anchor==null||expected==null||expected.size()!=36||!ownBackpackSource(player,anchor)){throw new IllegalArgumentException("流体现货须核对本人完整主背包");}
                this.anchor=anchor;this.expected=new ArrayList<Stack>(expected);inventory=field(player,"inventory","field_71071_by");contents=mainInventory(inventory);
                this.search=search;
                read=search==null?items.beginFrameRead(anchor):null;
                if(search!=null){bag=search.searchFrame(anchor);}
            }
            Map<String,Long> poll()throws Exception {
                if(search!=null){search.requireSearchCurrent();}
                if(bag==null){if(read.poll()==null){return null;}bag=read.completedFrame();return null;}
                long started=System.nanoTime();int probes=0;
                while(slot<36){
                    GenericInventoryPort.Value value=bag.values.get(slot);
                    if(!new Stack(value.item,value.count,value.stackLimit,value.slotLimit).sameValue(expected.get(slot))){throw new IllegalStateException("流体现货分片期间背包变化");}
                    if(value.count>0){
                        Object carrier=items.copy(bag.raw[slot],1,value);guards.add(items.freeze(carrier));
                        Contents observed=inspectContents(carrier);
                        if(observed!=null){
                            observed.record(carriers,value.item);
                            totals.merge(observed.identity,(long)observed.amountMb*value.count,Math::addExact);
                        }
                        probes++;
                    }
                    slot++;
                    if(search==null){return null;}
                    if(probes>=8||probes>0&&System.nanoTime()-started>=2000000L){
                        requireUnchangedAfterProbe(search);return null;
                    }
                }
                for(Object guard:guards){if(!items.stable(guard)){throw new IllegalStateException("流体查询改变容器副本");}}
                if(search!=null){requireUnchangedAfterProbe(search);}
                else if(inventory!=bag.inventory||!ownBackpackSource(player,anchor)||!stableBag(player,items,bag,contents)){throw new IllegalStateException("流体核对期间完整背包变化");}
                return Collections.unmodifiableMap(totals);
            }
        }
        private GenericInventoryPort.Frame bag(State state){return (GenericInventoryPort.Frame)((Object[])state.nativeState)[0];}
        @Override public boolean stable(State state)throws Exception {return stableJoint(player,items,fluids,state);}
        @Override public boolean sameBagLayout(State before,State current){
            GenericInventoryPort.Frame first=bag(before),last=bag(current);
            return first.inventory==last.inventory&&first.limit==last.limit&&java.util.Arrays.equals(first.accessible,last.accessible)
                    &&((Object[])before.nativeState)[2]==((Object[])current.nativeState)[2];
        }
        @Override public Set<String> carriers(State state,List<Stack> previous)throws Exception {
            GenericInventoryPort.Frame frame=bag(state);
            Set<String> checked=new HashSet<>(),found=new HashSet<>();
            for(int slot=0;slot<36;slot++){
                Stack current=state.backpack.get(slot);
                if(current.count==0||previous!=null&&sameStack(previous.get(slot),current)||!checked.add(current.item)){continue;}
                Object single=items.copy(frame.raw[slot],1,frame.values.get(slot)),guard=items.freeze(single);
                if(containerApi.contained(single)!=null||containerApi.empty(single)){found.add(current.item);}
                if(!items.stable(guard)){throw new IllegalStateException("复核载体能力期间容器副本变化");}
            }
            return found;
        }
        @Override public Candidate candidate(State state,GenericFluidPort.Address address,Direction direction,int slot,String identity,int amount)throws Exception {
            Object cleanup=direction.inputCleanup()?fluids.inputCleanupTarget(state.tile,address,state.tanks,
                    direction==Direction.SEPARATE_INPUT_TANK_TO_CARRIER):null;
            GenericInventoryPort.Frame bag=bag(state);GenericInventoryPort.Value original=bag.values.get(slot);
            Object carrier=items.copy(bag.raw[slot],1,original),guard=items.freeze(carrier),nativeFluid,after;
            Object remainder=original.count>1?items.copy(bag.raw[slot],original.count-1,original):null;
            Object remainderGuard=items.freeze(remainder);
            if(direction==Direction.CARRIER_TO_TANK){
                GenericFluidContainer.Result drained=containerApi.exchangeDrain(carrier,amount);
                nativeFluid=drained.fluid;after=drained.after;
            }else {
                if(!containerApi.empty(carrier)){
                    Object existing=containerApi.contained(carrier);
                    GenericFluidPort.Tank prior=existing==null?null:fluidValue(existing);
                    if(!containerApi.dynamic(carrier)||prior==null||prior.amountMb<1||!identity.equals(prior.identity)
                            ||(long)prior.amountMb+amount>containerApi.capacity(null,carrier)){
                        throw new IllegalArgumentException("容器无法续装当前流体或剩余容量不足");
                    }
                }
                nativeFluid=sample(state.tile,address,identity,amount,direction.inputCleanup());
                after=containerApi.fill(nativeFluid,carrier);
            }
            if(after==carrier||!items.stable(guard)){throw new IllegalStateException("容器派生改变隔离输入");}
            GenericInventoryPort.Value value=items.describe(after,64);Object afterGuard=items.freeze(after);
            GenericFluidPort.Tank actual=fluidValue(nativeFluid);
            if(value.count>1||!identity.equals(actual.identity)||actual.amountMb!=amount||!items.stable(guard)||!items.stable(afterGuard)){
                throw new IllegalArgumentException("容器不能精确保存当前物品/NBT及所需流体量");
            }
            Object fluidCopy=copyFluid(nativeFluid);
            return new Candidate(new Stack(value.item,value.count,value.stackLimit,value.slotLimit),actual,
                    new Object[]{after,afterGuard,fluidCopy,actual.identity,amount,side(address),remainder,remainderGuard,cleanup,direction});
        }
        private Object sample(Object tile,GenericFluidPort.Address address,String identity,int amount,boolean inputOnly)throws Exception {
            Object[] infos=(Object[])call(tile,new Class<?>[]{directionType},new Object[]{side(address)},"getTankInfo");
            if(infos==null||infos.length>4096){throw new IllegalStateException("缺少有界完整tankInfo");}
            int limit=inputOnly?Math.min(1,infos.length):infos.length;
            for(int index=0;index<limit;index++){Object info=infos[index];if(info==null){throw new IllegalStateException("tankInfo含未知项");}Object fluid=field(info,"fluid");
                if(fluid!=null&&identity.equals(fluidValue(fluid).identity)){
                    Object copy=copyFluid(fluid);fieldRef(copy,"amount").setInt(copy,amount);return copy;
                }
            }throw new IllegalArgumentException("当前真实端口没有匹配完整流体身份");
        }
        private GenericFluidPort.Tank fluidValue(Object fluid)throws Exception {
            if(fluid==null||fluid.getClass()!=fluidType){throw new IllegalArgumentException("缺少正规完整FluidStack");}
            Object registered=fluidOf.invoke(fluid);
            String name=(String)fluidName.invoke(null,registered);
            if(name==null||fluidByName.invoke(null,name)!=registered){throw new IllegalArgumentException("流体注册身份变化");}
            int amount=((Integer)field(fluid,"amount")).intValue();return new GenericFluidPort.Tank(name,GenericFluidPort.canonicalTag(field(fluid,"tag")),amount,amount);
        }
        private Object copyFluid(Object original)throws Exception {
            Object copy=copyFluidStack.invoke(original);
            if(copy==null||copy==original||field(original,"tag")!=null&&field(original,"tag")==field(copy,"tag")
                    ||!fluidValue(original).toData().equals(fluidValue(copy).toData())){throw new IllegalStateException("原生流体副本未隔离或身份数量改变");}return copy;
        }
        @Override public boolean candidateStable(Candidate candidate)throws Exception {
            Object[] data=(Object[])candidate.nativeCandidate;GenericFluidPort.Tank fluid=fluidValue(data[2]);
            return candidate.after.sameValue(stack(data[0]))&&data[3].equals(fluid.identity)&&((Integer)data[4]).intValue()==fluid.amountMb
                    &&items.stable(data[1])&&items.stable(data[7]);
        }
        @Override public boolean sameCandidateScope(Candidate first,Candidate second){
            return ((Object[])first.nativeCandidate)[8]==((Object[])second.nativeCandidate)[8];
        }
        private Stack stack(Object stack)throws Exception {GenericInventoryPort.Value value=items.describe(stack,64);return new Stack(value.item,value.count,value.stackLimit,value.slotLimit);}
        private Object side(GenericFluidPort.Address address)throws Exception {return orientation.invoke(null,address.side);}
        @Override public boolean allowReturnMerge(State state,int source,int target,Candidate candidate)throws Exception {
            GenericInventoryPort.Frame bag=bag(state);
            Object returned=((Object[])candidate.nativeCandidate)[0];
            Object existing=items.copy(bag.raw[target],1,bag.values.get(target)),existingGuard=items.freeze(existing);
            Object full=items.copy(bag.raw[source],1,bag.values.get(source)),fullGuard=items.freeze(full);
            boolean allowed=stackableEmpty(returned)&&stackableEmpty(existing)
                    &&items.permitted(at(bag,source),at(bag,target),full,returned);
            if(!items.stable(existingGuard)||!items.stable(fullGuard)||!candidateStable(candidate)){
                throw new IllegalStateException("空载体合堆核验改变隔离副本");
            }
            return allowed;
        }
        private boolean stackableEmpty(Object unit)throws Exception {
            return containerApi.contained(unit)==null&&containerApi.empty(unit)
                    &&Boolean.TRUE.equals(call(unit,new Class<?>[0],new Object[0],"isStackable","func_77985_e"));
        }
        private static GenericInventoryPort.Frame at(GenericInventoryPort.Frame bag,int slot){
            Endpoint point=Endpoint.player(bag.endpoint.worldKey,bag.endpoint.dimension,bag.endpoint.playerUuid,NearbyInventoryAdapter.BACKPACK,1,slot);
            return new GenericInventoryPort.Frame(point,bag.inventory,bag.raw,bag.guards,bag.values,bag.limit,bag.accessible,bag.virtualOwner);
        }
        @Override public boolean permitted(State state,GenericFluidPort.Address address,Direction direction,Candidate candidate)throws Exception {
            Object[] data=(Object[])candidate.nativeCandidate;Object fluid=fluidOf.invoke(data[2]);
            if(direction.inputCleanup()){
                return data[8]==fluids.inputCleanupTarget(state.tile,address,state.tanks,direction==Direction.SEPARATE_INPUT_TANK_TO_CARRIER)
                        &&available(state,direction,candidate.fluid.identity)>=candidate.fluid.amountMb;
            }
            boolean fill=direction==Direction.CARRIER_TO_TANK;
            return fluids.enoughAtTransferTank(state.tile,fill,candidate.fluid,state.tanks)&&NativeFluidStorage.permitsSide(state.tile,address.side,fill)
                    &&Boolean.TRUE.equals(call(state.tile,new Class<?>[]{directionType,registeredFluidType},new Object[]{data[5],fluid},direction==Direction.CARRIER_TO_TANK?"canFill":"canDrain"));
        }
        @Override public int fill(State state,GenericFluidPort.Address address,Candidate candidate)throws Exception {
            Object[] data=(Object[])candidate.nativeCandidate;
            return ((Integer)call(state.tile,new Class<?>[]{directionType,fluidType,boolean.class},new Object[]{data[5],data[2],true},"fill")).intValue();
        }
        @Override public GenericFluidPort.Tank drain(State state,GenericFluidPort.Address address,Candidate candidate)throws Exception {
            Object[] data=(Object[])candidate.nativeCandidate;
            Direction transferDirection=(Direction)data[9];
            if(transferDirection.inputCleanup()){
                Object target=fluids.inputCleanupTarget(state.tile,address,state.tanks,transferDirection==Direction.SEPARATE_INPUT_TANK_TO_CARRIER);
                if(target!=data[8]){throw new IllegalStateException("取回前原生输入罐已变化");}
                if(target!=state.tile){
                    Object drained=call(target,new Class<?>[]{int.class,boolean.class},new Object[]{candidate.fluid.amountMb,true},"drain");
                    call(state.tile,new Class<?>[0],new Object[0],"markInventoryBeenModified");
                    call(state.tile,new Class<?>[0],new Object[0],"markDirty","func_70296_d");
                    return drained==null?null:fluidValue(drained);
                }
            }
            Object drained=call(state.tile,new Class<?>[]{directionType,fluidType,boolean.class},new Object[]{data[5],data[2],true},"drain");return drained==null?null:fluidValue(drained);
        }
        @Override public void replaceCarrier(State state,int slot,Candidate candidate)throws Exception {
            GenericInventoryPort.Frame bag=bag(state);Object[] data=(Object[])candidate.nativeCandidate;
            call(bag.inventory,new Class<?>[]{int.class,stackType},new Object[]{slot,data[0]},"setInventorySlotContents","func_70299_a");
        }
        @Override public void replaceCarrier(State state,Request request,Candidate candidate)throws Exception {
            GenericInventoryPort.Frame bag=bag(state);Object[] data=(Object[])candidate.nativeCandidate;
            Object merged=null,mergedGuard=null;
            if(request.schemaVersion>=3){
                Stack expected=request.expectedBackpack().get(request.carrierSlot);
                GenericInventoryPort.Value unit=items.describe(data[0],64);
                merged=items.copy(data[0],expected.count,unit);mergedGuard=items.freeze(merged);
                if(!sameStack(stack(merged),expected)||!items.stable(mergedGuard)||!candidateStable(candidate)){
                    throw new IllegalStateException("新装容器合堆副本与已落盘结果不符");
                }
                State mergeGate=capture(request.address);
                if(!same(state,mergeGate,request.direction)||!stable(state)){
                    throw new IllegalStateException("合堆副本派生期间联合资源变化，不写槽位");
                }
            }
            final Object mergeResult=merged,mergeGuard=mergedGuard;
            // 两个槽的变化由同一pending和完整背包回执核对；任何半写均保留UNKNOWN。
            replacePlannedCarrier(this,state,request,candidate,(slot,remainder)->{
                if(request.schemaVersion>=3&&(!items.stable(mergeGuard)
                        ||!sameStack(stack(mergeResult),request.expectedBackpack().get(request.carrierSlot)))){
                    throw new IllegalStateException("合堆副本在槽位写入前改变");
                }
                call(bag.inventory,new Class<?>[]{int.class,stackType},new Object[]{slot,remainder?data[6]:request.schemaVersion>=3?mergeResult:data[0]},"setInventorySlotContents","func_70299_a");
            });
        }
        @Override public void dirty(State state)throws Exception {
            GenericInventoryPort.Frame bag=bag(state);call(bag.inventory,new Class<?>[0],new Object[0],"markDirty","func_70296_d");
            Object container=field(player,"inventoryContainer","field_71069_bz");call(container,new Class<?>[0],new Object[0],"detectAndSendChanges","func_75142_b");
        }
    }
    private static Object field(Object object,String...names)throws ReflectiveOperationException {return fieldRef(object,names).get(object);}
    private static Field fieldRef(Object object,String...names)throws ReflectiveOperationException {
        return GenericFluidContainer.findField(object.getClass(),names);
    }
    private static Object call(Object object,Class<?>[] params,Object[] args,String...names)throws ReflectiveOperationException {
        return GenericFluidContainer.findMethod(object.getClass(),params,names).invoke(object,args);
    }
}
