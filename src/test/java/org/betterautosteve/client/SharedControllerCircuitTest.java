package org.betterautosteve.client;

import org.betterautosteve.client.MachineIsolationTest.Bus;
import org.betterautosteve.client.MachineIsolationTest.Control;
import org.betterautosteve.client.MachineIsolationTest.Hatch;
import org.betterautosteve.client.MachineIsolationTest.OutBus;
import org.betterautosteve.client.MachineIsolationTest.OutTank;
import org.betterautosteve.client.MachineIsolationTest.Tank;
import org.betterautosteve.client.MachineIsolationTest.World;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Method;
import java.util.List;

/** 同一条电路总线供两台控制器使用。实际投料口决定本批生产者，不能由监听顺序决定。 */
public final class SharedControllerCircuitTest {
    private static void link(Control controller,List<Hatch> ports,Hatch port)throws ReflectiveOperationException{
        Method connect=MachineIsolationTest.class.getDeclaredMethod("link",Control.class,List.class,Hatch.class);
        connect.setAccessible(true);
        connect.invoke(null,controller,ports,port);
    }
    private static Node item(int x,int slot,boolean input){
        return new Node(input?"feed":"collect",input?Kind.ITEM_INPUT:Kind.ITEM_OUTPUT,input?"ore":"plate",1,
                Endpoint.inventory("w",0,x,64,9,8,slot,-1),null);
    }
    private static Node fluid(int x,int side,boolean input){
        return new Node(input?"fill":"drain",input?Kind.FLUID_INPUT:Kind.FLUID_OUTPUT,input?"water":"steam",1,
                null,new Address("w",0,x,64,9,side));
    }
    private static void check(boolean condition,String reason){if(!condition){throw new AssertionError(reason);}}
    public static void main(String[] args)throws ReflectiveOperationException{
        World world=new World();
        Control left=world.place(1,new Control()),right=world.place(2,new Control());
        Bus a=world.place(3,new Bus()),b=world.place(4,new Bus()),common=world.place(5,new Bus());
        a.selectable=false;b.selectable=false;
        link(left,left.mInputBusses,a);link(right,right.mInputBusses,b);
        link(left,left.mInputBusses,common);link(right,right.mInputBusses,common);
        link(left,left.mOutputBusses,world.place(6,new OutBus()));
        link(right,right.mOutputBusses,world.place(7,new OutBus()));
        Node circuit=new Node("setup",Kind.SET_CIRCUIT,null,3,Endpoint.block("w",0,5,64,9,"gt-virtual-circuit",1,0,-1),null);
        Node feedA=item(3,0,true),feedB=item(4,0,true),outA=item(6,0,false),outB=item(7,0,false);
        MachineIsolation.Result first=world.read(circuit,feedA,outA),second=world.read(circuit,feedB,outB);
        check(first.safeToSwitch&&second.safeToSwitch,"共用电路总线与独立输入应可单独执行");
        check(first.circuitCapable&&second.circuitCapable,"同一总线关联的任一实际投料控制器都必须核对电路要求");
        check(!world.read(circuit,outA).circuitCapable,"只收货不获得电路权限");
        check(first.conflicts(second)&&first.conflicts(world.read(feedB,outB)),"共用总线会影响两侧控制器");
        check(!world.read(feedA,outA).conflicts(world.read(feedB,outB)),"不用共用总线时独立机器仍可并行");
        common.mInventory[7]=new MachineIsolationTest.Stack();
        MachineIsolation.Result unbound=world.read(item(5,0,true),outA);
        check(!unbound.safeToSwitch&&!unbound.clearable&&unbound.circuits.isEmpty(),"不自动清理共用总线电路");
        common.mInventory[7]=null;
        Tank sharedInput=world.place(8,new Tank());OutTank sharedOutput=world.place(9,new OutTank());
        link(left,left.mInputHatches,sharedInput);link(right,right.mInputHatches,sharedInput);
        link(left,left.mOutputHatches,sharedOutput);link(right,right.mOutputHatches,sharedOutput);
        MachineIsolation.Result mixed=world.read(fluid(8,2,true),outA);
        check(mixed.safeToSwitch&&mixed.conflicts(world.read(feedB,outB)),"共用输入罐和单独输出仍占用两个消费者");
        check(world.read(feedA,fluid(9,2,false)).conflicts(world.read(feedB,fluid(9,3,false))),"同一输出罐换面仍须互斥");
        right.tile.active=true;
        check(world.read(fluid(8,2,true),outA).busy,"共用输入罐须等待另一侧完成");
        check(world.read(feedA,fluid(9,2,false)).safeToSwitch,"仅共用输出罐不读取其它控制器的加工状态");
        right.tile.active=false;right.mInputHatches.remove(sharedInput);
        check(!world.ownership(fluid(8,2,true),outA).known,"控制器撤销反向关联后旧归属证明失效");
        System.out.println("SharedControllerCircuitTest passed");
    }
}
