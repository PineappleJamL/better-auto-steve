package org.betterautosteve.client;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.betterautosteve.client.ConfigurationRead.Kind;
import org.betterautosteve.client.ConfigurationRead.Request;
import org.betterautosteve.client.ConfigurationRead.Result;
import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.task.RemoteMachineRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime.Slot;

public final class RemoteCapabilityReadTest {
    private static int checks;
    private RemoteCapabilityReadTest(){}
    public static void main(String[] args)throws Exception {
        Request request=request(Kind.CAPABILITIES,3);
        ByteBuf bytes=Unpooled.buffer();
        try{
            Access fake=new Access();
            RemoteCapabilityRead.capture(bytes,request,fake);
            check(bytes.readableBytes()==1,"全部通过时只传能力掩码，不泄漏库存和流体内容");
            Result all=RemoteCapabilityRead.read(bytes,request);
            check(all.request==request&&all.capabilities.equals(Arrays.asList("inventory","fluid","workbench"))
                    &&all.capabilityReasons.isEmpty()&&all.inventorySlots.isEmpty()&&all.fluid==null,"三项独立核实");
            fake.denied=true;
            RemoteCapabilityRead.capture(bytes.clear(),request,fake);
            Result partial=RemoteCapabilityRead.read(bytes,request);
            check(partial.capabilities.equals(Collections.singletonList("fluid"))&&partial.capabilityReasons.size()==2
                    &&"无权访问".equals(partial.capabilityReasons.get("inventory"))
                    &&partial.capabilityReasons.get("workbench").length()==256&&!bytes.isReadable(),"保留各项失败原因并限长");
            Request noSide=request(Kind.CAPABILITIES,-1);
            RemoteCapabilityRead.capture(bytes.clear(),noSide,fake);
            Result none=RemoteCapabilityRead.read(bytes,noSide);
            check(none.capabilities.isEmpty()&&none.capabilityReasons.get("fluid").contains("具体侧面"),"无面时沿用单人原因");
            Request wrong=request(Kind.INVENTORY,3);
            reject(()->RemoteCapabilityRead.write(bytes.clear(),null,wrong));
            reject(()->RemoteCapabilityRead.read(bytes.clear().writeByte(7),wrong));
            reject(()->RemoteCapabilityRead.read(bytes.clear().writeByte(8),request));
            reject(()->RemoteCapabilityRead.read(bytes.clear().writeByte(7),noSide));
            reject(()->RemoteCapabilityRead.read(bytes.clear().writeByte(6).writeShort(0),request));
            RemoteMachineRoute.text(bytes.clear().writeByte(6),new String(new char[257]).replace('\0','长'));
            reject(()->RemoteCapabilityRead.read(bytes,request));
        }finally{bytes.release();}
        System.out.println("RemoteCapabilityReadTest: "+checks+" checks passed");
    }
    private static final class Access implements ConfigurationRead.Access {
        boolean denied;
        public List<NearbyInventoryAdapter.Observation> chest(Endpoint at){throw new AssertionError();}
        public FurnaceReader.Observation furnace(Endpoint at){throw new AssertionError();}
        public ConfigurationRead.InventoryLayout inventory(Endpoint at){
            if(denied){throw new IllegalStateException("无权访问");}
            Slot slot=new Slot(Endpoint.inventory("world",0,1,4,2,1,0,3),"private",42,64,64);
            return new ConfigurationRead.InventoryLayout(Collections.singletonList(slot),Collections.singletonList(0));
        }
        public GenericFluidPort.Observation fluid(GenericFluidPort.Address at){
            if(at.side!=3){throw new AssertionError();}
            return GenericFluidPort.confirmedConfigurationTank(at,"5:water:null",false,false,"3:oil:null",400,1000);
        }
        public void workbench(Endpoint at){
            if(denied){throw new IllegalStateException(new String(new char[500]).replace('\0','长'));}
        }
    }
    private static Request request(Kind kind,int side){
        return new Request("t","world","e","00000000-0000-0000-0000-000000000001","s",0,1,4,2,0,kind,side);
    }
    private static void check(boolean valid,String reason){if(!valid){throw new AssertionError(reason);}checks++;}
    private interface Action {void run()throws Exception;}
    private static void reject(Action action)throws Exception {
        try{action.run();}catch(IllegalArgumentException expected){checks++;return;}
        throw new AssertionError("未拒绝无效能力请求或回执");
    }
}
