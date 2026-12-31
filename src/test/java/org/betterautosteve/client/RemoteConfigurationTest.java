package org.betterautosteve.client;

import org.betterautosteve.client.ConfigurationRead.Request;
import org.betterautosteve.client.ConfigurationRead.Result;
import org.betterautosteve.client.NativeConfigurationWindow.SlotMapping;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 客户端原生槽映射只保留本轮窗口内的明确地址，未知、背包和虚拟槽无权参与。 */
public final class RemoteConfigurationTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private RemoteConfigurationTest(){}
    public static void main(String[] args)throws Exception{
        Request read=Request.serialInventoryLayout("t","w","e",PLAYER,"plan",0,2,3,4,0,2);
        Endpoint first=Endpoint.inventory("w",0,2,3,4,10,0,2);
        List<SlotMapping> cells=Arrays.asList(new SlotMapping(0,7,false),new SlotMapping(1,-1,false),
                new SlotMapping(2,7,true),new SlotMapping(3,4,false));
        Result result=RemoteConfiguration.structure(read,first,cells);
        require(result.inventorySize()==10&&result.inventorySlots.isEmpty());
        require(result.inventoryAccessible.equals(Arrays.asList(4,7)));
        require(result.inventorySides.equals(Collections.singletonMap(2,Arrays.asList(4,7))));
        require(result.inventoryEndpoint(7).toData().equals(first.inventorySlot(10,7,2).toData()));
        reject(()->RemoteConfiguration.structure(read,first,Collections.singletonList(new SlotMapping(0,-1,false))));
        reject(()->RemoteConfiguration.structure(read,first,Arrays.asList(new SlotMapping(0,2,false),new SlotMapping(1,2,false))));
        reject(()->RemoteConfiguration.structure(read,first,Collections.singletonList(new SlotMapping(0,10,false))));
        reject(()->RemoteConfiguration.structure(read,first,Collections.singletonList(new SlotMapping(1,4,false))));
        reject(()->RemoteConfiguration.structure(read,Endpoint.inventory("other",0,2,3,4,10,0,2),cells));
        reject(()->RemoteConfiguration.structure(read,Endpoint.inventory("w",0,3,3,4,10,0,2),cells));
        Endpoint pair=Endpoint.doubleChest("w",0,1,3,4,1,0);
        Result paired=RemoteConfiguration.structure(read,pair,Collections.singletonList(new SlotMapping(0,30,false)));
        require(paired.inventoryEndpoint(30).doubleChestAxis==1&&paired.inventoryEndpoint(30).x==1);
        require(paired.inventorySides.equals(Collections.singletonMap(-1,Collections.singletonList(30))));
        require(!RemoteConfiguration.sameRead(read,Request.fluidStore("new","w","e",PLAYER,"plan",0,2,3,4,0)));
        require(!RemoteConfiguration.sameRead(read,Request.fluidStore("t","w","other",PLAYER,"plan",0,2,3,4,0)));
        require(!RemoteConfiguration.sameRead(read,Request.fluidStore("t","w","e",PLAYER,"plan",0,2,3,4,1)));
        require(RemoteConfiguration.sameRead(read,Request.fluidStore("t","w","e",PLAYER,"plan",0,2,3,4,0)));
        Request fluid=Request.nativeFluidWindow("t","w","e",PLAYER,"plan",0,2,3,4,0,2,"5:water:null",true);
        org.betterautosteve.inventory.GenericFluidPort.Address at=
                new org.betterautosteve.inventory.GenericFluidPort.Address("w",0,2,3,4,2);
        org.betterautosteve.inventory.GenericFluidPort.Observation water=
                org.betterautosteve.inventory.GenericFluidPort.synchronizedTank(at,null,1000,"5:water:null",true,true);
        require(Result.remoteFluid(fluid,water).fluid==water);
        reject(()->Result.remoteFluid(read,water));
        java.util.Map<Integer,List<Integer>> allowed=new java.util.LinkedHashMap<>();
        allowed.put(1,Arrays.asList(1,4));allowed.put(5,Arrays.asList(4,7));
        java.util.Map<Integer,List<Integer>> visible=RemoteConfiguration.visibleSides(result.inventoryAccessible,allowed);
        require(visible.get(1).equals(Collections.singletonList(4))&&visible.get(5).equals(Arrays.asList(4,7)));
        reject(()->RemoteConfiguration.visibleSides(Collections.singletonList(9),allowed));
        RemoteConfiguration remote=new RemoteConfiguration(null);
        Request slot=Request.nativeSlotWindow("t","w","e",PLAYER,"plan",0,2,3,4,0,ConfigurationRead.Kind.INVENTORY,2,true);
        remote.open(slot,1);
        require(remote.active());
        reject(()->remote.open(slot,2));
        remote.close(false,-1,Collections.emptyList());
        require(remote.pollWindow().state==NativeConfigurationWindow.State.CLOSED&&!remote.active());
        remote.open(slot,2);
        remote.close(true,-1,Collections.emptyList());
        require(!remote.pollWindow().error.isEmpty()&&remote.slotLimit(first)==0);
        remote.abandon();
        require(remote.pollWindow()==null&&!remote.active());
        require(!remote.poll(Request.fluidStore("t","w","e",PLAYER,"plan",0,2,3,4,0)).error.isEmpty());
        System.out.println("RemoteConfigurationTest passed");
    }
    private static void reject(Runnable action){
        try{action.run();}catch(IllegalArgumentException|IllegalStateException expected){return;}
        throw new AssertionError("无效窗口被接受");
    }
    private static void require(boolean valid){if(!valid){throw new AssertionError();}}
}
