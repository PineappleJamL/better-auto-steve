package org.betterautosteve.client;

import org.betterautosteve.client.ConfigurationRead.Kind;
import org.betterautosteve.client.ConfigurationRead.Request;
import org.betterautosteve.client.ConfigurationRead.Result;
import org.betterautosteve.client.NativeConfigurationWindow.SlotMapping;
import org.betterautosteve.client.NativeConfigurationWindow.State;
import org.betterautosteve.client.NativeConfigurationWindow.Ticket;
import org.betterautosteve.client.RemoteWindow.Cell;
import org.betterautosteve.client.RemoteWindow.Frame;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Observation;
import org.betterautosteve.inventory.VanillaDoubleChest;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** 联机配置只读当前窗口。选槽页沿用单人编辑器，保存只缓存本次配置的结构容量。 */
final class RemoteConfiguration {
    private final Object minecraft;
    private final RemoteWindow window;
    private final Map<String,Integer> limits=new LinkedHashMap<>();
    private final Map<String,Capacity> tanks=new LinkedHashMap<>();
    private Request scope,reading,source;
    private Result result;
    private boolean sourceFluid,closing,cancel;
    private NativeConfigurationPreInput barrier;
    private Ticket ticket;
    private Observation confirmed;
    private Frame opened;
    private Endpoint anchor;
    private Map<String,Integer> pendingSlots;
    private Observation pendingFluid;
    private Endpoint pendingCatalyst;
    private NativeCatalystSlot.InputLayout catalystLayout;

