package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 隔离书签组 28 的完整电路组装机树。配方键、原生槽和书签可以分别排序。 */
public final class NeiInputOrderTest {
    private static final String ALLOY="21:molten.solderingalloy:null", TIN="10:molten.tin:null";
    private static final String CATALYST_REPRESENTATIVE="23:bartworks:gt.bwMetaGeneratedlens:4:null";
    private static final String CATALYST_SELECTED="23:gregtech:gt.metaitem.01:24500:null";
    private static int checks;

    public static void main(String[] args)throws Exception {
        representativeOnlyRows();
        for(String recipeFluid:Arrays.asList("16:molten.aluminium:null","11:molten.lead:null")){
            for(boolean reordered:new boolean[]{false,true}){
                NeiFluidSelectionTest.Fixture access=new NeiFluidSelectionTest.Fixture(){
                    @Override public NeiPlanAdapter.FluidDisplay fluidDisplay(Object stack){
                        NeiGenericMachineSelectionTest.Raw raw=(NeiGenericMachineSelectionTest.Raw)stack;
                        return ALLOY.equals(raw.identity)?new NeiPlanAdapter.FluidDisplay("molten.solderingalloy",raw.stackSize)
                                :"16:molten.aluminium:null".equals(raw.identity)?new NeiPlanAdapter.FluidDisplay("molten.aluminium",raw.stackSize)
                                :super.fluidDisplay(stack);
                    }
                    @Override public NeiPlanAdapter.SourceProof fluidRecipeSource(Object recipe,Map<String,Long> items,
                            Map<String,Long> fluids,Map<String,Long> outputs,Map<String,Long> fluidOutputs,
                            Map<String,Long> catalysts,Map<String,Long> outputCandidates){
                        sourceChecks++;
                        if(!catalysts.equals(Collections.singletonMap(CATALYST_SELECTED,1L))||!outputCandidates.isEmpty()){return null;}
                        return new NeiPlanAdapter.SourceProof(){@Override public void verify(){ }};
                    }
                };
                NeiGenericMachineSelectionTest.Fixture f=access.f;
                f.recipe.put("handlerName","gt.recipe.circuitassembler");
                f.actual.put("handlerName","gt.recipe.circuitassembler");
                String output=item(32080);
                f.output.put("identity",output);f.output.put("itemStack",f.raw(output,1));f.output.put("factor",1L);
                f.recipe.put("result",f.raw(output,0));f.actual.put("results",new Object[]{f.ingredient(output,1)});
                f.root.put("requestedAmount",1L);f.root.put("producedAmount",1L);f.root.put("multiplier",1L);
                List<Object> key=new ArrayList<>(),bookmarks=new ArrayList<>(),parts=new ArrayList<>(),tree=new ArrayList<>();
                for(int id:new int[]{19308,32024,32026,32027,32045,32106}){key.add(f.raw(item(id),id==19308?4:1));}
                key.add(f.raw(recipeFluid,288));key.add(f.raw(CATALYST_REPRESENTATIVE,0));f.recipe.put("ingredients",key);
                tree.add(f.root);f.parents.clear();f.children.get(f.root).clear();
                Map<String,Long> required=new LinkedHashMap<>();
                for(int id:new int[]{32106,32045,32024,32027,32026,19308,0,9999}){
                    boolean fluid=id==0;
                    boolean catalyst=id==9999;
                    String identity=fluid?ALLOY:catalyst?CATALYST_SELECTED:item(id);
                    int amount=fluid?72:catalyst?0:id==19308?4:1;
                    if(!fluid&&!catalyst){required.put(identity,(long)amount);}
                    Map<String,Object> bookmark=f.item(identity,amount);
                    bookmark.put("fluid",fluid);bookmark.put("itemStack",f.raw(identity,amount));
                    Map<String,Object> part=f.ingredient(fluid?recipeFluid:catalyst?CATALYST_SELECTED:identity,fluid?288:amount);
                    Map<String,Object> choices=new LinkedHashMap<>();
                    if(fluid){choices.put(recipeFluid,f.raw(recipeFluid,288));choices.put(TIN,f.raw(TIN,144));}
                    choices.put(identity,f.raw(identity,amount));
                    part.put("items",choices.values().toArray());bookmark.put("permutations",choices);
                    parts.add(part);bookmarks.add(bookmark);
                    if(!catalyst){
                        Map<String,Object> leaf=new LinkedHashMap<>(f.leafA);
                        leaf.put("ingrItem",bookmark);leaf.put("requestedAmount",(long)amount);leaf.put("producedAmount",(long)amount);
                        leaf.put("multiplier",1L);leaf.put("isFluidDisplay",fluid);
                        tree.add(leaf);f.children.get(f.root).add(leaf);f.parents.put(leaf,f.root);
                    }
                }
                f.math.put("items",tree);f.math.put("recipeIngredients",bookmarks);
                if(reordered){Collections.rotate(parts,2);Collections.reverse(bookmarks);}
                f.actual.put("ingredients",parts.toArray());
                ExecutionPlan.Node node=access.adapter.captureConfigurationRoutesFields(f.screen,"group-28").plan.treeSteps.get(0).node;
                check(node.output.equals(output)&&node.target==1&&node.inputsPerRun.equals(required));
                check(node.fluidInputsMbPerRun.equals(Collections.singletonMap(ALLOY,72L)));
                check(node.verifiedFluidAlternatives.get(ALLOY).equals(Arrays.asList(ALLOY,TIN,recipeFluid)));
                check(node.alternativeFluidAmount(ALLOY,TIN)==144&&node.alternativeFluidAmount(ALLOY,recipeFluid)==288);
                check(node.catalysts.equals(Collections.singletonMap(CATALYST_SELECTED,1L)));
                check(access.sourceChecks==1);
                key.set(0,f.raw(item(19308),3));
                reject(access,"原始数量错误");
                key.set(0,f.raw(item(19308),4));
                key.set(6,f.raw(recipeFluid,287));
                reject(access,"流体原生数量错误");
                key.set(6,f.raw(recipeFluid,288));
                bookmarks.set(1,bookmarks.get(2));
                reject(access,"书签重复且缺少一个原生槽");
            }
    }
        System.out.println("NeiInputOrderTest: "+checks+" checks passed");
    }

