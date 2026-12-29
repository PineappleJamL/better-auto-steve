package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 纯计划和会话替身仅验证资格门，不冒充真实NEI捕获。 */
public final class DevFurnaceChainSelectionTest {
    private static int checks;
    private DevFurnaceChainSelectionTest() {}
    public static void main(String[] args)throws Exception {
        Fake fake=new Fake();DevFurnaceChainSelection selected=DevFurnaceChainSelection.capture(fake);
        check(selected.plan==fake.plan,"完整当次原生计划引用保留");
        for(int problem=1;problem<=9;problem++){
            fake=new Fake();fake.problem=problem;reject(fake);
        }
        fake=new Fake();selected=DevFurnaceChainSelection.capture(fake);fake.player=new Object();
        try{selected.requireCurrent(fake);throw new AssertionError("排队前玩家改变须拒");}catch(ReflectiveOperationException expected){checks++;}
        for(int problem=1;problem<=5;problem++){
            fake=new Fake();fake.plan=plan(problem);fake.choices=choices(fake.plan);reject(fake);
        }
        System.out.println("DevFurnaceChainSelectionTest: "+checks+" checks passed");
    }
    private static void reject(Fake fake)throws Exception {
        try{DevFurnaceChainSelection.capture(fake);throw new AssertionError("不完整或错误双目标资格须拒");}
        catch(ReflectiveOperationException expected){checks++;}
    }
    private static List<FurnaceSelection> choices(ExecutionPlan plan){
        return Arrays.asList(FurnaceSelection.fromCapturedNode(plan,0),FurnaceSelection.fromCapturedNode(plan,2));
    }
    private static ExecutionPlan plan(int problem){
        String pork=problem==1?"minecraft:wrong":"25:minecraft:cooked_porkchop:0:null";
        long target=problem==2?2:1,yield=problem==3?2:1;
        return ExecutionPlan.compile("fixture-tree",Arrays.asList(
                new ExecutionPlan.Node(0,"native-furnace-pork",pork,target,yield,Collections.singletonMap("18:minecraft:porkchop:0:null",1L),
                        Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true),
                new ExecutionPlan.Node(2,"native-furnace-chicken","24:minecraft:cooked_chicken:0:null",1,1,
                        Collections.singletonMap(problem==4?"18:minecraft:porkchop:0:null":"17:minecraft:chicken:0:null",1L),
                        Collections.<String,Long>emptyMap(),problem==5?Collections.singletonList(0):Collections.<Integer>emptyList(),true)),Arrays.asList(0,2));
    }
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
    private static final class Fake implements DevFurnaceChainSelection.Access {
        Object world=new Object(),player=new Object(),server=new Object(),screen=new Object();long epoch;int problem;
        ExecutionPlan plan=plan(0);List<FurnaceSelection> choices=choices(plan);
        @Override public Object world(){return problem==1?null:world;}
        @Override public Object player(){return player;}
        @Override public Object server(){return server;}
        @Override public Object screen(){return screen;}
        @Override public long epoch(){return epoch;}
        @Override public List<FurnaceSelection> capture(Object ignored){
            if(problem==2){return null;}if(problem==3){return Collections.singletonList(choices.get(0));}
            if(problem==4){return Arrays.asList(choices.get(1),choices.get(0));}
            if(problem==5){return Arrays.asList(choices.get(0),choices(plan(0)).get(1));}
            if(problem==6){world=new Object();}if(problem==7){player=new Object();}
            if(problem==8){server=new Object();}if(problem==9){epoch++;}
            return choices;
        }
    }
}
