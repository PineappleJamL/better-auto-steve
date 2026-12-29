package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 反例沿用高炉每份 32 件、切割每份返还 4 件的数量关系。 */
public final class SerialRecipeDependencyTest {
    private final List<ExecutionPlan.Node> recipes=new ArrayList<>();
    private final List<SerialRoute.Node> nodes=new ArrayList<>();
    private final List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
    private final List<Integer> roots=new ArrayList<>();
    private ExecutionPlan plan;
    private SerialRoute route;

    public static void main(String[] args)throws Exception {
        SerialRecipeDependencyTest test=new SerialRecipeDependencyTest();
        test.add("furnace",2,"ingot","dust",32,null,0,false);
        test.add("cut",2,"plate","ingot",1,"dust",4,true,0);
        test.compile();
        SerialRecipePlan.Result start=test.run(stock("dust",60));
        if(!start.runs.equals(stockRuns(1,1))||start.batches.get(0).nodes.get(0).amount!=32
                ||!start.continuation.equals(Collections.singletonList(stockRuns(1,1)))){
            throw new AssertionError("60 件须先加工一份，再用实收的返还物继续 "+start.runs);
        }
        start.verifyBatches(test.plan,test.route,id->{throw new AssertionError("固定配方不借用逐槽候选");});
        SerialRecipePlan.Result after=test.run(stock("dust",32,"plate",1));
        if(!after.runs.equals(stockRuns(1,1))){throw new AssertionError("按实际收货重算剩余一份");}
        if(!test.run(stock("dust",64)).runs.equals(stockRuns(2,2))){throw new AssertionError("足量不拆批");}
        SerialRecipePlan.Result shortage=test.run(stock("dust",55));
        if(shortage.missing.isEmpty()||shortage.missing.get(0).amount!=1){
            throw new AssertionError("已知总量缺口优先");
        }
        SerialRecipePlan.Result preview=SerialRecipePlan.preflight(test.plan,test.route,stock("dust",56),Collections.emptyMap());
        if(preview.dependencyFailure==null||preview.dependencyFailure.recipeId!=0||preview.dependencyFailure.required!=32
                ||preview.dependencyFailure.available!=28||!"dust".equals(preview.dependencyFailure.identity)){
            throw new AssertionError("返还 4 件后仍只有 28 件，不应准许首批后卡在第二批");
        }
        try{test.run(stock("dust",56));throw new AssertionError("后续依赖不成立时不能派发首批");}
        catch(SerialRecipePlan.DependencyFailure expected){
            if(expected.searchLimited){throw new AssertionError("应有确定的阻塞步骤");}
        }
        test=new SerialRecipeDependencyTest();
        test.add("priority",1,"extra","dust",4,null,0,true);
        test.add("blocked",2,"plate","powder",1,"dust",2,true);
        test.add("recovery",1,"ingot","dust",32,"powder",2,true);
        test.compile();
        if(!new ArrayList<>(test.run(stock("dust",32)).runs.keySet()).equals(Arrays.asList(2,1,0))){
            throw new AssertionError("诊断首个配方时不能清除第二条争用，必须推迟消耗 4 件的配方");
        }
        test=new SerialRecipeDependencyTest();
        test.add("all",1,"extra","dust",3,null,0,true);
        test.add("cycle",2,"plate","dust",3,"dust",3,true);
        test.compile();
        if(!test.run(stock("dust",3)).runs.equals(Collections.singletonMap(1,1L))){
            throw new AssertionError("优先分批返还 3 件，完成两批后才能派发优先级较低的整批");
        }
        new SerialRecipeDependencyTest().liquidLoop();
        System.out.println("SerialRecipeDependencyTest passed");
    }

