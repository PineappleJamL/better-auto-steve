package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Collections;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 联机窗口离线检查，只验证分配和回执规则，不伪造服务器应答。 */
public final class RemoteActionsTest {
    private RemoteActionsTest(){ }
    private static Stack stack(String id,int count){return new Stack(id,count,64,64);}
    private static void check(boolean condition){if(!condition){throw new AssertionError();}}
    private static void rejectReturns(List<Stack> before,List<Stack> after,List<Stack> grid,List<Stack> expected){
        try{RemoteActions.craftAdditions(before,after,grid,expected);throw new AssertionError("不守恒的合成结果不能确认");}
        catch(IllegalStateException denied){check(!denied.getMessage().isEmpty());}
    }
    public static void main(String[] args)throws Exception {
        Stack empty=stack(null,0),ore=stack("ore",20),tin=stack("tin",1);
        check(RemoteActions.room(ore,stack("ore",60))==4);
        check(RemoteActions.room(ore,tin)==0);
        check(RemoteActions.room(ore,new Stack(null,0,64,1))==1);
        check(RemoteActions.room(ore,new Stack("ore",1,1,64))==0);
        List<Stack> bag=new ArrayList<>(Arrays.asList(stack("ore",60),empty,tin));
        check(RemoteActions.reserve(bag,ore));
        check(bag.get(0).count==64&&bag.get(1).count==16&&bag.get(2)==tin);
        check(!RemoteActions.reserve(bag,stack("gold",1)));
        Stack bucket=stack("bucket",1),twoBuckets=stack("bucket",2);
        String registry="gregtech:gt.metatool.01";
        String tool=registry.length()+":"+registry+":22:";
        Stack charged=new Stack(tool+"charged",1,1,64),worn=new Stack(tool+"worn",1,1,64);
        Stack electric=charged.withAlternativeReturn(worn);
        check(!RemoteActions.returnSpace(Collections.singletonList(tin),Collections.singletonList(electric)));
        check(RemoteActions.returnSpace(Collections.singletonList(empty),Collections.singletonList(electric)));
        check(!RemoteActions.returnSpace(Collections.singletonList(empty),Arrays.asList(electric,bucket)));
        check(RemoteActions.returnSpace(Collections.singletonList(stack("bucket",62)),Collections.singletonList(twoBuckets)));
        check(!RemoteActions.returnSpace(Collections.singletonList(stack("bucket",62)),Collections.singletonList(stack("bucket",3))));
        check(!RemoteActions.returnSpace(Arrays.asList(new Stack("bucket",16,16,64),new Stack(null,0,64,1)),
                Collections.singletonList(new Stack("bucket",2,16,64))));
        List<Stack> partial=new ArrayList<>(Arrays.asList(stack("ore",62),stack("ore",61),stack("bucket",63)));
        check(RemoteActions.reserve(partial,stack("ore",4)));
        check(partial.get(0).count==64&&partial.get(1).count==63);
        check(RemoteActions.returnSpace(partial,Collections.singletonList(bucket)));
        check(!RemoteActions.returnSpace(partial,Collections.singletonList(twoBuckets)));
        check(!RemoteActions.returnSpace(partial,Collections.singletonList(electric)));
        List<Stack> loaded=new ArrayList<>(Collections.nCopies(36,stack("filler",64)));
        loaded.set(1,stack("water",1));loaded.set(2,stack("flour",2));
        List<Integer> cells=Arrays.asList(1,2,-1,-1,-1,-1,-1,-1,-1);
        check(!RemoteActions.windowSpace(loaded,cells,"dough",2,Collections.singletonList(bucket)));
        loaded.set(3,stack("bucket",63));
        check(RemoteActions.windowSpace(loaded,cells,"dough",2,Collections.singletonList(bucket)));
        check(!RemoteActions.windowSpace(loaded,cells,"dough",2,Collections.singletonList(electric)));
        loaded.set(4,new Stack("dough",14,16,64));
        check(RemoteActions.windowSpace(loaded,cells,"dough",2,Collections.singletonList(electric)));
        check(!RemoteActions.windowSpace(loaded,cells,"dough",3,Collections.singletonList(electric)));
        check(loaded.get(1).count==1&&loaded.get(3).count==63&&loaded.get(4).count==14);
        List<Stack> original=Arrays.asList(ore,tin,empty);
        List<Stack> returned=Arrays.asList(ore,tin,bucket);
        List<Stack> buckets=Arrays.asList(bucket,bucket);
        check(RemoteActions.craftAdditions(original,returned,Arrays.asList(bucket,empty),buckets).size()==2);
        rejectReturns(original,returned,Collections.singletonList(empty),buckets);
        rejectReturns(original,returned,Collections.singletonList(bucket),Collections.singletonList(bucket));
        rejectReturns(original,Arrays.asList(ore,tin,twoBuckets),Collections.emptyList(),Collections.singletonList(bucket));
        rejectReturns(original,Arrays.asList(stack("ore",19),tin,twoBuckets),Collections.emptyList(),buckets);
        rejectReturns(original,Arrays.asList(ore,stack("wrong",1),twoBuckets),Collections.emptyList(),buckets);
        rejectReturns(original,returned,Collections.singletonList(tin),Collections.singletonList(bucket));
        rejectReturns(original,returned,Collections.emptyList(),Collections.emptyList());
        List<Stack> expected=Arrays.asList(bucket,electric);
        RemoteActions.checkFixedReturns(expected,Collections.singletonMap("bucket",1L));
        RemoteActions.checkFixedReturns(buckets,Collections.singletonMap("bucket",2L));
        RemoteActions.checkFixedReturns(Collections.singletonList(bucket),Collections.emptyMap());
        RemoteActions.checkFixedReturns(buckets,Collections.singletonMap("bucket",1L));
        for(List<Stack> invalid:Arrays.asList(Collections.singletonList(electric),
                Collections.singletonList(charged.withAlternativeReturn(bucket)))){
            try{
                RemoteActions.checkFixedReturns(invalid,Collections.singletonMap("bucket",1L));
                throw new AssertionError("固定返还物数量必须在点击前确定");
            }catch(IllegalStateException denied){check(!denied.getMessage().isEmpty());}
        }
        List<Stack> actual=RemoteActions.craftAdditions(original,returned,Collections.singletonList(worn),expected);
        check(actual.size()==2);
        rejectReturns(original,returned,Collections.singletonList(charged),actual);
        List<Stack> collected=new ArrayList<>(actual);
        collected.add(bucket);
        RemoteActions.craftAdditions(original,Arrays.asList(ore,tin,twoBuckets),Collections.singletonList(worn),collected);
        rejectReturns(original,returned,Collections.singletonList(worn),collected);
        rejectReturns(original,returned,Collections.singletonList(new Stack(tool+"other",1,1,64)),expected);
        rejectReturns(original,returned,Collections.singletonList(stack(worn.item,1)),expected);
        rejectReturns(original,returned,Arrays.asList(worn,charged),expected);
        rejectReturns(original,returned,Collections.emptyList(),expected);
        check(RemoteActions.craftAdditions(original,returned,Collections.emptyList(),
                Arrays.asList(bucket,charged.withAlternativeReturn(empty))).size()==1);
        check(RemoteActions.craftAdditions(original,Arrays.asList(ore,tin,twoBuckets),
                Collections.emptyList(),buckets).size()==1);
        check(RemoteActions.matches(empty,"ore",0));
        check(!RemoteActions.matches(tin,"ore",1));
        check(!RemoteActions.matches(ore,"ore",19));
        check(RemoteActions.matches(ore,"ore",20));
        RemoteOp prior=new RemoteOp(RemoteOp.Kind.RETURN,
                org.betterautosteve.task.TaskConfiguration.Endpoint.inventory("w",0,0,64,0,27,0,-1),null,"ore",19,null);
        check(RemoteActions.returnMatches(prior,ore));
        prior.inputCleanup=true;
        check(!RemoteActions.returnMatches(prior,ore)&&RemoteActions.returnMatches(prior,stack("ore",19)));
        check(RemoteGt.nextCircuit(-1,0)==1&&RemoteGt.nextCircuit(-1,1)==24);
        check(RemoteGt.nextCircuit(1,1)==-1&&RemoteGt.nextCircuit(24,0)==-1);
        for(int i=-1;i<=24;i++){
            if(i==0){continue;}
            for(int target=0;target<=24;target++){
                int current=i,steps=0;
                while(current!=(target==0?-1:target)){
                    current=RemoteGt.nextCircuit(current,RemoteGt.direction(current,target));
                    check(++steps<=12);
                }
            }
        }
        for(RemoteOp.Kind kind:RemoteOp.Kind.values()){
            if(kind==RemoteOp.Kind.CIRCUIT||kind==RemoteOp.Kind.CRAFT||kind==RemoteOp.Kind.INSTALL||kind==RemoteOp.Kind.RETURN){continue;}
            boolean fluid=kind.name().startsWith("FLUID");
            RemoteOp op=new RemoteOp(kind,fluid||kind==RemoteOp.Kind.BAG?null:
                    org.betterautosteve.task.TaskConfiguration.Endpoint.inventory("w",0,0,64,0,27,0,-1),
                    fluid?new org.betterautosteve.inventory.GenericFluidPort.Address("w",0,0,64,0,1):null,"ore",1,null);
            try{new RemoteActions(null).poll(op);throw new AssertionError("普通物流不得降级到窗口");}
            catch(IllegalStateException blocked){check(blocked.getMessage().contains("服务器"));}
        }
        System.out.println("RemoteActionsTest OK");
    }
}
