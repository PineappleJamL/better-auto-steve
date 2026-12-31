package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SupplyLink;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 配置按树内材料共享来源，实际补料仍以当前消费槽、原生单份量和余量为准。 */
final class SupplyMaterial {
    final String identity;
    final boolean fluid,configured;
    final int recipeId;
    final long amount,required;
    final boolean catalyst;
    final Map<String,Long> outputs;

    SupplyMaterial(String identity,boolean fluid,int recipeId,long amount,Map<String,Long> outputs,boolean configured){
        this(identity,fluid,recipeId,amount,outputs,configured,amount,false);
    }
    SupplyMaterial(String identity,boolean fluid,int recipeId,long amount,Map<String,Long> outputs,boolean configured,
            long required,boolean catalyst){
        this.required=required;
        this.catalyst=catalyst;
        this.identity=identity;
        this.fluid=fluid;
        this.recipeId=recipeId;
        this.amount=amount;
        this.outputs=Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
        this.configured=configured;
    }

    private static String key(String identity,boolean fluid){return (fluid?"f:":"i:")+identity;}

    private static boolean stockOnly(ExecutionPlan plan,String identity,boolean fluid){
        // 只读投影把普通叶子也列为现货，只有严格计划才能确认零保底概率产物。
        return !fluid&&!plan.configurationOnly&&plan.stockOnlyItem(identity);
    }

    private static boolean matches(ExecutionPlan.Node recipe,String identity,boolean fluid){
        return recipe!=null&&recipe.output.equals(identity)&&fluid==(recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB);
    }

    static List<SupplyMaterial> all(ExecutionPlan plan,SerialRoute route){
        return all(plan,route,Collections.emptyList());
    }

    static List<SupplyMaterial> all(ExecutionPlan plan,SerialRoute route,List<WorkbenchSelection> workbenches){
        Map<String,SupplyMaterial> materials=new LinkedHashMap<>();
        for(ExecutionPlan.Step step:plan.treeSteps){
            addInputs(plan,route,step.node,false,materials,workbenches);
            addInputs(plan,route,step.node,true,materials,workbenches);
        }
        return Collections.unmodifiableList(new ArrayList<>(materials.values()));
    }

    /** 标记和快捷入口按当前父配方核对，不采用整树批量检索时汇总的候选。 */
    static List<SupplyMaterial> forConsumer(ExecutionPlan plan,SerialRoute route,ExecutionPlan.Node owner,
            List<WorkbenchSelection> workbenches){
        Map<String,SupplyMaterial> materials=new LinkedHashMap<>();
        addInputs(plan,route,owner,false,materials,workbenches);
        addInputs(plan,route,owner,true,materials,workbenches);
        return Collections.unmodifiableList(new ArrayList<>(materials.values()));
    }

    private static void addInputs(ExecutionPlan plan,SerialRoute route,ExecutionPlan.Node owner,boolean fluid,
            Map<String,SupplyMaterial> materials,List<WorkbenchSelection> workbenches){
        Map<String,Long> inputs=fluid?owner.fluidInputsMbPerRun:owner.inputsPerRun;
        Map<String,List<String>> alternatives=fluid?owner.verifiedFluidAlternatives:owner.verifiedItemAlternatives;
        for(Map.Entry<String,Long> input:inputs.entrySet()){
            String bound=input.getKey();
            if(stockOnly(plan,bound,fluid)){continue;}
            Map<String,Long> choices=new LinkedHashMap<>();
            choices.put(bound,input.getValue());
            if(!fluid){
                for(String actual:gridUnits(owner,bound,workbenches).keySet()){
                    if(!stockOnly(plan,actual,false)){choices.put(actual,input.getValue());}
                }
            }
            for(String actual:alternatives.getOrDefault(bound,Collections.emptyList())){
                if(!stockOnly(plan,actual,fluid)){
                    choices.put(actual,fluid?owner.alternativeFluidAmount(bound,actual):owner.alternativeItemAmount(bound,actual));
                }
            }
            if(choices.size()>1){filterMachineUnits(owner,route,bound,fluid,choices);}
            boolean leaf=true;
            for(int id:owner.dependencies){
                if(matches(SerialRecipeConfiguration.recipe(plan,id),bound,fluid)){
                    add(materials,route,bound,fluid,id,input.getValue(),choices);
                    leaf=false;
                }
            }
            if(leaf){add(materials,route,bound,fluid,-1,input.getValue(),choices);}
        }
    }

