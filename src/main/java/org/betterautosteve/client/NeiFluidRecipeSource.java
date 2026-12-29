package org.betterautosteve.client;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.stream.Stream;

/** 按已选NEI投影串行穷尽有界候选，从显示前GT来源证明完整语义。 */
final class NeiFluidRecipeSource {
    interface Proof extends NeiPlanAdapter.SourceProof { }
    private static final int MAX_HANDLERS=512,MAX_CANDIDATES=4096;
    // 原来源字段及候选有明确上限，80ms只触发慢读取诊断。
    private static final long MAX_CAPTURE_NANOS=80000000L;
    private static volatile long lastSlowReport;
    private NeiFluidRecipeSource() { }
    static Proof capture(Object recipeId, NeiPlanAdapter.Access access, Map<String,Long> items,
            Map<String,Long> fluids, Map<String,Long> outputs) throws ReflectiveOperationException {
        return capture(recipeId,access,items,fluids,outputs,java.util.Collections.<String,Long>emptyMap());
    }
    static Proof capture(Object recipeId, NeiPlanAdapter.Access access, Map<String,Long> items,
            Map<String,Long> fluids, Map<String,Long> outputs, Map<String,Long> fluidOutputs) throws ReflectiveOperationException {
        return capture(recipeId,access,items,fluids,outputs,fluidOutputs,java.util.Collections.emptyMap());
    }
    static Proof capture(Object recipeId, NeiPlanAdapter.Access access, Map<String,Long> items,
            Map<String,Long> fluids, Map<String,Long> outputs, Map<String,Long> fluidOutputs, Map<String,Long> catalysts)
            throws ReflectiveOperationException {
        return capture(recipeId,access,items,fluids,outputs,fluidOutputs,catalysts,null,0,null);
    }
    static Proof captureOutputCandidates(Object recipeId,NeiPlanAdapter.Access access,Map<String,Long> items,
            Map<String,Long> fluids,Map<String,Long> outputCandidates,Map<String,Long> catalysts)
            throws ReflectiveOperationException {
        if(outputCandidates==null||outputCandidates.size()<2||outputCandidates.size()>4096){throw failure("原生产物候选范围无效");}
        return capture(recipeId,access,items,fluids,outputCandidates,Collections.emptyMap(),catalysts,null,0,
                new ArrayList<>(outputCandidates.keySet()));
    }
    static Proof captureSingleHandlerRecipe(Object recipeId,NeiPlanAdapter.Access access,Map<String,Long> items,
            Map<String,Long> fluids,Map<String,Long> outputs,Map<String,Long> fluidOutputs,Map<String,Long> catalysts,
            Object handler,int index)throws ReflectiveOperationException {
        Capture capture=new Capture(recipeId,access,null,0,null);
        if(catalysts.values().stream().anyMatch(count->!Long.valueOf(1).equals(count))){throw failure("GT 零消耗实体条件必须为一件");}
        capture.catalysts=catalysts.keySet();
        try{capture.captureSingle(handler,index,items,fluids,outputs,fluidOutputs);capture.verify();}
        catch(RuntimeException|LinkageError error){throw new ReflectiveOperationException("指定配方来源读取失败，整份捕获拒绝",error);}
        return capture;
    }
    static NeiPlanAdapter.ChanceItemSource captureSingleHandlerChancedItem(Object recipeId,NeiPlanAdapter.Access access,
            Map<String,Long> items,Map<String,Long> fluids,String output,long weighted,Map<String,Long> catalysts,
            Object handler,int index)throws ReflectiveOperationException {
        return captureSingleHandlerChancedItem(recipeId,access,items,fluids,output,weighted,catalysts,handler,index,null,false);
    }
    static boolean selectedHasNativeChance(NeiPlanAdapter.Access access,Object handler,int index)
            throws ReflectiveOperationException {
        if(handler==null||!"gregtech.nei.GTNEIDefaultHandler".equals(handler.getClass().getName())){return false;}
        Object recipes=access.field(handler,"arecipes");
        if(!(recipes instanceof ArrayList<?>)||index<0||index>=((List<?>)recipes).size()){
            throw failure("已选 GT 配方缓存索引无效");
        }
        Object cached=((List<?>)recipes).get(index);
        if(cached==null||!"gregtech.nei.GTNEIDefaultHandler$CachedDefaultRecipe".equals(cached.getClass().getName())){
            throw failure("已选 GT 配方缓存类型未知");
        }
        Object source=access.field(cached,"mRecipe");
        if(source==null){throw failure("已选 GT 配方缺少原生来源");}
        Object raw=access.field(source,"mOutputChances");
        if(raw==null){return false;}
        if(!(raw instanceof int[])){throw failure("已选 GT 配方概率数组类型未知");}
        Object[] outputs=objects(access.field(source,"mOutputs"));
        int[] chances=(int[])raw;
        for(int i=0;i<Math.min(outputs.length,chances.length);i++){
            if(outputs[i]!=null&&chances[i]!=10000){return true;}
        }
        return false;
    }
    static NeiPlanAdapter.ChanceItemSource captureSingleHandlerChancedItem(Object recipeId,NeiPlanAdapter.Access access,
            Map<String,Long> items,Map<String,Long> fluids,String output,long weighted,Map<String,Long> catalysts,
            Object handler,int index,Object selectedResults,boolean chanceTargetFluid)throws ReflectiveOperationException {
        Capture capture=new Capture(recipeId,access,output,weighted,null);
        capture.selectedChanceSlots=true;
        capture.selectedResults=selectedResults;
        capture.chanceTargetFluid=chanceTargetFluid;
        if(catalysts.values().stream().anyMatch(count->!Long.valueOf(1).equals(count))){throw failure("GT 零消耗实体条件必须为一件");}
        capture.catalysts=catalysts.keySet();
        try{capture.captureSingle(handler,index,items,fluids,Collections.emptyMap(),Collections.emptyMap());capture.verify();}
        catch(RuntimeException|LinkageError error){throw new ReflectiveOperationException("指定概率配方来源读取失败，整份捕获拒绝",error);}
        return new NeiPlanAdapter.ChanceItemSource(capture.minimumOutput,capture.maximumOutput,capture,
                capture.guaranteedOutputs,capture.fixedFluidOutputs,capture.possibleOutputs);
    }
    static NeiPlanAdapter.ChanceItemSource captureChancedItem(Object recipeId, NeiPlanAdapter.Access access,
            Map<String,Long> items,Map<String,Long> fluids,String output,long weighted,Map<String,Long> catalysts)
            throws ReflectiveOperationException {
        Capture capture=capture(recipeId,access,items,fluids,java.util.Collections.emptyMap(),java.util.Collections.emptyMap(),
                catalysts,output,weighted,null);
        return new NeiPlanAdapter.ChanceItemSource(capture.minimumOutput,capture.maximumOutput,capture);
    }
    private static Capture capture(Object recipeId, NeiPlanAdapter.Access access, Map<String,Long> items,
            Map<String,Long> fluids, Map<String,Long> outputs, Map<String,Long> fluidOutputs, Map<String,Long> catalysts,
            String chanceOutput,long weighted,List<String> verifiedOutputCandidates)throws ReflectiveOperationException {
        Capture capture=new Capture(recipeId,access,chanceOutput,weighted,verifiedOutputCandidates);
        if(catalysts.values().stream().anyMatch(count->!Long.valueOf(1).equals(count))){
            throw failure("GT 零消耗实体条件必须为一件");
        }
        capture.catalysts=catalysts.keySet();
        try{capture.capture(items,fluids,outputs,fluidOutputs);capture.verify();}
        catch(RuntimeException failure){throw new ReflectiveOperationException("原配方来源或显示getter读取失败，整份捕获拒绝",failure);}
        return capture;
    }

