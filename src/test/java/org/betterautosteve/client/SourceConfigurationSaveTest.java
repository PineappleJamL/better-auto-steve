package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/** 同位置两类来源观察的原子草稿合成；不执行保存或搬运。 */
public final class SourceConfigurationSaveTest {
    private static final String WATER="5:water:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private SourceConfigurationSaveTest() { }
    public static void main(String[] args)throws Exception {
        StationBindings original=empty();ConfigurationRead.Request flow=discovery("token",1,original.revision);
        ConfigurationRead.Result fluids=ConfigurationRead.Result.fluidSources(flow,Collections.singletonMap(WATER,observed()));
        ConfigurationRead.Result noInventory=ConfigurationRead.Result.inventoryAbsent(inventory("token",1,original.revision));
        StationBindings pure=SourceConfigurationSave.apply(original,noInventory,fluids);
        check(pure.storageContainers.isEmpty()&&pure.fluidBindings.size()==2,"纯储液容器保存共享SOURCE覆盖两个同身份需求节点");
        check(pure.backpackConfiguredNodeIds().isEmpty(),"来源不授予机器执行");
        check(original.revision==0&&original.fluidBindings.isEmpty(),"合成草稿不发布或修改original");
        reject(()->SourceConfigurationSave.apply(original,null,fluids));
        ConfigurationRead.Result layout=layout(inventory("token",1,original.revision));
        StationBindings mixed=SourceConfigurationSave.apply(original,layout,fluids);
        check(mixed.storageContainers.size()==1&&mixed.fluidBindings.size()==2,"成功物品结构与实际流体来源一次合成");
        check(mixed.storageAccessibleSlots.values().iterator().next().equals(Arrays.asList(0,1)),"只保留真实已核物品结构范围");
        ConfigurationRead.Result emptyFlow=ConfigurationRead.Result.fluidSources(flow,Collections.emptyMap());
        check(SourceConfigurationSave.apply(original,layout,emptyFlow).storageContainers.size()==1,"明确无匹配流体时成功物品来源仍保存");
        reject(()->SourceConfigurationSave.apply(original,noInventory,emptyFlow));
        reject(()->SourceConfigurationSave.apply(original,null,emptyFlow));
        reject(()->SourceConfigurationSave.apply(original,layout,ConfigurationRead.Result.failed(flow,"预算超限")));
        reject(()->SourceConfigurationSave.apply(original,ConfigurationRead.Result.failed(inventory("token",1,0),"权限拒绝"),fluids));
        reject(()->SourceConfigurationSave.apply(original,ConfigurationRead.Result.failed(inventory("token",1,0),"预算超限"),fluids));
        reject(()->SourceConfigurationSave.apply(original,layout(inventory("other",1,0)),fluids));
        reject(()->SourceConfigurationSave.apply(original,layout(inventory("token",2,0)),fluids));
        reject(()->SourceConfigurationSave.apply(original,layout(inventory("token",1,1)),fluids));
        reject(()->SourceConfigurationSave.apply(pure,layout,fluids));
        reject(()->SourceConfigurationSave.apply(original,layout,null));
        check(original.storageContainers.isEmpty()&&original.fluidBindings.isEmpty(),"所有失败不泄漏半保存状态");
        dynamicStores();
        replaceOldSource();
        verifiedAlternativeSource();
        System.out.println("SourceConfigurationSaveTest: "+checks+" checks passed");
    }
    private static void dynamicStores()throws Exception {
        ExecutionPlan.Node dry=new ExecutionPlan.Node(0,"solid","made",1,1,Collections.singletonMap("dust",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(dry),Collections.singletonList(0));
        StationBindings original=StationBindings.empty(plan,"world","episode",PLAYER,0);
        ConfigurationRead.Request request=ConfigurationRead.Request.fluidStore("token","world","episode",PLAYER,"snapshot",0,1,4,2,0);
        ConfigurationRead.Access access=(ConfigurationRead.Access)java.lang.reflect.Proxy.newProxyInstance(
                ConfigurationRead.Access.class.getClassLoader(),new Class<?>[]{ConfigurationRead.Access.class},(proxy,method,values)->{
                    check(method.getName().equals("fluidStore")&&values.length==1,"仅核实真实储液接口，不按当前树过滤");
                    GenericFluidPort.Address address=(GenericFluidPort.Address)values[0];
                    check(address.x==1&&address.y==4&&address.z==2&&address.side==0,"保留选中的仓储坐标");return true;
                });
        ConfigurationRead.Result observed=ConfigurationRead.capture(request,access);
        ConfigurationRead.Result missing=ConfigurationRead.Result.inventoryAbsent(inventory("token",1,0));
        StationBindings pure=SourceConfigurationSave.apply(original,missing,observed);
        check(pure.storageContainers.isEmpty()&&pure.fluidBindings.isEmpty()&&pure.fluidStores().size()==1,
                "纯空罐可保存为位置，不捏造物品槽或流体身份");
        GenericFluidPort.Address anchor=pure.fluidStores().get(0);
        String id=LogisticsConfigurationGraph.fluidSourceId(anchor);
        check(LogisticsConfigurationGraph.from(pure).sharedStorageOnly().node(id)!=null,"纯储罐在共享仓储图保留");
        check(pure.withGraphOrder(Collections.singletonList(id)).fluidStores().size()==1,"调整顺序不能悄悄丢失储液仓");
        check(pure.clear().fluidStores().isEmpty(),"清空仓储撤销纯罐授权");
        check(ConfigurationClient.storageContains(pure,new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,0))
                &&pure.storageCount()==1,"纯储罐纳入现有位置及数量提示");
        check(pure.forCurrentTarget(ExecutionPlan.compile("fresh",Collections.singletonList(dry),Collections.singletonList(0)))
                .fluidStores().size()==1,"仅换快照保留纯罐");
        check(pure.removeStorageContainer(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,0))
                .fluidStores().isEmpty(),"删除指定纯罐撤销授权");
        reject(()->pure.putFluidStore(new GenericFluidPort.Address("other",0,1,4,2,0)));
        reject(()->SourceConfigurationSave.apply(original,missing,ConfigurationRead.Result.fluidStore(request,false)));
        StationBindings both=SourceConfigurationSave.apply(original,layout(inventory("token",1,0)),observed);
        check(both.storageContainers.size()==1&&both.fluidStores().isEmpty(),"双接口仅保存一个共享位置");
        Path directory=Files.createTempDirectory(java.nio.file.Paths.get("build"),"dynamic-stores-");
        String group="nei-group:00000000-0000-0000-0000-000000000018";
        StationBindings.write(directory,pure.withGraphOrder(Collections.singletonList(id)),group);
        StationBindings restored=StationBindings.readIndexed(directory,plan,"world","next",PLAYER,0,
                Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),group);
        check(restored.fluidStores().size()==1&&restored.graphOrder.contains(id),"同树重载保留仓储及顺序");
        restored=StationBindings.readIndexed(directory,empty().plan,"world","next",PLAYER,0,
                Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),group);
        check(restored.fluidStores().size()==1&&restored.fluidBindings.isEmpty(),"同组换树保留纯仓，不授予机器");
        StationBindings legacy=empty().putFluidPort(0,TaskConfiguration.Role.SOURCE,WATER,anchor);
        StationBindings.write(directory,legacy,group);
        restored=StationBindings.readIndexed(directory,plan,"world","next",PLAYER,0,
                Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),group);
        check(restored.fluidStores().size()==1&&restored.fluidBindings.isEmpty(),"旧纯流体仓不会因新树不耗水消失");
        StationBindings mixed=legacy.putStorageContainer(layout(inventory("token",1,0)).inventoryEndpoint(0),2)
                .putFluidPort(0,TaskConfiguration.Role.INPUT,WATER,anchor);
        check(mixed.storageCount()==1,"旧双接口仓储的计数按位置去重");
        StationBindings removed=mixed.removeStorageContainer(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,0));
        check(removed.storageContainers.isEmpty()&&removed.fluidStores().isEmpty()&&removed.fluidBindings.size()==1
                &&removed.fluidBindings.get(0).role==TaskConfiguration.Role.INPUT,"同址双接口旧仓撤销不影响机器用途");
    }
    private static void verifiedAlternativeSource()throws Exception {
        String distilled="17:ic2distilledwater:null";
        StationBindings original=empty(Collections.singletonMap(WATER,Arrays.asList(WATER,distilled)));
        ConfigurationRead.Request request=new ConfigurationRead.Request("token","world","episode",PLAYER,"snapshot",0,1,4,2,0,
                Collections.singleton(distilled));
        StationBindings selected=SourceConfigurationSave.apply(original,ConfigurationRead.Result.inventoryAbsent(inventory("token",1,0)),
                ConfigurationRead.Result.fluidSources(request,Collections.singletonMap(distilled,observed("ic2distilledwater"))));
        check(ConfigurationClient.requiredSourceFluids(original.plan).containsAll(Arrays.asList(WATER,distilled,"5:steam:null")),
                "来源识别保留树选及已核验流体候选");
        check(selected.fluidBindings.size()==1&&selected.fluidBindings.get(0).stepNodeId==0
                &&selected.fluidBindings.get(0).fluidIdentity.equals(distilled)&&selected.backpackConfiguredNodeIds().isEmpty(),
                "仅授予实际观察的候选来源，不授权仅接受水的第二节点或机器执行");
        GenericFluidPort.Address machine=new GenericFluidPort.Address("world",0,5,4,2,1);
        reject(()->selected.putFluidPort(0,TaskConfiguration.Role.INPUT,distilled,machine));
        reject(()->selected.putFluidPort(1,TaskConfiguration.Role.SOURCE,distilled,machine));
        StationBindings configured=selected.putFluidPort(0,TaskConfiguration.Role.INPUT,WATER,machine);
        LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from(configured);
        check(graph.edges.stream().anyMatch(edge->edge.to.equals("recipe:0")&&edge.items.equals(Collections.singletonList(distilled))),
                "来源连线显示已保存的实际流体");
        Path directory=Files.createTempDirectory(java.nio.file.Paths.get("build"),"source-alternatives-");
        List<GenericMachineSelection> choices=Arrays.asList(GenericMachineSelection.fromCapturedNode(original.plan,0),
                GenericMachineSelection.fromCapturedNode(original.plan,1));
        StationBindings loaded=StationBindings.read(StationBindings.write(directory,selected),original.plan,"world","episode",PLAYER,0,
                Collections.emptyList(),Collections.emptyList(),choices);
        check(loaded.fluidBindings.size()==1&&loaded.fluidBindings.get(0).fluidIdentity.equals(distilled),"候选来源可按实际身份重新读取");
        StationBindings legacy=empty().putFluidPort(0,TaskConfiguration.Role.SOURCE,WATER,machine);
        StationBindings exact=StationBindings.read(StationBindings.write(directory,legacy),original.plan,"world","episode",PLAYER,0,
                Collections.emptyList(),Collections.emptyList(),choices);
        check(exact.fluidBindings.size()==2&&exact.fluidBindings.stream().allMatch(binding->binding.fluidIdentity.equals(WATER)),
                "旧水来源不会自动获准提取蒸馏水");
        String group="nei-group:00000000-0000-0000-0000-000000000019";
        StationBindings.write(directory,selected,group);
        ExecutionPlan edited=ExecutionPlan.compile("edited",Collections.singletonList(original.plan.steps.get(0).node),Collections.singletonList(0));
        StationBindings rebound=StationBindings.readIndexed(directory,edited,"world","episode",PLAYER,0,
                Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),group);
        check(rebound.fluidBindings.size()==1&&rebound.fluidBindings.get(0).fluidIdentity.equals(distilled),
                "同组保留原配方时，候选来源保持实际身份");
    }
    private static void replaceOldSource()throws Exception {
        StationBindings original=empty().putFluidPort(0,TaskConfiguration.Role.SOURCE,WATER,new GenericFluidPort.Address("world",0,1,4,2,1))
                .putFluidPort(0,TaskConfiguration.Role.SOURCE,WATER,new GenericFluidPort.Address("world",0,9,4,2,1))
                .putFluidPort(0,TaskConfiguration.Role.INPUT,WATER,new GenericFluidPort.Address("world",0,1,4,2,2));
        ConfigurationRead.Request request=discovery("token",1,original.revision);
        StationBindings replacement=SourceConfigurationSave.apply(original,layout(inventory("token",1,original.revision)),ConfigurationRead.Result.fluidSources(request,Collections.emptyMap()));
        check(replacement.fluidBindings.size()==3&&replacement.fluidBindings.stream().noneMatch(binding->binding.role==TaskConfiguration.Role.SOURCE&&binding.address.x==1),"成功重识别无实际流体时删同owner旧SOURCE，不动INPUT或其它owner");
        check(original.fluidBindings.size()==5,"替换后的来源草稿不修改原授权");
        StationBindings same=SourceConfigurationSave.apply(original,ConfigurationRead.Result.inventoryAbsent(inventory("token",1,original.revision)),ConfigurationRead.Result.fluidSources(request,Collections.singletonMap(WATER,observed())));
        check(same.fluidBindings.size()==5&&same.fluidBindings.stream().filter(binding->binding.role==TaskConfiguration.Role.SOURCE&&binding.address.x==1).allMatch(binding->binding.address.side==3),"重识别新面替换同owner旧面，不叠加提取许可");
        ConfigurationRead.Request changed=new ConfigurationRead.Request("token","world","episode",PLAYER,"snapshot",0,1,4,2,original.revision,Collections.singleton("5:steam:null"));
        StationBindings steam=SourceConfigurationSave.apply(original,ConfigurationRead.Result.inventoryAbsent(inventory("token",1,original.revision)),ConfigurationRead.Result.fluidSources(changed,Collections.singletonMap("5:steam:null",observed("steam"))));
        check(steam.fluidBindings.stream().filter(binding->binding.role==TaskConfiguration.Role.SOURCE&&binding.address.x==1).allMatch(binding->binding.fluidIdentity.equals("5:steam:null")),"同容器Water换Steam后移除旧Water来源许可");
    }
    private static StationBindings empty(){return empty(Collections.emptyMap());}
    private static StationBindings empty(Map<String,List<String>> alternatives){
        Map<String,Long> fluids=new LinkedHashMap<String,Long>();fluids.put(WATER,1000L);fluids.put("5:steam:null",1000L);
        ExecutionPlan.Node a=new ExecutionPlan.Node(0,"a","item-a",1,1,Collections.emptyMap(),Collections.emptyMap(),fluids,
                Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,
                Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList("item-a"),Collections.emptyMap(),alternatives);
        ExecutionPlan.Node b=new ExecutionPlan.Node(1,"b","item-b",1,1,Collections.emptyMap(),Collections.emptyMap(),fluids,Collections.emptyList(),true);
        return StationBindings.empty(ExecutionPlan.compile("snapshot",Arrays.asList(a,b),Arrays.asList(0,1)),"world","episode",PLAYER,0);
    }
    private static ConfigurationRead.Request inventory(String token,int x,long revision){return new ConfigurationRead.Request(token,"world","episode",PLAYER,"snapshot",0,x,4,2,revision,ConfigurationRead.Kind.INVENTORY,1,null,false,true);}
    private static ConfigurationRead.Request discovery(String token,int x,long revision){return new ConfigurationRead.Request(token,"world","episode",PLAYER,"snapshot",0,x,4,2,revision,Collections.singleton(WATER));}
    private static ConfigurationRead.Result layout(ConfigurationRead.Request request){
        return ConfigurationRead.Result.structure(request,Arrays.asList(TaskConfiguration.Endpoint.inventory("world",0,request.x,4,2,2,0,1),TaskConfiguration.Endpoint.inventory("world",0,request.x,4,2,2,1,1)),Arrays.asList(0,1),Collections.singletonMap(1,Arrays.asList(0,1)));
    }
    private static GenericFluidPort.Observation observed()throws Exception {return observed("water");}
    private static GenericFluidPort.Observation observed(String name)throws Exception {
        Constructor<GenericFluidPort.Tank> tank=GenericFluidPort.Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);tank.setAccessible(true);
        Constructor<GenericFluidPort.Observation> observation=GenericFluidPort.Observation.class.getDeclaredConstructor(GenericFluidPort.Address.class,List.class,String.class,Boolean.class,Boolean.class);observation.setAccessible(true);
        return observation.newInstance(new GenericFluidPort.Address("world",0,1,4,2,3),Collections.singletonList(tank.newInstance(name,"null",1000,4000)),name.length()+":"+name+":null",false,true);
    }
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action){try{action.run();}catch(IllegalArgumentException expected){checks++;return;}catch(Exception error){throw new AssertionError(error);}throw new AssertionError("失败或跨现场观察必须原子拒绝");}
}
