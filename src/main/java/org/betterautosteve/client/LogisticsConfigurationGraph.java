package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Binding;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.TaskConfiguration.FluidBinding;
import org.betterautosteve.inventory.GenericFluidPort;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 只读配置投影，不访问世界、保存库存或授予执行权限。 */
final class LogisticsConfigurationGraph {
    private static final String INPUT_AFTER_OUTPUT="同一配方内，输入节点排在输出之后";
    enum Kind {
        STORAGE, MACHINE, CRAFTING, RECIPE, ITEM_INPUT, ITEM_OUTPUT, FLUID_INPUT, FLUID_OUTPUT, SET_CIRCUIT, COLLECT_OUTPUT, CRAFT, BIND_CATALYST;
        boolean operation(){return this==ITEM_INPUT||this==ITEM_OUTPUT||this==FLUID_INPUT||this==FLUID_OUTPUT||this==SET_CIRCUIT||this==COLLECT_OUTPUT||this==CRAFT||this==BIND_CATALYST;}
    }
    final List<Node> nodes;
    final List<Edge> edges;
    private final Map<String,Node> byId;
    private final Map<Integer,ExecutionPlan.Node> recipes;

    static final class Node {
        final String id,output,sharedObject,orderWarning;
        final Kind kind;
        final int recipeNodeId,column,row;
        final Endpoint endpoint;
        final boolean missing;
        Node(String id,Kind kind,int recipeNodeId,Endpoint endpoint,String output,int column,int row){
            this(id,kind,recipeNodeId,endpoint,output,column,row,endpoint==null);
        }
        private Node(String id,Kind kind,int recipeNodeId,Endpoint endpoint,String output,int column,int row,boolean missing){
            this(id,kind,recipeNodeId,endpoint,output,column,row,missing,"");
        }
        private Node(String id,Kind kind,int recipeNodeId,Endpoint endpoint,String output,int column,int row,boolean missing,String orderWarning){
            this.id=id;this.kind=kind;this.recipeNodeId=recipeNodeId;this.endpoint=endpoint;this.output=output;
            this.column=column;this.row=row;this.missing=missing;this.orderWarning=orderWarning;
            sharedObject=endpoint==null?"":endpoint.physicalInventoryId();
        }
    }
    static final class Edge {
        final String id,from,to;
        final List<String> items;
        Edge(String from,String to,List<String> items){
            this.from=from;this.to=to;id=from+">"+to;
            this.items=Collections.unmodifiableList(new ArrayList<String>(items));
        }
    }
    private LogisticsConfigurationGraph(List<Node> nodes,List<Edge> edges,Map<Integer,ExecutionPlan.Node> recipes){
        this.nodes=Collections.unmodifiableList(new ArrayList<Node>(nodes));
        this.edges=Collections.unmodifiableList(new ArrayList<Edge>(edges));
        Map<String,Node> indexed=new LinkedHashMap<String,Node>();
        for(Node node:nodes){if(indexed.put(node.id,node)!=null){throw new IllegalArgumentException("重复配置图节点");}}
        byId=Collections.unmodifiableMap(indexed);
        this.recipes=Collections.unmodifiableMap(recipes);
    }
    Node node(String id){return byId.get(id);}
    /** 新配方编辑只保留整树共享仓储；旧机器配置原样保存但不成为本页的编辑入口。 */
    LogisticsConfigurationGraph sharedStorageOnly(){
        List<Node> storage=new ArrayList<>();
        for(Node node:nodes){if(node.kind==Kind.STORAGE){storage.add(node);}}
        return new LogisticsConfigurationGraph(storage,Collections.emptyList(),recipes);
    }
    LogisticsConfigurationGraph withSerialOperations(SerialRoute route){
        return withSerialOperations(route,-1);
    }
    /** 已筛成单个配方的显示路线不带分组，调用方明确提供当前配方。 */
    LogisticsConfigurationGraph withSerialOperations(SerialRoute route,int visibleRecipeId){
        if(route==null||route.nodes.isEmpty()){return this;}
        List<Node> ordered=new ArrayList<Node>(nodes);
        List<Edge> connections=new ArrayList<Edge>(edges);
        Map<String,Integer> owners=new LinkedHashMap<>();
        if(route.recipes!=null){
            for(SerialRecipeConfiguration.Group group:route.recipes.groups){
                for(String id:group.nodeIds){owners.put(id,group.recipeNodeId);}
            }
        }
        Integer visibleRecipe=visibleRecipeId<0?null:Integer.valueOf(visibleRecipeId);
        Set<Integer> seenOutputs=new HashSet<>();
        String previous=null;
        for(SerialRoute.Node operation:route.nodes){
            String id=SerialRouteGraph.PREFIX+operation.id;
            Integer owner=route.recipes==null?visibleRecipe:owners.get(operation.id);
            if(owner!=null&&(operation.kind==SerialRoute.Kind.ITEM_OUTPUT||operation.kind==SerialRoute.Kind.FLUID_OUTPUT
                    ||operation.kind.collection())){seenOutputs.add(owner);}
            String orderWarning=operation.kind.input()&&seenOutputs.contains(owner)?INPUT_AFTER_OUTPUT:"";
            Endpoint endpoint=operation.fluid==null?operation.item:fluidEndpoint(operation.fluid);
            if(operation.kind.collection()){
                endpoint=!operation.collection.itemSlots.isEmpty()?operation.collection.itemSlots.get(0):
                        operation.collection.fluidPorts.isEmpty()?null:fluidEndpoint(operation.collection.fluidPorts.get(0));
            }
            Kind kind=Kind.valueOf(operation.kind.name());
            if(operation.kind.catalyst()){
                org.betterautosteve.task.CatalystRouteBindings.Binding binding=route.catalystBindings.stream()
                        .filter(candidate->operation.id.equals(candidate.setup)).findFirst().orElse(null);
                ExecutionPlan.Node recipe=binding==null?null:recipes.get(binding.recipeNodeId);
                Endpoint machine=binding==null?null:binding.catalystSlots.values().iterator().next();
                ordered.add(new Node(id,kind,-1,machine,recipe==null?"":recipe.output,ordered.size(),0,recipe==null));
            }else if(operation.kind.craft()){
                ExecutionPlan.Node recipe=recipes.get(operation.craftRecipeNodeId());
                ordered.add(new Node(id,kind,-1,endpoint,recipe==null?"":recipe.output,ordered.size(),0,recipe==null||!operation.ready()));
            }else{
                ordered.add(new Node(id,kind,-1,endpoint,
                        operation.kind.collection()?"":operation.kind.circuit()?(operation.amount<0?"":Long.toString(operation.amount)):
                        operation.identity==null?"":operation.identity,ordered.size(),0,endpoint==null,orderWarning));
            }
            if(previous!=null){connections.add(new Edge(previous,id,Collections.<String>emptyList()));}
            previous=id;
        }
        return new LogisticsConfigurationGraph(ordered,connections,recipes);
    }
    boolean shared(Node node){
        if(node==null||node.endpoint==null){return false;}
        for(Node other:nodes){if(other!=node&&node.sharedObject.equals(other.sharedObject)){return true;}}
        return false;
    }