    private static final class Capture implements Proof {
        final Object selected;
        final NeiPlanAdapter.Access access;
        final ClassLoader loader;
        final Class<?> recipeClass,recipeIdClass,handlerClass,gtHandlerClass,gtRecipeClass,gtAltClass,cachedClass,fluidStackClass,fluidClass;
        final Guard guard;
        final List<NeiPlanAdapter.RawStack> stacks=new ArrayList<NeiPlanAdapter.RawStack>();
        final long started;
        int candidates,matches,consumableMatches;
        final Map<String,Set<String>> itemAlternatives=new LinkedHashMap<>();
        final Map<String,Set<String>> catalystAlternatives=new LinkedHashMap<>();
        final Map<String,Long> parallelAmounts=new LinkedHashMap<>();
        final Map<String,ParallelInput> parallelInputs=new LinkedHashMap<>();
        final Set<String> ambiguousParallelInputs=new HashSet<>();
        String selectedParallelItem;
        NeiItemInputSlots firstChoices;
        NeiFluidInputSlots firstFluidChoices;
        final Map<String,Map<String,Long>> fluidAlternatives=new LinkedHashMap<>();
        String selectedCircuit;
        final String chanceOutput;
        final long weightedOutput;
        final List<String> verifiedOutputCandidates;
        boolean exactOutputOnly;
        boolean selectedChanceSlots;
        boolean chanceTargetFluid;
        Object selectedResults;
        Map<String,Long> guaranteedOutputs=Collections.emptyMap(),fixedFluidOutputs=Collections.emptyMap();
        Map<String,Long> possibleOutputs=Collections.emptyMap();
        long minimumOutput=-1,maximumOutput;
        Set<String> catalysts=java.util.Collections.emptySet();
        Capture(Object selected,NeiPlanAdapter.Access access,String chanceOutput,long weightedOutput,List<String> verifiedOutputCandidates)
                throws ReflectiveOperationException {
            if(selected==null||access==null){throw failure("原配方来源参数缺失");}
            this.selected=selected;this.access=access;started=access.nanoTime();loader=selected.getClass().getClassLoader();guard=new Guard(loader);
            this.chanceOutput=chanceOutput;this.weightedOutput=weightedOutput;
            this.verifiedOutputCandidates=verifiedOutputCandidates==null?Collections.emptyList()
                    :Collections.unmodifiableList(new ArrayList<>(verifiedOutputCandidates));
            recipeClass=type("codechicken.nei.recipe.Recipe");recipeIdClass=type("codechicken.nei.recipe.Recipe$RecipeId");
            handlerClass=type("codechicken.nei.recipe.IRecipeHandler");gtHandlerClass=type("gregtech.nei.GTNEIDefaultHandler");
            gtRecipeClass=type("gregtech.api.util.GTRecipe");cachedClass=type("gregtech.nei.GTNEIDefaultHandler$CachedDefaultRecipe");
            gtAltClass=type("gregtech.api.util.GTRecipe$GTRecipe_WithAlt");
            fluidStackClass=type("net.minecraftforge.fluids.FluidStack");fluidClass=type("net.minecraftforge.fluids.Fluid");
            if(selected.getClass()!=recipeIdClass){throw failure("流体来源只接受正规NEI RecipeId");}
        }
        Class<?> type(String name)throws ClassNotFoundException{return Class.forName(name,false,loader);}
        void check()throws ReflectiveOperationException {
            // 处理器、候选配方及守卫集合已有各自上限，完整来源核验沿原规模完成。
            long elapsed=access.nanoTime()-started,now=System.nanoTime();
            if(elapsed>MAX_CAPTURE_NANOS&&now-lastSlowReport>1000000000L){
                lastSlowReport=now;
                org.apache.logging.log4j.LogManager.getLogger(NeiFluidRecipeSource.class).warn("event=nei_recipe_source_slow elapsedNs={}",elapsed);
            }
        }
        void capture(Map<String,Long> items,Map<String,Long> fluids,Map<String,Long> outputs,Map<String,Long> fluidOutputs)throws ReflectiveOperationException {
            Class<?> gui=type("codechicken.nei.recipe.GuiCraftingRecipe"),tab=type("codechicken.nei.recipe.GuiRecipeTab");
            Object normal=guard.read(gui,"craftinghandlers"),serial=guard.read(gui,"serialCraftingHandlers");
            List<?> first=plainList(normal,MAX_HANDLERS),second=plainList(serial,MAX_HANDLERS);
            if(first.size()+second.size()>MAX_HANDLERS){throw failure("NEI注册处理器超过512个来源预算");}
            guard.read(tab,"handlerMap");guard.read(tab,"DEFAULT_HANDLER_INFO");
            freezeId(selected);
            readDeclaredConditions();
            String selectedName=text(guard.read(selected,"handlerName"));
            Object result=recipeIdClass.getMethod("getResult").invoke(selected);
            // 与NEI原解析使用相同已选结果；外层树守卫同时冻结该RecipeId与原始结果。
            Method handlerInfo=tab.getMethod("getHandlerInfo",handlerClass);
            Method load=type("codechicken.nei.recipe.ICraftingHandler").getMethod("getRecipeHandler",String.class,Object[].class);
            IdentityHashMap<Object,Boolean> seen=new IdentityHashMap<Object,Boolean>();
            List<Object> registered=new ArrayList<Object>();registered.addAll(first);registered.addAll(second);
            for(Object prototype:registered){
                check();if(prototype==null||seen.put(prototype,true)!=null){throw failure("NEI处理器注册表含空或重复对象");}
                Object info=handlerInfo.invoke(null,prototype);
                String name=text(guard.read(info,"handlerName"));
                if(!name.equals(text(info.getClass().getMethod("getHandlerName").invoke(info)))){throw failure("NEI处理器名称字段与正规读取不符");}
                if(!selectedName.equals(name)){continue;}
                // 此为精确配方语义协议，不参与世界机器/仓储接口资格判断。
                if(prototype.getClass()!=gtHandlerClass){throw failure("当前处理器尚无可信原流体语义适配");}
                Object handler=load.invoke(prototype,"item",new Object[]{result});check();
                if(handler==null||handler.getClass()!=gtHandlerClass){throw failure("GT原配方处理器返回未知实现");}
                Object actualInfo=handlerInfo.invoke(null,handler);
                if(!selectedName.equals(text(guard.read(actualInfo,"handlerName")))){throw failure("GT候选处理器名称与已选路线不符");}
                scan(handler,actualInfo,items,fluids,outputs,fluidOutputs);
            }
            if(matches==0){throw failure("当前已选NEI投影没有完整可信原配方来源");}
            if(consumableMatches==0){throw failure("普通GT配方的树选物品及数量与原生投入不符");}
            collectParallelAmounts();
        }
        void scan(Object handler,Object handlerInfo,Map<String,Long> items,Map<String,Long> fluids,Map<String,Long> outputs,Map<String,Long> fluidOutputs)throws ReflectiveOperationException {
            scan(handler,handlerInfo,items,fluids,outputs,fluidOutputs,-1);
        }
        void captureSingle(Object handler,int index,Map<String,Long> items,Map<String,Long> fluids,Map<String,Long> outputs,
                Map<String,Long> fluidOutputs)throws ReflectiveOperationException {
            if(handler==null||handler.getClass()!=gtHandlerClass){throw failure("当前处理器尚无可信原流体语义适配");}
            if(index<0){throw failure("指定来源索引无效");}
            freezeId(selected);
            readDeclaredConditions();
            String selectedName=text(guard.read(selected,"handlerName"));
            Method handlerInfo=type("codechicken.nei.recipe.GuiRecipeTab").getMethod("getHandlerInfo",handlerClass);
            Object info=handlerInfo.invoke(null,handler);
            if(info==null||!selectedName.equals(text(guard.read(info,"handlerName")))
                    ||!selectedName.equals(text(info.getClass().getMethod("getHandlerName").invoke(info)))){
                throw failure("指定来源处理器名称与配方键不符");
            }
            Object result=recipeIdClass.getMethod("of",handlerClass,int.class).invoke(null,handler,index);
            Method toJson=recipeIdClass.getMethod("toJsonObject");
            if(!text(toJson.invoke(selected)).equals(text(toJson.invoke(result)))){
                throw failure("指定 handler/index 与正规配方键不一致");
            }
            scan(handler,info,items,fluids,outputs,fluidOutputs,index);
            if(matches==0||consumableMatches==0){throw failure("指定 handler/index 未通过原配方输入和输出来源证明");}
            collectParallelAmounts();
        }
        void readDeclaredConditions()throws ReflectiveOperationException {
            Set<String> declaredCatalysts=new HashSet<>();
            for(Object ingredient:values(guard.read(selected,"ingredients"),4096)){
                if(stackCount(ingredient)!=0){continue;}
                String identity=conditionIdentity(ingredient);
                if(catalysts.contains(identity)){declaredCatalysts.add(identity);}
                else{selectedCircuit=recordCircuit(selectedCircuit,ingredient);}
            }
            requireCatalysts(declaredCatalysts);
        }
        void scan(Object handler,Object handlerInfo,Map<String,Long> items,Map<String,Long> fluids,Map<String,Long> outputs,
                Map<String,Long> fluidOutputs,int onlyIndex)throws ReflectiveOperationException {
            Object cache=guard.read(handler,"arecipes",onlyIndex<0);
            int count=((Number)handlerClass.getMethod("numRecipes").invoke(handler)).intValue();
            if(cache==null||cache.getClass()!=ArrayList.class||count!=((ArrayList<?>)cache).size()||count<0||onlyIndex>=count
                    ||(onlyIndex<0&&count>MAX_CANDIDATES)||(onlyIndex<0&&candidates+count>MAX_CANDIDATES)){
                throw failure("GT候选数不完整或超过4096个来源预算");
            }
            List<?> recipes=(List<?>)cache;
            candidates+=onlyIndex<0?count:1;
            Object properties=guard.read(handler,"neiProperties");
            Object inputGetter=guard.read(properties,"itemInputsGetter"),outputGetter=guard.read(properties,"itemOutputsGetter");
            Object fluidGetter=guard.read(properties,"fluidInputsGetter"),fluidOutputGetter=guard.read(properties,"fluidOutputsGetter");
            Object selectedCache=null;
            int firstIndex=onlyIndex>=0?onlyIndex:0,lastIndex=onlyIndex>=0?onlyIndex+1:count;
            for(int index=firstIndex;index<lastIndex;index++) {
                check();Object cached=recipes.get(index);
                if(onlyIndex>=0){selectedCache=cached;}
                if(cached==null||cached.getClass()!=cachedClass){throw failure("GT候选缓存类型未知");}
                Object source=guard.read(cached,"mRecipe");
                if(source==null||(source.getClass()!=gtRecipeClass&&source.getClass()!=gtAltClass)){throw failure("GT源配方类型未知，不能从显示推断");}
                // 先冻结每个候选的匹配依据。较晚回调不能把旧不匹配项改成同投影项。
                freezeSource(source);
                freezePositioned(guard.read(cached,"mInputs"));freezePositioned(guard.read(cached,"mOutputs"));
                Object queryStacks=handlerClass.getMethod("getIngredientStacks",int.class).invoke(handler,index);check();
                freezePositioned(queryStacks);
                Object matched=recipeIdClass.getMethod("equalsIngredients",List.class).invoke(selected,queryStacks);
                if(!(matched instanceof Boolean)){throw failure("NEI正规配方匹配谓词类型未知");}
                Object actual=recipeClass.getMethod("of",handlerClass,int.class).invoke(null,handler,index);check();
                if(actual==null||actual.getClass()!=recipeClass){throw failure("GT候选未提供正规NEI物化配方");}
                Object id=recipeClass.getMethod("getRecipeId").invoke(actual);
                freezeId(id);
                // 所有候选的显示字段都冻结，匹配项额外核完整显示向量。
                freezeActual(actual);
                if(!((Boolean)matched).booleanValue()){continue;}
                Map<String,Set<String>> candidateCatalysts=new LinkedHashMap<>();
                verifyPositionedCircuit(queryStacks,candidateCatalysts);
                Object ingredients=guard.read(actual,"ingredients");
                boolean mappedFakeCutting=false;
                NeiFluidInputSlots mappedFakeFluidChoices=null;
                if(Boolean.TRUE.equals(guard.read(source,"mFakeRecipe"))){
                    if(selectedChanceSlots){throw failure("概率产出不能从 NEI 展示配方推断");}
                    Object displayedSource=source;
                    source=resolveFakeCuttingSource(handlerInfo,displayedSource,ingredients,items,fluids,outputs,fluidOutputs);
                    mappedFakeFluidChoices=fakeCuttingFluidChoices(displayedSource,fluids);
                    freezeSource(source);
                    mappedFakeCutting=true;
                }
                boolean nativeAlternatives=source.getClass()==gtAltClass;
                Object sourceItems=guard.read(source,"mInputs"),sourceOutputs=guard.read(source,"mOutputs");
                Object sourceFluids=guard.read(source,"mFluidInputs"),sourceFluidOutputs=guard.read(source,"mFluidOutputs");
                boolean parallelCandidate=!nativeAlternatives&&chanceOutput==null&&selectedCircuit==null&&catalysts.isEmpty()
                        &&items.size()==1&&outputs.size()==1&&fluids.isEmpty()&&fluidOutputs.isEmpty()
                        &&objects(sourceItems).length==1&&objects(sourceOutputs).length==1
                        &&objects(sourceFluids).length==0&&objects(sourceFluidOutputs).length==0;
                List<Object> parallelConditions=parallelCandidate?parallelConditions(source):Collections.emptyList();
                Map<String,Long> projectedItems=parallelCandidate?parallelProjection(ingredients,items,objects(sourceItems)[0]):items;
                NeiItemInputSlots choices=itemChoices(ingredients,projectedItems);
                if(choices!=null){verifyPositionedChoices(queryStacks,choices,projectedItems);}
                Map<String,Set<String>> candidateAlternatives=new LinkedHashMap<>();
                Map<String,String> nativeCatalysts=nativeAlternatives
                        ?verifyOreAlternatives(source,choices,items,ingredients,candidateAlternatives,candidateCatalysts):Collections.emptyMap();
                if(!nativeAlternatives){candidateCatalysts.clear();}
                if(!mappedFakeCutting&&(guard.read(source,"mSpecialItems")!=null||Boolean.TRUE.equals(guard.read(source,"mFakeRecipe")))){
                    throw failure("原配方含特殊物或展示配方语义");
                }
                Map<String,Long> originalItems=itemVector(sourceItems,true,nativeCatalysts,true);
                NeiItemInputSlots plainGtSlots=null;
                if(!nativeAlternatives&&choices!=null&&!originalItems.equals(items)){
                    plainGtSlots=gtInputSlots(source,ingredients);
                    try{plainGtSlots.select(items,"gt-plain-consumable-inputs");}
                    catch(ReflectiveOperationException mismatch){plainGtSlots=null;}
                }
                if(!nativeAlternatives&&plainGtSlots!=null&&choices!=null){
                    List<String> nativeSelection=plainGtSlots.select(items,"gt-plain-consumable-inputs");
                    List<Set<String>> authorized=new ArrayList<>(),positiveSlots=new ArrayList<>();
                    for(int slot=0;slot<plainGtSlots.size();slot++){
                        Set<String> accepted=new HashSet<>(plainGtSlots.identities(slot));
                        authorized.add(accepted);positiveSlots.add(accepted);
                    }
                    proveSlotAlternatives(candidateAlternatives,choices,items,nativeSelection,authorized,positiveSlots,Collections.emptyList());
                }
                boolean consumesSelected=nativeAlternatives&&choices!=null
                        ||plainGtSlots!=null||plainItemsMatch(sourceItems,originalItems,items);
                if(consumesSelected){
                    if(consumableMatches==0){firstChoices=choices;}
                    else if((choices!=null||firstChoices!=null)&&(firstChoices==null||!firstChoices.same(choices))){
                        throw failure("能消耗树选物品的同投影原配方槽不一致");
                    }
                }
                NeiFluidInputSlots fluidChoices=mappedFakeFluidChoices==null
                        ?fluidChoices(source,sourceFluids,fluids):mappedFakeFluidChoices;
                if(matches>0&&(fluidChoices!=null||firstFluidChoices!=null)
                        &&(fluidChoices==null||firstFluidChoices==null||!firstFluidChoices.same(fluidChoices))){
                    throw failure("同投影原配方流体候选集合不一致");
                }
                if(matches==0){firstFluidChoices=fluidChoices;}
                matches++;
                if(fluidChoices!=null){verifyFluidChoices(queryStacks,fluidChoices,fluids);}
                chances(source,"mInputChances");chances(source,"mFluidInputChances");chances(source,"mFluidOutputChances");
                if(chanceOutput==null){chances(source,"mOutputChances");}
                else if(!selectedChanceSlots){verifyChancedItemOutput(source,sourceOutputs,sourceFluidOutputs);}
                Map<String,Long> originalOutputs=itemVector(sourceOutputs,false,Collections.emptyMap(),true);
                Map<String,Long> originalFluids=fluidVector(sourceFluids),originalFluidOutputs=fluidVector(sourceFluidOutputs);
                Map<String,Long> provenFluids=selectedChanceSlots?originalFluidOutputs:fluidOutputs;
                if(originalOutputs.isEmpty()&&originalFluidOutputs.isEmpty()){
                    throw failure("原配方没有可核验产物");
                }
                Map<String,Long> provenOutputs=chanceOutput==null?outputs:originalOutputs;
                if(!verifiedOutputCandidates.isEmpty()){
                    // NEI 轮播可能展示更多物品。原配方只有树选产物时，授权限制为该身份。
                    String selectedOutput=verifiedOutputCandidates.get(0);
                    boolean exact=originalOutputs.size()==1&&outputs.get(selectedOutput).equals(originalOutputs.get(selectedOutput));
                    if(matches>1&&exact!=exactOutputOnly){throw failure("同投影原配方的产物候选范围不一致");}
                    exactOutputOnly=exact;
                    if(exact){provenOutputs=Collections.singletonMap(selectedOutput,outputs.get(selectedOutput));}
                }
                boolean sourceInputMatches=choices==null?consumesSelected
                        :plainGtSlots!=null?gtInputVectorMatches(plainGtSlots,originalItems,"gt-plain-source-inputs")
                        :accepts(choices,sourceItems,originalItems);
                if(!sourceInputMatches||!originalOutputs.equals(provenOutputs)
                        ||(fluidChoices==null&&!originalFluids.equals(fluids))||!originalFluidOutputs.equals(provenFluids)){
                    throw failure("同NEI显示投影的原配方完整输入/输出语义不一致");
                }
                Object shownItems=apply(inputGetter,source);Map<String,Long> shownItemVector=itemVector(shownItems,true,nativeCatalysts,true);
                boolean shownItemsMatch=choices==null
                        ?(plainItemsMatch(shownItems,shownItemVector,items)
                                ||(plainGtSlots!=null&&plainGtSlots.select(shownItemVector,"gt-plain-display-inputs")!=null))
                        :plainGtSlots!=null?gtInputVectorMatches(plainGtSlots,shownItemVector,"gt-plain-display-inputs")
                        :accepts(choices,shownItems,shownItemVector);
                Object displayedItemSlots=apply(outputGetter,source);
                if(!shownItemsMatch||!itemVector(displayedItemSlots,false,Collections.emptyMap(),true).equals(provenOutputs)
                        ||!fluidVector(apply(fluidGetter,source)).equals(originalFluids)||!fluidVector(apply(fluidOutputGetter,source)).equals(provenFluids)){
                    throw failure("GT自定义显示getter与原配方完整语义不符");
                }
                if(choices!=null){
                    List<Object> declaredItems=new ArrayList<Object>();
                    for(Object declared:values(guard.read(selected,"ingredients"),4096)){if(access.fluidDisplay(declared)==null){declaredItems.add(declared);}}
                    Object[] declared=declaredItems.toArray(new Object[declaredItems.size()]);
                    if(consumableStackCount(declared)!=choices.size()){throw failure("原RecipeId物品未逐一匹配正规候选槽");}
                    Map<String,Long> declaredVector=itemVector(declared,true);
                    choices.select(projectedItems!=items&&declaredVector.equals(items)?projectedItems:declaredVector,
                            "recipe-id-ingredients");
                }
                Map<String,Long> displayedFluids=new LinkedHashMap<String,Long>();
                Map<String,Long> displayedFluidOutputs=new LinkedHashMap<String,Long>();
                NeiFluidInputSlots displayedChoices=fluidChoices==null?null:new NeiFluidInputSlots();
                Object shownOutputs=guard.read(actual,"results");
                if(!parts(ingredients,displayedFluids,choices,projectedItems,true,false,displayedChoices).equals(projectedItems)
                        ||(fluidChoices==null?!displayedFluids.equals(fluids):!fluidChoices.same(displayedChoices))
                        ||(chanceOutput==null&&(!parts(shownOutputs,displayedFluidOutputs,null,outputs,false,fluidOutputs.isEmpty(),null).equals(outputs)
                        ||!displayedFluidOutputs.equals(fluidOutputs)))){
                    throw failure("同投影候选完整显示与原配方/树不一致");
                }
                if(selectedChanceSlots){
                    verifySelectedChanceSlots(source,sourceOutputs,displayedItemSlots,shownOutputs,provenFluids);
                }else if(chanceOutput!=null){verifyChancedDisplay(shownOutputs);}
                if(parallelCandidate&&originalItems.size()==1&&shownItemVector.equals(originalItems)){
                    recordParallelInput(parallelConditions,items,originalItems,choices);
                }else if(consumesSelected&&items.size()==1){
                    ambiguousParallelInputs.add(items.keySet().iterator().next());
                }
                // 同一 NEI 键可展示多个原生配方。各投影都保持完整核验，至少一项必须能实际消耗所选身份。
                if(consumesSelected){
                    if(!nativeAlternatives&&choices!=null&&originalItems.keySet().stream().anyMatch(NeiFluidRecipeSource::wildcardDamage)
                            &&consumableStackCount(objects(sourceItems))==originalItems.size()){
                        NeiItemInputSlots nativeSlots=plainItemSlots(originalItems,items);
                        List<Set<String>> slots=new ArrayList<>();
                        for(String key:originalItems.keySet()){slots.add(Collections.singleton(key));}
                        proveSlotAlternatives(candidateAlternatives,choices,items,nativeSlots.select(items,"positioned-native-inputs"),
                                slots,slots,Collections.emptyList());
                    }
                    if(!candidateCatalysts.isEmpty()){
                        for(Object part:values(ingredients,MAX_CANDIDATES)){
                            if(((Number)guard.read(part,"amount")).longValue()!=0){continue;}
                            Object[] options=objects(guard.read(part,"items"));
                            String bound=catalystFromChoices(options);
                            if(bound!=null){retainCatalystChoices(candidateCatalysts,bound,options);}
                        }
                        candidateCatalysts.entrySet().removeIf(entry->entry.getValue().isEmpty());
                    }
                    intersectSlotAlternatives(itemAlternatives,candidateAlternatives);
                    intersectSlotAlternatives(catalystAlternatives,candidateCatalysts);
                    consumableMatches++;
                }
            }
            if(onlyIndex>=0&&(recipes.size()!=count||recipes.get(onlyIndex)!=selectedCache)){
                throw failure("单条 GT 配方候选在读取期间发生变化");
            }
        }

