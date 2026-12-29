package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 原生已保存输入输出配置进入物流，不把配方过程或实际0当作拒收旧输出的理由。 */
public final class StationLogisticsEntryTest {
    private static int checks;
    private StationLogisticsEntryTest() { }
    public static void main(String[] args)throws Exception {
        Method configuration,inputs;
        try {configuration=StationBindings.class.getMethod("logisticsConfiguration");inputs=StationBindings.class.getMethod("logisticsInputs");}
        catch(NoSuchMethodException missing){throw new AssertionError("缺少已保存配置的库存物流展开入口",missing);}
        for(int actual:new int[]{0,1,2}) {
            StationBindings bindings=bindings(actual,true);
            TaskConfiguration expanded=(TaskConfiguration)call(configuration,bindings);
            List<?> selected=(List<?>)call(inputs,bindings);
            check(selected.size()==1&&((MachineInputConfiguration)selected.get(0)).actualQuantity(0)==actual,"实际0/1/2完整传入，不按树改回1");
            check(expanded.bindingsFor(0,TaskConfiguration.Role.BACKPACK).size()==36,"完整背包配置保持");
            check(expanded.bindingsFor(0,TaskConfiguration.Role.INPUT).get(0).side==1&&expanded.bindingsFor(0,TaskConfiguration.Role.OUTPUT).get(0).slot==2,"输入输出槽与侧面明确");
            check(TaskControlClient.startReason(bindings,state(bindings),true).isEmpty(),"完整配置可进入物流扫描，实际0仍能收旧输出");
            Map<String,Object> expected=new LinkedHashMap<String,Object>();expected.put("source","ACTIVE");expected.put("phase","READY");expected.put("sessionState","READY");expected.put("bindingRevision",bindings.revision);
            Map<String,Object> state=state(bindings);state.put("taskRecovery",expected);
            check(TaskControlClient.continuationReason(bindings,state,expected,true).isEmpty(),"同身份可继续物流，不要求加工状态模型");
        }
        StationBindings incomplete=bindings(1,false);
        check(!TaskControlClient.startReason(incomplete,state(incomplete),true).isEmpty(),"未配置去向仍拒，不能只删机器关闭提示");
        try{call(configuration,incomplete);throw new AssertionError("缺去向被展开");}catch(IllegalArgumentException expected){checks++;}
        StationBindings full=bindings(1,true);Map<String,Object> wrong=state(full);wrong.put("episode","changed");
        check(!TaskControlClient.startReason(full,wrong,true).isEmpty(),"代次变更仍拒");
        System.out.println("StationLogisticsEntryTest: "+checks+" checks passed");
    }
    private static Object call(Method method,Object target)throws Exception {
        try{return method.invoke(target);}catch(InvocationTargetException error){Throwable cause=error.getCause();if(cause instanceof Exception){throw (Exception)cause;}throw error;}
    }
    static StationBindings bindings(int actual,boolean deposit) {
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,
                "{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}","cooked",1,1,
                Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
        FurnaceSelection selected=FurnaceSelection.fromCapturedPlan(plan);
        StationBindings bindings=StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0)
                .putFurnaceConfiguration(selected,TaskConfiguration.Endpoint.block("world",0,1,4,3,"minecraft-furnace",1,0,-1),
                        MachineInputConfiguration.empty(plan,0).assign(0,"raw").quantity(0,actual),Collections.singleton(2));
        ConfigurationDraft.Marker chest=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,2,4,3,1);
        bindings=bindings.replaceSlots(0,TaskConfiguration.Role.SOURCE,chest,Collections.singletonList(0));
        return deposit?bindings.replaceSlots(0,TaskConfiguration.Role.DEPOSIT,chest,Collections.singletonList(1)):bindings;
    }
    private static Map<String,Object> state(StationBindings bindings) {
        Map<String,Object> state=new LinkedHashMap<String,Object>();state.put("hostState","READY");state.put("configurationToken",null);state.put("savedTaskPresent",false);
        state.put("worldKey","world");state.put("episode","episode");state.put("playerUuid",bindings.playerUuid);state.put("dimension",0);
        Map<String,Object> runtime=new LinkedHashMap<String,Object>();runtime.put("taskId",null);state.put("runtime",runtime);return state;
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
