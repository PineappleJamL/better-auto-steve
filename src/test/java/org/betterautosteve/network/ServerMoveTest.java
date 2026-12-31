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
import org.betterautosteve.task.WorkbenchTransaction.Stack;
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
        feed.target.automaticItemSide=true;
        assert wire(feed).target.automaticItemSide;
        Move changed=new Move(3,13,feed.target.port,"ore",1,true,12);
        assert !changed.commits(feed);
        changed.target.automaticItemSide=true;
        assert changed.commits(feed);
        feed.acceptedTargetItems.add("unified");
        Move candidate=wire(feed);assert candidate.valid()&&candidate.acceptedTargetItems.equals(feed.acceptedTargetItems);
        candidate.target.catalysts.add(1);assert !candidate.valid();
        candidate.target.catalysts.add(0);assert !candidate.target.valid();
        Move partial=wire(new Move(3,14,Port.item(Endpoint.inventory("scope",180,4,65,3,4,1,2)),"ore",2,true,0));
        partial.bagSlot=3;partial.bagCount=3;partial.bagTotal=9;
        Move partialCommit=wire(partial);partialCommit.permit=14;partialCommit.target.requestId=15;
        Permit partialPermit=new Permit(partial,a,b,1);
        assert partial.valid()&&partialCommit.valid()&&partialPermit.accepts(partialCommit,a,b,2);
        partialCommit.bagCount=2;assert !partialPermit.accepts(partialCommit,a,b,2);
        partialCommit.bagCount=3;partialCommit.amount=1;assert !partialPermit.accepts(partialCommit,a,b,2);
        partialCommit.amount=2;partialCommit.bagTotal=10;assert !partialPermit.accepts(partialCommit,a,b,2);
        partialCommit.bagTotal=9;partialCommit.bagSlot=4;assert !partialPermit.accepts(partialCommit,a,b,2);
        checkMergeContext();
        List<Stack> after=new java.util.ArrayList<>();
        java.util.List<Row> rows=new java.util.ArrayList<>();
        for(int i=0;i<36;i++){
            after.add(new Stack("cell",i==0?1:63,64,64));
            rows.add(new Row(i,"cell",i==0?1:63,64,64));
        }
        rows.get(0).item=null;rows.get(0).count=0;rows.get(1).count=64;
        RemoteStockServer.verifyCarrierTotals(after,rows);
        rows.get(1).count=63;
        try{RemoteStockServer.verifyCarrierTotals(after,rows);throw new AssertionError("合堆后少一件不可确认");}
        catch(IllegalStateException expected){assert expected.getMessage().contains("载体");}
        Move merge=wire(Move.merge(3,20,"scope",180,0));
        assert merge.valid():"空容器合并必须独立于机器搬运，使用本玩家背包";
        Move mergeCommit=wire(merge);mergeCommit.permit=20;mergeCommit.target.requestId=21;
        Permit mergePermit=new Permit(merge,a,b,1);
        assert mergePermit.accepts(mergeCommit,a,b,4)&&!mergePermit.accepts(mergeCommit,a,new Object(),4);
        assert !mergePermit.accepts(commit,a,b,4)&&!permit.accepts(mergeCommit,a,b,4);
        assert RemoteStockServer.cancelled(new Cancel(3,21),mergeCommit);
        mergeCommit.deposit=true;assert !mergeCommit.valid();mergeCommit.deposit=false;
        mergeCommit.target.port.x=1;assert !mergeCommit.valid();mergeCommit.target.port.x=0;
        mergeCommit.amount=2;assert !mergeCommit.valid();mergeCommit.amount=1;
        mergeCommit.identity="ore";assert !mergeCommit.valid();
        Move liquid=wire(new Move(3,12,Port.fluid(new Address("scope",180,1,65,4,1)),"5:water:null",500,true,0));
        assert liquid.valid()&&liquid.target.kind==1&&liquid.target.slots.isEmpty();
        liquid.target.survey=1;assert !liquid.valid();liquid.target.survey=0;
        Object survey=session.survey(1);
        assert session.survey(2)==survey&&session.survey(1)!=survey;
        liquid.target.slots.add(4);assert !liquid.valid();
        commit.target.slots.add(2);assert !commit.valid();
        Path dir=Files.createTempDirectory("server-move-test");
        UUID player=UUID.randomUUID();
        Path file=dir.resolve(player+".jsonl");
        try{
            ServerMoveJournal journal=new ServerMoveJournal(dir,player,request);
            assert Files.readAllLines(file).get(0).contains("INTENT");
            assert !journal.hasItemIntent();
            Endpoint hand=Endpoint.player("scope",180,player.toString(),
                    org.betterautosteve.inventory.NearbyInventoryAdapter.BACKPACK,1,15);
            journal.beforeItem(new org.betterautosteve.task.TransferIntent("task","snapshot",1,"action",1,"episode",1,
                    org.betterautosteve.task.TaskSession.Kind.TAKE,"ore",7,p.endpoint(),hand,20,3,64,64,0,0));
            assert journal.hasItemIntent():"物品写前记录后禁止把失败改为零搬运";
            String pending=Files.readAllLines(file).get(1);
            assert pending.contains("ITEM_INTENT")&&pending.contains("\"transfer\"")&&pending.contains("\"sourceBefore\":20")
                    &&pending.contains("\"targetBefore\":3")&&pending.contains("\"slot\":15");
            journal.confirm(7);
            List<String> lines=Files.readAllLines(file);
            assert lines.size()==3&&lines.get(2).contains("CONFIRMED")&&lines.get(2).contains("ore");
        }finally{Files.deleteIfExists(file);Files.deleteIfExists(dir);}
        System.out.println("ServerMoveTest OK");
    }
    static final class Inventory {
        Object itemStack;
    }
    static final class Player {
        final Object worldObj=new Object(),inventoryContainer=new Object();
        Object openContainer=inventoryContainer;
        Inventory inventory=new Inventory();
        int dimension=180;
        boolean isDead;
    }
    private static void checkMergeContext(){
        Player player=new Player();
        Session session=new Session(3,player,player.worldObj);
        Move prepare=Move.merge(3,20,"scope",180,0);
        assert RemoteStockServer.merge(session,prepare,null).state.status==4;
        session.scope=new RemoteScope("scope",180);
        assert RemoteStockServer.merge(session,prepare,null).state.status==4;
        session.beginInputs(0);
        assert RemoteStockServer.merge(session,prepare,null).state.status==2;
        Permit permit=session.permit;
        assert permit!=null&&permit.first==player&&permit.second==player.inventory;
        Move commit=Move.merge(3,21,"scope",180,20);
        assert RemoteStockServer.merge(session,commit,null).state.status==4;
        player.inventory=new Inventory();
        assert RemoteStockServer.merge(session,commit,permit).state.status==4;
        player.inventory.itemStack=new Object();
        assert RemoteStockServer.merge(session,prepare,null).state.status==4;
        player.inventory.itemStack=null;player.openContainer=new Object();
        assert RemoteStockServer.merge(session,prepare,null).state.status==4;
        player.openContainer=player.inventoryContainer;player.isDead=true;
        assert RemoteStockServer.merge(session,prepare,null).state.status==4;
        player.isDead=false;player.dimension++;
        assert RemoteStockServer.merge(session,prepare,null).state.status==4;
        player.dimension--;
        assert RemoteStockServer.merge(session,Move.merge(3,22,"other",180,0),null).state.status==4;
        session.scope=new RemoteScope("scope",180);
        assert RemoteStockServer.merge(session,prepare,null).state.status==4;
        session.beginInputs(0);session.dropInputs();
        assert RemoteStockServer.merge(session,prepare,null).state.status==4;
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
