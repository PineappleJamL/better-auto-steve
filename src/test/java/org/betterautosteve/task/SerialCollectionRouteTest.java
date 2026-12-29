package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;

/** 共用收货配置版本独立，不改旧输出节点数量语义。 */
public final class SerialCollectionRouteTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        TaskConfiguration.Endpoint slot=TaskConfiguration.Endpoint.inventory("world",0,1,4,2,9,0,1);
        GenericFluidPort.Address port=new GenericFluidPort.Address("world",0,1,4,2,1);
        SerialRoute.Resource item=new SerialRoute.Resource(false,"salt",2),fluid=new SerialRoute.Resource(true,"5:water:null",1500);
        SerialRoute.CollectionOutput group=new SerialRoute.CollectionOutput(Arrays.asList(item,fluid),Collections.singletonList(slot),Collections.singletonList(port));
        SerialRoute.Node node=SerialRoute.Node.collection("shared",group);
        check(node.kind.collection()&&node.ready()&&node.identity==null&&node.amount==0,"共用节点不复用旧单资源门槛字段");
        reject(()->node.pickupThreshold());
        reject(()->new SerialRoute.Node("old",SerialRoute.Kind.COLLECT_OUTPUT,null,0,null,null));
        reject(()->new SerialRoute.CollectionOutput(Arrays.asList(item,item),Collections.singletonList(slot),Collections.emptyList()));
        reject(()->new SerialRoute.Resource(true,"water",0));
        reject(()->new SerialRoute.CollectionOutput(Collections.singletonList(item),Arrays.asList(slot,slot),Collections.emptyList()));
        reject(()->new SerialRoute.CollectionOutput(Collections.singletonList(fluid),Collections.emptyList(),Arrays.asList(port,port)));
        reject(()->new SerialRoute.CollectionOutput(Arrays.asList(item,fluid),Collections.singletonList(slot),Collections.singletonList(new GenericFluidPort.Address("other",0,1,4,2,1))));
        SerialRoute.CollectionOutput missing=new SerialRoute.CollectionOutput(Arrays.asList(item,fluid),Collections.singletonList(slot),Collections.emptyList());
        check(!missing.ready(),"每类必收资源都须配置对应位置");
        String player="00000000-0000-0000-0000-000000000001";
        SerialRoute route=new SerialRoute("world",player,0,Collections.singletonList(node));
        check(route.configurationProblem().isEmpty(),"完整共用配置通过整路线预检");
        reject(()->new SerialRoute("other",player,0,Collections.singletonList(node)));
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","salt",2,2,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("shared",Collections.singletonList(recipe),Collections.singletonList(0));
        Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/collection-route")),"codec-");
        Path file=SerialRouteStore.write(directory,plan,route);
        SerialRoute restored=SerialRouteStore.read(directory,plan,"world",player,0);
        check(restored.nodes.get(0).collection.resources.get(1).amount==1500&&restored.nodes.get(0).collection.itemSlots.size()==1,"schema3往返保留全部精确数量与位置");
        check(new String(Files.readAllBytes(file),java.nio.charset.StandardCharsets.UTF_8).contains("\"schema\":3"),"仅共用收货使用schema3");
        SerialRouteStore.write(directory,plan,new SerialRoute("world",player,0,Collections.singletonList(new SerialRoute.Node("old",SerialRoute.Kind.ITEM_OUTPUT,"salt",2,slot,null))));
        check(SerialRouteStore.read(directory,plan,"world",player,0).nodes.get(0).collection==null,"旧schema仍按旧节点解释");
        System.out.println("SerialCollectionRouteTest: "+checks+" checks passed");
    }
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception{try{action.run();throw new AssertionError("无效共用收货必须拒绝");}catch(IllegalArgumentException|IllegalStateException expected){checks++;}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
