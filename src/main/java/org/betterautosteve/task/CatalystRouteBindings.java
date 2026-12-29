package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 核对已保存的配方、催化剂槽、投料和收取关系。实际库存及菜单权限由执行端重新确认。 */
public final class CatalystRouteBindings {
    private CatalystRouteBindings() { }

    public static final class Binding {
        public final int recipeNodeId;
        public final String recipeKey, collection, setup;
        public final Map<String,Endpoint> catalystSlots;
        public final List<String> inputs;

        public Binding(int recipeNodeId,String recipeKey,Map<String,Endpoint> catalystSlots,List<String> inputs,
                String collection) {
            this(recipeNodeId,recipeKey,catalystSlots,inputs,collection,null);
        }

        public Binding(int recipeNodeId,String recipeKey,Map<String,Endpoint> catalystSlots,List<String> inputs,
                String collection,String setup) {
            this(recipeNodeId,recipeKey,catalystSlots,inputs,collection,setup,false);
        }

        public static Binding forSlots(int recipeNodeId,String recipeKey,Map<String,Endpoint> catalystSlots,String setup){
            return new Binding(recipeNodeId,recipeKey,catalystSlots,Collections.emptyList(),null,setup,true);
        }

        private Binding(int recipeNodeId,String recipeKey,Map<String,Endpoint> catalystSlots,List<String> inputs,
                String collection,String setup,boolean independent) {
            if(recipeNodeId<0||recipeNodeId>=512||catalystSlots==null||catalystSlots.isEmpty()
                    ||catalystSlots.size()>64||inputs==null||!independent&&inputs.isEmpty()||inputs.size()>=SerialRoute.MAX_NODES){
                throw invalid("配方、催化剂槽或投料范围无效");
            }
            TaskConfiguration.text(recipeKey);
            Set<String> nodes=new HashSet<>();
            if(!independent){TaskConfiguration.text(collection);nodes.add(collection);}
            if(setup!=null||independent){
                TaskConfiguration.text(setup);
                if(!nodes.add(setup)){throw invalid("催化剂节点与收货节点重复");}
            }
            for(String input:inputs){
                TaskConfiguration.text(input);
                if(!nodes.add(input)){throw invalid("路线节点重复");}
            }
            Set<String> slots=new HashSet<>();
            Endpoint machine=catalystSlots.values().iterator().next();
            for(Map.Entry<String,Endpoint> entry:catalystSlots.entrySet()){
                TaskConfiguration.text(entry.getKey());
                Endpoint slot=entry.getValue();
                if(slot==null||slot.inventorySlots<1||slot.doubleChestAxis!=0||!sameMachine(machine,slot)
                        ||!slots.add(slot.physicalSlotId())){
                    throw invalid("催化剂须分别绑定同一台机器的不同原生槽位");
                }
            }
            this.recipeNodeId=recipeNodeId;this.recipeKey=recipeKey;this.collection=collection;this.setup=setup;
            this.catalystSlots=Collections.unmodifiableMap(new LinkedHashMap<>(catalystSlots));
            this.inputs=Collections.unmodifiableList(new ArrayList<>(inputs));
        }

        /** 只有本配方已绑定的原生槽可使用其核实过的替代品。无配方上下文时只认原绑定。 */
        public List<String> candidates(ExecutionPlan.Node recipe,String bound){
            if(!catalystSlots.containsKey(bound)){return Collections.emptyList();}
            if(recipe==null||recipe.id!=recipeNodeId||!recipeKey.equals(recipe.recipeKey)||!recipe.catalysts.containsKey(bound)){
                return Collections.singletonList(bound);
            }
            return recipe.verifiedCatalystAlternatives.getOrDefault(bound,Collections.singletonList(bound));
        }

        public Map<String,Object> toData(){
            Map<String,Object> slots=new LinkedHashMap<>();
            catalystSlots.forEach((identity,slot)->slots.put(identity,slot.toData()));
            if(independent()){
                return TaskConfiguration.data("recipeNodeId",recipeNodeId,"recipeKey",recipeKey,"slots",slots,"setup",setup);
            }
            return TaskConfiguration.data("recipeNodeId",recipeNodeId,"recipeKey",recipeKey,
                    "slots",slots,"inputs",inputs,"collection",collection,"setup",setup);
        }

        public boolean independent(){return collection==null;}

        @Override public boolean equals(Object other){
            return this==other||other instanceof Binding&&toData().equals(((Binding)other).toData());
        }