    RemoteConfiguration(Object minecraft){
        this.minecraft=minecraft;
        window=new RemoteWindow(minecraft);
    }
    private void scope(Request request){
        if(scope!=null&&(!scope.worldKey.equals(request.worldKey)||!scope.episode.equals(request.episode)
                ||!scope.token.equals(request.token)||!scope.playerUuid.equals(request.playerUuid)
                ||scope.dimension!=request.dimension||!scope.snapshotId.equals(request.snapshotId))){
            limits.clear();tanks.clear();source=null;confirmed=null;
        }
        scope=request;
    }
    static boolean sameRead(Request first,Request second){
        return first!=null&&first.token.equals(second.token)&&first.worldKey.equals(second.worldKey)
                &&first.episode.equals(second.episode)&&first.playerUuid.equals(second.playerUuid)
                &&first.dimension==second.dimension&&first.x==second.x&&first.y==second.y&&first.z==second.z
                &&first.revision==second.revision&&first.snapshotId.equals(second.snapshotId);
    }
    static Endpoint chest(Object world,Object tile,Request request)throws ReflectiveOperationException {
        Endpoint point=Endpoint.inventory(request.worldKey,request.dimension,request.x,request.y,request.z,27,0,-1);
        VanillaDoubleChest pair=VanillaDoubleChest.find(world,tile,point);
        return pair==null?null:pair.anchor;
    }
    static Result structure(Request request,Endpoint first,List<SlotMapping> slots){
        TreeSet<Integer> accessible=new TreeSet<>();
        for(int i=0;i<slots.size();i++){
            SlotMapping entry=slots.get(i);
            if(entry.windowSlot!=i||entry.physicalSlot< -1||entry.playerInventory&&(entry.physicalSlot<0||entry.physicalSlot>=36)){
                throw new IllegalStateException("原生窗口的槽号或背包映射不一致");
            }
            if(!entry.playerInventory&&entry.physicalSlot>=0
                    &&(entry.physicalSlot>=first.inventorySlots||!accessible.add(entry.physicalSlot))){
                throw new IllegalStateException("机器槽号重复或越界");
            }
        }
        if(accessible.isEmpty()){throw new IllegalStateException("未找到可核实的机器槽位");}
        List<Endpoint> endpoints=new ArrayList<>();
        for(int i=0;i<first.inventorySlots;i++){endpoints.add(first.inventorySlot(first.inventorySlots,i,first.side));}
        List<Integer> indices=new ArrayList<>(accessible);
        return Result.structure(request,endpoints,indices,Collections.singletonMap(first.side,indices),null,true);
    }
    private List<SlotMapping> mapping(Frame frame){
        List<SlotMapping> slots=new ArrayList<>();
        for(Cell cell:frame.cells){
            boolean real=cell.enabled&&!cell.phantom&&(cell.player||frame.machine(cell.index)==cell);
            slots.add(new SlotMapping(cell.windowSlot,real?cell.index:-1,real&&cell.player));
        }
        return slots;
    }
    private Endpoint anchor(Request request,Frame frame)throws Exception {
        boolean chest=frame.tile!=null&&"net.minecraft.tileentity.TileEntityChest".equals(frame.tile.getClass().getName());
        if(chest){
            Endpoint pair=chest(NativeContainerConfigurationClient.field(minecraft,"theWorld","field_71441_e"),frame.tile,request);
            if(frame.machineSize()!=(pair==null?27:54)||request.kind==Kind.CHEST&&(pair==null?request.expectedDoubleChest!=null:
                    !pair.sameInventorySlot(request.expectedDoubleChest))){
                throw new IllegalStateException("箱子连接或同步槽数已变化");
            }
            if(pair!=null){return pair;}
        }else if(request.kind==Kind.CHEST){throw new IllegalStateException("箱子已被替换");}
        int size=frame.machineSize();
        // GT 有不可见的物理槽。总槽数只定义布局，授权仍严格取同步窗口可见槽的交集。
        if(frame.tile!=null&&Class.forName("net.minecraft.inventory.IInventory").isInstance(frame.tile)){
            int physical=(Integer)ConfigurationClient.NativeUi.method(frame.tile.getClass(),new Class<?>[0],
                    "getSizeInventory","func_70302_i_").invoke(frame.tile);
            if(physical<size||physical>4096){throw new IllegalStateException("同步窗口与方块物理槽数不一致");}
            size=physical;
        }
        if(size<1||size>4096){throw new IllegalStateException("未找到可核实的机器物品槽");}
        return Endpoint.inventory(request.worldKey,request.dimension,request.x,request.y,request.z,size,0,request.side);
    }
    private static Address address(Request request,Frame frame){
        return new Address(request.worldKey,request.dimension,request.x,request.y,request.z,request.side<0?frame.side:request.side);
    }
    private static Observation fluid(Request request,Frame frame)throws Exception {
        Observation observed=RemoteGt.observation(frame,address(request,frame),request.checkedFluidIdentity,request.fillDirection);
        if(!Boolean.TRUE.equals(observed.directionAllowed)){throw new IllegalStateException("原生液格不允许所选操作");}
        SerialRecipeCapacity.tankCapacity(observed);
        return observed;
    }
    private Result read(Request request,Frame frame)throws Exception {
        switch(request.kind){
            case WORKBENCH:
                if(!RemoteGt.workbench(frame)){throw new IllegalStateException("服务器窗口未同步完整九宫格和合成结果槽");}
                return new Result(request,"",Collections.emptyList(),true);
            case CIRCUIT:
                Integer value=RemoteGt.circuit(frame);
                if(value==null){throw new IllegalStateException("未找到可核实的虚拟电路控件");}
                Map<String,Object> observation=new LinkedHashMap<>();
                observation.put("station",Endpoint.block(request.worldKey,request.dimension,request.x,request.y,request.z,
                        "gt-virtual-circuit",1,0,-1).toData());
                observation.put("circuit",value);
                return Result.circuit(request,observation);
            case INVENTORY:
                if(!request.automaticInventory){throw new IllegalStateException("联机模式只支持原生窗口选槽");}
                RemoteGt.Liquid liquid=RemoteGt.liquid(frame,false);
                sourceFluid=liquid!=null&&liquid.allowed&&liquid.capacity>0;
                if(frame.machineSize()<1&&sourceFluid){return Result.inventoryAbsent(request);}
                return structure(request,anchor(request,frame),mapping(frame));
            case FLUID:
                pendingFluid=fluid(request,frame);
                return Result.remoteFluid(request,pendingFluid);
            case CAPABILITIES:
                List<String> supported=new ArrayList<>();
                if(frame.machineSize()>0){supported.add("inventory");}
                if(RemoteGt.tank(frame,frame.tile,true)!=null||RemoteGt.tank(frame,frame.tile,false)!=null){supported.add("fluid");}
                if(RemoteGt.workbench(frame)){supported.add("workbench");}
                return Result.capabilities(request,supported,Collections.emptyMap());
            default:throw new IllegalStateException("无法从本次服务器窗口核实所选接口");
        }
    }
    Result poll(Request request){
        try{
            if(reading==null){
                scope(request);
                if(request.kind==Kind.FLUID_SOURCE_DISCOVERY){
                    boolean paired=sameRead(source,request)&&request.requiredFluids.isEmpty()&&!source.expired(System.nanoTime());
                    source=null;
                    return paired?Result.fluidStore(request,sourceFluid):Result.failed(request,"本次仓储窗口已失效，请重新选择");
                }
                source=null;reading=request;result=null;pendingFluid=null;cancel=false;
                // 短暂展示只读窗口时拦截误点击。Esc 只取消本次读取，绝不保存其中的内容。
                barrier=NativeConfigurationPreInput.open(new NativeConfigurationPreInput.Owner(){
                    public boolean owns(Object gui){return reading!=null&&gui!=null&&window.active();}
                    public void input(boolean mouse)throws Exception{
                        if(!mouse){
                            Class<?> keyboard=Class.forName("org.lwjglx.input.Keyboard");
                            if(Integer.valueOf(1).equals(keyboard.getMethod("getEventKey").invoke(null))
                                    &&Boolean.TRUE.equals(keyboard.getMethod("getEventKeyState").invoke(null))){cancel=true;}
                        }
                    }
                    public void failed(Throwable error){cancel=true;}
                });
            }
            if(reading!=request||cancel){throw new IllegalStateException("已取消本次联机配置读取");}
            if(result==null){
                Frame frame=window.openConfiguration(request);
                if(frame==null){return null;}
                result=read(request,frame);
            }
            if(!window.close()){return null;}
            Result done=result;
            endRead();
            if(request.kind==Kind.INVENTORY){source=request;}
            if(request.kind==Kind.FLUID){rememberFluid(request,pendingFluid);}
            return done;
        }catch(Exception|LinkageError failure){
            endRead();source=null;
            return Result.failed(request,message(failure));
        }
    }
    private void endRead(){
        reading=null;result=null;
        if(barrier!=null){
            try{barrier.close();}catch(ReflectiveOperationException failure){throw new IllegalStateException("配置按键释放失败",failure);}
            finally{barrier=null;}
        }
        window.abandon();
    }