    private static void filterMachineUnits(ExecutionPlan.Node owner,SerialRoute route,String bound,boolean fluid,
            Map<String,Long> choices){
        SerialRecipeConfiguration.Group group=route.recipes==null?null:route.recipes.group(owner.id);
        if(group==null||!group.recipeKey.equals(owner.recipeKey)){return;}
        for(SerialRoute.Node node:route.nodes){
            if(!node.kind.input()||node.kind.fluid()!=fluid||!bound.equals(node.identity)||!group.nodeIds.contains(node.id)){continue;}
            Map<String,Long> units;
            try{units=SerialRecipePlan.supplyUnits(owner,route,node);}
            catch(SerialRecipePlan.BindingFailure stale){units=Collections.emptyMap();}
            choices.keySet().retainAll(units.isEmpty()?Collections.singleton(bound):units.keySet());
        }
    }

    private static Map<String,Long> gridUnits(ExecutionPlan.Node owner,String identity,List<WorkbenchSelection> workbenches){
        for(WorkbenchSelection bench:workbenches){
            if(bench.nodeId!=owner.id||!owner.recipeKey.equals(bench.recipeKey)||bench.reusableInputs.contains(identity)){continue;}
            // 同名工作台材料缺口按件汇总，只有全部相关原生格都接受的候选才可代补。
            Set<String> common=null;
            for(int i=0;i<bench.grid.size();i++){
                if(!identity.equals(bench.grid.get(i))){continue;}
                if(common==null){common=new LinkedHashSet<>(bench.candidates.get(i));}
                else{common.retainAll(bench.candidates.get(i));}
            }
            Map<String,Long> units=new LinkedHashMap<>();
            if(common!=null&&common.contains(identity)){for(String candidate:common){units.put(candidate,1L);}}
            return units;
        }
        return Collections.emptyMap();
    }

    private static void add(Map<String,SupplyMaterial> rows,SerialRoute route,String identity,boolean fluid,
            int recipeId,long amount,Map<String,Long> outputs){
        String row=recipeId+":"+key(identity,fluid);
        SupplyMaterial previous=rows.get(row);
        Map<String,Long> choices=outputs;
        if(previous!=null){
            choices=new LinkedHashMap<>(previous.outputs);
            outputs.forEach(choices::putIfAbsent);
            amount=previous.amount;
        }
        rows.put(row,new SupplyMaterial(identity,fluid,recipeId,amount,choices,
                recipeId>=0&&SupplyLink.configured(route,recipeId)));
    }

    static SupplyMaterial at(ExecutionPlan plan,SerialRoute route,int treeNodeId,String identity,boolean fluid){
        int id=SerialRecipeConfiguration.recipe(plan,treeNodeId)==null?-1:treeNodeId;
        for(SupplyMaterial row:all(plan,route)){
            if(row.recipeId==id&&row.fluid==fluid&&row.identity.equals(identity)){return row;}
        }
        return null;
    }

    static long reservedAlternative(SerialRouteRun.Missing need,String output){
        if(output.equals(need.identity)){return 0;}
        for(Map<String,Object> row:need.reasonItems){
            if(!need.identity.equals(row.get("identity"))||!Integer.valueOf(need.nodeIndex).equals(row.get("nodeIndex"))
                    ||!(row.get("unassigned") instanceof Map<?,?>)){continue;}
            Object spare=((Map<?,?>)row.get("unassigned")).get(output);
            if(spare instanceof Long){return (Long)spare;}
        }
        return 0;
    }

