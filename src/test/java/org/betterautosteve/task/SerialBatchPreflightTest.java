package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 逐槽分配和普通配方混合时，首批投料前只核对本轮实际要做的配方。 */
public final class SerialBatchPreflightTest {
    private SerialBatchPreflightTest() { }
    public static void main(String[] args)throws Exception{
        checkPlan(false,true,true,true,"product",0,false);
        checkPlan(true,false,true,true,"raw",1,true);
        checkPlan(true,true,false,true,"base",0,true);
        checkPlan(true,false,false,false,null,-1,false);
        checkPlan(true,true,true,true,null,-1,false);
        System.out.println("SerialBatchPreflightTest: 7 checks passed");
    }

    private static void checkPlan(boolean outputCapacity,boolean rawCapacity,boolean alternativeCapacity,
            boolean needProducer,String expected,int expectedRecipe,boolean input)throws Exception{
        Endpoint source=endpoint(0),middle=endpoint(1),target=endpoint(2),output=endpoint(3);
        ExecutionPlan.Node consumer=new ExecutionPlan.Node(0,"consumer","product",2,1,
                Collections.singletonMap("base",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(1),true);
        ExecutionPlan.Node producer=new ExecutionPlan.Node(1,"producer","B",1,1,
                Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("preflight",Arrays.asList(consumer,producer),Collections.singletonList(0));
        List<SerialRoute.Node> nodes=Arrays.asList(
                new SerialRoute.Node("source",SerialRoute.Kind.ITEM_INPUT,"raw",1,source,null),
                new SerialRoute.Node("middle",SerialRoute.Kind.ITEM_OUTPUT,"B",1,middle,null),
                new SerialRoute.Node("target",SerialRoute.Kind.ITEM_INPUT,"base",1,target,null),
                new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"product",1,output,null));
        SerialRecipeConfiguration.Capacity capacity=SerialRecipeConfiguration.Capacity.item(64,64);
        Map<String,SerialRecipeConfiguration.Capacity> upstream=new LinkedHashMap<>(),downstream=new LinkedHashMap<>();
        if(rawCapacity){upstream.put(SerialRecipeConfiguration.itemKey(source,"raw"),capacity);}
        upstream.put(SerialRecipeConfiguration.itemKey(middle,"B"),capacity);
        downstream.put(SerialRecipeConfiguration.itemKey(target,"base"),capacity);
        downstream.put(SerialRecipeConfiguration.alternativeItemKey(target,"base","A"),capacity);
        if(alternativeCapacity){downstream.put(SerialRecipeConfiguration.alternativeItemKey(target,"base","B"),capacity);}
        if(outputCapacity){downstream.put(SerialRecipeConfiguration.itemKey(output,"product"),capacity);}
        SerialRecipeConfiguration.Group first=new SerialRecipeConfiguration.Group(1,"producer",Arrays.asList("source","middle"),
                upstream,Collections.singletonMap("B",1L),Collections.emptyMap());
        SerialRecipeConfiguration.Group last=new SerialRecipeConfiguration.Group(0,"consumer",Arrays.asList("target","output"),
                downstream,Collections.singletonMap("product",1L),Collections.emptyMap());
        SerialRecipeConfiguration.SlotCandidates slot=new SerialRecipeConfiguration.SlotCandidates(0,"target",true,false,target,null,
                Arrays.asList(new SerialRecipeConfiguration.Candidate(false,"A",1,"PLAYER",true),
                        new SerialRecipeConfiguration.Candidate(false,"B",1,"UPSTREAM",true)));
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,nodes).withRecipes(
                new SerialRecipeConfiguration(Arrays.asList(first,last),Collections.singletonList(slot)));
        Map<String,Long> stock=new LinkedHashMap<>();
        stock.put("A",needProducer?1L:2L);stock.put("raw",1L);
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,route,stock,Collections.emptyMap());
        if(!result.missing.isEmpty()||result.runs.containsKey(1)!=needProducer||result.slotInputAllocations.isEmpty()){
            throw new AssertionError("试算必须保留逐槽分配并按库存决定上游需求 "+result.runs);
        }
        try{
            result.verifyBatches(plan,route,id->id==0?Collections.singletonMap("target","A"):null);
            if(expected!=null){throw new AssertionError("未在首次投料前阻止缺容量的 "+expected);}
        }catch(SerialRouteRun.NodeFailure failure){
            if(expectedRecipe!=failure.recipeNodeId||!failure.identity.equals(expected)||failure.input!=input){throw failure;}
        }
        if(!needProducer){
            SerialRecipePlan.Result satisfied=SerialRecipePlan.calculate(plan,route,Collections.singletonMap("product",2L),Collections.emptyMap());
            if(!satisfied.runs.isEmpty()){throw new AssertionError("目标现货足够时不应产生执行批次");}
            satisfied.verifyBatches(plan,route,id->{throw new AssertionError("无须核对已满足目标的旧配置");});
            SerialRecipePlan.Result missing=SerialRecipePlan.calculate(plan,route,Collections.emptyMap(),Collections.emptyMap());
            if(missing.missing.isEmpty()){throw new AssertionError("应先报告缺料");}
            missing.verifyBatches(plan,route,id->{throw new AssertionError("不能以批次错误覆盖缺料");});
        }
    }

    private static Endpoint endpoint(int slot){return Endpoint.inventory("world",0,1,4,0,8,slot,1);}
}
