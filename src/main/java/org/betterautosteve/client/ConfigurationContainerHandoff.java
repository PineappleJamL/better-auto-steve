package org.betterautosteve.client;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.Map;

/** 一次用户入口的窗口交接。只调用原生关闭，不读取库存、不启动任务、不重发未知关闭。 */
public final class ConfigurationContainerHandoff {
    static final String MODULAR_SCREEN="com.gtnewhorizons.modularui.common.internal.wrapper.ModularGui";
    static final String MODULAR_CONTAINER="com.gtnewhorizons.modularui.common.internal.wrapper.ModularUIContainer";
    private static final String MUI2_SCREEN="com.cleanroommc.modularui.screen.GuiContainerWrapper";
    static final String MUI2_CONTAINER="com.cleanroommc.modularui.screen.ModularContainer";
    static final class ModularOrigin {
        final String type;
        final int windowId,networkId;
        ModularOrigin(String type,int windowId){
            this(type,windowId,-1);
        }
        ModularOrigin(String type,int windowId,int networkId){
            if(type==null||type.isEmpty()||windowId<1||windowId>100){
                throw new IllegalArgumentException("原容器类型或窗口编号无效");
            }
            if(MUI2_CONTAINER.equals(type)?networkId<0:networkId!=-1){throw new IllegalArgumentException("原机器同步编号无效");}
            this.type=type;this.windowId=windowId;this.networkId=networkId;
        }
        boolean matches(String containerType,int id){return type.equals(containerType)&&windowId==id;}
        boolean matches(ModularOrigin origin){return origin!=null&&matches(origin.type,origin.windowId)&&networkId==origin.networkId;}
    }
    interface Access {
        default boolean treeEntry(){return false;}
        default boolean sameWindowGeneration()throws ReflectiveOperationException {return true;}
        default void detachTaskParent(Object tree)throws ReflectiveOperationException { }
        Snapshot snapshot(Object originalScreen)throws ReflectiveOperationException;
        void close(Object expectedPlayer)throws ReflectiveOperationException;
        default void closeRemote(Object player,ModularOrigin origin)throws ReflectiveOperationException {
            throw new IllegalStateException("远程原生窗口关闭接口未就绪");
        }
        void refreshContainer()throws ReflectiveOperationException;
        default void closeLocal(Object expectedPlayer)throws ReflectiveOperationException {
            throw new IllegalStateException("原生客户端关闭入口未认证");
        }
        default Snapshot recipeView(Object page)throws ReflectiveOperationException {
            throw new IllegalStateException("原生配方详情容器未认证");
        }
        default boolean treeDetail(Object page,Object tree)throws ReflectiveOperationException{return false;}
        default ModularOrigin modularOrigin(Object originalScreen)throws ReflectiveOperationException{return null;}
    }
    static final class Snapshot {
        final Object screen,player,world,playerWorld,defaults,open,treeContainer;
        final int dimension,windowId;
        final boolean treeScreen,exactEmpty,defaultValid,cursorEmpty,cleanOpen,cleanDefault,cleanGui;
        Snapshot(Object screen,Object player,Object world,Object playerWorld,Object defaults,Object open,Object treeContainer,
                int dimension,int windowId,boolean treeScreen,boolean exactEmpty,boolean defaultValid,boolean cursorEmpty,boolean cleanOpen,boolean cleanDefault,boolean cleanGui){
            this.screen=screen;this.player=player;this.world=world;this.playerWorld=playerWorld;this.defaults=defaults;this.open=open;this.treeContainer=treeContainer;
            this.dimension=dimension;this.windowId=windowId;this.treeScreen=treeScreen;this.exactEmpty=exactEmpty;this.defaultValid=defaultValid;
            this.cursorEmpty=cursorEmpty;this.cleanOpen=cleanOpen;this.cleanDefault=cleanDefault;this.cleanGui=cleanGui;
        }
    }
    public static final class Ticket {
        private final ConfigurationContainerHandoff owner;
        private final Object originalScreen;
        private final Snapshot before;
        private boolean revoked;
        private Ticket(ConfigurationContainerHandoff owner,Object originalScreen,Snapshot before){this.owner=owner;this.originalScreen=originalScreen;this.before=before;}
    }
    private final Access access;
    private final Thread owner=Thread.currentThread();
    private boolean attempted;
    private Ticket current;
    private Snapshot initial;
    private ModularOrigin initialOrigin;
    Object placeholder(){
        if(initial==null||initial.treeContainer==null){throw new IllegalStateException("原树窗口未核实");}
        return initial.treeContainer;
    }
    private Snapshot recipeStart;
    private Ticket returnedTree;
    /** 每次用户明确点击创建一个实例。等待ACK期间只能valid，不能再次close。 */
    public ConfigurationContainerHandoff(Object minecraft)throws ReflectiveOperationException {this(new ReflectiveAccess(minecraft,null));}
    static ConfigurationContainerHandoff forEntry(Object minecraft,TreeWindowTransactions transactions)throws ReflectiveOperationException {
        return new ConfigurationContainerHandoff(new ReflectiveAccess(minecraft,java.util.Objects.requireNonNull(transactions)));
    }
    void detachTaskParent(Object tree)throws ReflectiveOperationException {
        thread();
        if(access.treeEntry()&&initial!=null&&initial.screen==tree){access.detachTaskParent(tree);}
    }
    ConfigurationContainerHandoff(Access access){if(access==null){throw new IllegalArgumentException("缺少窗口交接接口");}this.access=access;}

