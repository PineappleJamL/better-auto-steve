package org.betterautosteve.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.betterautosteve.network.RemoteProtocol.*;
import org.betterautosteve.network.RemoteStockServer.Permit;
import org.betterautosteve.network.RemoteStockServer.Session;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.inventory.GenericFluidPort.Address;

/** 一次许可不能跨连接、重放、换物、换槽、换箱或改变方向。 */
public final class ServerMoveTest {
    private ServerMoveTest(){}
    public static void main(String[] args)throws Exception {
        Port p=Port.item(Endpoint.doubleChest("scope",180,2,65,3,1,53));
        Object a=new Object(),b=new Object();
        Session session=new Session(3,a,b);
        assert !session.accept(1,9)&&session.accept(3,10);
        assert !session.accept(3,10)&&!session.accept(3,9)&&session.accept(3,11);
        Move request=wire(new Move(3,10,p,"ore",64,false,0));
        Move commit=wire(new Move(3,11,p,"ore",64,false,10));
        Permit permit=new Permit(request,a,b,1);
        assert request.valid()&&permit.accepts(commit,a,b,2);
        assert !permit.accepts(commit,a,new Object(),2)&&!permit.accepts(commit,b,a,2);
        assert !permit.accepts(commit,a,b,10000000002L);
        assert !permit.accepts(new Move(3,11,p,"ore",65,false,10),a,b,2);
        assert !permit.accepts(new Move(3,11,p,"ore",64,true,10),a,b,2);
        assert !permit.accepts(new Move(3,11,p,"iron",64,false,10),a,b,2);
        assert !permit.accepts(new Move(4,11,p,"ore",64,false,10),a,b,2);
        assert !permit.accepts(new Move(3,11,p,"ore",64,false,9),a,b,2);
        assert !permit.accepts(new Move(3,11,Port.item(Endpoint.doubleChest("scope",180,2,65,3,1,52)),"ore",64,false,10),a,b,2);
        assert RemoteStockServer.cancelled(new Cancel(3,11),commit);
        assert !RemoteStockServer.cancelled(new Cancel(4,11),commit)&&!RemoteStockServer.cancelled(new Cancel(3,10),commit);
        Move feed=new Move(3,12,Port.item(Endpoint.inventory("scope",180,4,65,3,4,1,2)),"ore",1,true,0);
        feed.acceptedTargetItems.add("unified");
        Move candidate=wire(feed);assert candidate.valid()&&candidate.acceptedTargetItems.equals(feed.acceptedTargetItems);
        candidate.target.catalysts.add(1);assert !candidate.valid();
        candidate.target.catalysts.add(0);assert !candidate.target.valid();
        Move liquid=wire(new Move(3,12,Port.fluid(new Address("scope",180,1,65,4,1)),"5:water:null",500,true,0));
        assert liquid.valid()&&liquid.target.kind==1&&liquid.target.slots.isEmpty();
        liquid.target.slots.add(4);assert !liquid.valid();
        commit.target.slots.add(2);assert !commit.valid();
        Path dir=Files.createTempDirectory("server-move-test");
        UUID player=UUID.randomUUID();
        Path file=dir.resolve(player+".jsonl");
        try{
            ServerMoveJournal journal=new ServerMoveJournal(dir,player,request);
            assert Files.readAllLines(file).get(0).contains("INTENT");
            journal.confirm(7);
            List<String> lines=Files.readAllLines(file);
            assert lines.size()==2&&lines.get(1).contains("CONFIRMED")&&lines.get(1).contains("ore");
        }finally{Files.deleteIfExists(file);Files.deleteIfExists(dir);}
        System.out.println("ServerMoveTest OK");
    }
    private static Move wire(Move input){
        ByteBuf buffer=Unpooled.buffer();
        try{
            input.toBytes(buffer);Move result=new Move();result.fromBytes(buffer);
            assert !buffer.isReadable();
            return result;
        }finally{buffer.release();}
    }
}
