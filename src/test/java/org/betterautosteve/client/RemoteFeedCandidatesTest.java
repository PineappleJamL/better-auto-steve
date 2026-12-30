package org.betterautosteve.client;

import java.util.Arrays;
import java.util.Collections;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Candidate;
import org.betterautosteve.task.SerialRecipeConfiguration.SlotCandidates;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 同槽等量的消耗品才可以参与 GT 原生统一。拆批不得扩大或丢失这项限定。 */
public final class RemoteFeedCandidatesTest {
    private RemoteFeedCandidatesTest(){}
    public static void main(String[] args){
        Endpoint point=Endpoint.inventory("world",180,1,64,5,3,1,4);
        SerialRoute.Node node=new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"source",8,point,null);
        SlotCandidates slot=new SlotCandidates(7,"in",true,false,point,null,Arrays.asList(
                new Candidate(false,"canonical",2,"NEI",true),
                new Candidate(false,"large",4,"NEI",true),
                new Candidate(false,"tool",2,"NEI",false),
                new Candidate(false,"source",2,"NEI",true)));
        SerialRecipeConfiguration config=new SerialRecipeConfiguration(Collections.emptyList(),Collections.singletonList(slot));
        RemoteOp op=RemoteScheduleBatch.itemFeed(node,8,7,config);
        assert op.acceptedTargetItems.equals(Arrays.asList("canonical","source"));
        assert op.withAmount(3).acceptedTargetItems.equals(op.acceptedTargetItems);
        assert op.withAmount(3).amount==3;
        assert RemoteScheduleBatch.itemFeed(node,8,6,config).acceptedTargetItems.equals(Collections.singletonList("source"));
        assert RemoteScheduleBatch.itemFeed(node,8,7,null).acceptedTargetItems.equals(Collections.singletonList("source"));
        SerialRoute.Node other=new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"source",8,point.inventorySlot(3,2,4),null);
        assert RemoteScheduleBatch.itemFeed(other,8,7,config).acceptedTargetItems.equals(Collections.singletonList("source"));
        assert new RemoteOp(RemoteOp.Kind.TAKE,point,null,"source",1,null).acceptedTargetItems.isEmpty();
        System.out.println("RemoteFeedCandidatesTest OK");
    }
}
