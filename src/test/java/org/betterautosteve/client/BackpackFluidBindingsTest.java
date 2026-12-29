package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.MachineInputConfiguration;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;

/** 仅验证配置授权与保存协议，不证明真实流体端口或游戏界面。 */
public final class BackpackFluidBindingsTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private BackpackFluidBindingsTest() { }
    public static void main(String[] args)throws Exception {
        ExecutionPlan plan=plan();StationBindings empty=StationBindings.empty(plan,"world","episode",PLAYER,0);
        StationBindings output=empty.putFluidPort(0,TaskConfiguration.Role.OUTPUT,WATER,address(1));
        check(output.backpackConfiguredNodeIds().equals(Collections.singletonList(0)),"纯流体输出端口授予当前节点配置范围");
        TaskConfiguration configuration=output.backpackExecutionBindings().backpackConfiguration();
        check(configuration.bindingsFor(0,TaskConfiguration.Role.BACKPACK).size()==36&&configuration.backpackOutput,"纯流体仅端口与完整36背包，不虚构机器库存布局");
        check(configuration.bindingsFor(0,TaskConfiguration.Role.DEPOSIT).isEmpty(),"流体产物不配置接收容器");
        reject(()->empty.putFluidPort(0,TaskConfiguration.Role.OUTPUT,STEAM,address(1)));
        reject(()->empty.putFluidPort(1,TaskConfiguration.Role.OUTPUT,WATER,address(1)));
        StationBindings source=empty.putFluidPort(1,TaskConfiguration.Role.SOURCE,WATER,address(3));
        check(source.backpackConfiguredNodeIds().isEmpty(),"共享储液来源不授予机器执行范围");
        StationBindings chain=output.putFluidPort(1,TaskConfiguration.Role.INPUT,WATER,address(2))
                .putFluidPort(1,TaskConfiguration.Role.OUTPUT,STEAM,address(2));
        check(chain.backpackConfiguration().fluidBindings.size()==3,"预装或上游流体允许无SOURCE，有INPUT及OUTPUT");
        reject(()->chain.removeFluidPort(1,TaskConfiguration.Role.INPUT,WATER,address(2)).backpackConfiguration());
        reject(()->chain.removeFluidPort(1,TaskConfiguration.Role.OUTPUT,STEAM,address(2)).backpackConfiguration());
        StationBindings withSource=chain.putFluidPort(1,TaskConfiguration.Role.SOURCE,WATER,address(3));
        StationBindings removed=withSource.removeNodeStation(1);
        check(removed.fluidBindings.size()==2&&removed.fluidBindings.stream().anyMatch(binding->binding.role==TaskConfiguration.Role.SOURCE),"移除机器撤销INPUT与OUTPUT，保留共享SOURCE");
        check(chain.putFluidPort(0,TaskConfiguration.Role.OUTPUT,WATER,address(4)).fluidBindings.size()==3,"更换输出端口不叠加授权");
        Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports")),"backpack-fluid-bindings-");
        Path saved=StationBindings.write(directory,chain);
        StationBindings restored=read(saved,plan);
        check(restored.backpackConfiguration().toData().equals(chain.backpackConfiguration().toData()),"新协议无需物品机器布局资格，严格恢复纯流体链");
        JsonObject json=JsonParser.parseString(new String(Files.readAllBytes(saved),StandardCharsets.UTF_8)).getAsJsonObject();
        check(json.get("schema").getAsInt()==13,"流体产物显式新格式");
        JsonObject old=json.deepCopy();old.addProperty("schema",old.get("fluidBaseSchema").getAsInt());old.remove("fluidBaseSchema");
        rejectFile(directory,old,plan,"downgrade");
        JsonObject wrong=json.deepCopy();wrong.getAsJsonObject("plan").getAsJsonArray("nodes").get(0).getAsJsonObject().addProperty("outputKind","ITEM_COUNT");
        rejectFile(directory,wrong,plan,"wrong-unit");
        Path scoped=StationBindings.write(directory,output.backpackExecutionBindings());
        check(read(scoped,plan).backpackConfiguredNodeIds().equals(Collections.singletonList(0)),"部分配置保存不扩大其它节点执行许可");
        mixedNeedsItemLayout();
        System.out.println("BackpackFluidBindingsTest: "+checks+" checks passed");
    }
    private static void mixedNeedsItemLayout(){
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"mix",WATER,1000,1000,Collections.singletonMap("dust",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan plan=ExecutionPlan.compile("mixed",Collections.singletonList(node),Collections.singletonList(0));
        StationBindings fluid=StationBindings.empty(plan,"world","episode",PLAYER,0).putFluidPort(0,TaskConfiguration.Role.OUTPUT,WATER,address(1));
        reject(fluid::backpackConfiguration);
        StationBindings mixed=fluid.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(plan,0),TaskConfiguration.Endpoint.inventory("world",0,1,4,2,2,0,1),2,Arrays.asList(0,1),MachineInputConfiguration.empty(plan,0).assign(0,"dust"),Collections.emptySet());
        check(mixed.backpackConfiguration().bindingsFor(0,TaskConfiguration.Role.INPUT).size()==1&&mixed.backpackConfiguration().bindingsFor(0,TaskConfiguration.Role.OUTPUT).isEmpty(),"混合物品投入需要真实布局，流体输出不强迫物品检测槽");
    }
    private static ExecutionPlan plan(){
        return ExecutionPlan.compile("snapshot",Arrays.asList(new ExecutionPlan.Node(0,"produce",WATER,1000,1000,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB),new ExecutionPlan.Node(1,"consume",STEAM,1000,1000,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap(WATER,1000L),Collections.singletonList(0),true,ExecutionPlan.OutputKind.FLUID_MB)),Collections.singletonList(1));
    }
    private static GenericFluidPort.Address address(int x){return new GenericFluidPort.Address("world",0,x,4,2,1);}
    private static StationBindings read(Path path,ExecutionPlan plan)throws Exception{return StationBindings.read(path,plan,"world","next",PLAYER,0,Collections.emptyList(),Collections.emptyList(),Collections.emptyList());}
    private static void rejectFile(Path dir,JsonObject json,ExecutionPlan plan,String name)throws Exception{Path path=dir.resolve(name+".json");Files.write(path,json.toString().getBytes(StandardCharsets.UTF_8));reject(()->read(path,plan));}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action){try{action.run();}catch(IllegalArgumentException|IllegalStateException|java.io.IOException expected){checks++;return;}catch(Exception error){throw new AssertionError(error);}throw new AssertionError("不完整或错误流体授权必须拒绝");}
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
}
