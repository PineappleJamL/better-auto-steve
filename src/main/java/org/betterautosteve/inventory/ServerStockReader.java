package org.betterautosteve.inventory;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 服务端线程只读核验请求中指定的物理槽和侧面，任何一项无证明均不发布。 */
public final class ServerStockReader {
    private ServerStockReader(){}

    public static Map<Integer,Stack> items(Object player,Endpoint anchor,List<Integer> slots,Map<String,Contents> contents)throws Exception {
        return items(player,anchor,slots,contents,false);
    }
    public static Map<Integer,Stack> items(Object player,Endpoint anchor,List<Integer> slots,Map<String,Contents> contents,
            boolean onSite)throws Exception {
        return items(new GenericInventoryPort(player,anchor.worldKey,!onSite),anchor,slots,contents,new RemoteGtCarrier()::contents);
    }

    /** 仅观察 GT 实体催化剂输入。不能将输入槽或其载液计入可提取库存。 */
    public static Map<Integer,Stack> catalyst(Object player,Endpoint anchor,List<Integer> slots,Map<String,Contents> contents)throws Exception {
        return catalyst(player,anchor,slots,false);
    }
    public static Map<Integer,Stack> catalyst(Object player,Endpoint anchor,List<Integer> slots,boolean onSite)throws Exception {
        return catalyst(new GenericInventoryPort(player,anchor.worldKey,!onSite),anchor,slots);
    }

    static Map<Integer,Stack> catalyst(GenericInventoryPort port,Endpoint anchor,List<Integer> slots)throws Exception {
        if(slots==null||slots.isEmpty()||slots.size()>anchor.inventorySlots
                ||anchor.doubleChestAxis!=0||anchor.hasDrawerSource()||anchor.side<0||anchor.side>5){
            throw new IllegalArgumentException("未指定可核验的催化剂输入槽");
        }
        // 同一批端口的第一个槽可以是产物，催化剂子集必须以自身首槽核对侧面。
        Endpoint first=anchor.inventorySlot(anchor.inventorySlots,slots.get(0),anchor.side);
        return port.new RemoteOutputRead(first,true).finishCatalyst(slots);
    }

    interface CarrierReader {Contents inspect(Object isolated)throws Exception;}

    static Map<Integer,Stack> items(GenericInventoryPort port,Endpoint anchor,List<Integer> slots,Map<String,Contents> contents,
            CarrierReader carriers)throws Exception {
        if(slots==null||slots.isEmpty()||slots.size()>anchor.inventorySlots||anchor.hasDrawerSource()){
            throw new IllegalArgumentException("远端核验缺少有界物理槽位");
        }
        Endpoint first=anchor.inventorySlot(anchor.inventorySlots,slots.get(0),anchor.side);
        return port.new RemoteOutputRead(first,true).finishConfigured(slots,contents,carriers);
    }

    public static List<Tank> fluids(Object player,Address address,String inputIdentity)throws ReflectiveOperationException {
        return fluids(player,address,inputIdentity,false);
    }
    public static List<Tank> fluids(Object player,Address address,String inputIdentity,boolean onSite)throws ReflectiveOperationException {
        GenericFluidPort port=onSite?new GenericFluidPort(player,address.worldKey)
                :GenericFluidPort.forRemoteConfiguredSourceRead(player,address.worldKey);
        return fluids(port,address,inputIdentity);
    }

    static List<Tank> fluids(GenericFluidPort port,Address address,String inputIdentity)throws ReflectiveOperationException {
        if(inputIdentity==null){return port.configuredOutputTanks(address);}
        GenericFluidPort.Observation observed=port.captureBindingCapacity(address,inputIdentity,true);
        if(!Boolean.TRUE.equals(observed.directionAllowed)||observed.directedTank<0){
            throw new ReflectiveOperationException("无法核实已绑定输入罐或注入方向");
        }
        return Collections.singletonList(observed.tanks.get(observed.directedTank));
    }
}
