package org.betterautosteve.client;

import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class SerialInputGraphTest {
    public static void main(String[] args){
        Node head=new Node("head",Kind.ITEM_INPUT,"copper",4,Endpoint.inventory("world",0,1,64,1,5,0,2),null);
        Node split=new Node("head~slot1",Kind.ITEM_INPUT,"copper",4,Endpoint.inventory("world",0,1,64,1,5,1,2),null);
        Node iron=new Node("head~slot2",Kind.ITEM_INPUT,"iron",1,Endpoint.inventory("world",0,1,64,1,5,2,2),null);
        Node other=new Node("other",Kind.ITEM_INPUT,"tin",2,Endpoint.inventory("world",0,1,64,1,5,3,2),null);
        List<Node> nodes=Arrays.asList(head,split,iron,other);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"machine",
                Arrays.asList(head.id,split.id,iron.id,other.id),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,nodes)
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        SerialRoute deleted=SerialRouteGraph.replace(route,head,null);
        if(!deleted.nodes.equals(Collections.singletonList(other))||deleted.recipes.groupFor(split.id)!=null){
            throw new AssertionError("删除输入节点应删除全部绑定，保留独立旧节点");
        }
        SerialRoute moved=SerialRouteGraph.reorder(route,Arrays.asList("operation:other","operation:head"));
        if(!moved.nodes.equals(Arrays.asList(other,head,split,iron))||
                !moved.recipes.group(0).nodeIds.equals(Arrays.asList(other.id,head.id,split.id,iron.id))){
            throw new AssertionError("拖动节点时整组保持原绑定顺序");
        }
        Node extra=new Node("extra",Kind.ITEM_INPUT,"gold",1,other.item,null);
        SerialRoute multi=route.withNodes(Arrays.asList(head,split,iron,other,extra)).withRecipes(route.recipes.withGroup(
                new SerialRecipeConfiguration.Group(1,"another",Collections.singletonList("extra"),Collections.emptyMap())));
        SerialRoute preview=SerialRecipeEditor.move(multi,"head",1);
        if(!SerialEditorDraft.sameRoute(preview,SerialEditorDraft.orderOnto(multi,preview))){
            throw new AssertionError("多配方排序应同步更新组内顺序");
        }
        System.out.println("SerialInputGraphTest: 3 checks");
    }
}
