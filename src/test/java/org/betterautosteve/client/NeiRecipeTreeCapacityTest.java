package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.awt.Point;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class NeiRecipeTreeCapacityTest {
    private static final Endpoint IN=Endpoint.inventory("world",0,1,64,0,8,1,1);
    private static final Address OUT=new Address("world",0,23,66,26,1);
    private static int checks;
    public static void main(String[] args)throws Exception {
        NeiRecipeTreePickerTest.Fake access=new NeiRecipeTreePickerTest.Fake();
        Object product=new Object();
        access.nodes.add(product);access.recipes.put(product,"A");access.hit=product;access.positions.put(product,new Point(4,4));
        access.fluidIdentity="sulfuricacid";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"A","sulfuricacid",500,9000,Collections.singletonMap("dust",9L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB,false,Collections.emptyMap());
        ExecutionPlan plan=ExecutionPlan.compile("frame",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute small=route(8,8000);
        SerialRoute collected=route(9,8000).withNodes(Arrays.asList(small.nodes.get(0),
                SerialRoute.Node.collection("out",new SerialRoute.CollectionOutput(Collections.singletonList(
                        new SerialRoute.Resource(true,"sulfuricacid",9000)),Collections.emptyList(),Collections.singletonList(OUT)))));
        ChainPreflight.Job task=new ChainPreflight.Job("root",plan,collected,null,null,null);
        check("out".equals(task.problem(0,"容量不足",false,
                org.betterautosteve.task.RecipeCapacityIssue.inspect(plan,collected,0)).nodeId),"合并收货仓不能跳到投料位置");
        try(NeiRecipeTreePicker picker=new NeiRecipeTreePicker(access.screen,plan,access)){
            List<String> hints=draw(picker,access,small,NeiRecipeTreePicker.RED);
            check(picker.frameHint(0).contains("容量不足")&&!picker.frameHint(0).contains("绿框"),"红框提示与状态一致");
            check(hints.size()==4&&hints.get(0).contains("输入")&&hints.get(0).contains("需 9")
                    &&hints.get(0).contains("总容量 8")&&hints.get(0).contains("差 1")&&hints.get(1).contains("(1,64,0) 槽 1"),"物品需求、容量、差额及槽位");
            check(hints.get(2).contains("输出")&&hints.get(2).contains("需 9000")&&hints.get(2).contains("总容量 8000")
                    &&hints.get(2).contains("差 1000 mB")&&hints.get(3).contains("(23,66,26)"),"流体整份而非目标需求");
            check(draw(picker,access,route(9,9000),NeiRecipeTreePicker.GREEN).isEmpty(),"改配后立即清除容量提示");
            check(draw(picker,access,small.withRecipes(new SerialRecipeConfiguration(Collections.emptyList())),
                    NeiRecipeTreePicker.BLUE).isEmpty(),"没有配置时不误报容量");
        }
        try(NeiRecipeTreePicker picker=new NeiRecipeTreePicker(access.screen,plan,access,Collections.singletonMap(0,7))){
            check(draw(picker,access,small,NeiRecipeTreePicker.RED).size()==4
                    &&picker.frameHint(0).contains("缺少编程电路")&&picker.frameHint(0).contains("容量不足"),"缺项与容量提示共存");
        }
        System.out.println("NeiRecipeTreeCapacityTest: "+checks+" checks passed");
    }
    private static List<String> draw(NeiRecipeTreePicker picker,NeiRecipeTreePickerTest.Fake access,SerialRoute route,int color)throws Exception {
        access.colors.clear();picker.draw(route,access.pointer(access.screen),new ConfigurationGraphLayout.Rect(13,54,200,120));
        check(access.hoveredFrame(color),"悬停外框或配方状态框四边颜色不符");
        List<String> hints=new ArrayList<>();picker.capacityHints(picker.hoveredRecipeNodeId(),hints);return hints;
    }
    private static SerialRoute route(int items,int mb){
        Map<String,Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(IN,"dust"),Capacity.item(64,items));
        capacities.put(SerialRecipeConfiguration.fluidKey(OUT,"sulfuricacid"),Capacity.fluid(mb));
        return new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Arrays.asList(
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"dust",9,IN,null),
                new SerialRoute.Node("out",SerialRoute.Kind.FLUID_OUTPUT,"sulfuricacid",9000,null,OUT)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(0,"A",Arrays.asList("in","out"),capacities))));
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
