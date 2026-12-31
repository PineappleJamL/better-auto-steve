package org.betterautosteve.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.network.RemoteProtocol.Move;
import org.betterautosteve.network.RemoteProtocol.Moved;
import org.betterautosteve.network.RemoteProtocol.Port;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 只测回执组装和访问范围，不派发世界写入。 */
public final class TransferObservationTest {
    private static final String WATER="5:water:null";
    private static final class Source implements TransferObservation.Source {
        int reads,items,fluids,carriers,inputs;
        Stack remaining=new Stack("ore",2,64,64);
        @Override public Stack input(Endpoint endpoint){
            assert endpoint.slot==4&&endpoint.doubleChestAxis==0;
            inputs++;
            return remaining;
        }
        boolean changed,overflow;
        @Override public List<Stack> bag(){
            List<Stack> slots=new ArrayList<>(Collections.nCopies(36,new Stack(null,0,64,64)));
            slots.set(35,new Stack("cell",changed&&reads>0?2:1,64,64));reads++;
            return slots;
        }
        @Override public Contents contents(int index){
            assert index==35;
            carriers++;
            return new Contents(WATER,1000,false);
        }
        @Override public Stack item(Endpoint endpoint,Map<String,Contents> contents){
            assert endpoint.doubleChestAxis!=0:"清理后的输入不能按输出槽读取";
            assert endpoint.slot==53&&endpoint.doubleChestAxis==1;
            items++;
            return new Stack("ore",3,64,64);
        }
        @Override public List<Tank> fluids(Address at){
            assert at.side==2;
            fluids++;
            return Collections.nCopies(overflow?257:1,Tank.fromIdentity(WATER,1700,2000));
        }
    }
    private static Moved observe(Move request,Source source)throws Exception {
        Moved result=new Moved(request,1,"");result.moved=1;
        TransferObservation.capture(request,result,source);
        ByteBuf buf=Unpooled.buffer();
        try{
            result.toBytes(buf);
            Moved copy=new Moved();copy.fromBytes(buf);
            assert buf.readableBytes()==0&&copy.moved==1&&copy.bag.size()==36&&source.carriers==1;
            for(int n=0;n<36;n++){assert copy.bag.get(n).slot==n;}
            assert copy.bag.get(35).contents.amountMb==1000;
            return copy;
        }finally{buf.release();}
    }
    private static void refused(Move request,Source source)throws Exception {
        Moved result=new Moved(request,1,"");result.moved=1;
        try{TransferObservation.capture(request,result,source);throw new AssertionError("拒绝不可靠的回执");}
        catch(IllegalArgumentException|IllegalStateException expected){
            assert result.bag.isEmpty()&&result.state.rows.isEmpty()&&result.state.fluids.isEmpty();
        }
    }
    public static void main(String[] args)throws Exception {
        Port item=Port.item(Endpoint.doubleChest("world",180,1,64,1,1,53));
        Port fluid=Port.fluid(new Address("world",180,1,64,1,2));
        Move take=new Move(5,2,item,"ore",1,false,1);
        Source source=new Source();Moved result=observe(take,source);
        assert source.items==1&&source.fluids==0&&result.state.rows.size()==1;
        assert result.state.rows.get(0).slot==53&&result.state.rows.get(0).count==3;
        Move cleanup=new Move(5,3,Port.item(Endpoint.inventory("world",180,1,64,1,7,4,3)),"ore",3,false,2);
        cleanup.inputCleanup=true;cleanup.target.automaticItemSide=true;
        source=new Source();result=observe(cleanup,source);
        assert source.inputs==1&&source.items==0&&result.state.rows.size()==1;
        assert result.state.rows.get(0).slot==4&&result.state.rows.get(0).count==2&&result.state.rows.get(0).contents==null;
        source=new Source();source.remaining=new Stack("other",2,64,64);refused(cleanup,source);
        source=new Source();source.remaining=new Stack("ore",1,64,64);refused(cleanup,source);
        source=new Source();source.changed=true;refused(cleanup,source);
        source=new Source();cleanup.amount=1;source.remaining=new Stack(null,0,64,64);
        assert observe(cleanup,source).state.rows.get(0).count==0;
        Move drain=new Move(5,4,fluid,WATER,300,false,3);
        source=new Source();result=observe(drain,source);
        assert source.items==0&&source.fluids==1&&result.state.fluids.get(0).amount==1700;
        for(Port p:new Port[]{item,fluid}){
            source=new Source();result=observe(new Move(5,6,p,p==item?"ore":WATER,1,true,5),source);
            assert source.items==0&&source.fluids==0&&result.state.rows.isEmpty()&&result.state.fluids.isEmpty();
        }
        source=new Source();source.changed=true;refused(take,source);
        source=new Source();source.overflow=true;refused(drain,source);
        take.target.slots.add(52);source=new Source();refused(take,source);
        assert source.items==0&&source.reads==0;
        System.out.println("TransferObservationTest OK");
    }
}
