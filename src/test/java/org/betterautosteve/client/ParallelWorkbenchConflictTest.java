package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 并行调度必须识别工作台真实可以用的格内材料，包括已经磨损的同类工具。 */
public final class ParallelWorkbenchConflictTest {
    private static final String BLADE="17:ggfab:gt.ggfab.d1:7:null";
    private static final String SAW="23:gregtech:gt.metatool.01:10:compound{wear=i0;}";
    private static final String WORN="23:gregtech:gt.metatool.01:10:compound{wear=i100;}";
    private static final String OTHER="23:gregtech:gt.metatool.01:12:compound{wear=i100;}";

    private static ExecutionPlan.Node node(int id,String input,String output){
        return new ExecutionPlan.Node(id,"recipe"+id,output,1,1,Collections.singletonMap(input,1L),
                Collections.emptyMap(),Collections.emptyList(),true);
    }
    private static ParallelLinks.Materials material(String input,String output){
        return new ParallelLinks.Materials(Collections.singletonList(node(1,input,output)));
    }
    public static void main(String[] args)throws Exception {
        ExecutionPlan.Node craft=node(0,BLADE,"plank");
        ExecutionPlan plan=ExecutionPlan.compile("saw",Collections.singletonList(craft),Collections.singletonList(0));
        List<String> grid=new ArrayList<>(Collections.nCopies(9,null));
        grid.set(0,BLADE);
        List<Set<String>> candidates=new ArrayList<>(Collections.nCopies(9,null));
        candidates.set(0,new LinkedHashSet<>(Arrays.asList(BLADE,SAW)));
        WorkbenchSelection selection=WorkbenchSelection.select(craft,grid,Collections.singletonList(
                new WorkbenchSelection.Material(BLADE,Collections.singletonList(BLADE),BLADE)),candidates);
        if(!WorkbenchTransaction.matchesIngredient(selection.candidates.get(0),WORN)){
            throw new AssertionError("实际格未接受同类耐久锯");
        }
        Endpoint table=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,
                Collections.singletonList(SerialRoute.Node.craft("craft",0,1,table))).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                        0,craft.recipeKey,Collections.singletonList("craft"),Collections.emptyMap()))));
        SerialRouteWorldPort port=new SerialRouteWorldPort(new SerialRouteWorldPortTest.FakeAccess(),()->0,
                route,plan,"episode",null,null,Collections.singletonList(selection));
        List<String> errors=new ArrayList<>();
        ExecutionPlan order=ExecutionPlan.compile("order",Arrays.asList(craft,node(1,WORN,"scrap"),node(2,OTHER,"iron")),Arrays.asList(0,1,2));
        SerialRouteWorldPort ordering=new SerialRouteWorldPort(new SerialRouteWorldPortTest.FakeAccess(),()->0,
                route,order,"episode",null,null,Collections.singletonList(selection));
        ParallelLinks.Materials earlier=new ParallelLinks.Materials();
        earlier.add(ordering,0);
        if(ordering.readyBefore(1,Collections.singleton(0),earlier)){errors.add("满包时不能提前消耗工作台可用的磨损锯");}
        if(!ordering.readyBefore(2,Collections.singleton(0),earlier)){errors.add("不相关工具可以提前消费");}
        for(int id:new int[]{0,-1}){
            ParallelLinks.Materials bench=new ParallelLinks.Materials();
            bench.add(port,id);
            ParallelLinks.Materials combined=new ParallelLinks.Materials();
            combined.include(bench);
            for(String item:Arrays.asList(SAW,WORN)){
                ParallelLinks.Materials source=material("steel",item),consumer=material(item,"scrap");
                if(source.independent(combined)||combined.independent(source)){errors.add(id+" 漏判产出 "+item);}
                if(consumer.independent(combined)||combined.independent(consumer)){errors.add(id+" 漏判工具占用 "+item);}
            }
            if(!combined.separate(material(OTHER,"iron"))){errors.add(id+" 错拦不同工具");}
            if(!combined.independent(material(BLADE,"iron"))){errors.add(id+" 错拦同树已分配一次性锯");}
            if(combined.separate(material(BLADE,"iron"))){errors.add(id+" 跨树共享一次性锯");}
        }
        if(!material(SAW,"foo").separate(material(WORN,"bar"))){errors.add("两个精确身份不应仅因同类互斥");}
        if(!errors.isEmpty()){throw new AssertionError(errors);}
        System.out.println("ParallelWorkbenchConflictTest passed");
    }
}
