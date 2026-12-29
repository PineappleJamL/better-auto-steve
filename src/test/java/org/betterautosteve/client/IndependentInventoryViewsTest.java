package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

/** 同物理库存按用途保留独立面；物理观察和共享来源仍只有一份。 */
public final class IndependentInventoryViewsTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    public static void main(String[] args)throws Exception {
        ExecutionPlan plan=ExecutionPlan.compile("views",Arrays.asList(node(0),node(1)),Arrays.asList(0,1));
        StationBindings base=StationBindings.empty(plan,"world","episode",PLAYER,0);
        Endpoint source=endpoint(1,2),receiver=endpoint(1,4);
        StationBindings storage=base.putStorageContainer(source,4,Arrays.asList(0,1))
                .putReceivingConfiguration(0,receiver,4,Arrays.asList(2,3),SlotSelectionRange.Mode.SPECIFIED,Collections.singletonList(3));
        check(storage.storageContainers.get(0).side==2&&storage.bindings.get(0).endpoint.side==4,"同箱来源和接收保独立面");
        check(storage.storageAccessibleSlots.get(source.physicalInventoryId()).equals(Arrays.asList(0,1)),"接收视图不覆盖共享来源槽范围");
        check(storage.storageSlotCount(receiver)==4,"各用途都认同一个物理布局");
        StationBindings machines=storage.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(plan,0),endpoint(7,1),endpoint(7,0),4,
                Collections.singletonList(0),Collections.singletonList(2),MachineInputConfiguration.empty(plan,0).assign(0,"raw"),Collections.singleton(2));
        machines=machines.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(plan,1),endpoint(7,3),endpoint(7,5),4,
                Collections.singletonList(1),Collections.singletonList(3),MachineInputConfiguration.empty(plan,1).assign(1,"raw"),Collections.singleton(3));
        check(machines.genericMachines.get(0).side==1&&machines.genericMachines.get(1).side==3,"同机各配方输入面互不覆盖");
        check(machines.genericMachineOutputs.get(0).side==0&&machines.genericMachineOutputs.get(1).side==5,"同机各配方输出面互不覆盖");
        StationBindings full=machines.putReceivingConfiguration(1,receiver,4,Arrays.asList(2,3),SlotSelectionRange.Mode.SPECIFIED,Collections.singletonList(2));
        TaskConfiguration config=full.logisticsConfiguration();
        check(config.bindingsFor(0,Role.SOURCE).size()==2&&config.bindingsFor(1,Role.SOURCE).size()==2,"每节点只展开同一来源范围");
        check(config.bindingsFor(0,Role.OUTPUT).get(0).side==0&&config.bindingsFor(1,Role.OUTPUT).get(0).side==5,"执行端点保各节点独立原面");
        Set<String> physical=new HashSet<String>();for(Endpoint e:config.endpoints()){check(physical.add(e.physicalSlotId()),"完整观察按物理槽去重");}
        Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/independent-inventory-views")),"bindings-");
        Path file=StationBindings.write(directory,full);
        StationBindings restored=StationBindings.read(file,plan,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),
                Arrays.asList(GenericMachineSelection.fromCapturedNode(plan,0),GenericMachineSelection.fromCapturedNode(plan,1)));
        check(restored.logisticsConfiguration().toData().equals(config.toData()),"多用途多面精确保存恢复，不扩权");
        check(restored.receivingRange(0,receiver).selected.equals(Collections.singletonList(3)),"接收指定旧范围保持");
        Map<Integer,List<Integer>> sides=new LinkedHashMap<Integer,List<Integer>>();sides.put(0,Collections.singletonList(0));sides.put(2,Collections.singletonList(1));sides.put(5,Arrays.asList(2,3));
        StationBindings automatic=full.withAutomaticAccess(-1,Role.SOURCE,source,sides);
        TaskConfiguration automaticConfig=automatic.logisticsConfiguration();
        check(automaticConfig.bindingsFor(0,Role.SOURCE).size()==4,"新整容器来源显式候选覆盖各面槽并集");
        check(full.logisticsConfiguration().bindingsFor(0,Role.SOURCE).size()==2,"旧已保存来源不因新对象候选静默扩权");
        Map<Integer,List<Integer>> machineSides=new LinkedHashMap<Integer,List<Integer>>();machineSides.put(0,Arrays.asList(0,2));machineSides.put(1,Arrays.asList(0,2));machineSides.put(3,Arrays.asList(1,3));machineSides.put(5,Arrays.asList(2,3));
        automatic=automatic.withAutomaticAccess(0,Role.INPUT,endpoint(7,1),machineSides).withAutomaticAccess(0,Role.OUTPUT,endpoint(7,0),machineSides);
        automaticConfig=automatic.logisticsConfiguration();
        check(automaticConfig.bindingsFor(0,Role.INPUT).size()==2&&automaticConfig.bindingsFor(0,Role.OUTPUT).size()==3,"每已选物理槽仅展开正规候选面，不添加槽");
        check(automaticConfig.bindingsFor(1,Role.INPUT).size()==1&&automaticConfig.bindingsFor(1,Role.OUTPUT).size()==1,"同机其他配方旧面不扩权");
        check(automatic.toData().get("schema").equals(10),"候选面显式使用schema10");
        file=StationBindings.write(directory,automatic);
        restored=StationBindings.read(file,plan,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),
                Arrays.asList(GenericMachineSelection.fromCapturedNode(plan,0),GenericMachineSelection.fromCapturedNode(plan,1)));
        check(restored.logisticsConfiguration().toData().equals(automaticConfig.toData()),"候选用途精确保存恢复");
        check(automatic.putReceivingConfiguration(1,receiver,4,Arrays.asList(2,3),SlotSelectionRange.Mode.SPECIFIED,Collections.singletonList(2)).toData().get("schema").equals(10),"其他编辑保留候选元数据");
        StationBindings sameFace=full.putReceivingConfiguration(0,source,4,Arrays.asList(0,1,2,3),SlotSelectionRange.Mode.SPECIFIED,Collections.singletonList(3));
        sameFace=sameFace.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(plan,1),endpoint(7,1),endpoint(7,0),4,
                Arrays.asList(0,1,2,3),Arrays.asList(0,1,2,3),MachineInputConfiguration.empty(plan,1).assign(1,"raw"),Collections.singleton(3));
        check(sameFace.storageAccessibleSlots(-1,Role.SOURCE,source).equals(Arrays.asList(0,1))&&sameFace.storageAccessibleSlots(0,Role.DEPOSIT,source).size()==4,
                "同箱同面不同用途保持各自范围，不扩大旧来源");
        check(sameFace.storageAccessibleSlots(0,Role.INPUT,endpoint(7,1)).equals(Collections.singletonList(0))
                &&sameFace.storageAccessibleSlots(1,Role.INPUT,endpoint(7,1)).size()==4,"同机同面各配方可保独立确认范围");
        file=StationBindings.write(directory,sameFace);
        restored=StationBindings.read(file,plan,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),
                Arrays.asList(GenericMachineSelection.fromCapturedNode(plan,0),GenericMachineSelection.fromCapturedNode(plan,1)));
        check(restored.logisticsConfiguration().toData().equals(sameFace.logisticsConfiguration().toData()),"同面不同用途保存恢复仍独立");
        com.google.gson.JsonObject json=new com.google.gson.GsonBuilder().serializeNulls().create().toJsonTree(automatic.toData()).getAsJsonObject();
        for(String mutation:Arrays.asList("duplicate","missing","role","side","unconfigured","unknown")){
            com.google.gson.JsonObject invalid=json.deepCopy();
            com.google.gson.JsonArray views=invalid.getAsJsonArray("automaticAccess");
            if(mutation.equals("duplicate")){views.add(views.get(0).deepCopy());}
            if(mutation.equals("missing")){invalid.remove("automaticAccess");}
            if(mutation.equals("role")){views.get(0).getAsJsonObject().addProperty("stepNodeId",0);}
            if(mutation.equals("side")){views.get(0).getAsJsonObject().getAsJsonArray("sides").get(0).getAsJsonObject().addProperty("side",6);}
            if(mutation.equals("unconfigured")){views.get(0).getAsJsonObject().getAsJsonObject("endpoint").addProperty("x",99);}
            if(mutation.equals("unknown")){invalid.addProperty("extra",true);}
            Path malformed=directory.resolve("malformed-"+mutation+".json");Files.write(malformed,invalid.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            try{StationBindings.read(malformed,plan,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),
                    Arrays.asList(GenericMachineSelection.fromCapturedNode(plan,0),GenericMachineSelection.fromCapturedNode(plan,1)));throw new AssertionError("候选格式篡改须拒绝："+mutation);}
            catch(java.io.IOException expected){checks++;}
        }
        final StationBindings frozen=full;
        reject(()->frozen.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(plan,1),Endpoint.inventory("world",0,7,4,2,5,0,3),5,
                Collections.singletonList(1),MachineInputConfiguration.empty(plan,1).assign(1,"raw"),Collections.singleton(3)));
        reject(()->frozen.replaceSlots(0,Role.DEPOSIT,receiver,4,Collections.singletonList(2),Collections.singletonList(3)));
        System.out.println("IndependentInventoryViewsTest: "+checks+" checks passed");
    }
    private static Endpoint endpoint(int x,int side){return Endpoint.inventory("world",0,x,4,2,4,0,side);}
    private static ExecutionPlan.Node node(int id){return new ExecutionPlan.Node(id,"route"+id,"product"+id,1,1,Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);}
    private interface Action{void run();}
    private static void reject(Action action){try{action.run();}catch(IllegalArgumentException expected){checks++;return;}throw new AssertionError("冲突布局或未授权槽须拒绝");}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
