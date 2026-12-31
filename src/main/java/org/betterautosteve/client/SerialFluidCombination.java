package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidTransfer;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableSet;
import java.util.TreeSet;
import java.util.Map;
import java.util.LinkedHashMap;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 规划主背包中的整件转移和动态载体尾量，并计算拆栈所需的返还位。 */
final class SerialFluidCombination {
    private static final int SEARCH_LIMIT=32768;
    static final class SearchLimit extends IllegalStateException {
        private static final long serialVersionUID=1L;
        SearchLimit(String message){super(message);}
    }

    static final class Carrier {
        private static final int TAIL_RETRY_LIMIT=8;
        final int slot, count, amount, contained;
        final boolean partial, returnsContainer;
        final boolean returnedCarrierEmpty;
        final Stack filledResult;
        private final NavigableSet<Integer> rejectedTails=new TreeSet<>();
        private final NavigableSet<Integer> verifiedTails=new TreeSet<>();
        private final Map<Integer,Stack> tailResults=new LinkedHashMap<>();
        private final java.util.Set<Integer> emptyTailResults=new java.util.HashSet<>();

        Carrier(int slot,int count,int amount,int contained,boolean partial,boolean returnsContainer){
            this(slot,count,amount,contained,partial,returnsContainer,null);
        }
        Carrier(int slot,int count,int amount,int contained,boolean partial,boolean returnsContainer,Stack filledResult){
            this(slot,count,amount,contained,partial,returnsContainer,filledResult,false);
        }
        Carrier(int slot,int count,int amount,int contained,boolean partial,boolean returnsContainer,Stack filledResult,boolean returnedCarrierEmpty){
            this.slot=slot;
            this.count=count;
            this.amount=amount;
            this.contained=contained;
            this.partial=partial;
            this.returnsContainer=returnsContainer;
            this.returnedCarrierEmpty=returnedCarrierEmpty;
            if(filledResult!=null&&(filledResult.item==null||filledResult.count!=1)){throw new IllegalArgumentException("装液结果须为完整单件身份");}
            this.filledResult=filledResult;
        }

        boolean tailVerified(int tail){return verifiedTails.contains(tail);}
        void recordTail(int tail,boolean accepted){
            if(accepted){verifiedTails.add(tail);}else{rejectedTails.add(tail);}
        }
        void recordTailResult(int tail,Stack result){
            recordTailResult(tail,result,false);
        }
        void recordTailResult(int tail,Stack result,boolean isEmptyCarrier){
            if(result!=null&&(result.item==null||result.count!=1)){throw new IllegalArgumentException("尾量结果须完整单件身份");}
            if(result!=null){tailResults.put(tail,result);if(isEmptyCarrier){emptyTailResults.add(tail);}else{emptyTailResults.remove(tail);}}
        }
    }

    static final class Use {
        final Carrier carrier;
        final long total;

        Use(Carrier carrier,long total){
            this.carrier=carrier;
            this.total=total;
        }

