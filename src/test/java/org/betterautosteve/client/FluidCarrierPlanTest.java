package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.betterautosteve.task.TaskRuntime.FluidCarrierSelection;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 只试排本次服务端真实载体回执，检查首件选择和整批可完成性。 */
public final class FluidCarrierPlanTest {
    private static final Map<String,Long> NONE=Collections.emptyMap();
    private static final Stack EMPTY=unit("empty");
    private static final Stack AIR=stack(null,0);
    private static Stack stack(String item,int count){return new Stack(item,count,64,64);}
    private static Stack unit(String item){return stack(item,1);}
    private static List<Stack> bag(Stack filler){
        return new ArrayList<>(Collections.nCopies(36,filler));
    }
    private static void check(boolean ok,String reason){if(!ok){throw new AssertionError(reason);}}
    private static FluidCarrierSelection drain(String name,int full,int limit,boolean partial){
        if(!partial&&limit<full){return null;}
        int amount=Math.min(limit,full);
        return new FluidCarrierSelection(unit(name),amount,full,partial,true,true,null,
                amount==full?EMPTY:unit(name+"-"+(full-amount)),amount==full,true);
    }
    private static FluidCarrierSelection fill(String name,int amount,int initial){
        return new FluidCarrierSelection(unit(name),amount,amount,false,true,true,unit("filled-"+(initial+amount)),initial);
    }

    public static void main(String[] args)throws Exception {
        fixedCombination();
        List<Stack> cells=bag(AIR);cells.set(3,stack("cell",3));
        FluidCarrierPlan.Probe fixed=(slot,max)->drain("cell",1000,max,false);
        FluidCarrierPlan split=FluidCarrierPlan.choose(cells,NONE,2500,true,fixed);
        check(split.slot<0&&split.exchangeSlot==3&&split.amount==1000&&split.tail==500,"固定单元只能先换装一件");
        split=FluidCarrierPlan.choose(cells,NONE,500,true,fixed);
        check(split.exchangeSlot==3&&split.tail==500,"仅余尾量也应优先准备换装");
        split=FluidCarrierPlan.choose(cells,Collections.singletonMap("cell",1L),2500,true,fixed);
        check(split.exchangeSlot<0,"不能把预留整件用于换装");
        exactTail();
        spaceAndIdentity();
        List<Stack> full=bag(stack("chlorine",64));
        FluidCarrierPlan blocked=FluidCarrierPlan.choose(full,NONE,8000,true,(slot,max)->drain("chlorine",1000,max,false));
        check(blocked.noSpace&&blocked.slot<0&&blocked.keepSlot==-1,"36 组同种载体没有首件返还位，应该进入腾位，不能耗尽组合预算");
        partialSource();
        System.out.println("FluidCarrierPlanTest: passed");
    }

    private static void fixedCombination()throws Exception {
        List<Stack> before=bag(AIR);
        before.set(0,unit("large"));before.set(1,stack("small",2));
        FluidCarrierPlan.Probe probe=(slot,max)->slot==0?drain("large",1000,max,false):drain("small",750,max,false);
        FluidCarrierPlan step=FluidCarrierPlan.choose(before,NONE,1500,true,probe);
        check(step.slot==1&&step.amount==750,"不能先投 1000 mB 导致余下 500 mB 无法凑齐");
        step=FluidCarrierPlan.choose(before,NONE,1750,true,probe);
        check(step.slot==1&&step.amount==750,"按单人余量少者优先");
        step=FluidCarrierPlan.choose(before,NONE,1600,true,probe);
        check(step.slot<0&&!step.noSpace,"没有精确数量组合时不发第一件，也不误报缺空间");
        step=FluidCarrierPlan.choose(before,Collections.singletonMap("small",1L),1500,true,probe);
        check(step.slot<0&&!step.noSpace,"不能把同一栈的预留部分计入本批");
        before.set(2,unit("small"));
        step=FluidCarrierPlan.choose(before,Collections.singletonMap("small",1L),1500,true,probe);
        check(step.slot==1&&step.amount==750,"预留按完整身份和真实数量跨槽扣除");
        try{
            FluidCarrierPlan.choose(before,NONE,1500,true,(slot,max)->drain("changed",750,max,false));
            throw new AssertionError("试排身份已变化");
        }catch(IllegalStateException expected){check(expected.getMessage().contains("载体"),"报告错误的载体身份");}
    }

