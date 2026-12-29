package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Arrays;
import java.util.Collections;

public final class SerialRouteOrderWarningTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final Endpoint SLOT=Endpoint.inventory("world",0,1,64,1,4,0,2);
    private static final GenericFluidPort.Address PORT=new GenericFluidPort.Address("world",0,2,64,1,2);
    private static int checks;

    public static void main(String[] args){
        LogisticsConfigurationGraph base=base();
        Node first=item("first",Kind.ITEM_INPUT),laterItem=item("later-item",Kind.ITEM_INPUT);
        Node laterFluid=fluid("later-fluid",Kind.FLUID_INPUT);
        Node shared=Node.collection("shared",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"ingot",1)),
                Collections.singletonList(SLOT),Collections.emptyList()));
        for(Node output:Arrays.asList(item("item-out",Kind.ITEM_OUTPUT),fluid("fluid-out",Kind.FLUID_OUTPUT),shared)){
            SerialRoute route=route(first,output,laterItem,laterFluid);
            SerialRoute grouped=route.withRecipes(new SerialRecipeConfiguration(
                    Collections.singletonList(group(0,first,output,laterItem,laterFluid))));
            LogisticsConfigurationGraph view=base.withSerialOperations(SerialRecipeEditor.visible(grouped,0,null),0);
            check(operation(view,first).orderWarning.isEmpty(),"先投料不报红");
            check(operation(view,output).orderWarning.isEmpty(),"收货节点本身不报红");
            check(!operation(view,laterItem).orderWarning.isEmpty()&&!operation(view,laterItem).missing,"后续物品输入报红且仍显示已绑定");
            check(!operation(view,laterFluid).orderWarning.isEmpty()&&!operation(view,laterFluid).missing,"后续流体输入报红且仍显示已绑定");
            check(view.nodeIds().equals(Arrays.asList(id(first),id(output),id(laterItem),id(laterFluid))),"报红不重排");
            check(operation(base.withSerialOperations(route),laterItem).orderWarning.isEmpty(),"旧无分组路线不推断配方范围");
        }
        Node out=item("out",Kind.ITEM_OUTPUT);
        SerialRoute mixed=route(first,out,laterItem,laterFluid).withRecipes(new SerialRecipeConfiguration(
                Arrays.asList(group(0,first,out,laterFluid),group(1,laterItem))));
        LogisticsConfigurationGraph full=base.withSerialOperations(mixed);
        check(operation(full,laterItem).orderWarning.isEmpty(),"下一配方的输入不受前组输出影响");
        check(!operation(full,laterFluid).orderWarning.isEmpty(),"回到原配方时仍识别本组输出后的输入");
        LogisticsConfigurationGraph second=base.withSerialOperations(SerialRecipeEditor.visible(mixed,1,null),1);
        check(operation(second,laterItem).orderWarning.isEmpty(),"切换配方后不继承上组警告");
        SerialRoute draft=SerialRecipeEditor.visible(mixed,0,item("draft",Kind.ITEM_INPUT));
        check(!base.withSerialOperations(draft,0).node("operation:draft").orderWarning.isEmpty(),"新节点预览使用已选配方的顺序");
        SerialRoute repaired=SerialRecipeEditor.move(mixed,laterFluid.id,-1);
        check(operation(base.withSerialOperations(SerialRecipeEditor.visible(repaired,0,null),0),laterFluid)
                .orderWarning.isEmpty(),"修正顺序后警告消失");
        System.out.println("SerialRouteOrderWarningTest: "+checks+" checks");
    }

    private static LogisticsConfigurationGraph base(){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","ingot",1,1,
                Collections.singletonMap("ore",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("order-warning",Collections.singletonList(recipe),Collections.singletonList(0));
        return LogisticsConfigurationGraph.from(StationBindings.empty(plan,"world","episode",PLAYER,0));
    }
    private static Node item(String id,Kind kind){return new Node(id,kind,"ore",1,SLOT,null);}
    private static Node fluid(String id,Kind kind){return new Node(id,kind,"water",1,null,PORT);}
    private static SerialRoute route(Node... nodes){return new SerialRoute("world",PLAYER,0,Arrays.asList(nodes));}
    private static SerialRecipeConfiguration.Group group(int recipe,Node... nodes){
        java.util.List<String> ids=new java.util.ArrayList<>();
        for(Node node:nodes){ids.add(node.id);}
        return new SerialRecipeConfiguration.Group(recipe,"recipe-"+recipe,ids,Collections.emptyMap());
    }
    private static String id(Node node){return SerialRouteGraph.PREFIX+node.id;}
    private static LogisticsConfigurationGraph.Node operation(LogisticsConfigurationGraph graph,Node node){return graph.node(id(node));}
    private static void check(boolean condition,String message){if(!condition){throw new AssertionError(message);}checks++;}
}