        @Override public int hashCode(){return toData().hashCode();}
    }

    public static final class Stage {
        public final Binding binding;
        public final ExecutionPlan.Node recipe;
        public final Endpoint machine;
        public final long runs;

        /** 只含当前配方已核实的物品投入和催化剂槽，供原生窗口复核，不能据此取出物品。 */
        public final Set<Integer> boundInputSlots;

        private Stage(Binding binding,ExecutionPlan.Node recipe,Endpoint machine,long runs,SerialRoute route,int first) {
            this.binding=binding;this.recipe=recipe;this.machine=machine;this.runs=runs;
            Set<Integer> slots=new HashSet<>();
            for(Endpoint slot:binding.catalystSlots.values()){slots.add(slot.slot);}
            for(int i=0;i<binding.inputs.size();i++){
                SerialRoute.Node input=route.nodes.get(first+i);
                if(!input.kind.fluid()){slots.add(input.item.slot);}
            }
            boundInputSlots=Collections.unmodifiableSet(slots);
        }

        public List<String> candidates(String bound){
            return binding.candidates(recipe,bound);
        }

        /** 候选只替代绑定的实物身份，不能改变投收节点、原生槽、访问面或件数。 */
        public boolean permits(CatalystLedger.Debt debt){
            if(debt==null||!binding.inputs.get(0).equals(debt.nodeId)
                    ||!binding.collection.equals(debt.collectionNodeId)){return false;}
            for(Map.Entry<String,Endpoint> entry:binding.catalystSlots.entrySet()){
                if(entry.getValue().toData().equals(debt.slot.toData())&&debt.amount<=recipe.catalysts.get(entry.getKey())
                        &&candidates(entry.getKey()).contains(debt.identity)){return true;}
            }
            return false;
        }

        public boolean acceptsAt(int index,String identity){
            for(Map.Entry<String,Endpoint> entry:binding.catalystSlots.entrySet()){
                if(entry.getValue().slot==index){return candidates(entry.getKey()).contains(identity);}
            }
            return false;
        }
    }

    /** 返回按路线节点编号查找的已验证范围。同机的下一配方须属于另一个明确绑定。 */
    public static Map<String,Stage> resolve(ExecutionPlan plan,SerialRoute route,List<Binding> bindings) {
        return resolve(plan,route,bindings,true);
    }

    static Map<String,Stage> resolve(ExecutionPlan plan,SerialRoute route,List<Binding> bindings,boolean requireEverySetup) {
        return resolve(plan,route,bindings,requireEverySetup,true);
    }

    /** 旧分组逐个换机时，暂时允许端口分处两地。校验结果不可作为执行授权。 */
    static void verifyGroupedConfiguration(ExecutionPlan plan,SerialRoute route,List<Binding> bindings){
        resolve(plan,route,bindings,false,false);
    }

    private static Map<String,Stage> resolve(ExecutionPlan plan,SerialRoute route,List<Binding> bindings,
            boolean requireEverySetup,boolean requireSameMachine) {
        if(plan==null||route==null||bindings==null||bindings.size()>SerialRoute.MAX_NODES){
            throw invalid("路线绑定数据不完整");
        }
        Map<Integer,ExecutionPlan.Node> recipes=new HashMap<>();
        for(ExecutionPlan.Step step:plan.steps){recipes.put(step.node.id,step.node);}
        Map<String,Integer> positions=new HashMap<>();
        for(int index=0;index<route.nodes.size();index++){positions.put(route.nodes.get(index).id,index);}
        Map<String,Stage> result=new LinkedHashMap<>();
        List<Binding> validated=new ArrayList<>();
        for(Binding binding:bindings){
            if(binding==null||binding.independent()){throw invalid("缺少明确绑定的执行范围");}
            ExecutionPlan.Node recipe=recipes.get(binding.recipeNodeId);
            Endpoint machine=binding.catalystSlots.values().iterator().next();
            verifySlots(recipe,route,binding,machine);
            Integer first=positions.get(binding.inputs.get(0));
            if(first==null||first+binding.inputs.size()>=route.nodes.size()){
                throw invalid("投料和收取范围已改变");
            }
            Set<String> occupiedSlots=new HashSet<>();
            for(Endpoint slot:binding.catalystSlots.values()){occupiedSlots.add(slot.physicalSlotId());}
            long runs=checkScope(recipe,route,first,binding.inputs,binding.collection,machine,occupiedSlots,requireSameMachine);
            Stage stage=new Stage(binding,recipe,machine,runs,route,first);
            if(binding.setup!=null){
                Integer setup=positions.get(binding.setup);
                if(setup==null||setup>=first||!route.nodes.get(setup).kind.catalyst()){
                    throw invalid("绑定催化剂节点必须排在对应投料之前");
                }
                register(result,binding.setup,stage);
            }
            for(Binding prior:validated){
                int currentStart=positions.get(binding.setup==null?binding.inputs.get(0):binding.setup);
                int priorStart=positions.get(prior.setup==null?prior.inputs.get(0):prior.setup);
                if(currentStart<=positions.get(prior.collection)&&priorStart<=positions.get(binding.collection)
                        &&differentCatalystInSameSlot(binding,prior)){
                    throw invalid("同一槽换催化剂前须完成上一配方的收货");
                }
            }
            validated.add(binding);
            for(String input:binding.inputs){register(result,input,stage);}
            register(result,binding.collection,stage);
        }
        if(requireEverySetup){
            for(SerialRoute.Node node:route.nodes){
                if(node.kind.catalyst()&&!result.containsKey(node.id)){throw invalid("绑定催化剂节点缺少配方和槽位");}
            }
        }
        return Collections.unmodifiableMap(result);
    }