    void beginTreeReturn(Object tree)throws ReflectiveOperationException {
        thread();Snapshot before=access.snapshot(tree);
        if(tree==null||returnedTree!=null||attempted||!base(before)||before.screen!=null||before.windowId!=0
                ||before.open!=before.defaults&&(!before.exactEmpty||before.open!=before.treeContainer)){
            throw new IllegalStateException("当前窗口或容器已变化，未重新打开合成树");
        }
        returnedTree=new Ticket(this,tree,before);
    }
    /** 原生 NEI 回世界只切换画面。仅在此树的本地占位仍残留时归还一次。 */
    boolean finishTreeReturn(Object visible)throws ReflectiveOperationException {
        thread();Ticket ticket=returnedTree;
        if(ticket==null){return true;}
        if(visible==ticket.originalScreen||visible!=null&&access.treeDetail(visible,ticket.originalScreen)){return false;}
        returnedTree=null;
        if(visible!=null){return true;}
        Snapshot now=access.snapshot(ticket.originalScreen);
        if(!sameContext(ticket.before,now)||!base(now)||now.screen!=null||now.open==now.defaults
                ||!now.exactEmpty||now.open!=now.treeContainer||now.windowId!=0){return true;}
        access.closeLocal(now.player);
        Snapshot after=access.snapshot(ticket.originalScreen);
        if(!sameContext(ticket.before,after)||!base(after)||after.screen!=null||after.open!=after.defaults||after.windowId!=0){
            throw new IllegalStateException("退出合成树后默认容器未恢复");
        }
        // NEI 的返回键按当时的占位槽数请求同步。归还成功后才按实际默认容器请求一次。
        access.refreshContainer();
        return true;
    }
    void beginRecipeView(Object graph)throws ReflectiveOperationException {
        thread();Snapshot before=access.recipeView(null);
        if(graph==null||recipeStart!=null||!base(before)||before.screen!=graph||before.open!=before.defaults||before.windowId!=0){
            throw new IllegalStateException("原生配方查看需要当前配置页及默认容器");
        }
        recipeStart=before;
    }