        int firstAmount(){return (int)Math.min(total,carrier.amount);}
        int tailAmount(){return (int)(total%carrier.amount);}
        boolean canStart(int emptySlots){
            return emptySlots>0||carrier.count==1||!carrier.returnsContainer&&firstAmount()==carrier.amount;
        }
        boolean canStart(List<Stack> before){
            int empty=0;for(Stack stack:before){if(stack.count==0){empty++;}}
            Stack result=firstAmount()==carrier.amount?carrier.filledResult:carrier.tailResults.get(firstAmount());
            return canStart(empty)||mergeCapacity(result,before)>0;
        }
    }
    static final class PlannedMove {
        final int slot,amount;
        PlannedMove(int slot,int amount){this.slot=slot;this.amount=amount;}
    }
    private static final class ScheduleState {
        final List<Stack> bag;final long[] left;final ScheduleState previous;final PlannedMove move;
        int nextIndex;boolean entered;
        ScheduleState(List<Stack> bag,long[] left,ScheduleState previous,PlannedMove move){
            this.bag=bag;this.left=left;this.previous=previous;this.move=move;
        }
    }
    private static final class InputScheduleState {
        final List<Stack> bag;final boolean[] generatedEmpty;final long[] left;
        final int first;
        int nextIndex;boolean entered;
        InputScheduleState(List<Stack> bag,boolean[] generatedEmpty,long[] left,int first){
            this.bag=bag;this.generatedEmpty=generatedEmpty;this.left=left;this.first=first;
        }
    }
    /** 显式栈保留稳定优先回溯，长批次不消耗Java调用栈。 */
    static List<PlannedMove> schedule(List<Use> uses,List<Stack> before){
        ScheduleState done=scheduleFill(uses,before,new int[]{0});
        if(done==null){return null;}
        List<PlannedMove> result=new ArrayList<>();
        for(ScheduleState step=done;step.move!=null;step=step.previous){result.add(step.move);}
        java.util.Collections.reverse(result);return result;
    }
    static List<Stack> afterFill(List<Use> uses,List<Stack> before){
        ScheduleState done=scheduleFill(uses,before,new int[]{0});
        return done==null?null:done.bag;
    }
    private static ScheduleState scheduleFill(List<Use> uses,List<Stack> before,int[] budget){
        if(!finalSpacePossible(uses,before)){return null;}
        long[] initial=new long[uses.size()];for(int i=0;i<uses.size();i++){initial[i]=uses.get(i).total;}
        java.util.ArrayDeque<ScheduleState> pending=new java.util.ArrayDeque<>();
        pending.push(new ScheduleState(new ArrayList<>(before),initial,null,null));
        java.util.Set<List<Object>> visited=new java.util.HashSet<>();
        while(!pending.isEmpty()){
            if(++budget[0]>SEARCH_LIMIT){throw new SearchLimit("流体容器组合与动作顺序超过核对预算，本次尚未准备搬运");}
            ScheduleState state=pending.peek();boolean done=true;
            for(long amount:state.left){if(amount>0){done=false;break;}}
            if(done){return state;}
            if(!state.entered){
                state.entered=true;
                List<Object> key=new ArrayList<>();for(long amount:state.left){key.add(amount);}
                for(Stack stack:state.bag){key.add(stack.item);key.add(stack.count);key.add(stack.stackLimit);key.add(stack.slotLimit);}
                if(!visited.add(key)){pending.pop();continue;}
            }
            // 每次只构造一个子分支；失败后从保存的游标继续，避免预建整层背包副本。
            boolean pushed=false;
            for(int i=state.nextIndex;i<uses.size();i++){
                state.nextIndex=i+1;
                if(state.left[i]==0){continue;}
                Carrier carrier=uses.get(i).carrier;int amount=(int)Math.min(state.left[i],carrier.amount);
                Stack result=amount==carrier.amount?carrier.filledResult:carrier.tailResults.get(amount);
                if(result==null){continue;}
                Stack source=state.bag.get(carrier.slot);
                if(source.count<1||!java.util.Objects.equals(source.item,before.get(carrier.slot).item)){continue;}
                int target=-1;
                for(int slot=0;slot<state.bag.size();slot++){
                    Stack value=state.bag.get(slot);
                    if(slot!=carrier.slot&&value.count>0&&result.item.equals(value.item)
                            &&value.count<Math.min(value.slotLimit,Math.min(value.stackLimit,result.stackLimit))){target=slot;break;}
                }
                if(target<0&&source.count==1){target=carrier.slot;}
                if(target<0){for(int slot=0;slot<state.bag.size();slot++){if(state.bag.get(slot).count==0){target=slot;break;}}}
                if(target<0){continue;}
                List<Stack> next=new ArrayList<>(state.bag);
                next.set(carrier.slot,new Stack(source.count==1?null:source.item,source.count-1,source.count==1?64:source.stackLimit,source.slotLimit));
                if(target==carrier.slot){next.set(target,new Stack(result.item,1,result.stackLimit,source.slotLimit));}
                else{
                    Stack old=next.get(target);
                    next.set(target,old.count==0?new Stack(result.item,1,result.stackLimit,old.slotLimit):new Stack(old.item,old.count+1,old.stackLimit,old.slotLimit));
                }
                long[] left=state.left.clone();left[i]-=amount;
                pending.push(new ScheduleState(next,left,state,new PlannedMove(carrier.slot,amount)));pushed=true;break;
            }
            if(!pushed){pending.pop();}
        }return null;
    }
    /** 只推算已核实的返还物，供同一批次后续入口核对。真实转移仍须逐笔确认。 */
    static List<Stack> afterInput(List<Use> uses,List<Stack> before){
        InputScheduleState done=scheduleInput(uses,before,new int[]{0},false);
        return done==null?null:done.bag;
    }
    private static InputScheduleState scheduleInput(List<Use> uses,List<Stack> before,int[] budget,boolean probe){
        long[] initial=new long[uses.size()];for(int i=0;i<uses.size();i++){initial[i]=uses.get(i).total;}
        boolean[] preexistingEmpty=new boolean[before.size()];
        for(int slot=0;slot<before.size();slot++){
            Stack existing=before.get(slot);
            if(existing.count==0||existing.stackLimit<=1){continue;}
            for(Use use:uses){
                Carrier carrier=use.carrier;Stack returned=carrier.filledResult;
                if(carrier.returnedCarrierEmpty&&returned!=null&&returned.stackLimit>1
                        &&returned.stackLimit==existing.stackLimit&&returned.item.equals(existing.item)){
                    // 前次已确认转换产出此规范物品与NBT身份的空载体。
                    preexistingEmpty[slot]=true;break;
                }
            }
        }
        java.util.ArrayDeque<InputScheduleState> pending=new java.util.ArrayDeque<>();
        pending.push(new InputScheduleState(new ArrayList<>(before),preexistingEmpty,initial,-1));
        java.util.Set<List<Object>> visited=new java.util.HashSet<>();
        while(!pending.isEmpty()){
            if(++budget[0]>SEARCH_LIMIT){throw new SearchLimit("流体容器组合与动作顺序超过核对预算，本次尚未准备搬运");}
            InputScheduleState state=pending.peek();boolean done=true;
            for(long amount:state.left){if(amount>0){done=false;break;}}
            if(done){return state;}
            if(!state.entered){
                state.entered=true;
                List<Object> key=new ArrayList<>();
                for(long amount:state.left){key.add(amount);}
                for(int slot=0;slot<state.bag.size();slot++){
                    Stack stack=state.bag.get(slot);key.add(stack.item);key.add(stack.count);key.add(stack.stackLimit);key.add(stack.slotLimit);
                    key.add(state.generatedEmpty[slot]);
                }
                if(!visited.add(key)){pending.pop();continue;}
            }
            boolean pushed=false;
            for(int i=state.nextIndex;i<uses.size();i++){
                state.nextIndex=i+1;if(state.left[i]==0){continue;}
                Carrier carrier=uses.get(i).carrier;
                int amount=(int)Math.min(state.left[i],carrier.amount);
                boolean full=amount==carrier.amount;
                Stack source=state.bag.get(carrier.slot);
                if(source.count<1||!java.util.Objects.equals(source.item,before.get(carrier.slot).item)){continue;}
                boolean pendingTail=!full&&!carrier.tailVerified(amount);
                if(pendingTail&&!probe){continue;}
                // 尾量必有余液。仅在挑选试排对象时用原容器占一格，不能合堆，也不能带出试排。
                Stack returned=full?carrier.filledResult:pendingTail?source:carrier.tailResults.get(amount);
                boolean knownEmpty=full?carrier.returnedCarrierEmpty:!pendingTail&&carrier.emptyTailResults.contains(amount);
                if(returned==null&&(!full||carrier.returnsContainer)){continue;}
                int target=-1;
                if(returned!=null){
                    if(source.count==1){target=carrier.slot;}
                    else if(knownEmpty){target=GenericFluidTransfer.returnMergeSlot(state.bag,carrier.slot,returned);}
                    if(target<0){
                        for(int slot=0;slot<state.bag.size();slot++){
                            if(state.bag.get(slot).count==0){target=slot;break;}
                        }
                    }
                    if(target<0){continue;}
                }
                List<Stack> next=new ArrayList<>(state.bag);
                boolean[] nextEmpty=state.generatedEmpty.clone();
                next.set(carrier.slot,new Stack(source.count==1?null:source.item,source.count-1,
                        source.count==1?64:source.stackLimit,source.slotLimit));
                nextEmpty[carrier.slot]=false;
                if(returned!=null){
                    Stack to=next.get(target);
                    next.set(target,new Stack(returned.item,to.count+1,returned.stackLimit,
                            target==carrier.slot?source.slotLimit:to.slotLimit));
                    nextEmpty[target]=knownEmpty&&returned.stackLimit>1;
                    if(nextEmpty[target]){mergeGeneratedEmpty(next,nextEmpty);}
                }
                long[] left=state.left.clone();left[i]-=amount;
                pending.push(new InputScheduleState(next,nextEmpty,left,state.first<0?i:state.first));pushed=true;break;
            }
            if(!pushed){pending.pop();}
        }
        return null;
    }
    /** 与真实空载体合堆顺序、堆叠上限及槽位容量保持一致。 */
    private static void mergeGeneratedEmpty(List<Stack> bag,boolean[] generatedEmpty){
        boolean merged;
        do{
            merged=false;
            outer:for(int target=0;target<bag.size();target++){
                Stack receiving=bag.get(target);
                if(!generatedEmpty[target]||receiving.count==0||receiving.stackLimit<=1){continue;}
                for(int source=target+1;source<bag.size();source++){
                    Stack giving=bag.get(source);
                    if(!generatedEmpty[source]||giving.count==0||!receiving.item.equals(giving.item)
                            ||receiving.stackLimit!=giving.stackLimit){continue;}
                    int capacity=Math.min(receiving.slotLimit,Math.min(receiving.stackLimit,giving.stackLimit))-receiving.count;
                    int count=Math.min(64,Math.min(giving.count,capacity));
                    if(count<1){continue;}
                    bag.set(target,new Stack(receiving.item,receiving.count+count,receiving.stackLimit,receiving.slotLimit));
                    int left=giving.count-count;
                    bag.set(source,new Stack(left==0?null:giving.item,left,left==0?64:giving.stackLimit,giving.slotLimit));
                    if(left==0){generatedEmpty[source]=false;}
                    merged=true;break outer;
                }
            }
        }while(merged);
    }
    /** 连所有源件都先消耗后的乐观格位仍不足时，任何动作排列都不可能成功。 */
    private static boolean finalSpacePossible(List<Use> uses,List<Stack> before){
        List<Stack> remaining=new ArrayList<>(before);
        Map<String,Integer> outputs=new LinkedHashMap<>(),limits=new LinkedHashMap<>();
        for(Use use:uses){
            Carrier carrier=use.carrier;int full=(int)(use.total/carrier.amount),tail=use.tailAmount();
            int consumed=full+(tail>0?1:0);Stack source=remaining.get(carrier.slot);
            if(consumed>source.count){return false;}
            remaining.set(carrier.slot,new Stack(source.count==consumed?null:source.item,source.count-consumed,source.count==consumed?64:source.stackLimit,source.slotLimit));
            // 缺少单件试装结果时，任意动作顺序都无法完成这份排程。尾量由数量规划单独送验。
            if(full>0&&!addOutput(outputs,limits,carrier.filledResult,full)){return false;}
            if(tail>0&&!addOutput(outputs,limits,carrier.tailResults.get(tail),1)){return false;}
        }
        int free=0;for(Stack stack:remaining){if(stack.count==0){free++;}}
        int needed=0;
        for(Map.Entry<String,Integer> output:outputs.entrySet()){
            int room=0,limit=limits.get(output.getKey());
            for(Stack stack:remaining){if(output.getKey().equals(stack.item)){
                room+=Math.max(0,Math.min(stack.slotLimit,Math.min(stack.stackLimit,limit))-stack.count);
            }}
            int extra=Math.max(0,output.getValue()-room);needed+=(extra+limit-1)/limit;
        }
        return needed<=free;
    }
    private static boolean addOutput(Map<String,Integer> counts,Map<String,Integer> limits,Stack result,int count){
        if(result==null){return false;}
        counts.put(result.item,counts.getOrDefault(result.item,0)+count);
        limits.put(result.item,Math.max(limits.getOrDefault(result.item,1),Math.min(result.stackLimit,result.slotLimit)));
        return true;
    }