    private void liquidLoop()throws Exception {
        recipes.add(new ExecutionPlan.Node(0,"acid","acid",12000,1000,Collections.emptyMap(),Collections.emptyMap(),
                stock("gas",1000,"other",1000),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB));
        recipes.add(new ExecutionPlan.Node(1,"reaction","product",4000,1000,stock("iron",1),Collections.emptyMap(),
                stock("acid",3000),Collections.singletonList(0),true,ExecutionPlan.OutputKind.FLUID_MB));
        roots.add(1);
        Map<String,Capacity> limits=new LinkedHashMap<>();
        List<String> ids=new ArrayList<>();
        fluid(0,"gas",1000,true,ids,limits);
        fluid(0,"other",1000,true,ids,limits);
        fluid(0,"acid",1000,false,ids,limits);
        groups.add(new SerialRecipeConfiguration.Group(0,"acid",ids,limits,Collections.emptyMap(),stock("acid",1000)));
        ids=new ArrayList<>();limits=new LinkedHashMap<>();
        addSlot(1,"iron",1,true,ids,limits);
        fluid(1,"acid",3000,true,ids,limits);
        fluid(1,"product",1000,false,ids,limits);
        fluid(1,"gas",3000,false,ids,limits);
        groups.add(new SerialRecipeConfiguration.Group(1,"reaction",ids,limits,Collections.emptyMap(),stock("product",1000,"gas",3000)));
        compile();
        Map<String,Long> fluids=stock("gas",3000,"other",12000);
        SerialRecipePlan.Result preview=SerialRecipePlan.preflight(plan,route,stock("iron",4),fluids);
        if(preview.dependencyFailure!=null||!preview.runs.equals(stockRuns(12,4))||!preview.continuation.isEmpty()
                ||!preview.batches.isEmpty()||preview.committedFluids.get("gas")!=3000){
            throw new AssertionError("预检仅占用实际的 3000 mB，保留整树用量，不派发任何批次");
        }
        SerialRecipePlan.Result execution=SerialRecipePlan.calculate(plan,route,stock("iron",4),fluids);
        if(!execution.runs.equals(stockRuns(3,1))||!execution.continuation.equals(Collections.nCopies(3,stockRuns(3,1)))){
            throw new AssertionError("每段三份制酸再做一份返还反应 "+execution.runs+" "+execution.continuation);
        }
        execution.verifyBatches(plan,route,id->{throw new AssertionError("流体循环为确定性配方");});
        for(Map<Integer,Long> segment:execution.continuation){
            if(!new ArrayList<>(segment.keySet()).equals(Arrays.asList(0,1))){throw new AssertionError("段内顺序改变");}
        }
        for(int gas:new int[]{0,999,1000,2000,2999}){
            Map<String,Long> inadequate=stock("gas",gas,"other",12000);
            SerialRecipePlan.Result blocked=SerialRecipePlan.preflight(plan,route,stock("iron",3),inadequate);
            SerialRecipePlan.DependencyFailure failure=blocked.dependencyFailure;
            if(failure==null||failure.recipeId!=0||!failure.fluid||!"gas".equals(failure.identity)
                    ||failure.required!=1000||failure.available!=gas%1000||failure.searchLimited
                    ||blocked.missing.size()!=1||!"iron".equals(blocked.missing.get(0).identity)
                    ||blocked.missing.get(0).amount!=1||blocked.committedItems.get("iron")!=3){
                throw new AssertionError("独立外部缺口不能掩盖循环首批或计入实物 "+gas+" "+failure);
            }
            try{SerialRecipePlan.calculate(plan,route,stock("iron",4),inadequate);throw new AssertionError("无批次可发");}
            catch(SerialRecipePlan.DependencyFailure expected){
                if(expected.required!=1000||expected.available!=gas%1000){throw new AssertionError("执行与预检不一致");}
            }
        }
        SerialRecipePlan.Result partial=SerialRecipePlan.calculate(plan,route,stock("iron",4),stock("gas",1000,"other",12000,"acid",2000));
        if(!partial.runs.equals(stockRuns(1,1))){throw new AssertionError("已有 2000 mB 酸时第一段只做一份酸");}
    }

    private void fluid(int recipe,String name,long amount,boolean input,List<String> ids,Map<String,Capacity> limits){
        Address address=new Address("world",0,recipe,4,2+ids.size(),1);
        String id="r"+recipe+"-"+ids.size();
        ids.add(id);
        nodes.add(new SerialRoute.Node(id,input?SerialRoute.Kind.FLUID_INPUT:SerialRoute.Kind.FLUID_OUTPUT,name,amount,null,address));
        limits.put(SerialRecipeConfiguration.fluidKey(address,name),Capacity.fluid(16000));
    }
    private static Map<Integer,Long> stockRuns(long smelt,long cut){
        Map<Integer,Long> result=new LinkedHashMap<>();result.put(0,smelt);result.put(1,cut);return result;
    }
    private static Map<String,Long> stock(Object... pairs){
        Map<String,Long> map=new LinkedHashMap<>();
        for(int i=0;i<pairs.length;i+=2){map.put((String)pairs[i],((Number)pairs[i+1]).longValue());}
        return map;
    }
    private void add(String name,long target,String product,String input,long count,String returned,long amount,
            boolean root,Integer... dependencies){
        int id=recipes.size();
        recipes.add(new ExecutionPlan.Node(id,name,product,target,1,stock(input,count),Collections.emptyMap(),
                Arrays.asList(dependencies),true));
        if(root){roots.add(id);}
        Map<String,Capacity> limits=new LinkedHashMap<>();
        List<String> ids=new ArrayList<>();
        Map<String,Long> outputs=stock(product,1);
        if(returned!=null){outputs.put(returned,amount);}
        addSlot(id,input,count,true,ids,limits);
        outputs.forEach((item,units)->addSlot(id,item,units,false,ids,limits));
        groups.add(new SerialRecipeConfiguration.Group(id,name,ids,limits,outputs,Collections.emptyMap()));
    }
    private void addSlot(int recipe,String item,long count,boolean input,List<String> ids,Map<String,Capacity> limits){
        Endpoint position=Endpoint.inventory("world",0,recipe,4,1,4,ids.size(),1);
        String id="r"+recipe+"-"+ids.size();
        ids.add(id);
        nodes.add(new SerialRoute.Node(id,input?SerialRoute.Kind.ITEM_INPUT:SerialRoute.Kind.ITEM_OUTPUT,item,count,position,null));
        limits.put(SerialRecipeConfiguration.itemKey(position,item),Capacity.item(64,64));
    }
    private void compile(){
        plan=ExecutionPlan.compile("seed",recipes,roots);
        route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,nodes)
                .withRecipes(new SerialRecipeConfiguration(groups));
    }
    private SerialRecipePlan.Result run(Map<String,Long> items){
        return SerialRecipePlan.calculate(plan,route,items,Collections.emptyMap());
    }
}
