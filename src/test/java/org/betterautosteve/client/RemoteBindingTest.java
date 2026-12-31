package org.betterautosteve.client;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Collections;
import org.betterautosteve.client.BindingScan.Finding;
import org.betterautosteve.client.BindingScan.Target;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.network.RemoteProtocol.Query;
import org.betterautosteve.network.RemoteProtocol.Snapshot;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 静态复核不得读库存，也不得把尚未回复的端口记为有效。 */
public final class RemoteBindingTest {
    private static final Endpoint SLOT=Endpoint.inventory("w",0,1,64,2,8,6,1);
    private static void check(boolean ok){if(!ok){throw new AssertionError();}}
    private static Query roundTrip(Target target){
        Query q=RemoteBinding.request(target);
        q.session=42;q.requestId=1;
        ByteBuf b=Unpooled.buffer();
        try{
            q.toBytes(b);Query copy=new Query();copy.fromBytes(b);
            check(!b.isReadable()&&RemoteBinding.valid(copy));
            Target restored=RemoteBinding.target(copy);
            check(restored.kind==target.kind&&restored.catalyst==target.catalyst);
            check(target.item!=null?restored.item.toData().equals(target.item.toData()):
                    restored.fluid.toData().equals(target.fluid.toData()));
            return copy;
        }finally{b.release();}
    }
    private static void waiting()throws Exception{
        String player="00000000-0000-0000-0000-000000000001";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(7,"recipe","sheet",1,1,Collections.singletonMap("material",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("main",Collections.singletonList(recipe),Collections.singletonList(7));
        SerialRoute.Node node=new SerialRoute.Node("feed",Kind.ITEM_INPUT,"material",1,SLOT,null);
        SerialRoute route=new SerialRoute("w",player,0,Collections.singletonList(node)).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                        7,"recipe",Collections.singletonList(node.id),Collections.emptyMap()))));
        BindingReview.Check scan=new BindingReview.Check("episode",Collections.singletonList(
                new ChainPreflight.Job("main",plan,route,null,null,null)));
        check(scan.poll(target->Finding.PENDING)==null);
        check(scan.poll(target->Finding.PENDING)==null);
        BindingReview review=scan.poll(target->Finding.invalid("已拆除"));
        check(review!=null&&review.invalid()&&review.issues.size()==1&&review.issues.get(0).nodeId.equals("feed"));
    }
    public static void main(String[] args)throws Exception{
        waiting();
        Query q=roundTrip(new Target(Kind.ITEM_INPUT,SLOT,null,false));
        roundTrip(new Target(Kind.ITEM_OUTPUT,Endpoint.doubleChest("w",0,1,64,2,1,30),null,false));
        roundTrip(new Target(Kind.BIND_CATALYST,SLOT,null,true));
        roundTrip(new Target(Kind.CRAFT,Endpoint.block("w",0,1,64,2,"minecraft-workbench",1,0,-1),null,false));
        roundTrip(new Target(Kind.SET_CIRCUIT,Endpoint.block("w",0,1,64,2,"gt-virtual-circuit",1,0,-1),null,false));
        roundTrip(new Target(Kind.FLUID_INPUT,null,new Address("w",0,1,64,2,1),false));
        q.onSite=true;check(!RemoteBinding.valid(q));q.onSite=false;
        q.survey=1;check(!RemoteBinding.valid(q));q.survey=0;
        q.slots.add(6);check(!RemoteBinding.valid(q));q.slots.clear();
        q.input="SET_CIRCUIT";check(!RemoteBinding.valid(q));q.input="ITEM_INPUT";
        q.port.slot=8;check(!RemoteBinding.valid(q));q.port.slot=6;
        BindingProbeTest.World world=new BindingProbeTest.World();
        BindingProbeTest.Player player=new BindingProbeTest.Player(world);
        world.loaded=false;
        Snapshot reply=new Snapshot();
        reply.status=RemoteBinding.inspect(player,world,q,reply);
        check(reply.status==3&&reply.reason.contains("区块未加载")&&world.reads==0&&reply.rows.isEmpty()&&reply.fluids.isEmpty());
        check(RemoteBinding.finding(reply).unknown);
        reply.status=4;reply.reason="已拆除";check(!RemoteBinding.finding(reply).unknown);
        reply.status=1;reply.reason="";check(RemoteBinding.finding(reply)==null);
        reply.status=0;
        try{RemoteBinding.finding(reply);throw new AssertionError();}catch(IllegalStateException expected){/* 未知不能放行。 */}
        System.out.println("RemoteBindingTest passed");
    }
}