    private final List<Carrier> carriers;
    private final long[] capacity, minimum, maximum;
    private final int[] divisor, releasable;
    private final long target;
    private final int[] workBudget={0};
    private long[] best;
    private int bestFirst;
    private List<Stack> before;
    private boolean optimistic;
    private boolean inputMode;
    private List<List<Use>> rejectedPlans=java.util.Collections.emptyList();

    private SerialFluidCombination(List<Carrier> carriers,long target){
        this.carriers=carriers;
        this.target=target;
        int size=carriers.size();
        capacity=new long[size+1];
        divisor=new int[size+1];
        releasable=new int[size+1];
        minimum=new long[size];
        maximum=new long[size];
        for(int i=size-1;i>=0;i--){
            Carrier carrier=carriers.get(i);
            capacity[i]=capacity[i+1]+(long)carrier.count*carrier.amount;
            divisor[i]=carrier.partial?1:gcd(carrier.amount,divisor[i+1]);
            releasable[i]=releasable[i+1]+(!carrier.partial&&!carrier.returnsContainer?1:0);
        }
    }

    /** 只假设候选中的一件可换装，最后补缺。实际整件收纳和尾量排出仍须原生预演。 */
    static int exchangeTail(List<Carrier> carriers,Carrier source,long target){
        if(!source.returnsContainer||source.amount<2||source.count<1){return 0;}
        List<Carrier> options=new ArrayList<>(carriers);
        if(!options.remove(source)){return 0;}
        if(source.count>1){options.add(new Carrier(source.slot,source.count-1,source.amount,source.contained,false,true));}
        Carrier split=new Carrier(source.slot,1,source.amount,source.contained,true,true);
        options.add(split);
        List<Use> result=plan(options,target,4096);
        if(result!=null){for(Use use:result){if(use.carrier==split){return use.tailAmount();}}}
        return 0;
    }

