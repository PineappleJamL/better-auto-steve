package org.betterautosteve.client;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 在NEI同步load期间接管真正原GUI；开窗ACK未到时先隔离输入，不以迟到tick补装屏障。 */
final class NativeContainerConfigurationClient implements AutoCloseable, NativeContainerConfigurationBridge.Handler {
    interface Owner {
        boolean current();
        NativeConfigurationWindow.Ticket ticket();
        void mouse(int x, int y, int button, boolean down, int wheel) throws Exception;
        void keyboard(int key, char character, boolean down) throws Exception;
        default boolean multiInput(){return false;}
        default boolean collectionPicker(){return false;}
        default void slotClick(Object nativeSlot) throws Exception { }
        default void fluidClick(Object tank) throws Exception { }
        void failed(String reason);
    }
    static final class Slot {
        final Object nativeSlot, inventory; final int physical, x, y; final boolean player;
        Slot(Object slot, Object inventory, int physical, int x, int y, boolean player) {
            nativeSlot=slot;this.inventory=inventory;this.physical=physical;this.x=x;this.y=y;this.player=player;
        }
    }
    private final ConfigurationClient.NativeUi ui;
    private final Owner owner;
    private final Thread thread=Thread.currentThread();
    private final Class<?> guiType, furnaceGui, chestGui, managerType, slotType;
    private final Field managerField;
    private final Method eventMouseX,eventMouseY,eventMouseButton,eventMouseDown,eventMouseWheel,slotAt,objectUnderMouse;
    private final Constructor<?> generated;
    private final List<?> handlers;
    private final NativeConfigurationHandlerList registry;
    private final Object handler;
    private List<?> topology;
    private ConfigurationRead.Request request;
    private Endpoint catalystEndpoint;
    private Object catalystOverlay;
    private long generation;
    private Object player, world, screen, loadingScreen, container, original, manager;
    private List<Slot> slots=Collections.emptyList();
    private int windowId, left, top, width, height;
    private WindowIdentity windowIdentity=new WindowIdentity();
    private boolean closing;
    private NativeConfigurationPreInput preInput;
    private NativeConfigurationKeyboardPanel keyboardPanel;
    private GenericNativeConfigurationSlots.Snapshot genericSlots;
    private Object genericPhysicalTile,physicalTank;
    private boolean preDispatch;
    private final SlotClick slotClick=new SlotClick();
    private SlotMouseEvent claimedMouse;
    private Exception claimedMouseError;
    private GtNativeConfigurationSlots.Snapshot gtSlots;
    long loads, mouseEvents, keyboardEvents;
    private final List<Object> rawEvents=new ArrayList<Object>();
    private final java.util.Map<String,Object> inputTypes=new java.util.LinkedHashMap<String,Object>();

