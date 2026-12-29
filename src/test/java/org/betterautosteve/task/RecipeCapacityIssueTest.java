package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 按正式硫酸配方的三仓容量重现；预检只读且不能把生产承诺当作现货。 */
public final class RecipeCapacityIssueTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000012";
    private static final Endpoint SLOT=Endpoint.inventory("w",0,24,66,26,8,0,1);
    private static final Endpoint OUT=SLOT.inventorySlot(8,1,1);
    private static int checks;
    private static void check(boolean ok,String why){if(!ok){throw new AssertionError(why);}checks++;}
    private static Map<String,Long> one(String identity,long amount){return Collections.singletonMap(identity,amount);}
    private static SerialRoute route(List<Node> nodes,Group... groups){
        return new SerialRoute("w",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(Arrays.asList(groups)));
    }
    private static Group group(int id,String key,Map<String,Capacity> caps,String... ids){
        return new Group(id,key,Arrays.asList(ids),caps);
    }
    private static void acid(){
        Map<String,Long> fluids=new LinkedHashMap<>();
        fluids.put("oxygen",27000L);fluids.put("water",9000L);
        ExecutionPlan.Node acid=new ExecutionPlan.Node(6,"reaction","sulfuricacid",500,9000,one("dust",9),
                Collections.emptyMap(),fluids,Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB,false,Collections.emptyMap());
        ExecutionPlan.Node second=new ExecutionPlan.Node(7,"other","wire",1,1,one("copper",3),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("group49",Arrays.asList(acid,second),Arrays.asList(6,7));
        Address oxygen=new Address("w",0,25,66,26,0),water=new Address("w",0,25,65,26,0),out=new Address("w",0,23,66,26,0);
        Map<String,Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(SLOT,"dust"),Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.fluidKey(oxygen,"oxygen"),Capacity.fluid(8000));
        caps.put(SerialRecipeConfiguration.fluidKey(water,"water"),Capacity.fluid(8000));
        caps.put(SerialRecipeConfiguration.fluidKey(out,"sulfuricacid"),Capacity.fluid(8000));
        Map<String,Capacity> other=new LinkedHashMap<>();
        other.put(SerialRecipeConfiguration.itemKey(SLOT,"copper"),Capacity.item(64,64));
        other.put(SerialRecipeConfiguration.itemKey(OUT,"wire"),Capacity.item(64,64));
        SerialRoute route=route(Arrays.asList(new Node("powder",Kind.ITEM_INPUT,"dust",9,SLOT,null),
                new Node("oxygen",Kind.FLUID_INPUT,"oxygen",27000,null,oxygen),
                new Node("water",Kind.FLUID_INPUT,"water",9000,null,water),
                new Node("acid",Kind.FLUID_OUTPUT,"sulfuricacid",9000,null,out),
                new Node("metal",Kind.ITEM_INPUT,"copper",3,SLOT,null),new Node("wire",Kind.ITEM_OUTPUT,"wire",1,OUT,null)),
                group(6,"reaction",caps,"powder","oxygen","water","acid"),group(7,"other",other,"metal","wire"));
        List<RecipeCapacityIssue> issues=RecipeCapacityIssue.inspect(plan,route,6);
        check(issues.size()==3,"三个液仓必须分别报告");
        for(RecipeCapacityIssue issue:issues){
            check(issue.recipeId==6&&issue.fluid&&issue.input!=issue.identity.equals("sulfuricacid"),"保留配方、单位及方向");
            check(issue.capacity==8000&&issue.required==(issue.identity.equals("oxygen")?27000:9000),"缺500也需要一整份");
            String pos=issue.identity.equals("oxygen")?"(25,66,26)":issue.input?"(25,65,26)":"(23,66,26)";
            check(issue.positions.equals(Collections.singletonList(pos)),"精确坐标 "+pos);
        }
        SerialRecipePlan.Result partial=SerialRecipePlan.preflight(plan,route,one("dust",9),one("water",800));
        check(partial.capacityIssues.size()==3&&partial.runs.size()==2&&partial.missing.stream().anyMatch(m->
                "copper".equals(m.identity)&&m.amount==3),"有故障时继续核算其它分支");
        check(partial.committedItems.equals(one("dust",9))&&partial.committedFluids.equals(one("water",800)),"仅核实实物可被本树占用");
        SerialRecipePlan.Result stocked=SerialRecipePlan.preflight(plan,route,one("copper",6),one("sulfuricacid",600));
        check(stocked.capacityIssues.isEmpty()&&stocked.unverified.isEmpty()&&!stocked.runs.containsKey(6),"现货足够不阻断");
        check(stocked.committedFluids.equals(one("sulfuricacid",500))&&stocked.unassigned("sulfuricacid",true)==100
                &&stocked.unassigned("copper",false)==3,"没有缺料也保留准确占用和剩余量");
        try{SerialRecipePlan.batch(plan,route,6,1);throw new AssertionError("生产仍须严格阻断");}
        catch(IllegalArgumentException invalid){check(invalid.getMessage().contains("不足一份"),"维持原执行门槛");}
        caps.put(SerialRecipeConfiguration.fluidKey(oxygen,"oxygen"),Capacity.fluid(27000));
        caps.put(SerialRecipeConfiguration.fluidKey(water,"water"),Capacity.fluid(9000));
        caps.put(SerialRecipeConfiguration.fluidKey(out,"sulfuricacid"),Capacity.fluid(9000));
        SerialRoute enough=route.withRecipes(new SerialRecipeConfiguration(Arrays.asList(
                group(6,"reaction",caps,"powder","oxygen","water","acid"),group(7,"other",other,"metal","wire"))));
        Map<String,Long> source=new LinkedHashMap<>(one("dust",9));source.put("wire",1L);
        SerialRecipePlan.Result projected=SerialRecipePlan.preflight(plan,enough,source,fluids);
        check(projected.surplus("sulfuricacid",true)==8500&&!projected.committedFluids.containsKey("sulfuricacid"),
                "按整份补料产生的净余量只记为预计产物");
        check(stocked.surplus("sulfuricacid",true)==0&&SerialRecipePlan.calculate(plan,enough,source,fluids)
                .surplus("sulfuricacid",true)==0,"现货与执行计划不提供跨任务预计余量");
    }
    private static void absentOxygen(){
        ExecutionPlan.Node node=new ExecutionPlan.Node(7,"oxygenation","product",2,1,one("dust",1),
                Collections.emptyMap(),one("oxygen",63),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.emptyMap());
        ExecutionPlan plan=ExecutionPlan.compile("missing-oxygen-port",Collections.singletonList(node),Collections.singletonList(7));
        Map<String,Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(SLOT,"dust"),Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(OUT,"product"),Capacity.item(64,64));
        SerialRoute route=route(Arrays.asList(new Node("powder",Kind.ITEM_INPUT,"dust",1,SLOT,null),
                new Node("out",Kind.ITEM_OUTPUT,"product",1,OUT,null)),group(7,"oxygenation",caps,"powder","out"));
        SerialRecipePlan.Result result=SerialRecipePlan.preflight(plan,route,one("dust",2),one("oxygen",126));
        check(result.capacityIssues.size()==1&&result.unverified.isEmpty()&&result.missing.isEmpty(),
                "氧气在库也不能代替流体输入绑定");
        RecipeCapacityIssue issue=result.capacityIssues.get(0);
        check(issue.nodeId==null&&issue.capacity==0&&issue.positions.isEmpty()&&issue.input&&issue.fluid&&issue.required==63,
                "未授权任何氧气位置时定位所属配方，不能编造端点或误报总用量");
        check(SerialRecipePlan.preflight(plan,route,one("product",2),Collections.emptyMap()).capacityIssues.isEmpty(),
                "库存够用时不要求给跳过配方补绑");
    }
    private static void items(){
        ExecutionPlan.Node product=new ExecutionPlan.Node(0,"item","wire",3,3,one("iron",5),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("item",Collections.singletonList(product),Collections.singletonList(0));
        Endpoint other=SLOT.inventorySlot(8,2,1),alias=SLOT.inventorySlot(8,0,2);
        Map<String,Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(SLOT,"iron"),Capacity.item(64,2));
        caps.put(SerialRecipeConfiguration.itemKey(other,"iron"),Capacity.item(1,64));
        caps.put(SerialRecipeConfiguration.itemKey(OUT,"wire"),Capacity.item(2,64));
        SerialRoute route=route(Arrays.asList(new Node("a",Kind.ITEM_INPUT,"iron",1,SLOT,null),
                new Node("b",Kind.ITEM_INPUT,"iron",2,other,null),new Node("c",Kind.ITEM_INPUT,"iron",2,alias,null),
                new Node("d",Kind.ITEM_OUTPUT,"wire",3,OUT,null)),group(0,"item",caps,"a","b","c","d"));
        List<RecipeCapacityIssue> issues=RecipeCapacityIssue.inspect(plan,route,0);
        check(issues.size()==2&&issues.get(0).capacity==3&&issues.get(0).positions.size()==2,"同槽多面去重，不同槽求和");
        check(issues.get(1).capacity==2&&!issues.get(1).input&&issues.get(1).required==3,"输出取堆叠和槽上限较小值");
        caps.put(SerialRecipeConfiguration.itemKey(other,"iron"),Capacity.item(8,8));
        caps.put(SerialRecipeConfiguration.itemKey(OUT,"wire"),Capacity.item(8,8));
        SerialRoute enough=route.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group(0,"item",caps,"a","b","c","d"))));
        check(RecipeCapacityIssue.inspect(plan,enough,0).isEmpty(),"多槽足够，不能逐槽单独比较整份");
    }
    private static void shared(){
        ExecutionPlan.Node product=new ExecutionPlan.Node(0,"free","wire",1,1,Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("shared",Collections.singletonList(product),Collections.singletonList(0));
        Map<String,Capacity> caps=new LinkedHashMap<>();Map<String,Long> outputs=new LinkedHashMap<>();
        for(String identity:Arrays.asList("wire","slag")){
            outputs.put(identity,1L);caps.put(SerialRecipeConfiguration.itemKey(OUT,identity),Capacity.item(64,64));
        }
        SerialRoute.CollectionOutput collect=new SerialRoute.CollectionOutput(Arrays.asList(
                new SerialRoute.Resource(false,"wire",1),new SerialRoute.Resource(false,"slag",1)),
                Collections.singletonList(OUT),Collections.emptyList());
        SerialRoute route=route(Collections.singletonList(Node.collection("out",collect)),
                new Group(0,"free",Collections.singletonList("out"),caps,outputs,Collections.emptyMap()));
        List<RecipeCapacityIssue> issues=RecipeCapacityIssue.inspect(plan,route,0);
        check(issues.size()==2&&issues.stream().allMatch(i->i.shared),"同一收货槽无法同时容纳两种不同产物");
    }
    private static void candidate(){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"alt","wire",1,1,one("iron",5),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),1,false,Collections.singletonMap("iron",Arrays.asList("iron","alloy")),
                Collections.singletonMap("iron",one("alloy",2)));
        ExecutionPlan plan=ExecutionPlan.compile("alt",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(SLOT,"iron"),Capacity.item(2,2));
        caps.put(SerialRecipeConfiguration.alternativeItemKey(SLOT,"iron","alloy"),Capacity.item(2,2));
        caps.put(SerialRecipeConfiguration.itemKey(OUT,"wire"),Capacity.item(64,64));
        SerialRoute route=route(Arrays.asList(new Node("a",Kind.ITEM_INPUT,"iron",5,SLOT,null),
                new Node("b",Kind.ITEM_OUTPUT,"wire",1,OUT,null)),group(0,"alt",caps,"a","b"));
        check(RecipeCapacityIssue.inspect(plan,route,0).isEmpty(),"合法候选按原生用量可放下时不报容量不足");
        SerialRecipePlan.Result result=SerialRecipePlan.preflight(plan,route,one("alloy",2),Collections.emptyMap());
        check(result.capacityIssues.isEmpty()&&result.unverified.isEmpty()&&result.missing.isEmpty(),"已批准候选可以完成生产");
        SerialRecipeConfiguration.SlotCandidates choices=new SerialRecipeConfiguration.SlotCandidates(0,"a",true,false,SLOT,null,
                Arrays.asList(new SerialRecipeConfiguration.Candidate(false,"iron",5,"NEI",true),
                        new SerialRecipeConfiguration.Candidate(false,"alloy",2,"NEI",true)));
        SerialRoute explicit=route.withRecipes(new SerialRecipeConfiguration(route.recipes.groups,Collections.singletonList(choices)));
        check(SerialRecipePlan.preflight(plan,explicit,one("alloy",2),Collections.emptyMap()).unverified.isEmpty(),
                "冻结逐槽可用候选后能按原配方投收");
        caps.remove(SerialRecipeConfiguration.itemKey(OUT,"wire"));
        SerialRoute unknown=route.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group(0,"alt",caps,"a","b")),
                Collections.singletonList(choices)));
        SerialRecipePlan.Result pending=SerialRecipePlan.preflight(plan,unknown,one("alloy",2),Collections.emptyMap());
        check(pending.capacityIssues.isEmpty()&&pending.unverified.containsKey(0),"逐槽投入可用仍要核验输出，未采样不等于零容量");
        caps.put(SerialRecipeConfiguration.itemKey(OUT,"wire"),Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.alternativeItemKey(SLOT,"iron","alloy"),Capacity.item(1,1));
        SerialRoute small=route.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group(0,"alt",caps,"a","b")),
                Collections.singletonList(choices)));
        SerialRecipePlan.Result invalid=SerialRecipePlan.preflight(plan,small,one("alloy",2),Collections.emptyMap());
        check(invalid.capacityIssues.size()==1&&invalid.unverified.isEmpty(),"同一个已证容量问题不再附加待核实");
        check(invalid.committedItems.equals(one("alloy",2))&&invalid.missing.isEmpty(),"容量不足也要认领可确定的合法候选实物");
        check(SerialRecipePlan.supplyUnits(recipe,small,small.nodes.get(0)).isEmpty(),"容量不足不能公开为可投入候选");
        Map<String,Long> required=new LinkedHashMap<>(one("iron",5));required.put("copper",4L);
        ExecutionPlan.Node mixed=new ExecutionPlan.Node(0,"alt","wire",1,1,required,Collections.emptyMap(),Collections.emptyMap(),
                Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,
                recipe.verifiedItemAlternatives,recipe.verifiedAlternativeAmounts);
        ExecutionPlan both=ExecutionPlan.compile("mixed",Collections.singletonList(mixed),Collections.singletonList(0));
        Endpoint extra=SLOT.inventorySlot(8,2,1);
        caps.put(SerialRecipeConfiguration.itemKey(extra,"copper"),Capacity.item(64,64));
        SerialRecipeConfiguration.SlotCandidates copper=new SerialRecipeConfiguration.SlotCandidates(0,"c",true,false,extra,null,
                Collections.singletonList(new SerialRecipeConfiguration.Candidate(false,"copper",4,"NEI",true)));
        SerialRoute two=route(Arrays.asList(small.nodes.get(0),new Node("c",Kind.ITEM_INPUT,"copper",4,extra,null),small.nodes.get(1)),
                group(0,"alt",caps,"a","c","b"));
        two=two.withRecipes(two.recipes.withSlotCandidates(Arrays.asList(choices,copper)));
        Map<String,Long> stock=new LinkedHashMap<>(one("alloy",2));stock.put("copper",1L);
        SerialRecipePlan.Result partial=SerialRecipePlan.preflight(both,two,stock,Collections.emptyMap());
        check(partial.capacityIssues.size()==1&&partial.unverified.isEmpty()&&partial.committedItems.equals(stock)
                &&partial.missing.size()==1&&partial.missing.get(0).identity.equals("copper")&&partial.missing.get(0).amount==3,
                "第一槽容量异常时仍需核对同配方的第二槽实物和实际缺口");
        try{SerialRecipePlan.calculate(both,two,stock,Collections.emptyMap());throw new AssertionError("不可绕过逐槽执行授权");}
        catch(SerialRecipePlan.BindingFailure failure){check(failure.getMessage().contains("容量"),"实际执行仍拒绝容量不足");}
    }
    public static void main(String[] args){
        acid();items();shared();candidate();
        absentOxygen();
        System.out.println("RecipeCapacityIssueTest: "+checks+" checks passed");
    }
}
