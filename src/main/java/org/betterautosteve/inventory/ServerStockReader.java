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

    public static Map<Integer,Stack> machine(Object player,Endpoint anchor,List<Integer> slots,Map<String,Contents> contents,
            boolean onSite,boolean catalyst)throws Exception {
        GenericInventoryPort port=new GenericInventoryPort(player,anchor.worldKey,!onSite);
        return machine(port,anchor,slots,contents,new RemoteGtCarrier()::contents,catalyst);
    }
    static Map<Integer,Stack> machine(GenericInventoryPort port,Endpoint anchor,List<Integer> slots,
            Map<String,Contents> contents,CarrierReader carriers,boolean catalyst)throws Exception {
        if(slots.isEmpty()||slots.size()>anchor.inventorySlots||new java.util.HashSet<>(slots).size()!=slots.size()){
            throw new IllegalArgumentException("机器槽位无效");
        }
        Map<Integer,List<Integer>> sides=new java.util.LinkedHashMap<>();
        for(int id:slots){
            Endpoint point=anchor.inventorySlot(anchor.inventorySlots,id,anchor.side);
            Endpoint selected=catalyst?ServerItemAccess.visible(port,point):ServerItemAccess.output(port,point);
            sides.computeIfAbsent(selected.side,k->new java.util.ArrayList<>()).add(id);
        }
        Map<Integer,Stack> result=new java.util.LinkedHashMap<>();
        for(Map.Entry<Integer,List<Integer>> group:sides.entrySet()){
            Endpoint at=anchor.inventorySlot(anchor.inventorySlots,group.getValue().get(0),group.getKey());
            result.putAll(catalyst?catalyst(port,at,group.getValue()):items(port,at,group.getValue(),contents,carriers));
        }
        return result;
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
        return fluids(GenericFluidPort.forRemoteConfiguredSourceRead(player,address.worldKey),address,inputIdentity);
    }
    public static List<Tank> fluids(Object player,Address address,String inputIdentity,boolean onSite)throws ReflectiveOperationException {
        return fluids(player,address,inputIdentity,onSite,null);
    }
    public static List<Tank> fluids(Object player,Address address,String inputIdentity,boolean onSite,
            GenericFluidPort.StorageSurvey survey)throws ReflectiveOperationException {
        GenericFluidPort port=onSite?new GenericFluidPort(player,address.worldKey)
                :GenericFluidPort.forRemoteConfiguredSourceRead(player,address.worldKey);
        return automaticFluids(port,address,inputIdentity,survey);
    }

    // 联机原生液格选择保存的是点击方向。只在同一物理端口内复用单人的六面检查。
    static GenericFluidPort.Observation input(GenericFluidPort port,Address anchor,String identity)throws ReflectiveOperationException {
        GenericFluidPort.Observation checked=port.captureBindingCapacity(anchor,identity,true);
        if(!Boolean.TRUE.equals(checked.directionAllowed)){
            checked=port.captureConfiguredSlotAutomatic(anchor,identity,true);
        }
        if(checked.directedTank<0||!Boolean.TRUE.equals(checked.directionAllowed)){
            throw new ReflectiveOperationException("无法核实已绑定输入罐或注入方向");
        }
        return checked;
    }

    static List<Tank> automaticFluids(GenericFluidPort port,Address anchor,String inputIdentity)throws ReflectiveOperationException {
        return automaticFluids(port,anchor,inputIdentity,null);
    }
    static List<Tank> automaticFluids(GenericFluidPort port,Address anchor,String inputIdentity,
            GenericFluidPort.StorageSurvey survey)throws ReflectiveOperationException {
        if(inputIdentity!=null){
            GenericFluidPort.Observation selected=input(port,anchor,inputIdentity);
            return Collections.singletonList(selected.tanks.get(selected.directedTank));
        }
        // 每种可抽液体只选一个已核验的面，避免把输入罐和其它面的同一库存重复发布。
        List<Tank> result=new java.util.ArrayList<>();
        for(GenericFluidPort.Observation source:port.captureStoredFluids(anchor,survey).values()){
            for(int i=0;i<source.tanks.size();i++){
                Tank tank=source.tanks.get(i);
                if((source.directedTank<0||source.directedTank==i)&&source.checkedFluidIdentity.equals(tank.identity)){
                    if(result.size()>=256){throw new ReflectiveOperationException("液罐数量超过协议上限");}
                    result.add(tank);
                }
            }
        }
        return result;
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
