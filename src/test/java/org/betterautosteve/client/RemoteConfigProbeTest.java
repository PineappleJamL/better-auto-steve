package org.betterautosteve.client;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Collections;
import org.betterautosteve.client.ConfigurationRead.Request;
import org.betterautosteve.client.RemoteConfigProbe.Query;
import org.betterautosteve.client.RemoteConfigProbe.Reply;

/** 服务端只接受同一轮、同一目标和原生窗口的配置核验。 */
public final class RemoteConfigProbeTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private RemoteConfigProbeTest(){}
    public static void main(String[] args)throws Exception{
        Request group=Request.collectionFluid("t","w","e",PLAYER,"s",0,2,3,4,1,5,
                new LinkedHashSet<>(Arrays.asList("5:water:null","4:lava:null")),true);
        Query query=new Query(group,7,12);
        query.session=4;query.id=8;
        ByteBuf bytes=Unpooled.buffer();query.toBytes(bytes);
        Query received=new Query();received.fromBytes(bytes.copy());
        Request server=received.request(PLAYER);
        require(server.requiredFluids.equals(group.requiredFluids)&&server.nativeSlotWindow&&server.automaticFluid
                &&server.side==5&&!server.fillDirection&&server.x==2&&server.y==3&&server.z==4);
        reject(()->new Query(group,0,0));
        reject(()->new Query().fromBytes(bytes.copy().writeByte(0)));
        reject(()->new Query().fromBytes(bytes.copy(0,bytes.readableBytes()-1)));
        Reply reply=new Reply(query);
        require(reply.matches(query));reply.id--;require(!reply.matches(query));reply.id++;
        reply.session++;require(!reply.matches(query));reply.session--;
        query.reply=reply;require(!reply.matches(query));
        Object tile=new Object(),tank=new Object();
        RemoteConfigProbe.Proof proof=new RemoteConfigProbe.Proof(7,12,0,2,3,4,tile,null,tank);
        require(proof.matches(received,server,tile,tank));
        require(!proof.matches(received,server,new Object(),tank));
        require(!proof.matches(received,server,tile,new Object()));
        received.window++;require(!proof.matches(received,server,tile,tank));received.window--;
        received.opening--;require(!proof.matches(received,server,tile,tank));
        require(!new RemoteConfigProbe.Server().handle(null,null,received).error.isEmpty());
        Request layout=Request.serialInventoryLayout("t","w","e",PLAYER,"s",0,2,3,4,0,1);
        Query structural=new Query(layout,0,0);
        require(structural.request(PLAYER).serialInventoryLayout);
        reject(()->new Query(layout,7,12));
        reject(()->new Query(new Request("t","w","e",PLAYER,"s",0,2,3,4,0,Collections.singleton("5:water:null")),0,0));
        Request candidate=new Request("t","w","e",PLAYER,"s",0,2,3,4,0,ConfigurationRead.Kind.FLUID,3,"4:lava:null",true);
        Query binding=new Query(candidate,0,0);
        binding.id=11;binding.session=4;
        ByteBuf encoded=Unpooled.buffer();binding.toBytes(encoded);
        received.fromBytes(encoded);Request fixed=received.request(PLAYER);
        require(!fixed.automaticFluid&&fixed.side==3&&fixed.fillDirection&&"4:lava:null".equals(fixed.checkedFluidIdentity));
        Reply capacity=new Reply(binding);
        capacity.payload=new byte[]{0,0,0,0};
        require(capacity.capacity(true)==null);
        reject(()->capacity.capacity(false));
        capacity.payload=new byte[]{0,0,3,(byte)232};
        require(capacity.capacity(true).tankCapacity==1000);
        capacity.payload=new byte[]{0,0,3,(byte)232,0};
        reject(()->capacity.capacity(true));
        Request store=Request.fluidStore("t","w","e",PLAYER,"s",0,2,3,4,0);
        require(NativeConfigurationWindow.ProbeAccess.storageInRange(store,new double[]{52.5,3.5,4.5}));
        require(!NativeConfigurationWindow.ProbeAccess.storageInRange(store,new double[]{52.51,3.5,4.5}));
        require(NativeConfigurationWindow.ProbeAccess.layoutOnly(store,tile,tile,false));
        require(!NativeConfigurationWindow.ProbeAccess.layoutOnly(store,tile,new Object(),false));
        require(!NativeConfigurationWindow.ProbeAccess.layoutOnly(store,tile,tile,true));
        require(!NativeConfigurationWindow.ProbeAccess.layoutOnly(group,tile,tile,false));
        Object container=new Object();
        require(proof.canClose(7,12,container,container));
        require(!proof.canClose(6,12,container,container));
        require(!proof.canClose(7,13,container,container));
        require(!proof.canClose(7,12,container,new Object()));
        org.betterautosteve.inventory.InteractionReachTest.Player player=new org.betterautosteve.inventory.InteractionReachTest.Player();
        Request bound=new Request("t","w","e",PLAYER,"s",0,2,65,0,0,ConfigurationRead.Kind.FLUID,3,"4:lava:null",true);
        Request selected=Request.nativeFluidWindow("t","w","e",PLAYER,"s",0,2,65,0,0,3,"4:lava:null",true);
        require(NativeConfigurationWindow.ProbeAccess.hit(player,bound)!=null);
        require(NativeConfigurationWindow.ProbeAccess.hit(player,selected)==null);
        player.posX=12;
        require(NativeConfigurationWindow.ProbeAccess.hit(player,bound)==null);
        closeReceipt(group,false);
        closeReceipt(group,true);
        System.out.println("RemoteConfigProbeTest passed");
    }
    private static void set(Object target,String name,Object value)throws Exception{
        java.lang.reflect.Field member=(target==null?RemoteProtocolClient.class:target.getClass()).getDeclaredField(name);
        member.setAccessible(true);member.set(target,value);
    }
    private static void closeReceipt(Request request,boolean denied)throws Exception{
        RemoteConfiguration remote=new RemoteConfiguration(null);
        remote.open(request,1);
        Query query=new Query(request,7,12);
        query.id=8;query.session=4;
        set(remote,"ticket",new NativeConfigurationWindow.Ticket(request,1,12,0,NativeConfigurationWindow.State.OPEN,
                "",Collections.emptyList()));
        set(remote,"closing",true);set(remote,"probe",query);set(remote,"closingRead",request);
        set(null,"state",1);set(null,"session",4L);set(null,"pendingProbe",query);set(null,"probeStarted",System.nanoTime());
        require(remote.pollWindow().state==NativeConfigurationWindow.State.OPEN&&remote.confirmedObservation()==null);
        Reply sent=new Reply(query);
        if(denied){sent.error="领地已撤权";}
        else{
            ByteBuf out=Unpooled.buffer();
            try{
                org.betterautosteve.inventory.GenericFluidPort.Address address=
                        new org.betterautosteve.inventory.GenericFluidPort.Address("w",0,2,3,4,1);
                RemoteFluidRead.write(out,org.betterautosteve.inventory.GenericFluidPort.confirmedConfigurationTank(
                        address,request.checkedFluidIdentity,false,false,null,0,16000));
                sent.payload=new byte[out.readableBytes()];out.readBytes(sent.payload);
            }finally{out.release();}
        }
        ByteBuf wire=Unpooled.buffer();
        try{sent.toBytes(wire);query.reply=new Reply();query.reply.fromBytes(wire);}finally{wire.release();}
        NativeConfigurationWindow.Ticket result=remote.pollWindow();
        require(result.state==NativeConfigurationWindow.State.CLOSED);
        if(denied){
            require(result.error.equals(sent.error)&&result.confirmedFluid==null&&remote.confirmedObservation()==null);
        }else{
            require(result.error.isEmpty()&&result.confirmedFluid==remote.confirmedObservation().address&&result.confirmedFluid.side==1);
            SerialRecipeCapacity.CollectionReceipts receipts=new SerialRecipeCapacity.CollectionReceipts();
            receipts.remember(request,remote.confirmedObservation());
            for(String identity:request.requiredFluids){require(receipts.find("s",result.confirmedFluid,identity).tankCapacity==16000);}
            require(receipts.find("s",result.confirmedFluid,"3:oil:null")==null);
        }
        remote.abandon();RemoteProtocolClient.disconnect();
    }
    private static void reject(Runnable test){
        try{test.run();}catch(IllegalArgumentException|IndexOutOfBoundsException expected){return;}
        throw new AssertionError("无效请求被接受");
    }
    private static void require(boolean ok){if(!ok){throw new AssertionError();}}
}