        private Object resolveFakeCuttingSource(Object info,Object displayed,Object ingredients,Map<String,Long> selectedItems,
                Map<String,Long> selectedFluids,Map<String,Long> selectedOutputs,Map<String,Long> selectedFluidOutputs)
                throws ReflectiveOperationException {
            if(!"gt.recipe.fakecuttingsaw".equals(text(guard.read(info,"handlerName")))
                    ||displayed.getClass()!=gtRecipeClass&&displayed.getClass()!=gtAltClass
                    ||guard.read(displayed,"mSpecialItems")==null
                    ||!"gregtech.loaders.postload.recipes.FakeCuttingSpecialInfo"
                            .equals(guard.read(displayed,"mSpecialItems").getClass().getName())){
                throw failure("未知 GT 假配方不允许映射到机器配方");
            }
            Object special=guard.read(displayed,"mSpecialItems");
            Object rawVariants=guard.fluidDurationMap(special,"fluidsToDurations");
            if(!(rawVariants instanceof Map<?,?>)||((Map<?,?>)rawVariants).isEmpty()){
                throw failure("假锯床配方缺少原生流体变体来源");
            }
            Map<String,Long> variants=new HashMap<>();
            for(Map.Entry<?,?> entry:((Map<?,?>)rawVariants).entrySet()){
                if(entry.getKey()==null||!(entry.getValue() instanceof Integer)){
                    throw failure("假锯床流体变体说明无效");
                }
                // 时长仅作为 GT 原展示映射的类型字段冻结，不用于配方选择或执行计划。
                NeiPlanAdapter.FluidDisplay fluid=fluidChoice(entry.getKey());
                if(variants.put(fluid.identity,fluid.amountMb)!=null){throw failure("假锯床配方存在重复流体变体");}
            }
            int matchedVariants=0;
            Object selectedFluidInput=null;
            for(Map.Entry<String,Long> selected:selectedFluids.entrySet()){
                if(selected.getValue().equals(variants.get(selected.getKey()))){
                    matchedVariants++;
                    for(Map.Entry<?,?> entry:((Map<?,?>)rawVariants).entrySet()){
                        NeiPlanAdapter.FluidDisplay fluid=fluidChoice(entry.getKey());
                        if(fluid.identity.equals(selected.getKey())&&fluid.amountMb==selected.getValue()){
                            selectedFluidInput=entry.getKey();break;
                        }
                    }
                }
            }
            if(matchedVariants!=1||selectedFluidInput==null){throw failure("树选流体不能唯一关联假锯床合并的原生变体");}

            Class<?> mapsType=type("gregtech.api.recipe.RecipeMaps");
            Object recipeMap=guard.read(mapsType,"cutterRecipes");
            List<?> recipes=findCutterRecipes(recipeMap,objects(guard.read(displayed,"mInputs")),selectedFluidInput);
            if(recipes.isEmpty()){throw failure("原锯床配方表为空");}
            Map<String,Long> expectedItemInputs=fastItemVector(guard.read(displayed,"mInputs"));
            Map<String,Long> expectedItemOutputs=fastItemVector(guard.read(displayed,"mOutputs"));
            List<Object> matches=new ArrayList<>();
            for(Object candidate:recipes){
                check();
                if(candidate==null||(candidate.getClass()!=gtRecipeClass&&candidate.getClass()!=gtAltClass)
                        ||Boolean.TRUE.equals(guard.read(candidate,"mFakeRecipe"))
                        ||Boolean.TRUE.equals(guard.read(candidate,"mHidden"))
                        ||Boolean.FALSE.equals(guard.read(candidate,"mEnabled"))){continue;}
                if(!expectedItemInputs.equals(fastItemVector(guard.read(candidate,"mInputs")))
                        ||!expectedItemOutputs.equals(fastItemVector(guard.read(candidate,"mOutputs")))){continue;}
                Object candidateFluidInputs=guard.read(candidate,"mFluidInputs");
                NeiFluidInputSlots candidateFluidChoices;
                try{candidateFluidChoices=fluidChoices(candidate,candidateFluidInputs,selectedFluids,false);}
                catch(ReflectiveOperationException mismatch){continue;}
                if(candidateFluidChoices==null&&!fluidVector(candidateFluidInputs).equals(selectedFluids)
                        ||candidateFluidChoices!=null&&!fluidChoiceMatches(candidateFluidChoices,selectedFluids)
                        ||!fluidVector(guard.read(candidate,"mFluidOutputs")).equals(selectedFluidOutputs)){continue;}
                if(guard.read(candidate,"mSpecialItems")!=null){continue;}
                freezeSource(candidate);matches.add(candidate);
                if(matches.size()>MAX_CANDIDATES){throw failure("原锯床匹配配方数超出上限");}
            }
            if(matches.isEmpty()){throw failure("GT 假锯床显示项没有对应的真实锯床配方");}
            Object selected=matches.get(0);
            Map<String,Long> itemInputs=itemVector(guard.read(selected,"mInputs"),true);
            Map<String,Long> itemOutputs=itemVector(guard.read(selected,"mOutputs"),false);
            Object selectedFluidInputs=guard.read(selected,"mFluidInputs");
            Map<String,Long> realFluids=fluidVector(selectedFluidInputs);
            NeiFluidInputSlots realFluidChoices=fluidChoices(selected,selectedFluidInputs,selectedFluids,false);
            Map<String,Long> realFluidOutputs=fluidVector(guard.read(selected,"mFluidOutputs"));
            for(int index=1;index<matches.size();index++){
                Object duplicate=matches.get(index);
                if(!itemInputs.equals(itemVector(guard.read(duplicate,"mInputs"),true))
                        ||!itemOutputs.equals(itemVector(guard.read(duplicate,"mOutputs"),false))
                        ||!realFluids.equals(fluidVector(guard.read(duplicate,"mFluidInputs")))
                        ||!sameFluidChoices(realFluidChoices,fluidChoices(duplicate,guard.read(duplicate,"mFluidInputs"),selectedFluids,false))
                        ||!realFluidOutputs.equals(fluidVector(guard.read(duplicate,"mFluidOutputs")))){
                    throw failure("假锯床流体变体对应多个不同真实配方");
                }
            }
            if(!itemOutputs.equals(selectedOutputs)||(realFluidChoices==null&&!realFluids.equals(selectedFluids))
                    ||realFluidChoices!=null&&!fluidChoiceMatches(realFluidChoices,selectedFluids)
                    ||!realFluidOutputs.equals(selectedFluidOutputs)){
                throw failure("真实锯床配方与当前树选输入或产物向量不符");
            }
            return selected;
        }

        private NeiFluidInputSlots fakeCuttingFluidChoices(Object displayed,Map<String,Long> selectedFluids)
                throws ReflectiveOperationException {
            Object special=guard.read(displayed,"mSpecialItems");
            Object rawVariants=guard.fluidDurationMap(special,"fluidsToDurations");
            if(!(rawVariants instanceof Map<?,?>)||((Map<?,?>)rawVariants).isEmpty()){
                throw failure("假锯床配方缺少原生流体变体来源");
            }
            Map<String,Long> slot=new LinkedHashMap<>();
            for(Object variant:((Map<?,?>)rawVariants).keySet()){
                if(variant==null){throw failure("假锯床流体候选为空");}
                NeiPlanAdapter.FluidDisplay fluid=fluidChoice(variant);
                addFluidChoice(slot,fluid);
            }
            if(selectedFluids.size()!=1){throw failure("假锯床树选流体未唯一对应原生候选槽");}
            NeiFluidInputSlots choices=new NeiFluidInputSlots();choices.add(slot);choices.verifySelection(selectedFluids);
            Map.Entry<String,Long> selected=selectedFluids.entrySet().iterator().next();
            Map<String,Long> ordered=new LinkedHashMap<>();ordered.put(selected.getKey(),selected.getValue());
            slot.keySet().stream().sorted().forEach(identity->ordered.put(identity,slot.get(identity)));
            fluidAlternatives.put(selected.getKey(),Collections.unmodifiableMap(ordered));
            return choices;
        }

        private List<?> findCutterRecipes(Object recipeMap,Object[] itemInputs,Object fluidInput)throws ReflectiveOperationException {
            Object query=recipeMap.getClass().getMethod("findRecipeQuery").invoke(recipeMap);
            Class<?> stackArray=Array.newInstance(type("net.minecraft.item.ItemStack"),0).getClass();
            query.getClass().getMethod("items",stackArray).invoke(query,(Object)itemInputs);
            Class<?> fluidStack=type("net.minecraftforge.fluids.FluidStack");
            if(fluidInput==null||fluidInput.getClass()!=fluidStack){throw failure("假锯床查询流体类型未知");}
            Object fluidInputs=Array.newInstance(fluidStack,1);Array.set(fluidInputs,0,fluidInput);
            query.getClass().getMethod("fluids",fluidInputs.getClass()).invoke(query,fluidInputs);
            Object rawStream=query.getClass().getMethod("findAll").invoke(query);
            if(!(rawStream instanceof Stream<?>)){throw failure("GT 锯床输入查询没有返回原生配方流");}
            List<Object> matches=new ArrayList<>();
            try(Stream<?> stream=(Stream<?>)rawStream){
                java.util.Iterator<?> iterator=stream.iterator();
                while(iterator.hasNext()){
                    check();
                    if(matches.size()>=MAX_CANDIDATES){throw failure("GT 锯床输入索引候选超过4096项");}
                    matches.add(iterator.next());
                }
            }
            guard.recipeLookup(recipeMap,itemInputs,(Object[])fluidInputs,matches);
            return matches;
        }

        private boolean sameFluidChoices(NeiFluidInputSlots first,NeiFluidInputSlots second){
            return first==null?second==null:first.same(second);
        }
        private boolean fluidChoiceMatches(NeiFluidInputSlots choices,Map<String,Long> selected){
            try{choices.verifySelection(selected);return true;}
            catch(ReflectiveOperationException mismatch){return false;}
        }

        private Map<String,Long> fastItemVector(Object array)throws ReflectiveOperationException {
            Map<String,Long> result=new LinkedHashMap<>();
            for(Object stack:objects(array)){
                if(stack==null){throw failure("锯床候选物品输入含空项");}
                int amount=stackCount(stack);
                if(amount<0){throw failure("锯床候选物品数量无效");}
                if(amount==0){continue;}
                Object identity=access.rawValue(stack).get("identity");
                if(!(identity instanceof String)){throw failure("锯床候选物品身份无效");}
                add(result,(String)identity,amount);
            }
            return result;
        }

        private Map<String,Long> parallelProjection(Object ingredients,Map<String,Long> selected,Object nativeInput)
                throws ReflectiveOperationException {
            String preferred=selected.keySet().iterator().next();
            Object nativeIdentity=access.rawValue(nativeInput).get("identity");
            long nativeAmount=stackCount(nativeInput);
            if(!(nativeIdentity instanceof String)||preferred.equals(nativeIdentity)||nativeAmount<1
                    ||nativeAmount==selected.get(preferred)){return selected;}
            List<?> slots=values(ingredients,MAX_CANDIDATES);
            if(slots.size()!=1){return selected;}
            Object slot=slots.get(0);
            if(((Number)guard.read(slot,"amount")).longValue()!=nativeAmount){return selected;}
            Set<String> shown=new HashSet<>();
            for(Object option:objects(guard.read(slot,"items"))){
                shown.add((String)access.rawValue(option).get("identity"));
            }
            return shown.contains(preferred)&&shown.contains(nativeIdentity)
                    ?Collections.singletonMap(preferred,nativeAmount):selected;
        }

        private void recordParallelInput(List<Object> conditions,Map<String,Long> selected,Map<String,Long> nativeItems,
                NeiItemInputSlots choices){
            String preferred=selected.keySet().iterator().next();
            Map.Entry<String,Long> nativeInput=nativeItems.entrySet().iterator().next();
            String identity=nativeInput.getKey();
            if(!preferred.equals(identity)&&(choices==null||choices.size()!=1||!choices.offers(0,identity)
                    ||!choices.offers(0,preferred))){return;}
            selectedParallelItem=preferred;
            if(!concreteDamage(identity)||conditions.isEmpty()){
                ambiguousParallelInputs.add(identity);
                return;
            }
            ParallelInput observed=new ParallelInput(nativeInput.getValue(),conditions);
            ParallelInput prior=parallelInputs.putIfAbsent(identity,observed);
            if(prior!=null&&(prior.amount!=observed.amount||!prior.conditions.equals(conditions))){
                ambiguousParallelInputs.add(identity);
            }
        }

        private List<Object> parallelConditions(Object source)throws ReflectiveOperationException {
            try{
                if(!Boolean.TRUE.equals(guard.read(source,"mEnabled"))){return Collections.emptyList();}
                Object metadata=guard.read(source,"metadataStorage");
                if(metadata!=null){
                    Class<?> metadataType=metadata.getClass();
                    if(metadataType.getName().equals("gregtech.api.recipe.metadata.EmptyRecipeMetadataStorage")){
                        if(metadataType!=type(metadataType.getName())||metadata!=guard.read(metadataType,"INSTANCE")){
                            return Collections.emptyList();
                        }
                    }else if(!metadataType.getName().equals("gregtech.api.recipe.metadata.RecipeMetadataStorage")
                            ||metadataType!=type(metadataType.getName())||!guard.readEmptyMetadata(metadata)){
                        return Collections.emptyList();
                    }
                }
                int energy=(Integer)guard.read(source,"mEUt");
                int duration=(Integer)guard.read(source,"mDuration");
                if(energy<0||duration<=0){return Collections.emptyList();}
                return java.util.Arrays.asList(energy,duration,
                        guard.read(source,"mSpecialValue"),guard.read(source,"mNeedsEmptyOutput"),guard.read(source,"isNBTSensitive"),
                        guard.read(source,"mCanBeBuffered"),guard.read(source,"recipeCategory"));
            }catch(NoSuchFieldException incomplete){
                return Collections.emptyList();
            }
        }

