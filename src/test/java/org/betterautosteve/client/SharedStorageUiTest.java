package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public final class SharedStorageUiTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        ExecutionPlan.Node a=new ExecutionPlan.Node(0,"a","output",1,1,Collections.singletonMap("input",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan.Node b=new ExecutionPlan.Node(1,"b","output",1,1,Collections.singletonMap("input",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Arrays.asList(a,b),Arrays.asList(0,1));
        StationBindings empty=StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0);
        ConfigurationDraft.Marker x=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,0);
        ConfigurationDraft.Marker y=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,2,4,2,0);
        StationBindings pooled=empty.addStorageContainer(x);
        check(ConfigurationClient.canSaveBindings(pooled),"只配置共享来源容器也可保存，不要求伪造槽绑定");
        check(ConfigurationClient.scopedEndpoint(pooled,0,0).x==1,"A节点回显共享池首箱");
        check(ConfigurationClient.scopedEndpoint(pooled,1,0).x==1,"B节点回显同一共享池，不按节点分裂来源");
        Method method=ConfigurationClient.class.getDeclaredMethod("scopeData",StationBindings.class);method.setAccessible(true);
        Map<?,?> first=(Map<?,?>)method.invoke(null,pooled);
        Map<?,?> second=(Map<?,?>)method.invoke(null,pooled.addStorageContainer(y));
        check(first.containsKey(0)&&first.containsKey(1),"共享池参与全部节点已配置状态");
        check(!first.get(0).equals(second.get(0))&&!first.get(1).equals(second.get(1)),"池修改影响所有节点的保存基线");
        StationBindings removed=pooled.removeStorageContainer(x);
        check(ConfigurationClient.canSaveBindings(removed),"最后容器移除仍可保存，防止恢复后复活");
        Map<?,?> cleared=(Map<?,?>)method.invoke(null,removed);
        Map<?,?> legacy=(Map<?,?>)method.invoke(null,empty);
        check(!cleared.equals(legacy),"共享空池与旧无共享模式的状态不同");
        StationBindings sameBox=pooled.replaceSlots(0,TaskConfiguration.Role.DEPOSIT,x,Collections.singletonList(5));
        check(sameBox.removeStorageContainer(x).bindings.size()==1,"移除共享来源不删除同箱去向");
        readGuards(empty,x,y);
        check(ConfigurationClient.storageContains(pooled,x)&&!ConfigurationClient.storageContains(pooled,y),"来源移除只对当前已入池物理箱启用");
        check(ConfigurationClient.storageLines(pooled,x).get(1).contains("已在"),"已加入容器清楚回显");
        check(ConfigurationClient.storageLines(pooled,y).get(1).contains("尚未"),"新命中清楚标明未加入");
        check(!empty.sharedStorage&&ConfigurationClient.storageLines(empty,x).get(0).contains("旧来源"),"旧模式明确显示未启用共享池，展示不迁移权限");
        check(TaskControlClient.sourceSummary(pooled,0).equals("共享来源 1容器"),"任务控制展示容器数，不能误报来源0槽");
        check(TaskControlClient.sourceSummary(empty,3).equals("旧来源 3槽"),"旧配置明确保留旧来源槽限制");
        for(int scale:new int[]{1,2,3}){
            TreeConfigurationLayout layout=TreeConfigurationLayout.create(scale==1?1281:640,scale==1?720:360,scale);
            for(int slot=0;slot<27;slot++){
                int px=layout.left+layout.slotX(slot)*layout.zoom,py=layout.top+layout.slotY(slot)*layout.zoom;
                check(ConfigurationClient.treeSlotAt(layout,0,false,px,py)==-1,"来源角色任意原槽位置不产生选槽输入");
                check(ConfigurationClient.treeSlotAt(layout,1,false,px,py)==slot,"去向原槽输入保持");
            }
        }
        System.out.println("SharedStorageUiTest: "+checks+" checks");
    }
    private static void readGuards(StationBindings empty,ConfigurationDraft.Marker x,ConfigurationDraft.Marker y)throws Exception {
        Map<String,Object> state=new java.util.LinkedHashMap<String,Object>();state.put("worldKey",empty.worldKey);state.put("episode",empty.episode);state.put("playerUuid",empty.playerUuid);state.put("dimension",0);
        ConfigurationRead.Request first=request(empty,x),confirmation=request(empty,x);
        ConfigurationRead.Result result=new ConfigurationRead.Result(first,"",slots(empty,x),false);
        check(empty.storageContainers.isEmpty(),"世界新命中或首次只读结果不会自动加入池");
        check(ConfigurationClient.storageReadReady(first,result,empty,x,"lease",state),"完整近距当前箱观察可显示待加入");
        check(!ConfigurationClient.storageReadReady(confirmation,result,empty,x,"lease",state),"二次加入确认不接受首次读结果");
        check(!ConfigurationClient.storageReadReady(first,result,empty,y,"lease",state),"切换候选箱不复用旧观察");
        check(!ConfigurationClient.storageReadReady(first,result,empty,x,"other",state),"租约变化不复用观察");
        check(!ConfigurationClient.storageReadReady(first,result,empty.addStorageContainer(y),x,"lease",state),"编辑版本变化不复用观察");
        check(!ConfigurationClient.storageReadReady(first,null,empty,x,"lease",state),"尚无读结果禁止加入");
        check(!ConfigurationClient.storageReadReady(first,ConfigurationRead.Result.failed(first,"unreachable"),empty,x,"lease",state),"近距读取失败禁止加入");
        List<NearbyInventoryAdapter.Observation> wrong=slots(empty,y);
        check(!ConfigurationClient.storageReadReady(first,new ConfigurationRead.Result(first,"",wrong,false),empty,x,"lease",state),"请求与槽物理位置不符拒绝整箱授权");
    }
    private static ConfigurationRead.Request request(StationBindings value,ConfigurationDraft.Marker at){return new ConfigurationRead.Request("lease",value.worldKey,value.episode,value.playerUuid,value.plan.snapshotId,at.dimension,at.x,at.y,at.z,value.revision,false);}
    private static List<NearbyInventoryAdapter.Observation> slots(StationBindings value,ConfigurationDraft.Marker at)throws Exception {
        Constructor<NearbyInventoryAdapter.Item> item=NearbyInventoryAdapter.Item.class.getDeclaredConstructor(String.class,long.class,int.class);item.setAccessible(true);
        Constructor<NearbyInventoryAdapter.Observation> observation=NearbyInventoryAdapter.Observation.class.getDeclaredConstructor(TaskConfiguration.Endpoint.class,NearbyInventoryAdapter.Item.class,int.class);observation.setAccessible(true);
        List<NearbyInventoryAdapter.Observation> slots=new ArrayList<NearbyInventoryAdapter.Observation>();
        for(int index=0;index<27;index++){slots.add(observation.newInstance(TaskConfiguration.Endpoint.block(value.worldKey,at.dimension,at.x,at.y,at.z,"minecraft-chest",1,index,-1),item.newInstance(null,0L,64),64));}
        return slots;
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
