package org.betterautosteve.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** 正规原生显示槽到完整库存的只读映射；不调用物品、容量模拟或写接口。 */
final class GenericNativeConfigurationSlots {
    static final int MAX_SLOTS=4096;
    private GenericNativeConfigurationSlots() { }
    interface Access {
        List<?> slots(Object container)throws ReflectiveOperationException;
        int inventorySize(Object inventory)throws ReflectiveOperationException;
        Raw slot(Object nativeSlot)throws ReflectiveOperationException;
        Object sourceInventory(Object handler)throws ReflectiveOperationException;
        int handlerSize(Object handler)throws ReflectiveOperationException;
        default boolean slotFromInventory(Object handler,int index,Object inventory,int physical)throws ReflectiveOperationException{return false;}
        default Link link(Object tile)throws ReflectiveOperationException{return null;}
    }
    /** 所有字段来自正规Slot/handler公开协议；knownIndex拒绝覆盖或未知索引语义。 */
    static final class Raw {
        final Object inventory,handler;
        final int physical,windowSlot,x,y;
        final boolean knownIndex,phantom,enabled;
        Raw(Object inventory,Object handler,int physical,int windowSlot,int x,int y,boolean knownIndex,boolean phantom,boolean enabled){
            this.inventory=inventory;this.handler=handler;this.physical=physical;this.windowSlot=windowSlot;this.x=x;this.y=y;
            this.knownIndex=knownIndex;this.phantom=phantom;this.enabled=enabled;
        }
    }
    /** 公开双向委托链，不能用null回指或物品相等推断物理所有者。 */
    static final class Link {
        final Object owner,delegate,handler;
        Link(Object owner,Object delegate,Object handler){this.owner=owner;this.delegate=delegate;this.handler=handler;}
        boolean same(Link other){return other!=null&&owner==other.owner&&delegate==other.delegate&&handler==other.handler;}
    }
    static final class Entry {
        final Object nativeSlot,inventory;
        final int physical,windowSlot,x,y;
        final boolean player;
        private final boolean phantom,enabled;
        private final int originalIndex;
        private final Object handler,backing,source;
        Entry(Object nativeSlot,Object inventory,Raw raw,boolean player,Object source){
            this.nativeSlot=nativeSlot;this.inventory=inventory;physical=inventory==null?-1:raw.physical;windowSlot=raw.windowSlot;x=raw.x;y=raw.y;this.player=player;
            phantom=raw.phantom;enabled=raw.enabled;originalIndex=raw.physical;
            handler=raw.handler;backing=raw.inventory;this.source=source;
        }
        boolean same(Entry other,boolean compareCoordinates){return nativeSlot==other.nativeSlot&&inventory==other.inventory&&physical==other.physical
                &&originalIndex==other.originalIndex&&windowSlot==other.windowSlot&&(!compareCoordinates||x==other.x&&y==other.y)&&player==other.player
                &&handler==other.handler&&backing==other.backing&&source==other.source&&phantom==other.phantom&&enabled==other.enabled;}
    }
    static final class Snapshot {
        final Object container,tile,bag;
        final int machineSlotCount;
        final List<Entry> entries;
        private final Access access;
        private final List<?> slotList;
        private final Link link;
        private final int bagSlotCount;
        private final boolean serverMui2;
        Snapshot(Access access,Object container,Object tile,Object bag,int count,int bagCount,List<?> slotList,List<Entry> entries,Link link,boolean serverMui2){
            this.access=access;this.container=container;this.tile=tile;this.bag=bag;machineSlotCount=count;this.slotList=slotList;this.link=link;
            bagSlotCount=bagCount;this.serverMui2=serverMui2;
            this.entries=Collections.unmodifiableList(new ArrayList<Entry>(entries));
        }
        boolean sameIdentity(Snapshot other){
            return sameIdentity(other,true);
        }
        boolean samePhysicalIdentity(Snapshot other){
            return sameIdentity(other,false);
        }
        private boolean sameIdentity(Snapshot other,boolean compareCoordinates){
            if(other==null||container!=other.container||tile!=other.tile||bag!=other.bag||slotList!=other.slotList
                    ||machineSlotCount!=other.machineSlotCount||bagSlotCount!=other.bagSlotCount||entries.size()!=other.entries.size()
                    ||(link==null?other.link!=null:!link.same(other.link))){return false;}
            for(int i=0;i<entries.size();i++){if(!entries.get(i).same(other.entries.get(i),compareCoordinates)){return false;}}
            return true;
        }
        boolean stablePhysical()throws ReflectiveOperationException{return sameIdentity(capture(access,container,bag,tile,serverMui2));}
        boolean stableAfterClose()throws ReflectiveOperationException {
            if(!serverMui2){return stablePhysical();}
            return sameIdentity(capture(new ReflectiveAccess(entries),container,bag,tile,true));
        }
    }
    static Snapshot capture(Object container,Object bag,Object tile)throws ReflectiveOperationException {
        return capture(new ReflectiveAccess(),container,bag,tile);
    }
    static Snapshot captureServer(Object container,Object bag,Object tile)throws ReflectiveOperationException {
        Class<?> mui2=optional("com.cleanroommc.modularui.screen.ModularContainer");
        return capture(new ReflectiveAccess(),container,bag,tile,instance(mui2,container));
    }
    static Snapshot capture(Access access,Object container,Object bag,Object tile)throws ReflectiveOperationException {
        return capture(access,container,bag,tile,false);
    }
    static Snapshot capture(Access access,Object container,Object bag,Object tile,boolean serverMui2)throws ReflectiveOperationException {
        if(access==null||container==null||bag==null||tile==null||tile==bag){throw failure("通用原生槽缺少明确容器、玩家或机器所有者");}
        Snapshot first=frame(access,container,bag,tile,serverMui2),second=frame(access,container,bag,tile,serverMui2);
        if(!first.sameIdentity(second)){throw failure("通用原生槽公开身份或布局在捕获期间变化");}
        return second;
    }
    private static Snapshot frame(Access access,Object container,Object bag,Object tile,boolean serverMui2)throws ReflectiveOperationException {
        int count=access.inventorySize(tile),bagCount=access.inventorySize(bag);
        if(count<1||count>MAX_SLOTS||bagCount<36||bagCount>MAX_SLOTS){throw failure("通用原生槽完整库存布局无效");}
        List<?> original=access.slots(container);
        if(original==null||original.isEmpty()||original.size()>MAX_SLOTS+36){throw failure("通用原生显示槽表缺失或超限");}
        List<?> displayed=new ArrayList<Object>(original);
        List<Entry> entries=new ArrayList<Entry>();Set<Integer> machineSlots=new HashSet<Integer>(),playerSlots=new HashSet<Integer>();
        Link link=null;boolean linkRead=false;
        Set<Object> nativeSlots=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
        for(int number=0;number<displayed.size();number++){
            Object nativeSlot=displayed.get(number);if(nativeSlot==null||!nativeSlots.add(nativeSlot)){throw failure("通用原生槽对象缺失或重复");}
            Raw raw=access.slot(nativeSlot);
            if(raw==null||!raw.knownIndex||raw.windowSlot!=number){throw failure("原生槽索引或窗口号未认证");}
            if(raw.phantom||!raw.enabled){
                // 保留窗口号和身份核验，让已知非交互槽共存，但不给它分配可配置物理端点。
                entries.add(new Entry(nativeSlot,null,raw,false,null));
                continue;
            }
            // MUI2 服务端只注册物理槽，两轴的初始值由客户端布局时写入。
            boolean unpositioned=serverMui2&&raw.x==Integer.MIN_VALUE&&raw.y==Integer.MIN_VALUE;
            if(!unpositioned&&(raw.x<0||raw.y<0||raw.x>32767||raw.y>32767)){throw failure("原生槽显示坐标未认证");}
            Object direct=raw.inventory==tile?tile:raw.inventory==bag?bag:null;
            Object source=raw.handler==null?null:access.sourceInventory(raw.handler);
            Object handlerOwner=source==tile?tile:source==bag?bag:null;
            boolean explicitMapping=false;
            if(raw.handler!=null&&source==null){
                boolean machineMapping=access.slotFromInventory(raw.handler,raw.physical,tile,raw.physical),
                        playerMapping=access.slotFromInventory(raw.handler,raw.physical,bag,raw.physical);
                if(machineMapping&&playerMapping){throw failure("原生handler同时声称机器和玩家物理槽");}
                if(machineMapping||playerMapping){handlerOwner=machineMapping?tile:bag;explicitMapping=true;}
                if(!linkRead){link=access.link(tile);linkRead=true;}
                if(link!=null&&link.owner==tile&&link.delegate!=null&&link.handler==raw.handler){
                    if(handlerOwner==bag){throw failure("原生公开物理槽协议与机器委托具有双所有者");}handlerOwner=tile;
                }
            }
            if(source!=null&&handlerOwner==null||direct!=null&&handlerOwner!=null&&direct!=handlerOwner){throw failure("原生槽具有不同或未知的双所有者");}
            if(raw.handler!=null&&handlerOwner==null){throw failure("原生handler没有正规库存回指");}
            Object owner=raw.handler==null?direct:handlerOwner;
            if(owner==null){throw failure("原生槽不属于当前机器或玩家正规库存；窗口槽="+number+"，物理槽="+raw.physical
                    +"，槽类型="+nativeSlot.getClass().getName()+"，库存类型="+(raw.inventory==null?"null":raw.inventory.getClass().getName())
                    +"，机器类型="+tile.getClass().getName()+"，容器类型="+container.getClass().getName());}
            // MUI占位是正规零槽IInventory；有容量的第三库存不能被handler回指遮住。
            if(raw.inventory==null||direct==null&&access.inventorySize(raw.inventory)!=0){throw failure("原生槽backing不是同一所有者或正规零槽占位");}
            boolean personal=owner==bag;int size=personal?36:count;
            int handlerCount=raw.handler==null?size:access.handlerSize(raw.handler);
            if(raw.handler!=null&&!explicitMapping&&(personal?handlerCount!=36&&handlerCount!=37&&handlerCount!=bagCount:handlerCount!=count)){
                throw failure("原生范围handler没有完整同索引物理布局证明");
            }
            if(raw.physical<0||raw.physical>=size||raw.physical>=handlerCount
                    ||!(personal?playerSlots:machineSlots).add(raw.physical)){throw failure("原生槽越界、玩家副手或物理槽重复");}
            entries.add(new Entry(nativeSlot,owner,raw,personal,source));
        }
        if(machineSlots.isEmpty()){throw failure("原生界面没有当前机器的真实显示槽");}
        return new Snapshot(access,container,tile,bag,count,bagCount,original,entries,link,serverMui2);
    }
    private static final class ReflectiveAccess implements Access {
        private final Class<?> slot=Class.forName("net.minecraft.inventory.Slot"),container=Class.forName("net.minecraft.inventory.Container"),
                inventory=Class.forName("net.minecraft.inventory.IInventory"),handler=optional("com.gtnewhorizons.modularui.api.forge.IItemHandler"),
                slotHandler1=optional("com.gtnewhorizons.modularui.api.forge.SlotItemHandler"),
                slotHandler2=optional("com.cleanroommc.modularui.utils.item.SlotItemHandler"),
                baseSlot=optional("com.gtnewhorizons.modularui.common.internal.wrapper.BaseSlot"),
                modularSlot=optional("com.cleanroommc.modularui.widgets.slot.ModularSlot"),
                handler2=optional("com.cleanroommc.modularui.utils.item.IItemHandler"),
                gtTile=optional("gregtech.api.interfaces.tileentity.IGregTechTileEntity"),
                gtMeta=optional("gregtech.api.interfaces.metatileentity.IMetaTileEntity");
        private final Field slots=field(container,"inventorySlots","field_75151_b"),backing=field(slot,"inventory","field_75224_c"),
                number=field(slot,"slotNumber","field_75222_d"),x=field(slot,"xDisplayPosition","field_75223_e"),y=field(slot,"yDisplayPosition","field_75221_f");
        private final List<Entry> closed;
        ReflectiveAccess()throws ReflectiveOperationException {this(null);}
        ReflectiveAccess(List<Entry> closed)throws ReflectiveOperationException {this.closed=closed;}
        public List<?> slots(Object value)throws ReflectiveOperationException {
            if(!container.isInstance(value)){throw failure("原生界面没有正规Container");}Object raw=slots.get(value);
            if(!(raw instanceof List<?>)){throw failure("原生容器没有真实槽表");}return (List<?>)raw;
        }
        public int inventorySize(Object value)throws ReflectiveOperationException {
            if(!inventory.isInstance(value)){throw failure("原生所有者没有正规IInventory");}
            return integer(method(inventory,"getSizeInventory","func_70302_i_").invoke(value));
        }
        public Raw slot(Object value)throws ReflectiveOperationException {
            if(!slot.isInstance(value)){throw failure("未知原生槽协议");}
            Method index=method(value.getClass(),"getSlotIndex");
            boolean known=index.getDeclaringClass()==slot&&index.getReturnType()==int.class;
            if(!known){throw failure("原生槽覆盖了正规物理索引协议");}
            Object itemHandler=null;
            if(instance(slotHandler2,value)){itemHandler=method(slotHandler2,"getItemHandler").invoke(value);}
            else if(instance(slotHandler1,value)){itemHandler=method(slotHandler1,"getItemHandler").invoke(value);}
            boolean phantom=false,enabled=true;
            if(instance(baseSlot,value)){phantom=bool(method(baseSlot,"isPhantom").invoke(value));enabled=bool(method(baseSlot,"isEnabled").invoke(value));}
            else if(instance(modularSlot,value)){
                phantom=bool(method(modularSlot,"isPhantom").invoke(value));
                enabled=bool(method(modularSlot,"isEnabled","func_111238_b").invoke(value));
                // MUI2 dispose() 清空同步对象及虚拟标记。只在已关闭窗口保留原虚拟槽的排除状态。
                int n=number.getInt(value);
                if(!phantom&&closed!=null&&n>=0&&n<closed.size()&&closed.get(n).nativeSlot==value&&closed.get(n).phantom
                        &&method(modularSlot,"getSyncHandler").invoke(value)==null){phantom=true;}
            }
            return new Raw(backing.get(value),itemHandler,integer(index.invoke(value)),number.getInt(value),x.getInt(value),y.getInt(value),known,phantom,enabled);
        }
        public Object sourceInventory(Object value)throws ReflectiveOperationException {
            if(!instance(handler,value)){throw failure("原生槽handler没有正规物品协议");}
            return method(handler,"getSourceInventory").invoke(value);
        }
        public int handlerSize(Object value)throws ReflectiveOperationException {
            if(!instance(handler,value)){throw failure("原生槽handler没有正规槽布局");}return integer(method(handler,"getSlots").invoke(value));
        }
        public boolean slotFromInventory(Object value,int index,Object owner,int physical)throws ReflectiveOperationException {
            if(!instance(handler2,value)){return false;}
            return bool(handler2.getMethod("isSlotFromInventory",int.class,inventory,int.class).invoke(value,index,owner,physical));
        }
        public Link link(Object tile)throws ReflectiveOperationException {
            if(!instance(gtTile,tile)){return null;}
            Object meta=method(gtTile,"getMetaTileEntity").invoke(tile);
            if(!instance(gtMeta,meta)||method(gtMeta,"getBaseMetaTileEntity").invoke(meta)!=tile){throw failure("公开机器委托没有双向同对象回指");}
            Object current=method(gtMeta,"getInventoryHandler").invoke(meta);
            if(!instance(handler,current)){throw failure("公开机器委托没有正规物品handler");}return new Link(tile,meta,current);
        }
    }
    private static boolean instance(Class<?> type,Object value){return type!=null&&type.isInstance(value);}
    private static Class<?> optional(String name){try{return Class.forName(name);}catch(ClassNotFoundException absent){return null;}}
    private static Field field(Class<?> type,String...names)throws NoSuchFieldException {
        for(String name:names){try{Field value=type.getField(name);if(!Modifier.isStatic(value.getModifiers())){return value;}}
            catch(NoSuchFieldException absent){/* 复用正式MCP/SRG字段名。 */}}
        throw new NoSuchFieldException(names[0]);
    }
    private static Method method(Class<?> type,String...names)throws NoSuchMethodException {
        for(String name:names){try{Method value=type.getMethod(name);if(!Modifier.isStatic(value.getModifiers())){return value;}}
            catch(NoSuchMethodException absent){/* 复用正式MCP/SRG协议名。 */}}
        throw new NoSuchMethodException(names[0]);
    }
    private static int integer(Object value)throws ReflectiveOperationException {if(!(value instanceof Integer)){throw failure("公开槽协议没有精确int值");}return (Integer)value;}
    private static boolean bool(Object value)throws ReflectiveOperationException {if(!(value instanceof Boolean)){throw failure("公开槽协议没有布尔状态");}return (Boolean)value;}
    private static ReflectiveOperationException failure(String message){return new ReflectiveOperationException(message);}
}
