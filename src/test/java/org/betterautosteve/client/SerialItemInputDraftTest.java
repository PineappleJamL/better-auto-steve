package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteStore;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SerialItemInputDraftTest {
    private static int checks;
    private static Endpoint slot(int index){return Endpoint.inventory("world",0,1,64,1,10,index,2);}
    private static Node input(String id,int index,String identity,long amount){
        return new Node(id,Kind.ITEM_INPUT,identity,amount,slot(index),null);
    }
    public static void main(String[] args)throws Exception{
        Map<String,Long> required=new LinkedHashMap<>();
        required.put("copper",8L);
        required.put("iron",1L);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"machine","product",4,1,
                required,Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(recipe),Collections.singletonList(0));
        Node first=input("main",6,"copper",3);
        Node output=new Node("out",Kind.ITEM_OUTPUT,"product",1,slot(9),null);
        List<Node> nodes=Arrays.asList(first,input("main~slot1",4,"iron",1),input("main~slot2",2,"copper",3),
                input("main~slot3",0,"copper",2),output);
        Map<String,Capacity> capacities=new LinkedHashMap<>();
        for(Node node:nodes){capacities.put(SerialRecipeConfiguration.itemKey(node.item,node.identity),Capacity.item(64,node.item.slot==2?7:64));}
        Group group=new Group(0,"machine",Arrays.asList("main","main~slot1","main~slot2","main~slot3","out"),capacities);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,nodes)
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        SerialRoute normalized=SerialRecipeConfiguration.normalize(plan,route);
        check(normalized.nodes.get(0).amount==3&&normalized.nodes.get(2).amount==3&&normalized.nodes.get(3).amount==2,
                "保存后同料 8 件按绑定先后分配 3、3、2");
        SerialRecipePlan.Batch batch=SerialRecipePlan.batch(plan,normalized,0,4);
        check(batch.runs==4,"单个铜槽容量有限，允许由其它已绑定槽承担同批需求");
        long copper=0,iron=0;
        for(Node node:batch.nodes){
            if(!node.kind.input()){continue;}
            check(node.amount>0&&node.amount<=(node.item.slot==2?7:64),"执行只投正数且不超当前槽证限");
            if(node.identity.equals("copper")){copper+=node.amount;}else if(node.identity.equals("iron")){iron+=node.amount;}
        }
        check(copper==32&&iron==4,"按实际份数分配投入，不能重算多槽材料");
        check(SerialRecipeEditor.visible(route,0,null).nodes.equals(Arrays.asList(first,output)),"一个输入节点只显示一次");
        SerialItemInputDraft original=new SerialItemInputDraft(route,0,first,required);
        SerialItemInputDraft draft=original.forMachine(slot(0));
        check(draft.nodes().size()==4&&draft.bound(0).amount==2,"原机器保留绑定次序和实际数量");
        Endpoint other=Endpoint.inventory("world",0,2,64,1,10,0,2);
        check(original.forMachine(other).nodes().isEmpty(),"换机后重新选槽");
        reject(()->draft.bind(other,"copper"),"一个输入节点只绑定一台机器");
        reject(()->draft.bind(slot(3),"tin"),"拒绝配方外物品");
        SerialItemInputDraft spare=original.forMachine(slot(0));
        spare.bind(slot(2),"iron");
        check(spare.bound(4).amount==1&&spare.bound(2).amount==0&&spare.nodes().size()==4,
                "需求一件可指定多个位置，预览不能重复计算");
        reject(()->draft.bind(slot(2),"tin"),"错误材料不替换原有槽位");
        check(draft.bound(2).identity.equals("copper"),"失败时保留原绑定");
        draft.unbind(6);
        check(draft.bound(2).amount==4&&draft.bound(0).amount==4,"解绑后均分");
        check(original.bound(6).amount==3&&original.bound(0).amount==2,"退出窗口不影响进入时的绑定");
        draft.bind(slot(6),"copper");
        check(draft.bound(6).amount==2&&draft.bound(0).amount==3,"重新绑定按最新顺序分余数");
        draft.bind(slot(4),"copper");
        check(draft.bound(4).amount==2&&draft.nodes().get(3).item.slot==4,"更换物品后排入新物品末位");
        draft.bind(slot(6),"iron");
        SerialRoute replaced=SerialRecipeEditor.associate(plan,draft.apply(route),0,group.nodeIds);
        check(replaced.nodes.size()==5&&replaced.nodes.get(0).item.slot==2&&replaced.nodes.get(4)==output,"重编保留主 ID 和后续步骤");
        SerialRoute moved=SerialRecipeEditor.move(replaced,"main",1);
        check(moved.nodes.get(0)==output&&moved.nodes.get(1).item.slot==2&&moved.nodes.get(4).item.slot==6,"整组调整顺序");
        check(SerialEditorDraft.sameRoute(moved,SerialEditorDraft.orderOnto(replaced,moved)),"确认排序时每个子槽只出现一次");
        SerialRoute removed=SerialRouteGraph.replace(route,first,null);
        check(removed.nodes.equals(Collections.singletonList(output))&&removed.recipes.group(0).nodeIds.equals(Collections.singletonList("out")),
                "删除输入节点时清除关联子槽和分组");
        SerialItemInputDraft added=new SerialItemInputDraft(removed,0,new Node("new",Kind.ITEM_INPUT,null,0,null,null),required);
        reject(()->added.apply(removed),"空输入不允许保存");
        added.bind(slot(5),"iron");
        check(added.apply(removed).nodes.get(1).amount==1,"新增节点自动填入需求");
        Path directory=Files.createTempDirectory(Paths.get("build"),"item-input-");
        SerialRouteStore.write(directory,plan,normalized);
        SerialRoute restored=SerialRouteStore.read(directory,plan,route.worldKey,route.playerUuid,route.dimension);
        check(SerialEditorDraft.sameRoute(normalized,restored)&&SerialRecipeEditor.visible(restored,0,null).nodes.size()==2,
                "读回保留完整绑定和单节点展示");
        ExecutionPlan.Node alternatives=new ExecutionPlan.Node(0,"machine","product",1,1,required,Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),1,false,Collections.singletonMap("copper",Arrays.asList("small","large","copper")));
        ExecutionPlan alternativePlan=ExecutionPlan.compile("alts",Collections.singletonList(alternatives),Collections.singletonList(0));
        for(Node node:nodes){
            if(!node.identity.equals("copper")){continue;}
            capacities.put(SerialRecipeConfiguration.alternativeItemKey(node.item,"copper","small"),Capacity.item(64,node.item.slot==2?2:64));
            capacities.put(SerialRecipeConfiguration.alternativeItemKey(node.item,"copper","large"),Capacity.item(64,64));
        }
        Map<String,Long> stock=new LinkedHashMap<>();
        stock.put("small",8L);stock.put("large",8L);stock.put("iron",1L);
        SerialRoute withAlts=route.withRecipes(route.recipes.withGroup(group.withCapacities(capacities)));
        SerialRecipePlan.Batch chosen=SerialRecipePlan.calculate(alternativePlan,withAlts,stock,Collections.emptyMap()).batches.get(0);
        long used=0;
        for(Node node:chosen.nodes){
            if(!node.kind.input()||node.identity.equals("iron")){continue;}
            check(node.identity.equals("small")&&node.amount<=(node.item.slot==2?2:64),"合法候选按每槽证限动态分配");
            used+=node.amount;
        }
        check(used==8&&chosen.machineItemUse.get("copper").equals(Collections.singletonMap("small",8L)),
                "先尝试有足够总容量的首个候选，确认额度按候选完整份量扣减");
        System.out.println("SerialItemInputDraftTest: "+checks+" checks");
    }
    private static void check(boolean ok,String why){checks++;if(!ok){throw new AssertionError(why);}}
    private static void reject(Runnable action,String why){
        try{action.run();}catch(IllegalArgumentException expected){checks++;return;}
        throw new AssertionError(why);
    }
}
