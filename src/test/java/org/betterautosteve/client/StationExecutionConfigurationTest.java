package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskConfiguration.Binding;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

public final class StationExecutionConfigurationTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    public static void main(String[] args)throws Exception {
        ExecutionPlan.Node node=node(7,Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList());
        ExecutionPlan plan=ExecutionPlan.compile("frozen",Collections.singletonList(node),Collections.singletonList(7));
        StationBindings empty=StationBindings.empty(plan,"world","episode",PLAYER,0);
        reject(()->convert(empty),"缺少来源、去向和工作台必须拒绝");
        StationBindings source=empty.replaceSlots(7,Role.SOURCE,marker(1),Arrays.asList(0,1));
        reject(()->convert(source),"只有来源不能构造执行配置");
        StationBindings slots=source.replaceSlots(7,Role.DEPOSIT,marker(1),numbers(27));
        reject(()->convert(slots),"来源与去向齐备仍必须有认证工作台");
        WorkbenchSelection choice=choice(node);
        Endpoint station=Endpoint.block("world",0,2,4,2,"minecraft-workbench",1,0,-1);
        StationBindings noDeposit=source.putWorkbench(choice,station);
        reject(()->convert(noDeposit),"工作台不能代替成品去向");
        StationBindings noSource=empty.replaceSlots(7,Role.DEPOSIT,marker(1),numbers(27)).putWorkbench(choice,station);
        reject(()->convert(noSource),"成品去向不能代替材料来源");
        StationBindings saved=slots.putWorkbench(choice,station);
        Map<String,Object> before=saved.toData();
        TaskConfiguration converted=convert(saved);
        check(converted.worldKey.equals("world")&&converted.bindingRevision==saved.revision,"执行配置保持世界及绑定修订");
        check(saved.plan==plan&&plan.steps.get(0).node.target==5&&plan.steps.get(0).node.outputPerRun==1,"不改变冻结计划路线、数量或产率");
        check(converted.bindingsFor(7,Role.SOURCE).size()==2&&converted.bindingsFor(7,Role.DEPOSIT).size()==27,"完整保留用户明确选择的范围，不扩大来源");
        for(int index=0;index<saved.bindings.size();index++){
            check(converted.bindings.get(index).toData().equals(saved.bindings.get(index).toData()),"原始角色与端点顺序保持");
        }
        List<Endpoint> input=converted.bindingsFor(7,Role.INPUT),output=converted.bindingsFor(7,Role.OUTPUT);
        check(input.size()==1&&output.size()==1&&input.get(0).toData().equals(station.toData())
                &&output.get(0).toData().equals(station.toData()),"工作台输入输出使用同一非持久端点别名");
        List<Endpoint> backpack=converted.bindingsFor(7,Role.BACKPACK);
        check(backpack.size()==36,"必须扫描全部36主背包槽");
        for(int index=0;index<36;index++){
            Endpoint endpoint=backpack.get(index);
            check(endpoint.location==TaskConfiguration.Location.PLAYER&&endpoint.slot==index&&endpoint.playerUuid.equals(PLAYER)
                    &&endpoint.worldKey.equals("world")&&endpoint.dimension==0&&endpoint.adapter.equals("player-main")
                    &&endpoint.adapterVersion==1&&endpoint.side==-1,"背包端点身份与范围精确");
        }
        check(converted.endpoints().size()==64,"同箱跨角色和工作台输入输出物理槽去重");
        check(selected(saved)==choice,"唯一工作台选择保持原认证纯数据");
        check(saved.toData().equals(before)&&Boolean.FALSE.equals(before.get("executable"))&&Boolean.FALSE.equals(before.get("autoStart")),"转换不修改保存配置或授予自启标志");
        check(convert(saved)!=converted&&convert(saved).toData().equals(converted.toData()),"重复转换只有等价纯配置，不生成任务或库存事实");
        for(Binding binding:converted.bindings){check(binding.stepNodeId==7,"自动生成角色仍绑定原步骤");}

