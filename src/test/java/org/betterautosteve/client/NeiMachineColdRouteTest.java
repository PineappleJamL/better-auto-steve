package org.betterautosteve.client;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.List;

/** 冷引用缓存仍按已选recipeId正规解析，实际产物核验不得省略。 */
public final class NeiMachineColdRouteTest {
    private NeiMachineColdRouteTest() { }
    public static void main(String[] args)throws Exception {
        NeiGenericMachineSelectionTest.Fixture fixture=new NeiGenericMachineSelectionTest.Fixture();
        int[] calls=new int[2];NeiPlanAdapter adapter=adapter(fixture,calls);
        List<GenericMachineSelection> selected=adapter.captureMachineSelectionsFields(fixture.screen,"cold");
        if(selected.size()!=1||calls[0]!=1||calls[1]!=1||selected.get(0).outputPerRun!=2){throw new AssertionError("冷缓存必须正规解析唯一已选节点并保留真实yield");}
        NeiGenericMachineSelectionTest.Fixture invalid=new NeiGenericMachineSelectionTest.Fixture();
        invalid.actual.put("results",new Object[]{invalid.ingredient("gear",2),invalid.ingredient("bonus",1)});
        boolean refused=false;try{adapter(invalid,new int[2]).captureMachineSelectionsFields(invalid.screen,"cold-bad");}
        catch(ReflectiveOperationException expected){refused=true;}
        if(!refused){throw new AssertionError("冷解析后仍必须拒绝实际副产物，不能仅信树主结果");}
        NeiGenericMachineSelectionTest.Fixture mismatch=new NeiGenericMachineSelectionTest.Fixture();
        mismatch.actual.put("ingredients",new Object[]{mismatch.ingredient("dust",2)});
        refused=false;try{adapter(mismatch,new int[2]).captureMachineSelectionsFields(mismatch.screen,"cold-input");}
        catch(ReflectiveOperationException expected){refused=true;}
        if(!refused){throw new AssertionError("冷解析不能接受残缺实际投入");}
        System.out.println("NeiMachineColdRouteTest: 3 checks passed");
    }
    private static NeiPlanAdapter adapter(NeiGenericMachineSelectionTest.Fixture fixture,int[] calls){
        Object original=fixture.access;
        NeiPlanAdapter.Access access=(NeiPlanAdapter.Access)Proxy.newProxyInstance(NeiPlanAdapter.Access.class.getClassLoader(),new Class<?>[]{NeiPlanAdapter.Access.class},(proxy,method,args)->{
            if(method.getName().equals("materializedRecipe")){calls[0]++;return null;}
            if(method.getName().equals("resolveSelectedRecipe")){calls[1]++;if(args[0]!=fixture.recipe){throw new AssertionError("不得解析其它recipeId");}return fixture.actual;}
            try{Method target=original.getClass().getMethod(method.getName(),method.getParameterTypes());target.setAccessible(true);return target.invoke(original,args);}
            catch(InvocationTargetException error){throw error.getCause();}
        });
        return new NeiPlanAdapter(access);
    }
}