    static void verifySlots(ExecutionPlan.Node recipe,SerialRoute route,Binding binding){
        verifySlots(recipe,route,binding,binding.catalystSlots.values().iterator().next());
    }

    private static void verifySlots(ExecutionPlan.Node recipe,SerialRoute route,Binding binding,Endpoint machine){
        if(recipe==null||!recipe.recipeKey.equals(binding.recipeKey)||!recipe.catalysts.keySet().equals(binding.catalystSlots.keySet())
                ||recipe.multipleOutputs||!recipe.returnsPerRun.isEmpty()){
            throw invalid("绑定与当前配方的催化剂或单产物布局不符");
        }
        if(!route.worldKey.equals(machine.worldKey)||route.dimension!=machine.dimension){
            throw invalid("选定催化剂槽不在当前世界或维度");
        }
    }

    static Binding scope(SerialRoute route,Binding slots){
        List<String> inputs=new ArrayList<>();
        String collection=null;
        for(SerialRoute.Node node:route.nodes){
            if(node.kind.catalyst()||node.kind.circuit()){continue;}
            if(node.kind.input()&&collection==null){inputs.add(node.id);continue;}
            if(collection==null&&(node.kind.collection()||node.kind==SerialRoute.Kind.ITEM_OUTPUT||node.kind==SerialRoute.Kind.FLUID_OUTPUT)){
                collection=node.id;continue;
            }
            throw invalid("无法唯一关联同组投料和收货");
        }
        if(inputs.isEmpty()||collection==null){
            throw invalid("缺少已配置的投料或收货");
        }
        return new Binding(slots.recipeNodeId,slots.recipeKey,slots.catalystSlots,inputs,collection,slots.setup);
    }

    private static long checkScope(ExecutionPlan.Node recipe,SerialRoute route,int first,List<String> inputs,String collection,
            Endpoint machine,Set<String> occupiedSlots,boolean requireSameMachine){
        if(first<0||inputs.isEmpty()||first+inputs.size()>=route.nodes.size()){throw invalid("投料和收取范围已改变");}
        Map<String,Long> inputItems=new HashMap<>(),inputFluids=new HashMap<>();
        for(int offset=0;offset<inputs.size();offset++){
            SerialRoute.Node input=route.nodes.get(first+offset);
            if(!inputs.get(offset).equals(input.id)||!input.kind.input()||!input.ready()){
                throw invalid("催化剂配方的投料节点须连续且有效");
            }
            if(input.kind.fluid()){
                if(requireSameMachine&&!sameMachine(machine,input.fluid)){throw invalid("投料端口不在催化剂机器上");}
                inputFluids.merge(input.identity,input.amount,Math::addExact);
            }else{
                requireFreeSlot(machine,input.item,occupiedSlots,requireSameMachine);
                inputItems.merge(input.identity,input.amount,Math::addExact);
            }
        }
        SerialRoute.Node collect=route.nodes.get(first+inputs.size());
        if(!collection.equals(collect.id)||!collect.ready()){throw invalid("明确绑定的收货节点须紧随投料范围");}
        long amount=collectAmount(recipe,machine,collect,occupiedSlots,requireSameMachine);
        if(amount<=0||amount%recipe.outputPerRun!=0){throw invalid("收取数量与完整加工次数不符");}
        long runs=amount/recipe.outputPerRun;
        if(!sameScaled(inputItems,recipe.inputsPerRun,runs)||!sameScaled(inputFluids,recipe.fluidInputsMbPerRun,runs)){
            throw invalid("投料、流体及收取数量须对应同一完整配方");
        }
        return runs;
    }

