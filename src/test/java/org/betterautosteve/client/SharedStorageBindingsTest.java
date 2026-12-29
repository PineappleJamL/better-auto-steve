package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.util.Arrays;
import java.util.Collections;

public final class SharedStorageBindingsTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private SharedStorageBindingsTest() {}
    public static void main(String[] args)throws Exception {
        ExecutionPlan.Node first=node(0,Collections.<Integer>emptyList());
        ExecutionPlan.Node second=node(1,Collections.singletonList(0));
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Arrays.asList(first,second),Collections.singletonList(1));
        StationBindings empty=StationBindings.empty(plan,"world","episode",PLAYER,0);
        StationBindings legacy=empty.replaceSlots(0,Role.SOURCE,marker(1),Collections.singletonList(3));
        check(legacy.storageContainers.isEmpty()&&legacy.bindings.size()==1,"旧来源槽不静默扩成整箱");
        StationBindings pool=legacy.addStorageContainer(marker(1));
        check(pool.storageContainers.size()==1&&pool.bindings.isEmpty(),"显式选箱才替换旧来源槽，成为计划共享池");
        for(ExecutionPlan.Step step:plan.steps){
            pool=pool.replaceSlots(step.node.id,Role.DEPOSIT,marker(1),Collections.singletonList(26))
                    .putWorkbench(WorkbenchSelection.select(step.node,Collections.nCopies(9,"original"),
                            Collections.singletonList(new WorkbenchSelection.Material("iron",Collections.singletonList("original"),"original"))),
                            Endpoint.block("world",0,2+step.node.id,4,2,"minecraft-workbench",1,0,-1));
        }
        TaskConfiguration configuration=pool.executionConfiguration();
        check(configuration.bindingsFor(0,Role.SOURCE).size()==27&&configuration.bindingsFor(1,Role.SOURCE).size()==27,
                "无需逐节点选来源槽，两个节点自动共享整箱扫描范围");
        check(configuration.endpoints().size()==65,"同箱跨角色与跨节点库存只计一次，背包仍36槽");
        check(pool.storageContainers.size()==1,"配置展开不保存物品或选槽");
        check(pool.sharedStorage&&((Number)pool.toData().get("baseSchema")).intValue()==3,"共享模式使用独立schema3");
        check(pool.addStorageContainer(marker(1))==pool,"同一物理容器不重复加入或改修订");
        StationBindings more=pool.addStorageContainer(marker(4));
        check(more.executionConfiguration().bindingsFor(0,Role.SOURCE).size()==54,"增加第二容器后所有槽参加材料检索");
        StationBindings removed=pool.removeStorageContainer(marker(1));
        check(removed.sharedStorage&&removed.storageContainers.isEmpty()&&((Number)removed.toData().get("baseSchema")).intValue()==3,
                "移除最后容器不退回旧模式或复活旧来源槽");
        reject(removed::executionConfiguration);
        reject(()->removed.replaceSlots(0,Role.SOURCE,marker(1),Collections.singletonList(0)));
        check(removed.bindings.size()==2&&removed.workbenches.size()==2,"撤销来源不删除同箱去向和节点工作台");
        StationBindings within=pool;
        for(int i=4;i<11;i++){within=within.addStorageContainer(marker(i));}
        check(within.storageContainers.size()==8&&within.executionConfiguration().endpoints().size()==254,
                "八箱加背包和双工作台仍在256物理槽内");
        StationBindings over=within.addStorageContainer(marker(11));
        reject(over::executionConfiguration);
        check(over.storageContainers.size()==9,"超过执行预算整体拒绝，不静默丢掉第九个容器");
        StationBindings many=pool;
        for(int i=4;i<131;i++){many=many.addStorageContainer(marker(i));}
        check(many.storageContainers.size()==128,"容器编辑清单上限128");
        StationBindings maximum=many;
        reject(()->maximum.addStorageContainer(marker(131)));
        reject(maximum::executionConfiguration);
        reject(()->empty.addStorageContainer(null));
        try{pool.storageContainers.clear();throw new AssertionError("共享池可变");}catch(UnsupportedOperationException expected){checks++;}
        check(pool.clear().sharedStorage&&pool.clear().storageContainers.isEmpty(),"清空配置仍保留显式共享模式");
        System.out.println("SharedStorageBindingsTest: "+checks+" checks passed");
    }
    private static ExecutionPlan.Node node(int id,java.util.List<Integer> dependencies){
        return new ExecutionPlan.Node(id,"recipe"+id,"output"+id,1,1,Collections.singletonMap("iron",9L),
                Collections.<String,Long>emptyMap(),dependencies,true);
    }
    private static ConfigurationDraft.Marker marker(int x){return new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,x,4,2,5);}
    private static void reject(Runnable action){try{action.run();}catch(IllegalArgumentException expected){checks++;return;}throw new AssertionError("应拒绝不完整或超预算配置");}
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
}
