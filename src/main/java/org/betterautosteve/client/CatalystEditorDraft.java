package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.CatalystRouteBindings.Binding;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteStore;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 催化剂节点的草稿。物理槽只能来自成功关闭的原生配置窗口。 */
final class CatalystEditorDraft {
    final String id;
    ExecutionPlan.Node recipe;
    final Map<String,Endpoint> slots=new LinkedHashMap<>();
    private final Map<String,Endpoint> pendingSlots=new LinkedHashMap<>();
    private final String worldKey;
    private final int dimension;
    private int[] pendingPosition;
    private String pendingIdentity;
    private boolean legacy;
    private Binding implicit;
    boolean dirty;

    CatalystEditorDraft(SerialRoute route,ExecutionPlan plan,String id){
        this.id=id;worldKey=route.worldKey;dimension=route.dimension;
        CatalystRouteBindings.Binding saved=binding(route,id);
        if(saved==null){return;}
        ExecutionPlan.Node configured=SerialRecipeConfiguration.recipe(plan,saved.recipeNodeId);
        if(configured!=null&&configured.recipeKey.equals(saved.recipeKey)){
            recipe=configured;slots.putAll(saved.catalystSlots);legacy=!saved.independent();
        }
    }

    static CatalystRouteBindings.Binding binding(SerialRoute route,String id){
        if(route==null||id==null){return null;}
        return route.catalystBindings.stream().filter(value->id.equals(value.setup)).findFirst().orElse(null);
    }

