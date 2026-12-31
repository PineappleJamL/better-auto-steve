package org.betterautosteve.client;

import org.betterautosteve.client.ConfigurationRead.Kind;
import org.betterautosteve.client.ConfigurationRead.Request;
import org.betterautosteve.client.ConfigurationRead.Result;
import org.betterautosteve.client.NativeConfigurationWindow.SlotMapping;
import org.betterautosteve.client.NativeConfigurationWindow.State;
import org.betterautosteve.client.NativeConfigurationWindow.Ticket;
import org.betterautosteve.client.RemoteWindow.Cell;
import org.betterautosteve.client.RemoteWindow.Frame;
import org.betterautosteve.client.RemoteConfigProbe.Query;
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

/** 服务端核验配置。原生选槽只确认玩家选择，关闭后再接收本轮的接口和容量。 */
final class RemoteConfiguration {
    private final Object minecraft;
    private final RemoteWindow window;
    private final Map<String,Integer> limits=new LinkedHashMap<>();
    private final Map<String,Capacity> tanks=new LinkedHashMap<>();
    private Request scope,reading,source;
    private Result layout;
    private Query probe,binding;
    private String bindingKey;
    private Request closingRead;
    private boolean closing;
    private Object physicalTank;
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
            limits.clear();tanks.clear();source=null;confirmed=null;layout=null;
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
    static Object configurationTank(Frame frame,boolean input)throws ReflectiveOperationException {
        // 配置隔离层会位于主面板上方。控件点击仍由原生编辑器按真实遮挡顺序命中。
        return NativeFluidSlot.owner(frame.container,frame.tile,input);
    }
    static Map<Integer,List<Integer>> visibleSides(List<Integer> accessible,Map<Integer,List<Integer>> allowed){
        java.util.Set<Integer> visible=new java.util.HashSet<>(accessible);
        Map<Integer,List<Integer>> result=new LinkedHashMap<>();
        for(Map.Entry<Integer,List<Integer>> entry:allowed.entrySet()){
            List<Integer> slots=new ArrayList<>(entry.getValue());
            slots.retainAll(visible);
            if(!slots.isEmpty()){result.put(entry.getKey(),slots);}
        }
        if(result.isEmpty()){throw new IllegalStateException("窗口中没有获准访问的机器槽");}
        return result;
    }
    Result poll(Request request){
        try{
            if(reading==null){
                scope(request);
                if(request.kind==Kind.FLUID_SOURCE_DISCOVERY&&(!sameRead(source,request)
                        ||!request.requiredFluids.isEmpty()||source.expired(System.nanoTime()))){
                    throw new IllegalStateException("本次仓储目标已失效，请重新选择");
                }
                source=null;layout=null;reading=request;
                probe=new Query(request,0,0);
            }
            if(reading!=request){throw new IllegalStateException("已取消本次联机配置读取");}
            RemoteConfigProbe.Reply reply=RemoteProtocolClient.probe(probe);
            if(reply==null){return null;}
            Map<String,Integer> verified=new LinkedHashMap<>();
            Result done=reply.read(request,verified);
            if(request.expired(System.nanoTime())){throw new IllegalStateException("配置读取已超时，请重新选择");}
            if(request.kind==Kind.INVENTORY){
                source=request;
                if(!done.inventoryAbsent){layout=done;}
                if(request.serialInventoryLayout&&done.remoteSlotShape!=null){limits.putAll(verified);}
            }
            if(request.kind==Kind.FLUID){rememberFluid(request,done.fluid);}
            endRead();
            return done;
        }catch(Exception|LinkageError failure){
            endRead();source=null;layout=null;
            return Result.failed(request,message(failure));
        }
    }
    private void endRead(){
        RemoteProtocolClient.cancelProbe(probe);probe=null;reading=null;closingRead=null;
    }