    static SerialRouteRun.Missing preflightNeed(ExecutionPlan plan,SerialRoute route,SerialRecipePlan.Result result,
            SerialRecipePlan.Missing missing){
        int index=inputIndex(route,missing);
        Map<String,Object> row=preflightRow(plan,route,result,missing,index);
        return SerialRouteRun.Missing.preflightDetails(missing.identity,missing.fluid,missing.amount,missing.required,
                index,Collections.singletonList(row));
    }

    static int inputIndex(SerialRoute route,SerialRecipePlan.Missing need){
        return need.routeNodeId==null?uniqueInputIndex(route,need.identity,need.fluid):routeInputIndex(route,need.routeNodeId);
    }
    private static int uniqueInputIndex(SerialRoute route,String identity,boolean fluid){
        java.util.Set<String> heads=new java.util.LinkedHashSet<>();
        for(int i=0;i<route.nodes.size();i++){
            SerialRoute.Node candidate=route.nodes.get(i);
            if(candidate.kind.input()&&candidate.kind.fluid()==fluid&&identity.equals(candidate.identity)){
                SerialRecipeConfiguration.Group group=route.recipes==null?null:route.recipes.groupFor(candidate.id);
                heads.add(group==null?candidate.id:SerialRecipeConfiguration.inputHead(candidate,group));
            }
        }
        if(heads.size()!=1){return -1;}
        String head=heads.iterator().next();
        for(int i=0;i<route.nodes.size();i++){if(route.nodes.get(i).id.equals(head)){return i;}}
        return -1;
    }
    static int routeInputIndex(SerialRoute route,String routeNodeId){
        for(int index=0;index<route.nodes.size();index++){
            SerialRoute.Node node=route.nodes.get(index);
            if(routeNodeId.equals(node.id)&&(node.kind.input()||node.kind.craft())){return index;}
        }
        return -1;
    }

    /** 只公开该缺口候选未分配的实物零头。后续选择时仍根据当时的槽位授权核验候选。 */
    static Map<String,Object> preflightRow(ExecutionPlan plan,SerialRoute route,SerialRecipePlan.Result result,
            SerialRecipePlan.Missing need,int index){
        Map<String,Object> row=new LinkedHashMap<>();
        row.put("identity",need.identity);row.put("amount",need.amount);row.put("fluid",need.fluid);row.put("nodeIndex",index);
        SupplyMaterial material=resolve(plan,route,index,need.identity,need.fluid,need.amount,true,Collections.emptyMap(),Collections.emptyList());
        Map<String,Long> spare=new LinkedHashMap<>();
        for(String option:material.outputs.keySet()){
            if(option.equals(need.identity)){continue;}
            long remaining=result.unassigned(option,need.fluid);
            if(remaining>0){spare.put(option,remaining);}
        }
        if(!spare.isEmpty()){row.put("unassigned",Collections.unmodifiableMap(spare));}
        return row;
    }

    static List<SupplyMaterial> missing(ExecutionPlan plan,SerialRoute route,SerialRouteRun.Missing need){
        return missing(plan,route,need,Collections.emptyList());
    }

