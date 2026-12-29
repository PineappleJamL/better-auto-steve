package org.betterautosteve.client;

import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 原生窗口独立维护绑定顺序。完成时才将同一个输入节点展开为逐槽执行步骤。 */
final class SerialItemInputDraft {
    final Map<String,Long> requirements;
    private final int recipeId;
    private final String id;
    private final Map<Integer,Node> slots=new LinkedHashMap<>();
    private Endpoint machine;

    SerialItemInputDraft(SerialRoute route,int recipeId,Node head,Map<String,Long> requirements){
        if(head.kind!=Kind.ITEM_INPUT){throw new IllegalArgumentException("请选择物品输入节点");}
        this.recipeId=recipeId;
        this.id=head.id;
        this.requirements=Collections.unmodifiableMap(new LinkedHashMap<>(requirements));
        for(Node member:members(route,head)){
            if(member.item!=null&&member.identity!=null){
                bind(member.item,member.identity);
            }
        }
    }

    private SerialItemInputDraft(SerialItemInputDraft previous,Endpoint machine){
        this.recipeId=previous.recipeId;
        this.id=previous.id;
        this.requirements=previous.requirements;
        this.machine=machine;
        if(sameMachine(previous.machine,machine)){slots.putAll(previous.slots);}
    }

    SerialItemInputDraft forMachine(Endpoint endpoint){
        return new SerialItemInputDraft(this,endpoint);
    }

    private static boolean sameMachine(Endpoint left,Endpoint right){
        return left!=null&&right!=null&&left.physicalInventoryId().equals(right.physicalInventoryId())
                &&left.inventorySlots==right.inventorySlots&&left.adapter.equals(right.adapter)&&left.adapterVersion==right.adapterVersion;
    }

    Node bound(int slot){return slots.get(slot);}

    void bind(Endpoint endpoint,String identity){
        if(endpoint==null||machine!=null&&!sameMachine(machine,endpoint)){
            throw new IllegalArgumentException("请在同一台机器上选择输入槽");
        }
        long total=requirements.getOrDefault(identity,0L);
        if(total<1||total>Integer.MAX_VALUE){throw new IllegalArgumentException("当前配方没有该物品或数量超出范围");}
        Node replacement=new Node(id,Kind.ITEM_INPUT,identity,total,endpoint,null);
        Node previous=slots.get(endpoint.slot);
        if(previous!=null&&!identity.equals(previous.identity)){slots.remove(endpoint.slot);}
        slots.put(endpoint.slot,replacement);
        machine=endpoint;
        recalculate();
    }

    void unbind(int slot){
        if(slots.remove(slot)!=null){recalculate();}
    }

    private void recalculate(){
        Map<String,Integer> counts=new LinkedHashMap<>(),offsets=new LinkedHashMap<>();
        for(Node node:slots.values()){counts.merge(node.identity,1,Integer::sum);}
        int index=0;
        for(Map.Entry<Integer,Node> entry:slots.entrySet()){
            Node node=entry.getValue();
            int order=offsets.merge(node.identity,1,Integer::sum)-1;
            long amount=SerialRecipeConfiguration.inputShare(requirements.get(node.identity),counts.get(node.identity),order);
            String stepId=SerialRecipeConfiguration.inputStepId(id,index++);
            entry.setValue(new Node(stepId,Kind.ITEM_INPUT,node.identity,amount,node.item,null));
        }
    }

    List<Node> nodes(){return new ArrayList<>(slots.values());}

    static List<Node> members(SerialRoute route,Node head){
        if(head.kind!=Kind.ITEM_INPUT||route.recipes==null){return Collections.singletonList(head);}
        Group group=route.recipes.groupFor(head.id);
        if(group==null){return Collections.singletonList(head);}
        List<Node> result=new ArrayList<>();
        result.add(head);
        for(Node node:route.nodes){
            if(node.kind==Kind.ITEM_INPUT&&group.nodeIds.contains(node.id)
                    &&node.id.equals(SerialRecipeConfiguration.inputStepId(head.id,result.size()))){
                result.add(node);
            }
        }
        return result;
    }

    SerialRoute apply(SerialRoute route){
        if(slots.isEmpty()){throw new IllegalArgumentException("请至少绑定一个输入槽");}
        Node previous=SerialRouteGraph.node(route,SerialRouteGraph.PREFIX+id);
        Group group=route.recipes.groupFor(id);
        if(group!=null&&group.recipeNodeId!=recipeId){throw new IllegalArgumentException("物品输入节点不属于当前配方");}
        int index=previous==null?route.nodes.size():route.nodes.indexOf(previous);
        SerialRoute base=previous==null?route:remove(route,previous);
        List<Node> result=new ArrayList<>(base.nodes);
        result.addAll(index,slots.values());
        return base.withNodes(result);
    }

    static SerialRoute remove(SerialRoute route,Node head){
        List<Node> removed=members(route,head);
        List<Node> remaining=new ArrayList<>(route.nodes);
        remaining.removeAll(removed);
        SerialRecipeConfiguration recipes=route.recipes;
        for(Node node:removed){recipes=recipes.withoutNode(node.id);}
        return route.withNodes(remaining).withRecipes(recipes);
    }
}