    static List<Use> plan(List<Carrier> carriers,long target,int emptySlots){
        SerialFluidCombination planner=new SerialFluidCombination(carriers,target);
        planner.search(0,emptySlots,0,0);
        return planner.uses();
    }
    /** 数量候选在叶节点模拟完整背包，既复用新结果堆，也不重复借用同一余量。 */
    static List<Use> plan(List<Carrier> carriers,long target,List<Stack> before){
        return planWithBag(carriers,target,before,false,java.util.Collections.emptyList());
    }
    /** 输入规划可模拟每次确认后的同身份空载体合堆，不跨写前回执借用槽位。 */
    static List<Use> planInput(List<Carrier> carriers,long target,List<Stack> before){
        return inputPlan(carriers,target,before,false);
    }
    /** 待测尾量只允许试排。取得准确返还物后必须重新核实整份输入顺序。 */
    static List<Use> planInputForProbe(List<Carrier> carriers,long target,List<Stack> before){
        return inputPlan(carriers,target,before,true);
    }
    // 每个动作都要先放下第一件返还物。整包同类载体无处拆栈时，无需枚举所有等价数量向量。
    private static boolean canStartInput(List<Carrier> options,List<Stack> bag){
        for(Stack stack:bag){if(stack.count==0){return true;}}
        for(Carrier unit:options){
            if(!unit.returnsContainer||bag.get(unit.slot).count==1
                    ||unit.returnedCarrierEmpty&&GenericFluidTransfer.returnMergeSlot(bag,unit.slot,unit.filledResult)>=0){
                return true;
            }
            for(int tail:unit.emptyTailResults){
                if(unit.tailVerified(tail)&&GenericFluidTransfer.returnMergeSlot(bag,unit.slot,unit.tailResults.get(tail))>=0){
                    return true;
                }
            }
        }
        return false;
    }
    private static List<Use> inputPlan(List<Carrier> carriers,long target,List<Stack> before,boolean probe){
        if(target>0&&!canStartInput(carriers,before)){return null;}
        SerialFluidCombination planner=new SerialFluidCombination(carriers,target);
        planner.before=before;planner.inputMode=true;planner.optimistic=probe;
        planner.search(0,0,0,0);
        List<Use> result=planner.uses();
        if(planner.bestFirst>0){result.add(0,result.remove(planner.bestFirst));}
        return result;
    }
    static List<Use> planQuantities(List<Carrier> carriers,long target,List<Stack> before){
        return planQuantities(carriers,target,before,java.util.Collections.emptyList());
    }
    static List<Use> planQuantities(List<Carrier> carriers,long target,List<Stack> before,List<List<Use>> rejectedPlans){
        return planWithBag(carriers,target,before,true,rejectedPlans);
    }
    private static List<Use> planWithBag(List<Carrier> carriers,long target,List<Stack> before,boolean optimistic,
            List<List<Use>> rejectedPlans){
        SerialFluidCombination planner=new SerialFluidCombination(carriers,target);
        planner.before=before;planner.optimistic=optimistic;planner.rejectedPlans=rejectedPlans;
        if(target>planner.capacity[0]){return null;}
        if(!optimistic&&target>0&&!planner.canStartFill()){return null;}
        List<Use> direct=planner.preferredFill();
        if(direct!=null&&!planner.rejected(direct)
                &&(optimistic||scheduleFill(direct,before,planner.workBudget)!=null)){return direct;}
        planner.search(0,0,0,0);return planner.uses();
    }

