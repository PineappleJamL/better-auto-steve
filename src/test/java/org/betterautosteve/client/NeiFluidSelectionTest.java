package org.betterautosteve.client;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 完整流体叶子路线的数量与漂移回归；生产显示反射另由NeiFluidReflectionTest覆盖。 */
public final class NeiFluidSelectionTest {
    private static final String WATER="5:water:null";
    private static final String DISTILLED="17:ic2distilledwater:null";
    private static int checks;
    private NeiFluidSelectionTest(){ }
    public static void main(String[] args)throws Exception {
        Fixture good=new Fixture();List<GenericMachineSelection> selected=good.capture();
        Fixture bounded=new Fixture();bounded.syntheticNanos=0;bounded.sourceCostNanos=100000000L;
        check(bounded.capture().size()==1,"100ms完整流体捕获保留全部证明且不受旧50ms限制");
        Fixture overBudget=new Fixture();overBudget.syntheticNanos=0;overBudget.sourceCostNanos=120000001L;
        check(overBudget.capture().size()==1,"完整捕获超过120ms仍凭完整核验发布，不按累计墙钟误停");
        check(overBudget.sourceChecks==1,"慢捕获仍执行最终来源验证，不跳过证明");
        Fixture lateWithinBudget=new Fixture();lateWithinBudget.syntheticNanos=0;lateWithinBudget.sourceCostNanos=100000000L;
        lateWithinBudget.sourceLate=()->lateWithinBudget.f.leafB.put("isFluidDisplay",false);
        try{lateWithinBudget.adapter.captureConfigurationRoutesFields(lateWithinBudget.f.screen,"late-budget");throw new AssertionError("更长流体预算不能洗白最后来源回调晚变");}
        catch(ReflectiveOperationException expected){checks++;}
        check(selected.size()==1,"完整树仅产生当前加工节点");
        GenericMachineSelection node=selected.get(0);
        check(node.inputsPerRun.equals(Collections.singletonMap("dust",2L)),"物品投入不混入mB或显示物品");
        check(node.fluidInputsMbPerRun.equals(Collections.singletonMap(WATER,1000L))&&node.requiresFluidConfiguration,"单份mB独立冻结，旧物品配置不授执行权");
        check(node.target==3&&node.outputPerRun==2&&node.runs==2,"原目标、产率、份数保持");
        Fixture scaled=new Fixture();
        scaled.f.b.put("multiplier",11L);
        scaled.bookmarkAmount=11000;
        scaled.f.root.put("requestedAmount",22L);
        scaled.f.root.put("producedAmount",22L);
        scaled.f.root.put("multiplier",11L);
        scaled.f.leafA.put("requestedAmount",22L);
        scaled.f.leafA.put("producedAmount",22L);
        scaled.f.leafB.put("requestedAmount",11000L);
        scaled.f.leafB.put("producedAmount",11000L);
        GenericMachineSelection scaledNode=scaled.capture().get(0);
        check(scaledNode.target==22&&scaledNode.runs==11&&scaledNode.fluidInputsMbPerRun.equals(Collections.singletonMap(WATER,1000L)),
                "整组书签 11000 mB 不会覆盖配方单份 1000 mB");
        scaled.bookmarkAmount=10999;
        reject(scaled);
        scaled.bookmarkAmount=11000;
        scaled.f.b.put("multiplier",12L);
        check(scaled.capture().get(0).runs==11,"书签倍率不能覆盖树上本节点的实际需求");
        scaled.f.b.put("multiplier",-1L);
        reject(scaled);
        scaled.f.b.put("multiplier",Long.MAX_VALUE);
        reject(scaled);
        Fixture inconsistent=new Fixture(){
            @Override public Object call(Object owner,String name,Object... args)throws ReflectiveOperationException{
                if(owner==f.b&&"getAmount".equals(name)&&args.length==0){return 1999L;}
                return super.call(owner,name,args);
            }
        };
        inconsistent.bookmarkAmount=8000;
        inconsistent.f.b.put("multiplier",2L);
        reject(inconsistent);
        Fixture alternatives=new Fixture();alternatives.f.recipe.put("ingredients",Arrays.asList(alternatives.f.raw("pam-flour",2),alternatives.f.raw(WATER,1)));
        @SuppressWarnings("unchecked") Map<String,Object> flour=(Map<String,Object>)((Object[])alternatives.f.actual.get("ingredients"))[0];
        flour.put("items",new NeiGenericMachineSelectionTest.Raw[]{alternatives.f.raw("pam-flour",2),alternatives.f.raw("dust",2)});
        check(alternatives.capture().get(0).inputsPerRun.equals(Collections.singletonMap("dust",2L)),"Pam canonical与树GT同槽两候选保留树具体身份");
        flour.put("items",new NeiGenericMachineSelectionTest.Raw[]{alternatives.f.raw("pam-flour",2),alternatives.f.raw("dust",2),alternatives.f.raw("dust",2)});
        check(alternatives.capture().get(0).inputsPerRun.equals(Collections.singletonMap("dust",2L)),"同槽重复显示不改变混合配方的投入或流体来源条件");
        Map<String,Object> board=alternatives.f.item("board",1);
        Map<String,Object> boardLeaf=new java.util.LinkedHashMap<String,Object>(alternatives.f.leafA);
        boardLeaf.put("ingrItem",board);boardLeaf.put("requestedAmount",2L);boardLeaf.put("producedAmount",2L);boardLeaf.put("multiplier",2L);
        alternatives.f.parents.put(boardLeaf,alternatives.f.root);
        alternatives.f.children.get(alternatives.f.root).add(boardLeaf);
        alternatives.f.math.put("items",Arrays.asList(alternatives.f.root,alternatives.f.leafA,alternatives.f.leafB,boardLeaf));
        alternatives.f.math.put("recipeIngredients",Arrays.asList(alternatives.f.a,alternatives.f.b,board));
        alternatives.f.recipe.put("ingredients",Arrays.asList(alternatives.f.raw("pam-flour",2),alternatives.f.raw(WATER,1),alternatives.f.raw("board",1)));
        alternatives.f.actual.put("ingredients",new Object[]{flour,alternatives.f.ingredient(WATER,1000),alternatives.f.ingredient("board",1)});
        Map<String,Long> expectedItems=new java.util.LinkedHashMap<String,Long>();expectedItems.put("dust",2L);expectedItems.put("board",1L);
        check(alternatives.capture().get(0).inputsPerRun.equals(expectedItems),"多槽配方保留固定原料并按同槽候选采用书签身份");
        waterAlternatives();
        circuitAssemblerSoldering();
        circuitWithFluidInputs();
        for(int kind=0;kind<6;kind++){
            Fixture bad=new Fixture();bad.f.recipe.put("ingredients",Arrays.asList(bad.f.raw("pam-flour",2),bad.f.raw(WATER,1)));
            @SuppressWarnings("unchecked") Map<String,Object> part=(Map<String,Object>)((Object[])bad.f.actual.get("ingredients"))[0];
            part.put("items",new NeiGenericMachineSelectionTest.Raw[]{bad.f.raw("pam-flour",2),bad.f.raw("dust",2)});
            if(kind==0){part.put("items",new NeiGenericMachineSelectionTest.Raw[]{bad.f.raw("pam-flour",2),bad.f.raw("dust",1)});}
            if(kind==1){part.put("items",new NeiGenericMachineSelectionTest.Raw[]{bad.f.raw("pam-flour",2),bad.f.raw("dust",2),bad.f.raw(WATER,2)});}
            if(kind==2){bad.f.recipe.put("ingredients",Arrays.asList(bad.f.raw("foreign",2),bad.f.raw(WATER,1)));}
            if(kind==3){bad.f.actual.put("ingredients",new Object[]{part,bad.f.ingredient("dust",2),bad.f.ingredient(WATER,1000)});}
            if(kind==4){part.put("chance",9999);}
            if(kind==5){bad.sourceKnown=false;}
            reject(bad);
        }
        NeiGenericMachineSelectionTest.Fixture itemOnly=new NeiGenericMachineSelectionTest.Fixture();
        itemOnly.recipe.put("ingredients",Arrays.asList(itemOnly.raw("pam-flour",2),itemOnly.raw("plate",3)));
        try{itemOnly.capture();throw new AssertionError("普通物品入口不继承流体替代授权");}catch(ReflectiveOperationException expected){checks++;}
        for(int kind=0;kind<9;kind++){
            Fixture bad=new Fixture();
            switch(kind){
                case 0:bad.f.leafB.put("isFluidDisplay",false);break;
                case 1:bad.f.leafB.put("requestedAmount",1999L);bad.f.leafB.put("producedAmount",1999L);break;
                case 2:bad.f.b.put("fluidCellAmount",1000);break;
                case 3:bad.f.b.put("factor",999L);break;
                case 4:bad.f.b.put("chance",9999L);break;
                case 5:bad.amount=999;break;
                case 6:bad.setActualAmount(999);break;
                case 7:bad.f.leafB.put("prefItem",bad.f.b);break;
                case 8:bad.f.recipe.put("ingredients",Arrays.asList(bad.f.raw("dust",2),bad.f.raw("different-fluid",1000)));break;
                default:throw new AssertionError();
            }
            reject(bad);
        }
        Fixture late=new Fixture();late.late=()->late.f.leafB.put("requestedAmount",1L);reject(late);
        Fixture old=new Fixture();
        try{old.adapter.captureMachineSelectionsFields(old.f.screen,"old-item-only");throw new AssertionError("旧物品树入口不能自动接受流体");}
        catch(ReflectiveOperationException expected){checks++;}
        System.out.println("NeiFluidSelectionTest: "+checks+" checks passed");
    }
    private static void reject(Fixture fixture)throws Exception {
        try{fixture.capture();throw new AssertionError("必须拒绝流体路线身份、mB、容器、结构或晚变");}
        catch(ReflectiveOperationException|IllegalArgumentException expected){checks++;}
    }
    @SuppressWarnings("unchecked")
    private static void waterAlternatives()throws Exception {
        for(int variant=0;variant<5;variant++){
            Fixture fixture=new Fixture();
            Map<String,Object> slot=(Map<String,Object>)((Object[])fixture.f.actual.get("ingredients"))[1];
            slot.put("items",new NeiGenericMachineSelectionTest.Raw[]{fixture.f.raw(DISTILLED,1000),fixture.f.raw(WATER,1)});
            slot.put("activeIndex",variant==1?1:0);
            Map<String,Long> row=new java.util.LinkedHashMap<>();
            row.put(WATER,1000L);
            row.put(DISTILLED,variant==3?999L:1000L);
            if(variant==4){row.put("4:lava:null",1000L);}
            Map<String,Object> tooltip=new java.util.LinkedHashMap<>();
            tooltip.put(DISTILLED,fixture.f.raw(DISTILLED,variant==3?999:1000));
            tooltip.put(WATER,fixture.f.raw(WATER,1));
            if(variant==4){tooltip.put("4:lava:null",fixture.f.raw("4:lava:null",1000));}
            fixture.f.b.put("permutations",tooltip);
            if(variant!=2){fixture.fluidChoices=Collections.singletonMap(WATER,row);}
            try{
                NeiPlanAdapter.RouteSelections captured=fixture.adapter.captureConfigurationRoutesFields(fixture.f.screen,"water");
                if(variant==3){throw new AssertionError("显示与原生候选身份或 mB 不符必须拒绝");}
                check(captured.machines.get(0).fluidInputsMbPerRun.equals(Collections.singletonMap(WATER,1000L)),
                        "轮播蒸馏水仍按树选水的原量配置");
                check(captured.plan.treeSteps.get(0).node.verifiedFluidAlternatives.equals(
                        Collections.singletonMap(WATER,variant==4?Arrays.asList(WATER,DISTILLED,"4:lava:null"):
                                Arrays.asList(WATER,DISTILLED))),
                        "NEI tooltip 候选按树选身份优先传入计划，不依赖 GT matcher 的候选证明");
            }catch(ReflectiveOperationException rejected){if(variant<3){throw rejected;}checks++;}
        }
    }
    @SuppressWarnings("unchecked")
    private static void circuitAssemblerSoldering()throws Exception {
        Fixture fixture=new Fixture();
        String lead="11:molten.lead:null",tin="10:molten.tin:null";
        fixture.f.recipe.put("handlerName","gt.recipe.circuitassembler");
        fixture.f.actual.put("handlerName","gt.recipe.circuitassembler");
        fixture.f.recipe.put("ingredients",Arrays.asList(fixture.f.raw("canonical-part",2),fixture.f.raw(lead,288)));
        fixture.f.b.put("identity",tin);
        fixture.f.b.put("factor",144L);
        fixture.f.b.put("itemStack",fixture.f.raw(tin,144));
        fixture.f.leafB.put("requestedAmount",288L);
        fixture.f.leafB.put("producedAmount",288L);
        Object[] slots=(Object[])fixture.f.actual.get("ingredients");
        Map<String,Object> itemSlot=(Map<String,Object>)slots[0];
        itemSlot.put("items",new NeiGenericMachineSelectionTest.Raw[]{fixture.f.raw("canonical-part",2),fixture.f.raw("dust",2)});
        Map<String,Object> slot=(Map<String,Object>)slots[1];
        slot.put("amount",288);
        slot.put("items",new NeiGenericMachineSelectionTest.Raw[]{fixture.f.raw(lead,288),fixture.f.raw(tin,144)});
        GenericMachineSelection selection=fixture.adapter.captureConfigurationRoutesFields(fixture.f.screen,"soldering").machines.get(0);
        check(selection.fluidInputsMbPerRun.equals(Collections.singletonMap(tin,144L))
                        &&selection.inputsPerRun.equals(Collections.singletonMap("dust",2L))&&fixture.sourceChecks==1,
                "书签代表为铅 288 mB，正式路线保留树选锡 144 mB 和物品变体，并核 GT 来源");
        slot.put("activeIndex",1);slot.put("amount",144);
        check(fixture.adapter.captureConfigurationRoutesFields(fixture.f.screen,"rotated-soldering").machines.get(0)
                .fluidInputsMbPerRun.equals(selection.fluidInputsMbPerRun),"轮播不改变树选流体和单次量");
        Map<String,Long> solders=new java.util.LinkedHashMap<>();
        solders.put(tin,144L);solders.put(lead,288L);
        fixture.fluidChoices=Collections.singletonMap(tin,solders);
        NeiPlanAdapter.RouteSelections captured=fixture.adapter.captureConfigurationRoutesFields(fixture.f.screen,"soldering-candidates");
        check(captured.plan.treeSteps.get(0).node.verifiedFluidAlternatives.equals(Collections.singletonMap(tin,Arrays.asList(tin,lead))),
                "同槽焊料各自的 mB 不同也应保留树选优先的候选顺序");
        check(captured.plan.treeSteps.get(0).node.alternativeFluidAmount(tin,tin)==144
                        &&captured.plan.treeSteps.get(0).node.alternativeFluidAmount(tin,lead)==288,
                "树选锡和替代铅各自使用原生配方的每份 mB");
        fixture.fluidChoices=Collections.emptyMap();
        slot.put("activeIndex",0);
        slot.put("items",new NeiGenericMachineSelectionTest.Raw[]{fixture.f.raw(tin,144)});
        fixture.f.b.put("permutations",Collections.singletonMap(tin,fixture.f.raw(tin,144)));
        org.betterautosteve.plan.ExecutionPlan logistics=fixture.adapter.captureLogisticsFields(fixture.f.screen,"tin-only").routes.plan;
        check(logistics.unavailableRecipes.isEmpty()&&logistics.treeSteps.get(0).node.verifiedFluidAlternatives.isEmpty()
                        &&logistics.treeSteps.get(0).node.fluidInputsMbPerRun.equals(Collections.singletonMap(tin,144L)),
                "物化和气泡均为锡时，键中铅 288 mB 不能阻断或扩大锡 144 mB 的授权");
        fixture.f.b.put("permutations",Collections.singletonMap(tin,fixture.f.raw(tin,145)));
        check(fixture.adapter.captureLogisticsFields(fixture.f.screen,"wrong-mb").routes.plan.unavailableRecipes.containsKey(0),
                "同一液体的气泡 mB 与树选单份量不符时不生产");
        fixture.f.b.remove("permutations");
        slot.put("items",new NeiGenericMachineSelectionTest.Raw[]{fixture.f.raw("dust",144)});
        check(fixture.adapter.captureLogisticsFields(fixture.f.screen,"wrong-unit").routes.plan.unavailableRecipes.containsKey(0),
                "物品件数不能充当 mB");
        for(int variant=0;variant<3;variant++){
            slot.put("activeIndex",0);slot.put("amount",288);
            slot.put("items",new NeiGenericMachineSelectionTest.Raw[]{fixture.f.raw(lead,288),fixture.f.raw(tin,variant==0?145:144)});
            fixture.f.recipe.put("ingredients",Arrays.asList(fixture.f.raw("canonical-part",2),fixture.f.raw(lead,variant==1?287:288)));
            fixture.sourceKnown=variant!=2;
            try{fixture.adapter.captureConfigurationRoutesFields(fixture.f.screen,"invalid-soldering");
                throw new AssertionError("候选mB、原键mB或原始来源缺失必须拒绝："+variant);
            }catch(ReflectiveOperationException expected){checks++;}
        }
    }
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
    private static void rejectConfiguration(Fixture fixture,String message)throws Exception {
        try{fixture.adapter.captureConfigurationRoutesFields(fixture.f.screen,"rejected");throw new AssertionError(message);}
        catch(ReflectiveOperationException|IllegalArgumentException expected){checks++;}
    }
    private static void circuitWithFluidInputs()throws Exception {
        String circuit="30:gregtech:gt.integrated_circuit:24:null";
        String catalyst="23:gregtech:gt.metaitem.01:24500:null";
        for(boolean reordered:new boolean[]{false,true}){
            Fixture fixture=new Fixture();
            fixture.f.recipe.put("handlerName","gt.recipe.largechemicalreactor");
            fixture.f.actual.put("handlerName","gt.recipe.largechemicalreactor");
            Map<String,Object> condition=fixture.f.item(circuit,0);
            condition.put("itemStack",fixture.f.raw(circuit,0));
            Map<String,Object> selectedCatalyst=fixture.f.item(catalyst,0);
            selectedCatalyst.put("itemStack",fixture.f.raw(catalyst,0));
            selectedCatalyst.put("permutations",Collections.singletonMap(catalyst,fixture.f.raw(catalyst,0)));
            fixture.sourceCatalysts=Collections.singletonMap(catalyst,1L);
            fixture.f.recipe.put("ingredients",Arrays.asList(fixture.f.raw(circuit,0),fixture.f.raw(catalyst,0),
                    fixture.f.raw("dust",2),fixture.f.raw(WATER,1000)));
            List<Object> bookmarks=new java.util.ArrayList<>(Arrays.asList(condition,selectedCatalyst,fixture.f.a,fixture.f.b));
            List<Object> parts=new java.util.ArrayList<>(Arrays.asList(fixture.f.ingredient(circuit,0),
                    fixture.f.ingredient(catalyst,0),fixture.f.ingredient("dust",2),fixture.f.ingredient(WATER,1000)));
            if(reordered){
                Collections.reverse(bookmarks);
                Collections.reverse(parts);
            }
            fixture.f.math.put("recipeIngredients",bookmarks);
            fixture.f.actual.put("ingredients",parts.toArray());
            NeiPlanAdapter.RouteSelections captured=fixture.adapter.captureConfigurationRoutesFields(fixture.f.screen,"circuit-fluid");
            check(captured.circuitDefaults.equals(Collections.singletonMap(0,24))
                            &&captured.machines.get(0).inputsPerRun.equals(Collections.singletonMap("dust",2L))
                            &&captured.plan.treeSteps.get(0).node.catalysts.equals(Collections.singletonMap(catalyst,1L))
                            &&captured.machines.get(0).fluidInputsMbPerRun.equals(Collections.singletonMap(WATER,1000L)),
                    "零消耗电路和催化剂与流体及物品同配方时分别核对");
            Object[] originalParts=(Object[])fixture.f.actual.get("ingredients");
            List<Object> withoutFluid=new java.util.ArrayList<>();
            for(Object part:originalParts){
                NeiGenericMachineSelectionTest.Raw[] choices=(NeiGenericMachineSelectionTest.Raw[])
                        ((Map<?,?>)part).get("items");
                if(!WATER.equals(choices[0].identity)){withoutFluid.add(part);}
            }
            fixture.f.actual.put("ingredients",withoutFluid.toArray());
            rejectConfiguration(fixture,"缺少正规流体槽映射仍须拒绝");
            fixture.f.actual.put("ingredients",originalParts);
            fixture.amount=0;
            rejectConfiguration(fixture,"零mB正规流体显示仍须拒绝");
            fixture.amount=999;
            rejectConfiguration(fixture,"流体显示mB与原生物化槽不符仍须拒绝");
            fixture.amount=1000;
            condition.put("itemStack",fixture.f.raw("30:gregtech:gt.integrated_circuit:23:null",0));
            rejectConfiguration(fixture,"电路身份不符必须拒绝");
        }
    }
    static class Fixture implements NeiPlanAdapter.Access {
        final NeiGenericMachineSelectionTest.Fixture f=new NeiGenericMachineSelectionTest.Fixture();
        final NeiPlanAdapter.Access delegate=(NeiPlanAdapter.Access)(Object)f.access;
        final NeiPlanAdapter adapter=new NeiPlanAdapter(this);
        Map<String,Map<String,Long>> fluidChoices=Collections.emptyMap();
        long amount=1000,bookmarkAmount=-1;int displays;Runnable late,sourceLate;int classificationReadDelayMillis,materializedRecipeDelayMillis;boolean delayedClassificationRead,delayedMaterializedRecipe;
        long syntheticNanos=-1,sourceCostNanos;
        @Override public long nanoTime(){return syntheticNanos<0?System.nanoTime():syntheticNanos;}
        boolean sourceKnown=true,sourceValid=true;int sourceChecks;
        NeiPlanAdapter.SourceProof sourceProofOverride;
        Map<String,Long> sourceCatalysts=Collections.emptyMap();
        Fixture(){
            f.b.put("identity",WATER);f.b.put("factor",1000L);f.b.put("fluid",true);f.b.put("itemStack",f.raw(WATER,1));
            f.recipe.put("ingredients",Arrays.asList(f.raw("dust",2),f.raw(WATER,1)));
            f.leafB.put("requestedAmount",2000L);f.leafB.put("producedAmount",2000L);f.leafB.put("isFluidDisplay",true);
            f.actual.put("ingredients",new Object[]{f.ingredient("dust",2),f.ingredient(WATER,1000)});
        }
        @SuppressWarnings("unchecked")
        void setActualAmount(int value){((Map<String,Object>)((Object[])f.actual.get("ingredients"))[1]).put("amount",value);}
        List<GenericMachineSelection> capture()throws ReflectiveOperationException{return adapter.captureFluidMachineSelectionsFields(f.screen,"fluid-snapshot");}
        public Object field(Object owner,String name)throws ReflectiveOperationException{
            if(owner==f.leafB&&name.equals("isFluidDisplay")&&!delayedClassificationRead&&classificationReadDelayMillis>0){
                delayedClassificationRead=true;delay(classificationReadDelayMillis);
            }
            return delegate.field(owner,name);
        }
        public Object call(Object owner,String name,Object...args)throws ReflectiveOperationException{
            if(owner==f.b&&name.equals("getAmount")&&args.length==0&&f.b.containsKey("multiplier")){
                return ((Number)f.b.get("factor")).longValue()*((Number)f.b.get("multiplier")).longValue();
            }
            return delegate.call(owner,name,args);
        }
        public Map<String,Object> stack(Object bookmark)throws ReflectiveOperationException{return delegate.stack(bookmark);}
        public boolean fluid(Object bookmark)throws ReflectiveOperationException{return delegate.fluid(bookmark);}
        public boolean rawHasContainer(Object bookmark)throws ReflectiveOperationException{return delegate.rawHasContainer(bookmark);}
        public Object itemStack(Object bookmark)throws ReflectiveOperationException{return delegate.itemStack(bookmark);}
        public Object materializedRecipe(Object recipe)throws ReflectiveOperationException{
            if(!delayedMaterializedRecipe&&materializedRecipeDelayMillis>0){delayedMaterializedRecipe=true;delay(materializedRecipeDelayMillis);}
            return delegate.materializedRecipe(recipe);
        }
        public NeiPlanAdapter.SourceProof fluidRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,Map<String,Long> outputs){
            if(syntheticNanos>=0){syntheticNanos+=sourceCostNanos;}
            if(!sourceKnown){return null;}
            if(sourceProofOverride!=null){return sourceProofOverride;}
            return new NeiPlanAdapter.SourceProof(){
                @Override public void verify()throws ReflectiveOperationException{
                    sourceChecks++;if(sourceLate!=null){sourceLate.run();}
                    if(!sourceValid){throw new ReflectiveOperationException("测试原配方来源已变化");}
                }
                @Override public Map<String,Map<String,Long>> verifiedFluidAlternatives(){return fluidChoices;}
            };
        }
        @Override public NeiPlanAdapter.SourceProof fluidRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,
                Map<String,Long> outputs,Map<String,Long> fluidOutputs,Map<String,Long> catalysts)throws ReflectiveOperationException {
            return sourceCatalysts.equals(catalysts)?fluidRecipeSource(recipe,items,fluids,outputs):null;
        }
        public Map<String,Object> rawValue(Object raw)throws ReflectiveOperationException{
            NeiGenericMachineSelectionTest.Raw value=(NeiGenericMachineSelectionTest.Raw)raw;
            if(WATER.equals(value.identity)){throw new ReflectiveOperationException("普通物品身份读取了流体槽");}
            return delegate.rawValue(raw);
        }
        public NeiPlanAdapter.RawStack rawStack(Object stack)throws ReflectiveOperationException{return delegate.rawStack(stack);}
        public NeiPlanAdapter.FluidDisplay fluidDisplay(Object stack){
            if(++displays==16&&late!=null){late.run();}
            NeiGenericMachineSelectionTest.Raw raw=(NeiGenericMachineSelectionTest.Raw)stack;
            if(raw.identity.equals(DISTILLED)){return new NeiPlanAdapter.FluidDisplay("ic2distilledwater",raw.stackSize);}
            if(raw.identity.equals("11:molten.lead:null")){return new NeiPlanAdapter.FluidDisplay("molten.lead",raw.stackSize);}
            if(raw.identity.equals("10:molten.tin:null")){return new NeiPlanAdapter.FluidDisplay("molten.tin",raw.stackSize);}
            if(raw.identity.equals("4:lava:null")){return new NeiPlanAdapter.FluidDisplay("lava",raw.stackSize);}
            return raw.identity.equals(WATER)
                    ?new NeiPlanAdapter.FluidDisplay("water",bookmarkAmount>=0&&stack==f.b.get("itemStack")?bookmarkAmount:amount):null;
        }
        private void delay(int milliseconds){if(syntheticNanos>=0){syntheticNanos+=milliseconds*1000000L;return;}try{Thread.sleep(milliseconds);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IllegalStateException("测试延迟被中断",interrupted);}}
    }
}