    /** 旧路线把模具挂在首个投入上，编辑用的虚拟节点不能写入路线。 */
    static CatalystEditorDraft implicit(SerialRoute route,ExecutionPlan plan,String inputHead){
        Binding saved=implicitBinding(route,inputHead);
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,saved.recipeNodeId);
        if(!supports(recipe)||!recipe.recipeKey.equals(saved.recipeKey)||!recipe.catalysts.keySet().equals(saved.catalystSlots.keySet())){
            throw new IllegalStateException("旧催化剂绑定与当前配方不符");
        }
        CatalystEditorDraft draft=new CatalystEditorDraft(route,plan,inputHead);
        draft.implicit=saved;draft.recipe=recipe;draft.slots.putAll(saved.catalystSlots);
        return draft;
    }

    boolean isImplicit(){return implicit!=null;}

    private static Binding implicitBinding(SerialRoute route,String head){
        SerialRecipeConfiguration.Group group=route.recipes==null?null:route.recipes.groupFor(head);
        SerialRoute.Node input=SerialRouteGraph.node(route,SerialRouteGraph.PREFIX+head);
        Binding found=null;
        if(group!=null&&input!=null&&input.kind.input()&&binding(route,head)==null){
            for(Binding saved:route.catalystBindings){
                if(saved.setup!=null||saved.recipeNodeId!=group.recipeNodeId||!saved.recipeKey.equals(group.recipeKey)){continue;}
                SerialRoute.Node first=SerialRouteGraph.node(route,SerialRouteGraph.PREFIX+saved.inputs.get(0));
                if(first==null||!first.kind.input()||!group.nodeIds.contains(first.id)
                        ||!head.equals(SerialRecipeConfiguration.inputHead(first,group))){continue;}
                if(found!=null){throw new IllegalStateException("该投入对应多个旧催化剂绑定，无法确定重配目标");}
                found=saved;
            }
        }
        if(found==null){throw new IllegalStateException("原投入节点的旧催化剂绑定已改变");}
        return found;
    }

    private static SerialRoute replaceSlots(SerialRoute route,Binding saved,Map<String,Endpoint> slots){
        List<Binding> bindings=new ArrayList<>(route.catalystBindings);
        bindings.set(bindings.indexOf(saved),new Binding(saved.recipeNodeId,saved.recipeKey,slots,saved.inputs,saved.collection));
        return route.withCatalystBindings(bindings);
    }

    /** 从原件重建唯一允许的修改，再核对完整持久化字段，包括逐槽候选及分组顺序。 */
    static void verifyImplicit(SerialRoute prior,SerialRoute next,int recipeId,Set<Map<String,Object>> verifiedSlots){
        if(prior==null||next==null||prior.catalystBindings.size()!=next.catalystBindings.size()){
            throw new IllegalStateException("旧催化剂绑定的数量已改变");
        }
        for(int i=0;i<prior.catalystBindings.size();i++){
            Binding saved=prior.catalystBindings.get(i),edited=next.catalystBindings.get(i);
            if(saved.equals(edited)){continue;}
            if(saved.setup!=null||saved.recipeNodeId!=recipeId||!saved.catalystSlots.keySet().equals(edited.catalystSlots.keySet())){
                throw new IllegalStateException("只允许更换当前配方的原催化剂槽位");
            }
            SerialRoute expected=replaceSlots(prior,saved,edited.catalystSlots);
            // 旧版 schema 5 存盘会忽略 setup，须额外核对内存中的完整关联。
            if(!expected.catalystBindings.equals(next.catalystBindings)||next.recipes==null&&!next.supplyLinks.isEmpty()
                    ||!SerialRouteStore.sameRoute(expected,next)){
                throw new IllegalStateException("保存旧催化剂时其它配置已改变，请重新打开配置");
            }
            for(Map.Entry<String,Endpoint> entry:edited.catalystSlots.entrySet()){
                Endpoint slot=entry.getValue();
                Map<String,Object> data=slot.toData();
                if(!data.equals(saved.catalystSlots.get(entry.getKey()).toData())&&(verifiedSlots==null||!verifiedSlots.contains(data)
                        ||!prior.worldKey.equals(slot.worldKey)||prior.dimension!=slot.dimension)){
                    throw new IllegalStateException("缺少当前配置租约中的原生催化剂槽确认，请重新选槽");
                }
            }
            return;
        }
        throw new IllegalStateException("未更换旧催化剂槽位");
    }

    static boolean supports(ExecutionPlan.Node recipe){
        return recipe!=null&&!recipe.catalysts.isEmpty()&&(!recipe.inputsPerRun.isEmpty()||!recipe.fluidInputsMbPerRun.isEmpty())
                &&recipe.returnsPerRun.isEmpty()&&!recipe.multipleOutputs;
    }

    static int submittedRecipe(SerialRoute route,String id,int selectedRecipe){
        CatalystRouteBindings.Binding saved=binding(route,id);
        SerialRecipeConfiguration.Group group=route.recipes==null?null:route.recipes.groupFor(id);
        if(saved==null||!saved.independent()||group==null||group.recipeNodeId!=selectedRecipe||saved.recipeNodeId!=selectedRecipe){
            throw new IllegalStateException("催化剂槽位保存缺少当前配方的独立绑定");
        }
        return saved.recipeNodeId;
    }

    void chooseRecipe(ExecutionPlan.Node next){
        cancelSlotSelection();
        if(recipe==null||recipe.id!=next.id||!recipe.recipeKey.equals(next.recipeKey)){
            recipe=next;slots.clear();dirty=true;
        }
    }

    Endpoint machine(){return slots.isEmpty()?null:slots.values().iterator().next();}

    String beginSlotSelection(int[] position){
        if(!supports(recipe)){throw new IllegalStateException("当前 NEI 配方没有可绑定的实体催化剂");}
        if(position==null||position.length!=5||position[0]!=dimension||position[4]<0||position[4]>5){
            throw new IllegalArgumentException("选中的催化剂机器位置无效");
        }
        cancelSlotSelection();
        // 世界点选只用于请求原生窗口。槽位身份等服务器关窗确认后再记录。
        pendingPosition=position.clone();
        pendingIdentity=recipe.catalysts.keySet().iterator().next();
        return pendingIdentity;
    }

    int[] slotSelectionPosition(){return pendingPosition==null?null:pendingPosition.clone();}

    void cancelSlotSelection(){pendingIdentity=null;pendingPosition=null;pendingSlots.clear();}

    String confirmSlot(String identity,Endpoint slot){
        if(pendingIdentity==null||!pendingIdentity.equals(identity)||slot==null||slot.inventorySlots<1||slot.doubleChestAxis!=0
                ||!worldKey.equals(slot.worldKey)||slot.dimension!=dimension||slot.x!=pendingPosition[1]
                ||slot.y!=pendingPosition[2]||slot.z!=pendingPosition[3]||slot.side!=pendingPosition[4]){
            throw new IllegalArgumentException("选槽确认不属于当前催化剂节点");
        }
        for(Endpoint existing:pendingSlots.values()){
            if(slot.inventorySlots!=existing.inventorySlots){throw new IllegalArgumentException("催化剂机器的输入布局已改变");}
            if(slot.sameInventorySlot(existing)){throw new IllegalArgumentException("不同催化剂须绑定不同输入槽");}
        }
        pendingSlots.put(identity,slot);
        pendingIdentity=recipe.catalysts.keySet().stream().filter(key->!pendingSlots.containsKey(key)).findFirst().orElse(null);
        if(pendingIdentity==null){
            dirty|=legacy||!sameSlots(slots,pendingSlots);
            slots.clear();slots.putAll(pendingSlots);
            cancelSlotSelection();
        }
        return pendingIdentity;
    }

    String problem(){
        if(!supports(recipe)){return "当前 NEI 配方没有可绑定的实体催化剂";}
        if(pendingIdentity!=null){return "请完成催化剂选槽";}
        return recipe.catalysts.keySet().equals(slots.keySet())?"":"请在机器窗口绑定每种催化剂的输入槽";
    }

    SerialRoute apply(SerialRoute route,SerialRoute.Node node){
        String problem=problem();
        if(!problem.isEmpty()){throw new IllegalStateException(problem);}
        if(isImplicit()){
            if(node==null||!node.kind.catalyst()||!id.equals(node.id)||!implicit.equals(implicitBinding(route,id))
                    ||recipe.id!=implicit.recipeNodeId||!recipe.recipeKey.equals(implicit.recipeKey)
                    ||!slots.keySet().equals(implicit.catalystSlots.keySet())){
                throw new IllegalStateException("旧催化剂绑定已改变，请重新打开配置");
            }
            return sameSlots(slots,implicit.catalystSlots)?route:replaceSlots(route,implicit,slots);
        }
        CatalystRouteBindings.Binding prior=binding(route,id);
        if(!differsFrom(route)&&prior!=null){return route;}
        List<SerialRoute.Node> nodes=new ArrayList<>(route.nodes);
        SerialRoute.Node previous=SerialRouteGraph.node(route,SerialRouteGraph.PREFIX+id);
        if(previous!=null){nodes.set(nodes.indexOf(previous),node);}
        else{
            SerialRecipeConfiguration.Group group=route.recipes==null?null:route.recipes.group(recipe.id);
            if(route.recipes!=null&&group==null){nodes.add(node);}
            else{SerialRecipeEditor.insertNew(nodes,group,node);}
        }
        List<CatalystRouteBindings.Binding> bindings=new ArrayList<>(route.catalystBindings);
        bindings.removeIf(value->id.equals(value.setup));
        bindings.add(CatalystRouteBindings.Binding.forSlots(recipe.id,recipe.recipeKey,slots,id));
        return route.withNodes(nodes).withCatalystBindings(bindings);
    }

    boolean differsFrom(SerialRoute route){
        CatalystRouteBindings.Binding saved=isImplicit()?implicitBinding(route,id):binding(route,id);
        if(!problem().isEmpty()){return dirty;}
        return saved==null||recipe.id!=saved.recipeNodeId||!recipe.recipeKey.equals(saved.recipeKey)
                ||!sameSlots(slots,saved.catalystSlots)||dirty&&!saved.independent()&&!isImplicit();
    }

    private static boolean sameSlots(Map<String,Endpoint> first,Map<String,Endpoint> second){
        return first.keySet().equals(second.keySet())&&first.entrySet().stream().allMatch(entry->
                entry.getValue().toData().equals(second.get(entry.getKey()).toData()));
    }
}