    NativeContainerConfigurationClient(ConfigurationClient.NativeUi ui, Owner owner) throws ReflectiveOperationException {
        this.ui=ui;this.owner=owner;
        guiType=Class.forName("net.minecraft.client.gui.inventory.GuiContainer");
        furnaceGui=Class.forName("net.minecraft.client.gui.inventory.GuiFurnace");
        chestGui=Class.forName("net.minecraft.client.gui.inventory.GuiChest");
        managerType=Class.forName("codechicken.nei.guihook.GuiContainerManager");
        slotType=Class.forName("net.minecraft.inventory.Slot");
        managerField=guiType.getDeclaredField("manager");
        Class<?> mouse=Class.forName("org.lwjglx.input.Mouse");
        eventMouseX=mouse.getMethod("getEventX");eventMouseY=mouse.getMethod("getEventY");
        eventMouseButton=mouse.getMethod("getEventButton");eventMouseDown=mouse.getMethod("getEventButtonState");
        eventMouseWheel=mouse.getMethod("getEventDWheel");
        slotAt=TaskSupplyDialog.screenMethod(guiType,new Class<?>[]{int.class,int.class},"getSlotAtPosition","func_146975_c");
        objectUnderMouse=managerType.getMethod("objectUnderMouse",int.class,int.class);
        if(managerField.getType()!=managerType||Modifier.isStatic(managerField.getModifiers())||!Modifier.isPublic(managerField.getModifiers())){
            throw new IllegalStateException("缺少精确NEI实例manager字段");
        }
        generated=NativeConfigurationManagerClass.constructor(managerType,guiType,slotType,NativeContainerConfigurationBridge.class);
        for(String name:new String[]{"org.lwjgl.input.Mouse","org.lwjglx.input.Mouse","org.lwjgl.input.Keyboard","org.lwjglx.input.Keyboard"}){
            try{Class<?> type=Class.forName(name);inputTypes.put(name,java.util.Arrays.asList(String.valueOf(type.getClassLoader()),String.valueOf(type.getProtectionDomain().getCodeSource())));}
            catch(ClassNotFoundException|SecurityException error){inputTypes.put(name,error.getClass().getSimpleName());}
        }
        Object list=managerType.getField("objectHandlers").get(null);
        registry=new NativeConfigurationHandlerList(list,Class.forName("codechicken.nei.guihook.HideousLinkedList"));handlers=registry.list;
        Class<?> contract=Class.forName("codechicken.nei.guihook.IContainerObjectHandler");
        handler=Proxy.newProxyInstance(contract.getClassLoader(),new Class<?>[]{contract},(proxy,method,args)->{
            String name=method.getName();
            if(method.getDeclaringClass()==Object.class){
                if("equals".equals(name)){return proxy==args[0];}
                if("hashCode".equals(name)){return System.identityHashCode(proxy);}
                return "WalkingNativeConfigurationHandler";
            }
            if("load".equals(name)&&request!=null){try{load(args[0]);}catch(Exception|LinkageError error){failed(error);}}
            if(method.getReturnType()==boolean.class){return "shouldShowTooltip".equals(name)||"objectUnderMouse".equals(name)
                    &&owns(args[0])&&!directSlotInput();}
            return null;
        });
    }
    void arm(ConfigurationRead.Request request,long generation,Object treeContainer) throws Exception {
        arm(request,generation,treeContainer,null,null);
    }
    void armCatalyst(ConfigurationRead.Request request,long generation,Endpoint station,Object overlay) throws Exception {
        if(station==null||request.kind!=ConfigurationRead.Kind.INVENTORY||!request.nativeSlotWindow
                ||!request.worldKey.equals(station.worldKey)||request.dimension!=station.dimension
                ||request.x!=station.x||request.y!=station.y||request.z!=station.z||!TaskRunInputLock.owns(overlay)){
            throw new IllegalArgumentException("催化剂客户端窗口与绑定槽不符");
        }
        arm(request,generation,null,station,overlay);
    }
    private void arm(ConfigurationRead.Request request,long generation,Object treeContainer,Endpoint station,Object overlay) throws Exception {
        requireThread();if(this.request!=null){throw new IllegalStateException("已有原生窗口未关闭");}
        if(managerType.getField("objectHandlers").get(null)!=handlers||!registry.valid()){throw new IllegalStateException("开窗前NEI load列表身份已改变");}
        if(request.kind!=ConfigurationRead.Kind.FURNACE&&request.kind!=ConfigurationRead.Kind.CHEST
                &&request.kind!=ConfigurationRead.Kind.GT_STEAM_FURNACE&&request.kind!=ConfigurationRead.Kind.INVENTORY
                &&!(request.nativeSlotWindow&&request.kind==ConfigurationRead.Kind.FLUID)){throw new IllegalArgumentException("窗口类型尚未认证");}
        player=field(ui.minecraft,"thePlayer","field_71439_g");world=field(ui.minecraft,"theWorld","field_71441_e");
        if(player==null||world==null||ui.screen()!=overlay||!cursorEmpty()) { throw new IllegalStateException("开窗前角色界面或光标不符"); }
        Object open=field(player,"openContainer","field_71070_bA"),base=field(player,"inventoryContainer","field_71069_bz");
        if(!openingContainer(open,base,treeContainer,Class.forName("codechicken.nei.util.EmptyContainer"))){throw new IllegalStateException("角色仍持有其他原生窗口");}
        if(open!=base){
            Object raw=field(open,"inventorySlots","field_75151_b"),drag=field(open,"dragSlots","field_94537_h");
            if(number(open,"windowId","field_75152_c")!=0||raw==null||raw.getClass()!=ArrayList.class||!((List<?>)raw).isEmpty()
                    ||number(open,"dragEvent","field_94536_g")!=0||drag==null||drag.getClass()!=java.util.HashSet.class||!((java.util.Set<?>)drag).isEmpty()){
                throw new IllegalStateException("原树客户端占位不是0号空槽、无拖拽容器");
            }
        }
        // 只在开窗前追加一次并冻结顺序；load中不修改正在迭代的链表。
        if(handlers.size()>511){throw new IllegalStateException("NEI load处理器超出预算");}
        List.class.getMethod("add",Object.class).invoke(handlers,handler);
        topology=new ArrayList<Object>(handlers);this.request=request;this.generation=generation;
        catalystEndpoint=station;catalystOverlay=overlay;closing=false;windowIdentity=new WindowIdentity();
        if(!sameTopology()){throw new IllegalStateException("注册配置处理器期间NEI load拓扑已改变");}
        if(request.nativeSlotWindow||modular(request.kind)){
            preInput=NativeConfigurationPreInput.open(new NativeConfigurationPreInput.Owner(){
                public boolean owns(Object gui){return NativeContainerConfigurationClient.this.owns(gui);}
                public boolean claims(boolean mouse)throws Exception{
                    if(!directSlotInput()||owner.multiInput()||owner.collectionPicker()){return true;}
                    if(mouse){return claimSlotClick();}
                    if(!owner.current()||closing){return false;}
                    Class<?> keys=Class.forName("org.lwjglx.input.Keyboard");
                    int code=((Number)keys.getMethod("getEventKey").invoke(null)).intValue();
                    return ui.slotKeyMatches(code)&&nativeBindingFocus();
                }
                public void input(boolean mouse)throws Exception{
                    if(catalystEndpoint!=null){
                        if(!mouse){
                            Class<?> keys=Class.forName("org.lwjglx.input.Keyboard");
                            if(((Number)keys.getMethod("getEventKey").invoke(null)).intValue()==1
                                    &&Boolean.TRUE.equals(keys.getMethod("getEventKeyState").invoke(null))){
                                owner.keyboard(1,'\0',true);
                            }
                        }
                        return;
                    }
                    if(directSlotInput()){
                        if(owner.multiInput()||owner.collectionPicker()){
                            // 弹窗、右键和确认按钮也独占输入，避免点击落到原生库存。
                            if(!owner.current()||closing||screen==null){return;}
                            preDispatch=true;
                            try{
                                if(mouse){
                                    if(owner.collectionPicker()){
                                        if(claimSlotClick()){applySlotClick();}
                                    }else if(cursorEmpty()&&noDrag(screen)&&ready()){NativeContainerConfigurationClient.this.mouse();}
                                }else{NativeContainerConfigurationClient.this.keyboard();}
                            }finally{preDispatch=false;}
                            return;
                        }
                        if(mouse){applySlotClick();return;}
                        Class<?> keys=Class.forName("org.lwjglx.input.Keyboard");
                        if(Boolean.TRUE.equals(keys.getMethod("getEventKeyState").invoke(null))
                                &&!Boolean.TRUE.equals(ui.repeatEvent.invoke(null))&&ready()&&cursorEmpty()){
                            owner.keyboard(ui.code(ui.selectSlot),'\0',true);
                        }
                        return;
                    }
                    preDispatch=true;
                    try{if(mouse){NativeContainerConfigurationBridge.mouse(manager);}else{NativeContainerConfigurationBridge.keyboard(manager);}}
                    finally{preDispatch=false;}
                }
                public void failed(Throwable error){NativeContainerConfigurationClient.this.failed(error);}
            });
        }
    }
    private boolean directSlotInput(){return request!=null&&request.nativeSlotWindow&&catalystEndpoint==null;}
    private boolean claimSlotClick(){
        if(screen==null){return false;}
        claimedMouse=null;claimedMouseError=null;
        try{
            int button=(Integer)eventMouseButton.invoke(null),wheel=(Integer)eventMouseWheel.invoke(null);
            if(!slotClick.relevant(button,wheel)){return false;}
            boolean down=Boolean.TRUE.equals(eventMouseDown.invoke(null));
            Object target=clickTarget();
            if(!slotClick.claims(button,down,target)){return false;}
            claimedMouse=new SlotMouseEvent(button,down,target);
            return true;
        }catch(Exception error){
            // 无法认证指向的槽时，先吞本次事件再退出配置，不能继续派发原生点击。
            claimedMouseError=error;
            return true;
        }
    }
    private Object clickTarget()throws ReflectiveOperationException {
        int displayWidth=ui.displayWidth.getInt(ui.minecraft),displayHeight=ui.displayHeight.getInt(ui.minecraft);
        if(displayWidth<=0||displayHeight<=0){return null;}
        int x=((Integer)eventMouseX.invoke(null))*ui.width(screen)/displayWidth;
        int y=ui.height(screen)-1-((Integer)eventMouseY.invoke(null))*ui.height(screen)/displayHeight;
        boolean covered=Boolean.TRUE.equals(objectUnderMouse.invoke(manager,x,y));
        if(request.kind==ConfigurationRead.Kind.FLUID){
            // 反向实体罐和过滤液格也消费原生手势，只有当前方向的实体罐能完成绑定。
            Object hit=keyboardPanel==null?NativeFluidSlot.at(screen,x,y):NativeFluidSlot.atMainPanel(screen,keyboardPanel,x,y);
            return covered&&hit!=null?NativeFluidSlot.UNBINDABLE:hit;
        }
        if(covered){return null;}
        if(keyboardPanel!=null){
            if(keyboardPanel.uncoveredMain(screen)==null){return null;}
            Slot hit=SerialNativeSlotPicker.hit(slots,x-left,y-top);
            return hit==null?null:hit.nativeSlot;
        }
        Object raw=slotAt.invoke(screen,x,y);
        return machineSlot(slots,raw);
    }
    static Object machineSlot(List<Slot> slots,Object raw){
        if(raw==null){return null;}
        for(Slot slot:slots){if(slot.nativeSlot==raw&&!slot.player&&slot.physical>=0){return raw;}}
        return null;
    }
    private void applySlotClick()throws Exception {
        if(claimedMouseError!=null){throw claimedMouseError;}
        SlotMouseEvent event=claimedMouse;claimedMouse=null;
        if(event==null){return;}
        Object target=slotClick.accept(event.button,event.down,event.target);
        if(target!=null&&owner.current()&&!closing&&cursorEmpty()&&noDrag(screen)&&ready()){
            if(request.kind==ConfigurationRead.Kind.FLUID){
                if(isPhysicalTank(target)&&nativeBindingFocus()){owner.fluidClick(target);}
            }else{owner.slotClick(target);}
        }
    }
    private static final class SlotMouseEvent {
        final int button;
        final boolean down;
        final Object target;
        SlotMouseEvent(int button,boolean down,Object target){this.button=button;this.down=down;this.target=target;}
    }
    static final class SlotClick {
        private Object pressed;
        private boolean movedAway;
        boolean relevant(int button,int wheel){return button==0||pressed!=null&&button==-1&&wheel==0;}
        boolean claims(int button,boolean down,Object target){return pressed!=null||button==0&&down&&target!=null;}
        Object accept(int button,boolean down,Object target){
            if(button==0&&down){
                if(pressed==null){pressed=target;movedAway=false;}
                return null;
            }
            if(button==-1){movedAway|=target!=pressed;return null;}
            Object chosen=!movedAway&&target==pressed?pressed:null;
            reset();
            return chosen;
        }
        void reset(){pressed=null;movedAway=false;}
    }
    private void load(Object gui) throws Exception {
        requireThread();
        if(gui==null||!guiType.isInstance(gui)){throw new IllegalStateException("load不是原生容器GUI");}
        Object next=managerField.get(gui);
        Object currentContainer=field(gui,"inventorySlots","field_147002_h");
        boolean reloading=screen!=null;
        boolean replaced=reloading&&(screen!=gui||container!=currentContainer);
        if(catalystEndpoint!=null){
            if(replaced){throw new IllegalStateException("催化剂窗口已被另一个原生窗口替换");}
            if(gui.getClass()!=Class.forName("com.gtnewhorizons.modularui.common.internal.wrapper.ModularGui")){
                throw new IllegalStateException("催化剂任务未打开 GT MUI1 窗口");
            }
            genericGeometry(gui,currentContainer);
        }
        loadingScreen=gui;
        // 先安装固定隔离子类。后续几何、权限或关闭调用失败时仍不能留下标准可写manager。
        Object replacement=directSlotInput()?next:generated.newInstance(gui);
        if(manager!=null){NativeContainerConfigurationBridge.detach(manager);}
        screen=gui;container=currentContainer;original=next;manager=replacement;
        if(!directSlotInput()){managerField.set(gui,replacement);NativeContainerConfigurationBridge.attach(replacement,this);}
        loads++;
        if(closing){if(catalystEndpoint==null){closeNative();}return;}
        if(next==null||next.getClass()!=managerType||managerType.getField("window").get(next)!=gui){throw new IllegalStateException("同步load未提供标准manager");}
        if(replaced){throw new IllegalStateException("resize更换了原生窗口");}
        Class<?> expected=request.kind==ConfigurationRead.Kind.FURNACE?furnaceGui
                :modular(request.kind)?Class.forName("com.gtnewhorizons.modularui.common.internal.wrapper.ModularGui"):chestGui;
        if(request.kind!=ConfigurationRead.Kind.INVENTORY&&request.kind!=ConfigurationRead.Kind.FLUID&&gui.getClass()!=expected
                ||ui.screen()!=gui||!sameTopology()) {
            throw new IllegalStateException("原生GUI或同步load顺序不符");
        }
        if(owner.collectionPicker()||modular(request.kind)&&(!directSlotInput()||owner.multiInput())){
            if(preInput==null||!preInput.active()){
                throw new IllegalStateException("GT原生GUI的Pre屏障未认证");
            }
            if(Class.forName("me.eigenraven.lwjgl3ify.api.InputEvents$KeyboardListener").isInstance(gui)){
                if(request.kind!=ConfigurationRead.Kind.INVENTORY&&!(owner.collectionPicker()&&request.kind==ConfigurationRead.Kind.FLUID)){
                    throw new IllegalStateException("GT原生GUI的直接键盘入口未认证");
                }
                // lwjgl3ify也会把按键发到普通队列，直接回调只拦截，编辑仍由Pre解码一次。
                if(keyboardPanel==null){keyboardPanel=NativeConfigurationKeyboardPanel.open(gui);}
                if(!keyboardPanel.active()){
                    throw new IllegalStateException("MUI2原生GUI的直接键盘隔离已失效");
                }
            }
        }
        if(!directSlotInput()){for(String[] aliases:new String[][]{{"handleMouseInput","func_146274_d"},{"handleKeyboardInput","func_146282_l"},{"setWorldAndResolution","func_146280_a"}}){
            Class<?>[] params=aliases[0].equals("setWorldAndResolution")?new Class<?>[]{ui.minecraft.getClass(),int.class,int.class}:new Class<?>[0];
            Method entry=ConfigurationClient.NativeUi.method(gui.getClass(),params,aliases);
            if(entry.getDeclaringClass()!=guiType){throw new IllegalStateException("原生GUI覆盖输入或重建入口，拒绝配置");}
        }
        }
        screen=gui;container=currentContainer;windowId=number(container,"windowId","field_75152_c");
        if(field(player,"openContainer","field_71070_bA")!=container||!cursorEmpty()){throw new IllegalStateException("客户端原生窗口或光标不符");}
        requireNoDrag(gui);
        // 服务端ACK可能晚于客户端load；等待时不解码编辑动作，也不触发新load广播。
        // 精确NEI 2.8.175注入顺序：完整GuiScreen初始化/Forge Post返回后才manager.load。
        // 此时MUI布局已完成；先装输入屏障，再于同次load捕获最终几何，不能等待已过去的Post。
        int newWidth=ui.width(gui),newHeight=ui.height(gui);
        boolean resized=reloading&&(width!=newWidth||height!=newHeight);
        List<Slot> newSlots=geometry(resized);
        if(reloading&&!sameSlots(slots,newSlots,resized)){throw new IllegalStateException("原生窗口重建期间槽位身份改变");}
        slots=newSlots;width=newWidth;height=newHeight;
        left=number(gui,"guiLeft","field_147003_i");top=number(gui,"guiTop","field_147009_r");
        if(!valid(replacement)){throw new IllegalStateException("同步接管后原生scope失效");}
        validateTicket(false);
    }
    private List<Slot> geometry(boolean resized) throws Exception {
        if(request.kind==ConfigurationRead.Kind.FLUID){
            Object tile=ConfigurationClient.NativeUi.method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getTileEntity","func_147438_o")
                    .invoke(world,request.x,request.y,request.z);
            if(tile==null||genericPhysicalTile!=null&&tile!=genericPhysicalTile){throw new IllegalStateException("原生液格所属机器已变化");}
            Object tank=NativeFluidSlot.owner(container,tile,request.fillDirection);
            if(tank==null||physicalTank!=null&&tank!=physicalTank){throw new IllegalStateException("当前机器没有可核实的原生液格");}
            genericPhysicalTile=tile;physicalTank=tank;return Collections.emptyList();
        }
        if(request.kind==ConfigurationRead.Kind.INVENTORY){
            GenericNativeConfigurationSlots.Snapshot now=genericGeometry(screen,container);
            // 只有同窗口的同步尺寸重建可接受新坐标，物理槽、所有者和权限身份仍须一致。
            if(genericSlots!=null&&!(resized?genericSlots.samePhysicalIdentity(now):genericSlots.sameIdentity(now))){
                throw new IllegalStateException("原生通用槽映射已改变");
            }
            genericSlots=now;
            List<Slot> result=new ArrayList<Slot>();
            for(GenericNativeConfigurationSlots.Entry entry:now.entries){
                result.add(new Slot(entry.nativeSlot,entry.inventory,entry.physical,entry.x,entry.y,entry.player));
            }
            if(catalystEndpoint!=null&&!containsCatalystSlot(result,now.machineSlotCount,catalystEndpoint)){
                throw new IllegalStateException("客户端没有匹配本任务的催化剂输入槽");
            }
            return Collections.unmodifiableList(result);
        }
        if(request.kind==ConfigurationRead.Kind.GT_STEAM_FURNACE){
            Object inventory=field(player,"inventory","field_71071_by");
            GtNativeConfigurationSlots.Snapshot now=GtNativeConfigurationSlots.capture(container,inventory,null);
            if(field(now.tile,"worldObj","field_145850_b")!=world||number(now.tile,"xCoord","field_145851_c")!=request.x
                    ||number(now.tile,"yCoord","field_145848_d")!=request.y||number(now.tile,"zCoord","field_145849_e")!=request.z){
                throw new IllegalStateException("GT客户端物理槽不属于请求中的同位置机器");
            }
            if(gtSlots!=null&&!gtSlots.sameIdentity(now)){throw new IllegalStateException("GT原生handler、meta或库存引用已改变");}
            if(gtSlots==null){gtSlots=now;}
            List<Slot> result=new ArrayList<Slot>();
            for(GtNativeConfigurationSlots.Entry entry:now.entries){
                result.add(new Slot(entry.nativeSlot,entry.inventory,entry.physical,entry.x,entry.y,entry.player));
            }
            return Collections.unmodifiableList(result);
        }
        Object raw=field(container,"inventorySlots","field_75151_b");
        int count=request.kind==ConfigurationRead.Kind.FURNACE?3:request.expectedDoubleChest!=null?54:27;
        if(raw==null||raw.getClass()!=ArrayList.class||((List<?>)raw).size()!=count+36){throw new IllegalStateException("原生槽表布局未认证");}
        Object inventory=field(player,"inventory","field_71071_by"),machine=null;
        List<Slot> result=new ArrayList<Slot>();
        for(int index=0;index<count+36;index++){
            Object slot=((List<?>)raw).get(index);boolean personal=index>=count;
            Class<?> expected=(!personal&&request.kind==ConfigurationRead.Kind.FURNACE&&index==2)?Class.forName("net.minecraft.inventory.SlotFurnace"):slotType;
            if(slot==null||slot.getClass()!=expected){throw new IllegalStateException("槽实现未认证");}
            Object backing=field(slot,"inventory","field_75224_c");
            if(index==0){machine=backing;}
            int physical=((Number)slotType.getMethod("getSlotIndex").invoke(slot)).intValue();
            int expectedIndex=personal?(index-count<27?index-count+9:index-count-27):index;
            if(backing!=(personal?inventory:machine)||physical!=expectedIndex||number(slot,"slotNumber","field_75222_d")!=index){throw new IllegalStateException("窗口槽不是预期物理库存槽");}
            result.add(new Slot(slot,backing,physical,number(slot,"xDisplayPosition","field_75223_e"),number(slot,"yDisplayPosition","field_75221_f"),personal));
        }
        String machineName=request.kind==ConfigurationRead.Kind.FURNACE?"net.minecraft.tileentity.TileEntityFurnace":"net.minecraft.inventory.InventoryBasic";
        if(machine==null||machine.getClass()!=Class.forName(machineName)){throw new IllegalStateException("机器库存不是精确原生窗口库存");}
        return Collections.unmodifiableList(result);
    }
    static boolean containsCatalystSlot(List<Slot> slots,int machineSlotCount,Endpoint station){
        return machineSlotCount==station.inventorySlots
                &&slots.stream().anyMatch(slot->!slot.player&&slot.physical==station.slot);
    }
    private GenericNativeConfigurationSlots.Snapshot genericGeometry(Object gui,Object candidate)throws Exception {
        Class<?>[] coordinates={int.class,int.class,int.class};
        if(!Boolean.TRUE.equals(ConfigurationClient.NativeUi.method(world.getClass(),coordinates,"blockExists","func_72899_e")
                .invoke(world,request.x,request.y,request.z))){
            throw new IllegalStateException("通用机器所在区块已卸载");
        }
        Object tile=ConfigurationClient.NativeUi.method(world.getClass(),coordinates,"getTileEntity","func_147438_o")
                .invoke(world,request.x,request.y,request.z);
        if(genericPhysicalTile!=null&&genericPhysicalTile!=tile){throw new IllegalStateException("原生配置期间世界机器已被替换");}
        Object displayed=NativeFurnaceDisplayInventory.resolve(gui,candidate,tile);
        if(displayed==tile){displayed=vanillaDisplayInventory(gui,candidate,tile);}
        GenericNativeConfigurationSlots.Snapshot result=GenericNativeConfigurationSlots.capture(candidate,field(player,"inventory","field_71071_by"),displayed);
        genericPhysicalTile=tile;return result;
    }
    /** 原版网络开窗只传库存种类和槽数；客户画面持有同形状的显示库存。绑定许可仍使用服务端逐格签发的窗口映射。 */
    static Object vanillaDisplayInventory(Object gui,Object container,Object tile)throws ReflectiveOperationException {
        String name=gui.getClass().getName(),kind;int count;
        switch(name){
            case "net.minecraft.client.gui.inventory.GuiHopper":kind="Hopper";count=5;break;
            case "net.minecraft.client.gui.inventory.GuiDispenser":kind="Dispenser";count=9;break;
            case "net.minecraft.client.gui.inventory.GuiBrewingStand":kind="BrewingStand";count=4;break;
            default:return tile;
        }
        String entity="net.minecraft.tileentity.TileEntity"+kind;
        boolean dropper="Dispenser".equals(kind)&&tile!=null&&"net.minecraft.tileentity.TileEntityDropper".equals(tile.getClass().getName());
        if(tile==null||!dropper&&!entity.equals(tile.getClass().getName())
                ||!("net.minecraft.inventory.Container"+kind).equals(container.getClass().getName())
                ||field(gui,"inventorySlots","field_147002_h")!=container){
            throw new IllegalStateException("原版显示窗口与所选机器不符");
        }
        Object raw=field(container,"inventorySlots","field_75151_b");
        if(!(raw instanceof List<?>)||((List<?>)raw).size()!=count+36){throw new IllegalStateException("原版显示槽数与机器不符");}
        Object display=field(((List<?>)raw).get(0),"inventory","field_75224_c");
        if(display==null||!entity.equals(display.getClass().getName())&&!"net.minecraft.inventory.InventoryBasic".equals(display.getClass().getName())){
            throw new IllegalStateException("原版机器显示库存类型不符");
        }
        return display;
    }
    private boolean nativeBindingFocus()throws ReflectiveOperationException {
        // 直接接收字符的 MUI2 文本框持有焦点时，按键仍属于原生编辑器。
        if(screen==null||!"com.cleanroommc.modularui.screen.GuiContainerWrapper".equals(screen.getClass().getName())){return true;}
        Object mui=screen.getClass().getMethod("getScreen").invoke(screen);
        Object ctx=mui.getClass().getMethod("getContext").invoke(mui);
        Object focus=ctx.getClass().getMethod("getFocusedWidget").invoke(ctx);
        return focus==null||focus.getClass().getMethod("getElement").invoke(focus)==null;
    }
    Object hoveredTank()throws ReflectiveOperationException {
        return physicalTank!=null&&NativeFluidSlot.hovered(screen)==physicalTank?physicalTank:null;
    }
    boolean isPhysicalTank(Object tank){return tank!=null&&tank==physicalTank;}
    java.awt.Rectangle fluidSelectionBounds()throws ReflectiveOperationException {
        return NativeFluidSlot.selectionBounds(screen,keyboardPanel,physicalTank);
    }
    Object hoveredSlot()throws ReflectiveOperationException {
        return managerType.getMethod("getSlotMouseOver",guiType).invoke(null,screen);
    }
    Object machineSlotAt(int x,int y)throws ReflectiveOperationException {
        if(Boolean.TRUE.equals(objectUnderMouse.invoke(manager,x,y))){return null;}
        if(keyboardPanel==null){return machineSlot(slots,slotAt.invoke(screen,x,y));}
        // MUI2 顶层透明面板会遮挡原生悬停查询，使用已校验且与标绿一致的实体槽几何。
        Slot hit=SerialNativeSlotPicker.hit(slots,x-left,y-top);
        return hit==null?null:hit.nativeSlot;
    }
    boolean ready() throws Exception {
        if(request==null||closing||screen==null){return false;}
        if(!valid(manager)){throw new IllegalStateException("原生窗口身份未通过："+scopeDiagnostic());}
        return validateTicket(false);
    }
    /** 失败证据只含既有身份门和几何，不读取库存、机器状态或放松输入屏障。 */
    private String scopeDiagnostic()throws Exception {
        return "screen="+(screen!=null&&ui.screen()==screen)
                +", manager="+(screen!=null&&managerField.get(screen)==manager)+", owner="+owner.current()
                +", topology="+sameTopology()+", container="+(player!=null&&field(player,"openContainer","field_71070_bA")==container)
                +", window="+(container==null?-1:number(container,"windowId","field_75152_c"))+", confirmed="+windowId
                +", slots="+slots.size()+", gui="+(screen==null?"none":screen.getClass().getName())
                +", left="+left+"/"+(screen==null?-1:number(screen,"guiLeft","field_147003_i"))
                +", top="+top+"/"+(screen==null?-1:number(screen,"guiTop","field_147009_r"));
    }
    boolean drawable()throws Exception {
        return validScope(manager)&&validateTicket(false);
    }
    private boolean validateTicket(boolean required)throws ReflectiveOperationException {
        NativeConfigurationWindow.Ticket value=owner.ticket();
        if(value==null){if(required){throw new IllegalStateException("服务端原生窗口尚未确认");}return false;}
        if((value.state==NativeConfigurationWindow.State.WAITING||value.state==NativeConfigurationWindow.State.INTERACTING)&&!required){return false;}
        requireTicketSlot(value,catalystEndpoint);
        if(!ticketReady(value,request,generation,slots,genericSlots==null?-1:genericSlots.machineSlotCount,System.nanoTime())){return false;}
        // handleOpenWindow在displayGuiScreen返回后才写windowId；load中的0不授任何编辑许可。
        if(!windowIdentity.confirm(number(container,"windowId","field_75152_c"),value.windowId)){return false;}
        windowId=value.windowId;
        return true;
    }
    static void requireTicketSlot(NativeConfigurationWindow.Ticket ticket,Endpoint station){
        if(ticket.catalystSlot!=(station==null?-1:station.slot)){
            throw new IllegalStateException("双端催化剂物理槽或窗口用途不一致");
        }
    }
    static boolean ticketReady(NativeConfigurationWindow.Ticket value,ConfigurationRead.Request request,long generation,
            List<Slot> slots,int machineSlotCount,long now) {
        if(value.state!=NativeConfigurationWindow.State.OPEN||!value.request.id.equals(request.id)||value.generation!=generation
                ||value.kind!=request.kind||value.slots.size()!=slots.size()
                ||request.kind==ConfigurationRead.Kind.INVENTORY&&machineSlotCount!=value.machineSlotCount) {
            throw new IllegalStateException("双端窗口ACK、配置代次或槽范围不符："+value.error);
        }
        for(int i=0;i<slots.size();i++){
            Slot local=slots.get(i);NativeConfigurationWindow.SlotMapping server=value.slots.get(i);
            if(server.windowSlot!=i||server.physicalSlot!=local.physical||server.playerInventory!=local.player){throw new IllegalStateException("双端完整物理槽对应不同");}
        }
        // 旧观察不能授编辑许可，但服务端停顿并不证明窗口失效；保留隔离并等同请求刷新。
        return now-value.validatedNanos<=2000000000L;
    }
    @Override public boolean valid(Object candidate) throws Exception {
        if(!validScope(candidate)){return false;}
        return left==number(screen,"guiLeft","field_147003_i")&&top==number(screen,"guiTop","field_147009_r")
                &&width==ui.width(screen)&&height==ui.height(screen)&&sameSlots(slots,geometry(false),false);
    }
    static boolean sameSlots(List<Slot> previous,List<Slot> current,boolean resized){
        if(previous.size()!=current.size()){return false;}
        for(int i=0;i<previous.size();i++){
            Slot a=previous.get(i),b=current.get(i);
            if(a.nativeSlot!=b.nativeSlot||a.inventory!=b.inventory||a.physical!=b.physical||a.player!=b.player
                    ||!resized&&(a.x!=b.x||a.y!=b.y)){return false;}
        }
        return true;
    }
    private boolean validScope(Object candidate)throws Exception {
        requireThread();
        if(request==null||closing||manager!=candidate||screen==null||ui.screen()!=screen||managerField.get(screen)!=manager
                ||(modular(request.kind)||owner.collectionPicker())&&(preInput==null||!preInput.active())
                ||keyboardPanel!=null&&!keyboardPanel.active()
                ||!owner.current()||!sameTopology()||field(ui.minecraft,"thePlayer","field_71439_g")!=player
                ||field(ui.minecraft,"theWorld","field_71441_e")!=world||field(player,"openContainer","field_71070_bA")!=container
                ||!windowIdentity.matches(number(container,"windowId","field_75152_c"))||!directSlotInput()&&!cursorEmpty()){return false;}
        if(!directSlotInput()){requireNoDrag(screen);}
        return true;
    }
    @Override public void mouse() throws Exception {
        requirePreDispatch();
        if(catalystEndpoint!=null){return;}
        mouseEvents++;if(!validateTicket(false)){return;}
        Class<?> mouse=Class.forName("org.lwjglx.input.Mouse");
        int x=((Number)mouse.getMethod("getEventX").invoke(null)).intValue()*ui.width(screen)/ui.displayWidth.getInt(ui.minecraft);
        int y=ui.height(screen)-((Number)mouse.getMethod("getEventY").invoke(null)).intValue()*ui.height(screen)/ui.displayHeight.getInt(ui.minecraft)-1;
        int button=((Number)mouse.getMethod("getEventButton").invoke(null)).intValue(),wheel=((Number)mouse.getMethod("getEventDWheel").invoke(null)).intValue();
        boolean down=(Boolean)mouse.getMethod("getEventButtonState").invoke(null);
        Class<?> facade=Class.forName("org.lwjgl.input.Mouse");
        raw(java.util.Arrays.asList("mouse",x,y,button,down,wheel,facade.getMethod("getEventButton").invoke(null),facade.getMethod("getEventButtonState").invoke(null)));
        owner.mouse(x,y,button,down,wheel);
    }
    @Override public void keyboard() throws Exception {
        requirePreDispatch();
        if(catalystEndpoint!=null){return;}
        keyboardEvents++;Class<?> keys=Class.forName("org.lwjglx.input.Keyboard");
        int key=((Number)keys.getMethod("getEventKey").invoke(null)).intValue();
        boolean down=(Boolean)keys.getMethod("getEventKeyState").invoke(null);
        Class<?> facade=Class.forName("org.lwjgl.input.Keyboard");
        raw(java.util.Arrays.asList("key",key,down,facade.getMethod("getEventKey").invoke(null),facade.getMethod("getEventKeyState").invoke(null)));
        if(ui.fullscreenKey(key,down)){return;}
        if(owner.collectionPicker()){
            if(!down||Boolean.TRUE.equals(ui.repeatEvent.invoke(null))||!cursorEmpty()||!noDrag(screen)||!ready()){return;}
            if(key!=1&&(!ui.slotKeyMatches(key)||!nativeBindingFocus()
                    ||keyboardPanel!=null&&keyboardPanel.uncoveredMain(screen)==null)){return;}
            owner.keyboard(key,'\0',true);return;
        }
        if(key==1&&down){owner.keyboard(key,'\0',true);return;}
        if(owner.multiInput()&&(!down||Boolean.TRUE.equals(ui.repeatEvent.invoke(null))||!cursorEmpty()||!noDrag(screen)||!ready())){return;}
        if(validateTicket(false)){owner.keyboard(key,(Character)keys.getMethod("getEventCharacter").invoke(null),down);}
    }
    @Override public void failed(Throwable error) {
        closing=true;
        try { owner.failed(error.getClass().getSimpleName()+": "+String.valueOf(error.getMessage())); }
        finally {
            if(catalystEndpoint==null){
                try{closeNative();}catch(Exception|LinkageError ignored){/* 外层继续保留租约等待正常关闭确认。 */}
            }
        }
    }
    void closeNative() throws Exception {
        requireThread();closing=true;
        if(catalystEndpoint!=null){return;}
        // 当前raw循环可能已有释放/移动事件；迟到子类无binding仍吞，不能把正常保存改成scope故障。
        NativeContainerConfigurationBridge.detach(manager);
        Object current=ui.screen();
        if(player!=null&&current!=null&&(current==screen||current==loadingScreen)){
            // 不能在首次同步load中关0号窗口；原生包随后会给当前openContainer写ID。
            // 保持隔离GUI，交给正常包返回后的客户端tick或服务端关闭握手处理。
            if(container!=null&&number(container,"windowId","field_75152_c")==0){return;}
            try { ConfigurationClient.NativeUi.method(player.getClass(),new Class<?>[0],"closeScreen","func_71053_j").invoke(player); }
            finally {
                // 正规关闭若被第三方异常打断，先从当前界面移走；服务端关闭ACK仍由外层等待，租约不释放。
                if(ui.screen()==current){ui.display(null);}
            }
        }
    }
    boolean owns(Object gui){return request!=null&&gui!=null&&gui==screen;}
    Object screen(){return screen;}
    boolean clientClosed() throws ReflectiveOperationException {
        Object currentPlayer=field(ui.minecraft,"thePlayer","field_71439_g");
        if(currentPlayer!=player){return true;}
        Object base=field(player,"inventoryContainer","field_71069_bz");
        Object current=ui.screen();
        boolean screenClosed=closedScreen(current,screen)||catalystOverlay!=null&&screen==null&&current==catalystOverlay;
        return base!=null&&screenClosed&&field(player,"openContainer","field_71070_bA")==base&&cursorEmpty();
    }
    static boolean closedScreen(Object current,Object owned){return owned==null?current==null:current!=owned;}
    List<Slot> slots(){return slots;}
    int left(){return left;} int top(){return top;}
    int inventoryWidth()throws ReflectiveOperationException{return number(screen,"xSize","field_146999_f");}
    java.util.Map<String,Object> observations()throws ReflectiveOperationException {
        java.util.Map<String,Object> data=new java.util.LinkedHashMap<String,Object>();
        data.put("guiClass",screen==null?null:screen.getClass().getName());data.put("managerClass",manager==null?null:manager.getClass().getName());
        data.put("ownedManager",screen!=null&&managerField.get(screen)==manager);data.put("clientWindowId",container==null?null:windowId);
        data.put("cursorEmpty",player!=null&&cursorEmpty());data.put("left",left);data.put("top",top);
        List<Object> mapping=new ArrayList<Object>();for(int i=0;i<slots.size();i++){Slot slot=slots.get(i);mapping.add(java.util.Arrays.asList(i,slot.physical,slot.player,slot.x,slot.y));}
        data.put("slots",mapping);List<String> classes=new ArrayList<String>();if(topology!=null){for(Object callback:topology){classes.add(callback==handler?"SELF":callback.getClass().getName());}}
        data.put("loadHandlers",classes);data.put("rawEvents",new ArrayList<Object>(rawEvents));
        data.put("inputTypes",Collections.unmodifiableMap(inputTypes));
        data.put("preActive",preInput!=null&&preInput.active());
        data.put("geometryPending",false);
        data.put("preMouseEvents",preInput==null?0:preInput.mouseEvents);data.put("preKeyboardEvents",preInput==null?0:preInput.keyboardEvents);
        return Collections.unmodifiableMap(data);
    }
    private boolean cursorEmpty() throws ReflectiveOperationException {
        Object inventory=field(player,"inventory","field_71071_by");return ConfigurationClient.NativeUi.method(inventory.getClass(),new Class<?>[0],"getItemStack","func_70445_o").invoke(inventory)==null;
    }
    private static void requireNoDrag(Object gui) throws ReflectiveOperationException {
        if(!noDrag(gui)){throw new IllegalStateException("原生GUI仍有拖拽或返回栈");}
    }
    private static boolean noDrag(Object gui)throws ReflectiveOperationException {
        Object selected=field(gui,"dragSplittingSlots","field_147008_s");
        return !Boolean.TRUE.equals(field(gui,"dragSplitting","field_147007_t"))&&selected instanceof java.util.Set<?>
                &&((java.util.Set<?>)selected).isEmpty()&&field(gui,"draggedStack","field_147012_x")==null
                &&field(gui,"returningStack","field_146991_C")==null;
    }
    private boolean sameTopology()throws ReflectiveOperationException {if(topology==null||managerType.getField("objectHandlers").get(null)!=handlers||!registry.valid()||handlers.size()!=topology.size()){return false;}for(int i=0;i<topology.size();i++){if(handlers.get(i)!=topology.get(i)){return false;}}return true;}
    private void requireThread(){if(Thread.currentThread()!=thread){throw new IllegalStateException("原生窗口只允许客户端owner线程");}}
    private void requirePreDispatch(){
        requirePreDispatch(request==null?null:request.kind,preDispatch);
    }
    static void requirePreDispatch(ConfigurationRead.Kind kind,boolean preDispatch){
        if(modular(kind)&&!preDispatch){
            throw new IllegalStateException("GT原始输入绕过Pre，拒绝解码并关闭配置");
        }
    }
    private static boolean modular(ConfigurationRead.Kind kind){
        return kind==ConfigurationRead.Kind.GT_STEAM_FURNACE||kind==ConfigurationRead.Kind.INVENTORY;
    }
    private void raw(Object event){if(rawEvents.size()==16){rawEvents.remove(0);}rawEvents.add(event);}
    /** NEI原树只建立客户端空占位；服务端仍须另外认证真正默认Container。 */
    static boolean openingContainer(Object open,Object base,Object tree,Class<?> empty){
        return open!=null&&(open==base||tree!=null&&open==tree&&empty!=null&&open.getClass()==empty);
    }
    static final class WindowIdentity {
        private int confirmed;
        boolean matches(int current){return confirmed==0?current>=0&&current<=100:current==confirmed;}
        boolean confirm(int current,int server){
            if(server<1||server>100||current<0||current>100||confirmed!=0&&confirmed!=server){throw new IllegalStateException("原生窗口号不属于当前双端会话");}
            if(current==0&&confirmed==0){return false;}
            if(current!=server){throw new IllegalStateException("客户端窗口号与服务端不同");}
            confirmed=server;return true;
        }
    }
    static Object field(Object owner,String... names) throws ReflectiveOperationException {return ConfigurationClient.NativeUi.field(owner.getClass(),names).get(owner);}
    static int number(Object owner,String... names) throws ReflectiveOperationException {return ((Number)field(owner,names)).intValue();}
    @Override public void close() throws ReflectiveOperationException {
        requireThread();
        if(catalystEndpoint!=null&&!clientClosed()){
            throw new IllegalStateException("催化剂窗口仍在使用，保留输入隔离");
        }
        try {
            if(keyboardPanel!=null){keyboardPanel.close();}
        }finally{
            keyboardPanel=null;
            if(preInput!=null){preInput.close();preInput=null;}
            if(screen!=null&&managerField.get(screen)==manager){managerField.set(screen,original);}
            NativeContainerConfigurationBridge.detach(manager);
            registry.removeOwned(handler);
            request=null;catalystEndpoint=null;catalystOverlay=null;screen=null;loadingScreen=null;container=null;original=null;manager=null;player=null;world=null;slots=Collections.emptyList();topology=null;closing=false;gtSlots=null;genericSlots=null;genericPhysicalTile=null;physicalTank=null;preDispatch=false;
            slotClick.reset();claimedMouse=null;claimedMouseError=null;
        }
    }
}
