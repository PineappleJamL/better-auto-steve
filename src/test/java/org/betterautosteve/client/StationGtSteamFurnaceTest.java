package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.Arrays;

/** 配置只认证物流端点；纯数据测试不证明真实GT机器或原生界面已通过。 */
public final class StationGtSteamFurnaceTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String GT="gregtech-steam-furnace-bronze";
    private static int checks;
    private StationGtSteamFurnaceTest(){ }
    public static void main(String[] args)throws Exception {
        Path directory=Files.createTempDirectory(Paths.get("build"),"walking-gt-station-");
        for(long amount:new long[]{0,1,3}) {
            ExecutionPlan plan=plan("selected");FurnaceSelection choice=FurnaceSelection.fromCapturedPlan(plan);
            MachineInputConfiguration input=MachineInputConfiguration.empty(plan,0).assign(5,"raw").quantity(5,amount);
            StationBindings value=StationBindings.empty(plan,"world","episode",PLAYER,0)
                    .putFurnaceConfiguration(choice,station(GT),input,Collections.singleton(6))
                    .addStorageContainer(marker()).replaceSlots(0,Role.DEPOSIT,marker(),Collections.singletonList(4));
            TaskConfiguration config=value.logisticsConfiguration();
            Endpoint from=config.bindingsFor(0,Role.INPUT).get(0),to=config.bindingsFor(0,Role.OUTPUT).get(0);
            check(from.adapter.equals(GT)&&from.slot==5&&from.side==1,"GT输入必须物理5/top1，不平移为原版0");
            check(to.adapter.equals(GT)&&to.slot==6&&to.side==0,"GT输出必须物理6/bottom0");
            check(config.bindingsFor(0,Role.BACKPACK).size()==36&&config.bindingsFor(0,Role.SOURCE).size()==27,
                    "同唯一物流入口展开整箱及完整背包");
            check(value.logisticsInputs().get(0).actualQuantity(5)==amount&&plan.steps.get(0).node.target==3,
                    "手改0/少超实际量精确保留，不改树目标");
            reject(value::furnacePermits,"旧原版FurnacePermit不得被GT库存端点扩权");
            reject(value::actualFurnacePermit,"旧原版实际许可不得被GT库存端点扩权");
            reject(value::executionConfiguration,"旧执行展开不接受GT站点");
            Path saved=StationBindings.write(directory,value);ExecutionPlan current=plan("fresh");
            StationBindings restored=read(saved,current);
            check(restored.plan==current&&restored.logisticsInputs().get(0).actualQuantity(5)==1,
                    "恢复只重绑当前完整路线，用当前配方量覆盖GT旧手动量");
            check(restored.logisticsConfiguration().bindingsFor(0,Role.OUTPUT).get(0).toData().equals(to.toData()),
                    "恢复不改变GT物理槽、类型或侧面");
            check(Integer.valueOf(4).equals(value.toData().get("baseSchema")),"显式机器编辑沿schema4保存，不借旧默认槽扩权");
            JsonObject json=JsonParser.parseString(new String(Files.readAllBytes(saved),StandardCharsets.UTF_8)).getAsJsonObject();
            json.getAsJsonArray("furnaces").get(0).getAsJsonObject().getAsJsonArray("outputSlots").set(0,new com.google.gson.JsonPrimitive(2));
            Path wrong=directory.resolve("wrong-"+amount+".json");Files.write(wrong,json.toString().getBytes(StandardCharsets.UTF_8));
            reject(()->read(wrong,current),"GT文件不得把原版输出2冒充GT6");
        }
        ExecutionPlan plan=plan("invalid");FurnaceSelection choice=FurnaceSelection.fromCapturedPlan(plan);
        StationBindings empty=StationBindings.empty(plan,"world","episode",PLAYER,0);
        for(String adapter:new String[]{GT,"minecraft-furnace","unknown-machine"}) {
            int input=adapter.equals("minecraft-furnace")?5:0,output=adapter.equals("minecraft-furnace")?6:2;
            reject(()->empty.putFurnaceConfiguration(choice,station(adapter),
                    MachineInputConfiguration.empty(plan,0).assign(input,"raw"),Collections.singleton(output)),
                    "不同机器槽图不能混用或接受未知适配器");
        }
        reject(()->empty.putFurnace(choice,station(GT)),"无显式GT输入输出编辑不能沿旧默认0/2创建站点");
        StationBindings partial=empty.putFurnaceConfiguration(choice,station(GT),
                MachineInputConfiguration.empty(plan,0),Collections.<Integer>emptySet());
        check(partial.machineInput(0).materials.isEmpty()&&partial.machineOutputSlots(0).isEmpty(),"GT空草稿不偷偷分配原版槽");
        reject(partial::logisticsConfiguration,"空草稿不能启动");
        mixedFurnaces();
        System.out.println("StationGtSteamFurnaceTest: "+checks+" checks passed");
    }
    private static void mixedFurnaces() {
        ExecutionPlan.Node first=plan("a").steps.get(0).node;
        ExecutionPlan.Node second=new ExecutionPlan.Node(2,first.recipeKey,"other-cooked",1,1,
                Collections.singletonMap("other-raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("mixed-furnaces",Arrays.asList(first,second),Arrays.asList(0,2));
        FurnaceSelection vanilla=FurnaceSelection.fromCapturedNode(plan,0),gt=FurnaceSelection.fromCapturedNode(plan,2);
        StationBindings firstBound=StationBindings.empty(plan,"world","episode",PLAYER,0).putFurnaceConfiguration(vanilla,
                station("minecraft-furnace"),MachineInputConfiguration.empty(plan,0).assign(0,"raw"),Collections.singleton(2));
        rejectUnchecked(()->firstBound.putFurnaceConfiguration(gt,station(GT),
                MachineInputConfiguration.empty(plan,2).assign(5,"other-raw"),Collections.singleton(6)),
                "同位置跨node不能同时当原版炉和GT炉");
        StationBindings value=firstBound.putFurnaceConfiguration(gt,Endpoint.block("world",0,4,4,2,GT,1,0,-1),
                MachineInputConfiguration.empty(plan,2).assign(5,"other-raw").quantity(5,2),Collections.singleton(6))
                .addStorageContainer(marker()).replaceSlots(0,Role.DEPOSIT,marker(),Collections.singletonList(3))
                .replaceSlots(2,Role.DEPOSIT,marker(),Collections.singletonList(4));
        TaskConfiguration config=value.logisticsConfiguration();
        check(config.bindingsFor(0,Role.INPUT).get(0).slot==0&&config.bindingsFor(2,Role.INPUT).get(0).slot==5,
                "完整多炉树按节点保留不同原生槽图，不能截根或全计划套一个槽图");
        check(config.endpoints().size()==67&&value.logisticsInputs().get(1).actualQuantity(5)==2,
                "共享仓储及36背包物理去重，不丢GT逐node实际预算");
    }
    private static StationBindings read(Path path,ExecutionPlan plan)throws Exception {
        return StationBindings.read(path,plan,"world","new-episode",PLAYER,0,Collections.<WorkbenchSelection>emptyList(),
                Collections.singletonList(FurnaceSelection.fromCapturedPlan(plan)));
    }
    static StationBindings configuredForHost(long amount) {
        ExecutionPlan plan=plan("host-gt",1);
        return StationBindings.empty(plan,"world","episode",PLAYER,0).putFurnaceConfiguration(
                FurnaceSelection.fromCapturedPlan(plan),station(GT),
                MachineInputConfiguration.empty(plan,0).assign(5,"raw").quantity(5,amount),Collections.singleton(6))
                .addStorageContainer(marker()).replaceSlots(0,Role.DEPOSIT,marker(),Collections.singletonList(4));
    }
    private static Endpoint station(String adapter){return Endpoint.block("world",0,2,4,2,adapter,1,0,-1);}
    private static ConfigurationDraft.Marker marker(){return new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,3,4,2,5);}
    private static ExecutionPlan plan(String snapshot) {
        return plan(snapshot,3);
    }
    private static ExecutionPlan plan(String snapshot,long target) {
        return ExecutionPlan.compile(snapshot,Collections.singletonList(new ExecutionPlan.Node(0,
                "{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}","cooked",target,1,
                Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
    }
    private interface Action {void run()throws Exception;}
    private static void reject(Action action,String message)throws Exception {
        checks++;try{action.run();}catch(IllegalArgumentException|java.io.IOException expected){return;}throw new AssertionError(message);
    }
    private static void check(boolean valid,String message){checks++;if(!valid){throw new AssertionError(message);}}
    private static void rejectUnchecked(Runnable action,String message){checks++;try{action.run();}catch(IllegalArgumentException expected){return;}throw new AssertionError(message);}
}
