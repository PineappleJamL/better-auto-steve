package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings.Binding;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.awt.Point;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class NeiRecipeTreeMissingSetupTest {
    private static final Endpoint INPUT=Endpoint.inventory("world",0,1,64,0,8,1,1);
    private static final SerialRoute.Node IN=new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"raw",1,INPUT,null);
    private static final SerialRoute.Node OUT=new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"same",1,INPUT.inventorySlot(8,2,1),null);
    private static final SerialRoute.Node SETUP=new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
    private static final ConfigurationGraphLayout.Rect VIEW=new ConfigurationGraphLayout.Rect(13,54,200,120);
    private static int checks;

    public static void main(String[] args)throws Exception {
        NeiRecipeTreePickerTest.Fake access=new NeiRecipeTreePickerTest.Fake();
        Object product=new Object();
        access.nodes.add(product);access.recipes.put(product,"A");access.hit=product;access.positions.put(product,new Point(4,4));
        Map<String,Long> catalysts=new LinkedHashMap<>();catalysts.put("die",1L);catalysts.put("lens",1L);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"A","same",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,catalysts);
        ExecutionPlan plan=ExecutionPlan.compile("frame",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,Endpoint> slots=new LinkedHashMap<>();
        slots.put("die",INPUT.inventorySlot(8,3,1));slots.put("lens",INPUT.inventorySlot(8,4,1));
        Binding complete=Binding.forSlots(0,"A",slots,SETUP.id);
        SerialRoute configured=route(SETUP,IN,OUT).withCatalystBindings(Collections.singletonList(complete));
        try(NeiRecipeTreePicker picker=new NeiRecipeTreePicker(access.screen,plan,access)){
            frame(picker,access,route(IN),NeiRecipeTreePicker.RED,"缺少催化剂绑定");
            frame(picker,access,configured,NeiRecipeTreePicker.GREEN,"绿框");
            frame(picker,access,route(IN,OUT).withCatalystBindings(Collections.singletonList(complete)),
                    NeiRecipeTreePicker.RED,"缺少催化剂绑定");
            Binding legacy=new Binding(0,"A",slots,Collections.singletonList("in"),"out");
            frame(picker,access,route(IN,OUT).withCatalystBindings(Collections.singletonList(legacy)),
                    NeiRecipeTreePicker.GREEN,"绿框");
            for(Binding mismatch:Arrays.asList(Binding.forSlots(0,"A",Collections.singletonMap("die",slots.get("die")),SETUP.id),
                    Binding.forSlots(1,"A",slots,SETUP.id),Binding.forSlots(0,"B",slots,SETUP.id))){
                frame(picker,access,configured.withCatalystBindings(Collections.singletonList(mismatch)),
                        NeiRecipeTreePicker.RED,"缺少催化剂绑定");
            }
        }
        Endpoint circuit=Endpoint.block("world",0,1,64,0,"gt-virtual-circuit",1,0,-1);
        try(NeiRecipeTreePicker picker=new NeiRecipeTreePicker(access.screen,plan,access,Collections.singletonMap(0,0))){
            frame(picker,access,route(),NeiRecipeTreePicker.BLUE,"没有制作步骤");
            frame(picker,access,route(SETUP),NeiRecipeTreePicker.RED,"缺少必需材料的输入绑定");
            frame(picker,access,route(OUT),NeiRecipeTreePicker.RED,"缺少催化剂绑定和编程电路设置");
            frame(picker,access,configured,NeiRecipeTreePicker.RED,"缺少编程电路设置");
            for(SerialRoute.Node incomplete:Arrays.asList(circuit(0,null),circuit(-1,circuit))){
                frame(picker,access,route(incomplete,SETUP,IN,OUT).withCatalystBindings(Collections.singletonList(complete)),
                        NeiRecipeTreePicker.RED,"缺少编程电路设置");
            }
            for(int number:new int[]{0,7}){
                frame(picker,access,route(circuit(number,circuit),SETUP,IN,OUT).withCatalystBindings(Collections.singletonList(complete)),
                        NeiRecipeTreePicker.GREEN,"绿框");
            }
            frame(picker,access,route(circuit(0,circuit),IN),NeiRecipeTreePicker.RED,"缺少催化剂绑定");
            frame(picker,access,route(),NeiRecipeTreePicker.BLUE,"没有制作步骤");
        }
        materialBindings(access);
        System.out.println("NeiRecipeTreeMissingSetupTest: "+checks+" checks passed");
    }

    private static void materialBindings(NeiRecipeTreePickerTest.Fake access)throws Exception {
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"A","same",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.singletonMap("oxygen",63L),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap());
        ExecutionPlan plan=ExecutionPlan.compile("materials",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node fluid=new SerialRoute.Node("fluid",SerialRoute.Kind.FLUID_INPUT,"oxygen",63,null,new Address("world",0,2,64,0,1));
        SerialRoute.Node collection=SerialRoute.Node.collection("collect",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"same",1)),Collections.singletonList(OUT.item),Collections.emptyList()));
        SerialRoute.Node unfinishedItem=new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"raw",1,null,null);
        SerialRoute.Node unfinishedFluid=new SerialRoute.Node("fluid",SerialRoute.Kind.FLUID_INPUT,"oxygen",63,null,null);
        try(NeiRecipeTreePicker picker=new NeiRecipeTreePicker(access.screen,plan,access)){
            for(SerialRoute saved:Arrays.asList(route(OUT),route(IN,OUT),route(fluid,collection),
                    route(unfinishedItem,fluid,OUT),route(IN,unfinishedFluid,collection))){
                frame(picker,access,saved,NeiRecipeTreePicker.RED,"缺少必需材料的输入绑定");
            }
            frame(picker,access,route(IN,fluid,collection),NeiRecipeTreePicker.GREEN,"绿框");
            frame(picker,access,route(IN,collection),NeiRecipeTreePicker.RED,"缺少必需材料的输入绑定");
            check(picker.frameHint(0).contains(ConfigurationClient.fluidLabel("oxygen"))&&!picker.hasCapacityIssues(0),
                    "缺项提示保留具体流体名称，不把缺少绑定再报为容量不足");
            frame(picker,access,route(),NeiRecipeTreePicker.BLUE,"没有制作步骤");
            frame(picker,access,route(SerialRoute.Node.craft("bench",0,1,Endpoint.block("world",0,1,64,0,"minecraft-workbench",1,0,-1))),NeiRecipeTreePicker.GREEN,"绿框");
        }
    }

    private static void frame(NeiRecipeTreePicker picker,NeiRecipeTreePickerTest.Fake access,SerialRoute saved,
            int color,String hint)throws Exception {
        access.colors.clear();picker.draw(saved,access.pointer(access.screen),VIEW);
        check(access.hoveredFrame(color),"悬停外框或配方状态框四边颜色不符，预期 "+hint);
        check(picker.frameHint(picker.hoveredRecipeNodeId()).startsWith(hint),"悬停提示与边框不符，预期 "+hint);
    }
    private static SerialRoute.Node circuit(int number,Endpoint target){
        return new SerialRoute.Node("circuit",SerialRoute.Kind.SET_CIRCUIT,null,number,target,null);
    }
    private static SerialRoute route(SerialRoute.Node... nodes){
        List<String> ids=new ArrayList<>();for(SerialRoute.Node node:nodes){ids.add(node.id);}
        return new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Arrays.asList(nodes))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(0,"A",ids,Collections.emptyMap()))));
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
