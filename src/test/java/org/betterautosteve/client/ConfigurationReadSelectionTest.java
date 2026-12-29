package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class ConfigurationReadSelectionTest {
    private static int checks;
    public static void main(String[] args){
        String player="00000000-0000-0000-0000-000000000001";
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"recipe","output",5,1,Collections.singletonMap("input",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Arrays.asList(node),Arrays.asList(0));
        StationBindings bindings=StationBindings.empty(plan,"world","episode",player,0);
        ConfigurationDraft.Marker at=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,5);
        Map<String,Object> state=new LinkedHashMap<String,Object>();state.put("worldKey","world");state.put("episode","episode");state.put("playerUuid",player);state.put("dimension",0);
        ConfigurationRead.Request request=new ConfigurationRead.Request("lease","world","episode",player,"snapshot",0,1,4,2,0,false);
        check(ConfigurationClient.matchingRead(request,request,bindings,at,"lease",state,false),"同租约/请求/快照/修订/位置匹配");
        ConfigurationRead.Request other=new ConfigurationRead.Request("lease","world","episode",player,"snapshot",0,1,4,2,0,false);
        check(!ConfigurationClient.matchingRead(other,request,bindings,at,"lease",state,false),"相同参数的旧请求不能覆盖新请求");
        check(!ConfigurationClient.matchingRead(request,request,bindings,at,"new-lease",state,false),"跨租约不接收");
        check(!ConfigurationClient.matchingRead(request,request,bindings.clear(),at,"lease",state,false),"编辑修订变化不接收");
        check(!ConfigurationClient.matchingRead(request,request,bindings,new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,2,4,2,5),"lease",state,false),"标记切换不接收");
        check(!ConfigurationClient.matchingRead(request,request,bindings,at,"lease",state,true),"工作台与箱观察不互换");
        ConfigurationRead.Request furnace=new ConfigurationRead.Request("lease","world","episode",player,"snapshot",0,1,4,2,0,ConfigurationRead.Kind.FURNACE);
        check(!ConfigurationClient.matchingRead(furnace,furnace,bindings,at,"lease",state,false),"炉不能因workbench=false被旧箱页面接受");
        check(!ConfigurationClient.matchingRead(furnace,furnace,bindings,at,"lease",state,true),"炉也不能成为工作台认证");
        state.put("episode","later");check(!ConfigurationClient.matchingRead(request,request,bindings,at,"lease",state,false),"跨世界代次不接收");
        state.put("episode","episode");state.put("dimension",1);check(!ConfigurationClient.matchingRead(request,request,bindings,at,"lease",state,false),"跨维度不接收");
        System.out.println("ConfigurationReadSelectionTest: "+checks+" checks");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
