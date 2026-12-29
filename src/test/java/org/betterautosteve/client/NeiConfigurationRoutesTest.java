package org.betterautosteve.client;

/** 日常配置按同一树原标记选择适配；失败不以第二次捕获替换原路线。 */
public final class NeiConfigurationRoutesTest {
    private NeiConfigurationRoutesTest(){ }
    @SuppressWarnings("unchecked")
    public static void main(String[] args)throws Exception {
        NeiFluidSelectionTest.Fixture fluid=new NeiFluidSelectionTest.Fixture();
        NeiPlanAdapter.RouteSelections selected=fluid.adapter.captureConfigurationRoutesFields(fluid.f.screen,"current");
        if(selected.machines.size()!=1||selected.plan.steps.get(0).node.fluidInputsMbPerRun.get("5:water:null")!=1000L||fluid.sourceChecks!=1){throw new AssertionError("日常流体入口须同一次可信源捕获");}
        NeiFluidSelectionTest.Fixture reusable=new NeiFluidSelectionTest.Fixture();
        NeiPlanAdapter.ConfigurationCapture capture=reusable.adapter.captureConfiguration(reusable.f.screen,"reuse");
        Object math=reusable.f.screen.get("math"),items=((java.util.Map<?,?>)math).get("items");
        int[] recaptures={0};
        ConfigurationClient.ResolvedConfigurationRoutes reused=ConfigurationClient.resolveConfigurationRoutes(capture,reusable.f.screen,math,items,
                capture.routes.plan,()->{recaptures[0]++;throw new AssertionError("稳定凭证不得重复捕获");});
        if(!reused.reused||recaptures[0]!=0||reusable.sourceChecks!=2){throw new AssertionError("同屏同树配置交接应复用一次已终检捕获");}
        if(capture.verifyAndConsume(reusable.f.screen,math,items)){throw new AssertionError("配置捕获凭证只能消费一次");}
        NeiFluidSelectionTest.Fixture slowCapture=new NeiFluidSelectionTest.Fixture();
        slowCapture.syntheticNanos=0;slowCapture.sourceCostNanos=720000000L;
        int[] freshChecks={0};
        slowCapture.sourceProofOverride=new NeiPlanAdapter.SourceProof(){
            @Override public void verify(){slowCapture.sourceChecks++;}
            @Override public void verifyFresh(long started,long budget,NeiPlanAdapter.FreshCheck check)throws ReflectiveOperationException {
                freshChecks[0]++;
                if(slowCapture.nanoTime()-started>budget){throw new ReflectiveOperationException("终检超过新预算");}
                check.check();verify();
            }
        };
        NeiPlanAdapter.ConfigurationCapture slowProof=slowCapture.adapter.captureConfiguration(slowCapture.f.screen,"slow-complete");
        if(freshChecks[0]!=0){throw new AssertionError("完整捕获不得使用容器交接终检的时间预算");}
        Object slowMath=slowCapture.f.screen.get("math"),slowItems=((java.util.Map<?,?>)slowMath).get("items");
        if(!slowProof.verifyAndConsume(slowCapture.f.screen,slowMath,slowItems)||freshChecks[0]!=1){
            throw new AssertionError("慢完整捕获之后须使用新预算复核来源");
        }
        if(!ConfigurationClient.sameEntrySource(reusable.f.screen,"scope-a",reusable.f.screen,"scope-a")
                ||ConfigurationClient.sameEntrySource(reusable.f.screen,"scope-a",reusable.f.screen,"scope-b")
                ||ConfigurationClient.sameEntrySource(reusable.f.screen,"scope-a",new Object(),"scope-a")){
            throw new AssertionError("相同原生书签组仍须匹配冻结scope");
        }
        NeiFluidSelectionTest.Fixture changedTree=new NeiFluidSelectionTest.Fixture();
        NeiPlanAdapter.ConfigurationCapture changedCapture=changedTree.adapter.captureConfiguration(changedTree.f.screen,"changed-tree");
        Object changedMath=changedTree.f.screen.get("math"),changedItems=((java.util.Map<?,?>)changedMath).get("items");
        changedTree.f.leafB.put("isFluidDisplay",false);
        if(changedCapture.verifyAndConsume(changedTree.f.screen,changedMath,changedItems)){throw new AssertionError("树字段变化必须废弃复用凭证");}
        NeiFluidSelectionTest.Fixture replacedMath=new NeiFluidSelectionTest.Fixture();
        NeiPlanAdapter.ConfigurationCapture replacedMathCapture=replacedMath.adapter.captureConfiguration(replacedMath.f.screen,"replaced-math");
        Object oldMath=replacedMath.f.screen.get("math"),oldItems=((java.util.Map<?,?>)oldMath).get("items");
        Object newMath=new java.util.LinkedHashMap<Object,Object>((java.util.Map<?,?>)oldMath);
        if(replacedMathCapture.verifyAndConsume(replacedMath.f.screen,newMath,oldItems)){throw new AssertionError("math对象替换必须废弃复用凭证");}
        NeiFluidSelectionTest.Fixture replacedItems=new NeiFluidSelectionTest.Fixture();
        NeiPlanAdapter.ConfigurationCapture replacedItemsCapture=replacedItems.adapter.captureConfiguration(replacedItems.f.screen,"replaced-items");
        Object itemsMath=replacedItems.f.screen.get("math"),originalItems=((java.util.Map<?,?>)itemsMath).get("items");
        Object anotherItems=new java.util.ArrayList<Object>((java.util.List<?>)originalItems);
        if(replacedItemsCapture.verifyAndConsume(replacedItems.f.screen,itemsMath,anotherItems)){throw new AssertionError("items对象替换必须废弃复用凭证");}
        NeiFluidSelectionTest.Fixture replacedMathThroughEntry=new NeiFluidSelectionTest.Fixture();
        NeiPlanAdapter.ConfigurationCapture replacedMathEntryCapture=replacedMathThroughEntry.adapter.captureConfiguration(replacedMathThroughEntry.f.screen,"replaced-math-entry");
        Object replacedMathValue=replacedMathThroughEntry.f.screen.get("math");
        Object replacedMathItems=((java.util.Map<?,?>)replacedMathValue).get("items");
        Object replacementMath=new java.util.LinkedHashMap<Object,Object>((java.util.Map<?,?>)replacedMathValue);
        replacedMathThroughEntry.f.screen.put("math",replacementMath);
        assertRecaptured(replacedMathEntryCapture,replacedMathThroughEntry,replacementMath,replacedMathItems,
                "math对象替换后必须完整重捕获");
        NeiFluidSelectionTest.Fixture replacedItemsThroughEntry=new NeiFluidSelectionTest.Fixture();
        NeiPlanAdapter.ConfigurationCapture replacedItemsEntryCapture=replacedItemsThroughEntry.adapter.captureConfiguration(replacedItemsThroughEntry.f.screen,"replaced-items-entry");
        Object replacedItemsMath=replacedItemsThroughEntry.f.screen.get("math");
        Object replacedItemsOriginal=((java.util.Map<?,?>)replacedItemsMath).get("items");
        Object replacedItemsValue=new java.util.ArrayList<Object>((java.util.List<?>)replacedItemsOriginal);
        ((java.util.Map<Object,Object>)replacedItemsMath).put("items",replacedItemsValue);
        assertRecaptured(replacedItemsEntryCapture,replacedItemsThroughEntry,replacedItemsMath,replacedItemsValue,
                "items对象替换后必须完整重捕获");
        NeiFluidSelectionTest.Fixture reorderedItems=new NeiFluidSelectionTest.Fixture();
        NeiPlanAdapter.ConfigurationCapture reorderedCapture=reorderedItems.adapter.captureConfiguration(reorderedItems.f.screen,"reordered-items");
        Object reorderedMath=reorderedItems.f.screen.get("math");
        @SuppressWarnings("unchecked") java.util.List<Object> ordered=(java.util.List<Object>)(java.util.List<?>)((java.util.Map<?,?>)reorderedMath).get("items");
        java.util.Collections.swap(ordered,0,1);
        if(reorderedCapture.verifyAndConsume(reorderedItems.f.screen,reorderedMath,ordered)){throw new AssertionError("NEI树候选顺序变化必须废弃复用凭证");}
        NeiFluidSelectionTest.Fixture reorderedEntry=new NeiFluidSelectionTest.Fixture();
        NeiPlanAdapter.ConfigurationCapture reorderedEntryCapture=reorderedEntry.adapter.captureConfiguration(reorderedEntry.f.screen,"reordered-entry");
        Object reorderedEntryMath=reorderedEntry.f.screen.get("math");
        @SuppressWarnings("unchecked") java.util.List<Object> reorderedEntryItems=(java.util.List<Object>)((java.util.Map<?,?>)reorderedEntryMath).get("items");
        java.util.Collections.swap(reorderedEntryItems,0,1);
        int[] reorderedRecaptures={0};
        try{ConfigurationClient.resolveConfigurationRoutes(reorderedEntryCapture,reorderedEntry.f.screen,reorderedEntryMath,reorderedEntryItems,
                    reorderedEntryCapture.routes.plan,()->{reorderedRecaptures[0]++;return reorderedEntry.adapter.captureConfiguration(reorderedEntry.f.screen,"reordered-recapture").routes;});
            throw new AssertionError("树节点顺序改变原路线后必须拒绝打开配置");}
        catch(IllegalStateException expected){
            if(reorderedRecaptures[0]!=1){throw new AssertionError("树节点顺序变化后必须完整重捕获一次再比较路线");}
        }
        NeiFluidSelectionTest.Fixture changedSource=new NeiFluidSelectionTest.Fixture();
        NeiPlanAdapter.ConfigurationCapture changedSourceCapture=changedSource.adapter.captureConfiguration(changedSource.f.screen,"changed-source");
        Object sourceMath=changedSource.f.screen.get("math"),sourceItems=((java.util.Map<?,?>)sourceMath).get("items");
        changedSource.sourceValid=false;
        if(changedSourceCapture.verifyAndConsume(changedSource.f.screen,sourceMath,sourceItems)){throw new AssertionError("来源证明变化必须废弃复用凭证");}
        NeiFluidSelectionTest.Fixture expired=new NeiFluidSelectionTest.Fixture();expired.syntheticNanos=0;
        NeiPlanAdapter.ConfigurationCapture expiredCapture=expired.adapter.captureConfiguration(expired.f.screen,"expired-proof");
        Object expiredMath=expired.f.screen.get("math"),expiredItems=((java.util.Map<?,?>)expiredMath).get("items");
        expired.sourceLate=()->expired.syntheticNanos+=120000001L;
        if(expiredCapture.verifyAndConsume(expired.f.screen,expiredMath,expiredItems)){throw new AssertionError("来源终检超预算必须废弃复用凭证");}
        NeiFluidSelectionTest.Fixture expiredThroughEntry=new NeiFluidSelectionTest.Fixture();expiredThroughEntry.syntheticNanos=0;
        NeiPlanAdapter.ConfigurationCapture expiredEntryCapture=expiredThroughEntry.adapter.captureConfiguration(expiredThroughEntry.f.screen,"expired-entry");
        Object expiredEntryMath=expiredThroughEntry.f.screen.get("math"),expiredEntryItems=((java.util.Map<?,?>)expiredEntryMath).get("items");
        expiredThroughEntry.sourceLate=()->{expiredThroughEntry.syntheticNanos+=120000001L;expiredThroughEntry.sourceLate=null;};
        assertRecaptured(expiredEntryCapture,expiredThroughEntry,expiredEntryMath,expiredEntryItems,
                "来源终检超预算后必须完整重捕获");
        NeiFluidSelectionTest.Fixture invalidSourceEntry=new NeiFluidSelectionTest.Fixture();
        NeiPlanAdapter.ConfigurationCapture invalidSourceCapture=invalidSourceEntry.adapter.captureConfiguration(invalidSourceEntry.f.screen,"invalid-source-entry");
        Object invalidSourceMath=invalidSourceEntry.f.screen.get("math"),invalidSourceItems=((java.util.Map<?,?>)invalidSourceMath).get("items");
        invalidSourceEntry.sourceValid=false;
        int[] invalidSourceRecaptures={0};
        try{ConfigurationClient.resolveConfigurationRoutes(invalidSourceCapture,invalidSourceEntry.f.screen,invalidSourceMath,invalidSourceItems,
                    invalidSourceCapture.routes.plan,()->{invalidSourceRecaptures[0]++;return invalidSourceEntry.adapter.captureConfiguration(invalidSourceEntry.f.screen,"invalid-source-recapture").routes;});
            throw new AssertionError("原配方来源失效后重捕获失败必须拒绝打开配置");}
        catch(ReflectiveOperationException expected){
            if(invalidSourceRecaptures[0]!=1){throw new AssertionError("原配方来源失效时必须只尝试一次完整重捕获");}
        }
        NeiFluidSelectionTest.Fixture changedScreen=new NeiFluidSelectionTest.Fixture();
        NeiPlanAdapter.ConfigurationCapture changedScreenCapture=changedScreen.adapter.captureConfiguration(changedScreen.f.screen,"changed-screen");
        Object screenMath=changedScreen.f.screen.get("math"),screenItems=((java.util.Map<?,?>)screenMath).get("items");
        int[] fallbackCaptures={0};
        NeiFluidSelectionTest.Fixture fallbackTree=new NeiFluidSelectionTest.Fixture();
        NeiPlanAdapter.RouteSelections fallbackRoutes=fallbackTree.adapter.captureConfiguration(fallbackTree.f.screen,"fallback").routes;
        ConfigurationClient.ResolvedConfigurationRoutes fallback=ConfigurationClient.resolveConfigurationRoutes(changedScreenCapture,new Object(),screenMath,
                screenItems,changedScreenCapture.routes.plan,()->{fallbackCaptures[0]++;return fallbackRoutes;});
        if(fallback.reused||fallbackCaptures[0]!=1||!changedScreenCapture.routes.plan.sameTreeAndScope(fallback.routes.plan)){
            throw new AssertionError("屏幕身份变化后须完整重捕获并比较原路线");
        }
        NeiFluidSelectionTest.Fixture mismatchFixture=new NeiFluidSelectionTest.Fixture();
        NeiPlanAdapter.ConfigurationCapture mismatchCapture=mismatchFixture.adapter.captureConfiguration(mismatchFixture.f.screen,"mismatch");
        NeiGenericMachineSelectionTest.Fixture differentTree=new NeiGenericMachineSelectionTest.Fixture();
        NeiPlanAdapter.RouteSelections mismatchRoutes=differentTree.adapter.captureConfigurationRoutesFields(differentTree.screen,"different-tree");
        try{ConfigurationClient.resolveConfigurationRoutes(mismatchCapture,new Object(),mismatchFixture.f.screen.get("math"),
                    ((java.util.Map<?,?>)mismatchFixture.f.screen.get("math")).get("items"),mismatchCapture.routes.plan,()->mismatchRoutes);
            throw new AssertionError("完整重捕获路线不同必须拒绝");
        }catch(IllegalStateException expected){/* 原配置入口要求确认路线与原捕获一致。 */}
        NeiGenericMachineSelectionTest.Fixture itemFixture=new NeiGenericMachineSelectionTest.Fixture();
        if(itemFixture.adapter.captureConfigurationRoutesFields(itemFixture.screen,"items").machines.size()!=1){throw new AssertionError("旧通用物品入口不因无GT源适配收窄");}
        NeiFluidSelectionTest.Fixture unknown=new NeiFluidSelectionTest.Fixture();unknown.sourceKnown=false;
        try{unknown.adapter.captureConfigurationRoutesFields(unknown.f.screen,"unknown");throw new AssertionError("来源未知不得降级旧物品模式");}
        catch(ReflectiveOperationException expected){/* 整份捕获拒绝。 */}
        NeiFluidSelectionTest.Fixture late=new NeiFluidSelectionTest.Fixture();late.late=()->late.f.leafB.put("isFluidDisplay",false);
        try{late.adapter.captureConfigurationRoutesFields(late.f.screen,"late");throw new AssertionError("分类原标记晚变不得触发另一次成功捕获");}
        catch(ReflectiveOperationException expected){/* 不重试另一模式。 */}
        NeiFluidSelectionTest.Fixture delayed=new NeiFluidSelectionTest.Fixture();
        delayed.syntheticNanos=0;delayed.classificationReadDelayMillis=25;delayed.materializedRecipeDelayMillis=100;
        if(delayed.adapter.captureConfigurationRoutesFields(delayed.f.screen,"delayed-budget").machines.size()!=1){throw new AssertionError("分类与正式捕获须各自使用独立合作预算");}
        NeiFluidSelectionTest.Fixture finalSource=new NeiFluidSelectionTest.Fixture();
        finalSource.sourceLate=()->finalSource.f.leafB.put("isFluidDisplay",false);
        try{finalSource.adapter.captureConfigurationRoutesFields(finalSource.f.screen,"final-source");throw new AssertionError("来源最后终检改变分类标记也须拒绝");}
        catch(ReflectiveOperationException expected){/* 末次来源回调之后仍核对分类原标记。 */}
        Class<?> stateType=Class.forName(NeiPlanAdapter.class.getName()+"$State");
        java.lang.reflect.Constructor<?> constructor=stateType.getDeclaredConstructor(NeiPlanAdapter.Access.class,boolean.class,boolean.class);constructor.setAccessible(true);
        java.lang.reflect.Method check=stateType.getDeclaredMethod("check");check.setAccessible(true);
        NeiFluidSelectionTest.Fixture legacy=new NeiFluidSelectionTest.Fixture();legacy.syntheticNanos=0;
        Object legacyState=constructor.newInstance(legacy,true,false);legacy.syntheticNanos=50000001L;
        // 累计墙钟仅诊断；原标记晚变的拒绝由上面的真实捕获反例继续保护。
        check.invoke(legacyState);
        System.out.println("NeiConfigurationRoutesTest: 28 checks passed");
    }

    private static void assertRecaptured(NeiPlanAdapter.ConfigurationCapture capture,NeiFluidSelectionTest.Fixture fixture,
            Object math,Object items,String message)throws Exception {
        int[] recaptures={0};
        ConfigurationClient.ResolvedConfigurationRoutes resolved=ConfigurationClient.resolveConfigurationRoutes(capture,fixture.f.screen,math,items,
                capture.routes.plan,()->{recaptures[0]++;return fixture.adapter.captureConfiguration(fixture.f.screen,"recaptured").routes;});
        if(resolved.reused||recaptures[0]!=1||!capture.routes.plan.sameTreeAndScope(resolved.routes.plan)){
            throw new AssertionError(message+"; reused="+resolved.reused+", captures="+recaptures[0]);
        }
    }
}