        private void collectParallelAmounts(){
            if(selectedParallelItem==null||ambiguousParallelInputs.contains(selectedParallelItem)){return;}
            ParallelInput original=parallelInputs.get(selectedParallelItem);
            if(original==null){return;}
            parallelInputs.forEach((identity,candidate)->{
                if(!identity.equals(selectedParallelItem)&&!ambiguousParallelInputs.contains(identity)
                        &&candidate.conditions.equals(original.conditions)){
                    parallelAmounts.put(identity,candidate.amount);
                    itemAlternatives.computeIfAbsent(selectedParallelItem,key->new HashSet<>()).add(identity);
                }
            });
        }

        private static final class ParallelInput {
            final long amount;
            final List<Object> conditions;
            ParallelInput(long amount,List<Object> conditions){this.amount=amount;this.conditions=conditions;}
        }

        private void intersectSlotAlternatives(Map<String,Set<String>> verified,Map<String,Set<String>> candidate){
            if(consumableMatches==0){verified.putAll(candidate);return;}
            verified.entrySet().removeIf(entry->{
                Set<String> offered=candidate.get(entry.getKey());
                if(offered==null){return true;}
                entry.getValue().retainAll(offered);
                return entry.getValue().isEmpty();
            });
        }

        private void proveSlotAlternatives(Map<String,Set<String>> result,NeiItemInputSlots displayed,
                Map<String,Long> selected,List<String> nativeSelection,List<Set<String>> authorized,
                List<Set<String>> positiveSlots,List<Set<String>> zeroSlots)throws ReflectiveOperationException {
            List<String> displaySelection=displayed.select(selected,"displayed-input-candidates");
            Map<String,Integer> physicalBySelection=new HashMap<>();
            for(int i=0;i<nativeSelection.size();i++){physicalBySelection.put(nativeSelection.get(i),i);}
            for(int displayIndex=0;displayIndex<displaySelection.size();displayIndex++){
                String selectedIdentity=displaySelection.get(displayIndex);
                int slot=physicalBySelection.get(selectedIdentity);
                Set<String> approved=authorized.get(slot);
                if(approved.isEmpty()){continue;}
                for(String alternative:displayed.identities(displayIndex)){
                    if(!concreteDamage(alternative)||selected.containsKey(alternative)
                            ||!matchesSlot(approved,alternative)||zeroSlots.stream().anyMatch(patterns->matchesSlot(patterns,alternative))){continue;}
                    boolean unique=true;
                    for(int other=0;other<positiveSlots.size();other++){
                        if(other!=slot&&matchesSlot(positiveSlots.get(other),alternative)){unique=false;break;}
                    }
                    for(int other=0;unique&&other<displayed.size();other++){
                        if(other!=displayIndex&&displayed.offers(other,alternative)){unique=false;}
                    }
                    if(unique){result.computeIfAbsent(selectedIdentity,key->new HashSet<>()).add(alternative);}
                }
            }
        }