        ExecutionPlan.Node second=node(8,Collections.<String,Long>emptyMap(),Collections.singletonList(7));
        ExecutionPlan multi=ExecutionPlan.compile("multi",Arrays.asList(node,second),Collections.singletonList(8));
        reject(()->convert(StationBindings.empty(multi,"world","episode",PLAYER,0)),"未认证多步骤明确拒绝，不能截断计划");
        ExecutionPlan.Node returning=node(7,Collections.singletonMap("tool",1L),Collections.<Integer>emptyList());
        ExecutionPlan returns=ExecutionPlan.compile("returns",Collections.singletonList(returning),Collections.singletonList(7));
        reject(()->convert(StationBindings.empty(returns,"world","episode",PLAYER,0)),"未认证返还配方明确拒绝，不能删掉返还要求");
        reject(()->selected(empty),"无认证工作台时不能返回空选择冒充通过");
        reject(()->selected(StationBindings.empty(multi,"world","episode",PLAYER,0)),"选择接口同样拒绝多步骤");

        StationBindings chain=StationBindings.empty(multi,"world","episode",PLAYER,0);
        for(ExecutionPlan.Step step:multi.steps){
            chain=chain.replaceSlots(step.node.id,Role.SOURCE,marker(1),Arrays.asList(0,1))
                    .replaceSlots(step.node.id,Role.DEPOSIT,marker(1),numbers(27));
        }
        final StationBindings missingSecond=chain.putWorkbench(choice,station);
        reject(()->convert(missingSecond),"B缺工作台拒绝整计划，不先执行A");
        chain=missingSecond.putWorkbench(choice(second),Endpoint.block("world",0,3,4,2,"minecraft-workbench",1,0,-1));
        TaskConfiguration serial=convert(chain);
        check(serial.endpoints().size()==65,"两步骤共享箱和背包按物理槽去重，两个工作台独立");
        check(chain.plan==multi&&multi.steps.get(0).node.target==5&&multi.steps.get(1).node.target==5,"多步骤保持原树路线与每节点数量");
        for(ExecutionPlan.Step step:multi.steps){
            check(serial.bindingsFor(step.node.id,Role.BACKPACK).size()==36&&serial.bindingsFor(step.node.id,Role.INPUT).size()==1
                    &&serial.bindingsFor(step.node.id,Role.OUTPUT).size()==1,"每一步单独完整展开执行绑定");
        }
        final StationBindings noSecondSource=chain.replaceSlots(8,Role.SOURCE,marker(1),Collections.<Integer>emptyList());
        reject(()->convert(noSecondSource),"B缺来源拒绝整计划，不能借用A来源");
        final StationBindings noSecondDeposit=chain.replaceSlots(8,Role.DEPOSIT,marker(1),Collections.<Integer>emptyList());
        reject(()->convert(noSecondDeposit),"B缺去向拒绝整计划，不能借用A去向");
        reject(()->selected(missingSecond),"旧单选接口不能把多步骤截为首节点");

