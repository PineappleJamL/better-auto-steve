package org.betterautosteve.client;

import org.betterautosteve.inventory.WorkbenchAdapter;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class SerialCraftEditorTest {
    private SerialCraftEditorTest() { }

    public static void main(String[] args) throws Exception {
        ExecutionPlan.Node first=recipe(0,7);
        ExecutionPlan.Node second=recipe(1,4);
        ExecutionPlan.Node machine=recipe(2,1);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Arrays.asList(first,second,machine),Arrays.asList(0,1,2));
        List<WorkbenchSelection> workbenches=Arrays.asList(workbench(first),workbench(second));
        List<ExecutionPlan.Step> choices=SerialRouteGraph.craftSteps(plan,workbenches);
        check(choices.size()==2&&choices.get(0).node.id==0&&choices.get(1).node.id==1,"同配方两树节点独立可选，机器配方排除");
        String world="world",player="00000000-0000-0000-0000-000000000001";
        StationBindings bindings=StationBindings.empty(plan,world,"episode",player,0);
        Endpoint station=Endpoint.block(world,0,2,64,3,WorkbenchAdapter.WORKBENCH,1,0,-1);
        SerialRoute.Node incomplete=SerialRoute.Node.craft("craft",null,0,station);
        SerialRoute route=new SerialRoute(world,player,0,Collections.singletonList(incomplete));
        LogisticsConfigurationGraph base=LogisticsConfigurationGraph.from(bindings);
        LogisticsConfigurationGraph graph=base.withSerialOperations(route);
        check(graph.node("operation:craft").missing,"工作台已选时仍提示待绑定配方");
        ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(graph,540,300,1,true);
        ConfigurationGraphLayout.Rect add=ConfigurationGraphPanel.addChoice(layout,6);
        check(ConfigurationGraphPanel.popup(layout).encloses(add)
                &&ConfigurationGraphPanel.addKindAt(layout,add.x+1,add.y+1)==LogisticsConfigurationGraph.Kind.CRAFT,"合成菜单可见可点");

        ConfigurationClient editor=editor();
        set(editor,"bindings",bindings);
        set(editor,"workbenchChoices",workbenches);
        set(editor,"serialDraft",incomplete);
        set(editor,"serialAmountText","");
        set(editor,"serialSaveError","");
        List<String> lines=new ArrayList<String>();
        List<ConfigurationGraphPanel.Control> controls=new ArrayList<ConfigurationGraphPanel.Control>();
        method("craftControls",List.class,Map.class,List.class,boolean.class,boolean.class)
                .invoke(editor,lines,new HashMap<Integer,String>(),controls,true,false);
        check(controls.stream().noneMatch(control->control.field||"绑定配方".equals(control.label))
                &&controls.stream().anyMatch(control->"绑定工作台".equals(control.label)),"配方从外层选择，工作台可绑定且没有手填次数入口");
        Method action=method("craftAction",int.class);
        set(editor,"serialAmountFocused",false);
        action.invoke(editor,41);
        check(!Boolean.TRUE.equals(get(editor,"serialAmountFocused")),"旧次数控件编号不能激活数量字段");
        method("bindCraftRecipe",ExecutionPlan.Step.class).invoke(editor,plan.treeSteps.get(0));
        SerialRoute.Node chosen=(SerialRoute.Node)get(editor,"serialDraft");
        check(Integer.valueOf(0).equals(chosen.craftRecipeNodeId())&&chosen.item==station,
                "绑定当前配方保留工作台");
        SerialRoute.Node saved=SerialRoute.Node.craft("craft",0,1,station);
        check("1".equals(SerialEditorDraft.quantity(saved)),"新配置保存每份次数，运行批次再按容量计算");
        graph=base.withSerialOperations(new SerialRoute(world,player,0,Collections.singletonList(saved)));
        check(!graph.node("operation:craft").missing&&"output".equals(graph.node("operation:craft").output),"路线卡显示实际产物身份");
        System.out.println("SerialCraftEditorTest passed");
    }

    private static ExecutionPlan.Node recipe(int id,long target){
        return new ExecutionPlan.Node(id,"same-recipe","output",target,3,Collections.singletonMap("input",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
    }
    private static WorkbenchSelection workbench(ExecutionPlan.Node recipe)throws ReflectiveOperationException {
        List<String> grid=new ArrayList<String>(Collections.nCopies(9,null));
        grid.set(0,"input");
        return WorkbenchSelection.select(recipe,grid,Collections.singletonList(
                new WorkbenchSelection.Material("input",Collections.singletonList("input"),"input")));
    }
    private static ConfigurationClient editor()throws Exception {
        Class<?> type=Class.forName("sun.misc.Unsafe");
        Field field=type.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (ConfigurationClient)type.getMethod("allocateInstance",Class.class).invoke(field.get(null),ConfigurationClient.class);
    }
    private static Method method(String name,Class<?>...types)throws ReflectiveOperationException {
        Method method=ConfigurationClient.class.getDeclaredMethod(name,types);
        method.setAccessible(true);
        return method;
    }
    private static Field field(String name)throws ReflectiveOperationException {
        Field field=ConfigurationClient.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
    private static Object get(Object target,String name)throws ReflectiveOperationException {return field(name).get(target);}
    private static void set(Object target,String name,Object value)throws ReflectiveOperationException {field(name).set(target,value);}
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}}
}