    // 沿用已排好的载体优先级。每槽都能取到上界且恰好凑齐时，不必再枚举其它数量拆分。
    private List<Use> preferredFill(){
        List<Use> result=new ArrayList<>();
        long left=target;
        for(Carrier carrier:carriers){
            if(left==0){break;}
            long amount=Math.min(left,(long)carrier.amount*carrier.count);
            int tail=(int)(amount%carrier.amount);
            if(!carrier.partial){amount-=tail;}
            else if(tail!=0&&(carrier.rejectedTails.contains(tail)
                    ||carrier.rejectedTails.size()>=Carrier.TAIL_RETRY_LIMIT&&!carrier.tailVerified(tail))){return null;}
            if(amount>0){result.add(new Use(carrier,amount));left-=amount;}
        }
        return left==0?result:null;
    }

    // 满包且没有任何一件可以原位替换或合堆时，先后顺序无法创造第一个空位。
    private boolean canStartFill(){
        for(Stack stack:before){if(stack.count==0){return true;}}
        for(Carrier carrier:carriers){
            if(before.get(carrier.slot).count==1||mergeCapacity(carrier.filledResult,before)>0){return true;}
            for(Stack tail:carrier.tailResults.values()){if(mergeCapacity(tail,before)>0){return true;}}
        }
        return false;
    }
    static int mergeCapacity(Stack result,List<Stack> before){
        if(result==null){return 0;}
        int count=0;
        for(Stack stack:before){
            if(stack.count>0&&result.item.equals(stack.item)){
                count+=Math.max(0,Math.min(stack.slotLimit,Math.min(stack.stackLimit,result.stackLimit))-stack.count);
            }
        }return count;
    }

