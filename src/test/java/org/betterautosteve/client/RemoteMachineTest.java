package org.betterautosteve.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.ToNumberPolicy;
import com.google.gson.reflect.TypeToken;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import org.betterautosteve.task.RemoteMachineRoute;
import org.betterautosteve.task.SerialRouteStore;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.*;
import org.betterautosteve.client.MachineIsolationTest.Player;
import org.betterautosteve.client.MachineIsolationTest.Single;
import org.betterautosteve.client.MachineIsolationTest.World;
import org.betterautosteve.client.RemoteMachine.Request;
import org.betterautosteve.client.RemoteMachine.Reply;
import org.betterautosteve.inventory.GtVirtualCircuit;
import org.betterautosteve.network.RemoteProtocol;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 服务端归属必须来自本轮世界。客户端只提供已选端口，自动清空不得自行指定另一台机器。 */
public final class RemoteMachineTest {
    private static final String KEY="{\"handlerName\":\"gt.recipe.blastfurnace\",\"ingredients\":["
            +"{\"Count\":1,\"Damage\":0,\"strId\":\"m:ore\"}],\"result\":{\"Count\":0,\"Damage\":0,\"strId\":\"m:out\"}}";
    private static final String RAW="5:m:ore:0:null",OUT="5:m:out:0:null";
    private final World world=new World();
    private final Player player=new Player(world);
    private final Single single=world.place(1,new Single());
    private final RemoteMachine.Locks locks=new RemoteMachine.Locks();
    private final RemoteMachine.Server server;
    private boolean allow=true;
    private int writes;
    private long serial;
    private RemoteMachineTest()throws Exception{
        java.lang.reflect.Field access=MachineIsolationTest.class.getDeclaredField("API");
        access.setAccessible(true);
        server=new RemoteMachine.Server(locks,(MachineIsolation.Access)access.get(null),(p,point,setting)->{
            if(point.x!=1){throw new AssertionError("越权写入");}
            writes++;single.mInventory[4]=null;
        });
    }
    private static Endpoint circuit(int x){return Endpoint.block("w",0,x,64,9,GtVirtualCircuit.ADAPTER,1,0,-1);}
    private RemoteMachine machine(boolean explicit){return machine(explicit,1);}
    private RemoteMachine machine(boolean explicit,int x){return machine(explicit,x,false);}
    private RemoteMachine machine(boolean explicit,int x,boolean repeated){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(1,KEY,OUT,1,1,Collections.singletonMap(RAW,1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("test",Collections.singletonList(recipe),Collections.singletonList(1));
        List<Node> nodes=new ArrayList<>();
        Endpoint input=Endpoint.inventory("w",0,x,64,9,8,5,-1),output=Endpoint.inventory("w",0,x,64,9,8,7,-1);
        if(explicit){nodes.add(new Node("set",Kind.SET_CIRCUIT,null,7,circuit(1),null));}
        if(repeated){nodes.add(new Node("again",Kind.SET_CIRCUIT,null,0,circuit(1),null));}
        nodes.add(new Node("in",Kind.ITEM_INPUT,RAW,1,input,null));
        nodes.add(new Node("out",Kind.ITEM_OUTPUT,OUT,1,output,null));
        List<String> ids=new ArrayList<>();for(Node node:nodes){ids.add(node.id);}
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(input,RAW),SerialRecipeConfiguration.Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(output,OUT),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("w",player.getUniqueID().toString(),0,nodes).withRecipes(new SerialRecipeConfiguration(
                Collections.singletonList(new SerialRecipeConfiguration.Group(1,KEY,ids,caps))));
        return new RemoteMachine(route,SerialRecipePlan.batch(plan,route,1,1),recipe,null,null);
    }
    private Reply send(Request request){
        request.id=++serial;request.session=42;
        ByteBuf b=Unpooled.buffer();
        try{
            request.toBytes(b);
            Request message=new Request();message.fromBytes(b);check(!b.isReadable());
            Reply response=server.handle(player,world,message,(x,y,z,write)->!write||allow);
            b.clear();response.toBytes(b);Reply result=new Reply();result.fromBytes(b);
            check(request.accepts(result)&&!b.isReadable());result.id++;
            check(!request.accepts(result));result.id--;
            return result;
        }finally{b.release();}
    }
    private static void check(boolean ok){if(!ok){throw new AssertionError();}}
    private static void originalTrees()throws Exception{
        Gson json=new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();
        java.lang.reflect.Method decode=SerialRouteStore.class.getDeclaredMethod("decode",Map.class,String.class);
        decode.setAccessible(true);
        int machines=0,bindings=0;
        for(String name:Arrays.asList("32612","32602","1426","23355")){
            byte[] bytes=Files.readAllBytes(Paths.get("src/test/fixtures/r18-supply",name+".json"));
            JsonObject data=JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();
            java.lang.reflect.Type type=new TypeToken<Map<String,Object>>(){}.getType();
            ExecutionPlan plan=ExecutionPlan.fromData(json.fromJson(data.get("plan"),type));
            Map<String,Object> encoded=json.fromJson(data.get("route"),type);
            SerialRoute route=(SerialRoute)decode.invoke(null,encoded,encoded.get("key"));
            for(SerialRecipeConfiguration.Group group:route.recipes.groups){
                ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
                if(recipe.recipeKey.contains("ShapedRecipeHandler")){continue;}
                SerialRecipePlan.Batch batch=SerialRecipePlan.batch(plan,route,recipe.id,1);
                Map<Node,Integer> retained=new LinkedHashMap<>(),credits=new LinkedHashMap<>();
                for(Node node:batch.nodes){
                    if(node.kind==Kind.FLUID_INPUT){retained.put(node,512);credits.put(node,Math.toIntExact(node.amount/2));}
                }
                RemoteMachineRoute original=new RemoteMachineRoute(route,batch,recipe,retained,credits);
                ByteBuf b=Unpooled.buffer();
                try{
                    original.write(b);
                    RemoteMachineRoute copy=RemoteMachineRoute.read(b,route.dimension,route.playerUuid);
                    check(!b.isReadable()&&copy.batch.nodes.size()==batch.nodes.size());
                    check(CircuitRequirement.of(recipe)==CircuitRequirement.of(copy.recipe));
                    for(int i=0;i<batch.nodes.size();i++){
                        Node source=batch.nodes.get(i),received=copy.batch.nodes.get(i);
                        check(source.kind==received.kind&&source.id.equals(received.id)&&source.amount==received.amount);
                        check(Objects.equals(source.identity,received.identity));
                        check(Objects.equals(retained.get(source),copy.retained.get(received)));
                        check(Objects.equals(credits.get(source),copy.credits.get(received)));
                    }
                    for(org.betterautosteve.task.CatalystRouteBindings.Binding binding:copy.route.catalystBindings){
                        check(binding.recipeNodeId==recipe.id);
                        for(String key:binding.catalystSlots.keySet()){
                            check(recipe.catalysts.get(key).equals(copy.recipe.catalysts.get(key)));
                        }
                        bindings++;
                    }
                    machines++;
                }finally{b.release();}
            }
        }
        check(machines==14&&bindings==7);
    }
    private void sharedMachine()throws Exception{
        java.lang.reflect.Field access=MachineIsolationTest.class.getDeclaredField("API");
        access.setAccessible(true);
        RemoteMachine.Server other=new RemoteMachine.Server(locks,(MachineIsolation.Access)access.get(null),
                (p,at,number)->{throw new AssertionError("另一连接无权改电路");});
        RemoteMachine first=machine(true),second=machine(true);
        check(send(first.start()).ok);
        Request next=second.start();next.id=1;next.session=43;
        Player peer=new Player(world);
        Reply conflict=other.handle(peer,world,next,(x,y,z,write)->true);
        check(conflict.ok&&conflict.conflict);
        other.cancel();
        next.id++;
        check(other.handle(peer,world,next,(x,y,z,write)->true).conflict);
        RemoteProtocol.Move take=new RemoteProtocol.Move(43,3,RemoteProtocol.Port.item(
                Endpoint.inventory("w",0,1,64,9,8,5,-1)),RAW,1,false,1);
        try{other.beforeMove(take);throw new AssertionError("不能借工作台取料访问在途机器");}
        catch(IllegalStateException expected){check(writes==0);}
        org.betterautosteve.network.RemoteStockAccessTest.cancelWhenFull(server);
        next.id++;
        Reply fresh=other.handle(peer,world,next,(x,y,z,write)->true);
        check(fresh.ok&&!fresh.conflict);
        other.cancel();
        check(!send(machine(true).start()).conflict);
    }
    private void changedCircuit(){
        RemoteMachine batch=machine(true);
        check(send(batch.start()).ok);
        check(send(batch.setting(circuit(1),7)).ok);
        MachineIsolationTest.Stack ghost=new MachineIsolationTest.Stack();
        ghost.number=7;single.mInventory[4]=ghost;
        Endpoint input=Endpoint.inventory("w",0,1,64,9,8,5,-1);
        RemoteOp feed=new RemoteOp(RemoteOp.Kind.FEED,input,null,RAW,1,null);
        check(send(batch.check(feed)).ok);
        RemoteProtocol.Move move=new RemoteProtocol.Move(42,++serial,RemoteProtocol.Port.item(input),RAW,1,true,1);
        ghost.number=8;
        try{server.beforeMove(move);throw new AssertionError("电路在核验后被修改，不得投料");}
        catch(IllegalStateException expected){check(writes==1);}
    }
    private void repeated(){
        RemoteMachine machine=machine(true,1,true);
        check(send(machine.start()).ok);
        check(send(machine.setting(circuit(1),7)).ok);
        check(send(machine.setting(circuit(1),0)).ok&&writes==2);
        Endpoint input=Endpoint.inventory("w",0,1,64,9,8,5,-1);
        RemoteOp feed=new RemoteOp(RemoteOp.Kind.FEED,input,null,RAW,1,null);
        check(send(machine.check(feed)).ok);
        RemoteProtocol.Move move=new RemoteProtocol.Move(42,++serial,RemoteProtocol.Port.item(input),RAW,1,true,1);
        server.beforeMove(move);server.moved(1,64,9,true,1);
        check(send(machine.check(feed)).ok);
        try{server.beforeMove(move);throw new AssertionError("同批投入额度已用尽，重发不应获得授权");}
        catch(IllegalStateException expected){/* 已经实际投入同一槽的数量不能再次花费。 */}
        server.cancel();
        try{server.beforeMove(move);throw new AssertionError("已撤销的机器不应退化为无核验投料");}
        catch(IllegalStateException expected){/* 当前没有机器批次，工作台仍能取料，不能投料。 */}
        move.deposit=false;move.acceptedTargetItems.clear();server.beforeMove(move);
    }
    private void multi()throws Exception{
        MachineIsolationTest.Control owner=world.place(4,new MachineIsolationTest.Control());
        java.lang.reflect.Method link=MachineIsolationTest.class.getDeclaredMethod("link",MachineIsolationTest.Control.class,
                List.class,MachineIsolationTest.Hatch.class);
        link.setAccessible(true);
        for(int x=2;x<=3;x++){
            MachineIsolationTest.Bus bus=world.place(x,new MachineIsolationTest.Bus());
            link.invoke(null,owner,owner.mInputBusses,bus);
        }
        check(send(machine(false,2).start()).ok);
        check(send(machine(false,3).start()).conflict);
        Reply independent=send(machine(false,1).start());
        check(independent.ok&&!independent.conflict);
        server.cancel();
    }
    private void unloaded(){
        RemoteMachine first=machine(false);
        Object singleTile=world.tiles.remove(1);
        int before=world.reads;
        Reply retry=send(first.start());
        check(retry.ok&&retry.approach&&world.reads==before);
        first.opened(retry);
        check(first.approach().x()==1&&!first.approach().write());
        world.tiles.put(1,singleTile);
        Reply entered=send(first.start());
        first.opened(entered);
        check(entered.ok&&!entered.approach&&first.approach()==null);
    }
    private void ordinaryInput(){
        single.mInventory[5]="old";
        RemoteMachine batch=machine(false);
        batch.opened(send(batch.start()));
        RemoteOp read=batch.cleanup();
        check(read.inputCleanup&&read.kind==RemoteOp.Kind.READ);
        check(batch.cleaned(read,new RemoteOp.Result(Collections.emptyList(),Collections.singletonMap(5,
                new org.betterautosteve.task.WorkbenchTransaction.Stack("old",2,64,64)),Collections.emptyMap(),
                Collections.emptyMap(),0,null)));
        RemoteOp take=batch.cleanup();
        check(take.kind==RemoteOp.Kind.ITEM_CLEAR&&take.serverMove()&&!take.deposit());
        check(send(batch.check(take)).ok);
        RemoteProtocol.Move move=new RemoteProtocol.Move(42,++serial,RemoteProtocol.Port.item(take.item),"old",2,false,1);
        move.inputCleanup=true;
        server.beforeMove(move);
        move.target.port.slot=7;
        try{server.beforeMove(move);throw new AssertionError("清理不能借用输出槽");}
        catch(IllegalStateException expected){/* 不允许改写授权槽 */ }
    }
    private void run(){
        single.mInventory[5]="old";
        RemoteMachine dirty=machine(false);
        Reply residue=send(dirty.start());
        check(residue.ok&&residue.residue&&writes==0);
        dirty.opened(residue);
        RemoteOp read=dirty.cleanup();
        check(read.kind==RemoteOp.Kind.READ&&read.item.slot==5&&read.inputCleanup);
        read.nativeCleanup=true;
        check(dirty.cleaned(read,new RemoteOp.Result(Collections.emptyList(),Collections.singletonMap(5,
                new org.betterautosteve.task.WorkbenchTransaction.Stack("old",2,64,64)),Collections.emptyMap(),
                Collections.emptyMap(),0,null)));
        RemoteOp take=dirty.cleanup();
        check(take.kind==RemoteOp.Kind.RETURN&&take.amount==2&&"old".equals(take.identity));
        check(send(dirty.check(take)).ok);
        check(dirty.cleaned(take,new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyMap(),2,null)));
        check(dirty.cleanup()==null);
        check(!send(dirty.check(new RemoteOp(RemoteOp.Kind.FEED,take.item,null,RAW,1,null))).ok);
        server.cancel();single.mInventory[5]=null;
        RemoteMachine storing=machine(false);
        check(send(storing.start()).ok);
        Endpoint chest=Endpoint.inventory("w",0,20,64,9,27,4,0);
        RemoteOp stow=RemoteOp.stow(chest,"surplus",2,3,4);
        check(send(storing.check(stow)).ok);
        RemoteProtocol.Move store=new RemoteProtocol.Move(42,++serial,RemoteProtocol.Port.item(chest),"surplus",3,true,1);
        store.bagSlot=2;store.bagCount=3;store.bagTotal=4;
        server.beforeMove(store);server.moved(chest.x,chest.y,chest.z,true,3);
        single.mInventory[5]="unexpected";
        check(!send(storing.check(new RemoteOp(RemoteOp.Kind.FEED,take.item,null,RAW,1,null))).ok);
        single.mInventory[5]=null;server.cancel();
        RemoteMachine ready=machine(false);
        check(send(ready.start()).ok);
        RemoteOp feed=new RemoteOp(RemoteOp.Kind.FEED,take.item,null,RAW,1,null);
        check(send(ready.check(feed)).ok);
        RemoteProtocol.Move move=new RemoteProtocol.Move(42,++serial,RemoteProtocol.Port.item(take.item),RAW,1,true,1);
        move.target.port.slot++;
        try{server.beforeMove(move);throw new AssertionError("错误槽位获得授权");}catch(IllegalStateException denied){/* 正确拒绝。 */}
        move.target.port.slot--;server.beforeMove(move);
        server.moved(1,64,9,true,1);
        single.mInventory[5]="fed";
        RemoteOp collect=new RemoteOp(RemoteOp.Kind.COLLECT,take.item.inventorySlot(8,7,-1),null,OUT,1,null);
        check(send(ready.check(collect)).ok);
        single.tile.active=true;
        check(send(ready.check(take)).conflict);
        single.tile.active=false;
        check(send(ready.check(take)).ok);
        single.mInventory[5]=null;server.cancel();
        single.mInventory[4]=new MachineIsolationTest.Stack();
        RemoteMachine first=machine(false),other=machine(false);
        Reply opened=send(first.start());
        check(opened.ok&&opened.clear!=null&&opened.clear.x==1&&writes==0);
        check(send(other.start()).conflict);
        check(!send(first.setting(circuit(2),-1)).ok&&writes==0);
        server.cancel();
        first=machine(false);check(send(first.start()).ok);
        allow=false;
        check(!send(first.setting(circuit(1),-1)).ok&&writes==0);
        server.cancel();allow=true;
        first=machine(false);check(send(first.start()).ok);
        check(send(first.setting(circuit(1),-1)).ok&&writes==1);
        check(!send(first.setting(circuit(1),-1)).ok&&writes==1);
        server.cancel();
        RemoteMachine explicit=machine(true);
        check(send(explicit.start()).ok);
        check(!send(explicit.setting(circuit(1),6)).ok&&writes==1);
        server.cancel();
        explicit=machine(true);check(send(explicit.start()).ok);
        check(send(explicit.setting(circuit(1),7)).ok&&writes==2);
        check(!send(explicit.setting(circuit(1),7)).ok&&writes==2);
        server.cancel();single.tile.locked=true;
        check(!send(machine(false).start()).ok);
        single.tile.locked=false;
        single.mInventory[4]=new MachineIsolationTest.Stack();
        first=machine(false);check(send(first.start()).clear!=null);
        world.place(1,new Single()).mInventory[4]=new MachineIsolationTest.Stack();
        check(!send(first.setting(circuit(1),-1)).ok&&writes==2);
    }
    public static void main(String[] args)throws Exception{
        originalTrees();
        new RemoteMachineTest().unloaded();
        new RemoteMachineTest().ordinaryInput();
        new RemoteMachineTest().sharedMachine();
        new RemoteMachineTest().changedCircuit();
        new RemoteMachineTest().repeated();
        new RemoteMachineTest().multi();
        new RemoteMachineTest().run();
        System.out.println("RemoteMachineTest passed");
    }
}
