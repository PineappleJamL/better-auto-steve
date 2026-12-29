package org.betterautosteve.client;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class SerialWorkbenchCandidateTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final Endpoint IN=Endpoint.inventory("world",0,1,4,0,1,0,1);
    private static final String disposable="17:ggfab:gt.ggfab.d1:7:null";
    private static final String tool="23:gregtech:gt.metatool.01:10:compound{wear=i0;}";
    private static final String worn="23:gregtech:gt.metatool.01:10:compound{wear=i100;}";
    private static final String finalTool="23:gregtech:gt.metatool.01:10:compound{wear=i200;}";
    public static void main(String[] args)throws Exception{
        for(boolean bag:new boolean[]{true,false}){
            test(bag,tool,tool,1);
            test(bag,disposable,disposable,2);
            test(bag,disposable,tool,1);
            test(bag,tool,disposable,2);
            test(bag,tool,disposable,1);
            for(String selected:Arrays.asList(tool,disposable)){
                for(int count:new int[]{1,2}){test(bag,selected,disposable,count,true);}
            }
        }
        for(boolean storage:new boolean[]{false,true}){
            for(int runs:new int[]{1,2}){
                preserveNarrowTool(storage,runs,false);
                preserveNarrowTool(storage,runs,true);
            }
        }
        for(boolean storage:new boolean[]{false,true}){
            for(int count:new int[]{1,2}){preserveNarrowTool(storage,2,false,true,count,false);}
            preserveNarrowTool(storage,2,false,true,2,true);
        }
        test(false,tool,disposable,2,true,true);
        String key=org.betterautosteve.task.WorkbenchTransaction.toolCandidateKey(tool);
        List<Stack> tools=Arrays.asList(new Stack(tool,1,1,64),new Stack(worn,1,1,64));
        List<Integer> grid=Arrays.asList(0,1);
        if(SerialRouteWorldPort.confirmedToolLoss(grid,tools,Collections.singletonList(new Stack(finalTool,1,1,64)),key)
                ||!SerialRouteWorldPort.confirmedToolLoss(grid,tools,Collections.emptyList(),key)){
            throw new AssertionError("同类工具部分损坏时不能推断具体格子");
        }
        System.out.println("SerialWorkbenchCandidateTest: 34 scenarios passed");
    }
    private static void preserveNarrowTool(boolean storage,int runs,boolean missingLogs)throws Exception{
        preserveNarrowTool(storage,runs,missingLogs,false,runs,false);
    }
    private static void preserveNarrowTool(boolean storage,int runs,boolean missingLogs,boolean breaks,int blades,boolean heldBySibling)throws Exception{
        Map<String,Long> inputs=new LinkedHashMap<>();
        inputs.put("log",1L);inputs.put(disposable,1L);
        ExecutionPlan.Node wide=new ExecutionPlan.Node(0,"wide","board",runs,1,inputs,
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan.Node narrow=new ExecutionPlan.Node(1,"narrow","plank",1,1,inputs,
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("two-saws",Arrays.asList(wide,narrow),Arrays.asList(0,1));
        List<String> declared=new ArrayList<>(Collections.nCopies(9,null));
        declared.set(0,"log");declared.set(1,disposable);
        List<Set<String>> candidates=new ArrayList<>(Collections.nCopies(9,null));
        candidates.set(0,Collections.singleton("log"));
        candidates.set(1,new LinkedHashSet<>(Arrays.asList(disposable,tool)));
        List<WorkbenchSelection.Material> materials=Arrays.asList(
                new WorkbenchSelection.Material("log",Collections.singletonList("log"),"log"),
                new WorkbenchSelection.Material(disposable,Collections.singletonList(disposable),disposable));
        WorkbenchSelection both=WorkbenchSelection.select(wide,declared,materials,candidates);
        candidates.set(1,Collections.singleton(disposable));
        WorkbenchSelection fixed=WorkbenchSelection.select(narrow,declared,materials,candidates);
        Endpoint table=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(SerialRoute.Node.craft("first",0,runs,table),
                SerialRoute.Node.craft("last",1,1,table))).withRecipes(new SerialRecipeConfiguration(Arrays.asList(
                new SerialRecipeConfiguration.Group(0,wide.recipeKey,Collections.singletonList("first"),Collections.emptyMap()),
                new SerialRecipeConfiguration.Group(1,narrow.recipeKey,Collections.singletonList("last"),Collections.emptyMap()))));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(IN,1,Collections.singletonList(0));
        for(boolean scan:new boolean[]{true,false}){
            FakeAccess access=new FakeAccess();
            if(!missingLogs){access.bag.set(0,new Stack("log",runs+1,64,64));}
            access.bag.set(1,new Stack(disposable,blades,64,64));
            if(storage){access.values.put(IN.physicalSlotId(),new Stack(tool,1,1,64));}
            else{access.bag.set(2,new Stack(tool,1,1,64));}
            access.craftToolReturns.put(tool,breaks?new Stack(null,0,64,64):new Stack(worn,1,1,64));
            access.craftToolReturns.put(worn,new Stack(finalTool,1,1,64));
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved,null,
                    Arrays.asList(both,fixed));
            if(heldBySibling){
                ChainStock.Bag sibling=new ChainStock.Bag();
                sibling.items.put(disposable,1L);
                port.trackReservations(Collections.singletonMap("other",sibling));
            }
            if(scan){
                SerialRecipePlan.Result result=null;
                ChainStock ledger=new ChainStock();
                for(int tick=0;tick<160&&result==null;tick++){access.sequence++;result=port.pollPreflight(ledger,Collections.emptyMap());}
                if(missingLogs){
                    if(result==null||result.supplyMissing.isEmpty()||result.supplyMissing.stream().anyMatch(n->!"log".equals(n.identity))){
                        throw new AssertionError("原木短缺不能让宽格多占唯一的一次性锯");
                    }
                    return;
                }
                if(result==null||!result.supplyMissing.isEmpty()||result.recipeItems.get(0).containsKey(disposable)
                        ||result.recipeItems.get(1).getOrDefault(disposable,0L)!=1L){
                    throw new AssertionError("宽格须给后续窄格留下唯一可用锯 "+storage+" "+runs+" "+(result==null?null:result.recipeItems));
                }
            }else{
                SerialRouteRun run=new SerialRouteRun(route,port);
                for(int tick=0;tick<200&&run.running();tick++){access.sequence++;run.tick();}
                if(breaks&&(blades==1||heldBySibling)){
                    if(run.running()||!TaskFailureFeedback.from(run.status()).reason.contains("工具")
                            ||access.bag.stream().noneMatch(stack->disposable.equals(stack.item)&&stack.count==blades)){
                        throw new AssertionError("工具损坏后不能消费另一配方预留的一次性锯 "+run.status());
                    }
                    return;
                }
                if(!"COMPLETED".equals(run.status().get("phase"))||Collections.frequency(access.actions,"CRAFT")!=runs+1){
                    throw new AssertionError("按全树额度完成两个配方 "+storage+" "+runs+" "+run.status()+" "+access.actions);
                }
            }
        }
    }

    private static void test(boolean bag,String selected,String actual,int count)throws Exception{
        test(bag,selected,actual,count,false);
    }
    private static void test(boolean bag,String selected,String actual,int count,boolean both)throws Exception{
        test(bag,selected,actual,count,both,false);
    }
    private static void test(boolean bag,String selected,String actual,int count,boolean both,boolean breaks)throws Exception{
        int runs=breaks?3:2;
        Map<String,Long> inputs=new LinkedHashMap<>();
        inputs.put("log",1L);inputs.put(selected,1L);
        ExecutionPlan.Node boards=new ExecutionPlan.Node(0,"saw-boards","board",runs*4-3,4,inputs,
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("saw-boards",Collections.singletonList(boards),Collections.singletonList(0));
        List<String> declared=new ArrayList<>(Collections.nCopies(9,null));
        declared.set(0,"log");declared.set(1,selected);
        List<Set<String>> candidates=new ArrayList<>(Collections.nCopies(9,null));
        candidates.set(0,Collections.singleton("log"));
        candidates.set(1,new LinkedHashSet<>(Arrays.asList(disposable,tool)));
        WorkbenchSelection recipe=WorkbenchSelection.select(boards,declared,Arrays.asList(
                new WorkbenchSelection.Material("log",Collections.singletonList("log"),"log"),
                selected.equals(tool)?new WorkbenchSelection.Material(tool,Collections.singletonList(tool),tool,Collections.singleton(tool),true):
                new WorkbenchSelection.Material(disposable,Collections.singletonList(disposable),disposable)),candidates);
        Endpoint table=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(SerialRoute.Node.craft("craft",0,runs,table)));
        route=route.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                 new SerialRecipeConfiguration.Group(0,boards.recipeKey,Collections.singletonList("craft"),Collections.emptyMap()))));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(IN,1,Collections.singletonList(0));
        boolean enough=both||actual.equals(tool)||count==2;
        boolean useTool=actual.equals(tool)||both&&(!bag||count==1);
        String context="混合="+both+" 背包="+bag+" 书签="+selected+" 实际="+actual+" ×"+count;
        for(boolean scan:new boolean[]{true,false}){
            FakeAccess access=new FakeAccess();
            if(bag)access.bag.set(1,new Stack(actual,count,64,64));else access.values.put(IN.physicalSlotId(),new Stack(actual,count,64,64));
            if(both){
                // 耐久锯和一次性锯分处背包与仓储。背包只够第一轮时不能锁死在旧摆法。
                if(!bag){access.bag.set(1,new Stack(tool,1,1,64));}
                else{access.values.put(IN.physicalSlotId(),new Stack(tool,1,1,64));}
            }
            access.bag.set(0,new Stack("log",runs,64,64));
            access.craftToolReturns.put(tool,breaks?new Stack(null,0,64,64):new Stack(worn,1,1,64));
            access.craftToolReturns.put(worn,new Stack(finalTool,1,1,64));
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved,null,
                    Collections.singletonList(recipe));
            if(scan){
                ChainStock ledger=new ChainStock();
                SerialRecipePlan.Result result=null;
                for(int tick=0;tick<160&&result==null;tick++){access.sequence++;result=port.pollPreflight(ledger,Collections.emptyMap());}
                if(result==null||result.supplyMissing.isEmpty()!=enough){
                    throw new AssertionError("预检缺口与实有工具不符 "+context);
                }
                if(!enough){continue;}
                long cost=useTool?0L:2L;
                if(result.committedItems.getOrDefault(useTool?tool:actual,0L)!=(useTool?1:count)
                        ||result.recipeItems.get(0).getOrDefault(disposable,0L)!=cost){
                    throw new AssertionError("预留或消耗额度与实有工具不符 "+context);
                }
            }else{
                SerialRouteRun run=new SerialRouteRun(route,port);
                for(int tick=0;tick<160&&run.running();tick++){access.sequence++;run.tick();}
                if(enough?!"COMPLETED".equals(run.status().get("phase"))||Collections.frequency(access.actions,"CRAFT")!=runs
                        :!"SHORTAGE".equals(run.status().get("phase"))||!access.actions.isEmpty()){
                    throw new AssertionError("执行与预检不一致 "+context+" "+run.status()+" "+access.actions);
                }
            }
        }
    }
}