    void open(Request request,long generation){
        if(active()){throw new IllegalStateException("仍有联机配置窗口未关闭");}
        scope(request);source=null;closing=false;opened=null;confirmed=null;
        pendingFluid=null;pendingSlots=null;pendingCatalyst=null;anchor=null;catalystLayout=null;
        ticket=new Ticket(request,generation,0,0,State.WAITING,"",Collections.emptyList());
    }
    private Ticket capture(Frame frame)throws Exception {
        Request request=ticket.request;
        if(frame==null||frame.x!=request.x||frame.y!=request.y||frame.z!=request.z||opened!=null
                &&(frame.id!=opened.id||frame.container!=opened.container||frame.tile!=opened.tile||frame.screen!=opened.screen)){
            throw new IllegalStateException("联机配置窗口或所选方块已变化");
        }
        List<SlotMapping> slots=Collections.emptyList();
        List<Integer> inputs=Collections.emptyList();
        Map<Integer,List<Integer>> sides=Collections.emptyMap();
        int size=0;
        if(request.kind==Kind.FLUID){
            if(RemoteGt.tank(frame,frame.tile,request.fillDirection)==null){throw new IllegalStateException("无法核实所选方向的原生液格");}
        }else{
            Endpoint first=anchor(request,frame);
            if(anchor!=null&&!anchor.sameInventorySlot(first)){throw new IllegalStateException("窗口物理布局已改变");}
            anchor=first;
            size=anchor.inventorySlots;slots=mapping(frame);
            Result layout=structure(itemRequest(request),first,slots);
            sides=layout.inventorySides;
            if(request.catalystConfiguration){
                NativeCatalystSlot.InputLayout nativeLayout=NativeCatalystSlot.inputLayout(frame.tile);
                if(!NativeCatalystSlot.nativeConfigurationContainer(frame.container)||nativeLayout.count!=size){
                    throw new IllegalStateException("无法核实催化剂输入窗口");
                }
                if(catalystLayout!=null&&!catalystLayout.matches(nativeLayout)){
                    throw new IllegalStateException("催化剂配置的机器或输入范围已改变");
                }
                catalystLayout=nativeLayout;
                inputs=new ArrayList<>();
                for(Cell cell:frame.cells){
                    if(cell.index>=nativeLayout.first&&cell.index<nativeLayout.end&&frame.catalystInput(cell)){inputs.add(cell.index);}
                }
                if(inputs.isEmpty()){throw new IllegalStateException("没有可核实的催化剂输入槽");}
            }
        }
        if(opened!=null&&(!ticket.slots.equals(slots)||!ticket.accessibleSides.equals(sides)||!ticket.catalystInputs.equals(inputs))){
            throw new IllegalStateException("物理槽位、访问方向或可用输入已变化");
        }
        opened=frame;
        return new Ticket(request,ticket.generation,frame.id,size,State.OPEN,"",slots,sides,null,-1,inputs,null);
    }
    static Request itemRequest(Request request){
        if(request.kind==Kind.INVENTORY&&request.automaticInventory){return request;}
        return Request.serialInventoryLayout(request.token,request.worldKey,request.episode,request.playerUuid,
                request.snapshotId,request.dimension,request.x,request.y,request.z,request.revision,request.side);
    }
    Ticket pollWindow(){
        if(ticket==null||ticket.state==State.CLOSED||ticket.state==State.FAILED){return ticket;}
        try{
            if(closing){
                if(window.active()&&!window.close()){return ticket;}
                if(pendingSlots!=null){limits.putAll(pendingSlots);}
                if(pendingFluid!=null){rememberFluid(ticket.request,pendingFluid);}
                ticket=finish(State.CLOSED,"");
                window.abandon();opened=null;
            }else{
                Request request=ticket.request;
                Frame frame=opened==null?window.openConfiguration(request):window.frame();
                if(frame!=null){ticket=capture(frame);}
            }
        }catch(Exception|LinkageError failure){
            ticket=finish(closing?State.CLOSED:State.FAILED,message(failure));window.abandon();opened=null;
        }
        return ticket;
    }
    void close(boolean save,int catalystSlot,List<Endpoint> slots){
        if(ticket==null||ticket.state==State.CLOSED||closing){return;}
        if(ticket.state==State.FAILED){ticket=finish(State.CLOSED,ticket.error);return;}
        closing=true;
        try{
            if(save){
                if(ticket.state!=State.OPEN||opened==null){throw new IllegalStateException("窗口未完成同步，不能保存");}
                ticket=capture(window.frame());
                if(ticket.request.kind==Kind.FLUID){
                    pendingFluid=fluid(ticket.request,opened);
                }else{
                    pendingSlots=new LinkedHashMap<>();
                    for(Integer slot:ticket.accessibleSides.get(anchor.side)){
                        Cell cell=opened.machine(slot);
                        if(cell==null||cell.stack==null){throw new IllegalStateException("无法核实物品槽容量");}
                        Endpoint point=anchor.inventorySlot(anchor.inventorySlots,slot,anchor.side);
                        pendingSlots.put(slotKey(point),cell.stack.slotLimit);
                    }
                    for(Endpoint selected:slots){
                        if(!pendingSlots.containsKey(slotKey(selected))||ticket.kind==Kind.FURNACE&&selected.slot!=2){
                            throw new IllegalStateException("收货位置不属于当前同步窗口");
                        }
                    }
                    if(ticket.request.catalystConfiguration){
                        if(!ticket.catalystInputs.contains(catalystSlot)){throw new IllegalStateException("催化剂输入槽未确认");}
                        pendingCatalyst=anchor.inventorySlot(anchor.inventorySlots,catalystSlot,anchor.side);
                    }
                }
            }
            if(opened==null){window.abandon();}
            else{window.close();}
        }catch(Exception|LinkageError failure){
            ticket=finish(State.CLOSED,message(failure));window.abandon();opened=null;
        }
    }
    private Ticket finish(State state,String error){
        return new Ticket(ticket.request,ticket.generation,ticket.windowId,ticket.machineSlotCount,state,error,
                ticket.slots,ticket.accessibleSides,error.isEmpty()&&pendingFluid!=null?pendingFluid.address:null,-1,
                ticket.catalystInputs,error.isEmpty()?pendingCatalyst:null);
    }
    private static String message(Throwable error){
        String text=error.getMessage();
        return text==null||text.isEmpty()?"联机窗口核验失败："+error.getClass().getSimpleName():text;
    }
    private static String slotKey(Endpoint endpoint){
        return endpoint.physicalInventoryId()+":"+endpoint.adapter+":"+endpoint.inventorySlots+":"+endpoint.side+":"+endpoint.slot;
    }
    int slotLimit(Endpoint endpoint){return limits.getOrDefault(slotKey(endpoint),0);}
    private void rememberFluid(Request request,Observation observed){
        Capacity capacity=Capacity.fluid(SerialRecipeCapacity.tankCapacity(observed));
        String key=observed.address.physicalOwnerId()+":"+observed.address.side+":"+request.fillDirection+":";
        if(request.requiredFluids.isEmpty()){tanks.put(key+request.checkedFluidIdentity,capacity);}
        else{for(String identity:request.requiredFluids){tanks.put(key+identity,capacity);}}
        confirmed=observed;
    }
    Observation confirmedObservation(){return confirmed;}
    Capacity fluidCapacity(Address point,String identity,boolean input,boolean optional){
        Capacity capacity=tanks.get(point.physicalOwnerId()+":"+point.side+":"+input+":"+identity);
        if(capacity==null&&!optional){throw new IllegalStateException("请重新选择并核实联机液格容量");}
        return capacity;
    }
    boolean reading(Request request){return reading!=null&&reading==request;}
    void cancelRead(){if(reading!=null){endRead();source=null;}}
    boolean windowActive(){return ticket!=null&&ticket.state!=State.CLOSED;}
    boolean active(){return reading!=null||windowActive();}
    void abandon(){
        endRead();ticket=null;source=null;scope=null;opened=null;confirmed=null;pendingFluid=null;pendingSlots=null;
        pendingCatalyst=null;anchor=null;catalystLayout=null;limits.clear();tanks.clear();
    }
}
