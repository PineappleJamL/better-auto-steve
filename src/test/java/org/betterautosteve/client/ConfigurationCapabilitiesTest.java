package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.inventory.FurnaceReader;
import java.util.Collections;

/** 识别只消费正规接口成功事实；失败不是可用能力。 */
public final class ConfigurationCapabilitiesTest {
    public static void main(String[] args)throws Exception {
        ConfigurationRead.Request request=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001","snapshot",0,1,4,2,0,ConfigurationRead.Kind.CAPABILITIES,3);
        ConfigurationRead.Result result=ConfigurationRead.capture(request,new ConfigurationRead.Access(){
            public java.util.List<NearbyInventoryAdapter.Observation> chest(Endpoint endpoint){throw new AssertionError("no legacy chest scan");}
            public FurnaceReader.Observation furnace(Endpoint endpoint){throw new AssertionError("no machine state");}
            public void workbench(Endpoint endpoint){throw new IllegalStateException("不是工作台");}
            public ConfigurationRead.InventoryLayout inventory(Endpoint endpoint){throw new IllegalStateException("权限未确认");}
            public org.betterautosteve.inventory.GenericFluidPort.Observation fluid(org.betterautosteve.inventory.GenericFluidPort.Address address){throw new IllegalStateException("流体接口不可用");}
        });
        if(!result.capabilities.isEmpty()){throw new AssertionError("失败不能发布可用能力");}
        if(!result.capabilityReasons.get("inventory").contains("权限未确认")){throw new AssertionError("保留实际失败原因");}
        if(!result.slots.equals(Collections.emptyList())||!result.inventorySlots.isEmpty()){throw new AssertionError("能力识别不泄露库存供执行");}
        try{result.capabilities.add("inventory");throw new AssertionError("mutable");}catch(UnsupportedOperationException expected){ }
        try{new ConfigurationRead.Result(request,"",Collections.<NearbyInventoryAdapter.Observation>emptyList(),false);throw new AssertionError("伪空能力成功");}catch(IllegalArgumentException expected){ }
        ConfigurationRead.Request wrong=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001","snapshot",0,1,4,2,0,ConfigurationRead.Kind.INVENTORY,3);
        try{ConfigurationRead.Result.capabilities(wrong,Collections.singletonList("inventory"),Collections.<String,String>emptyMap());throw new AssertionError("错误类型");}catch(IllegalArgumentException expected){ }
        try{ConfigurationRead.Result.capabilities(request,Collections.singletonList("inventory"),Collections.singletonMap("inventory","拒绝"));throw new AssertionError("失败冒充成功");}catch(IllegalArgumentException expected){ }
        ConfigurationRead.Result workbench=ConfigurationRead.capture(request,new ConfigurationRead.Access(){
            public java.util.List<NearbyInventoryAdapter.Observation> chest(Endpoint endpoint){throw new AssertionError("no chest");}
            public FurnaceReader.Observation furnace(Endpoint endpoint){throw new AssertionError("no state");}
            public void workbench(Endpoint endpoint){if(endpoint.side!=-1||endpoint.x!=1){throw new AssertionError("工作台正规位置");}}
        });
        if(!workbench.capabilities.equals(Collections.singletonList("workbench"))){throw new AssertionError("仅正规成功能力可展示，不推断物品或流体支持");}
        if(!ConfigurationClient.capabilitiesNotice(result).contains("权限未确认")||!ConfigurationClient.capabilitiesNotice(result).contains("重新检查")){throw new AssertionError("实际权限原因及原处修复路径");}
        org.betterautosteve.plan.ExecutionPlan.Node node=new org.betterautosteve.plan.ExecutionPlan.Node(0,"recipe","output",1,1,Collections.singletonMap("input",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        org.betterautosteve.plan.ExecutionPlan plan=org.betterautosteve.plan.ExecutionPlan.compile("snapshot",Collections.singletonList(node),Collections.singletonList(0));
        StationBindings bindings=StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0);
        ConfigurationDraft.Marker marker=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,3);
        java.util.Map<String,Object> state=new java.util.LinkedHashMap<String,Object>();state.put("worldKey","world");state.put("episode","episode");state.put("playerUuid",bindings.playerUuid);state.put("dimension",0);
        if(!ConfigurationClient.matchingRead(request,request,bindings,marker,"token",state,ConfigurationRead.Kind.CAPABILITIES)){throw new AssertionError("当前能力响应");}
        ConfigurationDraft.Marker changed=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,4);
        if(ConfigurationClient.matchingRead(request,request,bindings,changed,"token",state,ConfigurationRead.Kind.CAPABILITIES)){throw new AssertionError("改面不能复用能力响应");}
        state.put("episode","new");
        if(ConfigurationClient.matchingRead(request,request,bindings,marker,"token",state,ConfigurationRead.Kind.CAPABILITIES)){throw new AssertionError("过期代次不得复用能力");}
        System.out.println("ConfigurationCapabilitiesTest: 12 checks passed");
    }
}
