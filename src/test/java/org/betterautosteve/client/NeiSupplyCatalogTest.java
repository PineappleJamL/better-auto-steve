package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public final class NeiSupplyCatalogTest {
    private static final String WATER="5:water:null";
    private static final String HYDROGEN="8:hydrogen:null";
    private static final String CIRCUIT="17:modulator:circuit:0:compound{4:mode=i1;}";

    public static void main(String[] args){
        ExecutionPlan plan=ExecutionPlan.compile("saved",Arrays.asList(
                node(0,WATER,1000,1000,ExecutionPlan.OutputKind.FLUID_MB,Collections.<Integer>emptyList()),
                node(1,HYDROGEN,1000,1000,ExecutionPlan.OutputKind.FLUID_MB,Collections.singletonList(0)),
                node(2,CIRCUIT,1,1,ExecutionPlan.OutputKind.ITEM_COUNT,Collections.<Integer>emptyList())),
                Arrays.asList(1,2));
        check(NeiSupplyCatalog.matchingRoot(plan,HYDROGEN,true),"氢气是最终流体产物");
        check(!NeiSupplyCatalog.matchingRoot(plan,WATER,true),"只用作中间步骤的水不是检索候选");
        check(!NeiSupplyCatalog.matchingRoot(plan,HYDROGEN,false),"mB 不能混作物品件数");
        check(NeiSupplyCatalog.matchingRoot(plan,CIRCUIT,false),"完整标签匹配物品产物");
        check(!NeiSupplyCatalog.matchingRoot(plan,CIRCUIT.replace("i1","i2"),false),"同物品的另一标签不能替代");
        java.util.Set<String> targets=new java.util.HashSet<>(Arrays.asList(CIRCUIT,WATER));
        NeiSupplyCatalog.OutputFilter filter=new NeiSupplyCatalog.OutputFilter(targets);
        targets.clear();
        check(filter.matches(plan),"一次检索同时匹配物品和流体，并冻结查询参数");
        check(!new NeiSupplyCatalog.OutputFilter(Collections.singleton(WATER)).matches(plan),
                "中间步骤不能充当可链接的最终产物");
        ExecutionPlan water=ExecutionPlan.compile("water",Collections.singletonList(
                node(0,WATER,1000,1000,ExecutionPlan.OutputKind.FLUID_MB,Collections.emptyList())),Collections.singletonList(0));
        check(filter.matches(water),"同一批次能匹配独立流体任务");
        ExecutionPlan wrongUnit=ExecutionPlan.compile("wrong-unit",Collections.singletonList(
                node(0,WATER,1,1,ExecutionPlan.OutputKind.ITEM_COUNT,Collections.emptyList())),Collections.singletonList(0));
        check(!filter.matches(wrongUnit),"同名但计量单位不一致时不能进入候选");
        ExecutionPlan idle=ExecutionPlan.compile("idle",Collections.singletonList(
                node(0,CIRCUIT,0,1,ExecutionPlan.OutputKind.ITEM_COUNT,Collections.emptyList())),Collections.singletonList(0));
        check(!filter.matches(idle),"零目标产物不能自动派发");
        List<String> partial=new java.util.ArrayList<>(Arrays.asList(CIRCUIT,WATER));
        check(NeiSupplyCatalog.takeBatch(partial,false)==null&&partial.size()==2,
                "扫描未结束时不足一批的候选保留在当前会话");
        check(Arrays.asList(CIRCUIT,WATER).equals(NeiSupplyCatalog.takeBatch(partial,true))&&partial.isEmpty(),
                "末批不足八棵树时仍应先交文件线程核对");
        check(NeiSupplyCatalog.takeBatch(partial,true)==null,"核对后不能重复提交末批");
        // 模拟本版 NEI 在多个组混排时以原绝对位置构造 createChainItems 的 HashMap。
        java.util.Map<Integer,String> absolute=new java.util.HashMap<>();
        for(int i=0;i<1000;i++){absolute.put(i*15+(i%3),"bookmark-"+i);}
        List<String> compact=NeiSupplyCatalog.compactChainRows(absolute);
        java.util.Map<Integer,String> nativeChain=new java.util.HashMap<>();
        for(int i=0;i<compact.size();i++){nativeChain.put(i,compact.get(i));}
        check(new java.util.ArrayList<>(absolute.values()).equals(new java.util.ArrayList<>(nativeChain.values()))
                &&compact.size()==1000,"组内紧凑页保留原绝对位置在原生链中的枚举顺序");
        System.out.println("NeiSupplyCatalogTest: 14 checks passed");
    }

    private static ExecutionPlan.Node node(int id,String identity,long target,long perRun,ExecutionPlan.OutputKind kind,List<Integer> parents){
        Map<String,Long> empty=Collections.emptyMap();
        return new ExecutionPlan.Node(id,"recipe-"+id,identity,target,perRun,empty,empty,empty,parents,true,kind);
    }

    private static void check(boolean passed,String reason){if(!passed){throw new AssertionError(reason);}}
}