    private static boolean differentCatalystInSameSlot(Binding first,Binding second){
        for(Map.Entry<String,Endpoint> item:first.catalystSlots.entrySet()){
            for(Map.Entry<String,Endpoint> other:second.catalystSlots.entrySet()){
                if(!item.getKey().equals(other.getKey())&&item.getValue().sameInventorySlot(other.getValue())){return true;}
            }
        }
        return false;
    }

    private static long collectAmount(ExecutionPlan.Node recipe,Endpoint machine,SerialRoute.Node collect,Set<String> slots,boolean requireSameMachine) {
        boolean fluid=recipe.outputKind==ExecutionPlan.OutputKind.FLUID_MB;
        if(collect.kind.collection()){
            SerialRoute.CollectionOutput group=collect.collection;
            if(group.resources.size()!=1||group.itemSlots.size()!=(fluid?0:1)||group.fluidPorts.size()!=(fluid?1:0)){
                throw invalid("催化剂配方须绑定同机的单个明确收取端点");
            }
            SerialRoute.Resource resource=group.resources.get(0);
            if(fluid!=resource.fluid||!recipe.output.equals(resource.identity)){
                throw invalid("收取资源与已选配方产物不符");
            }
            if(fluid){if(requireSameMachine){requireFluidOwner(machine,group.fluidPorts.get(0));}}
            else{requireFreeSlot(machine,group.itemSlots.get(0),slots,requireSameMachine);}
            return resource.amount;
        }
        if(collect.kind!=(fluid?SerialRoute.Kind.FLUID_OUTPUT:SerialRoute.Kind.ITEM_OUTPUT)
                ||!recipe.output.equals(collect.identity)){
            throw invalid("收取资源与已选配方产物不符");
        }
        if(fluid){if(requireSameMachine){requireFluidOwner(machine,collect.fluid);}}
        else{requireFreeSlot(machine,collect.item,slots,requireSameMachine);}
        return collect.pickupThreshold();
    }

    private static boolean sameMachine(Endpoint machine,Endpoint endpoint) {
        return machine!=null&&endpoint!=null&&machine.physicalInventoryId().equals(endpoint.physicalInventoryId())
                &&machine.inventorySlots==endpoint.inventorySlots&&machine.adapter.equals(endpoint.adapter)
                &&machine.adapterVersion==endpoint.adapterVersion;
    }

    private static boolean sameMachine(Endpoint machine,GenericFluidPort.Address endpoint) {
        return endpoint!=null&&machine.worldKey.equals(endpoint.worldKey)&&machine.dimension==endpoint.dimension
                &&machine.x==endpoint.x&&machine.y==endpoint.y&&machine.z==endpoint.z;
    }

    private static void requireFluidOwner(Endpoint machine,GenericFluidPort.Address endpoint) {
        if(!sameMachine(machine,endpoint)){throw invalid("流体收取端口不在催化剂机器上");}
    }

    private static void requireFreeSlot(Endpoint machine,Endpoint slot,Set<String> occupiedSlots,boolean requireSameMachine) {
        if(requireSameMachine&&!sameMachine(machine,slot)||!occupiedSlots.add(slot.physicalSlotId())){
            throw invalid("投收料须绑定同机且不得占用催化剂槽或重复槽位");
        }
    }

    private static boolean sameScaled(Map<String,Long> selected,Map<String,Long> perRun,long runs) {
        if(!selected.keySet().equals(perRun.keySet())){return false;}
        for(Map.Entry<String,Long> input:perRun.entrySet()){
            long count=selected.get(input.getKey());
            if(count%runs!=0||count/runs!=input.getValue()){return false;}
        }
        return true;
    }

    private static void register(Map<String,Stage> result,String id,Stage stage) {
        if(result.putIfAbsent(id,stage)!=null){throw invalid("催化剂加工范围重复");}
    }

    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException("催化剂绑定无效："+message);
    }
}