    /** 仅为实际配置对象生成节点，NEI 依赖只连接两端均已配置的对象。 */
    static LogisticsConfigurationGraph from(StationBindings bindings){
        if(bindings==null){throw new IllegalArgumentException("缺少当前树配置");}
        List<Node> nodes=new ArrayList<Node>();List<Edge> edges=new ArrayList<Edge>();
        Map<Integer,ExecutionPlan.Node> recipes=new LinkedHashMap<Integer,ExecutionPlan.Node>();
        for(ExecutionPlan.Step step:bindings.plan.treeSteps){recipes.put(step.node.id,step.node);}
        List<Node> sources=new ArrayList<Node>();
        Map<String,Set<Integer>> sourceConsumers=new LinkedHashMap<String,Set<Integer>>();
        Map<String,Map<Integer,Set<String>>> fluidConsumers=new LinkedHashMap<String,Map<Integer,Set<String>>>();
        Map<String,String> wholeStores=new LinkedHashMap<>();
        if(bindings.sharedStorage){
            for(Endpoint endpoint:bindings.storageContainers){
                String id="storage:"+endpoint.physicalInventoryId();
                wholeStores.put(endpoint.physicalInventoryId(),id);
                sources.add(new Node(id,Kind.STORAGE,-1,endpoint,"",sources.size(),0));
            }
        }else{
            for(Binding binding:bindings.bindings){
                if(binding.role!=Role.SOURCE){continue;}
                String id="storage:"+binding.endpoint.physicalInventoryId();
                Set<Integer> consumers=sourceConsumers.get(id);
                if(consumers==null){
                    consumers=new HashSet<Integer>();sourceConsumers.put(id,consumers);
                    sources.add(new Node(id,Kind.STORAGE,-1,binding.endpoint,"",sources.size(),0));
                }
                consumers.add(binding.stepNodeId);
            }
        }
        for(FluidBinding binding:bindings.fluidBindings){
            if(binding.role!=Role.SOURCE){continue;}
            Endpoint at=fluidEndpoint(binding.address);
            String whole=wholeStores.get(at.physicalInventoryId());
            String id=whole==null?fluidSourceId(binding.address):whole;
            Map<Integer,Set<String>> consumers=fluidConsumers.get(id);
            if(consumers==null){
                consumers=new LinkedHashMap<Integer,Set<String>>();fluidConsumers.put(id,consumers);
                if(whole==null){sources.add(new Node(id,Kind.STORAGE,-1,at,"",sources.size(),0));}
            }
            Set<String> identities=consumers.get(binding.stepNodeId);
            if(identities==null){identities=new java.util.TreeSet<String>();consumers.put(binding.stepNodeId,identities);}
            identities.add(binding.fluidIdentity);
        }
        for(GenericFluidPort.Address store:bindings.fluidStores()){
            String id=fluidSourceId(store);
            if(fluidConsumers.containsKey(id)||wholeStores.containsKey(fluidEndpoint(store).physicalInventoryId())){continue;}
            // 动态仓储仅表示授权位置，不为未经实测的库存绘制固定材料连线。
            fluidConsumers.put(id,Collections.emptyMap());
            sources.add(new Node(id,Kind.STORAGE,-1,fluidEndpoint(store),"",sources.size(),0));
        }
        Set<Integer> configuredRecipes=new HashSet<Integer>(bindings.backpackConfiguredNodeIds());
        nodes.addAll(sources);
        for(ExecutionPlan.Node recipe:recipes.values()){
            Endpoint endpoint=bindings.workbenches.get(recipe.id);Kind kind=Kind.CRAFTING;
            if(endpoint==null){endpoint=bindings.genericMachines.get(recipe.id);kind=Kind.MACHINE;}
            if(endpoint==null){endpoint=bindings.furnaces.get(recipe.id);}
            if(endpoint==null){
                for(FluidBinding binding:bindings.fluidBindings){
                    if(binding.stepNodeId==recipe.id&&(binding.role==Role.INPUT||binding.role==Role.OUTPUT)){
                        endpoint=fluidEndpoint(binding.address);kind=Kind.MACHINE;break;
                    }
                }
            }
            if(endpoint==null){continue;}
            Node node=new Node(recipeId(recipe.id),kind,recipe.id,endpoint,recipe.output,nodes.size(),0);nodes.add(node);
            for(Integer dependency:recipe.dependencies){
                if(configuredRecipes.contains(dependency)){
                    edges.add(new Edge(recipeId(dependency),node.id,Collections.singletonList(recipes.get(dependency).output)));
                }
            }
            for(Node source:sources){
                // 同址整仓的物品与历史流体授权合并为一张卡和一条连线。旧逐槽来源保持原消费范围。
                List<String> identities=new ArrayList<>();
                Set<Integer> items=sourceConsumers.get(source.id);
                if(wholeStores.containsKey(source.sharedObject)||items!=null&&items.contains(recipe.id)){
                    identities.addAll(recipe.inputsPerRun.keySet());
                }
                Map<Integer,Set<String>> fluids=fluidConsumers.get(source.id);
                if(fluids!=null&&fluids.containsKey(recipe.id)){
                    for(String id:fluids.get(recipe.id)){if(StationBindings.acceptsSourceFluid(recipe,id)){identities.add(id);}}
                }
                if(!identities.isEmpty()){edges.add(new Edge(source.id,node.id,identities));}
            }
        }
        for(int index=0;index<bindings.unboundNodes.size();index++){
            StationBindings.UnboundNode pending=bindings.unboundNodes.get(index);
            nodes.add(new Node(pending.id,Kind.valueOf(pending.kind.name()),-1,null,"",nodes.size(),0));
        }
        if(bindings.graphOrder.isEmpty()){return new LogisticsConfigurationGraph(nodes,edges,recipes);}
        Map<String,Node> remaining=new LinkedHashMap<String,Node>();
        for(Node node:nodes){remaining.put(node.id,node);}
        List<Node> ordered=new ArrayList<Node>();
        for(String id:bindings.graphOrder){
            Node node=remaining.remove(id);
            if(node!=null){ordered.add(node);}
        }
        ordered.addAll(remaining.values());
        for(int index=0;index<ordered.size();index++){
            Node node=ordered.get(index);
            ordered.set(index,new Node(node.id,node.kind,node.recipeNodeId,node.endpoint,node.output,index,0));
        }
        return new LogisticsConfigurationGraph(ordered,edges,recipes);
    }
    List<String> nodeIds(){
        List<String> result=new ArrayList<String>();
        for(Node node:nodes){result.add(node.id);}
        return result;
    }
    List<String> move(String id,int slot){
        List<String> order=nodeIds();
        int from=order.indexOf(id);
        if(from<0||slot<0||slot>=order.size()){return order;}
        order.remove(from);
        order.add(slot,id);
        return order;
    }
    static String recipeId(int nodeId){return "recipe:"+nodeId;}
    static String fluidSourceId(GenericFluidPort.Address address){return "storage:fluid:"+address.physicalOwnerId();}
    /** 仅供位置和共机标记显示，绝不加入TaskConfiguration物品槽或执行许可。 */
    private static Endpoint fluidEndpoint(GenericFluidPort.Address address){
        return Endpoint.block(address.worldKey,address.dimension,address.x,address.y,address.z,"fluid-api",1,0,address.side);
    }
}
