package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime.Slot;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 同一份试算对照原顺序和就近顺序，检查同机异槽、异面、重复绑定及已满足的目标。 */
public final class CatalystVisitOrderTest {
    private CatalystVisitOrderTest(){}
    public static void main(String[] args)throws Exception{
        List<ExecutionPlan.Node> recipes=new ArrayList<>();
        List<SerialRoute.Node> nodes=new ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        List<CatalystRouteBindings.Binding> bindings=new ArrayList<>();
        int[] positions={20,4,20,20,20,2};
        for(int i=0;i<positions.length;i++){
            String mold="mold"+i,output="made"+i,key="press"+i;
            int side=i==4?2:1;
            Endpoint slot=Endpoint.inventory("world",0,positions[i],4,0,4,i==2?1:0,side);
            Endpoint input=slot.inventorySlot(4,2,side),out=slot.inventorySlot(4,3,side);
            recipes.add(new ExecutionPlan.Node(i,key,output,1,1,Collections.singletonMap("raw",1L),
                    Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                    ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.singletonMap(mold,1L)));
            Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
            limits.put(SerialRecipeConfiguration.itemKey(input,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
            limits.put(SerialRecipeConfiguration.itemKey(out,output),SerialRecipeConfiguration.Capacity.item(64,64));
            groups.add(new SerialRecipeConfiguration.Group(i,key,Arrays.asList("setup"+i,"in"+i,"out"+i),limits));
            nodes.add(new SerialRoute.Node("setup"+i,SerialRoute.Kind.BIND_CATALYST,null,0,null,null));
            nodes.add(new SerialRoute.Node("in"+i,SerialRoute.Kind.ITEM_INPUT,"raw",1,input,null));
            nodes.add(new SerialRoute.Node("out"+i,SerialRoute.Kind.ITEM_OUTPUT,output,1,out,null));
            bindings.add(CatalystRouteBindings.Binding.forSlots(i,key,Collections.singletonMap(mold,slot),"setup"+i));
        }
        ExecutionPlan plan=ExecutionPlan.compile("molds",recipes,Arrays.asList(0,1,2,3,4,5));
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000058",0,nodes)
                .withRecipes(new SerialRecipeConfiguration(groups)).withCatalystBindings(bindings);
        ChainPreflight.Job job=new ChainPreflight.Job("test",plan,route,null,null,null);
        Map<String,Long> inventory=Collections.singletonMap("made5",1L);
        SerialRecipePlan.Result result=SerialRecipePlan.preflight(plan,route,inventory,Collections.emptyMap());
        List<String> original=inspect(job,result,inventory,null);
        List<String> sorted=inspect(job,result,inventory,Endpoint.inventory("world",0,0,4,0,1,0,1));
        if(!original.equals(Arrays.asList("20/0/1","4/0/1","20/1/1","20/0/2"))
                ||!sorted.equals(Arrays.asList("4/0/1","20/0/1","20/1/1","20/0/2"))){
            throw new AssertionError("催化剂预检行走顺序 "+original+" -> "+sorted);
        }
        System.out.println("CatalystVisitOrderTest passed: "+original+" -> "+sorted);
    }
    private static List<String> inspect(ChainPreflight.Job job,SerialRecipePlan.Result result,
            Map<String,Long> inventory,Endpoint origin)throws Exception{
        CatalystPreflight scan=new CatalystPreflight(SerialRecipeConfiguration.catalystStages(job.plan,job.route),result,inventory);
        scan.orderFrom(origin);
        ChainStock stock=new ChainStock();
        List<String> reads=new ArrayList<>();
        Endpoint point;
        while((point=scan.next(id->false))!=null){
            if(scan.next(id->false)!=point){throw new AssertionError("行走期间不可跳过未确认槽");}
            reads.add(point.x+"/"+point.slot+"/"+point.side);
            if(point.side==2){
                if(!scan.skip(new IllegalStateException("该面不可访问"))){throw new AssertionError("未记录访问失败");}
            }else{scan.read(new Slot(point,null,0,64,64),stock,null);}
        }
        List<ChainPreflight.Need> needs=new ArrayList<>();
        List<ChainReport.Problem> problems=new ArrayList<>();
        scan.report(job,needs,problems);
        if(problems.size()!=1||problems.get(0).recipeId!=4||!problems.get(0).reason.contains("该面不可访问")){
            throw new AssertionError("同槽不同面应独立核对并报告访问失败");
        }
        List<String> missing=new ArrayList<>();
        for(ChainPreflight.Need need:needs){missing.add(need.row.identity);}
        if(!missing.equals(Arrays.asList("mold0","mold1","mold2","mold3"))){
            throw new AssertionError("催化剂缺料清单应保持原配方顺序 "+missing);
        }
        return reads;
    }
}