    void open(Request request,long generation){
        if(active()){throw new IllegalStateException("仍有联机配置窗口未关闭");}
        scope(request);source=null;closing=false;opened=null;confirmed=null;physicalTank=null;
        if(layout!=null&&(!sameRead(layout.request,request)||request.catalystConfiguration||request.kind==Kind.FLUID)){layout=null;}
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
            Object tank=configurationTank(frame,request.fillDirection);
            if(tank==null||physicalTank!=null&&physicalTank!=tank){throw new IllegalStateException("无法核实所选方向的原生液格");}
            physicalTank=tank;
        }else{
            Endpoint first=anchor(request,frame);
            if(anchor!=null&&!anchor.sameInventorySlot(first)){throw new IllegalStateException("窗口物理布局已改变");}
            anchor=first;
            size=anchor.inventorySlots;slots=mapping(frame);
            Result visible=structure(itemRequest(request),first,slots);
            sides=visible.inventorySides;
            if(layout!=null){
                if(!first.sameInventorySlot(layout.inventoryEndpoint(0))||size!=layout.inventorySize()){
                    throw new IllegalStateException("服务端布局与原生窗口不符");
                }
                sides=visibleSides(visible.inventoryAccessible,layout.inventorySides);
            }else if(request.nativeSlotWindow&&!request.catalystConfiguration){
                throw new IllegalStateException("缺少当前机器的服务端槽位布局");
            }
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
                if(closingRead!=null){
                    RemoteConfigProbe.Reply reply=RemoteProtocolClient.probe(probe);
                    if(reply==null){return ticket;}
                    Map<String,Integer> verified=new LinkedHashMap<>();
                    Result done=reply.read(closingRead,verified);
                    if(done.fluid!=null){pendingFluid=done.fluid;}
                    else{
                        if(done.inventoryAbsent||!done.nativeInventoryReach||done.inventorySize()!=layout.inventorySize()
                                ||!done.inventoryEndpoint(0).sameInventorySlot(layout.inventoryEndpoint(0))
                                ||!done.inventorySides.equals(layout.inventorySides)){
                            throw new IllegalStateException("关窗后容器、槽位或访问面已变化");
                        }
                        for(Map.Entry<String,Integer> entry:pendingSlots.entrySet()){
                            Integer limit=verified.get(entry.getKey());
                            if(limit==null){throw new IllegalStateException("关窗后无法核实所选槽位容量");}
                            entry.setValue(Math.min(entry.getValue(),limit));
                        }
                    }
                    endRead();
                }
                if(pendingSlots!=null){limits.putAll(pendingSlots);}
                if(pendingFluid!=null){rememberFluid(ticket.request,pendingFluid);}
                ticket=finish(State.CLOSED,"");layout=null;
                window.abandon();opened=null;
            }else{
                Request request=ticket.request;
                Frame frame=opened==null?window.openConfiguration(request):window.frame();
                if(frame!=null){ticket=capture(frame);}
            }
        }catch(Exception|LinkageError failure){
            endRead();ticket=finish(closing?State.CLOSED:State.FAILED,message(failure));window.abandon();opened=null;
        }
        return ticket;
    }
    void close(boolean save,int catalystSlot,List<Endpoint> slots){
        if(ticket==null||ticket.state==State.CLOSED){return;}
        if(closing){
            if(!save){endRead();pendingSlots=null;pendingFluid=null;pendingCatalyst=null;}
            return;
        }
        if(ticket.state==State.FAILED){ticket=finish(State.CLOSED,ticket.error);return;}
        closing=true;
        try{
            if(save){
                if(ticket.state!=State.OPEN||opened==null){throw new IllegalStateException("窗口未完成同步，不能保存");}
                ticket=capture(window.frame());
                if(ticket.request.kind==Kind.FLUID){
                    closingRead=ticket.request;
                    probe=new Query(closingRead,window.openingId(),opened.id);
                }else{
                    pendingSlots=new LinkedHashMap<>();
                    for(Map.Entry<Integer,List<Integer>> side:ticket.accessibleSides.entrySet()){
                        for(Integer slot:side.getValue()){
                            Cell cell=opened.machine(slot);
                            if(cell==null||cell.stack==null||cell.stack.slotLimit<=0){throw new IllegalStateException("无法核实物品槽容量");}
                            Endpoint point=anchor.inventorySlot(anchor.inventorySlots,slot,side.getKey());
                            pendingSlots.put(slotKey(point),cell.stack.slotLimit);
                        }
                    }
                    if(layout!=null&&layout.request.serialInventoryLayout){
                        closingRead=layout.request;
                        probe=new Query(closingRead,0,0);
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
            endRead();ticket=finish(State.CLOSED,message(failure));window.abandon();opened=null;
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
    static String slotKey(Endpoint endpoint){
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
    Capacity fluidCapacity(Address point,String identity,boolean input,boolean optional,String token,String episode,
            String player,String snapshot){
        String key=point.physicalOwnerId()+":"+point.side+":"+input+":"+identity;
        if(binding==null){
            Request request=new Request(token,point.worldKey,episode,player,snapshot,point.dimension,point.x,point.y,point.z,
                    0,Kind.FLUID,point.side,identity,input);
            scope(request);
            Capacity saved=tanks.get(key);
            if(!optional&&saved!=null){return saved;}
            // NEI 同槽备选必须逐种在原面核实，等待回执期间不能让保存游标跳过它。
            binding=new Query(request,0,0);bindingKey=key;
        }
        if(!key.equals(bindingKey)){throw new IllegalStateException("待核实流体端口已改变");}
        RemoteConfigProbe.Reply reply=RemoteProtocolClient.probe(binding);
        if(reply==null){return null;}
        cancelBinding();
        return reply.capacity(optional);
    }
    boolean bindingPending(){return binding!=null;}
    void cancelBinding(){RemoteProtocolClient.cancelProbe(binding);binding=null;bindingKey=null;}
    boolean reading(Request request){return reading!=null&&reading==request;}
    void cancelRead(){if(reading!=null){endRead();source=null;}}
    boolean windowActive(){return ticket!=null&&ticket.state!=State.CLOSED;}
    boolean active(){return reading!=null||windowActive()||bindingPending();}
    void abandon(){
        endRead();cancelBinding();window.abandon();physicalTank=null;layout=null;ticket=null;source=null;scope=null;opened=null;confirmed=null;pendingFluid=null;pendingSlots=null;
        pendingCatalyst=null;anchor=null;catalystLayout=null;limits.clear();tanks.clear();
    }
}