    private void search(int index,int free,long lower,long upper){
        if(++workBudget[0]>SEARCH_LIMIT){throw new SearchLimit("流体容器组合超过核对预算，本次尚未准备搬运");}
        if((before==null&&free+releasable[index]<0)||lower>target||upper+capacity[index]<target||!canImprove(index,target-lower)){return;}
        if(index==carriers.size()){
            long[] candidate=new long[index];
            long extra=target-lower;
            for(int i=0;i<index;i++){
                long additional=Math.min(extra,maximum[i]-minimum[i]);
                candidate[i]=minimum[i]+additional;
                extra-=additional;
            }
            List<Use> candidateUses=uses(candidate);
            if(rejected(candidateUses)){return;}
            int first=0;
            if(inputMode){
                InputScheduleState done=scheduleInput(candidateUses,before,workBudget,optimistic);
                if(done==null){return;}
                first=done.first;
            }else if(before!=null&&!optimistic&&scheduleFill(candidateUses,before,workBudget)==null){return;}
            best=candidate;bestFirst=first;
            return;
        }
        // 剩余整件只能贡献公约数的倍数，已选动态容器则可在当前区间内补尾量。
        int step=divisor[index];
        if(step>1){
            long needed=Math.max(0,target-upper);
            long rounded=(needed+step-1)/step*step;
            if(rounded>target-lower){return;}
        }

        Carrier carrier=carriers.get(index);
        long needed=target-lower;
        long maxUnits=carrier.partial?(needed+carrier.amount-1)/carrier.amount:needed/carrier.amount;
        boolean returns=carrier.returnsContainer||carrier.partial;
        int possibleSpace=free+releasable[index+1];
        int usable=before!=null?carrier.count:
                returns&&possibleSpace<carrier.count-1?Math.max(0,possibleSpace):carrier.count;
        int available=(int)Math.min(usable,maxUnits);
        for(int units=available;units>=0;units--){
            // 最后一件可原位替换。动态尾量可能返还余液，因此为拆栈保守预留位置。
            int cost=returns?Math.min(units,carrier.count-1):0;
            if(!returns&&units==carrier.count){cost=-1;}
            long max=(long)units*carrier.amount;
            long min=units>0&&carrier.partial?max-carrier.amount+1:max;
            if(before!=null&&carrier.partial&&min<max){
                // 已核尾量是区间中的独立点，不能被更大但无法放下的尾量遮住。
                for(int tail:carrier.tailResults.keySet()){
                    long exact=(long)(units-1)*carrier.amount+tail;
                    if(exact>=min&&exact<max&&!carrier.rejectedTails.contains(tail)){
                        searchRange(index,free,lower,upper,exact,exact);
                    }
                }
            }
            if(before!=null&&!inputMode&&!optimistic){
                // 严格装液只使用已试装的整件和上面单独列出的尾量。其它分量仍可由 planQuantities 送验。
                searchRange(index,free,lower,upper,max,max);
            }else{searchTailRanges(index,free-cost,lower,upper,min,max,carrier);}
        }
    }
    private boolean rejected(List<Use> candidate){
        for(List<Use> rejected:rejectedPlans){
            if(candidate.size()!=rejected.size()){continue;}
            boolean equal=true;
            for(int i=0;i<candidate.size();i++){
                if(candidate.get(i).carrier.slot!=rejected.get(i).carrier.slot||candidate.get(i).total!=rejected.get(i).total){equal=false;break;}
            }
            if(equal){return true;}
        }return false;
    }
    private void searchTailRanges(int index,int free,long lower,long upper,long min,long max,Carrier carrier){
            if(min==max||carrier.rejectedTails.isEmpty()){
                searchRange(index,free,lower,upper,min,max);
                return;
            }
            long base=min-1;
            if(carrier.rejectedTails.size()>=Carrier.TAIL_RETRY_LIMIT){
                // 试装次数用尽后，仍允许已精确核对过的尾量和整件量。
                if(max%carrier.amount==0){searchRange(index,free,lower,upper,max,max);}
                for(int tail:carrier.verifiedTails.descendingSet()){
                    if(base+tail>=min&&base+tail<=max&&!carrier.rejectedTails.contains(tail)){searchRange(index,free,lower,upper,base+tail,base+tail);}
                }
                return;
            }
            // 单个尾量不合适时只排除已知失败值，保留与其它固定载体配合的可能。
            for(int tail:carrier.rejectedTails.descendingSet()){
                long rejected=base+tail;
                searchRange(index,free,lower,upper,rejected+1,max);
                max=rejected-1;
            }
            searchRange(index,free,lower,upper,min,max);
    }

    private void searchRange(int index,int free,long lower,long upper,long min,long max){
        if(min>max){return;}
        minimum[index]=min;
        maximum[index]=max;
        search(index+1,free,lower+min,upper+max);
    }

    private static int gcd(int a,int b){
        while(b!=0){int remainder=a%b;a=b;b=remainder;}
        return a;
    }

    private boolean canImprove(int index,long extra){
        if(best==null){return true;}
        for(int i=0;i<index;i++){
            long additional=Math.min(extra,maximum[i]-minimum[i]);
            long optimistic=minimum[i]+additional;
            if(optimistic!=best[i]){return optimistic>best[i];}
            extra-=additional;
        }
        return index<carriers.size();
    }

    private List<Use> uses(){
        if(best==null){return null;}
        return uses(best);
    }
    private List<Use> uses(long[] quantities){
        List<Use> result=new ArrayList<>();
        for(int i=0;i<carriers.size();i++){if(quantities[i]>0){result.add(new Use(carriers.get(i),quantities[i]));}}
        return result;
    }
}
