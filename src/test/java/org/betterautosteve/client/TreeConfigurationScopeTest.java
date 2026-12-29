package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import java.util.Arrays;
import java.util.Collections;

public final class TreeConfigurationScopeTest {
    private static int checks;
    public static void main(String[] args){
        ExecutionPlan.Node a=new ExecutionPlan.Node(0,"a","output",1,1,Collections.singletonMap("input",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan.Node b=new ExecutionPlan.Node(1,"b","output",1,1,Collections.singletonMap("input",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Arrays.asList(a,b),Arrays.asList(0,1));
        StationBindings bindings=StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0);
        ConfigurationDraft.Marker x=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,0);
        ConfigurationDraft.Marker y=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,2,4,2,0);
        bindings=bindings.replaceSlots(0,TaskConfiguration.Role.SOURCE,x,Collections.singletonList(0));
        bindings=bindings.replaceSlots(1,TaskConfiguration.Role.SOURCE,y,Collections.singletonList(0));
        check(!ConfigurationClient.canSaveBindings(null),"未导入不能保存");
        check(!ConfigurationClient.canSaveBindings(StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0)),"未编辑空计划不产生保存");
        check(ConfigurationClient.canSaveBindings(bindings),"真实绑定支持保存");
        StationBindings removed=bindings.replaceSlots(0,TaskConfiguration.Role.SOURCE,x,Collections.<Integer>emptyList())
                .replaceSlots(1,TaskConfiguration.Role.SOURCE,y,Collections.<Integer>emptyList());
        check(removed.bindings.isEmpty()&&ConfigurationClient.canSaveBindings(removed),"删除最后范围后必须允许保存空配置，否则恢复会复活已删除绑定");
        check(ConfigurationClient.scopedEndpoint(bindings,0,0).x==1,"切回A只回显A来源X，不沿用B来源Y");
        check(ConfigurationClient.scopedEndpoint(bindings,1,0).x==2,"相同产物不同节点保持独立位置");
        check(ConfigurationClient.scopedEndpoint(bindings,0,1)==null,"未配置去向不沿用来源候选");
        check(ConfigurationClient.scopedEndpoint(bindings,0,2)==null,"未配置工作台不冒用箱子");
        ExecutionPlan changed=ExecutionPlan.compile("other",Arrays.asList(a,b),Arrays.asList(0,1));
        check(ConfigurationClient.matchingTreePlan(plan,plan),"同源冻结计划匹配");
        ExecutionPlan rebuilt=ExecutionPlan.compile("snapshot",Arrays.asList(a,b),Arrays.asList(0,1));
        check(ConfigurationClient.matchingTreePlan(plan,rebuilt),"原生重建等价树只需重新绑定对象，不退出配置");
        check(!ConfigurationClient.matchingTreePlan(plan,changed),"不同快照不复用树选择");
        ExecutionPlan.Node changedA=new ExecutionPlan.Node(0,"a","output",2,1,Collections.singletonMap("input",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        check(!ConfigurationClient.matchingTreePlan(plan,ExecutionPlan.compile("snapshot",Arrays.asList(changedA,b),Arrays.asList(0,1))),"原树数量原地变化拒绝绑定");
        System.out.println("TreeConfigurationScopeTest: "+checks+" checks");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
