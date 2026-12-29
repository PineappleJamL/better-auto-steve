package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.FluidBinding;
import org.betterautosteve.task.TaskConfiguration.Role;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 正式世界配置保存流体侧面而非tank索引；来源池与当前节点投入分别授权。 */
public final class StationBindingsFluidTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001",WATER="5:water:null";
    private static int checks;
    private StationBindingsFluidTest(){ }
    public static void main(String[] args)throws Exception {
        try{StationBindings.class.getMethod("putFluidPort",int.class,Role.class,String.class,GenericFluidPort.Address.class);}
        catch(NoSuchMethodException absent){throw new AssertionError("正式站点配置缺少流体角色及侧面绑定",absent);}
        ExecutionPlan plan=plan("snapshot",1000);StationBindings empty=StationBindings.empty(plan,"world","episode",PLAYER,0);
        GenericFluidPort.Address source=address(2,3),input0=address(7,1),input1=address(8,2);
        StationBindings value=put(empty,0,Role.SOURCE,source);
        check(fluids(value).size()==2&&fluids(empty).isEmpty(),"共享来源向全部同流体需求节点展开且不改原配置");
        check(put(value,1,Role.SOURCE,source)==value,"已加入共享来源不重复增加修订");
        value=put(put(value,0,Role.INPUT,input0),1,Role.INPUT,input1);
        check(fluids(value).size()==4,"各节点保存独立投入面");
        value=value.putStorageContainer(Endpoint.inventory("world",0,1,4,2,3,0,5),3);
        check(fluids(value).size()==4,"普通仓储编辑不丢流体配置");
        for(ExecutionPlan.Step step:plan.steps){
            int id=step.node.id;MachineInputConfiguration input=MachineInputConfiguration.empty(plan,id);
            if(id==0){input=input.assign(0,"iron");}
            value=value.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(plan,id),Endpoint.inventory("world",0,7+id,4,2,2,0,1),2,
                    Arrays.asList(0,1),input,Collections.singleton(1));
            value=value.replaceSlots(id,Role.DEPOSIT,Endpoint.inventory("world",0,4,4,2,2,0,5),2,Collections.singletonList(id));
        }
        TaskConfiguration config=value.logisticsConfiguration();
        check(config.fluidBindings.size()==4&&config.bindingsFor(1,Role.INPUT).isEmpty(),"纯流体节点不制造物品投入槽");
        check(value.logisticsInputs().size()==1&&value.logisticsInputs().get(0).node.id==0,"仅给Runtime实际物品投入配置");
        org.betterautosteve.task.TaskSession session=org.betterautosteve.task.TaskSession.carrierLogistics(plan,"00000000-0000-0000-0000-000000000002","world",value.logisticsInputs());
        Method validate=org.betterautosteve.task.TaskRuntimeStore.class.getDeclaredMethod("validateLogisticsConfiguration",org.betterautosteve.task.TaskSession.class,TaskConfiguration.class);
        validate.setAccessible(true);validate.invoke(null,session,config);checks++;
        check(value.toData().get("baseSchema").equals(7)&&Boolean.FALSE.equals(value.toData().get("executable")),"schema7纯配置不授执行许可");
        StationBindings complete=value;
        StationBindings noPorts=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(Endpoint.inventory("world",0,1,4,2,3,0,5),3);
        for(ExecutionPlan.Step step:plan.steps){
            int id=step.node.id;MachineInputConfiguration input=MachineInputConfiguration.empty(plan,id);
            if(id==0){input=input.assign(0,"iron");}
            noPorts=noPorts.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(plan,id),Endpoint.inventory("world",0,7+id,4,2,2,0,1),2,
                    Arrays.asList(0,1),input,Collections.singleton(1));
            noPorts=noPorts.replaceSlots(id,Role.DEPOSIT,Endpoint.inventory("world",0,4,4,2,2,0,5),2,Collections.singletonList(id));
        }
        StationBindings missingPorts=noPorts;reject(missingPorts::logisticsConfiguration);
        reject(()->missingPorts.putFluidPort(1,Role.INPUT,"5:water:other",input1));
        reject(()->remove(complete,0,Role.INPUT,input0).logisticsConfiguration());
        reject(()->remove(complete,0,Role.SOURCE,source).logisticsConfiguration());
        check(fluids(remove(complete,1,Role.SOURCE,source)).size()==2,"移除共享源同时移除全计划同地址来源");
        check(fluids(put(complete,0,Role.INPUT,address(9,0))).size()==4,"节点输入更换为唯一新端口");
        reject(()->invoke("putFluidPort",complete,0,Role.OUTPUT,WATER,source));
        reject(()->invoke("putFluidPort",complete,0,Role.SOURCE,"4:lava:null",source));
        reject(()->put(complete,100,Role.INPUT,input0));
        reject(()->put(complete,0,Role.INPUT,new GenericFluidPort.Address("other",0,7,4,2,1)));
        reject(()->put(complete,0,Role.INPUT,new GenericFluidPort.Address("world",1,7,4,2,1)));
        try{fluids(value).clear();throw new AssertionError("流体配置可变");}catch(UnsupportedOperationException expected){checks++;}
        check(fluids(value.clear()).isEmpty(),"显式清空删除流体端口");
        Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/fluid-station-bindings")),"files-");
        StationBindings storageOnly=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(Endpoint.inventory("world",0,15,64,4,54,0,-1),54)
                .putStorageContainer(Endpoint.inventory("world",0,16,64,4,54,0,-1),54);
        String treeScope="nei-group:00000000-0000-0000-0000-000000000099";
        Path storageOnlyFile=StationBindings.write(directory,storageOnly,treeScope);
        StationBindings.Latest groupLatest=StationBindings.readLatest(directory,plan,"world","next",PLAYER,0,
                Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),
                Collections.<GenericMachineSelection>emptyList(),treeScope);
        check(groupLatest!=null&&groupLatest.name.startsWith("station-group-latest-")
                        &&groupLatest.bindings.storageContainers.size()==2&&groupLatest.bindings.genericMachines.isEmpty(),
                "真实书签组的流体配置入口恢复两个共享仓储，不要求额外机器选择");        StationBindings indexed=StationBindings.readIndexed(directory,plan,"world","next",PLAYER,0,
                Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),
                Collections.<GenericMachineSelection>emptyList(),treeScope);
        check(indexed!=null&&indexed.storageContainers.size()==2&&indexed.genericMachines.isEmpty(),
                "自动补料读取入口恢复原书签组的两个共享仓储");

        Path stored=StationBindings.write(directory,value);ExecutionPlan fresh=plan("fresh",1000);
        StationBindings restored=read(stored,fresh);
        check(restored.plan==fresh&&restored.episode.equals("next")&&restored.logisticsConfiguration().toData().equals(config.toData()),"恢复重绑当前快照并保完整流体角色");
        reject(()->read(stored,plan("fresh",999)));
        JsonObject json=JsonParser.parseString(new String(Files.readAllBytes(stored),StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject downgrade=json.deepCopy();downgrade.addProperty("schema",6);rejectFile(directory,downgrade,fresh,"downgrade");
        JsonObject old=downgrade.deepCopy();old.remove("fluidBindings");rejectFile(directory,old,fresh,"old-format-fluid-plan");
        JsonObject wrong=json.deepCopy();wrong.getAsJsonArray("fluidBindings").get(0).getAsJsonObject().getAsJsonObject("address").addProperty("dimension",1);rejectFile(directory,wrong,fresh,"dimension");
        JsonObject duplicate=json.deepCopy();duplicate.getAsJsonArray("fluidBindings").add(duplicate.getAsJsonArray("fluidBindings").get(0).deepCopy());rejectFile(directory,duplicate,fresh,"duplicate");
        JsonObject partialPool=json.deepCopy();partialPool.getAsJsonArray("fluidBindings").remove(0);rejectFile(directory,partialPool,fresh,"partial-pool");
        Path partial=StationBindings.write(directory,put(empty,0,Role.SOURCE,source));
        StationBindings draft=StationBindings.read(partial,fresh,"world","next",PLAYER,0,
                Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),
                Collections.<GenericMachineSelection>emptyList());
        check(fluids(draft).size()==2&&draft.genericMachines.isEmpty(),"未完成配置可恢复共享流体源，不伪造机器选择或执行资格");
        Path blank=StationBindings.write(directory,empty);check(fluids(read(blank,fresh)).isEmpty(),"显式流体空草稿保存恢复不自动增加端口");
        reject(draft::logisticsConfiguration);
        StationBindings one=put(put(empty,0,Role.SOURCE,source),0,Role.INPUT,input0)
                .putStorageContainer(Endpoint.inventory("world",0,1,4,2,3,0,5),3)
                .putMachineConfiguration(GenericMachineSelection.fromCapturedNode(plan,0),Endpoint.inventory("world",0,7,4,2,2,0,1),2,
                        Arrays.asList(0,1),MachineInputConfiguration.empty(plan,0).assign(0,"iron"),Collections.singleton(1))
                .replaceSlots(0,Role.DEPOSIT,Endpoint.inventory("world",0,4,4,2,2,0,5),2,Collections.singletonList(0));
        StationBindings selected=one.executionBindings();
        check(selected.plan.steps.size()==1&&selected.plan.steps.get(0).node.id==0&&selected.fluidBindings.size()==2,"共享流体来源不自动选择其它流体节点，投影仅保本节点来源与投入");
        org.betterautosteve.task.TaskSession scopedSession=org.betterautosteve.task.TaskSession.carrierLogistics(selected.plan,"scope-fluid-task","world",selected.logisticsInputs());
        check(org.betterautosteve.task.TaskSession.restore(scopedSession.checkpoint(),"world").plan.sameTreeAndScope(selected.plan),"流体子集会话保存完整树与相同执行范围");
        System.out.println("StationBindingsFluidTest: "+checks+" checks passed");
    }
    private static ExecutionPlan plan(String snapshot,long amount){
        List<ExecutionPlan.Node> nodes=new ArrayList<ExecutionPlan.Node>();
        nodes.add(new ExecutionPlan.Node(0,"mix","gear",1,1,Collections.singletonMap("iron",1L),Collections.<String,Long>emptyMap(),Collections.singletonMap(WATER,amount),Collections.<Integer>emptyList(),true));
        nodes.add(new ExecutionPlan.Node(1,"pure","plate",1,1,Collections.<String,Long>emptyMap(),Collections.<String,Long>emptyMap(),Collections.singletonMap(WATER,amount),Collections.<Integer>emptyList(),true));
        return ExecutionPlan.compile(snapshot,nodes,Arrays.asList(0,1));
    }
    private static GenericFluidPort.Address address(int x,int side){return new GenericFluidPort.Address("world",0,x,4,2,side);}
    private static StationBindings put(StationBindings value,int node,Role role,GenericFluidPort.Address address)throws Exception{return invoke("putFluidPort",value,node,role,WATER,address);}
    private static StationBindings remove(StationBindings value,int node,Role role,GenericFluidPort.Address address)throws Exception{return invoke("removeFluidPort",value,node,role,WATER,address);}
    private static StationBindings invoke(String name,StationBindings value,int node,Role role,String identity,GenericFluidPort.Address address)throws Exception {
        Method method=StationBindings.class.getMethod(name,int.class,Role.class,String.class,GenericFluidPort.Address.class);
        try{return (StationBindings)method.invoke(value,node,role,identity,address);}
        catch(InvocationTargetException wrapper){Throwable cause=wrapper.getCause();if(cause instanceof Exception){throw (Exception)cause;}throw wrapper;}
    }
    @SuppressWarnings("unchecked") private static List<FluidBinding> fluids(StationBindings value)throws Exception{return (List<FluidBinding>)StationBindings.class.getField("fluidBindings").get(value);}
    private static StationBindings read(Path file,ExecutionPlan plan)throws Exception {
        List<GenericMachineSelection> selected=new ArrayList<GenericMachineSelection>();for(ExecutionPlan.Step step:plan.steps){selected.add(GenericMachineSelection.fromCapturedNode(plan,step.node.id));}
        return StationBindings.read(file,plan,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),Collections.<FurnaceSelection>emptyList(),selected);
    }
    private static void rejectFile(Path directory,JsonObject json,ExecutionPlan plan,String name)throws Exception {Path file=directory.resolve(name+".json");Files.write(file,json.toString().getBytes(StandardCharsets.UTF_8));reject(()->read(file,plan));}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception {try{action.run();throw new AssertionError("非法或不完整流体配置须拒绝");}catch(IllegalArgumentException|java.io.IOException expected){checks++;}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