    private static void representativeOnlyRows()throws Exception {
        NeiGenericMachineSelectionTest.Fixture f=new NeiGenericMachineSelectionTest.Fixture();
        f.recipe.put("ingredients",Arrays.asList(f.raw("rep-a",2),f.raw("rep-b",2)));
        f.b.put("factor",2L);f.leafB.put("requestedAmount",4L);f.leafB.put("producedAmount",4L);
        f.a.put("permutations",Collections.singletonMap("dust",f.raw("dust",2)));
        f.b.put("permutations",Collections.singletonMap("plate",f.raw("plate",2)));
        f.math.put("recipeIngredients",Arrays.asList(f.b,f.a));
        f.actual.put("ingredients",new Object[]{f.ingredient("rep-a",2),f.ingredient("rep-b",2)});
        check(f.adapter.captureLogisticsFields(f.screen,"ambiguous").routes.plan.unavailableRecipes.containsKey(0));
        f.actual.put("ingredients",new Object[]{f.ingredient("plate",2),f.ingredient("rep-a",2)});
        ExecutionPlan unique=f.adapter.captureLogisticsFields(f.screen,"unique").routes.plan;
        check(unique.unavailableRecipes.isEmpty()&&unique.treeSteps.get(0).node.verifiedItemAlternatives.isEmpty());
        f.actual.put("ingredients",new Object[]{f.ingredient("plate",2),f.ingredient("foreign",2)});
        check(f.adapter.captureLogisticsFields(f.screen,"missing-row").routes.plan.unavailableRecipes.containsKey(0));
        f.actual.put("ingredients",new Object[]{f.ingredient("plate",2),f.ingredient("plate",2)});
        check(f.adapter.captureLogisticsFields(f.screen,"duplicate-row").routes.plan.unavailableRecipes.containsKey(0));
        f.actual.put("ingredients",new Object[]{f.ingredient("plate",2),f.ingredient("rep-a",1)});
        check(f.adapter.captureLogisticsFields(f.screen,"wrong-amount").routes.plan.unavailableRecipes.containsKey(0));
    }

    private static String item(int damage){
        return "23:gregtech:gt.metaitem."+(damage==19308?"02":"03")+":"+damage+":null";
    }
    private static void check(boolean result){if(!result){throw new AssertionError("组 28 订单或候选用量改变");}checks++;}
    private static void reject(NeiFluidSelectionTest.Fixture fixture,String reason)throws Exception {
        try{fixture.adapter.captureConfigurationRoutesFields(fixture.f.screen,"invalid");throw new AssertionError(reason);}
        catch(ReflectiveOperationException expected){checks++;}
    }
}