        // 同台仍逐节点保存不同九格和许可；只合并物理扫描范围，不合并配方身份。
        Map<String,Long> secondInputs=new LinkedHashMap<String,Long>();
        secondInputs.put("input",8L);secondInputs.put("binder",1L);
        ExecutionPlan.Node sharedSecond=new ExecutionPlan.Node(8,"recipe-8","final",5,1,secondInputs,
                Collections.<String,Long>emptyMap(),Collections.singletonList(7),true);
        ExecutionPlan sharedPlan=ExecutionPlan.compile("shared",Arrays.asList(node,sharedSecond),Collections.singletonList(8));
        List<String> secondGrid=new ArrayList<String>(Collections.nCopies(9,"input"));secondGrid.set(4,"binder");
        WorkbenchSelection sharedChoice=WorkbenchSelection.select(sharedSecond,secondGrid,Arrays.asList(
                new WorkbenchSelection.Material("input",Collections.singletonList("input"),"input"),
                new WorkbenchSelection.Material("binder",Collections.singletonList("binder"),"binder")));
        StationBindings shared=StationBindings.empty(sharedPlan,"world","episode",PLAYER,0);
        for(ExecutionPlan.Step step:sharedPlan.steps){
            shared=shared.replaceSlots(step.node.id,Role.SOURCE,marker(1),Arrays.asList(0,1))
                    .replaceSlots(step.node.id,Role.DEPOSIT,marker(1),numbers(27));
        }
        shared=shared.putWorkbench(choice,station).putWorkbench(sharedChoice,station);
        Map<String,Object> sharedBefore=shared.toData();
        TaskConfiguration sharedConfiguration=convert(shared);
        check(shared.workbenches.size()==2&&shared.workbenchChoices().size()==2,"同台保存两份逐节点工作台绑定和布局");
        check(sharedConfiguration.endpoints().size()==64&&serial.endpoints().size()==65,"同台只去重一个物理端点：65变64");
        for(ExecutionPlan.Step step:sharedPlan.steps){
            check(sharedConfiguration.bindingsFor(step.node.id,Role.INPUT).get(0).physicalSlotId().equals(station.physicalSlotId())
                    &&sharedConfiguration.bindingsFor(step.node.id,Role.OUTPUT).get(0).physicalSlotId().equals(station.physicalSlotId())
                    &&sharedConfiguration.bindingsFor(step.node.id,Role.BACKPACK).size()==36
                    &&sharedConfiguration.bindingsFor(step.node.id,Role.SOURCE).size()==2
                    &&sharedConfiguration.bindingsFor(step.node.id,Role.DEPOSIT).size()==27,"共享物理台不删除各节点角色或借用其他节点范围");
        }
        List<TaskRuntime.WorkbenchPermit> permits=shared.workbenchPermits();
        check(permits.size()==2&&permits.get(0).nodeId==7&&permits.get(1).nodeId==8
                &&permits.get(0).station.physicalSlotId().equals(permits.get(1).station.physicalSlotId()),"同台保留两份按节点排序的独立许可");
        check(permits.get(0).grid.equals(choice.grid)&&permits.get(1).grid.equals(sharedChoice.grid)
                &&!permits.get(0).grid.equals(permits.get(1).grid)&&permits.get(1).inputs.equals(secondInputs)
                &&permits.get(0).recipeKey.equals(node.recipeKey)&&permits.get(1).recipeKey.equals(sharedSecond.recipeKey),"各许可保持自己的九格、材料及配方身份");
        check(shared.plan==sharedPlan&&shared.toData().equals(sharedBefore)
                &&sharedPlan.steps.get(0).node.target==5&&sharedPlan.steps.get(1).node.target==5,"同台转换保持原树数量且不修改保存配置");

        StationBindings budget=empty.replaceSlots(7,Role.DEPOSIT,marker(100),Collections.singletonList(0)).putWorkbench(choice,station);
        for(int box=0;box<8;box++){budget=budget.replaceSlots(7,Role.SOURCE,marker(100+box),numbers(27));}
        budget=budget.replaceSlots(7,Role.SOURCE,marker(108),numbers(3));
        check(convert(budget).endpoints().size()==256,"含36背包及工作台的256物理槽总预算边界接受");
        StationBindings oversized=budget.replaceSlots(7,Role.SOURCE,marker(108),numbers(4));
        reject(()->convert(oversized),"不能截断超过扫描预算的用户范围");
        check(oversized.bindings.size()==221,"拒绝后用户范围完整保留");
        System.out.println("StationExecutionConfigurationTest: "+checks+" checks");
    }
    private static TaskConfiguration convert(StationBindings value)throws Exception {
        return (TaskConfiguration)invoke(value,"executionConfiguration");
    }
    private static WorkbenchSelection selected(StationBindings value)throws Exception {
        return (WorkbenchSelection)invoke(value,"workbenchChoice");
    }
    private static Object invoke(StationBindings value,String method)throws Exception {
        try{return StationBindings.class.getMethod(method).invoke(value);}
        catch(InvocationTargetException error){if(error.getCause() instanceof Exception){throw (Exception)error.getCause();}throw error;}
    }
    private static ExecutionPlan.Node node(int id,Map<String,Long> returns,List<Integer> dependencies){
        return new ExecutionPlan.Node(id,"recipe-"+id,"output",5,1,Collections.singletonMap("input",9L),returns,dependencies,true);
    }
    private static ConfigurationDraft.Marker marker(int x){return new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,x,4,2,5);}
    private static List<Integer> numbers(int count){List<Integer> result=new ArrayList<Integer>();for(int index=0;index<count;index++){result.add(index);}return result;}
    private static WorkbenchSelection choice(ExecutionPlan.Node node)throws Exception {
        return WorkbenchSelection.select(node,Collections.nCopies(9,"original"),Collections.singletonList(new WorkbenchSelection.Material("input",Collections.singletonList("original"),"original")));
    }
    private interface Action {void run()throws Exception;}
    private static void reject(Action action,String message)throws Exception {try{action.run();throw new AssertionError(message);}catch(IllegalArgumentException expected){checks++;}}
    private static void check(boolean condition,String message){if(!condition){throw new AssertionError(message);}checks++;}
}