    void finishRecipeView(Object page)throws ReflectiveOperationException {
        thread();Snapshot start=recipeStart;recipeStart=null;
        if(start==null||page==null){throw new IllegalStateException("缺少本次原生配方查看会话");}
        Snapshot before=access.recipeView(page);
        if(!samePlayerContext(start,before)||!base(before)||before.screen!=page&&before.screen!=start.screen
                ||before.windowId!=0||before.open!=before.defaults&&(!before.exactEmpty||before.open!=before.treeContainer)){
            throw new IllegalStateException("原生配方页的容器、光标或玩家已变更");
        }
        if(before.open==before.defaults){return;}
        // 只归还本次原生详情页的本地占位容器；服务端从未打开该占位。
        access.closeLocal(before.player);
        Snapshot after=access.recipeView(page);
        if(!samePlayerContext(start,after)||!base(after)||after.screen!=null||after.open!=after.defaults||after.windowId!=0){
            throw new IllegalStateException("原生配方页的默认容器未恢复");
        }
    }
    public Ticket close(Object originalScreen)throws ReflectiveOperationException {
        return close(originalScreen,null);
    }
    ModularOrigin modularOrigin(Object screen)throws ReflectiveOperationException {
        thread();
        ModularOrigin origin=access.modularOrigin(screen);
        if(origin!=null||access.treeEntry()){
            Snapshot now=access.snapshot(screen);preflight(now,screen);
            if(initial==null){initial=now;initialOrigin=origin;}
            else if(!sameContext(initial,now)||now.open!=initial.open||now.screen!=initial.screen
                    ||(initialOrigin==null?origin!=null:!initialOrigin.matches(origin))){
                throw new IllegalStateException("原容器确认期间玩家或界面已变化");
            }
        }
        return origin;
    }
    Ticket close(Object originalScreen,ModularOrigin serverClosedWindow)throws ReflectiveOperationException {
        return close(originalScreen,serverClosedWindow,false);
    }
    Ticket closeEntry(Object screen,Map<String,Object> permit,boolean remote)throws ReflectiveOperationException {
        if(initial==null||initial.screen!=screen||!access.treeEntry()){throw new IllegalStateException("缺少本树的窗口确认");}
        return close(screen,closedModularWindow(permit),remote);
    }
    private Ticket close(Object originalScreen,ModularOrigin serverClosedWindow,boolean remote)throws ReflectiveOperationException {
        thread();if(attempted){throw new IllegalStateException("本次窗口关闭已尝试；不重复发送，请核对当前界面");}
        if(originalScreen==null){throw new IllegalArgumentException("缺少当前合成树");}
        Snapshot before=access.snapshot(originalScreen);preflight(before,originalScreen);
        Snapshot confirmed=access.snapshot(originalScreen);preflight(confirmed,originalScreen);
        if(!sameContext(before,confirmed)||before.open!=confirmed.open){throw new IllegalStateException("关闭前玩家、世界或窗口已变化；未关闭窗口");}
        ModularOrigin local=modularOrigin(originalScreen);
        if(remote?serverClosedWindow!=null:serverClosedWindow==null?local!=null:!serverClosedWindow.matches(local)){
            throw new IllegalStateException("原机器窗口与服务端关闭确认不符；未再次关闭");
        }
        current=new Ticket(this,originalScreen,before);attempted=true;
        try{
            // 启动票据要求服务端已在默认容器。禁止再用 NEI 占位窗口号发关闭包。
            if(remote){access.closeRemote(before.player,local);}
            else if(serverClosedWindow!=null||access.treeEntry()){access.closeLocal(before.player);}
            else{access.close(before.player);}
            if(!valid(current)){throw new IllegalStateException("原生窗口关闭尚未确认；不重复关闭，未开始任务");}
            return current;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError failure){current.revoked=true;throw failure;}
    }
    static ModularOrigin closedModularWindow(Map<String,Object> permit){
        Object value=permit.get("closedModularWindow");
        Object type=permit.get("closedModularType");
        Object networkId=permit.get("closedModularNetwork");
        if(value==null&&type==null&&networkId==null){return null;}
        if(!(value instanceof Integer)||!(type instanceof String)||!(networkId instanceof Integer)){
            throw new IllegalStateException("服务端机器窗口回执不完整");
        }
        return new ModularOrigin((String)type,(Integer)value,(Integer)networkId);
    }
    /** 这里只核客户端交接，调用方仍须等待服务端默认容器ACK。撤销后不会因状态改回而复活。 */
    public boolean valid(Ticket ticket)throws ReflectiveOperationException {
        thread();if(ticket==null||ticket!=current||ticket.owner!=this||ticket.revoked){return false;}
        try{
            Snapshot now=access.snapshot(ticket.originalScreen);
            boolean valid=access.sameWindowGeneration()&&sameContext(ticket.before,now)&&base(now)&&now.screen==null&&now.open==now.defaults&&now.windowId==0;
            if(!valid){ticket.revoked=true;}return valid;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError failure){ticket.revoked=true;throw failure;}
    }
    private static boolean sameContext(Snapshot before,Snapshot now){
        return samePlayerContext(before,now)&&before.treeContainer==now.treeContainer;
    }
    private static boolean samePlayerContext(Snapshot before,Snapshot now){
        return before.player==now.player&&before.world==now.world&&before.playerWorld==now.playerWorld
                &&before.defaults==now.defaults&&before.dimension==now.dimension;
    }
    private static boolean base(Snapshot value){
        return value!=null&&value.player!=null&&value.world!=null&&value.playerWorld==value.world&&value.defaults!=null
                &&value.defaultValid&&value.treeScreen&&value.cursorEmpty&&value.cleanOpen&&value.cleanDefault&&value.cleanGui;
    }
    private static void preflight(Snapshot value,Object screen){
        if(!base(value)||value.screen!=screen){throw new IllegalStateException("请先放回光标物品、结束拖拽，并保持当前合成树和玩家世界；未关闭窗口");}
        if(value.windowId!=0||value.open!=value.defaults&&!(value.exactEmpty&&value.open==value.treeContainer)){
            throw new IllegalStateException("当前窗口不是本树自有EmptyContainer或玩家默认窗口；未关闭外来窗口");
        }
    }
    private void thread(){if(Thread.currentThread()!=owner){throw new IllegalStateException("窗口交接只能在创建它的客户端线程执行");}}
    /** MUI2 同步编号独立于原版窗口编号。只读取注册表，关闭与注销交给原生网络端。 */
    static final class Mui2Window {
        private final Object container,network,sync;
        private final Map<?,?> active,inverse;
        final int networkId;
        private final boolean client;
        private Mui2Window(Object container,Object network,Object sync,Map<?,?> active,Map<?,?> inverse,int networkId,boolean client){
            this.container=container;this.network=network;this.sync=sync;this.active=active;this.inverse=inverse;
            this.networkId=networkId;this.client=client;
        }
        static Mui2Window capture(Object container,Object player,boolean client)throws ReflectiveOperationException {
            Object sync=ReflectiveAccess.call(container,"getSyncManager");
            if(ReflectiveAccess.call(container,"getPlayer")!=player||!Boolean.valueOf(client).equals(ReflectiveAccess.call(container,"isClient"))
                    ||!Boolean.FALSE.equals(ReflectiveAccess.call(container,"isClientOnly"))||sync==null
                    ||ReflectiveAccess.call(sync,"getPlayer")!=player||ReflectiveAccess.call(sync,"getContainer")!=container
                    ||!Boolean.valueOf(client).equals(ReflectiveAccess.call(sync,"isClient"))
                    ||!Boolean.FALSE.equals(ReflectiveAccess.call(sync,"isDisposed"))
                    ||(!Boolean.TRUE.equals(ReflectiveAccess.call(sync,"isOpen"))&&!Boolean.TRUE.equals(ReflectiveAccess.call(sync,"isClosed")))){
                throw new IllegalStateException("原 MUI2 窗口的玩家或同步上下文不匹配");
            }
            Class<?> playerType=Class.forName("net.minecraft.entity.player.EntityPlayer");
            Object network=Class.forName("com.cleanroommc.modularui.network.ModularNetwork").getMethod("get",boolean.class).invoke(null,client);
            if(!client){network=network.getClass().getMethod("get",playerType).invoke(network,player);}
            Map<?,?> active=(Map<?,?>)ReflectiveAccess.field(network,"activeScreens");
            Map<?,?> inverse=(Map<?,?>)ReflectiveAccess.field(network,"inverseActiveScreens");
            Object id=inverse.get(sync);
            if(!(id instanceof Integer)||active.get(id)!=sync||!Boolean.valueOf(client).equals(ReflectiveAccess.call(network,"isClient"))){
                throw new IllegalStateException("原 MUI2 窗口的同步编号未确认");
            }
            // 切回游戏时 MUI2 会关闭客户端剩余会话，先确保这次交接只涉及当前机器。
            if(client&&(active.size()!=1||inverse.size()!=1)){throw new IllegalStateException("请先关闭其它机器窗口，再打开合成树配置");}
            return new Mui2Window(container,network,sync,active,inverse,(Integer)id,client);
        }
        boolean same(Mui2Window other){
            return container==other.container&&network==other.network&&sync==other.sync&&active==other.active
                    &&inverse==other.inverse&&networkId==other.networkId&&client==other.client;
        }
        void close(Object player)throws ReflectiveOperationException {close(player,false);}
        void close(Object player,boolean send)throws ReflectiveOperationException {
            if(!same(capture(container,player,client))){throw new IllegalStateException("原 MUI2 同步会话已变化");}
            Class<?> playerType=Class.forName("net.minecraft.entity.player.EntityPlayer");
            network.getClass().getMethod("closeContainer",int.class,boolean.class,playerType,boolean.class)
                    .invoke(network,networkId,true,player,send);
            if(active.containsKey(networkId)||inverse.containsKey(sync)||!Boolean.TRUE.equals(ReflectiveAccess.call(sync,"isDisposed"))
                    ||client&&(!active.isEmpty()||!inverse.isEmpty())){
                throw new IllegalStateException("原 MUI2 窗口关闭未确认；不会重试");
            }
        }
    }
    static Object idleInventory(Object player,Object source)throws ReflectiveOperationException {
        if(player==null){return null;}
        Object inventory=ReflectiveAccess.field(player,"inventoryContainer","field_71069_bz");
        if(inventory!=ReflectiveAccess.field(player,"openContainer","field_71070_bA")
                ||!Integer.valueOf(0).equals(ReflectiveAccess.field(inventory,"windowId","field_75152_c"))
                ||!ReflectiveAccess.clean(inventory)
                ||ReflectiveAccess.field(ReflectiveAccess.field(player,"inventory","field_71071_by"),"itemStack","field_70457_g")!=null
                ||Class.forName("net.minecraft.client.gui.inventory.GuiContainer").isInstance(source)
                &&!ReflectiveAccess.cleanGui(source)){return null;}
        return inventory;
    }
    static void beforeTree(Object minecraft,Object source,TreeWindowTransactions transactions)throws ReflectiveOperationException {
        Object player=ReflectiveAccess.field(minecraft,"thePlayer","field_71439_g");
        Object bag=ReflectiveAccess.field(player,"inventory","field_71071_by");
        if(ReflectiveAccess.field(bag,"itemStack","field_70457_g")!=null){
            throw new IllegalStateException("请先放回光标上的物品，再打开合成树");
        }
        Object open=ReflectiveAccess.field(player,"openContainer","field_71070_bA");
        if(!ReflectiveAccess.clean(open)||Class.forName("net.minecraft.client.gui.inventory.GuiContainer").isInstance(source)
                &&!ReflectiveAccess.cleanGui(source)){throw new IllegalStateException("请先结束原窗口拖放，再打开合成树");}
        checkEditor(source);
        ReflectiveAccess.checkClicks(transactions,open);
    }
    static void rememberTree(Object minecraft,Object tree,TreeWindowTransactions transactions)throws ReflectiveOperationException {
        Object player=ReflectiveAccess.field(minecraft,"thePlayer","field_71439_g");
        Object open=ReflectiveAccess.field(player,"openContainer","field_71070_bA");
        int id=((Number)ReflectiveAccess.field(open,"windowId","field_75152_c")).intValue();
        transactions.rememberTree(tree,id,ReflectiveAccess.checkClicks(transactions,open));
    }
    static void checkEditor(Object source)throws ReflectiveOperationException {
        if(source==null){return;}
        String reason="请先完成或取消原窗口编辑，再打开合成树";
        for(Class<?> type=source.getClass();type!=null&&type!=Object.class;type=type.getSuperclass()){
            String name=type.getName();
            if(name.equals("net.minecraft.client.gui.inventory.GuiEditSign")
                    ||name.equals("net.minecraft.client.gui.GuiCommandBlock")
                    ||name.equals("net.minecraft.client.gui.GuiScreenBook")
                    &&Boolean.TRUE.equals(ReflectiveAccess.field(source,"bookIsModified","field_146481_r"))){
                throw new IllegalStateException(reason);
            }
            // 只看界面直接声明的编辑状态和原生输入框，不遍历机器、世界或控件树。
            for(Field field:type.getDeclaredFields()){
                if(java.lang.reflect.Modifier.isStatic(field.getModifiers())){continue;}
                if(field.getType()==boolean.class&&(field.getName().equals("hasUnsavedChanges")||field.getName().equals("modified"))){
                    field.setAccessible(true);
                    if(field.getBoolean(source)){throw new IllegalStateException(reason);}
                }
                for(Class<?> widget=field.getType();widget!=null;widget=widget.getSuperclass()){
                    if(!widget.getName().equals("net.minecraft.client.gui.GuiTextField")){continue;}
                    field.setAccessible(true);Object input=field.get(source);
                    if(input!=null&&Boolean.TRUE.equals(RemoteWindow.read(input,"isFocused","func_146206_l"))){
                        throw new IllegalStateException(reason);
                    }
                    break;
                }
            }
        }
        Object cursor,focused;
        if(MODULAR_SCREEN.equals(source.getClass().getName())){
            cursor=ReflectiveAccess.call(ReflectiveAccess.call(source,"getContext"),"getCursor");
            focused=ReflectiveAccess.call(cursor,"getFocused");
        }else if(MUI2_SCREEN.equals(source.getClass().getName())){
            cursor=ReflectiveAccess.call(ReflectiveAccess.call(source,"getScreen"),"getContext");
            Object location=ReflectiveAccess.call(cursor,"getFocusedWidget");
            focused=location==null?null:ReflectiveAccess.call(location,"getElement");
        }else{return;}
        if(Boolean.TRUE.equals(ReflectiveAccess.call(cursor,"hasDraggable"))){throw new IllegalStateException(reason);}
        for(Class<?> type=focused==null?null:focused.getClass();type!=null;type=type.getSuperclass()){
            if(type.getName().equals("com.gtnewhorizons.modularui.common.widget.textfield.BaseTextFieldWidget")
                    ||type.getName().equals("com.cleanroommc.modularui.widgets.textfield.BaseTextFieldWidget")){
                throw new IllegalStateException(reason);
            }
        }
    }
    private static final class ReflectiveAccess implements Access {
        private final Object minecraft;
        private final Class<?> treeType,emptyType,clientPlayerType,worldType,defaultType;
        private Object modularSource,modularContainer,modularContext;
        private final boolean treeEntry;
        private final TreeWindowTransactions transactions;
        private long generation=-1;
        private final Object[] parents=new Object[8],parentContainers=new Object[8];
        private int parentCount=-1;
        private Mui2Window mui2Window;
        private boolean remoteClose;
        @Override public boolean treeEntry(){return treeEntry;}
        @Override public boolean sameWindowGeneration()throws ReflectiveOperationException {
            return !treeEntry||transactions.unchanged(generation)&&(!remoteClose||transactions==TreeWindowTransactions.current(minecraft));
        }
        @Override public void detachTaskParent(Object tree)throws ReflectiveOperationException {
            if(parentCount>0&&field(tree,"prevGui")==parents[0]){NeiTreeBridge.detachTaskParent(tree);}
        }
        ReflectiveAccess(Object minecraft,TreeWindowTransactions transactions)throws ReflectiveOperationException {
            this.transactions=transactions;this.treeEntry=transactions!=null;
            if(minecraft==null){throw new IllegalArgumentException("缺少Minecraft客户端");}this.minecraft=minecraft;
            treeType=Class.forName("codechicken.nei.bookmark.tree.GuiCraftingTree");emptyType=Class.forName("codechicken.nei.util.EmptyContainer");
            clientPlayerType=Class.forName("net.minecraft.client.entity.EntityClientPlayerMP");worldType=Class.forName("net.minecraft.client.multiplayer.WorldClient");
            defaultType=Class.forName("net.minecraft.inventory.ContainerPlayer");
        }
        @Override public Snapshot snapshot(Object originalScreen)throws ReflectiveOperationException {
            if(!treeType.isInstance(originalScreen)){throw new IllegalArgumentException("窗口交接只支持当前原生NEI合成树");}
            return capture(originalScreen);
        }
        @Override public Snapshot recipeView(Object page)throws ReflectiveOperationException {
            if(page!=null&&!recipePage(page)){
                throw new IllegalArgumentException("窗口交接只支持原生 NEI 配方和用途页");
            }
            return capture(page);
        }
        @Override public boolean treeDetail(Object page,Object tree)throws ReflectiveOperationException {
            return recipePage(page)&&field(page,"firstGuiGeneral")==tree;
        }
        @Override public void refreshContainer()throws ReflectiveOperationException {
            Class.forName("codechicken.nei.NEICPH").getMethod("sendRequestContainer").invoke(null);
        }
        private static boolean recipePage(Object page){
            String type=page.getClass().getName();
            return type.equals("codechicken.nei.recipe.GuiCraftingRecipe")||type.equals("codechicken.nei.recipe.GuiUsageRecipe");
        }
        private Snapshot capture(Object ownedScreen)throws ReflectiveOperationException {
            Object player=field(minecraft,"thePlayer","field_71439_g"),world=field(minecraft,"theWorld","field_71441_e");
            if(player==null||player.getClass()!=clientPlayerType||!worldType.isInstance(world)){throw new IllegalStateException("真实客户端玩家或世界尚未就绪");}
            Object defaults=field(player,"inventoryContainer","field_71069_bz"),open=field(player,"openContainer","field_71070_bA"),bag=field(player,"inventory","field_71071_by");
            Object owned=ownedScreen==null?null:field(ownedScreen,"inventorySlots","field_147002_h");
            return new Snapshot(field(minecraft,"currentScreen","field_71462_r"),player,world,field(player,"worldObj","field_70170_p"),defaults,open,owned,
                    ((Number)field(player,"dimension","field_71093_bK")).intValue(),open==null?-1:((Number)field(open,"windowId","field_75152_c")).intValue(),true,
                    open!=null&&open.getClass()==emptyType,defaults!=null&&defaults.getClass()==defaultType,
                    bag!=null&&field(bag,"itemStack","field_70457_g")==null,clean(open),clean(defaults),ownedScreen==null||cleanGui(ownedScreen));
        }
        @Override public void close(Object expectedPlayer)throws ReflectiveOperationException {
            close(expectedPlayer,"closeScreen","func_71053_j");
        }
        @Override public void closeRemote(Object expectedPlayer,ModularOrigin origin)throws ReflectiveOperationException {
            remoteClose=true;
            if(transactions!=TreeWindowTransactions.current(minecraft)){throw new IllegalStateException("联机连接已变化");}
            if(mui2Window!=null){
                transactions.checkModular(origin.windowId,generation);
                closeLocal(expectedPlayer,true);
                transactions.closed(origin.windowId);
                return;
            }else if(transactions.needsClose(origin==null?0:origin.windowId,generation)){
                // 原生 closeScreen 会发送当前 NEI 占位号 0。只为仍活跃的原窗口发送一次真实编号。
                Object handler=RemoteWindow.read(minecraft,"getNetHandler","func_147114_u");
                Object packet=Class.forName("net.minecraft.network.play.client.C0DPacketCloseWindow")
                        .getConstructor(int.class).newInstance(origin.windowId);
                ConfigurationClient.NativeUi.method(handler.getClass(),new Class<?>[]{Class.forName("net.minecraft.network.Packet")},
                        "addToSendQueue","func_147297_a").invoke(handler,packet);
            }
            closeLocal(expectedPlayer,false);
        }
        @Override public void closeLocal(Object expectedPlayer)throws ReflectiveOperationException {
            closeLocal(expectedPlayer,false);
            if(treeEntry&&parentCount>0&&parentContainers[parentCount-1]!=null){
                int id=((Number)field(parentContainers[parentCount-1],"windowId","field_75152_c")).intValue();
                transactions.serverClosed(id);
            }
        }
        private void closeLocal(Object expectedPlayer,boolean send)throws ReflectiveOperationException {
            if(mui2Window!=null){
                Object tree=field(minecraft,"currentScreen","field_71462_r");
                mui2Window.close(expectedPlayer,send);
                Object visible=field(minecraft,"currentScreen","field_71462_r");
                if(visible==null){return;}
                if(visible!=tree){throw new IllegalStateException("关闭时界面已切换；未关闭新界面");}
            }
            close(expectedPlayer,"closeScreenAndDropStack","func_92015_f");
        }
        private void close(Object expectedPlayer,String... names)throws ReflectiveOperationException {
            if(field(minecraft,"thePlayer","field_71439_g")!=expectedPlayer){throw new IllegalStateException("关闭前真实玩家已改变");}
            Method close=method(clientPlayerType,names);
            if(close.getDeclaringClass()!=clientPlayerType||close.getReturnType()!=void.class){throw new IllegalStateException("原生客户端关闭方法未认证");}
            try{close.invoke(expectedPlayer);}
            catch(InvocationTargetException failure){Throwable cause=failure.getCause();if(cause instanceof RuntimeException){throw (RuntimeException)cause;}if(cause instanceof Error){throw (Error)cause;}throw failure;}
        }
        @Override public ModularOrigin modularOrigin(Object screen)throws ReflectiveOperationException {
            if(screen==null||screen.getClass()!=treeType){return null;}
            if(treeEntry){
                Object player=field(minecraft,"thePlayer","field_71439_g");
                long now=checkClicks(transactions,field(player,"inventoryContainer","field_71069_bz"));
                if(generation>=0&&generation!=now){throw new IllegalStateException("原窗口已被替换");}
                transactions.verifyTree(screen,now);
                generation=now;
            }
            Object source=field(screen,"prevGui");
            int depth=0;
            for(;source!=null&&depth<parents.length;depth++){
                String type=source.getClass().getName();
                boolean modular=MODULAR_SCREEN.equals(type)||MUI2_SCREEN.equals(type);
                boolean detail=recipePage(source)||source.getClass()==treeType;
                if(treeEntry){
                    if(!modular&&!Class.forName("net.minecraft.client.gui.inventory.GuiContainer").isInstance(source)){
                        if(parentCount>=0&&(parentCount!=depth+1||parents[depth]!=source)){
                            throw new IllegalStateException("原树返回界面已变化");
                        }
                        parents[depth]=source;parentCount=depth+1;
                        return null;
                    }
                    Object container=field(source,"inventorySlots","field_147002_h");
                    if(!Class.forName("net.minecraft.inventory.Container").isInstance(container)
                            ||!clean(container)||!cleanGui(source)){
                        throw new IllegalStateException("请先结束原容器或配方页的拖拽、放回物品，再开始任务");
                    }
                    checkClicks(transactions,container);
                    if(detail&&(container.getClass()!=emptyType||!Integer.valueOf(0).equals(field(container,"windowId","field_75152_c")))){
                        throw new IllegalStateException("中间配方页不再使用原生空窗口，未关闭容器");
                    }
                    if(parentCount>=0&&(depth>=parentCount||parents[depth]!=source||parentContainers[depth]!=container)){
                        throw new IllegalStateException("原树返回界面或容器已变化");
                    }
                    parents[depth]=source;parentContainers[depth]=container;
                    if(!detail){
                        if(parentCount>=0&&parentCount!=depth+1){throw new IllegalStateException("原树来源已变化");}
                        parentCount=depth+1;
                        if(!modular){
                            Object player=field(minecraft,"thePlayer","field_71439_g");
                            int id=((Number)field(container,"windowId","field_75152_c")).intValue();
                            if(container==field(player,"inventoryContainer","field_71069_bz")&&id==0){return null;}
                            if(id==0){return null;}
                            String containerType=container.getClass().getName();
                            if(MODULAR_CONTAINER.equals(containerType)||MUI2_CONTAINER.equals(containerType)
                                    ||emptyType.isInstance(container)||defaultType.isInstance(container)){
                                throw new IllegalStateException("原容器与界面不匹配，未关闭窗口");
                            }
                            return new ModularOrigin(containerType,id);
                        }
                    }
                }
                if(modular){
                    Object container=field(source,"inventorySlots","field_147002_h");
                    String expectedType=MUI2_SCREEN.equals(type)?MUI2_CONTAINER:MODULAR_CONTAINER;
                    if(container==null||!expectedType.equals(container.getClass().getName())||!clean(container)||!cleanGui(source)
                            ||modularSource!=null&&(modularSource!=source||modularContainer!=container)){
                        throw new IllegalStateException("原机器窗口或拖拽状态已变化；未关闭窗口");
                    }
                    int id=((Number)field(container,"windowId","field_75152_c")).intValue();
                    Object player=field(minecraft,"thePlayer","field_71439_g");
                    Object context;
                    int networkId=-1;
                    if(MUI2_CONTAINER.equals(expectedType)){
                        context=call(source,"getScreen");
                        if(context==null||call(container,"getScreen")!=context||call(context,"getScreenWrapper")!=source
                                ||call(context,"getContainer")!=container||call(context,"getSyncManager")!=call(container,"getSyncManager")){
                            throw new IllegalStateException("原 MUI2 界面与机器窗口不符；未关闭窗口");
                        }
                        Mui2Window current=Mui2Window.capture(container,player,true);
                        if(mui2Window!=null&&!mui2Window.same(current)){throw new IllegalStateException("原 MUI2 同步会话已变化");}
                        mui2Window=current;networkId=current.networkId;
                    }else{
                        context=call(source,"getContext");
                        if(context==null||context!=call(container,"getContext")||call(context,"getPlayer")!=player){
                            throw new IllegalStateException("原 MUI1 界面与机器窗口不符；未关闭窗口");
                        }
                    }
                    if(modularContext!=null&&modularContext!=context){throw new IllegalStateException("原机器界面上下文已变化");}
                    modularSource=source;modularContainer=container;modularContext=context;
                    return new ModularOrigin(expectedType,id,networkId);
                }
                if(!detail){return null;}
                source=field(source,"prevGui");
            }
            if(treeEntry){
                if(source!=null||parentCount>=0&&parentCount!=depth){throw new IllegalStateException("原树来源超限或已变化");}
                parentCount=depth;
            }
            return null;
        }
        private static Object call(Object target,String name)throws ReflectiveOperationException {
            return method(target.getClass(),name).invoke(target);
        }
        private static long checkClicks(TreeWindowTransactions transactions,Object container)throws ReflectiveOperationException {
            int id=((Number)field(container,"windowId","field_75152_c")).intValue();
            short action=((Number)field(container,"transactionID","field_75150_e")).shortValue();
            return transactions.check(id,action);
        }
        private static boolean cleanGui(Object screen)throws ReflectiveOperationException {
            Object selected=field(screen,"dragSplittingSlots","field_147008_s");
            return !Boolean.TRUE.equals(field(screen,"dragSplitting","field_147007_t"))&&selected instanceof java.util.Set<?>
                    &&((java.util.Set<?>)selected).isEmpty()&&field(screen,"draggedStack","field_147012_x")==null
                    &&field(screen,"returningStack","field_146991_C")==null;
        }
        private static boolean clean(Object container)throws ReflectiveOperationException {
            if(container==null||!Integer.valueOf(0).equals(field(container,"dragEvent","field_94536_g"))){return false;}
            Object slots=field(container,"dragSlots","field_94537_h");return slots instanceof Set<?>&&((Set<?>)slots).isEmpty();
        }
        private static Method method(Class<?> type,String...names)throws NoSuchMethodException {
            for(String name:names){try{return type.getMethod(name);}catch(NoSuchMethodException missing){/* 匹配精确发行的另一映射。 */}}throw new NoSuchMethodException(names[0]);
        }
        private static Object field(Object object,String...names)throws ReflectiveOperationException {
            for(Class<?> type=object.getClass();type!=null;type=type.getSuperclass()){
                for(String name:names){try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field.get(object);}catch(NoSuchFieldException missing){/* 向父类或另一映射查找。 */}}
            }throw new NoSuchFieldException(names[0]);
        }
    }
}
