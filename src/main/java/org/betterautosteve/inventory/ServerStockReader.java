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

    /** 只有距离与原生权限无法分离时才需要到站。领地拒绝、无效布局等错误不能借此重试。 */
    public static final class SiteRequired extends GenericInventoryPort.RemoteUnavailableException {
        private static final long serialVersionUID=1L;
        public SiteRequired(){super("该接口需要现场核验原生使用许可");}
    }
    public static GenericInventoryPort itemPort(Object player,String world,boolean onSite,Object visited)throws ReflectiveOperationException {
        return onSite?new GenericInventoryPort(player,world):new GenericInventoryPort(player,world,visited);
    }
    public static Map<Integer,Stack> items(GenericInventoryPort port,Endpoint anchor,List<Integer> slots,
            Map<String,Contents> contents)throws Exception {
        return items(port,anchor,slots,contents,new RemoteGtCarrier()::contents);
    }
    public static Map<Integer,Stack> machine(GenericInventoryPort port,Endpoint anchor,List<Integer> slots,
            Map<String,Contents> contents,boolean catalyst)throws Exception {
        return machine(port,anchor,slots,contents,new RemoteGtCarrier()::contents,catalyst);
    }

    public static Map<Integer,Stack> items(Object player,Endpoint anchor,List<Integer> slots,Map<String,Contents> contents)throws Exception {
        return items(player,anchor,slots,contents,false);
    }
    public static Map<Integer,Stack> items(Object player,Endpoint anchor,List<Integer> slots,Map<String,Contents> contents,
            boolean onSite)throws Exception {
        return items(new GenericInventoryPort(player,anchor.worldKey,!onSite),anchor,slots,contents,new RemoteGtCarrier()::contents);
    }

    /** 仅在到站且核实为 GT 基础机器的实体输入时，委托原生窗口清理。 */
    public static boolean nativeCleanup(Object player,Endpoint point)throws ReflectiveOperationException {
        return nativeCleanup(new GenericInventoryPort(player,point.worldKey),point);
    }

    public static boolean nativeCleanup(GenericInventoryPort port,Endpoint point)throws ReflectiveOperationException {
        if(!GenericInventoryPort.endpoint(point)||point.doubleChestAxis!=0||point.hasDrawerSource()){
            throw new IllegalArgumentException("输入清理缺少明确的机器槽");
        }
        Object tile=port.validateStation(point);
        ClassLoader loader=tile.getClass().getClassLoader();
        Class<?> gt;
        try{gt=Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity",false,loader);}
        catch(ClassNotFoundException absent){return false;}
        if(!gt.isInstance(tile)){return false;}
        Object meta=gt.getMethod("getMetaTileEntity").invoke(tile);
        Class<?> base=Class.forName("gregtech.api.metatileentity.implementations.MTEBasicMachine",false,loader);
        if(meta==null){throw new ReflectiveOperationException("GT 机器实体已失效");}
        if(!base.isInstance(meta)){return false;}
        boolean nativeSlot=nativeInput(tile,meta,base,point);
        if(port.validateStation(point)!=tile||gt.getMethod("getMetaTileEntity").invoke(tile)!=meta){
            throw new ReflectiveOperationException("核实输入槽期间机器已变化");
        }
        return nativeSlot;
    }

    /** 只终读刚刚清理的普通实体输入。可见性仍须核实，不为余量授予新的提取或载液许可。 */
    public static Stack cleanedInput(GenericInventoryPort port,Endpoint point)throws ReflectiveOperationException {
        if(nativeCleanup(port,point)){throw new IllegalStateException("清理后原输入槽已改为原生窗口槽");}
        Endpoint selected=ServerItemAccess.visible(port,point);
        return Stack.external(port.new RemoteOutputRead(selected,false).finishCleanedInput());
    }

    static boolean nativeInput(Object tile,Object meta,Class<?> base,Endpoint point)throws ReflectiveOperationException {
        java.lang.reflect.Method input=meta.getClass().getMethod("getInputSlot"),output=meta.getClass().getMethod("getOutputSlot");
        if(input.getDeclaringClass()!=base||output.getDeclaringClass()!=base
                ||GenericInventoryPort.call(meta,new Class<?>[0],new Object[0],"getBaseMetaTileEntity")!=tile){
            throw new ReflectiveOperationException("GT 机器输入槽布局或归属不明");
        }
        int first=(int)input.invoke(meta),end=(int)output.invoke(meta);
        int count=(int)GenericInventoryPort.call(tile,new Class<?>[0],new Object[0],"getSizeInventory","func_70302_i_");
        if(count!=point.inventorySlots||first<0||end<=first||end>count||count>256){
            throw new ReflectiveOperationException("GT 机器输入槽布局已变化");
        }
        return point.slot>=first&&point.slot<end;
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

    public static Map<Integer,Stack> catalyst(GenericInventoryPort port,Endpoint anchor,List<Integer> slots)throws Exception {
        if(slots==null||slots.isEmpty()||slots.size()>anchor.inventorySlots
                ||anchor.doubleChestAxis!=0||anchor.hasDrawerSource()||anchor.side<0||anchor.side>5){
            throw new IllegalArgumentException("未指定可核验的催化剂输入槽");
        }
        // 同一批端口的第一个槽可以是产物，催化剂子集必须以自身首槽核对侧面。
        Endpoint first=anchor.inventorySlot(anchor.inventorySlots,slots.get(0),anchor.side);
        return port.new RemoteOutputRead(first,true).finishCatalyst(slots);
    }

    public static Map<Integer,Stack> items(GenericInventoryPort port,Endpoint anchor,List<Integer> slots,
            Map<String,Contents> contents,java.util.Set<String> empties)throws Exception {
        RemoteGtCarrier reader=new RemoteGtCarrier();
        return items(port,anchor,slots,contents,raw->{
            Contents found=reader.contents(raw);
            if(found==null&&reader.empty(raw)){empties.add(port.describe(raw,64).item);}
            return found;
        });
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
        return fluids(player,address,inputIdentity,onSite,survey,null);
    }
    public static List<Tank> fluids(Object player,Address address,String inputIdentity,boolean onSite,
            GenericFluidPort.StorageSurvey survey,Object visited)throws ReflectiveOperationException {
        GenericFluidPort port=onSite?new GenericFluidPort(player,address.worldKey)
                :GenericFluidPort.forServerStockRead(player,address.worldKey,visited);
        return automaticFluids(port,address,inputIdentity,survey);
    }

    public static GenericFluidPort.Observation boundInput(Object player,Address at,String identity,boolean onSite,
            boolean verifyDisplaced,Object visited)throws ReflectiveOperationException {
        GenericFluidPort port=onSite?new GenericFluidPort(player,at.worldKey)
                :GenericFluidPort.forServerStockRead(player,at.worldKey,visited);
        GenericFluidPort.Observation observed=input(port,at,identity);
        if(verifyDisplaced){
            if(observed.directedTank!=0||!identity.equals(observed.tanks.get(0).identity)){
                throw new ReflectiveOperationException("待取回的输入罐已变化");
            }
            GenericFluidPort.Observation proof=cleanup(port,at,observed.tanks.size()>1);
            if(!GenericFluidPort.sameOrdered(observed.tanks,proof.tanks)){
                throw new ReflectiveOperationException("核验取回权限时原液发生变化");
            }
        }
        return observed;
    }

    /** 仅返回原生核实的实体输入罐，不把同液输出或其它液格计入待取回量。 */
    public static Tank cleanup(Object player,Address point,boolean separate,boolean onSite)throws ReflectiveOperationException {
        GenericFluidPort port=onSite?new GenericFluidPort(player,point.worldKey)
                :GenericFluidPort.forRemoteConfiguredSourceRead(player,point.worldKey);
        return cleanup(port,point,separate).tanks.get(0);
    }

    static GenericFluidPort.Observation cleanup(GenericFluidPort port,Address point,boolean separate)throws ReflectiveOperationException {
        GenericFluidPort.Frame before=port.frame(point);
        List<Tank> tanks=before.observation.tanks;
        if(tanks.isEmpty()||tanks.size()>2||separate&&tanks.size()!=2){
            throw new ReflectiveOperationException("无法确认独立输入罐布局");
        }
        // 联机原生窗口记录的是点选面。只有已知 GT 实体输入罐可按同一方块的实际输入面复核。
        if(tanks.get(0).amountMb>0&&"gregtech.api.metatileentity.BaseMetaTileEntity".equals(before.tile.getClass().getName())){
            GenericFluidPort.Observation selected=input(port,point,tanks.get(0).identity);
            if(selected.directedTank!=0||!GenericFluidPort.sameOrdered(tanks,selected.tanks)){
                throw new ReflectiveOperationException("输入罐选面期间液格已变化");
            }
            point=selected.address;
        }
        port.inputCleanupTarget(before.tile,point,tanks,separate);
        GenericFluidPort.Frame after=port.frame(point);
        if(!before.samePort(after)||!GenericFluidPort.sameOrdered(tanks,after.observation.tanks)){
            throw new ReflectiveOperationException("核实输入罐期间端口或液格内容已变化");
        }
        return after.observation;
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
