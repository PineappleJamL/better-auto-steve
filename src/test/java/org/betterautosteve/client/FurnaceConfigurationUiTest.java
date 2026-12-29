package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.Map;

/** 产品节点范围必须识别独立炉绑定；不创建原生对象或写测试世界。 */
public final class FurnaceConfigurationUiTest {
    private static int checks;
    private FurnaceConfigurationUiTest() {}
    public static void main(String[] args) {
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}","cooked",1,1,
                Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(node),Collections.singletonList(0));
        StationBindings bindings=StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0);
        TaskConfiguration.Endpoint furnace=TaskConfiguration.Endpoint.block("world",0,1,4,3,"minecraft-furnace",1,0,-1);
        bindings=bindings.putFurnace(FurnaceSelection.fromCapturedPlan(plan),furnace);
        check(furnace.equals(ConfigurationClient.scopedEndpoint(bindings,0,2)),"炉节点第三用途必须回显自身整炉，不能当未配置工作台");
        check(ConfigurationClient.scopedEndpoint(bindings,0,0)==null,"炉不能冒充来源");
        check(ConfigurationClient.scopedEndpoint(bindings,0,1)==null,"炉不能冒充去向");
        check(ConfigurationClient.canSaveBindings(bindings),"仅炉绑定也可保存");
        Set<Integer> slots=new LinkedHashSet<Integer>();
        check(!ConfigurationClient.furnaceSlotsReady(slots),"新炉从未选中开始");
        ConfigurationClient.toggleFurnaceSlot(slots,1);
        check(slots.isEmpty(),"燃料点击不得选择");
        ConfigurationClient.toggleFurnaceSlot(slots,0);
        check(!ConfigurationClient.furnaceSlotsReady(slots),"只有输入不能确认");
        ConfigurationClient.toggleFurnaceSlot(slots,2);
        check(ConfigurationClient.furnaceSlotsReady(slots),"明确选择同炉0和2才可确认");
        slots.add(1);check(!ConfigurationClient.furnaceSlotsReady(slots),"夹带燃料拒绝");slots.remove(1);
        for(int invalid:new int[]{-1,3,26,27}){ConfigurationClient.toggleFurnaceSlot(slots,invalid);}
        check(ConfigurationClient.furnaceSlotsReady(slots),"无效箱槽不能进入炉选择");
        ConfigurationClient.toggleFurnaceSlot(slots,0);
        check(!ConfigurationClient.furnaceSlotsReady(slots)&&slots.contains(2),"取消输入保留产物但禁确认");
        Map<String,Object> state=new LinkedHashMap<String,Object>();state.put("worldKey","world");state.put("episode","episode");
        state.put("playerUuid",bindings.playerUuid);state.put("dimension",0);
        ConfigurationDraft.Marker at=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,3,5);
        ConfigurationRead.Request read=new ConfigurationRead.Request("lease","world","episode",bindings.playerUuid,"snapshot",0,1,4,3,bindings.revision,ConfigurationRead.Kind.FURNACE);
        check(ConfigurationClient.matchingRead(read,read,bindings,at,"lease",state,ConfigurationRead.Kind.FURNACE),"炉页明确接受整炉请求");
        for(ConfigurationRead.Kind wrong:new ConfigurationRead.Kind[]{ConfigurationRead.Kind.CHEST,ConfigurationRead.Kind.WORKBENCH}){
            check(!ConfigurationClient.matchingRead(read,read,bindings,at,"lease",state,wrong),"炉结果不跨类型");
        }
        ConfigurationRead.Request late=new ConfigurationRead.Request("lease","world","episode",bindings.playerUuid,"snapshot",0,1,4,3,bindings.revision,ConfigurationRead.Kind.FURNACE);
        check(!ConfigurationClient.matchingRead(late,read,bindings,at,"lease",state,ConfigurationRead.Kind.FURNACE),"二次确认不接受首次读结果");
        check(!ConfigurationClient.matchingRead(read,read,bindings.clear(),at,"lease",state,ConfigurationRead.Kind.FURNACE),"旧修订不可确认");
        check(!ConfigurationClient.matchingRead(read,read,bindings,at,"other",state,ConfigurationRead.Kind.FURNACE),"旧租约不可确认");
        check(!ConfigurationClient.matchingRead(read,read,bindings,new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,2,4,3,5),"lease",state,ConfigurationRead.Kind.FURNACE),"不同炉不可确认");
        state.put("episode","new");check(!ConfigurationClient.matchingRead(read,read,bindings,at,"lease",state,ConfigurationRead.Kind.FURNACE),"跨代次拒绝");
        System.out.println("FurnaceConfigurationUiTest: "+checks+" checks passed");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
