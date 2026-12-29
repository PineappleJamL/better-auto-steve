package org.betterautosteve.client;

/** 当前树显示不等于原配方来源；最终显示回调以后仍须被动复核来源。 */
public final class NeiFluidSourceGateTest {
    private static int checks;
    private NeiFluidSourceGateTest(){ }
    public static void main(String[] args)throws Exception {
        NeiFluidSelectionTest.Fixture unknown=new NeiFluidSelectionTest.Fixture();
        unknown.sourceKnown=false;
        reject(unknown,"没有原配方证据时，正规流体显示仍须拒绝");
        NeiFluidSelectionTest.Fixture good=new NeiFluidSelectionTest.Fixture();
        check(good.capture().size()==1&&good.sourceChecks==1,"同一次捕获的原配方证据须最终核对一次");
        NeiFluidSelectionTest.Fixture stale=new NeiFluidSelectionTest.Fixture();
        stale.sourceValid=false;
        reject(stale,"已失效的来源不能生成计划");
        NeiFluidSelectionTest.Fixture late=new NeiFluidSelectionTest.Fixture();
        late.late=()->late.sourceValid=false;
        reject(late,"最后显示回调更改较早source必须使整份计划作废");
        unknown.sourceKnown=true;
        check(unknown.capture().size()==1,"恢复须重新取得当前来源，不能继承旧次拒绝或许可");
        NeiGenericMachineSelectionTest.Fixture hidden=new NeiGenericMachineSelectionTest.Fixture();
        try{
            hidden.adapter.captureFluidMachineSelectionsFields(hidden.screen,"hidden-source");
            throw new AssertionError("显式流体树的无显示流体节点仍须核源，不能隐藏源流体投入或输出");
        }catch(ReflectiveOperationException expected){checks++;}
        System.out.println("NeiFluidSourceGateTest: "+checks+" checks passed");
    }
    private static void reject(NeiFluidSelectionTest.Fixture fixture,String reason)throws Exception {
        try{fixture.capture();throw new AssertionError(reason);}
        catch(ReflectiveOperationException expected){checks++;}
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
