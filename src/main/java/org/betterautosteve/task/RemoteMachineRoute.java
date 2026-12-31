package org.betterautosteve.task;

import io.netty.buffer.ByteBuf;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GtVirtualCircuit;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings.Binding;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 机器检查只传当前批次的端口和配方条件。经构造器逐字段验证，玩家身份由服务端当前连接提供。 */
public final class RemoteMachineRoute {
    public final SerialRoute route;
    public final SerialRecipePlan.Batch batch;
    public final ExecutionPlan.Node recipe;
    public final Map<Node,Integer> retained;
    /** 实物罐内总量用于归属复核，本批实际抵扣量单独约束可注入数量。 */
    public final Map<Node,Integer> credits;

    /** 仅随本批下发已核实且本配方实际需要的异液。预留量始终留在原罐。 */
    public static final class Displaced {
        public final Address at;
        public final String identity;
        public final int capacity,reserved;
        public int observed;
        public Displaced(Address at,String identity,int capacity,int observed,int reserved){
            if(identity.isEmpty()||observed<1||observed>Math.abs(capacity)||reserved<0||reserved>=observed){throw invalid();}
            this.at=at;this.identity=identity;this.capacity=capacity;this.observed=observed;this.reserved=reserved;
        }
    }
    public final Map<String,Displaced> displaced=new LinkedHashMap<>();
    public void authorize(Displaced source){
        if(displaced.size()>=512||source.at.dimension!=route.dimension||!source.at.worldKey.equals(route.worldKey)
                ||batch.nodes.stream().noneMatch(n->n.kind==Kind.FLUID_INPUT&&n.identity.equals(source.identity))
                ||batch.nodes.stream().anyMatch(n->n.fluid!=null&&n.fluid.physicalOwnerId().equals(source.at.physicalOwnerId()))
                ||displaced.putIfAbsent(source.at.physicalOwnerId(),source)!=null){throw invalid();}
    }

    public RemoteMachineRoute(SerialRoute route,SerialRecipePlan.Batch batch,ExecutionPlan.Node recipe,Map<Node,Integer> retained){
        this(route,batch,recipe,retained,Collections.emptyMap());
    }
    public RemoteMachineRoute(SerialRoute route,SerialRecipePlan.Batch batch,ExecutionPlan.Node recipe,
            Map<Node,Integer> retained,Map<Node,Integer> credits){
        this.route=route;this.batch=batch;this.recipe=recipe;this.retained=retained;this.credits=credits;
    }
    public void write(ByteBuf b){
        text(b,route.worldKey);text(b,recipe.recipeKey);text(b,recipe.output);
        b.writeShort(recipe.id);
        List<String> alternatives=new ArrayList<>(recipe.verifiedOutputAlternatives);
        for(String id:recipe.outputItemsPerRun.keySet()){if(!alternatives.contains(id)){alternatives.add(id);}}
        for(String id:recipe.outputFluidsMbPerRun.keySet()){if(!alternatives.contains(id)){alternatives.add(id);}}
        b.writeShort(alternatives.size());for(String id:alternatives){text(b,id);}
        List<Node> selected=new ArrayList<>(batch.nodes);
        List<String> group=route.recipes.group(recipe.id).nodeIds;
        for(Node n:route.nodes){
            if(n.kind.input()&&n.ready()&&group.contains(n.id)&&batch.nodes.stream().noneMatch(p->p.id.equals(n.id))){
                selected.add(n);
            }
        }
        b.writeShort(batch.nodes.size()).writeShort(selected.size());
        for(Node n:selected){
            text(b,n.id);b.writeByte(n.kind.ordinal()).writeInt((int)n.amount);
            if(n.kind.collection()){
                b.writeByte(n.collection.resources.size());
                for(SerialRoute.Resource resource:n.collection.resources){
                    b.writeBoolean(resource.fluid);text(b,resource.identity);b.writeInt((int)resource.amount);
                }
                b.writeByte(n.collection.itemSlots.size());for(Endpoint e:n.collection.itemSlots){item(b,e);}
                b.writeByte(n.collection.fluidPorts.size());for(Address a:n.collection.fluidPorts){fluid(b,a);}
            }else if(!n.kind.catalyst()){
                if(!n.kind.circuit()){text(b,n.identity);}
                if(n.kind.fluid()){
                    fluid(b,n.fluid);b.writeInt(retained.getOrDefault(n,0));b.writeInt(credits.getOrDefault(n,0));
                }
                else{item(b,n.item);}
            }
        }
        for(Binding binding:route.catalystBindings){
            if(binding.recipeNodeId!=recipe.id){continue;}
            b.writeByte(binding.catalystSlots.size());
            text(b,binding.setup!=null?binding.setup:binding.inputs.get(0));
            binding.catalystSlots.forEach((key,value)->{
                text(b,key);item(b,value);
                List<String> choices=binding.candidates(recipe,key);
                b.writeShort(choices.size());for(String choice:choices){text(b,choice);}
            });
        }
        b.writeByte(0);
        b.writeShort(displaced.size());
        for(Displaced source:displaced.values()){
            fluid(b,source.at);text(b,source.identity);b.writeInt(source.capacity).writeInt(source.observed).writeInt(source.reserved);
        }
    }

