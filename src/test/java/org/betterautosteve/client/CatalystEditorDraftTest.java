package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteStore;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class CatalystEditorDraftTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String FLUID="12:molten.glass:null";
    private static final String MOLD="gregtech:gt.metaitem.01@32307",TUBE="gregtech:gt.metaitem.03@32012";
    private static final int[] MACHINE={0,1,64,0,1};
    private static int checks;

    public static void main(String[] args)throws Exception {
        independentOnEmptyRoute();
        nativeReceiptsAndCancel();
        insertBeforeExistingInput();
        legacyBindingRequiresEdit();
        System.out.println("CatalystEditorDraftTest: "+checks+" checks passed");
    }

    private static void independentOnEmptyRoute()throws Exception {
        ExecutionPlan.Node recipe=solidifier();
        ExecutionPlan plan=compile(recipe);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.emptyList())
                .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
        CatalystEditorDraft edit=new CatalystEditorDraft(route,plan,"setup");
        edit.chooseRecipe(recipe);
        check(CatalystEditorDraft.supports(recipe)&&edit.machine()==null,"纯流体配方无步骤也可打开选槽");
        int[] picked=MACHINE.clone();
        String selecting=edit.beginSlotSelection(picked);
        picked[1]=2;
        check(MOLD.equals(selecting)&&edit.slotSelectionPosition()[1]==1&&edit.slots.isEmpty(),"点选不产生机器槽位凭证");
        edit.confirmSlot(selecting,at(1,6));
        SerialRoute saved=edit.apply(route,setup("setup"));
        saved=SerialRecipeEditor.associate(plan,saved,recipe.id,Collections.singletonList("setup"));
        CatalystRouteBindings.Binding binding=saved.catalystBindings.get(0);
        check(saved.nodes.size()==1&&binding.independent()&&binding.inputs.isEmpty()&&binding.collection==null,
                "配方没有投收节点，可独立保存真实模具槽");
        check(CatalystEditorDraft.submittedRecipe(saved,"setup",recipe.id)==recipe.id,
                "真正的保存请求携带当前配方 ID");
        expectState(()->CatalystEditorDraft.submittedRecipe(route,"setup",recipe.id),"未分组的草稿不能提交保存");
        final SerialRoute submitted=saved;
        expectState(()->CatalystEditorDraft.submittedRecipe(submitted,"setup",-1),"拒绝没有确定配方的保存请求");
        expectState(()->CatalystEditorDraft.submittedRecipe(submitted,"setup",recipe.id+1),"拒绝其它配方的保存请求");
        Path directory=Files.createTempDirectory(Paths.get("build"),"catalyst-editor-");
        SerialRouteStore.write(directory,plan,saved);
        SerialRoute read=SerialRouteStore.read(directory,plan,"world",PLAYER,0);
        CatalystEditorDraft reopened=new CatalystEditorDraft(read,plan,"setup");
        check(!reopened.dirty&&!reopened.differsFrom(saved)&&reopened.slots.get(MOLD).sameInventorySlot(at(1,6))
                &&reopened.problem().isEmpty(),"仅含催化剂节点的配置可重开");
        SerialRoute removed=SerialRouteGraph.replace(saved,saved.nodes.get(0),null);
        check(removed.nodes.isEmpty()&&removed.catalystBindings.isEmpty(),"删除独立节点只移除该绑定");
    }

    private static void nativeReceiptsAndCancel(){
        Map<String,Long> catalysts=new LinkedHashMap<>();
        catalysts.put("mold",1L);catalysts.put("lens",1L);
        ExecutionPlan.Node recipe=itemRecipe(catalysts);
        ExecutionPlan plan=compile(recipe);
        SerialRoute route=route(setup("setup"));
        CatalystEditorDraft draft=new CatalystEditorDraft(route,plan,"setup");
        draft.chooseRecipe(recipe);
        String first=draft.beginSlotSelection(MACHINE);
        expectInvalid(()->draft.confirmSlot("lens",at(1,7)),"不能跳过当前催化剂");
        expectInvalid(()->draft.confirmSlot(first,Endpoint.inventory("other-world",0,1,64,0,12,6,1)),"旧世界回执无效");
        expectInvalid(()->draft.confirmSlot(first,at(1,6).inventorySlot(12,6,2)),"回执须匹配已认证的选机面");
        String next=draft.confirmSlot(first,at(1,6));
        check("lens".equals(next)&&draft.slots.isEmpty()&&!draft.problem().isEmpty(),"首个回执只推进选槽");
        expectInvalid(()->draft.confirmSlot(next,at(1,6)),"同一输入槽不能绑定两种催化剂");
        expectInvalid(()->draft.confirmSlot(next,at(2,7)),"另一个机器的确认不能带入");
        expectInvalid(()->draft.confirmSlot(next,at(1,7).inventorySlot(10,7,1)),"换槽窗口的原生库存布局必须相同");
        draft.cancelSlotSelection();
        expectInvalid(()->draft.confirmSlot(next,at(1,7)),"取消后不能消费迟到回执");
        check(draft.slots.isEmpty()&&route.catalystBindings.isEmpty(),"取消选槽不会保存部分选择");
        draft.confirmSlot(draft.beginSlotSelection(MACHINE),at(1,6));
        check(draft.confirmSlot(next,at(1,7))==null&&draft.slots.size()==2,"最后一个回执确认后才更新草稿");
        SerialRoute saved=draft.apply(route,setup("setup"));
        CatalystEditorDraft reopened=new CatalystEditorDraft(saved,plan,"setup");
        int[] another={0,2,64,0,1};
        reopened.confirmSlot(reopened.beginSlotSelection(another),at(2,6));
        reopened.cancelSlotSelection();
        check(!reopened.differsFrom(saved)&&reopened.machine().x==1,"更换机器后取消可恢复原槽");
        reopened.confirmSlot(reopened.beginSlotSelection(another),at(2,6));
        reopened.confirmSlot(next,at(2,7));
        check(reopened.differsFrom(saved)&&!SerialEditorDraft.sameRoute(saved,reopened.apply(saved,setup("setup"))),
                "只修改催化剂槽也能识别异步提交差异");
    }

    private static void insertBeforeExistingInput(){
        ExecutionPlan.Node recipe=solidifier();
        ExecutionPlan.Node otherRecipe=new ExecutionPlan.Node(0,"other","other",1,1,Collections.singletonMap("ore",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("grouped",Arrays.asList(recipe,otherRecipe),Arrays.asList(recipe.id,0));
        SerialRoute.Node feed=new SerialRoute.Node("fluid-in",SerialRoute.Kind.FLUID_INPUT,FLUID,144,null,
                new GenericFluidPort.Address("world",0,1,64,0,1));
        SerialRoute.Node other=new SerialRoute.Node("other",SerialRoute.Kind.ITEM_INPUT,"ore",1,at(2,5),null);
        SerialRoute.Node out=new SerialRoute.Node("tube-out",SerialRoute.Kind.ITEM_OUTPUT,TUBE,1,at(1,9),null);
        Group solidifier=new Group(recipe.id,recipe.recipeKey,Arrays.asList(feed.id,out.id),Collections.emptyMap());
        Group unrelated=new Group(0,otherRecipe.recipeKey,Collections.singletonList(other.id),Collections.emptyMap());
        SerialRoute route=route(feed,other,out).withRecipes(new SerialRecipeConfiguration(Arrays.asList(solidifier,unrelated)));
        CatalystEditorDraft edit=new CatalystEditorDraft(route,plan,"setup");
        edit.chooseRecipe(recipe);
        edit.confirmSlot(edit.beginSlotSelection(MACHINE),at(1,6));
        SerialRoute.Node setup=setup("setup");
        SerialRoute saved=edit.apply(route,setup);
        check(saved.nodes.equals(Arrays.asList(setup,feed,other,out)),"后加模具在已配置的流体投入前，保留其余步骤顺序和身份");
        check(saved.recipes==route.recipes,"只保存模具时不重算其它投收或容量数据");
        SerialRoute associated=SerialRecipeEditor.associate(plan,saved,recipe.id,Collections.singletonList(setup.id));
        SerialRoute manual=SerialRecipeEditor.move(associated,setup.id,1);
        CatalystEditorDraft reopen=new CatalystEditorDraft(manual,plan,setup.id);
        reopen.confirmSlot(reopen.beginSlotSelection(MACHINE),at(1,7));
        SerialRoute changed=reopen.apply(manual,setup);
        check(changed.nodes.equals(manual.nodes)&&CatalystEditorDraft.binding(changed,setup.id).catalystSlots.get(MOLD).slot==7,
                "修改旧模具槽位不覆盖手动顺序");

        SerialRoute.Node mode=new SerialRoute.Node("mode",SerialRoute.Kind.SET_CIRCUIT,null,10,null,null);
        SerialRoute.Node earlier=setup("earlier");
        Group partial=solidifier.withNodes(Arrays.asList(mode.id,earlier.id,out.id));
        SerialRoute partialRoute=route(other,mode,earlier,out).withRecipes(new SerialRecipeConfiguration(Arrays.asList(partial,unrelated)));
        check(SerialRecipeEditor.visible(partialRoute,recipe.id,setup).nodes.equals(Arrays.asList(mode,earlier,setup,out)),
                "尚未配置投入时，新模具草稿也应跟在电路和已有模具后，排在输出前");
        Group custom=solidifier.withNodes(Arrays.asList(mode.id,out.id,earlier.id,feed.id));
        SerialRoute reordered=route(other,mode,out,earlier,feed).withRecipes(new SerialRecipeConfiguration(Arrays.asList(custom,unrelated)));
        check(edit.apply(reordered,setup).nodes.equals(Arrays.asList(other,mode,out,earlier,setup,feed)),
                "手调输出位置后新增模具仍排在旧模具之后、首次投入之前");
        SerialRoute inserted=edit.apply(partialRoute,setup);
        check(inserted.nodes.equals(Arrays.asList(other,mode,earlier,setup,out)),"多个模具保持添加顺序，不移动其它配方");
        SerialRoute.Node next=new SerialRoute.Node("next",SerialRoute.Kind.SET_CIRCUIT,null,2,null,null);
        SerialRoute grouped=SerialRecipeEditor.associate(plan,inserted,recipe.id,Collections.singletonList(setup.id));
        check(SerialRecipeEditor.visible(grouped,recipe.id,next).nodes.equals(Arrays.asList(next,mode,earlier,setup,out)),
                "后加电路草稿显示为配方第一步");
        SerialRoute added=SerialRecipeEditor.associate(plan,SerialRouteGraph.replace(grouped,null,next),recipe.id,
                Collections.singletonList(next.id));
        check(added.nodes.equals(Arrays.asList(other,next,mode,earlier,setup,out))
                &&added.recipes.group(recipe.id).nodeIds.equals(Arrays.asList("next","mode","earlier","setup","tube-out")),
                "新电路只插入当前配方首位，旧电路和模具顺序不变");
        SerialRoute adjusted=SerialRecipeEditor.move(added,next.id,1);
        check(SerialRecipeEditor.associate(plan,adjusted,recipe.id,Collections.emptyList()).nodes.equals(adjusted.nodes),
                "编辑旧电路不挪回首位");
    }

    private static void legacyBindingRequiresEdit(){
        ExecutionPlan.Node recipe=itemRecipe(Collections.singletonMap("mold",1L));
        ExecutionPlan plan=compile(recipe);
        SerialRoute.Node setup=setup("setup");
        SerialRoute route=route(setup,
                new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"ore",1,at(1,5),null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,at(1,9),null))
                .withCatalystBindings(Collections.singletonList(new CatalystRouteBindings.Binding(0,recipe.recipeKey,
                        Collections.singletonMap("mold",at(1,6)),Collections.singletonList("feed"),"out",setup.id)));
        CatalystEditorDraft reopened=new CatalystEditorDraft(route,plan,setup.id);
        check(!reopened.differsFrom(route)&&reopened.apply(route,setup)==route,"查看或直接保存旧配置时保留明确的投收授权");
        reopened.confirmSlot(reopened.beginSlotSelection(MACHINE),at(1,6));
        check(reopened.differsFrom(route)&&reopened.apply(route,setup).catalystBindings.get(0).independent(),
                "明确重选槽后可将旧绑定另存为独立配置");
    }

    private static ExecutionPlan.Node solidifier(){
        return new ExecutionPlan.Node(25,"gt.recipe.fluidsolidifier",TUBE,2,1,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonMap(FLUID,144L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.singletonMap(MOLD,1L));
    }
    private static ExecutionPlan.Node itemRecipe(Map<String,Long> catalysts){
        return new ExecutionPlan.Node(0,"press","plate",2,1,Collections.singletonMap("ore",1L),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,catalysts);
    }
    private static ExecutionPlan compile(ExecutionPlan.Node recipe){
        return ExecutionPlan.compile("current",Collections.singletonList(recipe),Collections.singletonList(recipe.id));
    }
    private static SerialRoute.Node setup(String id){return new SerialRoute.Node(id,SerialRoute.Kind.BIND_CATALYST,null,0,null,null);}
    private static SerialRoute route(SerialRoute.Node... nodes){return new SerialRoute("world",PLAYER,0,Arrays.asList(nodes));}
    private static Endpoint at(int x,int slot){return Endpoint.inventory("world",0,x,64,0,12,slot,1);}
    private static void expectInvalid(Runnable action,String note){
        try{action.run();throw new AssertionError(note);}
        catch(IllegalArgumentException expected){checks++;}
    }
    private static void expectState(Runnable action,String note){
        try{action.run();throw new AssertionError(note);}
        catch(IllegalStateException expected){checks++;}
    }
    private static void check(boolean result,String note){if(!result){throw new AssertionError(note);}checks++;}
}