        @Override public Map<String,List<String>> verifiedItemAlternatives(){
            return orderedAlternatives(itemAlternatives);
        }
        @Override public Map<String,Map<String,Long>> verifiedFluidAlternatives(){
            return Collections.unmodifiableMap(fluidAlternatives);
        }
        @Override public Map<String,List<String>> verifiedCatalystAlternatives(){
            return orderedAlternatives(catalystAlternatives);
        }
        private static Map<String,List<String>> orderedAlternatives(Map<String,Set<String>> candidates){
            Map<String,List<String>> verified=new LinkedHashMap<>();
            candidates.forEach((selected,alternatives)->{
                List<String> ordered=new ArrayList<>(alternatives);Collections.sort(ordered);ordered.add(0,selected);
                verified.put(selected,Collections.unmodifiableList(ordered));
            });
            return Collections.unmodifiableMap(verified);
        }
        @Override public Map<String,Map<String,Long>> verifiedAlternativeAmounts(){
            return parallelAmounts.isEmpty()?Collections.emptyMap():Collections.singletonMap(selectedParallelItem,
                    Collections.unmodifiableMap(parallelAmounts));
        }
        @Override public List<String> verifiedOutputAlternatives(){
            return exactOutputOnly?Collections.singletonList(verifiedOutputCandidates.get(0)):verifiedOutputCandidates;
        }
        void verifySelectedChanceSlots(Object source,Object sourceOutputs,Object getterOutputs,Object shownOutputs,
                Map<String,Long> fluidOutputs)throws ReflectiveOperationException {
            int special=(Integer)guard.read(source,"mSpecialValue");
            Object[] nativeSlots=objects(sourceOutputs),getterSlots=objects(getterOutputs);
            Object raw=guard.read(source,"mOutputChances");
            if(special==-200||special==-300||nativeSlots.length==0||nativeSlots.length>64
                    ||nativeSlots.length!=getterSlots.length||raw!=null&&!(raw instanceof int[])){
                throw failure("GT 概率产出槽或保证条件不受支持");
            }
            int[] chances=raw==null?new int[0]:(int[])raw;
            List<OutputSlot> slots=new ArrayList<>();
            Map<String,Long> minimum=new LinkedHashMap<>(),maximum=new LinkedHashMap<>(),weighted=new LinkedHashMap<>();
            for(int i=0;i<nativeSlots.length;i++){
                Object item=nativeSlots[i],display=getterSlots[i];
                if(item==null&&display==null){continue;}
                int chance=i<chances.length?chances[i]:10000;
                String identity=outputIdentity(item);
                int amount=stackCount(item);
                if(chance<1||chance>10000||amount<1||!identity.equals(outputIdentity(display))||amount!=stackCount(display)){
                    throw failure("GT 产物显示 getter 改变了原生槽的数量、身份或概率");
                }
                slots.add(new OutputSlot(identity,amount,chance));
                add(maximum,identity,amount);
                if(chance==10000){add(minimum,identity,amount);}
                add(weighted,identity,Math.multiplyExact((long)amount,chance));
            }
            verifySelectedChanceDisplay(slots,shownOutputs,fluidOutputs);
            if(selectedResults!=null){verifySelectedChanceDisplay(slots,selectedResults,fluidOutputs);}
            if(chanceTargetFluid){
                long amount=fluidOutputs.getOrDefault(chanceOutput,0L);
                if(amount<1||Math.multiplyExact(amount,10000)!=weightedOutput){throw failure("GT 选中流体产量与书签不符");}
                minimumOutput=maximumOutput=amount;
            }else{
                if(weighted.getOrDefault(chanceOutput,0L)!=weightedOutput||!maximum.containsKey(chanceOutput)){
                    throw failure("GT 选中物品的原生加权产量与书签不符");
                }
                minimumOutput=minimum.getOrDefault(chanceOutput,0L);
                maximumOutput=maximum.get(chanceOutput);
            }
            guaranteedOutputs=Collections.unmodifiableMap(minimum);
            fixedFluidOutputs=Collections.unmodifiableMap(new LinkedHashMap<>(fluidOutputs));
            possibleOutputs=Collections.unmodifiableMap(maximum);
        }
        String outputIdentity(Object stack)throws ReflectiveOperationException {
            if(stack==null||access.fluidDisplay(stack)!=null){throw failure("GT 原生物品产出槽身份无效");}
            freeze(stack);
            Object identity=access.rawValue(stack).get("identity");check();
            if(!(identity instanceof String)||((String)identity).isEmpty()){throw failure("GT 原生物品产出身份无效");}
            return (String)identity;
        }
        void verifySelectedChanceDisplay(List<OutputSlot> slots,Object outputs,Map<String,Long> fluidOutputs)
                throws ReflectiveOperationException {
            List<Object> itemParts=new ArrayList<>();
            Map<String,Long> shownFluids=new LinkedHashMap<>();
            for(Object part:values(outputs,128)){
                long amount=((Number)guard.read(part,"amount")).longValue();
                long chance=((Number)guard.read(part,"chance")).longValue();
                int active=((Number)guard.read(part,"activeIndex")).intValue();
                Object[] choices=objects(guard.read(part,"items"));
                if(choices.length==0||active<0||active>=choices.length||amount<1){throw failure("NEI 概率产物槽无效");}
                NeiPlanAdapter.FluidDisplay fluid=access.fluidDisplay(choices[active]);
                if(fluid!=null){
                    if(choices.length!=1||chance!=10000||amount!=fluid.amountMb){throw failure("NEI 流体产出槽不确定");}
                    add(shownFluids,fluid.identity,amount);
                }else{itemParts.add(part);}
            }
            if(itemParts.size()!=slots.size()||!shownFluids.equals(fluidOutputs)){
                throw failure("NEI 物品槽或流体产物与 GT 原生输出不一致");
            }
            boolean[][] compatible=new boolean[slots.size()][slots.size()];
            for(int i=0;i<itemParts.size();i++){
                Object part=itemParts.get(i);
                long amount=((Number)guard.read(part,"amount")).longValue(),chance=((Number)guard.read(part,"chance")).longValue();
                Set<String> identities=new HashSet<>();
                for(Object choice:objects(guard.read(part,"items"))){
                    if(stackCount(choice)!=amount){throw failure("NEI 同槽物品候选数量不一致");}
                    identities.add(outputIdentity(choice));
                }
                for(int j=0;j<slots.size();j++){
                    OutputSlot slot=slots.get(j);
                    compatible[i][j]=slot.amount==amount&&slot.chance==chance&&identities.contains(slot.identity);
                }
            }
            int[] matched=new int[slots.size()];
            java.util.Arrays.fill(matched,-1);
            for(int i=0;i<matched.length;i++){
                if(!matchOutputSlot(i,compatible,matched,new boolean[matched.length])){
                    throw failure("NEI 产出槽身份、数量或概率与 GT 原生槽不一致");
                }
            }
        }
        boolean matchOutputSlot(int display,boolean[][] compatible,int[] matched,boolean[] seen){
            for(int i=0;i<matched.length;i++){
                if(!compatible[display][i]||seen[i]){continue;}
                seen[i]=true;
                if(matched[i]<0||matchOutputSlot(matched[i],compatible,matched,seen)){matched[i]=display;return true;}
            }
            return false;
        }
        void verifyChancedItemOutput(Object source,Object outputs,Object fluidOutputs)throws ReflectiveOperationException {
            Object raw=guard.read(source,"mOutputChances");
            int special=(Integer)guard.read(source,"mSpecialValue");
            Object[] slots=objects(outputs);
            if(slots.length<1||slots.length>64||objects(fluidOutputs).length!=0||special==-200||special==-300
                    ||!(raw instanceof int[])||((int[])raw).length!=slots.length){throw failure("GT概率产出槽或保证条件不受支持");}
            int[] chances=(int[])raw;
            long expected=0,minimum=0,maximum=0;
            for(int index=0;index<slots.length;index++){
                Object slot=slots[index];
                int count=stackCount(slot),chance=chances[index];
                if(count<1||chance<1||(index>0&&chance>=10000)||access.fluidDisplay(slot)!=null
                        ||!chanceOutput.equals(access.rawValue(slot).get("identity"))){
                    throw failure("GT概率产出只支持首槽保底与同一种物品的额外掉落");
                }
                if(chance>=10000){minimum=count;}
                maximum+=count;
                expected+=(long)count*chance;
            }
            if(minimum>0&&slots.length>2){throw failure("GT自动制作只支持保底首槽和一个额外产出槽");}
            if(expected!=weightedOutput||minimumOutput>=0&&(minimumOutput!=minimum||maximumOutput!=maximum)){
                throw failure("GT概率产量与NEI书签或同投影候选不一致");
            }
            minimumOutput=minimum;maximumOutput=maximum;
        }
        void verifyChancedDisplay(Object outputs)throws ReflectiveOperationException {
            Object[] parts=objects(outputs);
            if(parts.length<1||parts.length>64){throw failure("NEI概率产出槽布局不受支持");}
            long total=0;
            for(Object part:parts){
                long amount=((Number)guard.read(part,"amount")).longValue(),chance=((Number)guard.read(part,"chance")).longValue();
                Object[] options=objects(guard.read(part,"items"));
                if(amount<1||chance<1||options.length!=1||!Integer.valueOf(0).equals(guard.read(part,"activeIndex"))
                        ||access.fluidDisplay(options[0])!=null
                        ||amount!=stackCount(options[0])||!chanceOutput.equals(access.rawValue(options[0]).get("identity"))){
                    throw failure("NEI概率产出须是同一物品及其准确槽数量");
                }
                total=Math.addExact(total,Math.multiplyExact(amount,chance));
            }
            if(total!=weightedOutput){throw failure("NEI物化概率与书签加权产量不符");}
        }
        NeiFluidInputSlots fluidChoices(Object source,Object base,Map<String,Long> selectedFluids)throws ReflectiveOperationException {
            return fluidChoices(source,base,selectedFluids,true);
        }
        NeiFluidInputSlots fluidChoices(Object source,Object base,Map<String,Long> selectedFluids,boolean publishAlternatives)
                throws ReflectiveOperationException {
            Object raw=guard.read(source,"mAltFluidInputs");
            if(raw==null){return null;}
            Object[] rows=objects(raw),representatives=objects(base);
            if(rows.length==0){return null;}
            if(source.getClass()!=gtAltClass||rows.length>representatives.length){throw failure("原流体替代槽布局无效");}
            NeiFluidInputSlots slots=new NeiFluidInputSlots();
            boolean explicit=false;
            for(int index=0;index<representatives.length;index++){
                NeiPlanAdapter.FluidDisplay representative=fluidChoice(representatives[index]);
                Map<String,Long> slot=new LinkedHashMap<>();
                Object row=index<rows.length?rows[index]:null;
                if(row==null){
                    addFluidChoice(slot,representative);
                }else{
                    explicit=true;
                    // 显式空行在 NEI 可回退显示，GT 实际搬运逻辑却没有候选，必须拒绝。
                    for(Object alternative:objects(row)){addFluidChoice(slot,fluidChoice(alternative));}
                    if(!Long.valueOf(representative.amountMb).equals(slot.get(representative.identity))){
                        throw failure("GT流体替代槽缺失完整原始代表");
                    }
                }
                slots.add(slot);
                // 仅保存第一份，后续同投影的完整候选必须逐一与其一致。
                if(publishAlternatives&&matches==0&&slot.size()>1){
                    for(String bound:slot.keySet()){
                        if(!selectedFluids.containsKey(bound)){continue;}
                        Map<String,Long> ordered=new LinkedHashMap<>();
                        ordered.put(bound,slot.get(bound));
                        slot.keySet().stream().sorted().forEach(fluid->ordered.put(fluid,slot.get(fluid)));
                        fluidAlternatives.put(bound,Collections.unmodifiableMap(ordered));
                        break;
                    }
                }
            }
            return explicit?slots:null;
        }
        void verifyFluidChoices(Object positioned,NeiFluidInputSlots expected,Map<String,Long> selectedFluids)
                throws ReflectiveOperationException {
            NeiFluidInputSlots shown=new NeiFluidInputSlots();
            for(Object part:plainList(positioned,MAX_CANDIDATES)){
                Object[] items=objects(guard.read(part,"items"));
                if(items.length==0){throw failure("原始NEI候选槽为空");}
                if(access.fluidDisplay(items[0])==null){continue;}
                Map<String,Long> slot=new LinkedHashMap<>();
                for(Object item:items){addFluidChoice(slot,access.fluidDisplay(item));}
                shown.add(slot);
            }
            if(!expected.same(shown)){throw failure("原生流体候选与NEI原始槽身份或mB不一致");}
            Map<String,Long> declaredFluids=new LinkedHashMap<>();
            for(Object item:values(guard.read(selected,"ingredients"),4096)){
                NeiPlanAdapter.FluidDisplay fluid=access.fluidDisplay(item);
                if(fluid!=null){add(declaredFluids,fluid.identity,fluid.amountMb);}
            }
            expected.verifySelection(declaredFluids);
            expected.verifySelection(selectedFluids);
        }
        NeiItemInputSlots itemChoices(Object array,Map<String,Long> selectedItems)throws ReflectiveOperationException {
            NeiItemInputSlots result=new NeiItemInputSlots();boolean hasAlternatives=false;
            for(Object part:values(array,4096)){
                Object[] options=objects(guard.read(part,"items"));if(options.length==0){throw failure("原料候选槽为空");}
                long amount=((Number)guard.read(part,"amount")).longValue();
                if(amount==0){continue;} // 零量槽由 parts 逐一核对具体条件及概率。
                if(access.fluidDisplay(options[0])!=null){continue;}
                if(amount<1||!Integer.valueOf(10000).equals(guard.read(part,"chance"))){throw failure("物品候选数量或概率不符");}
                java.util.Set<String> identities=new java.util.HashSet<String>();
                for(Object option:options){
                    if(access.fluidDisplay(option)!=null||((Number)guard.readAlias(option,"stackSize","field_77994_a")).longValue()!=amount){throw failure("物品候选混入流体或不同数量");}
                    Object identity=access.rawValue(option).get("identity");
                    if(!(identity instanceof String)||catalysts.contains(identity)){
                        throw failure("物品候选身份未知或兼为催化剂");
                    }
                    identities.add((String)identity);
                    check();
                }
                result.add(identities,amount);
                hasAlternatives|=identities.size()>1;
            }
            if(!hasAlternatives){return null;}
            result.select(selectedItems,"materialized-nei-inputs");
            return result;
        }
        boolean accepts(NeiItemInputSlots slots,Object array,Map<String,Long> vector)throws ReflectiveOperationException {
            if(consumableStackCountAllowNullSlots(objects(array))!=slots.size()){return false;}
            Set<String> wildcard=new HashSet<>();
            for(String identity:vector.keySet()){if(wildcardDamage(identity)){wildcard.add(identity);}}
            slots.select(vector,wildcard,NeiFluidRecipeSource::matchesWildcardDamage,"plain-recipe-inputs");
            return true;
        }
        boolean plainItemsMatch(Object array,Map<String,Long> original,Map<String,Long> selected)throws ReflectiveOperationException {
            if(original.equals(selected)){return true;}
            if(original.keySet().stream().noneMatch(NeiFluidRecipeSource::wildcardDamage)
                    ||consumableStackCountAllowNullSlots(objects(array))!=original.size()){return false;}
            try{plainItemSlots(original,selected).select(selected,"plain-display-inputs");return true;}
            catch(ReflectiveOperationException noExactAllocation){return false;}
        }
        int consumableStackCountAllowNullSlots(Object[] stacks)throws ReflectiveOperationException {
            int count=0;
            for(Object stack:stacks){if(stack!=null&&stackCount(stack)>0){count++;}}
            return count;
        }
        private NeiItemInputSlots gtInputSlots(Object source,Object ingredients)throws ReflectiveOperationException {
            Object[] inputs=objects(guard.read(source,"mInputs"));
            Object raw=source.getClass().getMethod("getCachedCombinedItemInputs").invoke(source);
            Object[] matchers=objects(raw);
            Object cached=guard.read(source,"mergedInputCache"),inputsAtCacheTime=guard.read(source,"inputsAtCacheTime");
            if(cached!=raw||inputsAtCacheTime!=guard.read(source,"mInputs")){return null;}
            Class<?> itemStackClass=type("net.minecraft.item.ItemStack");
            Method matchesType=type("gregtech.api.util.GTRecipe$RecipeItemInput").getMethod("matchesType",itemStackClass);
            long[] totals=new long[matchers.length];
            List<Set<String>> representatives=new ArrayList<>(matchers.length);
            for(int i=0;i<matchers.length;i++){representatives.add(new HashSet<String>());}
            guard.value(matchers);
            for(Object input:inputs){
                check();
                if(input==null){return null;}
                int amount=stackCount(input);
                Object assigned=null;int assignedIndex=-1;
                for(int index=0;index<matchers.length;index++){
                    check();
                    Object matcher=matchers[index];
                    if(matcher==null||!"gregtech.api.util.GTRecipe$RecipeItemInput".equals(matcher.getClass().getName())){return null;}
                    if(Boolean.TRUE.equals(matchesType.invoke(matcher,input))){assigned=matcher;assignedIndex=index;break;}
                }
                if(assigned==null){return null;}
                totals[assignedIndex]=Math.addExact(totals[assignedIndex],amount);
                if(amount>0){representatives.get(assignedIndex).add((String)access.rawValue(input).get("identity"));}
            }
            freezeGtInputMatchers(matchers);
            NeiItemInputSlots result=new NeiItemInputSlots();
            for(int index=0;index<matchers.length;index++){
                check();
                Object matcher=matchers[index];
                Object inputAmount=guard.read(matcher,"inputAmount");
                if(!(inputAmount instanceof Long)||((Long)inputAmount).longValue()!=totals[index]){return null;}
                if(totals[index]>Integer.MAX_VALUE){return null;}
                int amount=(int)totals[index];
                if(amount==0){continue;}
                Set<String> reps=representatives.get(index);
                if(reps.isEmpty()){return null;}
                Set<String> accepted=verifiedGtInputCandidates(matcher,reps,amount,ingredients);
                accepted.addAll(reps);
                result.add(accepted,amount);
            }
            return result;
        }
        private boolean gtInputVectorMatches(NeiItemInputSlots slots,Map<String,Long> vector,String scope){
            try{slots.select(vector,scope);return true;}
            catch(ReflectiveOperationException mismatch){return false;}
        }
        NeiItemInputSlots plainItemSlots(Map<String,Long> original,Map<String,Long> selected){
            NeiItemInputSlots nativeSlots=new NeiItemInputSlots();
            for(Map.Entry<String,Long> slot:original.entrySet()){
                String key=slot.getKey();Set<String> choices=new HashSet<>();choices.add(key);
                if(wildcardDamage(key)){
                    for(String identity:selected.keySet()){if(matchesWildcardDamage(key,identity)){choices.add(identity);}}
                }
                nativeSlots.add(choices,slot.getValue());
            }
            return nativeSlots;
        }
        void verifyPositionedChoices(Object positioned,NeiItemInputSlots expected,Map<String,Long> selectedItems)throws ReflectiveOperationException {
            List<?> original=plainList(positioned,MAX_CANDIDATES);
            for(Object part:original){
                Object[] options=objects(guard.read(part,"items"));if(options.length==0){throw failure("NEI原始候选槽为空");}
                if(stackCount(options[0])==0){continue;} // 已由 verifyPositionedCircuit 核对整个电路槽。
                if(access.fluidDisplay(options[0])!=null){continue;}
                int amount=stackCount(options[0]);
                for(Object option:options){
                    Object identity=access.rawValue(option).get("identity");
                    if(access.fluidDisplay(option)!=null||!(identity instanceof String)
                            ||((Number)guard.readAlias(option,"stackSize","field_77994_a")).longValue()!=amount){throw failure("NEI原始物品候选槽数量、类型或身份不符");}
                    check();
                }
                if(!Integer.valueOf(10000).equals(guard.read(part,"chance"))){throw failure("物化与原始NEI槽候选不一致");}
            }
            // 使用精确 NEI 的逐槽物化处理隐藏候选及全隐藏回退，保留原槽位置和数量。
            Method project=type("codechicken.nei.recipe.Recipe$RecipeIngredient").getMethod("of",type("codechicken.nei.PositionedStack"));
            Object[] projected=new Object[original.size()];
            for(int index=0;index<original.size();index++){
                projected[index]=project.invoke(null,original.get(index));check();
            }
            if(!expected.sameInOrder(itemChoices(projected,selectedItems))){
                throw failure("物化物品候选与NEI逐槽可见投影不符");
            }
        }
        private void retainCatalystChoices(Map<String,Set<String>> candidates,String bound,Object[] options)
                throws ReflectiveOperationException {
            Set<String> shown=new HashSet<>();
            for(Object option:options){
                String identity=conditionIdentity(option);
                if(!catalysts.contains(identity)&&concreteDamage(identity)&&!NeiPlanAdapter.isCircuitItem(identity)){
                    shown.add(identity);
                }
            }
            Set<String> prior=candidates.putIfAbsent(bound,shown);
            if(prior!=null){prior.retainAll(shown);}
        }
        void verifyPositionedCircuit(Object positioned,Map<String,Set<String>> candidateCatalysts)throws ReflectiveOperationException {
            String found=null;
            Set<String> foundCatalysts=new HashSet<>();
            for(Object part:plainList(positioned,MAX_CANDIDATES)){
                Object[] options=objects(guard.read(part,"items"));
                Object selectedStack=guard.read(part,"item");
                boolean zero=selectedStack!=null&&stackCount(selectedStack)==0;
                for(Object option:options){zero|=stackCount(option)==0;}
                if(!zero){continue;}
                if(!Integer.valueOf(10000).equals(guard.read(part,"chance"))){
                    throw failure("原生 NEI 零消耗原料必须为确定条件");
                }
                freeze(selectedStack);
                conditionIdentity(selectedStack);
                String catalyst=catalystFromChoices(options);
                if(catalyst!=null){
                    foundCatalysts.add(catalyst);
                    retainCatalystChoices(candidateCatalysts,catalyst,options);
                }else{
                    if(options.length!=1){throw failure("原生NEI虚拟电路必须是唯一候选");}
                    found=recordCircuit(found,options[0]);
                    requireCircuit(found,recordCircuit(null,selectedStack));
                }
            }
            requireCircuit(selectedCircuit,found);
            requireCatalysts(foundCatalysts);
        }
        int stackCount(Object stack)throws ReflectiveOperationException {
            Object count=guard.readAlias(stack,"stackSize","field_77994_a");
            if(!(count instanceof Integer)){throw failure("原物品数量类型无效");}
            return (Integer)count;
        }
        String recordCircuit(String previous,Object stack)throws ReflectiveOperationException {
            if(previous!=null){
                throw failure("GT虚拟电路须是唯一的零数量物品输入");
            }
            String identity=conditionIdentity(stack);
            if(!NeiPlanAdapter.isVirtualCircuitIdentity(identity)){
                throw failure("零数量输入不是正规GT虚拟编程电路");
            }
            return identity;
        }
        String conditionIdentity(Object stack)throws ReflectiveOperationException {
            if(stackCount(stack)!=0||access.fluidDisplay(stack)!=null){throw failure("零消耗条件的原生栈无效");}
            Object identity=access.rawValue(stack).get("identity");check();
            if(!(identity instanceof String)){throw failure("零消耗条件物品身份无效");}
            return (String)identity;
        }
        String catalystFromChoices(Object[] choices)throws ReflectiveOperationException {
            String selected=null;
            for(Object choice:choices){
                String identity=conditionIdentity(choice);
                if(!catalysts.contains(identity)){continue;}
                if(selected!=null&&!selected.equals(identity)){throw failure("同一原生槽对应多个已选催化剂");}
                selected=identity;
            }
            return selected;
        }
        int consumableStackCount(Object[] stacks)throws ReflectiveOperationException {
            int count=0;
            for(Object stack:stacks){if(stackCount(stack)>0){count++;}}
            return count;
        }
        void requireCatalysts(Set<String> observed)throws ReflectiveOperationException {
            if(!catalysts.equals(observed)){throw failure("GT 实体催化剂条件与已选配方不同");}
        }
        void requireCircuit(String expected,String observed)throws ReflectiveOperationException {
            if(!java.util.Objects.equals(expected,observed)){throw failure("GT虚拟电路编号或有无与已选配方不同");}
        }
        void freezeSource(Object source)throws ReflectiveOperationException {
            if(chanceOutput!=null){guard.read(source,"mSpecialValue");}
            if(source.getClass()==gtAltClass){
                guard.read(source,"mOreDictIds");
                Object rows=guard.read(source,"mOreDictAlt");
                if(rows!=null){for(Object row:objects(rows)){if(row!=null){for(Object choice:objects(row)){freeze(choice);}}}}
            }
            for(String name:new String[]{"mInputs","mOutputs"}){Object array=guard.read(source,name);for(Object item:objects(array)){if(item!=null){freeze(item);}}}
            for(String name:new String[]{"mFluidInputs","mFluidOutputs","mAltFluidInputs"}){freezeFluids(guard.read(source,name));}
            for(String name:new String[]{"mInputChances","mOutputChances","mFluidInputChances","mFluidOutputChances","mSpecialItems","mFakeRecipe"}){guard.read(source,name);}
        }
        Map<String,String> verifyOreAlternatives(Object source,NeiItemInputSlots displayed,Map<String,Long> selected,Object ingredients,
                Map<String,Set<String>> candidateAlternatives,Map<String,Set<String>> candidateCatalysts)
                throws ReflectiveOperationException {
            Object[] inputs=objects(guard.read(source,"mInputs"));
            Object rawRows=guard.read(source,"mOreDictAlt");
            Object[] rows=rawRows==null?new Object[0]:objects(rawRows);
            int[] oreIds=(int[])guard.read(source,"mOreDictIds");
            NeiItemInputSlots sourceDisplay=new NeiItemInputSlots(),consumable=new NeiItemInputSlots();
            List<String> representatives=new ArrayList<>();
            List<Set<String>> authorized=new ArrayList<>(),positiveSlots=new ArrayList<>(),zeroSlots=new ArrayList<>();
            Object[] gtInputMatchers=displayed==null?new Object[0]:alignedGtInputMatchers(source,inputs,oreIds);
            Set<String> wildcardRepresentatives=new HashSet<>();
            Map<Integer,Set<String>> previousByOre=new HashMap<>();
            Set<Integer> catalystOreIds=new HashSet<>();
            Map<String,String> originalCatalysts=new LinkedHashMap<>();
            for(int i=0;i<inputs.length;i++){
                Object input=inputs[i];
                int amount=stackCount(input);
                String identity=(String)access.rawValue(input).get("identity");
                Object[] alternatives=i<rows.length&&rows[i]!=null?objects(rows[i]):new Object[0];
                Set<String> identities=new HashSet<>();
                for(Object alternative:alternatives){
                    Object candidate=access.rawValue(alternative).get("identity");
                    if(!(candidate instanceof String)||stackCount(alternative)!=amount){
                        throw failure("GT原槽替代身份或数量不符");
                    }
                    if(!identities.add((String)candidate)&&amount==0){
                        throw failure("GT零消耗原槽含重复替代身份");
                    }
                }
                if(identities.isEmpty()){identities.add(identity);}
                // 本版 GT 仅在 oreDictId 非负时把显式替代列表交给实际输入匹配器。
                boolean matchesAlternatives=oreIds!=null&&i<oreIds.length&&oreIds[i]>=0;
                if(amount==0){
                    Set<String> matches=new HashSet<>(matchesAlternatives?identities:java.util.Collections.singleton(identity));
                    zeroSlots.add(new HashSet<>(matches));
                    if(matches.equals(java.util.Collections.singleton(selectedCircuit))){continue;}
                    matches.retainAll(catalysts);
                    if(matches.size()!=1){throw failure("GT 原始零消耗槽与已选催化剂不符或多解");}
                    String catalyst=matches.iterator().next();
                    // 同一实体存在条件可能重复，只保留每个原生零量槽都能接受的身份。
                    Set<String> allowed=candidateCatalysts.get(catalyst);
                    if(matchesAlternatives&&alternatives.length>0){allowed.retainAll(identities);}
                    else{allowed.clear();}
                    if(matchesAlternatives){catalystOreIds.add(oreIds[i]);}
                    String prior=originalCatalysts.putIfAbsent(identity,catalyst);
                    if(prior!=null&&!prior.equals(catalyst)){
                        throw failure("重复原始催化剂身份对应多个已选条件");
                    }
                    continue;
                }
                if(displayed==null&&!identities.equals(java.util.Collections.singleton(identity))){
                    throw failure("GT原槽含未在当前NEI配方显示的替代");
                }
                Set<String> nativeCandidates=amount>0&&displayed!=null&&i<gtInputMatchers.length&&gtInputMatchers[i]!=null
                        ?verifiedGtInputCandidates(gtInputMatchers[i],identity,amount,ingredients):Collections.emptySet();
                Set<String> acceptedIdentities=new HashSet<>();
                acceptedIdentities.add(identity);
                if(matchesAlternatives){acceptedIdentities.addAll(identities);}
                acceptedIdentities.addAll(nativeCandidates);
                sourceDisplay.add(acceptedIdentities,amount);
                representatives.add(identity);
                if(catalysts.contains(identity)||!java.util.Collections.disjoint(catalysts,acceptedIdentities)){
                    throw failure("GT 消耗原料候选同时可匹配催化剂");
                }
                if(matchesAlternatives){
                    Set<String> previous=previousByOre.put(oreIds[i],identities);
                    if(previous!=null&&!previous.equals(identities)){throw failure("同一矿辞输入合并后的替代条件不一致");}
                }
                Set<String> matches=new HashSet<>(acceptedIdentities);
                positiveSlots.add(new HashSet<>(matches));
                authorized.add(matchesAlternatives&&alternatives.length>0||!nativeCandidates.isEmpty()
                        ?new HashSet<>(matches):Collections.emptySet());
                if(matchesAlternatives&&alternatives.length>0){
                    for(String candidate:identities){
                        if(!wildcardDamage(candidate)){continue;}
                        if(candidate.equals(identity)){wildcardRepresentatives.add(identity);}
                        for(String chosen:selected.keySet()){
                            if(matchesWildcardDamage(candidate,chosen)){matches.add(chosen);}
                        }
                    }
                }
                consumable.add(matches,amount);
            }
            if(!java.util.Collections.disjoint(catalystOreIds,previousByOre.keySet())){
                throw failure("同一 GT 矿辞条件同时用于消耗和催化");
            }
            candidateCatalysts.forEach((bound,allowed)->allowed.removeIf(identity->
                    positiveSlots.stream().anyMatch(slot->matchesSlot(slot,identity))
                    ||zeroSlots.stream().anyMatch(slot->!slot.contains(bound)&&matchesSlot(slot,identity))));
            if(displayed!=null){
                List<String> nativeSelection;
                try{nativeSelection=consumable.select(selected,"gt-native-consumable-inputs");}
                catch(ReflectiveOperationException mismatch){
                    String detail=TreeCaptureDiagnostics.detail(mismatch);
                    String oreDetail=oreDictionaryDiagnostic(inputs,rows,oreIds,ingredients,selected);
                    throw TreeCaptureDiagnostics.rejection(mismatch.getMessage(),
                            "oreDict="+oreDetail+" "+(detail==null?"mappingFailure=unavailable":detail));
                }
                if(!sourceDisplay.same(displayed)){
                    // GT 界面会扩展显示候选。所选物必须能被 GT 消耗，原生代表也须出现在同一显示槽。
                    Map<String,String> nativeBySelection=new HashMap<>();
                    for(int i=0;i<nativeSelection.size();i++){nativeBySelection.put(nativeSelection.get(i),representatives.get(i));}
                    List<String> displaySelection=displayed.select(selected,"gt-nei-displayed-inputs");
                    for(int i=0;i<displaySelection.size();i++){
                        String representative=nativeBySelection.get(displaySelection.get(i));
                        if(!displayed.offers(i,representative)&&!(wildcardRepresentatives.contains(representative)
                                &&displayed.offers(i,choice->matchesWildcardDamage(representative,choice)))){
                            throw failure("GT原料代表与树选物不在同一NEI候选槽");
                        }
                    }
                }
                proveSlotAlternatives(candidateAlternatives,displayed,selected,nativeSelection,authorized,positiveSlots,zeroSlots);
            }
            return originalCatalysts;
        }
        private Object[] alignedGtInputMatchers(Object source,Object[] inputs,int[] oreIds){
            try{
                Object raw=source.getClass().getMethod("getCachedCombinedItemInputs").invoke(source);
                Object[] matchers=objects(raw);
                Object cached=guard.read(source,"mergedInputCache");
                Object inputsAtCacheTime=guard.read(source,"inputsAtCacheTime");
                Object rawInputs=guard.read(source,"mInputs");
                if(cached!=raw||inputsAtCacheTime!=rawInputs){return new Object[0];}
                if(matchers.length!=inputs.length){return new Object[0];}
                for(int i=0;i<inputs.length;i++){
                    Object matcher=matchers[i];
                    if(matcher==null||!"gregtech.api.util.GTRecipe$RecipeItemInput".equals(matcher.getClass().getName())){
                        return new Object[0];
                    }
                    Object stack=matcher.getClass().getField("unifiedStack").get(matcher);
                    Object count=matcher.getClass().getField("inputAmount").get(matcher);
                    Object ore=matcher.getClass().getField("oreDictId").get(matcher);
                    Object expected=access.rawValue(inputs[i]).get("identity");
                    Object actual=stack==null?null:access.rawValue(stack).get("identity");
                    int expectedOre=oreIds!=null&&i<oreIds.length?oreIds[i]:-1;
                    if(!(expected instanceof String)||!expected.equals(actual)||!(count instanceof Long)
                            ||((Long)count).longValue()!=stackCount(inputs[i])||!(ore instanceof Integer)
                            ||((Integer)ore).intValue()!=expectedOre){return new Object[0];}
                }
                freezeGtInputMatchers(matchers);
                return matchers;
            }catch(ReflectiveOperationException|RuntimeException unavailable){
                return new Object[0];
            }
        }
        private void freezeGtInputMatchers(Object[] matchers)throws ReflectiveOperationException {
            guard.value(matchers);
            for(Object matcher:matchers){
                freeze(guard.read(matcher,"unifiedStack"));
                guard.read(matcher,"inputAmount");guard.read(matcher,"usesNbtMatching");
                guard.read(matcher,"oreDictId");
                Object alternatives=guard.read(matcher,"alternativeStacks");
                if(alternatives!=null){for(Object alternative:objects(alternatives)){freeze(alternative);}}
            }
        }
        private Set<String> verifiedGtInputCandidates(Object matcher,String representative,long amount,Object ingredients)
                throws ReflectiveOperationException {
            return verifiedGtInputCandidates(matcher,Collections.singleton(representative),amount,ingredients);
        }
        private Set<String> verifiedGtInputCandidates(Object matcher,Set<String> representatives,long amount,Object ingredients)
                throws ReflectiveOperationException {
            Set<String> result=new HashSet<>();
            Class<?> itemStackClass=type("net.minecraft.item.ItemStack");
            Class<?> itemDataClass=type("gregtech.api.objects.ItemData");
            Class<?> unificator=type("gregtech.api.util.GTOreDictUnificator");
            Method getItemData=unificator.getMethod("getItemData",itemStackClass);
            Method matchesRecipe=matcher.getClass().getMethod("matchesRecipe",itemDataClass,itemStackClass);
            Object selectedPart=null;
            for(Object part:values(ingredients,MAX_CANDIDATES)){
                if(((Number)guard.read(part,"amount")).longValue()!=amount
                        ||!Integer.valueOf(10000).equals(guard.read(part,"chance"))){continue;}
                Object[] options=objects(guard.read(part,"items"));
                boolean representativeShown=false;
                for(Object option:options){
                    if(stackCount(option)!=amount||access.fluidDisplay(option)!=null){continue;}
                    Object candidate=access.rawValue(option).get("identity");
                    if(representatives.contains(candidate)){representativeShown=true;break;}
                }
                if(representativeShown){
                    if(selectedPart!=null){return Collections.emptySet();}
                    selectedPart=part;
                }
            }
            if(selectedPart==null){return result;}
            for(Object option:objects(guard.read(selectedPart,"items"))){
                check();
                if(stackCount(option)!=amount||access.fluidDisplay(option)!=null){continue;}
                Object candidate=access.rawValue(option).get("identity");
                if(!(candidate instanceof String)||catalysts.contains(candidate)){continue;}
                Object data=getItemData.invoke(null,option);
                Object accepted=matchesRecipe.invoke(matcher,data,option);
                if(Boolean.TRUE.equals(accepted)){result.add((String)candidate);}
            }
            return result;
        }
        private String oreDictionaryDiagnostic(Object[] inputs,Object[] rows,int[] oreIds,Object ingredients,
                Map<String,Long> selected){
            try{
                Class<?> itemStackClass=type("net.minecraft.item.ItemStack");
                Class<?> oreDictionary=type("net.minecraftforge.oredict.OreDictionary");
                Method getOreIds=oreDictionary.getMethod("getOreIDs",itemStackClass);
                Method getOreName=oreDictionary.getMethod("getOreName",int.class);
                Map<String,Object> selectedStacks=new LinkedHashMap<>();
                Set<String> sourceIdentities=new HashSet<>();
                for(Object input:inputs){sourceIdentities.add((String)access.rawValue(input).get("identity"));}
                for(Object row:rows){if(row!=null){for(Object option:objects(row)){sourceIdentities.add((String)access.rawValue(option).get("identity"));}}}
                for(Object part:values(ingredients,MAX_CANDIDATES)){
                    Object[] options=objects(guard.read(part,"items"));
                    if(options.length==0||access.fluidDisplay(options[0])!=null
                            ||((Number)guard.read(part,"amount")).longValue()<1){continue;}
                    for(Object option:options){
                        Object rawIdentity=access.rawValue(option).get("identity");
                        if(rawIdentity instanceof String&&selected.containsKey(rawIdentity)){
                            selectedStacks.putIfAbsent((String)rawIdentity,option);
                        }
                    }
                }
                String selectedIdentity=null;
                for(Map.Entry<String,Long> entry:selected.entrySet()){
                    if(selectedStacks.containsKey(entry.getKey())&&!sourceIdentities.contains(entry.getKey())){
                        selectedIdentity=entry.getKey();break;
                    }
                }
                if(selectedIdentity==null){
                    for(String identity:selected.keySet()){if(selectedStacks.containsKey(identity)){selectedIdentity=identity;break;}}
                }
                StringBuilder detail=new StringBuilder("selectedItem=");
                int[] selectedOreIds=null;
                if(selectedIdentity==null){detail.append("unavailable");}
                else{
                    Object stack=selectedStacks.get(selectedIdentity);
                    selectedOreIds=readOreIds(getOreIds,stack);
                    detail.append(TreeCaptureDiagnostics.identity(selectedIdentity)).append("{oreIds=")
                            .append(formatOreIds(selectedOreIds,getOreName)).append('}');
                }
                detail.append(" gtSlots=[");
                int count=Math.min(inputs.length,8);
                for(int i=0;i<count;i++){
                    if(i>0){detail.append(';');}
                    int oreId=oreIds!=null&&i<oreIds.length?oreIds[i]:-1;
                    detail.append(i).append('=').append(oreId);
                    if(oreId>=0&&contains(selectedOreIds,oreId)){detail.append(':').append(safeOreName(getOreName,oreId));}
                }
                if(inputs.length>count){detail.append(";omittedSlots=").append(inputs.length-count);}
                return detail.append(']').toString();
            }catch(ReflectiveOperationException|RuntimeException unavailable){
                return "unavailable="+unavailable.getClass().getSimpleName();
            }
        }
        private int[] readOreIds(Method getOreIds,Object stack){
            try{
                Object ids=getOreIds.invoke(null,stack);
                return ids instanceof int[]?(int[])ids:null;
            }catch(ReflectiveOperationException|RuntimeException unavailable){
                return null;
            }
        }
        private String formatOreIds(int[] ids,Method getOreName){
            if(ids==null){return "unavailable";}
            StringBuilder result=new StringBuilder("[");
            int count=Math.min(ids.length,8);
            for(int i=0;i<count;i++){
                    if(i>0){result.append(',');}
                    result.append(ids[i]).append(':').append(safeOreName(getOreName,ids[i]));
            }
            if(ids.length>count){if(count>0){result.append(',');}result.append("omitted=").append(ids.length-count);}
            return result.append(']').toString();
        }
        private boolean contains(int[] values,int expected){
            if(values==null){return false;}
            for(int value:values){if(value==expected){return true;}}
            return false;
        }
        private String safeOreName(Method getOreName,int oreId){
            try{
                Object name=getOreName.invoke(null,oreId);
                if(!(name instanceof String)){return "unknown";}
                String value=(String)name;
                int limit=value.length()>32?31:32;
                StringBuilder safe=new StringBuilder(Math.min(value.length(),limit+1));
                for(int i=0;i<value.length()&&safe.length()<limit;i++){
                    char character=value.charAt(i);
                    safe.append(Character.isLetterOrDigit(character)||character=='_'||character=='.'||character=='/'||character==':'||character=='-'?character:'_');
                }
                if(value.length()>safe.length()){safe.append('~');}
                return safe.toString();
            }catch(ReflectiveOperationException|RuntimeException unavailable){
                return "unavailable";
            }
        }
        void freezeFluids(Object value)throws ReflectiveOperationException {
            if(value==null){return;}guard.value(value);
            for(Object fluid:objects(value)) {
                if(fluid==null){continue;}if(fluid.getClass().isArray()){freezeFluids(fluid);continue;}
                if(fluid.getClass()!=fluidStackClass){throw failure("原流体元素类型未知");}
                guard.read(fluid,"amount");guard.read(fluid,"tag");guard.read(fluid,"fluid");
                Object delegate=guard.read(fluid,"fluidDelegate");
                if(delegate==null||delegate.getClass()!=type("net.minecraftforge.fluids.FluidRegistry$FluidDelegate")){throw failure("原流体注册委托未知");}
                guard.read(delegate,"name");guard.read(delegate,"fluid");
            }
        }
        void freezePositioned(Object value)throws ReflectiveOperationException {
            guard.value(value);
            List<?> values=plainList(value,MAX_CANDIDATES);
            for(Object positioned:values){
                for(String name:new String[]{"items","item","chance","relx","rely"}){Object field=guard.read(positioned,name);if(name.equals("items")){for(Object stack:objects(field)){freeze(stack);}}}
            }
        }
        void freezeActual(Object actual)throws ReflectiveOperationException {
            guard.read(actual,"handlerName");guard.read(actual,"recipeId");
            for(String name:new String[]{"ingredients","results"}){
                for(Object part:values(guard.read(actual,name),4096)){
                    guard.read(part,"activeIndex");guard.read(part,"amount");guard.read(part,"chance");
                    for(Object stack:objects(guard.read(part,"items"))){freeze(stack);}
                }
            }
        }
        void freezeId(Object id)throws ReflectiveOperationException {
            if(id==null||id.getClass()!=recipeIdClass){throw failure("来源候选配方键类型未知");}
            guard.read(id,"handlerName");
            for(Object ingredient:values(guard.read(id,"ingredients"),4096)){freeze(ingredient);}
            Object result=guard.read(id,"result");
            if(stacks.size()>=8192){throw failure("原配方原物品/显示超过8192个冻结栈预算");}
            stacks.add(access.rawRecipeResultStack(result));check();
        }
        void freeze(Object stack)throws ReflectiveOperationException {
            if(stack==null){throw failure("原物品或显示含空候选");}
            if(stacks.size()>=8192){throw failure("原配方原物品/显示超过8192个冻结栈预算");}
            stacks.add(access.rawStack(stack));check();
        }
        Map<String,Long> itemVector(Object array,boolean input)throws ReflectiveOperationException {
            return itemVector(array,input,java.util.Collections.emptyMap(),false);
        }
        Map<String,Long> itemVector(Object array,boolean input,Map<String,String> originalCatalysts)throws ReflectiveOperationException {
            return itemVector(array,input,originalCatalysts,false);
        }
        Map<String,Long> itemVector(Object array,boolean input,Map<String,String> originalCatalysts,boolean allowNullSlots)
                throws ReflectiveOperationException {
            guard.value(array);Map<String,Long> vector=new LinkedHashMap<String,Long>();
            String found=null;
            Set<String> foundCatalysts=new HashSet<>();
            for(Object item:objects(array)) {
                if(item==null&&allowNullSlots){continue;}
                freeze(item);int count=stackCount(item);
                if(input&&count==0){
                    String identity=conditionIdentity(item);
                    String selected=originalCatalysts.getOrDefault(identity,identity);
                    if(catalysts.contains(selected)){foundCatalysts.add(selected);}
                    else{found=recordCircuit(found,item);}
                    continue;
                }
                Object identity=access.rawValue(item).get("identity");check();
                if(!(identity instanceof String)){throw failure("原物品完整身份无效");}
                if(input&&catalysts.contains(identity)){throw failure("原消耗物品同时作为催化剂");}
                add(vector,(String)identity,count);
            }
            if(input){requireCircuit(selectedCircuit,found);requireCatalysts(foundCatalysts);}
            return vector;
        }
        Map<String,Long> fluidVector(Object array)throws ReflectiveOperationException {
            freezeFluids(array);Map<String,Long> vector=new LinkedHashMap<String,Long>();
            for(Object stack:objects(array)) {
                NeiPlanAdapter.FluidDisplay fluid=fluidChoice(stack);
                add(vector,fluid.identity,fluid.amountMb);
            }
            return vector;
        }
        NeiPlanAdapter.FluidDisplay fluidChoice(Object stack)throws ReflectiveOperationException {
            Class<?> registry=type("net.minecraftforge.fluids.FluidRegistry");Object mapping=guard.read(registry,"fluids");
            if(!(mapping instanceof Map<?,?>)){throw failure("正规流体注册表形状未知");}
            if(stack==null||stack.getClass()!=fluidStackClass||guard.read(stack,"tag")!=null){throw failure("原流体带NBT或空项，不能用丢tag显示许可");}
            Object fluid=fluidStackClass.getMethod("getFluid").invoke(stack);
            Object name=registry.getMethod("getFluidName",fluidClass).invoke(null,fluid);
            if(!(name instanceof String)||((String)name).isEmpty()||((String)name).length()>1024
                    ||registry.getMethod("getFluid",String.class).invoke(null,name)!=fluid){throw failure("原流体完整注册身份未知或变化");}
            long amount=((Number)guard.read(stack,"amount")).longValue();check();
            return new NeiPlanAdapter.FluidDisplay((String)name,amount);
        }
        void addFluidChoice(Map<String,Long> slot,NeiPlanAdapter.FluidDisplay fluid)throws ReflectiveOperationException {
            if(fluid==null||slot.putIfAbsent(fluid.identity,fluid.amountMb)!=null){
                throw failure("同一流体槽的候选含未知、混合或重复身份");
            }
        }
        @SuppressWarnings("unchecked") Object apply(Object getter,Object source)throws ReflectiveOperationException {
            if(!(getter instanceof Function<?,?>)){throw failure("GT正规显示getter缺失");}
            Object value=((Function<Object,Object>)getter).apply(source);check();guard.value(value);return value;
        }
        void chances(Object source,String name)throws ReflectiveOperationException {
            Object raw=guard.read(source,name);if(raw==null){return;}if(!(raw instanceof int[])){throw failure("原配方chance类型未知");}
            for(int value:(int[])raw){if(value!=10000){throw failure("原配方含概率、工具或消耗返还语义");}}
        }
        Map<String,Long> parts(Object array,Map<String,Long> fluids,NeiItemInputSlots alternatives,
                Map<String,Long> expectedItems,boolean input,boolean itemOutputOnly,NeiFluidInputSlots fluidChoices)
                throws ReflectiveOperationException {
            Map<String,Long> vector=new LinkedHashMap<String,Long>();
            List<?> parts=values(array,4096);int itemSlot=0;
            List<String> selectedSlots=alternatives==null?null:alternatives.select(expectedItems);
            String found=null;
            Set<String> foundCatalysts=new HashSet<>();
            for(Object part:parts) {
                Object[] choices=objects(guard.read(part,"items"));
                int index=((Number)guard.read(part,"activeIndex")).intValue();long amount=((Number)guard.read(part,"amount")).longValue();
                if(choices.length==0||index<0||index>=choices.length||amount<0||!Integer.valueOf(10000).equals(guard.read(part,"chance"))){throw failure("同投影显示候选/概率/数量无效");}
                if(amount==0){
                    if(!input){throw failure("只有受支持的 GT 输入条件允许零数量");}
                    String catalyst=catalystFromChoices(choices);
                    if(catalyst!=null){foundCatalysts.add(catalyst);}
                    else{
                        if(choices.length!=1){throw failure("零数量编程电路必须是唯一候选");}
                        found=recordCircuit(found,choices[index]);
                    }
                    continue;
                }
                java.util.Set<String> identities=new java.util.LinkedHashSet<String>();
                Map<String,Long> fluidSlotChoices=fluidChoices==null?null:new LinkedHashMap<>();
                Boolean fluidSlot=null;
                String activeIdentity=null;
                for(int at=0;at<choices.length;at++){
                    Object choice=choices[at];
                    NeiPlanAdapter.FluidDisplay display=access.fluidDisplay(choice);
                    check();
                    boolean fluid=display!=null;
                    if(fluidSlot!=null&&fluidSlot.booleanValue()!=fluid){throw failure("同一显示槽混有物品和流体候选");}
                    fluidSlot=fluid;
                    if(fluid){
                        if(at==index&&display.amountMb!=amount){throw failure("同投影显示流体mB不符");}
                        if(fluidSlotChoices!=null){addFluidChoice(fluidSlotChoices,display);}
                        identities.add(display.identity);
                    }else{
                        if(((Number)guard.readAlias(choice,"stackSize","field_77994_a")).longValue()!=amount){throw failure("同投影显示物品数量不符");}
                        String identity=(String)access.rawValue(choice).get("identity");
                        identities.add(identity);
                        if(at==index){activeIdentity=identity;}
                    }
                }
                boolean fluid=Boolean.TRUE.equals(fluidSlot);
                if(fluid&&fluidChoices!=null){fluidChoices.add(fluidSlotChoices);continue;}
                if(!fluid&&alternatives!=null&&!alternatives.matches(itemSlot,identities,amount)){
                    throw failure("同投影物品候选不属于已核验的原料集合");
                }
                if(!fluid&&itemOutputOnly&&parts.size()==1&&expectedItems.size()>1){
                    if(!identities.equals(expectedItems.keySet())
                            ||expectedItems.values().stream().anyMatch(expected->expected!=amount)){
                        throw failure("同投影产物候选与原生输出集合或数量不符");
                    }
                    vector.putAll(expectedItems);
                    continue;
                }
                String chosen;
                if(!fluid&&alternatives!=null){
                    chosen=selectedSlots.get(itemSlot++);
                }else if(identities.size()==1){
                    chosen=identities.iterator().next();
                }else if(!fluid&&itemOutputOnly&&parts.size()==1&&expectedItems.size()==1){
                    // 只接受已由原配方和 getter 独立确认的唯一物品产物，轮播项不授予执行权限。
                    Map.Entry<String,Long> exact=expectedItems.entrySet().iterator().next();
                    if(exact.getValue()!=amount||!identities.contains(exact.getKey())){
                        throw failure("显示槽缺少同数量的原配方产物");
                    }
                    chosen=exact.getKey();
                }else if(!input&&!fluid&&activeIdentity!=null){
                    // 非活动 NEI 输出轮播项不决定机器产物。活动项仍须与原生输出身份和数量完全相同。
                    Long nativeAmount=expectedItems.get(activeIdentity);
                    if(nativeAmount==null||nativeAmount.longValue()!=amount){
                        throw failure("同投影活动产物与原生输出身份或数量不符");
                    }
                    chosen=activeIdentity;
                }else{throw failure("同投影显示含多义身份候选");}
                add(fluid?fluids:vector,chosen,amount);
            }
            if(input){requireCircuit(selectedCircuit,found);requireCatalysts(foundCatalysts);}
            return vector;
        }
        @Override public void verify()throws ReflectiveOperationException {
            check();guard.verify(started,access);for(NeiPlanAdapter.RawStack stack:stacks){check();if(!stack.unchanged()){throw failure("末次查询改变原物品或流体显示，整份来源证明作废");}}
        }
        @Override public void verifyFresh(long freshStarted,long budgetNanos,NeiPlanAdapter.FreshCheck freshCheck)
                throws ReflectiveOperationException {
            freshCheck.check();guard.verifyFresh(freshStarted,budgetNanos,access,freshCheck);
            for(NeiPlanAdapter.RawStack stack:stacks){freshCheck.check();if(!stack.unchanged()){throw failure("末次查询改变原物品或流体显示，整份来源证明作废");}freshCheck.check();}
        }
    }

