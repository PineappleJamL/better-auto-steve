package org.betterautosteve.client;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/** 精确公开协议夹具直接运行生产源读取；显示故意不保留源tag。 */
public final class NeiFluidRecipeSourceTest {
    private static int checks;
    private NeiFluidRecipeSourceTest() { }
    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory(Paths.get("build"),"nei-source-reflection-");
        metadataGuard();
        try(URLClassLoader loader=fixture(root)) {
            referencedGtHandler(loader);
            fluidOutputs(loader);
            nullSlotsInNativeRecipeArrays(loader);
            chancedItemOutputs(loader);
            singleHandlerChancedItem(loader);
            mixedHandlerChancedItem(loader);
            nativeChanceShapes(loader);
            wildcardChancedWoodInputs(loader);
            filteredCarbonAssembly(loader);
            parallelNativeDiamondRecipes(loader);
            plainGtWildcardSand(loader);
            solderingAlternatives(loader);
            waterAlternatives(loader);
            inactiveFluidAmountVariants(loader);
            nativeOreAlternatives(loader);
            plainGtUnifiedCandidates(loader);
            fakeCuttingDisplayRequiresRealRecipe(loader);
            fakeCuttingFluidAlternatives(loader);
            pureItemAlternatives(loader);
            sourceBudget(loader);
            virtualCircuit(loader);
            physicalCatalyst(loader);
            Fixture collision=new Fixture(loader);collision.addTagged();
            reject(collision,"首项无tag不能放过同投影带tag的第二项");
            Fixture good=new Fixture(loader);good.capture().verify();checks++;
            Fixture direct=new Fixture(loader);
            NeiFluidRecipeSource.captureSingleHandlerRecipe(direct.id,direct,Collections.singletonMap("dust",2L),
                    Collections.singletonMap("5:water:null",1000L),Collections.singletonMap("gear",1L),Collections.emptyMap(),
                    Collections.emptyMap(),direct.handler,0).verify();checks++;
            Fixture largeDirect=new Fixture(loader);
            for(int i=1;i<5000;i++){largeDirect.recipes().add(largeDirect.cached);}
            NeiFluidRecipeSource.captureSingleHandlerRecipe(largeDirect.id,largeDirect,Collections.singletonMap("dust",2L),
                    Collections.singletonMap("5:water:null",1000L),Collections.singletonMap("gear",1L),Collections.emptyMap(),
                    Collections.emptyMap(),largeDirect.handler,4999).verify();checks++;
            try{largeDirect.capture();throw new AssertionError("完整候选枚举仍应保留4096项上限");}
            catch(ReflectiveOperationException expected){checks++;}
            Fixture changedSelected=new Fixture(loader);
            for(int i=1;i<5000;i++){changedSelected.recipes().add(changedSelected.cached);}
            type(loader,"codechicken.nei.recipe.Recipe").getField("onRead").set(null,(Runnable)()->{
                try{changedSelected.recipes().set(4999,changedSelected.cached(changedSelected.newSource()));}
                catch(Exception error){throw new AssertionError(error);}
            });
            try{
                NeiFluidRecipeSource.captureSingleHandlerRecipe(changedSelected.id,changedSelected,Collections.singletonMap("dust",2L),
                        Collections.singletonMap("5:water:null",1000L),Collections.singletonMap("gear",1L),Collections.emptyMap(),
                        Collections.emptyMap(),changedSelected.handler,4999);
                throw new AssertionError("读取期间替换指定缓存对象必须拒绝");
            }catch(ReflectiveOperationException expected){checks++;}
            Fixture outputVariants=new Fixture(loader);
            outputVariants.resultVariants("other-gear","gear");
            outputVariants.capture().verify();checks++;
            Fixture noExactOutput=new Fixture(loader);
            noExactOutput.resultVariants("other-gear","unrelated");
            reject(noExactOutput,"显示候选缺少原配方产物仍须拒绝");
            Fixture mixedOutput=new Fixture(loader);
            mixedOutput.resultVariants("gear","fluid-output-water");
            reject(mixedOutput,"同一产物槽不得把物品与流体候选混用");
            Fixture differentOriginal=new Fixture(loader);
            differentOriginal.resultVariants("gear","other-gear");
            field(differentOriginal.source,"mOutputs").set(differentOriginal.source,newStacks(loader,differentOriginal.newItem("other-gear",1)));
            reject(differentOriginal,"候选显示不能覆盖原配方产物向量");
            outputCandidateSourceProof(loader);
            activeNativeOutputWithDisplayAliases(loader);
            Fixture displayOnly=new Fixture(loader);displayOnly.alternatives();
            assertPlainDisplayAliasRejected(displayOnly);
            Fixture alternatives=new Fixture(loader);alternatives.alternatives();alternatives.nativeSelectedInput();
            alternatives.capture().verify();checks++;
            Fixture multi=new Fixture(loader);multi.alternatives();
            Object board=multi.newItem("board",1);
            field(multi.source,"mInputs").set(multi.source,newStacks(loader,multi.item(),board));
            multi.nativeSelectedInput();
            multi.declared().add(board);
            @SuppressWarnings("unchecked") List<Object> layout=(List<Object>)field(multi.cached,"mInputs").get(multi.cached);
            layout.add(type(loader,"codechicken.nei.PositionedStack").getConstructor(Object.class,int.class).newInstance(board,1));
            Map<String,Long> selected=new LinkedHashMap<String,Long>();selected.put("dust",2L);selected.put("board",1L);
            NeiFluidRecipeSource.capture(multi.id,multi,selected,Collections.singletonMap("5:water:null",1000L),Collections.singletonMap("gear",1L)).verify();checks++;
            Object originalInputs=field(multi.source,"mInputs").get(multi.source);
            field(multi.source,"mInputs").set(multi.source,newStacks(loader,board,Array.get(originalInputs,0)));
            NeiFluidRecipeSource.capture(multi.id,multi,selected,Collections.singletonMap("5:water:null",1000L),Collections.singletonMap("gear",1L)).verify();checks++;
            field(multi.source,"mInputs").set(multi.source,originalInputs);
            Object secondSlot=layout.get(layout.size()-1);
            field(secondSlot,"items").set(secondSlot,new Object[]{board,multi.newItem("dust",1)});
            NeiFluidRecipeSource.capture(multi.id,multi,selected,Collections.singletonMap("5:water:null",1000L),Collections.singletonMap("gear",1L)).verify();checks++;
            NeiItemInputSlots overlap=new NeiItemInputSlots();
            java.util.Set<String> both=new java.util.HashSet<String>(java.util.Arrays.asList("dust","board"));
            overlap.add(both,2);overlap.add(both,1);
            if(!overlap.select(selected).equals(java.util.Arrays.asList("dust","board"))){throw new AssertionError("数量区分重叠槽");}checks++;
            NeiItemInputSlots ambiguous=new NeiItemInputSlots();
            ambiguous.add(both,2);ambiguous.add(both,2);selected.put("board",2L);
            try{ambiguous.select(selected,"ambiguous-fixture");throw new AssertionError("两个完整匹配必须拒绝");}
            catch(ReflectiveOperationException expected){
                String detail=TreeCaptureDiagnostics.detail(expected);
                if(detail==null||!detail.contains("scope=ambiguous-fixture")||!detail.contains("slots=2")
                        ||!detail.contains("selected=")||!detail.contains("slot0=")||!detail.contains("slot1=")){
                    throw new AssertionError("槽位候选映射拒绝须带有界日志明细："+detail);
                }
                checks++;
            }
            NeiItemInputSlots chain=new NeiItemInputSlots();
            chain.add(both,2);chain.add(Collections.singleton("dust"),2);
            if(!chain.select(selected).equals(java.util.Arrays.asList("board","dust"))){throw new AssertionError("固定槽消歧相邻候选");}checks++;
            for(int mutation=0;mutation<10;mutation++){
                Fixture bad=new Fixture(loader);bad.alternatives();bad.nativeSelectedInput();
                Object part=bad.inputPart();Object[] options=(Object[])field(part,"items").get(part);
                switch(mutation){
                    case 0:field(part,"items").set(part,new Object[]{options[0]});break;
                    case 1:field(part,"items").set(part,new Object[]{options[0],options[1],bad.newItem("dust",1)});break;
                    case 2:field(options[1],"stackSize").setInt(options[1],1);break;
                    case 3:field(options[1],"stackTagCompound").set(options[1],type(loader,"net.minecraft.nbt.NBTTagCompound").newInstance());break;
                    case 4:field(bad.source,"mInputs").set(bad.source,newStacks(loader,bad.newItem("dust",1),bad.newItem("dust",1)));break;
                    case 5:field(field(bad.handler,"neiProperties").get(bad.handler),"itemInputsGetter").set(field(bad.handler,"neiProperties").get(bad.handler),(java.util.function.Function<Object,Object>)source->newStacksUnchecked(loader,options[0],options[0]));break;
                    case 6:@SuppressWarnings("unchecked") List<Object> declared=(List<Object>)field(bad.id,"ingredients").get(bad.id);declared.set(0,bad.newItem("foreign",2));break;
                    case 7:@SuppressWarnings("unchecked") List<Object> inputs=(List<Object>)field(bad.cached,"mInputs").get(bad.cached);inputs.add(type(loader,"codechicken.nei.PositionedStack").getConstructor(Object.class,int.class).newInstance(bad.newItem("dust",2),2));break;
                    case 8:field(part,"chance").setInt(part,9999);break;
                    case 9:Object second=bad.newSource();Object item=Array.get(field(second,"mInputs").get(second),0);Object cached=bad.cached(second);Object p=((List<?>)field(cached,"mInputs").get(cached)).get(0);field(p,"items").set(p,new Object[]{item,bad.newItem("pam-flour",2),bad.newItem("foreign",2)});bad.recipes().add(cached);break;
                    default:throw new AssertionError();
                }
                reject(bad,"物品alternatives反例必须拒绝："+mutation);
            }
            Fixture lateAlternative=new Fixture(loader);lateAlternative.alternatives();lateAlternative.nativeSelectedInput();
            NeiFluidRecipeSource.Proof alternateProof=lateAlternative.capture();
            Object[] options=(Object[])field(lateAlternative.inputPart(),"items").get(lateAlternative.inputPart());options[1]=lateAlternative.newItem("foreign",2);
            try{alternateProof.verify();throw new AssertionError("原候选数组晚变必须拒绝");}catch(ReflectiveOperationException expected){checks++;}
            Fixture reorderedAlternative=new Fixture(loader);reorderedAlternative.alternatives();reorderedAlternative.nativeSelectedInput();
            NeiFluidRecipeSource.Proof reorderedProof=reorderedAlternative.capture();
            reorderedProof.verifyFresh(reorderedAlternative.nanoTime(),120000000L,()->{ });checks++;
            Object[] reorderedOptions=(Object[])field(reorderedAlternative.inputPart(),"items").get(reorderedAlternative.inputPart());
            Object firstOption=reorderedOptions[0];reorderedOptions[0]=reorderedOptions[1];reorderedOptions[1]=firstOption;
            try{reorderedProof.verifyFresh(reorderedAlternative.nanoTime(),120000000L,()->{ });throw new AssertionError("同槽候选顺序改变必须使交接来源凭证失效");}
            catch(ReflectiveOperationException expected){checks++;}
            reorderedAlternative.capture().verify();checks++;
            Fixture lateChoices=new Fixture(loader);lateChoices.alternatives();lateChoices.nativeSelectedInput();
            Object properties0=field(lateChoices.handler,"neiProperties").get(lateChoices.handler);
            field(properties0,"fluidOutputsGetter").set(properties0,(java.util.function.Function<Object,Object>)source->{
                try{Object[] earlier=(Object[])field(lateChoices.inputPart(),"items").get(lateChoices.inputPart());earlier[1]=lateChoices.newItem("foreign",2);return field(source,"mFluidOutputs").get(source);}
                catch(Exception error){throw new AssertionError(error);}
            });reject(lateChoices,"最后getter改变较早候选槽必须整份拒绝");
            Fixture equivalent=new Fixture(loader);equivalent.addPlain();equivalent.capture().verify();checks++;
            for(int mutation=0;mutation<8;mutation++) {
                Fixture bad=new Fixture(loader);
                switch(mutation) {
                    case 0:field(bad.fluid(),"tag").set(bad.fluid(),type(loader,"net.minecraft.nbt.NBTTagCompound").newInstance());break;
                    case 1:field(bad.fluid(),"amount").setInt(bad.fluid(),999);break;
                    case 2:field(bad.source,"mFluidInputChances").set(bad.source,new int[]{9999});break;
                    case 3:field(bad.source,"mFluidOutputs").set(bad.source,field(bad.source,"mFluidInputs").get(bad.source));break;
                    case 4:field(bad.source,"mSpecialItems").set(bad.source,new Object());break;
                    case 5:field(bad.source,"mAltFluidInputs").set(bad.source,Array.newInstance(type(loader,"net.minecraftforge.fluids.FluidStack"),1,1));break;
                    case 6:type(loader,"gregtech.api.recipe.NEIRecipeProperties").getField("wrongFluid").setBoolean(null,true);break;
                    case 7:field(bad.source,"mInputChances").set(bad.source,new int[]{9999});break;
                    default:throw new AssertionError();
                }
                reject(bad,"源完整向量/chance/alt/隐藏输出/getter差异拒绝："+mutation);
            }
            for(int mutation=0;mutation<10;mutation++) {
                Fixture late=new Fixture(loader);NeiFluidRecipeSource.Proof proof=late.capture();
                switch(mutation) {
                    case 0:field(late.fluid(),"amount").setInt(late.fluid(),999);break;
                    case 1:field(late.fluid(),"tag").set(late.fluid(),type(loader,"net.minecraft.nbt.NBTTagCompound").newInstance());break;
                    case 2:Array.set(field(late.source,"mFluidInputs").get(late.source),0,late.newFluid());break;
                    case 3:field(late.source,"mFluidInputs").set(late.source,Array.newInstance(type(loader,"net.minecraftforge.fluids.FluidStack"),0));break;
                    case 4:late.recipes().set(0,late.cached(late.newSource()));break;
                    case 5:field(late.cached,"mRecipe").set(late.cached,late.newSource());break;
                    case 6:field(late.handler,"arecipes").set(late.handler,new ArrayList<Object>(late.recipes()));break;
                    case 7:((int[])field(late.source,"mFluidInputChances").get(late.source))[0]=9999;break;
                    case 8:field(late.item(),"stackSize").setInt(late.item(),1);break;
                    case 9:late.registry().clear();break;
                    default:throw new AssertionError();
                }
                try{proof.verify();throw new AssertionError("最后回调晚变必须使整份证明失效："+mutation);}
                catch(ReflectiveOperationException expected){checks++;}
            }
            Fixture lateQuery=new Fixture(loader);lateQuery.addPlain();
            type(loader,"codechicken.nei.recipe.Recipe").getField("onRead").set(null,(Runnable)()->{
                try{field(lateQuery.fluid(),"amount").setInt(lateQuery.fluid(),999);}catch(Exception error){throw new AssertionError(error);}
            });
            reject(lateQuery,"后续Recipe.of修改已冻结源流体不能通过");
            Fixture becomingMatch=new Fixture(loader);
            field(becomingMatch.item(),"itemDamage").setInt(becomingMatch.item(),1);
            field(becomingMatch.fluid(),"tag").set(becomingMatch.fluid(),type(loader,"net.minecraft.nbt.NBTTagCompound").newInstance());
            becomingMatch.addPlain();
            boolean[] changedMatch={false};
            type(loader,"codechicken.nei.recipe.Recipe").getField("onRead").set(null,(Runnable)()->{
                try{field(becomingMatch.item(),"itemDamage").setInt(becomingMatch.item(),0);changedMatch[0]=true;}catch(Exception error){throw new AssertionError(error);}
            });
            reject(becomingMatch,"较晚回调不能把此前不匹配带tag候选改成同投影后漏掉");
            if(!changedMatch[0]){throw new AssertionError("此反例必须走到较晚候选回调，不能提前因原源tag拒绝掩盖");}checks++;
            Fixture lateGetter=new Fixture(loader);
            field(field(lateGetter.handler,"neiProperties").get(lateGetter.handler),"fluidOutputsGetter").set(field(lateGetter.handler,"neiProperties").get(lateGetter.handler),(java.util.function.Function<Object,Object>)source->{
                try{field(lateGetter.fluid(),"tag").set(lateGetter.fluid(),type(loader,"net.minecraft.nbt.NBTTagCompound").newInstance());return field(source,"mFluidOutputs").get(source);}
                catch(Exception error){throw new AssertionError(error);}
            });
            reject(lateGetter,"最后getter修改较早源tag不能通过");
            Fixture brokenGetter=new Fixture(loader);Object properties=field(brokenGetter.handler,"neiProperties").get(brokenGetter.handler);
            field(properties,"fluidInputsGetter").set(properties,(java.util.function.Function<Object,Object>)source->{throw new IllegalStateException("fixture getter failure");});
            reject(brokenGetter,"第三方显示getter异常须拒绝捕获，不发布部分许可");
            Fixture passive=new Fixture(loader);NeiFluidRecipeSource.Proof frozen=passive.capture();
            type(loader,"codechicken.nei.recipe.Recipe").getField("onRead").set(null,(Runnable)()->{throw new AssertionError("终检不可调用原生查询");});
            frozen.verify();checks++;
            Fixture nameMap=new Fixture(loader);NeiFluidRecipeSource.Proof nameProof=nameMap.capture();
            @SuppressWarnings("unchecked") Map<String,Object> names=(Map<String,Object>)type(loader,"codechicken.nei.recipe.GuiRecipeTab").getField("handlerMap").get(null);
            names.put("intruder",new Object());
            try{nameProof.verify();throw new AssertionError("handler名称表晚变必须拒绝");}catch(ReflectiveOperationException expected){checks++;}names.clear();
        }
        try(URLClassLoader other=fixture(Files.createDirectory(root.resolve("second-loader")))){
            new Fixture(other).capture().verify();checks++;
        }
        System.out.println("NeiFluidRecipeSourceTest: "+checks+" checks passed");
    }
    private static void metadataGuard()throws Exception {
        Class<?> guard=Class.forName(NeiFluidRecipeSource.class.getName()+"$Guard");
        java.lang.reflect.Constructor<?> constructor=guard.getDeclaredConstructor(ClassLoader.class);constructor.setAccessible(true);
        Object value=constructor.newInstance(NeiFluidRecipeSourceTest.class.getClassLoader());
        java.lang.reflect.Method read=guard.getDeclaredMethod("read",Object.class,String.class);read.setAccessible(true);
        Metadata data=new Metadata();
        if(!Integer.valueOf(1).equals(read.invoke(value,data,"instance"))){throw new AssertionError("实例字段须按实际值读取");}checks++;
        data.instance=2;
        if(!Integer.valueOf(2).equals(read.invoke(value,data,"instance"))){throw new AssertionError("字段热元数据不得复用旧观察");}checks++;
        read.invoke(value,Metadata.class,"shared");
        for(Object[] wrong:new Object[][]{{Metadata.class,"instance"},{data,"shared"}}){
            try{read.invoke(value,wrong);throw new AssertionError("已热字段仍须核静态归属");}
            catch(java.lang.reflect.InvocationTargetException expected){if(!(expected.getCause() instanceof ReflectiveOperationException)){throw expected;}checks++;}
        }
    }
    private static final class Metadata {private int instance=1;private static int shared;}
    private static void fluidOutputs(ClassLoader loader)throws Exception {
        Fixture good=new Fixture(loader);good.fluidOutput();good.captureOutput().verify();checks++;
        for(int mutation=0;mutation<5;mutation++){
            Fixture bad=new Fixture(loader);bad.fluidOutput();
            switch(mutation){
                case 0:field(bad.outputFluid(),"tag").set(bad.outputFluid(),type(loader,"net.minecraft.nbt.NBTTagCompound").newInstance());break;
                case 1:field(bad.outputFluid(),"amount").setInt(bad.outputFluid(),999);break;
                case 2:Object properties=field(bad.handler,"neiProperties").get(bad.handler);
                    field(properties,"fluidOutputsGetter").set(properties,(java.util.function.Function<Object,Object>)source->{
                        try{Object fluid=bad.newFluid();field(fluid,"amount").setInt(fluid,999);return bad.fluids(fluid);}
                        catch(Exception error){throw new AssertionError(error);}
                    });break;
                // 第二候选保留相同显示，原配方却带未显示副产物，不能只认证第一个匹配项。
                case 3:case 4:Object second=bad.newSource();bad.configureFluidOutput(second);Object secondCached=bad.cached(second);
                    if(mutation==3){field(second,"mOutputs").set(second,newStacks(loader,bad.newItem("hidden-gear",1)));}
                    else{field(second,"mFluidOutputs").set(second,bad.fluids(bad.newFluid(),bad.newFluid()));}
                    bad.recipes().add(secondCached);break;
                default:throw new AssertionError();
            }
            try{bad.captureOutput();throw new AssertionError("完整流体输出来源必须拒绝："+mutation);}
            catch(ReflectiveOperationException expected){checks++;}
        }
        for(int mutation=0;mutation<2;mutation++){
            Fixture late=new Fixture(loader);late.fluidOutput();NeiFluidRecipeSource.Proof proof=late.captureOutput();
            if(mutation==0){field(late.outputFluid(),"amount").setInt(late.outputFluid(),999);}
            else{field(late.outputFluid(),"tag").set(late.outputFluid(),type(loader,"net.minecraft.nbt.NBTTagCompound").newInstance());}
            try{proof.verify();throw new AssertionError("证明后原流体输出晚变必须拒绝："+mutation);}
            catch(ReflectiveOperationException expected){checks++;}
        }
    }
    private static void nullSlotsInNativeRecipeArrays(ClassLoader loader)throws Exception {
        Fixture itemRecipe=new Fixture(loader);
        field(itemRecipe.source,"mInputs").set(itemRecipe.source,
                newStacks(loader,itemRecipe.newItem("dust",2),null));
        field(itemRecipe.source,"mOutputs").set(itemRecipe.source,
                newStacks(loader,itemRecipe.newItem("gear",1),null));
        itemRecipe.recipes().set(0,itemRecipe.cached(itemRecipe.source));
        itemRecipe.capture().verify();checks++;

        Fixture fluidRecipe=new Fixture(loader);fluidRecipe.fluidOutput();
        field(fluidRecipe.source,"mOutputs").set(fluidRecipe.source,newStacks(loader,(Object)null));
        fluidRecipe.recipes().set(0,fluidRecipe.cached(fluidRecipe.source));
        fluidRecipe.captureOutput().verify();checks++;

        Fixture emptyOutput=new Fixture(loader);
        field(emptyOutput.source,"mOutputs").set(emptyOutput.source,newStacks(loader,(Object)null));
        field(emptyOutput.source,"mFluidOutputs").set(emptyOutput.source,emptyOutput.fluids());
        emptyOutput.recipes().set(0,emptyOutput.cached(emptyOutput.source));
        reject(emptyOutput,"空物品占位且无流体产物的配方不能取得兼容证明");
    }
    private static void reject(Fixture fixture,String reason)throws Exception {
        try{fixture.capture();throw new AssertionError(reason);}catch(ReflectiveOperationException expected){checks++;}
    }
    private static void outputCandidateSourceProof(ClassLoader loader)throws Exception {
        Fixture valid=new Fixture(loader);valid.resultVariants("gear","other-gear");
        field(valid.source,"mOutputs").set(valid.source,newStacks(loader,valid.newItem("gear",1),valid.newItem("other-gear",1)));
        Map<String,Long> candidates=map("gear",1L,"other-gear",1L);
        NeiFluidRecipeSource.Proof proof=valid.captureOutputCandidates(candidates);
        proof.verify();
        if(!proof.verifiedOutputAlternatives().equals(Arrays.asList("gear","other-gear"))){
            throw new AssertionError("只有完整匹配原生输出集合的NEI候选才可授权");
        }
        checks++;

        Fixture missingNative=new Fixture(loader);missingNative.resultVariants("gear","other-gear");
        NeiFluidRecipeSource.Proof exact=missingNative.captureOutputCandidates(candidates);
        exact.verify();
        if(!exact.verifiedOutputAlternatives().equals(Collections.singletonList("gear"))){
            throw new AssertionError("原生与 getter 仅证明树选产物时，不授权其它轮播项");
        }
        checks++;
        Fixture wrongNative=new Fixture(loader);wrongNative.resultVariants("gear","other-gear");
        field(wrongNative.source,"mOutputs").set(wrongNative.source,newStacks(loader,wrongNative.newItem("other-gear",1)));
        rejectOutputCandidates(wrongNative,candidates,"唯一原生产物不是树选身份时拒绝");
        Fixture wrongCount=new Fixture(loader);wrongCount.resultVariants("gear","other-gear");
        field(wrongCount.source,"mOutputs").set(wrongCount.source,newStacks(loader,wrongCount.newItem("gear",2)));
        rejectOutputCandidates(wrongCount,candidates,"原生树选产量错误时拒绝");
        Fixture wrongGetter=new Fixture(loader);wrongGetter.resultVariants("gear","other-gear");
        Object properties=field(wrongGetter.handler,"neiProperties").get(wrongGetter.handler);
        Object different=newStacks(loader,wrongGetter.newItem("other-gear",1));
        field(properties,"itemOutputsGetter").set(properties,(java.util.function.Function<Object,Object>)recipe->different);
        rejectOutputCandidates(wrongGetter,candidates,"输出 getter 与原生唯一树选身份不一致时拒绝");

        Fixture extraNative=new Fixture(loader);extraNative.resultVariants("gear","other-gear");
        field(extraNative.source,"mOutputs").set(extraNative.source,newStacks(loader,extraNative.newItem("gear",1),
                extraNative.newItem("other-gear",1),extraNative.newItem("byproduct",1)));
        rejectOutputCandidates(extraNative,candidates,"原生额外副产物不能混入候选输出集合");

        Fixture missingNei=new Fixture(loader);missingNei.resultVariants("gear","other-gear");
        field(missingNei.source,"mOutputs").set(missingNei.source,newStacks(loader,missingNei.newItem("gear",1),missingNei.newItem("other-gear",1)));
        @SuppressWarnings("unchecked") List<Object> shown=(List<Object>)field(missingNei.cached,"mOutputs").get(missingNei.cached);
        Object part=shown.get(0);field(part,"items").set(part,new Object[]{missingNei.newItem("gear",1)});
        rejectOutputCandidates(missingNei,candidates,"NEI物化结果遗漏原生候选时拒绝");

        Fixture extraNei=new Fixture(loader);extraNei.resultVariants("gear","other-gear");
        field(extraNei.source,"mOutputs").set(extraNei.source,newStacks(loader,extraNei.newItem("gear",1),extraNei.newItem("other-gear",1)));
        @SuppressWarnings("unchecked") List<Object> extraShown=(List<Object>)field(extraNei.cached,"mOutputs").get(extraNei.cached);
        Object extraPart=extraShown.get(0);field(extraPart,"items").set(extraPart,new Object[]{extraNei.newItem("gear",1),
                extraNei.newItem("other-gear",1),extraNei.newItem("foreign",1)});
        rejectOutputCandidates(extraNei,candidates,"NEI物化结果加入未核验候选时拒绝");

        Fixture unequal=new Fixture(loader);unequal.resultVariants("gear","other-gear");
        field(unequal.source,"mOutputs").set(unequal.source,newStacks(loader,unequal.newItem("gear",1),unequal.newItem("other-gear",2)));
        rejectOutputCandidates(unequal,map("gear",1L,"other-gear",2L),"候选身份产量不一致时拒绝");
    }
    private static void rejectOutputCandidates(Fixture fixture,Map<String,Long> candidates,String reason)throws Exception {
        try{fixture.captureOutputCandidates(candidates);throw new AssertionError(reason);}
        catch(ReflectiveOperationException expected){checks++;}
    }
    private static Map<String,Long> map(Object...pairs){
        Map<String,Long> result=new LinkedHashMap<>();
        for(int index=0;index<pairs.length;index+=2){result.put((String)pairs[index],(Long)pairs[index+1]);}
        return result;
    }
    private static void virtualCircuit(ClassLoader loader)throws Exception {
        Fixture good=new Fixture(loader);
        good.addCircuit(3);
        good.capture().verify();
        checks++;
        for(int mismatch=0;mismatch<7;mismatch++){
            Fixture bad=new Fixture(loader);
            Object zero=bad.addCircuit(3);
            Object other=bad.newItem(circuit(4),0);
            Object part=bad.circuitPart();
            switch(mismatch){
                case 0:bad.declared().set(2,other);break;
                case 1:field(bad.source,"mInputs").set(bad.source,newStacks(loader,bad.item(),other));break;
                case 2:
                    Object properties=field(bad.handler,"neiProperties").get(bad.handler);
                    Object shown=newStacks(loader,bad.item(),other);
                    field(properties,"itemInputsGetter").set(properties,(java.util.function.Function<Object,Object>) value->shown);
                    break;
                case 3:field(part,"items").set(part,new Object[]{zero,other});break;
                case 4:field(part,"chance").setInt(part,9999);break;
                case 5:bad.addPlain();break;
                case 6:field(bad.source,"mOutputs").set(bad.source,newStacks(loader,bad.newItem(circuit(3),0)));break;
                default:throw new AssertionError(mismatch);
            }
            reject(bad,"虚拟电路必须来自完整且一致的输入事实 "+mismatch);
        }
    }
    private static String circuit(int number){
        String registry="gregtech:gt.integrated_circuit";
        return registry.length()+":"+registry+":"+number+":null";
    }
    private static void physicalCatalyst(ClassLoader loader)throws Exception {
        Fixture fixture=new Fixture(loader);
        fixture.addCircuit(3);
        String lens="23:gregtech:gt.metaitem.01:24500:null";
        Object selected=fixture.newItem(lens,0);
        Object original=fixture.newItem("23:gregtech:gt.metaitem.01:24501:null",0);
        fixture.declared().add(selected);
        @SuppressWarnings("unchecked") List<Object> inputs=(List<Object>)field(fixture.cached,"mInputs").get(fixture.cached);
        Object lensPart=type(loader,"codechicken.nei.PositionedStack").getConstructor(Object.class,int.class).newInstance(original,0);
        field(lensPart,"items").set(lensPart,new Object[]{original,selected});
        inputs.add(lensPart);
        Object source=type(loader,"gregtech.api.util.GTRecipe$GTRecipe_WithAlt").newInstance();
        field(source,"mInputs").set(source,newStacks(loader,fixture.item(),fixture.declared().get(2),original));
        Object row=newStacks(loader,original,selected);
        Object rows=Array.newInstance(row.getClass(),3);
        Array.set(rows,2,row);
        field(source,"mOreDictAlt").set(source,rows);
        int[] oreIds={-1,-1,42};
        field(source,"mOreDictIds").set(source,oreIds);
        field(fixture.cached,"mRecipe").set(fixture.cached,source);
        Map<String,Long> catalysts=Collections.singletonMap(lens,1L);
        NeiFluidRecipeSource.Proof proof=catalystProof(fixture,catalysts);
        proof.verify();checks++;
        String alternate="23:gregtech:gt.metaitem.01:24501:null";
        if(!proof.verifiedCatalystAlternatives().equals(Collections.singletonMap(lens,Arrays.asList(lens,alternate)))){
            throw new AssertionError("只批准 GT 和 NEI 同一零消耗槽共同证明的完整身份");
        }
        checks++;
        field(original,"hidden").setBoolean(original,true);
        if(!catalystProof(fixture,catalysts).verifiedCatalystAlternatives().isEmpty()){
            throw new AssertionError("隐藏原生模具不获得候选权限");
        }
        checks++;
        field(original,"hidden").setBoolean(original,false);
        field(lensPart,"items").set(lensPart,new Object[]{fixture.newItem("23:gregtech:gt.metaitem.01:24501:{tag:1}",0),selected});
        if(!catalystProof(fixture,catalysts).verifiedCatalystAlternatives().isEmpty()){
            throw new AssertionError("不同 NBT 不得仅凭同矿辞获得候选权限");
        }
        checks++;
        field(lensPart,"items").set(lensPart,new Object[]{original,selected});
        try{catalystProof(fixture,Collections.singletonMap(lens,2L));throw new AssertionError("零消耗存在条件不可扩为多件");}
        catch(ReflectiveOperationException expected){checks++;}
        proof=catalystProof(fixture,catalysts);
        Array.set(row,0,fixture.newItem(alternate,1));
        try{proof.verify();throw new AssertionError("原生催化剂候选迟变应使证明失效");}
        catch(ReflectiveOperationException expected){checks++;}
        try{catalystProof(fixture,catalysts);throw new AssertionError("非零数量的 GT 选项不能作为催化剂");}
        catch(ReflectiveOperationException expected){checks++;}
        Array.set(row,0,original);
        Object repeated=type(loader,"codechicken.nei.PositionedStack").getConstructor(Object.class,int.class).newInstance(selected,0);
        inputs.add(repeated);
        if(!catalystProof(fixture,catalysts).verifiedCatalystAlternatives().isEmpty()){
            throw new AssertionError("同一绑定催化剂有多个显示条件时取所有槽的交集");
        }
        checks++;
        inputs.remove(repeated);
        proof=catalystProof(fixture,catalysts);
        oreIds[2]=-1;
        try{proof.verify();throw new AssertionError("源催化剂的原生矿辞晚变时拒绝");}
        catch(ReflectiveOperationException expected){checks++;}
        try{catalystProof(fixture,catalysts);throw new AssertionError("NEI 显示替代不代表原生催化剂替代");}
        catch(ReflectiveOperationException expected){checks++;}
        oreIds[2]=42;
        field(lensPart,"items").set(lensPart,new Object[]{original});
        try{catalystProof(fixture,catalysts);throw new AssertionError("NEI 正规槽缺少已选催化剂时拒绝");}
        catch(ReflectiveOperationException expected){checks++;}
    }
    private static NeiFluidRecipeSource.Proof catalystProof(Fixture fixture,Map<String,Long> catalysts)throws Exception {
        return NeiFluidRecipeSource.capture(fixture.id,fixture,Collections.singletonMap("dust",2L),
                Collections.singletonMap("5:water:null",1000L),Collections.singletonMap("gear",1L),Collections.emptyMap(),catalysts);
    }
    private static void nativeOreAlternatives(ClassLoader loader)throws Exception {
        Fixture fixture=new Fixture(loader);fixture.alternatives();
        Object source=type(loader,"gregtech.api.util.GTRecipe$GTRecipe_WithAlt").newInstance();
        Object[] choices=(Object[])field(fixture.inputPart(),"items").get(fixture.inputPart());
        field(source,"mInputs").set(source,newStacks(loader,choices[0]));
        Object row=newStacks(loader,choices);
        Object rows=Array.newInstance(row.getClass(),1);
        Array.set(rows,0,row);
        field(source,"mOreDictAlt").set(source,rows);
        int[] oreIds={42};
        field(source,"mOreDictIds").set(source,oreIds);
        field(fixture.cached,"mRecipe").set(fixture.cached,source);
        NeiFluidRecipeSource.Proof proof=fixture.capture();
        proof.verify();checks++;
        oreIds[0]=-1;
        try{proof.verify();throw new AssertionError("矿辞条件晚变");}catch(ReflectiveOperationException expected){checks++;}
        reject(fixture,"显示替代不属于GT原输入条件");
        oreIds[0]=42;
        proof=fixture.capture();
        Array.set(row,1,fixture.newItem("other",2));
        try{proof.verify();throw new AssertionError("原矿辞候选数组晚变");}catch(ReflectiveOperationException expected){checks++;}
        reject(fixture,"显示替代必须属于当前原槽");
    }
    private static void plainGtUnifiedCandidates(ClassLoader loader)throws Exception {
        String resistor="23:gregtech:gt.metaitem.01:32716:null",smd="23:gregtech:gt.metaitem.03:32011:null";
        type(loader,"gregtech.api.util.GTOreDictUnificator").getMethod("registerMaterial",String.class,String.class)
                .invoke(null,resistor,"componentCircuit:Resistor");
        type(loader,"gregtech.api.util.GTOreDictUnificator").getMethod("registerMaterial",String.class,String.class)
                .invoke(null,smd,"componentCircuit:Resistor");
        Fixture valid=new Fixture(loader);
        configurePlainGtCandidate(valid,resistor,smd);
        NeiFluidRecipeSource.Proof proof=NeiFluidRecipeSource.capture(valid.id,valid,Collections.singletonMap(smd,2L),
                Collections.singletonMap("5:water:null",1000L),Collections.singletonMap("gear",1L));
        proof.verify();checks++;
        if(!Arrays.asList(smd,resistor).equals(proof.verifiedItemAlternatives().get(smd))){
            throw new AssertionError("普通 GTRecipe 的统一候选须仅授权于相同唯一 NEI 槽："+proof.verifiedItemAlternatives());
        }checks++;
        Object matcher=Array.get(valid.source.getClass().getMethod("getCachedCombinedItemInputs").invoke(valid.source),0);
        long matcherAmount=field(matcher,"inputAmount").getLong(matcher);
        field(matcher,"inputAmount").setLong(matcher,matcherAmount+1);
        try{proof.verify();throw new AssertionError("普通 GTRecipe matcher 数量改变后须撤销候选证明");}
        catch(ReflectiveOperationException expected){checks++;}
        field(matcher,"inputAmount").setLong(matcher,matcherAmount);
        proof.verify();checks++;
        Object cache=field(valid.source,"mergedInputCache").get(valid.source);
        field(valid.source,"mergedInputCache").set(valid.source,Array.newInstance(matcher.getClass(),0));
        try{proof.verify();throw new AssertionError("普通 GTRecipe matcher 缓存替换后须撤销候选证明");}
        catch(ReflectiveOperationException expected){checks++;}
        field(valid.source,"mergedInputCache").set(valid.source,cache);
        proof.verify();checks++;

        Fixture merged=new Fixture(loader);
        configureMergedPlainGtCandidate(merged,resistor,smd);
        NeiFluidRecipeSource.Proof mergedProof=NeiFluidRecipeSource.capture(merged.id,merged,Collections.singletonMap(smd,4L),
                Collections.singletonMap("5:water:null",1000L),Collections.singletonMap("gear",1L));
        mergedProof.verify();checks++;
        if(!Arrays.asList(smd,resistor).equals(mergedProof.verifiedItemAlternatives().get(smd))){
            throw new AssertionError("GT 合并缓存按 matcher 数量聚合输入时仍须准确映射候选："+mergedProof.verifiedItemAlternatives());
        }checks++;

        Fixture forgeOnly=new Fixture(loader);
        String unrelated="23:gregtech:gt.metaitem.03:32012:null";
        configurePlainGtCandidate(forgeOnly,resistor,unrelated);
        type(loader,"net.minecraftforge.oredict.OreDictionary").getMethod("register",String.class,int.class,String.class)
                .invoke(null,unrelated,88,"componentCircuitResistor");
        try{
            NeiFluidRecipeSource.capture(forgeOnly.id,forgeOnly,Collections.singletonMap(unrelated,2L),
                    Collections.singletonMap("5:water:null",1000L),Collections.singletonMap("gear",1L));
            throw new AssertionError("仅 Forge OreDictionary 相同不得作为普通 GT 配方兼容证明");
        }catch(ReflectiveOperationException expected){checks++;}
    }
    private static void configurePlainGtCandidate(Fixture fixture,String representative,String selected)throws Exception {
        Object nativeStack=fixture.newItem(representative,2),selectedStack=fixture.newItem(selected,2);
        Object part=fixture.inputPart();
        field(part,"items").set(part,new Object[]{selectedStack,nativeStack});
        field(part,"item").set(part,selectedStack);
        field(fixture.source,"mInputs").set(fixture.source,newStacks(fixture.loader,nativeStack));
        fixture.declared().set(0,selectedStack);
    }
    @SuppressWarnings("unchecked")
    private static void configureMergedPlainGtCandidate(Fixture fixture,String representative,String selected)throws Exception {
        Object first=fixture.newItem(representative,2),second=fixture.newItem(representative,2);
        Object[] inputs=(Object[])newStacks(fixture.loader,first,second);
        field(fixture.source,"mInputs").set(fixture.source,inputs);
        Object matchers=fixture.source.getClass().getMethod("getCachedCombinedItemInputs").invoke(fixture.source);
        Object matcher=Array.get(matchers,0);
        field(matcher,"inputAmount").setLong(matcher,4L);
        Object mergedMatchers=Array.newInstance(matcher.getClass(),1);Array.set(mergedMatchers,0,matcher);
        field(fixture.source,"mergedInputCache").set(fixture.source,mergedMatchers);
        field(fixture.source,"inputsAtCacheTime").set(fixture.source,inputs);
        Object selectedStack=fixture.newItem(selected,4),nativeStack=fixture.newItem(representative,4);
        Object positioned=type(fixture.loader,"codechicken.nei.PositionedStack").getConstructor(Object.class,int.class)
                .newInstance(selectedStack,4);
        field(positioned,"items").set(positioned,new Object[]{selectedStack,nativeStack});
        List<Object> displayed=(List<Object>)field(fixture.cached,"mInputs").get(fixture.cached);
        Object fluid=displayed.get(1);displayed.clear();displayed.add(positioned);displayed.add(fluid);
        fixture.declared().set(0,selectedStack);
    }
    @SuppressWarnings("unchecked")
    private static void fakeCuttingDisplayRequiresRealRecipe(ClassLoader loader)throws Exception {
        Fixture fixture=new Fixture(loader);
        Class<?> maps=type(loader,"gregtech.api.recipe.RecipeMaps");
        Object recipeMap=maps.getField("cutterRecipes").get(null);
        Object backend=recipeMap.getClass().getMethod("getBackend").invoke(recipeMap);
        List<Object> realRecipes=(List<Object>)backend.getClass().getField("recipes").get(backend);
        realRecipes.clear();
        Object real=fixture.newSource();realRecipes.add(real);
        Object special=type(loader,"gregtech.loaders.postload.recipes.FakeCuttingSpecialInfo").getConstructor().newInstance();
        type(loader,"gregtech.loaders.postload.recipes.FakeCuttingSpecialInfo")
                .getMethod("add",type(loader,"net.minecraftforge.fluids.FluidStack"),int.class)
                .invoke(special,fixture.fluid(),20);
        field(fixture.source,"mFakeRecipe").setBoolean(fixture.source,true);
        field(fixture.source,"mSpecialItems").set(fixture.source,special);
        fixture.setHandlerName("gt.recipe.fakecuttingsaw");
        NeiFluidRecipeSource.Proof proof=fixture.capture();proof.verify();checks++;
        realRecipes.add(fixture.newSource());
        try{proof.verify();throw new AssertionError("不可变集合底层配方在捕获后改变时必须拒绝");}
        catch(ReflectiveOperationException expected){checks++;}
        realRecipes.clear();
        reject(fixture,"GT 假锯床展示项找不到对应真实锯床配方时必须拒绝");
        for(int index=0;index<4097;index++){
            Object extra=fixture.newSource();
            field(extra,"mInputs").set(extra,newStacks(loader,fixture.newItem("dust",2)));
            field(extra,"mFluidInputs").set(extra,fixture.fluids(fixture.newFluid("molten.lead",1000)));
            field(extra,"mFakeRecipe").setBoolean(extra,true);realRecipes.add(extra);
        }
        realRecipes.add(real);
        proof=fixture.capture();proof.verify();checks++;
        for(int index=0;index<4097;index++){
            Object extra=fixture.newSource();field(extra,"mInputs").set(extra,newStacks(loader,fixture.newItem("dust",2)));
            field(extra,"mFakeRecipe").setBoolean(extra,true);realRecipes.add(extra);
        }
        reject(fixture,"GT 锯床输入索引返回超过4096条候选时必须拒绝");
        realRecipes.clear();
    }
    @SuppressWarnings("unchecked")
    private static void fakeCuttingFluidAlternatives(ClassLoader loader)throws Exception {
        Fixture fixture=new Fixture(loader);
        Class<?> maps=type(loader,"gregtech.api.recipe.RecipeMaps");
        Object recipeMap=maps.getField("cutterRecipes").get(null);
        Object backend=recipeMap.getClass().getMethod("getBackend").invoke(recipeMap);
        List<Object> realRecipes=(List<Object>)backend.getClass().getField("recipes").get(backend);
        realRecipes.clear();realRecipes.add(fixture.newSource());fixture.setHandlerName("gt.recipe.fakecuttingsaw");
        Class<?> specialType=type(loader,"gregtech.loaders.postload.recipes.FakeCuttingSpecialInfo");
        Object special=specialType.getConstructor().newInstance();
        for(Object[] pair:new Object[][]{{fixture.newFluid("water",1000),20},{fixture.newFluid("ic2distilledwater",253),20},
                {fixture.newFluid("lubricant",84),10},{fixture.newFluid("dimensionallyshiftedsuperfluid",10),4}}){
            specialType.getMethod("add",type(loader,"net.minecraftforge.fluids.FluidStack"),int.class).invoke(special,pair);
        }
        field(fixture.source,"mFakeRecipe").setBoolean(fixture.source,true);field(fixture.source,"mSpecialItems").set(fixture.source,special);
        Object shown=((List<?>)field(fixture.cached,"mInputs").get(fixture.cached)).get(1);
        field(shown,"items").set(shown,new Object[]{fixture.newItem("fluid:water",1000),fixture.newItem("fluid:ic2distilledwater",253),
                fixture.newItem("fluid:lubricant",84),fixture.newItem("fluid:dimensionallyshiftedsuperfluid",10)});
        Map<String,Long> selected=Collections.singletonMap("5:water:null",1000L);
        NeiFluidRecipeSource.Proof proof=NeiFluidRecipeSource.captureSingleHandlerRecipe(fixture.id,fixture,
                Collections.singletonMap("dust",2L),selected,Collections.singletonMap("gear",1L),Collections.emptyMap(),
                Collections.emptyMap(),fixture.handler,0);
        proof.verify();checks++;
        Map<String,Long> choices=proof.verifiedFluidAlternatives().get("5:water:null");
        if(choices==null||choices.size()!=4||!Long.valueOf(253).equals(choices.get("17:ic2distilledwater:null"))
                ||!Long.valueOf(84).equals(choices.get("9:lubricant:null"))
                ||!Long.valueOf(10).equals(choices.get("30:dimensionallyshiftedsuperfluid:null"))){
            throw new AssertionError("假锯床只应发布原生来源证明且mB准确的流体候选："+choices);
        }checks++;
        Object[] displayed=(Object[])field(shown,"items").get(shown);displayed[3]=fixture.newItem("fluid:steam",10);
        reject(fixture,"假锯床NEI候选超出原生特殊配方流体集合时必须拒绝");
        realRecipes.clear();
    }
    private static void pureItemAlternatives(ClassLoader loader)throws Exception {
        Fixture fixture=new Fixture(loader);fixture.alternatives();
        Object source=type(loader,"gregtech.api.util.GTRecipe$GTRecipe_WithAlt").newInstance();
        Object[] choices=(Object[])field(fixture.inputPart(),"items").get(fixture.inputPart());
        field(source,"mInputs").set(source,newStacks(loader,choices[0]));
        Object row=newStacks(loader,choices),rows=Array.newInstance(row.getClass(),1);Array.set(rows,0,row);
        field(source,"mOreDictAlt").set(source,rows);field(source,"mOreDictIds").set(source,new int[]{42});
        Object noFluids=Array.newInstance(type(loader,"net.minecraftforge.fluids.FluidStack"),0);
        field(source,"mFluidInputs").set(source,noFluids);
        field(source,"mFluidInputChances").set(source,new int[0]);
        field(fixture.cached,"mRecipe").set(fixture.cached,source);
        ((List<?>)field(fixture.cached,"mInputs").get(fixture.cached)).remove(1);
        fixture.declared().remove(1);
        NeiFluidRecipeSource.Proof proof=NeiFluidRecipeSource.capture(fixture.id,fixture,Collections.singletonMap("dust",2L),
                Collections.emptyMap(),Collections.singletonMap("gear",1L));
        proof.verify();checks++;
        field(source,"mFluidInputs").set(source,field(fixture.source,"mFluidInputs").get(fixture.source));
        try{proof.verify();throw new AssertionError("纯物品证明后的原生流体变化仍拒绝");}
        catch(ReflectiveOperationException expected){checks++;}
        try{NeiFluidRecipeSource.capture(fixture.id,fixture,Collections.singletonMap("dust",2L),
                Collections.emptyMap(),Collections.singletonMap("gear",1L));throw new AssertionError("纯物品显示不能隐去原生流体投入");}
        catch(ReflectiveOperationException expected){checks++;}
    }
    @SuppressWarnings("unchecked")
    private static void activeNativeOutputWithDisplayAliases(ClassLoader loader)throws Exception {
        Fixture fixture=new Fixture(loader);
        Object byproduct=fixture.newItem("native-byproduct",2);
        field(fixture.source,"mOutputs").set(fixture.source,newStacks(loader,fixture.newItem("gear",1),byproduct));
        List<Object> results=(List<Object>)field(fixture.cached,"mOutputs").get(fixture.cached);
        Object first=results.get(0);
        Object second=type(loader,"codechicken.nei.PositionedStack").getConstructor(Object.class,int.class).newInstance(byproduct,2);
        Object alias=fixture.newItem("display-alias",2);
        field(second,"items").set(second,new Object[]{alias,byproduct});results.add(second);
        Map<String,Long> outputs=new LinkedHashMap<>();outputs.put("gear",1L);outputs.put("native-byproduct",2L);
        NeiFluidRecipeSource.Proof proof=NeiFluidRecipeSource.capture(fixture.id,fixture,Collections.singletonMap("dust",2L),
                Collections.singletonMap("5:water:null",1000L),outputs);
        proof.verify();checks++;
        field(second,"item").set(second,alias);
        expectRejected(fixture,outputs,"活动NEI产物身份不是原生真实产物时必须拒绝");
        field(second,"item").set(second,byproduct);
        field(first,"items").set(first,new Object[]{fixture.newItem("foreign",1),fixture.newItem("gear",1)});
        field(first,"item").set(first,fixture.newItem("foreign",1));
        expectRejected(fixture,outputs,"任何活动产物候选均须逐槽匹配原生输出向量");
    }
    private static void expectRejected(Fixture fixture,Map<String,Long> outputs,String message)throws Exception {
        try{NeiFluidRecipeSource.capture(fixture.id,fixture,Collections.singletonMap("dust",2L),
                Collections.singletonMap("5:water:null",1000L),outputs);throw new AssertionError(message);}
        catch(ReflectiveOperationException expected){checks++;}
    }
    private static void referencedGtHandler(ClassLoader loader)throws Exception {
        Fixture fixture=new Fixture(loader);
        fixture.alternatives();
        Class<?> referenceType=type(loader,"codechicken.nei.recipe.RecipeHandlerRef");
        Object reference=referenceType.getConstructor(type(loader,"codechicken.nei.recipe.IRecipeHandler"),int.class)
                .newInstance(fixture.handler,0);
        @SuppressWarnings("unchecked") Map<Object,Object> cache=(Map<Object,Object>)referenceType.getField("recipeRefCache").get(null);
        referenceType.getField("cold").set(null,reference);
        cache.put(fixture.id,reference);
        java.lang.reflect.Constructor<?> constructor=Class.forName("org.betterautosteve.client.NeiPlanAdapter$ReflectiveAccess").getDeclaredConstructor();
        constructor.setAccessible(true);
        for(boolean warm:new boolean[]{true,false}){
            NeiPlanAdapter.Access access=(NeiPlanAdapter.Access)constructor.newInstance();
            Object actual=warm?access.materializedRecipe(fixture.id):access.resolveSelectedRecipe(fixture.id);
            List<?> slots=access.rawGtInputSlots(fixture.id);
            if(actual==null||!access.isGtRecipeHandler(fixture.id,"gt-handler")||slots.get(0)!=fixture.inputPart()){
                throw new AssertionError("按本次物化引用的真实GT处理器及索引读取原始候选，兼容非标准名称");
            }
            checks++;
        }
    }
    private static void chancedItemOutputs(ClassLoader loader)throws Exception {
        for(int mutation=0;mutation<8;mutation++){
            Fixture fixture=new Fixture(loader);
            boolean zero=mutation==1;
            Object base=fixture.newItem("gear",zero?1:6),bonus=fixture.newItem(mutation==4?"other":"gear",1);
            field(fixture.source,"mOutputs").set(fixture.source,zero?newStacks(loader,base):newStacks(loader,base,bonus));
            field(fixture.source,"mOutputChances").set(fixture.source,zero?new int[]{5000}:new int[]{10000,mutation==3?7000:8000});
            if(mutation==5){field(fixture.source,"mSpecialValue").setInt(fixture.source,-200);}
            fixture.chancedDisplay(mutation==2?new Object[]{fixture.newItem("gear",1)}
                    :zero?new Object[]{base}:new Object[]{base,fixture.newItem("gear",1)},
                    mutation==2?new int[]{68000}:zero?new int[]{5000}:new int[]{10000,mutation==6?7000:8000});
            boolean accepted=mutation<=2||mutation==7;
            try{
                NeiPlanAdapter.ChanceItemSource result=NeiFluidRecipeSource.captureChancedItem(fixture.id,fixture,
                        Collections.singletonMap("dust",2L),Collections.singletonMap("5:water:null",1000L),"gear",
                        zero?5000:68000,Collections.emptyMap());
                if(!accepted){throw new AssertionError("不一致概率来源取得授权："+mutation);}
                if(result.minimum!=(zero?0:6)||result.maximum!=(zero?1:7)){
                    throw new AssertionError("按GT实际输出槽的保底与随机额外核算");
                }
                result.proof.verify();checks++;
                if(mutation==7){
                    ((int[])field(fixture.source,"mOutputChances").get(fixture.source))[1]=7000;
                    try{result.proof.verify();throw new AssertionError("原生额外产出概率晚变必须作废");}
                    catch(ReflectiveOperationException expected){checks++;}
                }
            }catch(ReflectiveOperationException rejected){
                if(accepted){throw rejected;}
                checks++;
            }
        }
    }
    private static void singleHandlerChancedItem(ClassLoader loader)throws Exception {
        Fixture fixture=new Fixture(loader);
        Object guaranteed=fixture.newItem("gear",6),bonus=fixture.newItem("gear",1);
        field(fixture.source,"mOutputs").set(fixture.source,newStacks(loader,guaranteed,bonus));
        field(fixture.source,"mOutputChances").set(fixture.source,new int[]{10000,8000});
        fixture.chancedDisplay(new Object[]{guaranteed,bonus},new int[]{10000,8000});
        NeiPlanAdapter.ChanceItemSource result=NeiFluidRecipeSource.captureSingleHandlerChancedItem(fixture.id,fixture,
                Collections.singletonMap("dust",2L),Collections.singletonMap("5:water:null",1000L),"gear",68000,
                Collections.emptyMap(),fixture.handler,0);
        if(result.minimum!=6||result.maximum!=7){throw new AssertionError("按指定handler/index核验概率产物保底及上限");}
        result.proof.verify();checks++;
    }

    private static void mixedHandlerChancedItem(ClassLoader loader)throws Exception {
        for(int variant=0;variant<6;variant++){
            Fixture fixture=new Fixture(loader);
            fixture.setHandlerName("gt.recipe.blastfurnace");
            String dust="23:gregtech:gt.metaitem.01:2304:null",oxygen="6:oxygen:null";
            field(fixture.item(),"identity").set(fixture.item(),dust);
            field(fixture.item(),"stackSize").setInt(fixture.item(),1);
            field(fixture.inputPart(),"amount").setInt(fixture.inputPart(),1);
            Object oxygenDisplay=fixture.newItem("fluid:oxygen",1000);
            Object fluidPart=((List<?>)field(fixture.cached,"mInputs").get(fixture.cached)).get(1);
            field(fluidPart,"items").set(fluidPart,new Object[]{oxygenDisplay});
            field(fluidPart,"item").set(fluidPart,oxygenDisplay);
            fixture.declared().set(1,oxygenDisplay);
            field(fixture.source,"mFluidInputs").set(fixture.source,fixture.fluids(fixture.newFluid("oxygen",1000)));
            fixture.addCircuit(11);
            Object steel=fixture.newItem("23:gregtech:gt.metaitem.01:11305:null",1);
            Object ash=fixture.newItem("23:gregtech:gt.metaitem.01:2815:null",1);
            Object ashAlias=fixture.newItem("12:Forestry:ash:0:null",1);
            field(fixture.id,"result").set(fixture.id,steel);
            field(fixture.source,"mOutputs").set(fixture.source,newStacks(loader,steel,ash));
            field(fixture.source,"mOutputChances").set(fixture.source,new int[]{10000,1111});
            if(!NeiFluidRecipeSource.selectedHasNativeChance(fixture,fixture.handler,0)){
                throw new AssertionError("从已选 GT 配方读到原生灰烬概率");
            }
            fixture.chancedDisplay(new Object[]{steel,ash},new int[]{10000,variant==3?10000:1111});
            Object ashSlot=((List<?>)field(fixture.cached,"mOutputs").get(fixture.cached)).get(1);
            field(ashSlot,"items").set(ashSlot,variant==4?new Object[]{ashAlias}:new Object[]{ashAlias,ash});
            String selected=(String)field(variant==1?ash:variant==5?ashAlias:steel,"identity").get(variant==1?ash:variant==5?ashAlias:steel);
            try{
                NeiPlanAdapter.ChanceItemSource result=NeiFluidRecipeSource.captureSingleHandlerChancedItem(fixture.id,fixture,
                        Collections.singletonMap(dust,1L),Collections.singletonMap(oxygen,1000L),
                        selected,variant==1||variant==5?1111:10000,Collections.emptyMap(),fixture.handler,0);
                if(variant>=3||result.minimum!=(variant==1?0:1)||result.maximum!=1){
                    throw new AssertionError("混合产物按原生身份核对各自保底和上限 "+variant);
                }
                result.proof.verify();checks++;
                if(variant==2){
                    ((int[])field(fixture.source,"mOutputChances").get(fixture.source))[1]=10000;
                    try{result.proof.verify();throw new AssertionError("未选副产物的概率变化也须作废");}
                    catch(ReflectiveOperationException expected){checks++;}
                }
            }catch(ReflectiveOperationException rejected){
                if(variant<3){throw rejected;}
                checks++;
            }
        }
    }
    private static void wildcardChancedWoodInputs(ClassLoader loader)throws Exception {
        String oak="13:minecraft:log:0:null",wildcard="13:minecraft:log:32767:null";
        for(int variant=0;variant<7;variant++){
            Fixture fixture=new Fixture(loader);
            Object nativeOak=fixture.newItem(wildcard,1);
            Object canopy=fixture.newItem("19:BiomesOPlenty:logs1:0:null",1);
            String chosen=variant==1?"13:minecraft:foo:0:null":variant==2?"13:minecraft:log:0:{tag:1}":oak;
            Object visible=fixture.newItem(chosen,1);
            Object source=type(loader,"gregtech.api.util.GTRecipe$GTRecipe_WithAlt").newInstance();
            field(source,"mInputs").set(source,newStacks(loader,nativeOak));
            Object row=variant==5?newStacks(loader,nativeOak,canopy,fixture.newItem(wildcard,1)):newStacks(loader,nativeOak,canopy);
            Object rows=Array.newInstance(row.getClass(),1);
            Array.set(rows,0,row);field(source,"mOreDictAlt").set(source,rows);
            field(source,"mOreDictIds").set(source,new int[]{variant==3?-1:42});
            Object part=fixture.inputPart();
            field(part,"items").set(part,variant==0||variant==6
                    ?new Object[]{canopy,visible,fixture.newItem(chosen,variant==6?2:1)}:new Object[]{canopy,visible});
            field(part,"item").set(part,canopy);field(part,"amount").setInt(part,1);
            fixture.declared().set(0,canopy);
            Object guaranteed=fixture.newItem("gear",6),bonus=fixture.newItem("gear",1);
            field(source,"mOutputs").set(source,newStacks(loader,guaranteed,bonus));
            field(source,"mOutputChances").set(source,new int[]{10000,8000});
            field(fixture.cached,"mRecipe").set(fixture.cached,source);
            fixture.chancedDisplay(new Object[]{guaranteed,bonus},new int[]{10000,8000});
            try{
                NeiPlanAdapter.ChanceItemSource result=NeiFluidRecipeSource.captureChancedItem(fixture.id,fixture,
                        Collections.singletonMap(chosen,variant==4?2L:1L),Collections.singletonMap("5:water:null",1000L),"gear",68000,Collections.emptyMap());
                if((variant!=0&&variant!=5)||result.minimum!=6||result.maximum!=7){throw new AssertionError("GT原生木头通配投入证明不符");}
                result.proof.verify();checks++;
            }catch(ReflectiveOperationException rejected){
                if(variant==0||variant==5){throw rejected;}
                checks++;
            }
        }
    }
    private static void nativeChanceShapes(ClassLoader loader)throws Exception {
        int[][] shapes={{5000,5000},{3000,3000,3000},{68000}};
        for(int[] chances:shapes){
            Fixture fixture=new Fixture(loader);
            Object[] physical=new Object[chances.length];
            long weighted=0;
            for(int i=0;i<physical.length;i++){
                physical[i]=fixture.newItem("gear",1);
                weighted+=chances[i];
            }
            field(fixture.source,"mOutputs").set(fixture.source,newStacks(loader,physical));
            field(fixture.source,"mOutputChances").set(fixture.source,chances);
            fixture.chancedDisplay(physical,chances);
            NeiPlanAdapter.ChanceItemSource chance=NeiFluidRecipeSource.captureChancedItem(fixture.id,fixture,
                    Collections.singletonMap("dust",2L),Collections.singletonMap("5:water:null",1000L),"gear",weighted,Collections.emptyMap());
            long guaranteed=chances[0]>=10000?1:0;
            if(chance.minimum!=guaranteed||chance.maximum!=physical.length){
                throw new AssertionError("GT基础机按每个输出槽掷一次，概率和不等于单次保底");
            }
            chance.proof.verify();checks++;
        }
    }
    private static void filteredCarbonAssembly(ClassLoader loader)throws Exception {
        String carbon="23:gregtech:gt.metaitem.01:2010:null",charcoal="23:gregtech:gt.metaitem.01:2535:null";
        String wire="23:gregtech:gt.metaitem.02:19035:null",machine="25:gregtech:gt.blockmachines:1360:null";
        String glue="11:refinedglue:null";
        for(int variant=0;variant<8;variant++){
            Fixture fixture=new Fixture(loader);
            Object representative=fixture.newItem(carbon,1),selected=fixture.newItem(charcoal,1);
            Object hidden=fixture.newItem("23:gregtech:gt.metaitem.01:2536:null",1);
            Object displayOnly=fixture.newItem("23:gregtech:gt.metaitem.01:2537:null",1);
            Object sometimesNative=fixture.newItem("23:gregtech:gt.metaitem.01:2538:null",1);
            field(hidden,"hidden").setBoolean(hidden,true);
            Object fixedWire=fixture.newItem(wire,4),fixedMachine=fixture.newItem(machine,4);
            field(fixedMachine,"hidden").setBoolean(fixedMachine,true);
            if(variant==1){field(selected,"hidden").setBoolean(selected,true);}
            Object source=type(loader,"gregtech.api.util.GTRecipe$GTRecipe_WithAlt").newInstance();
            field(source,"mInputs").set(source,newStacks(loader,representative,fixedWire,fixedMachine,fixture.newItem(circuit(3),0)));
            field(source,"mInputChances").set(source,new int[]{10000,10000,10000,10000});
            field(source,"mFluidInputs").set(source,fixture.fluids(fixture.newFluid("refinedglue",288)));
            Object sharedRow=newStacks(loader,representative,selected,hidden);
            Object row=variant==7?newStacks(loader,representative,selected,hidden,sometimesNative):sharedRow;
            Object rows=Array.newInstance(row.getClass(),4);
            Array.set(rows,0,row);field(source,"mOreDictAlt").set(source,rows);
            field(source,"mOreDictIds").set(source,new int[]{variant==4||variant==6?-1:42,-1,-1,-1});
            Object cached=fixture.cached(source);
            @SuppressWarnings("unchecked") List<Object> raw=(List<Object>)field(cached,"mInputs").get(cached);
            field(raw.get(0),"items").set(raw.get(0),new Object[]{representative,selected,hidden,displayOnly,sometimesNative});
            if(variant==5){field(raw.get(1),"items").set(raw.get(1),new Object[]{fixedWire,fixture.newItem(carbon,4)});}
            Object fluid=fixture.newItem("fluid:refinedglue",288);
            field(raw.get(4),"items").set(raw.get(4),new Object[]{fluid});field(raw.get(4),"item").set(raw.get(4),fluid);
            fixture.recipes().set(0,cached);fixture.declared().clear();
            if(variant==7){
                Object second=type(loader,"gregtech.api.util.GTRecipe$GTRecipe_WithAlt").newInstance();
                for(String name:new String[]{"mInputs","mInputChances","mFluidInputs","mOreDictIds"}){
                    field(second,name).set(second,field(source,name).get(source));
                }
                Object secondRows=Array.newInstance(sharedRow.getClass(),4);
                Array.set(secondRows,0,sharedRow);field(second,"mOreDictAlt").set(second,secondRows);
                Object secondCached=fixture.cached(second);
                field(secondCached,"mInputs").set(secondCached,new ArrayList<>(raw));
                fixture.recipes().add(secondCached);
            }
            fixture.declared().addAll(Arrays.asList(representative,fixedWire,fixedMachine,Array.get(field(source,"mInputs").get(source),3),fluid));
            if(variant==2){
                type(loader,"codechicken.nei.recipe.Recipe").getField("afterProjection").set(null,
                        (java.util.function.Consumer<Object[]>)parts->{Object first=parts[1];parts[1]=parts[2];parts[2]=first;});
            }
            if(variant==3){
                type(loader,"codechicken.nei.recipe.Recipe").getField("afterProjection").set(null,
                        (java.util.function.Consumer<Object[]>)parts->{
                            try { field(parts[0],"items").set(parts[0],new Object[]{representative,selected,hidden}); }
                            catch(ReflectiveOperationException error){throw new AssertionError(error);}
                        });
            }
            Map<String,Long> selectedInputs=new LinkedHashMap<>();
            selectedInputs.put(variant==6?carbon:charcoal,1L);selectedInputs.put(wire,4L);selectedInputs.put(machine,4L);
            try{
                NeiFluidRecipeSource.Proof proof=NeiFluidRecipeSource.capture(fixture.id,fixture,selectedInputs,
                        Collections.singletonMap(glue,288L),Collections.singletonMap("gear",1L));
                proof.verify();
                if(variant!=0&&variant<5){throw new AssertionError("错误的过滤、跨槽或GT来源必须拒绝 "+variant);}
                Map<String,List<String>> expected=variant==0||variant==7
                        ?Collections.singletonMap(charcoal,Arrays.asList(charcoal,carbon)):Collections.emptyMap();
                if(!expected.equals(proof.verifiedItemAlternatives())){
                    throw new AssertionError("GT 原生碳粉槽仅授权同槽可见候选，矿辞编号或跨槽证据不清时保持已选 "+variant);
                }
                checks++;
            }catch(ReflectiveOperationException rejected){if(variant==0||variant>=5){throw rejected;}checks++;}
        }
    }
    private static void parallelNativeDiamondRecipes(ClassLoader loader)throws Exception {
        String vanilla="17:minecraft:diamond:0:null",industrial="29:IC2:itemPartIndustrialDiamond:0:null";
        for(int variant=0;variant<7;variant++){
            Fixture fixture=new Fixture(loader);
            Object recycled=fixture.newItem(industrial,1);
            fixture.recipes().clear();fixture.declared().clear();fixture.declared().add(recycled);
            for(int index=0;index<(variant==1?1:2);index++){
                Object source=fixture.newSource();
                int amount=variant==3&&index==0?2:1;
                field(source,"mInputs").set(source,newStacks(loader,index==0?fixture.newItem(vanilla,amount):recycled));
                field(source,"mFluidInputs").set(source,fixture.fluids());
                field(source,"mFluidInputChances").set(source,new int[0]);
                Object cached=fixture.cached(source);
                Object part=((List<?>)field(cached,"mInputs").get(cached)).get(0);
                field(part,"items").set(part,index==0?new Object[]{fixture.newItem(industrial,amount),fixture.newItem(vanilla,amount)}:new Object[]{recycled});
                if(variant==2&&index==1){field(source,"mOutputs").set(source,newStacks(loader,fixture.newItem("different-output",1)));}
                if(variant==4&&index==0){field(source,"mEUt").setInt(source,32);}
                if(variant==5&&index==0){field(source,"mEnabled").setBoolean(source,false);}
                if(variant==6&&index==0){
                    field(source,"metadataStorage").set(source,type(loader,"gregtech.api.recipe.metadata.EmptyRecipeMetadataStorage")
                            .getConstructor().newInstance());
                }
                fixture.recipes().add(cached);
            }
            try{
                NeiFluidRecipeSource.Proof proof=NeiFluidRecipeSource.capture(fixture.id,fixture,Collections.singletonMap(industrial,1L),Collections.emptyMap(),
                        Collections.singletonMap("gear",1L));
                proof.verify();
                if(variant==1||variant==2){throw new AssertionError("同投影必须有实际原配方，且投影产物一致");}
                Map<String,Map<String,Long>> expected=variant==0||variant==3?Collections.singletonMap(industrial,
                        Collections.singletonMap(vanilla,variant==3?2L:1L)):Collections.emptyMap();
                if(!expected.equals(proof.verifiedAlternativeAmounts())){throw new AssertionError("并列钻石配方实际数量或条件未核实 "+variant);}
                Map<String,List<String>> candidates=expected.isEmpty()?Collections.emptyMap():Collections.singletonMap(industrial,Arrays.asList(industrial,vanilla));
                if(!candidates.equals(proof.verifiedItemAlternatives())){throw new AssertionError("并列钻石配方可用材料不符 "+variant);}
                checks++;
            }catch(ReflectiveOperationException rejected){if(variant!=1&&variant!=2){throw rejected;}checks++;}
        }
    }
    private static void plainGtWildcardSand(ClassLoader loader)throws Exception {
        String sand="14:minecraft:sand:",plain=sand+"0:null",red=sand+"1:null";
        for(int variant=0;variant<6;variant++){
            Fixture fixture=new Fixture(loader);fixture.fluidOutput();
            String chosen=variant==0||variant==5?plain:variant==1||variant==2?red:variant==3?sand+"0:{tag:1}":"16:minecraft:gravel:0:null";
            Object ordinary=fixture.newItem(plain,1),visible=fixture.newItem(chosen,1);
            field(fixture.source,"mInputs").set(fixture.source,newStacks(loader,fixture.newItem(variant==2||variant==5?plain:sand+"32767:null",1)));
            Object part=fixture.inputPart();
            Object[] noisyChoices={ordinary,fixture.newItem(red,1),fixture.newItem(sand+"0:{tag:1}",1),
                    fixture.newItem("16:minecraft:gravel:0:null",1)};
            field(part,"items").set(part,variant==0||variant==5?noisyChoices:new Object[]{ordinary,visible});
            field(part,"item").set(part,ordinary);field(part,"amount").setInt(part,1);
            fixture.declared().set(0,ordinary);
            try{
                NeiFluidRecipeSource.Proof proof=NeiFluidRecipeSource.capture(fixture.id,fixture,Collections.singletonMap(chosen,1L),
                        Collections.singletonMap("5:water:null",1000L),Collections.emptyMap(),Collections.singletonMap("5:water:null",1000L));
                proof.verify();
                if(variant>1&&variant<5){throw new AssertionError("只允许完整身份及数量匹配的原生 Sand 通配");}
                Map<String,List<String>> expected=variant==5?Collections.emptyMap():Collections.singletonMap(chosen,
                        Arrays.asList(chosen,variant==0?red:plain));
                if(!expected.equals(proof.verifiedItemAlternatives())){
                    throw new AssertionError("原生通配仅扩同注册物品、同 NBT 的明确子型 "+variant);
                }
                checks++;
            }catch(ReflectiveOperationException rejected){if(variant<2||variant==5){throw rejected;}checks++;}
        }
    }
    private static void assertPlainDisplayAliasRejected(Fixture fixture)throws Exception {
        try {
            fixture.capture().verify();
            throw new AssertionError("普通GT配方不得授权仅显示的树选原料");
        } catch (ReflectiveOperationException expected) {
            if(!expected.getMessage().contains("普通GT配方")){throw expected;}
            checks++;
        }
    }
    private static void waterAlternatives(ClassLoader loader)throws Exception {
        String water="5:water:null",distilled="17:ic2distilledwater:null";
        for(int variant=0;variant<5;variant++){
            Fixture fixture=new Fixture(loader);
            Object source=type(loader,"gregtech.api.util.GTRecipe$GTRecipe_WithAlt").newInstance();
            Object pure=fixture.newFluid("ic2distilledwater",1000);
            Object row=fixture.fluids(fixture.newFluid(),pure);
            Object rows=Array.newInstance(row.getClass(),1);Array.set(rows,0,row);
            if(variant!=2){field(source,"mAltFluidInputs").set(source,rows);}
            field(fixture.cached,"mRecipe").set(fixture.cached,source);
            Object part=((List<?>)field(fixture.cached,"mInputs").get(fixture.cached)).get(1);
            Object shown=fixture.newItem("fluid:ic2distilledwater",variant==3?999:1000);
            field(part,"items").set(part,new Object[]{shown,fixture.newItem("fluid:water",1000)});
            field(part,"item").set(part,shown);
            if(variant==4){fixture.recipes().add(fixture.cached(fixture.newSource()));}
            String selected=variant==1?distilled:water;
            try{
                NeiFluidRecipeSource.Proof proof=NeiFluidRecipeSource.capture(fixture.id,fixture,
                        Collections.singletonMap("dust",2L),Collections.singletonMap(selected,1000L),Collections.singletonMap("gear",1L));
                if(variant>=2){throw new AssertionError("仅显示、数量漂移或同投影不一致的水候选必须拒绝");}
                proof.verify();
                Map<String,Long> allowed=proof.verifiedFluidAlternatives().get(selected);
                if(!map(water,1000L,distilled,1000L).equals(allowed)||!selected.equals(allowed.keySet().iterator().next())){
                    throw new AssertionError("水与蒸馏水必须按树选优先保留核验过的流体身份与 mB");
                }
                checks++;
            }catch(ReflectiveOperationException rejected){if(variant<2){throw rejected;}checks++;}
        }
    }
    private static void inactiveFluidAmountVariants(ClassLoader loader)throws Exception {
        Fixture valid=new Fixture(loader);
        Object fluidPart=((List<?>)field(valid.cached,"mInputs").get(valid.cached)).get(1);
        Object active=valid.newItem("fluid:water",1000),inactive=valid.newItem("fluid:water",250);
        field(fluidPart,"items").set(fluidPart,new Object[]{active,inactive});
        field(fluidPart,"item").set(fluidPart,active);field(fluidPart,"amount").setInt(fluidPart,1000);
        valid.capture().verify();checks++;

        Fixture wrongActive=new Fixture(loader);
        fluidPart=((List<?>)field(wrongActive.cached,"mInputs").get(wrongActive.cached)).get(1);
        active=wrongActive.newItem("fluid:water",1000);inactive=wrongActive.newItem("fluid:water",250);
        field(fluidPart,"items").set(fluidPart,new Object[]{active,inactive});
        field(fluidPart,"item").set(fluidPart,inactive);
        field(fluidPart,"amount").setInt(fluidPart,250);
        Class<?> recipeClass=type(loader,"codechicken.nei.recipe.Recipe");
        recipeClass.getField("afterProjection").set(null,(java.util.function.Consumer<Object[]>)parts->{
            try{field(parts[1],"activeIndex").setInt(parts[1],1);field(parts[1],"amount").setInt(parts[1],250);}
            catch(ReflectiveOperationException error){throw new AssertionError(error);}
        });
        try{reject(wrongActive,"活动流体候选mB与原配方不符时仍拒绝");}
        finally{recipeClass.getField("afterProjection").set(null,null);}

        Fixture differentFluid=new Fixture(loader);
        fluidPart=((List<?>)field(differentFluid.cached,"mInputs").get(differentFluid.cached)).get(1);
        active=differentFluid.newItem("fluid:water",1000);inactive=differentFluid.newItem("fluid:ic2distilledwater",250);
        field(fluidPart,"items").set(fluidPart,new Object[]{active,inactive});
        field(fluidPart,"item").set(fluidPart,active);
        field(fluidPart,"amount").setInt(fluidPart,1000);
        reject(differentFluid,"没有原生流体替代证明时仍拒绝不同流体身份");
    }
    private static void solderingAlternatives(ClassLoader loader)throws Exception {
        String lead="11:molten.lead:null",tin="10:molten.tin:null";
        String resistor="23:gregtech:gt.metaitem.01:32716:null",smd="23:gregtech:gt.metaitem.03:32011:null";
        String foreign="23:gregtech:gt.metaitem.03:32012:null";
        for(int variant=0;variant<12;variant++){
            Fixture fixture=new Fixture(loader);
            fixture.alternatives();
            Object source=type(loader,"gregtech.api.util.GTRecipe$GTRecipe_WithAlt").newInstance();
            Object[] items=(Object[])field(fixture.inputPart(),"items").get(fixture.inputPart());
            if(variant<9){
                field(source,"mInputs").set(source,newStacks(loader,items[0]));
                Object itemRow=newStacks(loader,items),itemRows=Array.newInstance(itemRow.getClass(),1);
                Array.set(itemRows,0,itemRow);field(source,"mOreDictAlt").set(source,itemRows);
                field(source,"mOreDictIds").set(source,new int[]{42});
            }else{
                // GT 原料是普通电阻。NEI 用另一种显示候选建 RecipeId，两个显示项仍位于同一格。
                field(items[0],"identity").set(items[0],variant==11?foreign:smd);
                field(items[1],"identity").set(items[1],resistor);
                field(source,"mInputs").set(source,newStacks(loader,items[1]));
                field(source,"mOreDictIds").set(source,new int[]{-1});
                if(variant==10){
                    type(loader,"gregtech.api.util.GTOreDictUnificator")
                            .getMethod("registerMaterial",String.class,String.class).invoke(null,resistor,"componentCircuit:Resistor");
                    type(loader,"gregtech.api.util.GTOreDictUnificator")
                            .getMethod("registerMaterial",String.class,String.class).invoke(null,smd,"componentCircuit:Resistor");
                    type(loader,"net.minecraftforge.oredict.OreDictionary")
                            .getMethod("register",String.class,int.class,String.class).invoke(null,smd,88,"componentCircuitResistor");
                }else if(variant==11){
                    type(loader,"net.minecraftforge.oredict.OreDictionary")
                            .getMethod("register",String.class,int.class,String.class).invoke(null,foreign,77,"componentCircuitResistor");
                }
            }

            Object alloy=fixture.newFluid("molten.solderingalloy",72);
            Object leadStack=fixture.newFluid("molten.lead",variant==3?287:288);
            Object tinStack=fixture.newFluid("molten.tin",variant==2?145:144);
            if(variant==4){field(tinStack,"tag").set(tinStack,type(loader,"net.minecraft.nbt.NBTTagCompound").newInstance());}
            Object row=variant==5?fixture.fluids():fixture.fluids(alloy,tinStack,leadStack);
            Object rows=Array.newInstance(row.getClass(),1);Array.set(rows,0,row);
            field(source,"mAltFluidInputs").set(source,rows);
            field(source,"mFluidInputs").set(source,fixture.fluids(alloy));
            field(fixture.cached,"mRecipe").set(fixture.cached,source);

            Object part=((List<?>)field(fixture.cached,"mInputs").get(fixture.cached)).get(1);
            Object shownLead=fixture.newItem("fluid:molten.lead",288);
            Object shownTin=fixture.newItem("fluid:molten.tin",144);
            Object shownAlloy=fixture.newItem("fluid:molten.solderingalloy",72);
            field(part,"items").set(part,variant==6?new Object[]{shownLead,shownTin}:new Object[]{shownLead,shownTin,shownAlloy});
            field(part,"item").set(part,shownLead);field(part,"amount").setInt(part,288);
            fixture.declared().set(1,variant==7?fixture.newItem("fluid:molten.lead",287):shownLead);
            Map<String,Long> selected=variant==1?Collections.singletonMap(tin,145L)
                    :variant==8?Collections.singletonMap(lead,288L):Collections.singletonMap(tin,144L);
            boolean accepted=variant==0||variant==8||variant==9||variant==10;
            String selectedItem=variant==10?smd:variant==11?foreign:variant==9?resistor:"dust";
            try {
                NeiFluidRecipeSource.Proof proof=NeiFluidRecipeSource.capture(fixture.id,fixture,
                        Collections.singletonMap(selectedItem,2L),selected,Collections.singletonMap("gear",1L));
                if(!accepted){throw new AssertionError("无效焊料或仅显示物品候选获得授权："+variant);}
                proof.verify();checks++;
                if(variant==10){
                    Object[] cachedMatchers=(Object[])source.getClass().getMethod("getCachedCombinedItemInputs").invoke(source);
                    Object matcher=Array.get(cachedMatchers,0);
                    long inputAmount=field(matcher,"inputAmount").getLong(matcher);
                    field(matcher,"inputAmount").setLong(matcher,inputAmount+1);
                    try{proof.verify();throw new AssertionError("冻结的GT统一匹配条件晚变必须拒绝");}
                    catch(ReflectiveOperationException expected){checks++;}
                    field(matcher,"inputAmount").setLong(matcher,inputAmount);
                    Object currentCache=field(source,"mergedInputCache").get(source);
                    field(source,"mergedInputCache").set(source,Array.newInstance(matcher.getClass(),0));
                    try{proof.verify();throw new AssertionError("冻结的GT匹配缓存引用晚变必须拒绝");}
                    catch(ReflectiveOperationException expected){checks++;}
                    field(source,"mergedInputCache").set(source,currentCache);
                    proof.verify();checks++;
                    assertGtCandidatesStayInRepresentativeSlot(fixture,proof,matcher,resistor);
                }
                Map<String,Long> allowed=proof.verifiedFluidAlternatives().get(selected.keySet().iterator().next());
                if(allowed==null||allowed.size()!=3||!Long.valueOf(144).equals(allowed.get(tin))
                        ||!Long.valueOf(288).equals(allowed.get(lead))||!Long.valueOf(72).equals(allowed.get("21:molten.solderingalloy:null"))){
                    throw new AssertionError("原生焊料候选应保留各自独立的 mB");
                }
                checks++;
                field(tinStack,"amount").setInt(tinStack,145);
                try{proof.verify();throw new AssertionError("未选或已选焊料候选晚变必须拒绝");}
                catch(ReflectiveOperationException expected){checks++;}
                if(variant==10){field(tinStack,"amount").setInt(tinStack,144);}
            } catch (ReflectiveOperationException rejected) {
                if(variant==11){
                    String detail=TreeCaptureDiagnostics.detail(rejected);
                    if(detail==null||!detail.contains("gtSlots=[0=-1")
                            ||!detail.contains("selectedItem=gregtech:gt.metaitem.03@32012{oreIds=[77:componentCircuitResistor]}")){
                        throw new AssertionError("仅Forge矿辞相同、GT统一映射不匹配的物品仍须拒绝："+detail,rejected);
                    }
                    sixSlotOreDiagnostic(loader,smd);
                }
                if(accepted){throw new AssertionError("原生 GT/NEI 候选应通过："+TreeCaptureDiagnostics.detail(rejected),rejected);}
                checks++;
            }
            if(variant==10){
                Map<String,List<String>> alternatives=fixture.proofAlternatives(selectedItem,selected);
                List<String> allowed=alternatives.get(selectedItem);
                if(allowed==null||!allowed.contains(resistor)){
                    throw new AssertionError("GT 原生统一匹配证明的 SMD 槽应保留普通电阻候选："+alternatives);
                }
                checks++;
            }
        }
    }
    private static void assertGtCandidatesStayInRepresentativeSlot(Fixture fixture,NeiFluidRecipeSource.Proof proof,
            Object matcher,String representative)throws Exception {
        String crossSlot="cross-slot-candidate";
        type(fixture.loader,"gregtech.api.util.GTOreDictUnificator").getMethod("registerMaterial",String.class,String.class)
                .invoke(null,crossSlot,"componentCircuit:Resistor");
        Object projected=type(fixture.loader,"codechicken.nei.recipe.Recipe").getMethod("of",
                type(fixture.loader,"codechicken.nei.recipe.IRecipeHandler"),int.class).invoke(null,fixture.handler,0);
        Object[] rows=(Object[])field(projected,"ingredients").get(projected);
        Object extra=type(fixture.loader,"codechicken.nei.recipe.Recipe$RecipeIngredient").newInstance();
        field(extra,"items").set(extra,new Object[]{fixture.newItem(crossSlot,2)});
        field(extra,"amount").setInt(extra,2);
        Object expanded=Array.newInstance(extra.getClass(),rows.length+1);
        System.arraycopy(rows,0,expanded,0,rows.length);Array.set(expanded,rows.length,extra);
        java.lang.reflect.Method select=proof.getClass().getDeclaredMethod("verifiedGtInputCandidates",
                Object.class,String.class,long.class,Object.class);
        select.setAccessible(true);
        @SuppressWarnings("unchecked") Set<String> accepted=(Set<String>)select.invoke(proof,matcher,representative,2L,expanded);
        if(accepted.contains(crossSlot)){throw new AssertionError("GT alias from another NEI row cannot bind to this input slot: "+accepted);}
        checks++;
    }
    private static void sixSlotOreDiagnostic(ClassLoader loader,String selectedIdentity)throws Exception {
        Fixture fixture=new Fixture(loader);
        NeiFluidRecipeSource.Proof owner=fixture.capture();
        type(loader,"net.minecraftforge.oredict.OreDictionary")
                .getMethod("register",String.class,int.class,String.class)
                .invoke(null,selectedIdentity,77,"abcdefghijklmnopqrstuvwxyz0123456789");
        Object[] inputs=new Object[6];Object[] rows=new Object[6];
        for(int i=0;i<inputs.length;i++){
            inputs[i]=fixture.newItem("gt-input-"+i,1);
            rows[i]=newStacks(loader,fixture.newItem("explicit-input-"+i,1));
        }
        int[] oreIds={10,11,77,13,14,15};
        Object part=type(loader,"codechicken.nei.recipe.Recipe$RecipeIngredient").newInstance();
        field(part,"items").set(part,new Object[]{fixture.newItem(selectedIdentity,4)});
        field(part,"amount").setInt(part,4);
        Object ingredients=Array.newInstance(part.getClass(),1);Array.set(ingredients,0,part);
        Map<String,Long> selected=map(selectedIdentity,4L,"other-a",2L,"other-b",3L,"other-c",1L);
        java.lang.reflect.Method diagnostic=owner.getClass().getDeclaredMethod("oreDictionaryDiagnostic",
                Object[].class,Object[].class,int[].class,Object.class,Map.class);
        diagnostic.setAccessible(true);
        String detail=(String)diagnostic.invoke(owner,inputs,rows,oreIds,ingredients,selected);
        if(!detail.contains("selectedItem=gregtech:gt.metaitem.03@32011{oreIds=[77:abcdefghijklmnopqrstuvwxyz01234~]}")
                ||!detail.contains("gtSlots=[0=10;1=11;2=77:abcdefghijklmnopqrstuvwxyz01234~;3=13;4=14;5=15]")
                ||detail.length()>400){
            throw new AssertionError("六槽矿辞摘要须紧凑且不混淆所选物与 GT 槽："+detail);
        }
        StringBuilder padding=new StringBuilder();for(int i=0;i<1100;i++){padding.append('x');}
        ReflectiveOperationException mapping=TreeCaptureDiagnostics.rejection("槽位拒绝","slotMap="+padding);
        ReflectiveOperationException source=TreeCaptureDiagnostics.rejection("槽位拒绝","oreDict="+detail+" "+TreeCaptureDiagnostics.detail(mapping));
        ReflectiveOperationException outer=TreeCaptureDiagnostics.rejection("槽位拒绝","stage="+padding,source);
        String report=new TreeCaptureDiagnostics().report("恢复配置",true,26,"fixture",outer,0L);
        if(report==null||!report.contains("selectedItem=gregtech:gt.metaitem.03@32011{oreIds=[77:abcdefghijklmnopqrstuvwxyz01234~]}")
                ||!report.contains("gtSlots=[0=10;1=11;2=77:abcdefghijklmnopqrstuvwxyz01234~;3=13;4=14;5=15]")){
            throw new AssertionError("最终日志截断时仍须保留所选物与六个 GT 槽："+report);
        }
        checks++;
    }
    private static void sourceBudget(ClassLoader loader)throws Exception {
        Fixture seventy=new Fixture(loader);seventy.advanceOnRaw=70000000L;
        seventy.capture().verify();checks++;
        Fixture boundary=new Fixture(loader);boundary.advanceOnRaw=80000000L;
        boundary.capture().verify();checks++;
        Fixture expired=new Fixture(loader);expired.advanceOnRaw=80000001L;
        expired.capture().verify();checks++;
        if(expired.rawCalls<1){throw new AssertionError("慢来源仍完整读取物品并核验");}checks++;
        Fixture finalLate=new Fixture(loader);NeiFluidRecipeSource.Proof proof=finalLate.capture();finalLate.now=80000001L;
        proof.verify();checks++;
    }
    private static Object newStacks(ClassLoader loader,Object...items)throws Exception {Object array=Array.newInstance(type(loader,"net.minecraft.item.ItemStack"),items.length);for(int i=0;i<items.length;i++){Array.set(array,i,items[i]);}return array;}
    private static Object newStacksUnchecked(ClassLoader loader,Object...items){try{return newStacks(loader,items);}catch(Exception error){throw new AssertionError(error);}}
    private static final class Fixture implements NeiPlanAdapter.Access {
        final ClassLoader loader;final Object id,prototype,handler,source,cached;
        long now,advanceOnRaw;int rawCalls,otherQueries;
        Fixture(ClassLoader loader)throws Exception {
            this.loader=loader;type(loader,"gregtech.api.recipe.NEIRecipeProperties").getField("wrongFluid").setBoolean(null,false);
            type(loader,"codechicken.nei.recipe.Recipe").getField("onRead").set(null,null);
            type(loader,"codechicken.nei.recipe.Recipe").getField("afterProjection").set(null,null);
            source=newSource();cached=cached(source);prototype=type(loader,"gregtech.nei.GTNEIDefaultHandler").newInstance();handler=prototype;
            @SuppressWarnings("unchecked") Map<String,Object> handlerInfos=(Map<String,Object>)type(loader,"codechicken.nei.recipe.GuiRecipeTab").getField("handlerMap").get(null);
            handlerInfos.put("gt-handler",type(loader,"codechicken.nei.recipe.HandlerInfo").getConstructor().newInstance());
            recipes().add(cached);registry().clear();registry().add(prototype);
            ((List<?>)type(loader,"codechicken.nei.recipe.GuiCraftingRecipe").getField("serialCraftingHandlers").get(null)).clear();
            id=type(loader,"codechicken.nei.recipe.Recipe$RecipeId").newInstance();
            @SuppressWarnings("unchecked") List<Object> declared=(List<Object>)NeiFluidRecipeSourceTest.field(id,"ingredients").get(id);
            declared.add(item());declared.add(NeiFluidRecipeSourceTest.field(((List<?>)NeiFluidRecipeSourceTest.field(cached,"mInputs").get(cached)).get(1),"item").get(((List<?>)NeiFluidRecipeSourceTest.field(cached,"mInputs").get(cached)).get(1)));
        }
        void alternatives()throws Exception {
            NeiFluidRecipeSourceTest.field(item(),"identity").set(item(),"pam-flour");
            Object part=((List<?>)NeiFluidRecipeSourceTest.field(cached,"mInputs").get(cached)).get(0);
            Object dust=type(loader,"net.minecraft.item.ItemStack").getConstructor(String.class,int.class).newInstance("dust",2);
            NeiFluidRecipeSourceTest.field(part,"items").set(part,new Object[]{item(),dust});
        }
        void nativeSelectedInput()throws Exception {
            Object inputs=NeiFluidRecipeSourceTest.field(source,"mInputs").get(source);
            Object[] candidates=(Object[])NeiFluidRecipeSourceTest.field(inputPart(),"items").get(inputPart());
            Array.set(inputs,0,candidates[1]);
        }
        @SuppressWarnings("unchecked")
        List<Object> declared()throws Exception{return (List<Object>)NeiFluidRecipeSourceTest.field(id,"ingredients").get(id);}
        @SuppressWarnings("unchecked")
        Object addCircuit(int number)throws Exception {
            Object zero=newItem(circuit(number),0);
            NeiFluidRecipeSourceTest.field(source,"mInputs").set(source,newStacks(loader,item(),zero));
            List<Object> positioned=(List<Object>)NeiFluidRecipeSourceTest.field(cached,"mInputs").get(cached);
            positioned.add(type(loader,"codechicken.nei.PositionedStack").getConstructor(Object.class,int.class).newInstance(zero,0));
            declared().add(zero);
            return zero;
        }
        Object circuitPart()throws Exception{return ((List<?>)NeiFluidRecipeSourceTest.field(cached,"mInputs").get(cached)).get(2);}
        void resultVariants(String first,String second)throws Exception{
            Object part=((List<?>)NeiFluidRecipeSourceTest.field(cached,"mOutputs").get(cached)).get(0);
            NeiFluidRecipeSourceTest.field(part,"items").set(part,new Object[]{newItem(first,1),newItem(second,1)});
        }
        void setHandlerName(String name)throws Exception {
            @SuppressWarnings("unchecked") Map<String,Object> handlerInfos=(Map<String,Object>)type(loader,"codechicken.nei.recipe.GuiRecipeTab").getField("handlerMap").get(null);
            handlerInfos.remove("gt-handler");Object info=type(loader,"codechicken.nei.recipe.HandlerInfo").getConstructor().newInstance();
            NeiFluidRecipeSourceTest.field(info,"handlerName").set(info,name);handlerInfos.put(name,info);
            NeiFluidRecipeSourceTest.field(id,"handlerName").set(id,name);
            NeiFluidRecipeSourceTest.field(prototype,"name").set(prototype,name);
            recipes().clear();recipes().add(cached);
            registry().clear();registry().add(prototype);
        }
        @SuppressWarnings("unchecked")
        void chancedDisplay(Object[] stacks,int[] chance)throws Exception {
            List<Object> displayed=(List<Object>)NeiFluidRecipeSourceTest.field(cached,"mOutputs").get(cached);
            displayed.clear();
            Class<?> positioned=type(loader,"codechicken.nei.PositionedStack");
            for(int i=0;i<stacks.length;i++){
                int amount=NeiFluidRecipeSourceTest.field(stacks[i],"stackSize").getInt(stacks[i]);
                Object part=positioned.getConstructor(Object.class,int.class).newInstance(stacks[i],amount);
                NeiFluidRecipeSourceTest.field(part,"chance").setInt(part,chance[i]);
                displayed.add(part);
            }
        }
        Object inputPart()throws Exception{return ((List<?>)NeiFluidRecipeSourceTest.field(cached,"mInputs").get(cached)).get(0);}
        Object newItem(String identity,int count)throws Exception{return type(loader,"net.minecraft.item.ItemStack").getConstructor(String.class,int.class).newInstance(identity,count);}
        Object newSource()throws Exception{return type(loader,"gregtech.api.util.GTRecipe").newInstance();}
        Object newFluid()throws Exception{return type(loader,"net.minecraftforge.fluids.FluidStack").newInstance();}
        Object newFluid(String name,int amount)throws Exception{return type(loader,"net.minecraftforge.fluids.FluidStack").getConstructor(String.class,int.class).newInstance(name,amount);}
        Object fluids(Object...values)throws Exception{Object array=Array.newInstance(type(loader,"net.minecraftforge.fluids.FluidStack"),values.length);for(int i=0;i<values.length;i++){Array.set(array,i,values[i]);}return array;}
        void configureFluidOutput(Object value)throws Exception {
            NeiFluidRecipeSourceTest.field(value,"mOutputs").set(value,newStacks(loader));
            NeiFluidRecipeSourceTest.field(value,"mOutputChances").set(value,new int[0]);
            NeiFluidRecipeSourceTest.field(value,"mFluidOutputs").set(value,fluids(newFluid()));
            NeiFluidRecipeSourceTest.field(value,"mFluidOutputChances").set(value,new int[]{10000});
        }
        void fluidOutput()throws Exception {
            configureFluidOutput(source);
            @SuppressWarnings("unchecked") List<Object> shown=(List<Object>)NeiFluidRecipeSourceTest.field(cached,"mOutputs").get(cached);
            shown.clear();shown.add(type(loader,"codechicken.nei.PositionedStack").getConstructor(Object.class,int.class).newInstance(newItem("fluid-output-water",1000),1000));
            NeiFluidRecipeSourceTest.field(id,"result").set(id,newItem("fluid-output-water",0));
        }
        Object outputFluid()throws Exception{return Array.get(NeiFluidRecipeSourceTest.field(source,"mFluidOutputs").get(source),0);}
        Object cached(Object value)throws Exception{return type(loader,"gregtech.nei.GTNEIDefaultHandler$CachedDefaultRecipe").getConstructor(type(loader,"gregtech.api.util.GTRecipe")).newInstance(value);}
        Object fluid()throws Exception{return Array.get(NeiFluidRecipeSourceTest.field(source,"mFluidInputs").get(source),0);}
        Object item()throws Exception{return Array.get(NeiFluidRecipeSourceTest.field(source,"mInputs").get(source),0);}
        void addPlain()throws Exception{recipes().add(cached(newSource()));}
        void addTagged()throws Exception{Object value=newSource();Object fluid=Array.get(NeiFluidRecipeSourceTest.field(value,"mFluidInputs").get(value),0);NeiFluidRecipeSourceTest.field(fluid,"tag").set(fluid,type(loader,"net.minecraft.nbt.NBTTagCompound").newInstance());Object item=Array.get(NeiFluidRecipeSourceTest.field(value,"mInputs").get(value),0);NeiFluidRecipeSourceTest.field(item,"stackSize").setInt(item,3);recipes().add(cached(value));}
        @SuppressWarnings("unchecked") List<Object> recipes()throws Exception{return (List<Object>)NeiFluidRecipeSourceTest.field(handler,"arecipes").get(handler);}
        @SuppressWarnings("unchecked") List<Object> registry()throws Exception{return (List<Object>)type(loader,"codechicken.nei.recipe.GuiCraftingRecipe").getField("craftinghandlers").get(null);}
        NeiFluidRecipeSource.Proof capture()throws Exception{return NeiFluidRecipeSource.capture(id,this,Collections.singletonMap("dust",2L),Collections.singletonMap("5:water:null",1000L),Collections.singletonMap("gear",1L));}
        Map<String,List<String>> proofAlternatives(String selectedItem,Map<String,Long> selectedFluids)throws Exception {
            NeiFluidRecipeSource.Proof proof=NeiFluidRecipeSource.capture(id,this,Collections.singletonMap(selectedItem,2L),selectedFluids,Collections.singletonMap("gear",1L));
            proof.verify();return proof.verifiedItemAlternatives();
        }
        NeiFluidRecipeSource.Proof captureOutputCandidates(Map<String,Long> candidates)throws Exception {
            return NeiFluidRecipeSource.captureOutputCandidates(id,this,Collections.singletonMap("dust",2L),
                    Collections.singletonMap("5:water:null",1000L),candidates,Collections.emptyMap());
        }
        NeiFluidRecipeSource.Proof captureOutput()throws Exception{return NeiFluidRecipeSource.capture(id,this,Collections.singletonMap("dust",2L),Collections.singletonMap("5:water:null",1000L),Collections.<String,Long>emptyMap(),Collections.singletonMap("5:water:null",1000L));}
        public Object field(Object owner,String name)throws ReflectiveOperationException{return NeiFluidRecipeSourceTest.field(owner,name).get(owner);}
        public Object call(Object owner,String name,Object...arguments)throws ReflectiveOperationException{throw new NoSuchMethodException(name);}
        public Map<String,Object> stack(Object bookmark)throws ReflectiveOperationException{throw new NoSuchMethodException();}
        public boolean fluid(Object bookmark){return false;}
        public boolean rawHasContainer(Object bookmark){return false;}
        public Object itemStack(Object bookmark){return bookmark;}
        @Override public long nanoTime(){return now;}
        public NeiPlanAdapter.FluidDisplay fluidDisplay(Object value){
            otherQueries++;
            try{
                String identity=(String)field(value,"identity");
                if(identity.startsWith("fluid:")){return new NeiPlanAdapter.FluidDisplay(identity.substring(6),((Number)field(value,"stackSize")).longValue());}
                return "fluid-water".equals(identity)?new NeiPlanAdapter.FluidDisplay("water",1000):"fluid-output-water".equals(identity)?new NeiPlanAdapter.FluidDisplay("water",((Number)field(value,"stackSize")).longValue()):null;
            }
            catch(ReflectiveOperationException missing){return null;}
        }
        public Map<String,Object> rawValue(Object value)throws ReflectiveOperationException{otherQueries++;Map<String,Object> data=new LinkedHashMap<String,Object>();data.put("identity",field(value,"identity"));return data;}
        public NeiPlanAdapter.RawStack rawStack(Object value)throws ReflectiveOperationException {
            rawCalls++;if(rawCalls==1){now+=advanceOnRaw;}
            return NeiPlanAdapter.rawStackFields(value,type(loader,"net.minecraft.item.ItemStack"),type(loader,"net.minecraft.item.Item"),type(loader,"net.minecraft.nbt.NBTTagCompound"),type(loader,"cpw.mods.fml.common.registry.RegistryDelegate"),type(loader,"cpw.mods.fml.common.registry.RegistryDelegate$Delegate"));
        }
    }
    private static Field field(Object owner,String name)throws ReflectiveOperationException{for(Class<?> type=owner.getClass();type!=null;type=type.getSuperclass()){try{Field f=type.getDeclaredField(name);f.setAccessible(true);return f;}catch(NoSuchFieldException missing){/* 沿本版明确字段继承。 */}}throw new NoSuchFieldException(name);}
    private static Class<?> type(ClassLoader loader,String name)throws ClassNotFoundException{return Class.forName(name,true,loader);}
    private static URLClassLoader fixture(Path root)throws Exception {
        Map<String,String> sources=new LinkedHashMap<String,String>();
        sources.put("cpw.mods.fml.common.registry.RegistryDelegate","public interface RegistryDelegate { public static final class Delegate implements RegistryDelegate { private Object referant; private String name=\"fixture\"; private Class<?> type=net.minecraft.item.Item.class; public Delegate(Object value){referant=value;} } }");
        sources.put("net.minecraft.nbt.NBTTagCompound","public class NBTTagCompound { }");
        sources.put("net.minecraft.item.Item","public class Item { }");
        sources.put("net.minecraft.item.ItemStack","public class ItemStack { private Item item=new Item(); private cpw.mods.fml.common.registry.RegistryDelegate delegate=new cpw.mods.fml.common.registry.RegistryDelegate.Delegate(item); public int itemDamage; public int stackSize; public boolean hidden; public net.minecraft.nbt.NBTTagCompound stackTagCompound; public String identity; public ItemStack(String name,int count){identity=name;stackSize=count;} }");
        sources.put("net.minecraftforge.oredict.OreDictionary","public final class OreDictionary { private static final java.util.Map<String,int[]> ids=new java.util.HashMap<String,int[]>(); private static final java.util.Map<Integer,String> names=new java.util.HashMap<Integer,String>(); public static int[] getOreIDs(net.minecraft.item.ItemStack stack){int[] value=ids.get(stack.identity);return value==null?new int[0]:value.clone();} public static String getOreName(int id){String value=names.get(id);return value==null?\"unknown\":value;} public static void register(String identity,int id,String name){ids.put(identity,new int[]{id});names.put(id,name);} }");
        sources.put("net.minecraftforge.fluids.Fluid","public class Fluid { }");
        sources.put("net.minecraftforge.fluids.FluidRegistry","public final class FluidRegistry { static java.util.Map<String,Fluid> fluids=new java.util.HashMap<String,Fluid>(); static { for(String name:new String[]{\"water\",\"oxygen\",\"ic2distilledwater\",\"lubricant\",\"dimensionallyshiftedsuperfluid\",\"molten.lead\",\"molten.tin\",\"molten.solderingalloy\",\"refinedglue\"})fluids.put(name,new Fluid()); } public static String getFluidName(Fluid value){for(java.util.Map.Entry<String,Fluid> entry:fluids.entrySet()){if(entry.getValue()==value)return entry.getKey();}return null;} public static Fluid getFluid(String name){return fluids.get(name);} static final class FluidDelegate implements cpw.mods.fml.common.registry.RegistryDelegate { private String name; private Fluid fluid; FluidDelegate(String name){this.name=name;this.fluid=fluids.get(name);} public Fluid get(){return fluid;} } }");
        sources.put("net.minecraftforge.fluids.FluidStack","public class FluidStack { public final Fluid fluid; private cpw.mods.fml.common.registry.RegistryDelegate fluidDelegate; public int amount; public net.minecraft.nbt.NBTTagCompound tag; public FluidStack(){this(\"water\",1000);} public FluidStack(String name,int amount){this.fluid=FluidRegistry.getFluid(name);this.fluidDelegate=new FluidRegistry.FluidDelegate(name);this.amount=amount;} public final Fluid getFluid(){return ((FluidRegistry.FluidDelegate)fluidDelegate).get();} }");
        sources.put("gregtech.api.recipe.metadata.EmptyRecipeMetadataStorage","public final class EmptyRecipeMetadataStorage { public static EmptyRecipeMetadataStorage INSTANCE=new EmptyRecipeMetadataStorage(); }");
        sources.put("gregtech.loaders.postload.recipes.FakeCuttingSpecialInfo","public final class FakeCuttingSpecialInfo { private final java.util.Map<net.minecraftforge.fluids.FluidStack,Integer> fluidsToDurations=new java.util.LinkedHashMap<>(); public void add(net.minecraftforge.fluids.FluidStack fluid,int duration){fluidsToDurations.put(fluid,duration);} }");
        sources.put("gregtech.api.recipe.RecipeMaps","public final class RecipeMaps { public static final RecipeMap cutterRecipes=new RecipeMap(); public static final class RecipeMap { public final RecipeMapBackend backend=new RecipeMapBackend(); public RecipeMapBackend getBackend(){return backend;} public FindRecipeQuery findRecipeQuery(){return new FindRecipeQuery(backend);} } public static final class FindRecipeQuery { final RecipeMapBackend backend; net.minecraft.item.ItemStack[] items; net.minecraftforge.fluids.FluidStack[] fluids; FindRecipeQuery(RecipeMapBackend backend){this.backend=backend;} public FindRecipeQuery items(net.minecraft.item.ItemStack... value){items=value;return this;} public FindRecipeQuery fluids(net.minecraftforge.fluids.FluidStack... value){fluids=value;return this;} public java.util.stream.Stream<gregtech.api.util.GTRecipe> findAll(){return backend.recipes.stream().filter(r->matches(r.mInputs)&&matches(r.mFluidInputs));} boolean matches(net.minecraft.item.ItemStack[] inputs){if(inputs==null||items==null||inputs.length!=items.length)return false;for(int i=0;i<inputs.length;i++){if(inputs[i]==null||items[i]==null||inputs[i].stackSize!=items[i].stackSize||!inputs[i].identity.equals(items[i].identity))return false;}return true;} boolean matches(net.minecraftforge.fluids.FluidStack[] inputs){if(inputs==null||fluids==null||inputs.length!=fluids.length)return false;for(int i=0;i<inputs.length;i++){if(inputs[i]==null||fluids[i]==null||inputs[i].amount!=fluids[i].amount||inputs[i].getFluid()!=fluids[i].getFluid())return false;}return true;} } public static final class RecipeMapBackend { public final java.util.ArrayList<gregtech.api.util.GTRecipe> recipes=new java.util.ArrayList<>(); public java.util.Collection<gregtech.api.util.GTRecipe> getAllRecipes(){return java.util.Collections.unmodifiableCollection(recipes);} } }");
        sources.put("gregtech.api.objects.ItemData","public final class ItemData { public final String identity; public ItemData(String value){identity=value;} }");
        sources.put("gregtech.api.util.GTOreDictUnificator","public final class GTOreDictUnificator { private static final java.util.Map<String,String> materials=new java.util.HashMap<String,String>(); public static gregtech.api.objects.ItemData getItemData(net.minecraft.item.ItemStack stack){return stack==null?null:new gregtech.api.objects.ItemData(stack.identity);} public static boolean matches(String representative,String candidate){String first=materials.get(representative),second=materials.get(candidate);return representative.equals(candidate)||first!=null&&first.equals(second);} public static void registerMaterial(String identity,String key){materials.put(identity,key);} }");
        sources.put("gregtech.api.util.GTRecipe","public class GTRecipe { public net.minecraft.item.ItemStack[] mInputs={new net.minecraft.item.ItemStack(\"dust\",2)},mOutputs={new net.minecraft.item.ItemStack(\"gear\",1)}; public net.minecraftforge.fluids.FluidStack[] mFluidInputs={new net.minecraftforge.fluids.FluidStack()},mFluidOutputs={}; public net.minecraftforge.fluids.FluidStack[][] mAltFluidInputs; public int[] mOreDictIds; public net.minecraft.item.ItemStack[][] mOreDictAlt; public int[] mInputChances={10000},mOutputChances={10000},mFluidInputChances={10000},mFluidOutputChances={}; public Object mSpecialItems,recipeCategory,metadataStorage=gregtech.api.recipe.metadata.EmptyRecipeMetadataStorage.INSTANCE; public int mSpecialValue,mDuration=20,mEUt=2; public boolean mFakeRecipe,mHidden,mEnabled=true,mNeedsEmptyOutput,isNBTSensitive,mCanBeBuffered=true; private gregtech.api.util.GTRecipe.RecipeItemInput[] mergedInputCache; private net.minecraft.item.ItemStack[] inputsAtCacheTime; public gregtech.api.util.GTRecipe.RecipeItemInput[] getCachedCombinedItemInputs(){if(mergedInputCache==null){mergedInputCache=new gregtech.api.util.GTRecipe.RecipeItemInput[mInputs.length];inputsAtCacheTime=mInputs;for(int i=0;i<mergedInputCache.length;i++){int ore=mOreDictIds!=null&&i<mOreDictIds.length?mOreDictIds[i]:-1;net.minecraft.item.ItemStack[] alts=mOreDictAlt!=null&&i<mOreDictAlt.length?mOreDictAlt[i]:null;mergedInputCache[i]=new RecipeItemInput(mInputs[i],ore,alts);}}if(inputsAtCacheTime!=mInputs)throw new IllegalStateException();return mergedInputCache;} public static class RecipeItemInput { public final net.minecraft.item.ItemStack unifiedStack; public long inputAmount; public final int oreDictId; public final net.minecraft.item.ItemStack[] alternativeStacks; public final boolean usesNbtMatching=false; public double chanceWeightedAmount; public RecipeItemInput(net.minecraft.item.ItemStack stack,int ore,net.minecraft.item.ItemStack[] alts){unifiedStack=stack;inputAmount=stack.stackSize;oreDictId=ore;alternativeStacks=alts;} public boolean matchesRecipe(gregtech.api.objects.ItemData data,net.minecraft.item.ItemStack candidate){if(candidate==null)return false;if(oreDictId>=0){for(int id:net.minecraftforge.oredict.OreDictionary.getOreIDs(candidate))if(id==oreDictId)return true;if(alternativeStacks!=null)for(net.minecraft.item.ItemStack alt:alternativeStacks)if(alt.identity.equals(candidate.identity))return true;return false;}return gregtech.api.util.GTOreDictUnificator.matches(unifiedStack.identity,candidate.identity);} public boolean matchesType(net.minecraft.item.ItemStack candidate){return matchesRecipe(gregtech.api.util.GTOreDictUnificator.getItemData(candidate),candidate);} } public static class GTRecipe_WithAlt extends GTRecipe { } }");
        sources.put("gregtech.api.recipe.NEIRecipeProperties","public final class NEIRecipeProperties { public static boolean wrongFluid; public java.util.function.Function<gregtech.api.util.GTRecipe,net.minecraft.item.ItemStack[]> itemInputsGetter=r->r.mInputs,itemOutputsGetter=r->r.mOutputs; public java.util.function.Function<gregtech.api.util.GTRecipe,net.minecraftforge.fluids.FluidStack[]> fluidInputsGetter=r->{if(!wrongFluid)return r.mFluidInputs;net.minecraftforge.fluids.FluidStack f=new net.minecraftforge.fluids.FluidStack();f.amount=999;return new net.minecraftforge.fluids.FluidStack[]{f};},fluidOutputsGetter=r->r.mFluidOutputs; }");
        sources.put("codechicken.nei.recipe.IRecipeHandler","public interface IRecipeHandler { int numRecipes(); java.util.List<Object> getIngredientStacks(int index); }");
        sources.put("codechicken.nei.recipe.ICraftingHandler","public interface ICraftingHandler extends IRecipeHandler { ICraftingHandler getRecipeHandler(String name,Object...arguments); }");
        sources.put("codechicken.nei.LRUCache","public final class LRUCache extends java.util.LinkedHashMap<Object,Object> { private static final long serialVersionUID=1L; }");
        sources.put("codechicken.nei.recipe.RecipeHandlerRef","public final class RecipeHandlerRef { public static final codechicken.nei.LRUCache recipeRefCache=new codechicken.nei.LRUCache(); public static RecipeHandlerRef cold; public final IRecipeHandler handler; public final int recipeIndex; public RecipeHandlerRef(IRecipeHandler handler,int index){this.handler=handler;this.recipeIndex=index;} public static RecipeHandlerRef of(Recipe.RecipeId id){return cold;} }");
        sources.put("codechicken.nei.recipe.HandlerInfo","public class HandlerInfo { private String handlerName=\"gt-handler\"; public String getHandlerName(){return handlerName;} }");
        sources.put("codechicken.nei.recipe.GuiRecipeTab","public final class GuiRecipeTab { public static java.util.HashMap<String,HandlerInfo> handlerMap=new java.util.HashMap<String,HandlerInfo>(); public static HandlerInfo DEFAULT_HANDLER_INFO=new HandlerInfo(); public static HandlerInfo getHandlerInfo(IRecipeHandler handler){return handlerMap.get(handler instanceof gregtech.nei.GTNEIDefaultHandler?((gregtech.nei.GTNEIDefaultHandler)handler).name:\"unknown\");} }");
        sources.put("codechicken.nei.recipe.GuiCraftingRecipe","public final class GuiCraftingRecipe { public static java.util.ArrayList<ICraftingHandler> craftinghandlers=new java.util.ArrayList<ICraftingHandler>(),serialCraftingHandlers=new java.util.ArrayList<ICraftingHandler>(); }");
        sources.put("codechicken.nei.PositionedStack","public class PositionedStack { public Object[] items; public Object item; public int chance=10000,relx,rely,amount; public PositionedStack(Object value,int n){item=value;items=new Object[]{value};amount=n;} }");
        sources.put("codechicken.nei.recipe.Recipe","public class Recipe { public static Runnable onRead; public static java.util.function.Consumer<Object[]> afterProjection; public static class RecipeId { private String handlerName=\"gt-handler\"; private String key=\"selected\"; private net.minecraft.item.ItemStack result=new net.minecraft.item.ItemStack(\"gear\",0); private java.util.ArrayList<net.minecraft.item.ItemStack> ingredients=new java.util.ArrayList<net.minecraft.item.ItemStack>(); public net.minecraft.item.ItemStack getResult(){return result;} public String toJsonObject(){return key;} public static RecipeId of(IRecipeHandler handler,int index){return new RecipeId();} public boolean equalsIngredients(java.util.List<?> values){return ((net.minecraft.item.ItemStack)((codechicken.nei.PositionedStack)values.get(0)).items[0]).itemDamage==0;} } public String handlerName=\"gt-handler\"; private RecipeId recipeId=new RecipeId(); public Object[] ingredients,results; public static Recipe of(RecipeHandlerRef ref){return of(ref.handler,ref.recipeIndex);} public static Recipe of(IRecipeHandler h,int index){gregtech.nei.GTNEIDefaultHandler.CachedDefaultRecipe c=((gregtech.nei.GTNEIDefaultHandler)h).arecipes.get(index);Recipe r=new Recipe();r.ingredients=c.mInputs.stream().map(RecipeIngredient::of).toArray();r.results=c.mOutputs.stream().map(RecipeIngredient::of).toArray();if(afterProjection!=null)afterProjection.accept(r.ingredients);if(((net.minecraft.item.ItemStack)c.mInputs.get(0).item).stackSize!=2)r.recipeId.key=\"other\";if(onRead!=null&&index>0)onRead.run();return r;} public RecipeId getRecipeId(){return recipeId;} public static class RecipeIngredient { public Object[] items;public int activeIndex=0,amount,chance;public static RecipeIngredient of(codechicken.nei.PositionedStack p){RecipeIngredient q=new RecipeIngredient();Object[] shown=java.util.Arrays.stream(p.items).filter(s->!((net.minecraft.item.ItemStack)s).hidden).toArray();q.items=shown.length==0?p.items:shown;for(int i=0;i<q.items.length;i++)if(((net.minecraft.item.ItemStack)q.items[i]).identity.equals(((net.minecraft.item.ItemStack)p.item).identity)){q.activeIndex=i;break;}q.amount=p.amount;q.chance=p.chance;return q;} } }");
        sources.put("gregtech.nei.GTNEIDefaultHandler","public class GTNEIDefaultHandler implements codechicken.nei.recipe.ICraftingHandler { public String name; public java.util.ArrayList<CachedDefaultRecipe> arecipes=new java.util.ArrayList<CachedDefaultRecipe>(); public gregtech.api.recipe.NEIRecipeProperties neiProperties=new gregtech.api.recipe.NEIRecipeProperties(); public GTNEIDefaultHandler(){this(\"gt-handler\");} public GTNEIDefaultHandler(String name){this.name=name;} public int numRecipes(){return arecipes.size();} public java.util.List<Object> getIngredientStacks(int i){return new java.util.ArrayList<Object>(arecipes.get(i).mInputs);} public codechicken.nei.recipe.ICraftingHandler getRecipeHandler(String name,Object...arguments){if(!name.equals(\"item\"))throw new IllegalArgumentException();return this;} public static class CachedDefaultRecipe { public gregtech.api.util.GTRecipe mRecipe; public java.util.ArrayList<codechicken.nei.PositionedStack> mInputs=new java.util.ArrayList<codechicken.nei.PositionedStack>(),mOutputs=new java.util.ArrayList<codechicken.nei.PositionedStack>(); public CachedDefaultRecipe(gregtech.api.util.GTRecipe value){mRecipe=value;for(net.minecraft.item.ItemStack s:value.mInputs){if(s!=null)mInputs.add(new codechicken.nei.PositionedStack(s,s.stackSize));}for(net.minecraftforge.fluids.FluidStack f:value.mFluidInputs)mInputs.add(new codechicken.nei.PositionedStack(new net.minecraft.item.ItemStack(\"fluid-water\",1),f.amount));for(net.minecraft.item.ItemStack s:value.mOutputs){if(s!=null)mOutputs.add(new codechicken.nei.PositionedStack(s,s.stackSize));}for(net.minecraftforge.fluids.FluidStack f:value.mFluidOutputs)mOutputs.add(new codechicken.nei.PositionedStack(new net.minecraft.item.ItemStack(\"fluid-output-water\",f.amount),f.amount));} } }");
        List<String> arguments=new ArrayList<String>();Collections.addAll(arguments,"--release","8","-proc:none","-d",root.toString());
        for(Map.Entry<String,String> entry:sources.entrySet()){String name=entry.getKey();Path path=root.resolve(name.replace('.','/')+".java");Files.createDirectories(path.getParent());Files.write(path,("package "+name.substring(0,name.lastIndexOf('.'))+"; "+entry.getValue()).getBytes(StandardCharsets.UTF_8));arguments.add(path.toString());}
        JavaCompiler compiler=ToolProvider.getSystemJavaCompiler();if(compiler==null){throw new AssertionError("需要JDK编译器");}ByteArrayOutputStream errors=new ByteArrayOutputStream();int result=compiler.run(null,errors,errors,arguments.toArray(new String[arguments.size()]));if(result!=0){throw new AssertionError(new String(errors.toByteArray(),StandardCharsets.UTF_8));}return new URLClassLoader(new URL[]{root.toUri().toURL()},null);
    }
}