    static List<SupplyMaterial> missing(ExecutionPlan plan,SerialRoute route,SerialRouteRun.Missing need,
            List<WorkbenchSelection> workbenches){
        Map<String,SupplyMaterial> rows=new LinkedHashMap<>();
        Map<?,?> firstSpare=Collections.emptyMap();
        for(Map<String,Object> row:need.reasonItems){
            if(need.identity.equals(row.get("identity"))&&Boolean.valueOf(need.fluid).equals(row.get("fluid"))
                    &&index(row)==need.nodeIndex&&row.get("unassigned") instanceof Map<?,?>){
                firstSpare=(Map<?,?>)row.get("unassigned");break;
            }
        }
        SupplyMaterial current=resolve(plan,route,need.nodeIndex,need.identity,need.fluid,need.amount,need.preflight,firstSpare,workbenches);
        rows.put(key(current.identity,current.fluid),current);
        for(Map<String,Object> row:need.reasonItems){
            if(!(row.get("identity") instanceof String)||!(row.get("fluid") instanceof Boolean)
                    ||!(row.get("amount") instanceof Number)){continue;}
            String identity=(String)row.get("identity");
            boolean fluid=(Boolean)row.get("fluid");
            long amount=((Number)row.get("amount")).longValue();
            if(amount<=0||identity.isEmpty()||need.identity.equals(identity)&&need.fluid==fluid&&need.nodeIndex==index(row)){continue;}
            Map<?,?> spare=row.get("unassigned") instanceof Map<?,?>?(Map<?,?>)row.get("unassigned"):Collections.emptyMap();
            SupplyMaterial extra=resolve(plan,route,index(row),identity,fluid,amount,need.preflight,spare,workbenches);
            // 本轮只执行首个精确缺口。下一次预检会基于新库存重算同材料其他槽，不能合并不同候选量。
            rows.putIfAbsent(key(extra.identity,fluid),extra);
        }
        return Collections.unmodifiableList(new ArrayList<>(rows.values()));
    }

    private static int index(Map<String,Object> row){
        return row.get("nodeIndex") instanceof Number?((Number)row.get("nodeIndex")).intValue():-1;
    }

    private static SupplyMaterial resolve(ExecutionPlan plan,SerialRoute route,int index,String requested,boolean fluid,
            long amount,boolean preflight,Map<?,?> spare,List<WorkbenchSelection> workbenches){
        SerialRoute.Node input=index<0||index>=route.nodes.size()?null:route.nodes.get(index);
        if(input!=null&&(!(input.kind.input()||input.kind.craft())||input.kind.fluid()!=fluid)){input=null;}
        SerialRecipeConfiguration.Group group=input==null||route.recipes==null?null:route.recipes.groupFor(input.id);
        ExecutionPlan.Node owner=group==null?null:SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
        Map<String,Long> units=owner==null?Collections.emptyMap():input.kind.craft()
                ?gridUnits(owner,requested,workbenches):SerialRecipePlan.supplyUnits(owner,route,input);
        // 批次开始后，授权仍属于原绑定材料，实际缺口只能补已冻结的候选。
        String bound=units.containsKey(requested)&&!input.kind.craft()?input.identity:requested;
        int id=-1;
        if(owner!=null){
            for(int child:owner.dependencies){
                if(!matches(SerialRecipeConfiguration.recipe(plan,child),bound,fluid)){continue;}
                id=child;
                // 预检已为具备本地生产步骤的分支分配批次，剩余缺口来自未配置的同料分支。
                // 实际搬运中出现短缺时则保留已配置节点的执行边界。
                if(SupplyLink.configured(route,child)!=preflight){break;}
            }
        }
        Map<String,Long> outputs=new LinkedHashMap<>();
        if(!stockOnly(plan,requested,fluid)&&!stockOnly(plan,bound,fluid)){
            outputs.put(requested,amount);
            Long unit=units.get(requested);
            if(preflight&&unit!=null&&unit>0){
                long runs=1+(amount-1)/unit;
                for(Map.Entry<String,Long> entry:units.entrySet()){
                    String candidate=entry.getKey();
                    long perRun=entry.getValue();
                    if(candidate.equals(requested)||stockOnly(plan,candidate,fluid)||perRun<1||runs>Long.MAX_VALUE/perRun){continue;}
                    long missing=runs*perRun;
                    Object available=spare.get(candidate);
                    if(available instanceof Long&&(Long)available>0){missing-=(Long)available;}
                    if(missing>0){outputs.put(candidate,missing);}
                }
            }
        }
        return new SupplyMaterial(bound,fluid,id,amount,outputs,id>=0&&SupplyLink.configured(route,id));
    }
}