    public static RemoteMachineRoute read(ByteBuf b,int dimension,String player){
        String world=text(b),key=text(b),output=text(b);
        int id=b.readUnsignedShort();
        Map<String,Long> otherOutputs=new LinkedHashMap<>();
        for(int i=count(b,512);i>0;i--){otherOutputs.put(text(b),1L);}
        int active=count(b,512),total=count(b,512);
        if(active<1||total<active){throw invalid();}
        List<Node> nodes=new ArrayList<>();List<String> ids=new ArrayList<>();
        Map<Node,Integer> retained=new LinkedHashMap<>(),credits=new LinkedHashMap<>();
        for(int i=0;i<total;i++){
            String name=text(b);ids.add(name);
            int ordinal=b.readUnsignedByte(),amount=b.readInt();
            if(ordinal>=Kind.values().length){throw invalid();}
            Kind kind=Kind.values()[ordinal];
            if(kind.craft()||i>=active&&!kind.input()){throw invalid();}
            Node n;
            if(kind.collection()){
                List<SerialRoute.Resource> resources=new ArrayList<>();List<Endpoint> slots=new ArrayList<>();
                List<Address> ports=new ArrayList<>();
                for(int k=b.readUnsignedByte();k>0;k--){resources.add(new SerialRoute.Resource(b.readBoolean(),text(b),b.readInt()));}
                for(int k=b.readUnsignedByte();k>0;k--){slots.add(item(b,world,dimension,false));}
                for(int k=b.readUnsignedByte();k>0;k--){ports.add(fluid(b,world,dimension));}
                n=Node.collection(name,new SerialRoute.CollectionOutput(resources,slots,ports));
            }else if(kind.catalyst()){n=new Node(name,kind,null,amount,null,null);}
            else if(kind.fluid()){
                n=new Node(name,kind,text(b),amount,null,fluid(b,world,dimension));
                int observed=b.readInt(),credit=b.readInt();
                if(observed<0||credit<0||credit>observed||credit>amount||observed>0&&(i>=active||!kind.input())){throw invalid();}
                if(observed>0){retained.put(n,observed);}
                if(credit>0){credits.put(n,credit);}
            }else{
                n=new Node(name,kind,kind.circuit()?null:text(b),amount,item(b,world,dimension,kind.circuit()),null);
            }
            if(!n.ready()){throw invalid();}
            nodes.add(n);
        }
        List<Binding> bindings=new ArrayList<>();
        Map<String,Long> catalysts=new LinkedHashMap<>();Map<String,List<String>> candidates=new LinkedHashMap<>();
        for(int size=b.readUnsignedByte();size>0;size=b.readUnsignedByte()){
            if(size>64||bindings.size()>=64){throw invalid();}
            String start=text(b);if(!ids.subList(0,active).contains(start)){throw invalid();}
            Map<String,Endpoint> slots=new LinkedHashMap<>();
            for(int i=0;i<size;i++){
                String identity=text(b);
                if(slots.put(identity,item(b,world,dimension,false))!=null){throw invalid();}
                catalysts.put(identity,1L);
                List<String> choices=new ArrayList<>();
                for(int j=count(b,4096);j>0;j--){choices.add(text(b));}
                if(choices.isEmpty()||!choices.contains(identity)){throw invalid();}
                if(choices.size()>1){candidates.put(identity,choices);}
            }
            bindings.add(Binding.forSlots(id,key,slots,start));
        }
        SerialRoute route=new SerialRoute(world,player,dimension,nodes).withCatalystBindings(bindings)
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(id,key,ids,Collections.emptyMap()))));
        // 只用于核验 NEI 键中的产物和电路条件，以及模具候选。绝不由此重算用量或执行路线。
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(id,key,output,1,1,Collections.emptyMap(),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,catalysts,1,false,
                Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(output),candidates,Collections.emptyMap(),
                Collections.emptyMap(),otherOutputs,Collections.emptyMap());
        RemoteMachineRoute scope=new RemoteMachineRoute(route,new SerialRecipePlan.Batch(id,1,nodes.subList(0,active)),recipe,retained,credits);
        for(int k=count(b,512);k>0;k--){
            scope.authorize(new Displaced(fluid(b,world,dimension),text(b),b.readInt(),b.readInt(),b.readInt()));
        }
        return scope;
    }
    private static void item(ByteBuf b,Endpoint e){
        b.writeInt(e.x).writeByte(e.y).writeInt(e.z).writeInt(e.inventorySlots).writeInt(e.slot).writeByte(e.side).writeByte(e.doubleChestAxis);
    }
    private static Endpoint item(ByteBuf b,String world,int dimension,boolean circuit){
        int x=b.readInt(),y=b.readUnsignedByte(),z=b.readInt(),size=b.readInt(),slot=b.readInt(),side=b.readByte(),axis=b.readUnsignedByte();
        if(circuit){
            if(size!=0||slot!=0||side!=-1||axis!=0){throw invalid();}
            return Endpoint.block(world,dimension,x,y,z,GtVirtualCircuit.ADAPTER,1,0,-1);
        }
        return axis==0?Endpoint.inventory(world,dimension,x,y,z,size,slot,side):Endpoint.doubleChest(world,dimension,x,y,z,axis,slot);
    }
    private static void fluid(ByteBuf b,Address a){b.writeInt(a.x).writeByte(a.y).writeInt(a.z).writeByte(a.side);}
    private static Address fluid(ByteBuf b,String world,int dimension){
        return new Address(world,dimension,b.readInt(),b.readUnsignedByte(),b.readInt(),b.readUnsignedByte());
    }
    private static int count(ByteBuf b,int max){
        int n=b.readUnsignedShort();if(n>max){throw invalid();}return n;
    }
    private static IllegalArgumentException invalid(){return new IllegalArgumentException("联机机器核验数据无效");}
    public static String text(ByteBuf b){
        int size=count(b,30000);if(size>b.readableBytes()){throw invalid();}
        byte[] bytes=new byte[size];b.readBytes(bytes);return new String(bytes,StandardCharsets.UTF_8);
    }
    public static void text(ByteBuf b,String text){
        byte[] bytes=text.getBytes(StandardCharsets.UTF_8);
        if(bytes.length>30000){throw invalid();}
        b.writeShort(bytes.length).writeBytes(bytes);
    }
}
