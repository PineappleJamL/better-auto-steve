package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.betterautosteve.client.SerialFluidCombination.Carrier;
import org.betterautosteve.client.SerialFluidCombination.Use;
import org.betterautosteve.task.TaskRuntime.FluidCarrierSelection;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 两端共用背包候选和数量排程。只选择第一件；真正写入前仍由原生事务检查完整现场。 */
public final class FluidCarrierPlan {
    public interface Probe {
        FluidCarrierSelection inspect(int slot,int maximum)throws Exception;
    }
    public final int slot,amount,exchangeSlot,tail;
    public final boolean noSpace;
    /** 仅取液确实缺位时保留一组本轮可用的载体，不能把它暂存掉。 */
    public final int keepSlot;
    private FluidCarrierPlan(int slot,int amount,boolean noSpace){
        this(slot,amount,noSpace,-1);
    }
    private FluidCarrierPlan(int slot,int amount,boolean noSpace,int keepSlot){
        this.slot=slot;this.amount=amount;this.noSpace=noSpace;this.keepSlot=keepSlot;exchangeSlot=-1;tail=0;
    }
    private FluidCarrierPlan(Carrier unit,int tail){
        this.slot=-1;this.amount=unit.amount;this.noSpace=false;this.keepSlot=-1;
        this.exchangeSlot=unit.slot;this.tail=tail;
    }

    static Carrier candidate(int slot,int count,FluidCarrierSelection selection,boolean input){
        return new Carrier(slot,count,selection.amountMb,input?selection.containedAmountMb:selection.initialMb,
                selection.partial,selection.returnsContainer,input?selection.returnedCarrier:selection.filledAfter,
                input&&selection.returnedCarrierEmpty);
    }
    static void order(List<Carrier> carriers,boolean input){
        carriers.sort(Comparator.comparingInt((Carrier c)->input&&!c.returnsContainer?1:0)
                .thenComparingInt(c->input?c.contained:-c.contained));
    }
    static boolean verifyTail(Use use,FluidCarrierSelection exact,boolean input){
        int tail=use.tailAmount();
        boolean accepted=exact!=null&&exact.amountMb==tail;
        use.carrier.recordTail(tail,accepted);
        if(accepted){
            Stack result=input?exact.returnedCarrier:exact.filledAfter;
            if(result!=null){use.carrier.recordTailResult(tail,result,input&&exact.returnedCarrierEmpty);}
        }
        return accepted;
    }

