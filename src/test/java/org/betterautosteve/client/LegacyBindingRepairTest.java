package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings.Binding;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRecipeConfiguration.SlotCandidates;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** 没有独立 setup 节点的旧模具只能重选原绑定槽，不得覆盖真实输入节点。 */
public final class LegacyBindingRepairTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;

    private static Endpoint at(int slot){return Endpoint.inventory("world",0,1,64,0,12,slot,1);}
    private static Map<String,Endpoint> pair(int mold,int lens){
        Map<String,Endpoint> result=new LinkedHashMap<>();
        result.put("mold",at(mold));result.put("lens",at(lens));return result;
    }
    private static Binding binding(Map<String,Endpoint> slots){
        return new Binding(5,"press",slots,Collections.singletonList("feed~slot1"),"out");
    }
    private static SerialRoute route(){
        Node feed=new Node("feed",Kind.ITEM_INPUT,"ore",1,at(1),null);
        Node sub=new Node("feed~slot1",Kind.ITEM_INPUT,"ore",0,at(2),null);
        Node out=new Node("out",Kind.ITEM_OUTPUT,"plate",1,at(9),null);
        Group group=new Group(5,"press",Arrays.asList(feed.id,sub.id,out.id),Collections.emptyMap());
        SlotCandidates candidates=new SlotCandidates(5,feed.id,true,false,feed.item,null,Collections.emptyList());
        return new SerialRoute("world",PLAYER,0,Arrays.asList(feed,sub,out))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group),Collections.singletonList(candidates)))
                .withCatalystBindings(Collections.singletonList(binding(pair(3,4))));
    }
    private static void check(boolean test,String note){if(!test){throw new AssertionError(note);}checks++;}
    private static void reject(Runnable action,String note){
        try{action.run();throw new AssertionError(note);}catch(IllegalStateException expected){checks++;}
    }
    public static void main(String[] args){
        Map<String,Long> catalysts=new LinkedHashMap<>();
        catalysts.put("mold",1L);catalysts.put("lens",1L);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(5,"press","plate",1,1,Collections.singletonMap("ore",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,catalysts);
        ExecutionPlan plan=ExecutionPlan.compile("current",Collections.singletonList(recipe),Collections.singletonList(5));
        SerialRoute prior=route();
        Node virtual=new Node("feed",Kind.BIND_CATALYST,null,0,null,null);
        CatalystEditorDraft draft=CatalystEditorDraft.implicit(prior,plan,"feed");
        check(draft.isImplicit()&&draft.id.equals("feed")&&draft.recipe.id==5&&draft.slots.get("lens").slot==4,"首输入分槽定位到编辑首节点");
        check(!draft.differsFrom(prior)&&draft.apply(prior,virtual)==prior,"查看不改旧绑定");
        reject(()->CatalystEditorDraft.implicit(prior,plan,"out"),"收货不能冒充旧模具的首输入");
        reject(()->CatalystEditorDraft.implicit(prior,plan,"feed~slot1"),"分槽不是首节点");
        reject(()->CatalystEditorDraft.implicit(prior.withCatalystBindings(Arrays.asList(binding(pair(3,4)),binding(pair(6,7)))),
                plan,"feed"),"重复隐含绑定不能猜测");
        int[] position={0,1,64,0,1};
        draft.confirmSlot(draft.beginSlotSelection(position),at(6));draft.cancelSlotSelection();
        check(!draft.differsFrom(prior),"取消不改变槽位");
        draft.confirmSlot(draft.confirmSlot(draft.beginSlotSelection(position),at(3)),at(4));
        check(!draft.differsFrom(prior),"重选原槽不转成独立模具");
        draft.confirmSlot(draft.confirmSlot(draft.beginSlotSelection(position),at(6)),at(7));
        check(draft.differsFrom(prior),"真实变化被识别");
        reject(()->draft.apply(prior,prior.nodes.get(0)),"真实输入不能作为虚拟模具提交");
        reject(()->draft.apply(prior,new Node("out",Kind.BIND_CATALYST,null,0,null,null)),"错误节点编号不能提交");
        SerialRoute next=draft.apply(prior,virtual);
        check(next.nodes.equals(prior.nodes)&&next.recipes==prior.recipes&&!draft.differsFrom(next)
                &&next.catalystBindings.equals(Collections.singletonList(binding(pair(6,7)))),"只改旧模具槽，保留分组、输入和输出");
        Set<Map<String,Object>> both=new HashSet<>(Arrays.asList(at(6).toData(),at(7).toData()));
        CatalystEditorDraft.verifyImplicit(route(),next,5,both);
        CatalystEditorDraft.verifyImplicit(prior,prior.withCatalystBindings(Collections.singletonList(binding(pair(6,4)))),
                5,Collections.singleton(at(6).toData()));
        reject(()->CatalystEditorDraft.verifyImplicit(prior,prior,5,both),"没有变化");
        reject(()->CatalystEditorDraft.verifyImplicit(prior,next,6,both),"错配方");
        reject(()->CatalystEditorDraft.verifyImplicit(prior,next,5,null),"无租约回执");
        reject(()->CatalystEditorDraft.verifyImplicit(prior,next,5,Collections.singleton(at(6).toData())),"部分回执");
        reject(()->CatalystEditorDraft.verifyImplicit(prior,next,5,new HashSet<>(Arrays.asList(at(6).toData(),
                at(7).inventorySlot(12,7,2).toData()))),"访问面不符");
        reject(()->CatalystEditorDraft.verifyImplicit(prior,next.withNodes(Arrays.asList(prior.nodes.get(1),prior.nodes.get(0),
                prior.nodes.get(2))),5,both),"顺便改节点顺序");
        reject(()->CatalystEditorDraft.verifyImplicit(prior,next.withRecipes(new SerialRecipeConfiguration(next.recipes.groups)),
                5,both),"丢失逐槽候选");
        reject(()->CatalystEditorDraft.verifyImplicit(prior,next.withCatalystBindings(Collections.singletonList(
                binding(Collections.singletonMap("lens",at(6))))),5,both),"减少身份");
        reject(()->CatalystEditorDraft.verifyImplicit(prior,next.withCatalystBindings(Collections.singletonList(
                new Binding(5,"press",pair(6,7),Collections.singletonList("feed"),"out"))),5,both),"改变投入位置");
        reject(()->CatalystEditorDraft.verifyImplicit(prior,next.withCatalystBindings(Collections.singletonList(
                Binding.forSlots(5,"press",pair(6,7),"feed"))),5,both),"转换为独立模具");
        reject(()->CatalystEditorDraft.verifyImplicit(prior,next.withCatalystBindings(Arrays.asList(binding(pair(6,7)),
                binding(pair(3,4)))),5,both),"追加另一绑定");
        SerialRoute old=prior.withRecipes(null);
        reject(()->CatalystEditorDraft.verifyImplicit(old,old.withCatalystBindings(Collections.singletonList(
                new Binding(5,"press",pair(6,7),Collections.singletonList("feed~slot1"),"out","fake"))),5,both),
                "旧版序列化省略 setup 时仍不得新增显式关联");
        Binding other=new Binding(6,"other",pair(3,4),Collections.singletonList("other-feed"),"other-out");
        reject(()->CatalystEditorDraft.verifyImplicit(prior.withCatalystBindings(Arrays.asList(binding(pair(3,4)),other)),
                next.withCatalystBindings(Arrays.asList(binding(pair(6,7)),
                        new Binding(6,"other",pair(6,7),other.inputs,other.collection))),5,both),"另一条绑定同时修改");
        System.out.println("LegacyBindingRepairTest: "+checks+" checks passed");
    }
}
