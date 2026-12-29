package org.betterautosteve.client;

import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 草稿比较包含尚未解析的输入文本；排序只生成副本，不发布成已保存路线。 */
final class SerialEditorDraft {
    private SerialEditorDraft() { }
    static boolean dirty(SerialRoute.Node saved,SerialRoute.Node draft,String text) {
        if(draft==null){return false;}
        if(saved==null){return true;}
        if(saved.kind.collection()||draft.kind.collection()){
            return saved.kind!=draft.kind||!saved.id.equals(draft.id)||!SerialCollectionEditor.same(saved.collection,draft.collection);
        }
        return !saved.id.equals(draft.id)||saved.kind!=draft.kind||!Objects.equals(saved.identity,draft.identity)
                ||!quantity(saved).equals(text)||!sameItem(saved,draft)||!sameFluid(saved,draft);
    }
    static boolean differsFromSubmitted(SerialRoute.Node submitted,SerialRoute.Node draft,String text){
        if(draft==null){return false;}
        if(!draft.kind.collection()&&text!=null&&!text.isEmpty()){
            try{text=Long.toString(Long.parseLong(text));}
            catch(NumberFormatException invalid){/* 尚未保存的无效输入也属于玩家的草稿。 */}
        }
        return dirty(submitted,draft,text);
    }
    private static boolean sameItem(SerialRoute.Node a,SerialRoute.Node b){
        return a.item==null?b.item==null:b.item!=null&&a.item.sameInventorySlot(b.item)&&a.item.side==b.item.side;
    }
    private static boolean sameFluid(SerialRoute.Node a,SerialRoute.Node b){
        return a.fluid==null?b.fluid==null:b.fluid!=null&&a.fluid.toData().equals(b.fluid.toData());
    }
    static String quantity(SerialRoute.Node node){
        if(node.kind.collection()||node.kind.catalyst()){return "";}
        return node.kind.circuit()?(node.amount<0?"":Long.toString(node.amount)):
                node.kind.input()||node.kind.craft()?(node.amount==0?"":Long.toString(node.amount)):Long.toString(node.pickupThreshold());
    }
    static boolean sameRoute(SerialRoute first,SerialRoute second){
        if(first==null||second==null){return first==second;}
        if(!first.worldKey.equals(second.worldKey)||!first.playerUuid.equals(second.playerUuid)
                ||first.dimension!=second.dimension||first.nodes.size()!=second.nodes.size()
                ||!first.catalystBindings.equals(second.catalystBindings)||!first.supplyLinks.equals(second.supplyLinks)
                ||!first.receivingSlots.equals(second.receivingSlots)
                ||!Objects.equals(first.receiver==null?null:first.receiver.toData(),second.receiver==null?null:second.receiver.toData())){return false;}
        if(first.recipes==null||second.recipes==null){if(first.recipes!=second.recipes){return false;}}
        else{
            if(first.recipes.groups.size()!=second.recipes.groups.size()){return false;}
            for(org.betterautosteve.task.SerialRecipeConfiguration.Group group:first.recipes.groups){
                org.betterautosteve.task.SerialRecipeConfiguration.Group other=second.recipes.group(group.recipeNodeId);
                if(other==null||!group.recipeKey.equals(other.recipeKey)||!group.nodeIds.equals(other.nodeIds)
                        ||!group.itemOutputs.equals(other.itemOutputs)||!group.fluidOutputs.equals(other.fluidOutputs)){return false;}
                if(group.capacities.size()!=other.capacities.size()){return false;}
                // 保存异常携带本次已认证配置；读回须核对完整容量，不能只比较交集。
                for(java.util.Map.Entry<String,org.betterautosteve.task.SerialRecipeConfiguration.Capacity> entry:group.capacities.entrySet()){
                    if(!entry.getValue().same(other.capacities.get(entry.getKey()))){return false;}
                }
            }
        }
        for(int i=0;i<first.nodes.size();i++){
            SerialRoute.Node a=first.nodes.get(i),b=second.nodes.get(i);
            if(a.amount!=b.amount||dirty(a,b,quantity(b))){return false;}
        }
        return true;
    }
    static String quantityProblem(SerialRoute.Node node,String text,int limit){
        try{
            long amount=Long.parseLong(text);
            if(node.kind.circuit()?amount>=0&&amount<=SerialRoute.MAX_CIRCUIT_SETTING:SerialRouteGraph.validAmount(amount,limit)){return "";}
        }catch(NumberFormatException invalid){/* 保留原始文本，由字段就地报告。 */}
        if(node.kind.circuit()){return "电路编号须为0至24";}
        if(node.kind.craft()){return "合成次数须为1至"+limit+"的整数";}
        return node.kind.fluid()?"数量须为1至2147483647的整数mB":"数量须为1至"+limit+"件";
    }
    static SerialRoute move(SerialRoute route,String id,int delta){
        SerialRoute.Node node=SerialRouteGraph.node(route,id);
        if(node==null){return route;}
        int from=route.nodes.indexOf(node),to=Math.max(0,Math.min(route.nodes.size()-1,from+delta));
        if(from==to){return route;}
        List<SerialRoute.Node> nodes=new ArrayList<SerialRoute.Node>(route.nodes);
        nodes.remove(from);nodes.add(to,node);return route.withNodes(nodes);
    }
    static SerialRoute orderOnto(SerialRoute current,SerialRoute preview){
        if(current.recipes!=null&&preview.recipes!=null){
            SerialRoute result=current;
            for(SerialRecipeConfiguration.Group group:preview.recipes.groups){
                SerialRecipeConfiguration.Group original=current.recipes.group(group.recipeNodeId);
                if(original==null){throw new IllegalArgumentException("配方分组已变化，请重新排序");}
                if(original.nodeIds.equals(group.nodeIds)){continue;}
                List<String> order=new ArrayList<>();
                for(SerialRoute.Node node:preview.nodes){
                    if(group.nodeIds.contains(node.id)&&node.id.equals(SerialRecipeConfiguration.inputHead(node,group))){
                        order.add(SerialRouteGraph.PREFIX+node.id);
                    }
                }
                result=SerialRouteGraph.reorder(result,order);
            }
            return result;
        }
        List<String> ids=new ArrayList<String>();
        for(SerialRoute.Node node:preview.nodes){
            ids.add(SerialRouteGraph.PREFIX+node.id);
        }
        return SerialRouteGraph.reorder(current,ids);
    }
}