    private static void exactTail()throws Exception {
        List<Stack> before=bag(AIR);
        before.set(0,stack("dynamic",2));
        int[] calls={0};
        FluidCarrierPlan step=FluidCarrierPlan.choose(before,NONE,1500,true,(slot,max)->{
            calls[0]++;
            return max==500?null:drain("dynamic",1000,max,true);
        });
        check(step.slot<0&&!step.noSpace&&calls[0]==2,"尾量试排失败不得先投入整件");
        step=FluidCarrierPlan.choose(before,NONE,1500,true,(slot,max)->drain("dynamic",1000,max,true));
        check(step.slot==0&&step.amount==1000,"分量还须验证整件优先顺序");
        before.set(0,stack("fixed",2));
        step=FluidCarrierPlan.choose(before,NONE,1500,true,(slot,max)->drain("fixed",1000,max,max==500));
        check(step.slot==0&&step.amount==1000,"仅按 500 mB 步长排液的接口仍可用真实尾量证明");
    }

    private static void spaceAndIdentity()throws Exception {
        List<Stack> before=bag(unit("occupied"));
        before.set(35,stack("chlorine",8));
        FluidCarrierPlan.Probe probe=(slot,max)->slot==35?drain("chlorine",1000,max,false):null;
        FluidCarrierPlan step=FluidCarrierPlan.choose(before,NONE,8000,true,probe);
        check(step.slot<0&&step.noSpace,"确证有载体但返还没有位置");
        step=FluidCarrierPlan.choose(before,NONE,7500,true,probe);
        check(step.slot<0&&!step.noSpace,"数量也不匹配时不能请求暂存");
        before.set(0,stack("differentTag",56));before.set(1,stack("differentTag",60));
        step=FluidCarrierPlan.choose(before,NONE,8000,true,probe);
        check(step.slot<0&&step.noSpace,"不同标签的容器不可借位");
        before.set(0,stack("empty",56));before.set(1,stack("empty",60));
        step=FluidCarrierPlan.choose(before,NONE,8000,true,probe);
        check(step.slot==35&&step.amount==1000&&before.get(0).count==56&&before.get(35).count==8,
                "满包中 8 个氯气单元返还可直接合堆，试排不能改动真实数量");
        step=FluidCarrierPlan.choose(before,NONE,7500,true,(slot,max)->slot==35?drain("chlorine",1000,max,true):null);
        check(step.slot==35&&step.amount==1000,"最后单件原位承接余液");
        step=FluidCarrierPlan.choose(before,NONE,6500,true,(slot,max)->slot==35?drain("chlorine",1000,max,true):null);
        check(step.slot<0&&step.noSpace,"仍需保留一整件时，半满返还不能当作空单元合堆");
    }

    private static void partialSource()throws Exception {
        List<Stack> before=bag(AIR);
        before.set(0,unit("empty"));before.set(1,unit("used"));
        FluidCarrierPlan.Probe probe=(slot,max)->slot==0?fill("empty",1000,0):fill("used",500,500);
        FluidCarrierPlan step=FluidCarrierPlan.choose(before,NONE,1500,false,probe);
        check(step.slot==1&&step.amount==500,"收液优先续装同种液体");
        before.set(1,AIR);
        step=FluidCarrierPlan.choose(before,NONE,1800,false,probe);
        check(step.slot==0&&step.amount==1000,"取液可在本来源按兼容容量部分收取");
        before=bag(unit("occupied"));before.set(0,stack("empty",2));
        step=FluidCarrierPlan.choose(before,NONE,1800,false,(slot,max)->slot==0?fill("empty",1000,0):null);
        check(step.slot<0&&step.noSpace&&step.keepSlot==0,"分批取液缺位时保留实查可用的载体");
        before.set(23,stack("empty",2));
        step=FluidCarrierPlan.choose(before,Collections.singletonMap("empty",2L),1000,false,
                (slot,max)->slot==23?fill("empty",1000,0):null);
        check(step.slot<0&&step.noSpace&&step.keepSlot==23,"同身份首堆已预留，保留尚能实际取液的后堆");
        step=FluidCarrierPlan.choose(before,Collections.singletonMap("empty",4L),1000,false,(slot,max)->null);
        check(step.slot<0&&!step.noSpace&&step.keepSlot==-1,"所有兼容载体已预留时不能建议腾位");
        before.set(23,unit("occupied"));
        before.set(1,unit("filled-1000"));
        step=FluidCarrierPlan.choose(before,NONE,1800,false,(slot,max)->slot==0?fill("empty",1000,0):null);
        check(step.slot==0&&step.amount==1000&&step.keepSlot==-1,"满包部分收液允许合并真正的相同载体");
    }
}