    private static final class OutputSlot {
        final String identity;
        final int amount,chance;
        OutputSlot(String identity,int amount,int chance){this.identity=identity;this.amount=amount;this.chance=chance;}
    }
    private static boolean wildcardDamage(String identity){
        int offset=damageOffset(identity);
        return offset>=0&&identity.startsWith("32767:",offset);
    }
    private static boolean concreteDamage(String identity){
        int offset=damageOffset(identity),end=offset<0?-1:identity.indexOf(':',offset);
        if(end<=offset){return false;}
        try{int damage=Integer.parseInt(identity.substring(offset,end));return damage>=0&&damage<32767;}
        catch(NumberFormatException invalid){return false;}
    }
    private static boolean matchesSlot(Set<String> patterns,String identity){
        if(patterns.contains(identity)){return true;}
        for(String pattern:patterns){if(matchesWildcardDamage(pattern,identity)){return true;}}
        return false;
    }
    private static boolean matchesWildcardDamage(String representative,String selected){
        int offset=damageOffset(representative),actualOffset=damageOffset(selected);
        if(offset<0||offset!=actualOffset||!representative.startsWith("32767:",offset)
                ||!representative.regionMatches(0,selected,0,offset)){return false;}
        int end=selected.indexOf(':',actualOffset);
        if(end<=actualOffset||!representative.substring(offset+6).equals(selected.substring(end+1))){return false;}
        try{int damage=Integer.parseInt(selected.substring(actualOffset,end));return damage>=0&&damage<32767;}
        catch(NumberFormatException invalid){return false;}
    }
    private static int damageOffset(String identity){
        int separator=identity.indexOf(':');
        if(separator<1||separator>6){return -1;}
        try{
            int nameLength=Integer.parseInt(identity.substring(0,separator));
            int end=separator+1+nameLength;
            return nameLength>0&&end<identity.length()&&identity.charAt(end)==':'?end+1:-1;
        }catch(NumberFormatException invalid){return -1;}
    }
    private static Object[] objects(Object value)throws ReflectiveOperationException {
        if(!(value instanceof Object[])||Array.getLength(value)>MAX_CANDIDATES){throw failure("原配方数组缺失或超过4096预算");}return (Object[])value;
    }
    private static List<?> values(Object value,int maximum)throws ReflectiveOperationException {
        if(value instanceof List<?>){if(value.getClass()!=ArrayList.class||((List<?>)value).size()>maximum){throw failure("原配方显示列表实现未知或超预算");}return (List<?>)value;}
        if(value instanceof Collection<?>){return immutableCollectionSnapshot((Collection<?>)value,maximum);}
        if(value instanceof Object[]&&Array.getLength(value)<=maximum){return java.util.Arrays.asList((Object[])value);}
        throw failure("原配方数组或列表缺失或超预算");
    }
    private static List<?> immutableCollectionSnapshot(Collection<?> collection,int maximum)throws ReflectiveOperationException {
        if(collection.getClass().getClassLoader()!=null
                ||!"java.util.Collections$UnmodifiableCollection".equals(collection.getClass().getName())){
            throw failure("原配方集合包装实现未知");
        }
        int before=collection.size();
        if(before>maximum){throw failure("原配方集合超过预算");}
        List<Object> copy=new ArrayList<Object>(before);
        for(Object item:collection){if(copy.size()>=maximum){throw failure("原配方集合迭代超过预算");}copy.add(item);}
        if(collection.size()!=before||copy.size()!=before){throw failure("原配方集合在快照期间变化");}
        return copy;
    }
    private static List<?> plainList(Object value,int maximum)throws ReflectiveOperationException {
        if(value==null||value.getClass()!=ArrayList.class||((List<?>)value).size()>maximum){throw failure("正规候选列表缺失、未知或超预算");}return (List<?>)value;
    }
    private static String text(Object value)throws ReflectiveOperationException {
        if(value==null){throw failure("NEI原配方身份缺失");}String text=value.toString();if(text.isEmpty()||text.length()>65536){throw failure("NEI原配方身份超限");}return text;
    }
    private static void add(Map<String,Long> vector,String identity,long amount)throws ReflectiveOperationException {
        if(identity==null||identity.isEmpty()||amount<1||amount>Integer.MAX_VALUE){throw failure("原配方完整身份或正数量无效");}
        try{vector.put(identity,Math.addExact(vector.containsKey(identity)?vector.get(identity):0L,amount));}
        catch(ArithmeticException overflow){throw failure("原配方数量溢出");}
    }
    /** 终检仅直接字段和认证JDK/Guava/发行fastutil集合，不调用NEI/GT/物品/流体钩子。 */
    private static final class Guard {
        // 仅缓存精确Class及字段名对应的反射元数据，不缓存来源对象、值或任何观察资格。
        private static final ClassValue<ConcurrentMap<String,Field>> FIELDS=new ClassValue<ConcurrentMap<String,Field>>() {
            @Override protected ConcurrentMap<String,Field> computeValue(Class<?> type) { return new ConcurrentHashMap<String,Field>(); }
        };
        final ClassLoader nativeLoader;
        Guard(ClassLoader nativeLoader){this.nativeLoader=nativeLoader;}
        final List<FieldValue> fields=new ArrayList<FieldValue>();
        final IdentityHashMap<Object,Snapshot> values=new IdentityHashMap<Object,Snapshot>();
        final List<Map<?,?>> emptyMetadata=new ArrayList<>();
        final List<FluidDurationSnapshot> fluidDurationMaps=new ArrayList<>();
        final List<RecipeLookupSnapshot> recipeLookups=new ArrayList<>();
        int entries;
        Object read(Object owner,String name)throws ReflectiveOperationException {
            return read(owner,name,true);
        }
        Object fluidDurationMap(Object owner,String name)throws ReflectiveOperationException {
            Object value=read(owner,name,false);
            if(!(value instanceof Map<?,?>)){throw failure("假锯床流体时长映射类型未知");}
            FluidDurationSnapshot snapshot=new FluidDurationSnapshot((Map<?,?>)value);
            fluidDurationMaps.add(snapshot);
            return value;
        }
        boolean readEmptyMetadata(Object owner)throws ReflectiveOperationException {
            Object value=read(owner,"metadata",false);
            if(value==null||value.getClass()!=LinkedHashMap.class||!((Map<?,?>)value).isEmpty()){return false;}
            emptyMetadata.add((Map<?,?>)value);
            return true;
        }
        private Object read(Object owner,String name,boolean snapshot)throws ReflectiveOperationException {
            if(owner==null){throw failure("来源字段所属对象缺失："+name);}
            Class<?> type=owner instanceof Class<?>?(Class<?>)owner:owner.getClass();ConcurrentMap<String,Field> cache=FIELDS.get(type);Field field=cache.get(name);
            if(field==null){
                for(Class<?> next=type;next!=null;next=next.getSuperclass()){try{field=next.getDeclaredField(name);break;}catch(NoSuchFieldException missing){/* 精确字段沿继承读取。 */}}
                if(field==null){throw new NoSuchFieldException(name);}field.setAccessible(true);Field prior=cache.putIfAbsent(name,field);if(prior!=null){field=prior;}
            }
            Object target=owner instanceof Class<?>?null:owner;
            if(Modifier.isStatic(field.getModifiers())!=(target==null)){throw failure("来源字段静态归属不符");}
            Object value=field.get(target);if(fields.size()>=16384){throw failure("原配方源字段超过16384项预算");}fields.add(new FieldValue(field,target,value));
            if(snapshot){value(value);}
            return value;
        }
        Object readAlias(Object owner,String...names)throws ReflectiveOperationException {
            for(String name:names){try{return read(owner,name);}catch(NoSuchFieldException missing){/* 本版MCP/SRG别名。 */}}throw new NoSuchFieldException(names[0]);
        }
        void value(Object value)throws ReflectiveOperationException {
            value(value,0);
        }
        void value(Object value,int depth)throws ReflectiveOperationException {
            if(value==null){return;}if(values.containsKey(value)){return;}
            if(value.getClass().isArray()||value instanceof List<?>||value instanceof Collection<?>||value instanceof Map<?,?>){
                if(depth>8){throw failure("原配方源容器嵌套超过8层预算");}
                if(values.size()>=8192){throw failure("原配方源容器超过8192项预算");}
                Snapshot snapshot=new Snapshot(value,nativeLoader);entries+=snapshot.children.size();if(entries>32768){throw failure("原配方源集合元素超过32768项预算");}
                values.put(value,snapshot);for(Object child:snapshot.children){if(child!=value){value(child,depth+1);}}
            }
        }
        void recipeLookup(Object recipeMap,Object[] itemInputs,Object[] fluidInputs,List<?> recipes){
            recipeLookups.add(new RecipeLookupSnapshot(recipeMap,itemInputs,fluidInputs,recipes));
        }
        void verify(long started,NeiPlanAdapter.Access access)throws ReflectiveOperationException {
            for(FieldValue value:fields){if(!same(value.value,value.field.get(value.owner))){throw failure("最后查询改变原配方来源字段，整份作废");}}
            for(Map.Entry<Object,Snapshot> value:values.entrySet()){if(!value.getValue().matches(value.getKey())){throw failure("最后查询改变来源数组、候选表或注册表，整份作废");}}
            for(FluidDurationSnapshot value:fluidDurationMaps){if(!value.matches()){throw failure("最后查询改变假锯床流体变体说明，整份作废");}}
            for(RecipeLookupSnapshot value:recipeLookups){if(!value.matches()){throw failure("最后查询改变 GT 锯床输入索引候选，整份作废");}}
            for(Map<?,?> metadata:emptyMetadata){if(!metadata.isEmpty()){throw failure("最后查询改变原配方机器条件，整份作废");}}
        }
        void verifyFresh(long started,long budgetNanos,NeiPlanAdapter.Access access,NeiPlanAdapter.FreshCheck check)
                throws ReflectiveOperationException {
            for(FieldValue value:fields){checkFreshBudget(started,budgetNanos,access,check);if(!same(value.value,value.field.get(value.owner))){throw failure("最后查询改变原配方来源字段，整份作废");}}
            for(Map.Entry<Object,Snapshot> value:values.entrySet()){checkFreshBudget(started,budgetNanos,access,check);if(!value.getValue().matches(value.getKey(),started,budgetNanos,access,check)){throw failure("最后查询改变来源数组、候选表或注册表，整份作废");}}
            for(FluidDurationSnapshot value:fluidDurationMaps){checkFreshBudget(started,budgetNanos,access,check);if(!value.matches()){throw failure("最后查询改变假锯床流体变体说明，整份作废");}}
            for(RecipeLookupSnapshot value:recipeLookups){
                checkFreshBudget(started,budgetNanos,access,check);
                if(!value.matches()){throw failure("最后查询改变 GT 锯床输入索引候选，整份作废");}
            }
            for(Map<?,?> metadata:emptyMetadata){checkFreshBudget(started,budgetNanos,access,check);if(!metadata.isEmpty()){throw failure("最后查询改变原配方机器条件，整份作废");}}
            checkFreshBudget(started,budgetNanos,access,check);
        }
        private static void checkFreshBudget(long started,long budgetNanos,NeiPlanAdapter.Access access,NeiPlanAdapter.FreshCheck check)
                throws ReflectiveOperationException {
            check.check();
            if(access.nanoTime()-started>budgetNanos){throw failure("原配方来源终检超过单次预算");}
        }
    }
    private static final class RecipeLookupSnapshot {
        final Object recipeMap;
        final Object[] itemInputs;
        final Object[] fluidInputs;
        final List<?> recipes;
        RecipeLookupSnapshot(Object recipeMap,Object[] itemInputs,Object[] fluidInputs,List<?> recipes){
            this.recipeMap=recipeMap;this.itemInputs=itemInputs;this.fluidInputs=fluidInputs;this.recipes=new ArrayList<Object>(recipes);
        }
        boolean matches()throws ReflectiveOperationException {
            Object query=recipeMap.getClass().getMethod("findRecipeQuery").invoke(recipeMap);
            query.getClass().getMethod("items",itemInputs.getClass()).invoke(query,(Object)itemInputs);
            query.getClass().getMethod("fluids",fluidInputs.getClass()).invoke(query,(Object)fluidInputs);
            Object rawStream=query.getClass().getMethod("findAll").invoke(query);
            if(!(rawStream instanceof Stream<?>)){return false;}
            try(Stream<?> stream=(Stream<?>)rawStream){
                java.util.Iterator<?> iterator=stream.iterator();int index=0;
                while(iterator.hasNext()){
                    if(index>=recipes.size()||iterator.next()!=recipes.get(index++)){return false;}
                }
                return index==recipes.size();
            }
        }
    }
    private static final class FluidDurationSnapshot {
        final Map<?,?> map;final List<Object> keys=new ArrayList<Object>();final List<Object> values=new ArrayList<Object>();
        FluidDurationSnapshot(Map<?,?> map)throws ReflectiveOperationException {
            if(map.size()>MAX_CANDIDATES){throw failure("假锯床流体变体数超出上限");}
            this.map=map;
            for(Map.Entry<?,?> entry:map.entrySet()){
                if(entry.getKey()==null||!(entry.getValue() instanceof Integer)){throw failure("假锯床流体变体映射项无效");}
                keys.add(entry.getKey());values.add(entry.getValue());
            }
        }
        boolean matches(){
            if(map.size()!=keys.size()){return false;}
            for(int i=0;i<keys.size();i++){if(map.get(keys.get(i))!=values.get(i)){return false;}}
            return true;
        }
    }
    private static final class FieldValue {
        final Field field;final Object owner,value;
        FieldValue(Field field,Object owner,Object value){this.field=field;this.owner=owner;this.value=value;}
    }
    private static final class Snapshot {
        final List<Object> children=new ArrayList<Object>(),keys=new ArrayList<Object>();
        Snapshot(Object value,ClassLoader nativeLoader)throws ReflectiveOperationException {
            if(value.getClass().isArray()){int length=Array.getLength(value);if(length>MAX_CANDIDATES){throw failure("来源数组超预算");}for(int i=0;i<length;i++){children.add(Array.get(value,i));}}
            else if(value instanceof List<?>){children.addAll(plainList(value,MAX_CANDIDATES));}
            else if(value instanceof Collection<?>){children.addAll(immutableCollectionSnapshot((Collection<?>)value,MAX_CANDIDATES));}
            else if(value instanceof Map<?,?>){
                if(!NativeNbtMap.isSupportedExact(value,nativeLoader)&&value.getClass()!=Class.forName("com.google.common.collect.HashBiMap",false,nativeLoader)){throw failure("来源映射实现未知："+value.getClass().getName());}
                Map<?,?> map=(Map<?,?>)value;if(map.size()>16384){throw failure("来源注册表超预算");}
                for(Map.Entry<?,?> entry:map.entrySet()){if(!(entry.getKey() instanceof String)){throw failure("来源映射键类型未知");}keys.add(entry.getKey());children.add(entry.getValue());}
            }
        }
        boolean matches(Object value)throws ReflectiveOperationException {
            if(value.getClass().isArray()){if(Array.getLength(value)!=children.size()){return false;}for(int i=0;i<children.size();i++){if(!same(children.get(i),Array.get(value,i))){return false;}}return true;}
            if(value instanceof List<?>){List<?> list=plainList(value,MAX_CANDIDATES);if(list.size()!=children.size()){return false;}for(int i=0;i<children.size();i++){if(!same(children.get(i),list.get(i))){return false;}}return true;}
            if(value instanceof Collection<?>){return collectionMatches((Collection<?>)value,children);}
            Map<?,?> map=(Map<?,?>)value;if(map.size()!=keys.size()){return false;}for(int i=0;i<keys.size();i++){if(map.get(keys.get(i))!=children.get(i)){return false;}}return true;
        }
        boolean matches(Object value,long started,long budgetNanos,NeiPlanAdapter.Access access,NeiPlanAdapter.FreshCheck check)
                throws ReflectiveOperationException {
            if(value.getClass().isArray()){if(Array.getLength(value)!=children.size()){return false;}for(int i=0;i<children.size();i++){Guard.checkFreshBudget(started,budgetNanos,access,check);if(!same(children.get(i),Array.get(value,i))){return false;}}return true;}
            if(value instanceof List<?>){List<?> list=plainList(value,MAX_CANDIDATES);if(list.size()!=children.size()){return false;}for(int i=0;i<children.size();i++){Guard.checkFreshBudget(started,budgetNanos,access,check);if(!same(children.get(i),list.get(i))){return false;}}return true;}
            if(value instanceof Collection<?>){Guard.checkFreshBudget(started,budgetNanos,access,check);return collectionMatches((Collection<?>)value,children);}
            Map<?,?> map=(Map<?,?>)value;if(map.size()!=keys.size()){return false;}for(int i=0;i<keys.size();i++){Guard.checkFreshBudget(started,budgetNanos,access,check);if(map.get(keys.get(i))!=children.get(i)){return false;}}return true;
        }
        private static boolean collectionMatches(Collection<?> collection,List<Object> expected)throws ReflectiveOperationException {
            if(collection.getClass().getClassLoader()!=null
                    ||!"java.util.Collections$UnmodifiableCollection".equals(collection.getClass().getName())
                    ||collection.size()!=expected.size()){return false;}
            int index=0;
            for(Object item:collection){if(index>=expected.size()||!same(expected.get(index++),item)){return false;}}
            return index==expected.size()&&collection.size()==expected.size();
        }
    }
    private static boolean same(Object first,Object second) {
        if(first==second){return true;}return first!=null&&second!=null&&first.getClass()==second.getClass()
                &&(first instanceof Integer||first instanceof Long||first instanceof Short||first instanceof Byte||first instanceof Boolean||first instanceof String)&&first.equals(second);
    }
    private static ReflectiveOperationException failure(String text){return new ReflectiveOperationException(text);}
}
