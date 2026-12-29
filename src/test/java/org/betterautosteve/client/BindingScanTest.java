package org.betterautosteve.client;

import org.betterautosteve.client.BindingScan.Finding;
import org.betterautosteve.client.BindingScan.Issue;
import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings.Binding;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 多树共享端点、不同节点用途和同一编辑节点的分槽均不能丢失或误合并。 */
public final class BindingScanTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final Endpoint INPUT=Endpoint.inventory("world",0,1,64,0,12,5,1);
    private static final Address TANK=new Address("world",0,2,64,0,3);
    private static int checks;

    private static void check(boolean test,String reason){
        if(!test){throw new AssertionError(reason);}
        checks++;
    }
    private static ExecutionPlan.Node recipe(int id,String output){
        return new ExecutionPlan.Node(id,"recipe"+id,output,1,1,Collections.singletonMap("material",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
    }
    private static Job job(String scope,boolean child){
        List<Node> nodes=Arrays.asList(
                new Node("feed",Kind.ITEM_INPUT,"material",1,INPUT,null),
                new Node("feed~slot1",Kind.ITEM_INPUT,"material",0,INPUT.inventorySlot(12,6,1),null),
                new Node("feed~slot2",Kind.ITEM_INPUT,"material",0,Endpoint.inventory("world",0,3,64,0,12,5,1),null),
                new Node("other",Kind.ITEM_INPUT,"material",1,INPUT,null),
                new Node("tank",Kind.FLUID_INPUT,"fluid",1,null,TANK),
                new Node("mold",Kind.BIND_CATALYST,null,0,null,null),
                new Node("circuit",Kind.SET_CIRCUIT,null,4,Endpoint.block("world",0,4,64,0,"gt-virtual-circuit",1,0,-1),null),
                Node.craft("bench",8,1,Endpoint.block("world",0,5,64,0,"minecraft-workbench",1,0,-1)),
                new Node("out",Kind.ITEM_OUTPUT,"plate",1,INPUT,null),
                new Node("liquid",Kind.FLUID_OUTPUT,"water",1,null,TANK),
                Node.collection("all",new SerialRoute.CollectionOutput(Arrays.asList(
                        new SerialRoute.Resource(false,"plate",1),new SerialRoute.Resource(true,"water",1)),
                        Arrays.asList(INPUT,INPUT.inventorySlot(12,7,1)),Collections.singletonList(TANK))));
        ExecutionPlan.Node first=recipe(5,child?"wire":"sheet"),second=recipe(8,"plate");
        ExecutionPlan plan=ExecutionPlan.compile(scope,Arrays.asList(first,second),Arrays.asList(5,8));
        Group a=new Group(5,"recipe5",Arrays.asList("feed","feed~slot1","feed~slot2","other","tank","mold","circuit"),Collections.emptyMap());
        Group b=new Group(8,"recipe8",Arrays.asList("bench","out","liquid","all"),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(Arrays.asList(a,b)))
                .withCatalystBindings(Collections.singletonList(Binding.forSlots(5,"recipe5",Collections.singletonMap("lens",INPUT),"mold")));
        return new Job(scope,plan,route,null,null,child?first:null);
    }

    private static Issue find(List<Issue> rows,Job job,String nodeId,boolean unknown){
        return rows.stream().filter(row->row.job==job&&row.nodeId.equals(nodeId)&&row.unknown==unknown)
                .findFirst().orElseThrow(()->new AssertionError("未找到 "+job.scope+" "+nodeId+" "+unknown));
    }

    public static void main(String[] args)throws Exception{
        Job root=job("root",false),child=job("child",true);
        BindingScan scan=new BindingScan(Arrays.asList(root,child,job("child",true)));
        int[] probes={0};
        BindingScan.Probe probe=target->{
            probes[0]++;
            if(target.catalyst){
                check(target.kind==Kind.BIND_CATALYST,"催化剂须单独核验");
                return Finding.invalid("原生槽失效");
            }
            if(target.kind==Kind.FLUID_INPUT){return Finding.unknown("区块未加载");}
            if(target.kind==Kind.ITEM_INPUT&&target.item.x==3){return Finding.unknown("权限暂不可核验");}
            if(target.kind==Kind.ITEM_OUTPUT&&target.item.slot==7){return Finding.unknown("暂不可读");}
            return Finding.invalid("失效 "+target.kind);
        };
        for(int tick=0;tick<20&&!scan.tick(probe);tick++){ }
        List<Issue> rows=scan.issues();
        check(rows.size()==22,"每棵树应有九个可编辑节点，其中两项同时存在失效和未知端口，实际 "+rows.size());
        check(probes[0]==10,"完全相同的绑定只检查一次，不同用途分开核验 "+probes[0]);
        for(Job job:Arrays.asList(root,child)){
            Issue feed=find(rows,job,"feed",false);
            check(feed.recipeId==5&&feed.output.equals(job.output())&&"物品输入".equals(feed.kind),"分槽定位首节点和真实产物");
            check(feed.position.contains("(1,64,0)")&&feed.position.contains("5")&&feed.position.contains("6"),"同一输入下保留全部槽位");
            check(find(rows,job,"feed",true).position.contains("(3,64,0)"),"未知端口独立显示");
            check(find(rows,job,"other",false).reason.equals(feed.reason),"同端口不同节点不能吞并");
            check(find(rows,job,"tank",true).reason.equals("区块未加载"),"区块未加载不得当作拆除");
            check(find(rows,job,"mold",false).reason.equals("原生槽失效"),"模具槽与通用输入槽不可共用判断");
            check(find(rows,job,"circuit",false).kind.equals("设置编程电路"),"电路节点");
            check(find(rows,job,"bench",false).kind.equals("合成"),"合成方块");
            check(find(rows,job,"out",false).recipeId==8&&find(rows,job,"out",false).output.equals("plate"),"所属配方产物优先于书签目标");
            check(find(rows,job,"liquid",false).reason.contains("FLUID_OUTPUT"),"同坐标流体输入输出用途不混用");
            Issue all=find(rows,job,"all",false);
            check(all.kind.equals("共用收货")&&all.position.contains("(2,64,0)")&&all.reason.contains("ITEM_OUTPUT")
                    &&all.reason.contains("FLUID_OUTPUT")&&find(rows,job,"all",true).reason.equals("暂不可读"),"逐端口核实共用收货");
        }
        try{rows.clear();throw new AssertionError("不能修改原问题列表");}
        catch(UnsupportedOperationException expected){checks++;}
        check(scan.tick(target->{throw new AssertionError("已完成不能重复检查");}),"扫描完成后稳定");
        bounded(root);
        legacyAndSides(root);
        System.out.println("BindingScanTest: "+checks+" checks passed");
    }

    private static void legacyAndSides(Job root)throws Exception{
        Binding lens=new Binding(5,"recipe5",Collections.singletonMap("lens",INPUT),Collections.singletonList("feed"),"out");
        SerialRoute route=root.route.withCatalystBindings(Collections.singletonList(lens));
        Job legacy=new Job(root.scope,root.plan,route,null,null,null);
        BindingScan scan=new BindingScan(Collections.singletonList(legacy));
        while(!scan.tick(target->target.catalyst?Finding.invalid("模具槽不存在"):null)){ }
        check(scan.issues().size()==1&&scan.issues().get(0).implicit&&find(scan.issues(),legacy,"feed",false).reason.equals("模具槽不存在"),
                "旧版没有独立模具节点时定位首个投入节点");
        List<Node> nodes=new ArrayList<>(root.route.nodes);
        nodes.set(1,new Node("feed~slot1",Kind.ITEM_INPUT,"material",0,INPUT.inventorySlot(12,5,2),null));
        Job sides=new Job(root.scope,root.plan,root.route.withNodes(nodes),null,null,null);
        BindingScan separate=new BindingScan(Collections.singletonList(sides));
        while(!separate.tick(target->target.kind==Kind.ITEM_INPUT&&target.item.x==1
                ?Finding.invalid("不可用面 "+target.item.side):null)){ }
        Issue issue=find(separate.issues(),sides,"feed",false);
        check(issue.position.contains("面 1")&&issue.position.contains("面 2")
                &&issue.reason.equals("不可用面 1\n不可用面 2"),"同槽不同面不能共用结果或覆盖原原因");
    }

    private static void bounded(Job root)throws Exception{
        List<Endpoint> ports=new ArrayList<>();
        for(int i=0;i<41;i++){ports.add(Endpoint.inventory("world",0,i,64,1,10,0,0));}
        Node all=Node.collection("all",new SerialRoute.CollectionOutput(Collections.singletonList(
                new SerialRoute.Resource(false,"plate",1)),ports,Collections.emptyList()));
        Group group=new Group(8,"recipe8",Collections.singletonList("all"),Collections.emptyMap());
        SerialRoute route=root.route.withNodes(Collections.singletonList(all)).withCatalystBindings(Collections.emptyList())
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        Job job=new Job(root.scope,root.plan,route,null,null,null);
        BindingScan scan=new BindingScan(Collections.singletonList(job));
        int[] calls={0};
        boolean done=false;
        for(int tick=0;tick<20&&!done;tick++){
            int before=calls[0];
            done=scan.tick(target->{calls[0]++;return target.item.x==40?Finding.invalid("已拆除"):null;});
            check(calls[0]-before<=16,"共用收货也要分时检查");
        }
        check(done&&calls[0]==41&&scan.issues().size()==1&&scan.issues().get(0).position.contains("(40,64,1)"),"末尾失效端口不能漏检");
        BindingScan repaired=new BindingScan(Collections.singletonList(job));
        for(int i=0;i<20&&!repaired.tick(target->null);i++){ }
        check(repaired.issues().isEmpty()&&scan.issues().size()==1,"复查读取新状态，不复用旧结果");
    }
}