    /** 服务端一次只对当前玩家主背包做有界核验，不跨请求缓存原生对象或试排证据。 */
    public static FluidCarrierPlan choose(List<Stack> bag,Map<String,Long> reserved,int maximum,
            boolean input,Probe probe)throws Exception {
        if(bag.size()!=36||maximum<1){throw new IllegalArgumentException("载体选择须完整背包和正数需求");}
        Map<String,Long> held=new HashMap<>(reserved);
        List<Carrier> options=new ArrayList<>();
        int[] oversize=new int[36];
        for(int slot=0;slot<bag.size();slot++){
            Stack stack=bag.get(slot);
            if(stack.count==0){continue;}
            long remaining=held.getOrDefault(stack.item,0L);
            int locked=(int)Math.min(stack.count,remaining);
            if(locked>0){held.put(stack.item,remaining-locked);}
            if(locked==stack.count){continue;}
            FluidCarrierSelection result=probe.inspect(slot,maximum);
            if(result==null){oversize[slot]=stack.count-locked;continue;}
            check(stack,result,maximum,input);
            options.add(candidate(slot,stack.count-locked,result,input));
        }
        if(held.values().stream().anyMatch(n->n!=0)){throw new IllegalStateException("载体预留份额与背包不符");}
        order(options,input);
        List<List<Use>> rejected=new ArrayList<>();
        // 与单人相同，数量上限不能证明任意尾量都能装排；每轮只补查尚未核实的分量。
        for(int attempt=0;attempt<16;attempt++){
            List<Use> plan=input?SerialFluidCombination.planInputForProbe(options,maximum,bag)
                    :SerialFluidCombination.planQuantities(options,maximum,bag,rejected);
            boolean lacksRoom=input&&plan==null;
            if(lacksRoom){plan=SerialFluidCombination.planQuantities(options,maximum,bag);}
            if(plan==null){
                if(!input){return part(options,bag);}
                if(probeStep(options,maximum,bag,probe)){continue;}
                // 固定单元整件量可能超过本次需求。仅在直接组合失败时补查，绝不先投整件。
                for(int slot=0;slot<36;slot++){
                    if(oversize[slot]==0){continue;}
                    FluidCarrierSelection whole=probe.inspect(slot,Integer.MAX_VALUE);
                    if(whole==null||whole.amountMb<=maximum){continue;}
                    check(bag.get(slot),whole,Integer.MAX_VALUE,true);
                    options.add(candidate(slot,oversize[slot],whole,true));
                }
                for(Carrier unit:options){
                    if(unit.partial||!unit.returnsContainer||unit.contained!=unit.amount){continue;}
                    int tail=SerialFluidCombination.exchangeTail(options,unit,maximum);
                    if(tail>0){return new FluidCarrierPlan(unit,tail);}
                }
                return new FluidCarrierPlan(-1,0,false);
            }
            boolean changed=false;
            for(Use use:plan){
                int tail=use.tailAmount();
                if(tail==0||use.carrier.tailVerified(tail)){continue;}
                FluidCarrierSelection exact=probe.inspect(use.carrier.slot,tail);
                if(exact!=null){check(bag.get(use.carrier.slot),exact,tail,input);}
                verifyTail(use,exact,input);
                changed=true;
            }
            if(changed){continue;}
            if(input){
                if(lacksRoom){return new FluidCarrierPlan(-1,0,true);}
                Use first=plan.get(0);
                return new FluidCarrierPlan(first.carrier.slot,first.firstAmount(),false);
            }
            List<SerialFluidCombination.PlannedMove> ordered=SerialFluidCombination.schedule(plan,bag);
            if(ordered!=null){
                SerialFluidCombination.PlannedMove first=ordered.get(0);
                return new FluidCarrierPlan(first.slot,first.amount,false);
            }
            if(rejected.size()>=8){return part(options,bag);}
            rejected.add(plan);
        }
        throw new SerialFluidCombination.SearchLimit("载体精确尾量超过本次核对上限，尚未搬运");
    }

    private static void check(Stack source,FluidCarrierSelection result,int limit,boolean input){
        if(!source.item.equals(result.empty.item)||result.amountMb>limit
                ||(input?!result.returnedCarrierKnown:result.filledAfter==null)){
            throw new IllegalStateException("载体身份、数量或返还物未核实");
        }
    }

    // 有些接口不接受 1 mB，仍可能按固定步长排液。只接受此次真正确认的分量。
    private static boolean probeStep(List<Carrier> options,int maximum,List<Stack> bag,Probe probe)throws Exception {
        for(int i=0;i<options.size();i++){
            Carrier unit=options.get(i);
            if(unit.partial||!unit.returnsContainer||unit.amount!=unit.contained){continue;}
            int tail=SerialFluidCombination.exchangeTail(options,unit,maximum);
            if(tail==0){continue;}
            FluidCarrierSelection exact=probe.inspect(unit.slot,tail);
            if(exact==null||exact.amountMb!=tail){continue;}
            check(bag.get(unit.slot),exact,tail,true);
            Carrier step=new Carrier(unit.slot,unit.count,unit.amount,unit.contained,true,true,
                    unit.filledResult,unit.returnedCarrierEmpty);
            step.recordTail(tail,true);
            step.recordTailResult(tail,exact.returnedCarrier,exact.returnedCarrierEmpty);
            options.set(i,step);
            return true;
        }
        return false;
    }

    // 收液可分来源、分次搬运，只选择已核实能放入背包的一件，绝不用于部分投料。
    private static FluidCarrierPlan part(List<Carrier> options,List<Stack> bag){
        for(Carrier unit:options){
            if(bag.get(unit.slot).count==1||SerialFluidCombination.mergeCapacity(unit.filledResult,bag)>0
                    ||bag.stream().anyMatch(s->s.count==0)){
                return new FluidCarrierPlan(unit.slot,unit.amount,false);
            }
        }
        return new FluidCarrierPlan(-1,0,!options.isEmpty(),options.isEmpty()?-1:options.get(0).slot);
    }
}
