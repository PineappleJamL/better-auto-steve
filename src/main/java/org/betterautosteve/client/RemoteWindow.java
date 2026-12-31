package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration.Endpoint;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.betterautosteve.inventory.InteractionReach;
import org.betterautosteve.inventory.VanillaDoubleChest;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import static org.betterautosteve.client.ConfigurationClient.NativeUi.method;
import static org.betterautosteve.client.NativeContainerConfigurationClient.field;

/** 客户端线程的单窗口会话。开窗与每次普通点击都等待原生服务端回执，超时绝不补发。 */
final class RemoteWindow {
    private static final Class<?>[] NONE=new Class<?>[0],XYZ={int.class,int.class,int.class};
    private static final PlayerInventoryReader READER=new PlayerInventoryReader();
    private static final int MAX_WAIT=200;
    private final Object mc;
    private Object player,world,bag,originalScreen,block,tile,screen,container;
    private int x,y,z,taskKind,side,id,ticks,settle;
    private boolean pending,acknowledged;
    private RemoteWindowSync sync;
    private RemoteOpening.Request opening,awaitingSync;
    private int serverWindow;
    private long openingId;
    private boolean fluidConfiguration;
    long openingId(){return openingId;}
    private Frame previous;
    private Endpoint expectedItem;
    private boolean catalystOperation;
    private NativeCatalystSlot.InputLayout catalystLayout;
    private VanillaDoubleChest expectedChest;

    RemoteWindow(Object minecraft){mc=minecraft;}
    boolean active(){return sync!=null;}

    static final class Cell {
        final int windowSlot,index;
        final boolean player,phantom,enabled;
        final Stack stack;
        final Object slot,inventory,raw;
        private final Object actor;
        private final boolean result;
        Cell(Object actor,int number,int physical,Object slot,Object inventory,boolean player,boolean phantom,
                boolean enabled,boolean result)throws ReflectiveOperationException {
            this.actor=actor;this.windowSlot=number;this.index=physical;this.slot=slot;this.inventory=inventory;
            this.player=player;this.result=result;
            raw=read(slot,"getStack","func_75211_c");
            this.phantom=phantom||raw!=null&&(Integer)field(raw,"stackSize","field_77994_a")==0;
            this.enabled=enabled;
            int limit=this.phantom||!enabled?64:(Integer)read(slot,"getSlotStackLimit","func_75219_a");
            stack=describe(this.phantom||!enabled?null:raw,Math.min(64,limit));
        }
        boolean canTake()throws ReflectiveOperationException {
            return enabled&&!phantom&&(Boolean)method(slot.getClass(),new Class<?>[]{playerType()},
                    "canTakeStack","func_82869_a").invoke(slot,actor);
        }
        boolean accepts(Object value)throws ReflectiveOperationException {
            return enabled&&!phantom&&!result&&value!=null&&(Boolean)method(slot.getClass(),
                    new Class<?>[]{Class.forName("net.minecraft.item.ItemStack")},"isItemValid","func_75214_a").invoke(slot,value);
        }
    }

    static final class Frame {
        final int id,x,y,z,side;
        final Object container,screen,tile,block;
        final List<Cell> cells;
        final List<Stack> bag;
        final Stack cursor;
        private final Cell[] personal=new Cell[36],machine;
        Frame(RemoteWindow session,List<Cell> cells,int count,List<Stack> bag,Stack cursor){
            id=session.id;x=session.x;y=session.y;z=session.z;side=session.side;container=session.container;
            screen=session.screen;tile=session.tile;block=session.block;
            this.cells=Collections.unmodifiableList(cells);this.bag=bag;this.cursor=cursor;
            machine=new Cell[count];
            for(Cell cell:cells){
                if(cell.phantom||!cell.enabled||cell.result){continue;}
                Cell[] target=cell.player?personal:machine;
                if(cell.index<0||cell.index>=target.length||target[cell.index]!=null){
                    throw new IllegalStateException("原生物理槽重复或越界，窗口槽 "+cell.windowSlot);
                }
                target[cell.index]=cell;
                if(cell.player&&!cell.stack.sameValue(bag.get(cell.index))){
                    throw new IllegalStateException("窗口与主背包槽不同步，槽 "+cell.index);
                }
            }
        }
        Cell slot(int n){return n>=0&&n<cells.size()?cells.get(n):null;}
        Cell bag(int n){return n>=0&&n<personal.length?personal[n]:null;}
        Cell machine(int n){return n>=0&&n<machine.length?machine[n]:null;}
        int machineSize(){return machine.length;}
        NativeCatalystSlot.InputLayout requireCatalyst(Endpoint endpoint,NativeCatalystSlot.InputLayout previous)
                throws ReflectiveOperationException {
            NativeCatalystSlot.InputLayout current=NativeCatalystSlot.inputLayout(tile,endpoint);
            if(current.count!=machineSize()||previous!=null&&!previous.matches(current)||!catalystInput(machine(endpoint.slot))){
                throw new IllegalStateException("已绑定的催化剂输入槽或机器已改变");
            }
            return current;
        }
        boolean catalystInput(Cell cell)throws ReflectiveOperationException {
            return cell!=null&&!cell.player&&cell.enabled&&!cell.phantom&&cell.inventory==tile
                    &&machine(cell.index)==cell&&NativeCatalystSlot.nativeConfigurationSlot(container,cell.slot);
        }
    }

    static Stack describe(Object raw,int slotLimit)throws ReflectiveOperationException {
        Map<String,Object> value=READER.captureStack(raw);
        return new Stack((String)value.get("identity"),(Integer)value.get("count"),(Integer)value.get("stackLimit"),slotLimit);
    }
    List<Object> rawBag()throws ReflectiveOperationException {
        Object owner=field(field(mc,"thePlayer","field_71439_g"),"inventory","field_71071_by");
        if(active()&&owner!=bag){throw new IllegalStateException("玩家背包已更换");}
        Object[] array=(Object[])field(owner,"mainInventory","field_70462_a");
        if(array.length!=36&&array.length!=37){throw new IllegalStateException("主背包布局无法核实");}
        List<Object> values=new ArrayList<>(36);
        for(int i=0;i<36;i++){values.add(array[i]);}
        return Collections.unmodifiableList(values);
    }
    List<Stack> bag()throws ReflectiveOperationException {
        List<Stack> values=new ArrayList<>(36);
        for(Object raw:rawBag()){values.add(describe(raw,64));}
        return Collections.unmodifiableList(values);
    }

    /** 只核对实际可触及的半箱，整箱授权、槽序和运动目标始终沿用原来的双箱端点。 */
    static Endpoint visibleChestHalf(Object game,Object actor,Endpoint pair){
        if(pair.doubleChestAxis==0){return null;}
        for(int half=0;half<2;half++){
            int px=pair.x+(pair.doubleChestAxis==1?half:0);
            int pz=pair.z+(pair.doubleChestAxis==2?half:0);
            if(InteractionReach.canReachClient(game,actor,px,pair.y,pz)){
                return Endpoint.inventory(pair.worldKey,pair.dimension,px,pair.y,pz,27,0,-1);
            }
        }
        return null;
    }

    Frame open(RemoteOp request)throws Exception {
        if(request==null||(request.item==null)==(request.fluid==null)){
            throw new IllegalArgumentException("联机窗口缺少唯一物品或流体端点");
        }
        int kind=taskKind(request);
        if(!active()){
            expectedItem=request.item;
            catalystOperation=request.kind==RemoteOp.Kind.INSTALL||request.kind==RemoteOp.Kind.RETURN;
        }
        return open(request.x(),request.y(),request.z(),kind);
    }

    static int taskKind(RemoteOp request){
        switch(request.kind){
            case CRAFT:return RemoteOpening.BENCH;
            case INSTALL:case RETURN:case CIRCUIT:return RemoteOpening.GT;
            default:throw new IllegalStateException("该操作无需打开原生窗口");
        }
    }

    Frame openConfiguration(ConfigurationRead.Request request)throws Exception {
        if(!active()){fluidConfiguration=request.kind==ConfigurationRead.Kind.FLUID;}
        return open(request.x,request.y,request.z,0);
    }

    static boolean reachable(Object game,Object actor,int x,int y,int z,int taskKind){
        return taskKind==0?InteractionReach.canSeeClient(game,actor,x,y,z):InteractionReach.canReachClient(game,actor,x,y,z);
    }

    private Frame open(int x,int y,int z,int kind)throws Exception {
        if(!active()){
            this.x=x;this.y=y;this.z=z;taskKind=kind;
            try{request();}catch(Exception|LinkageError e){abandon();throw e;}
            return null;
        }
        if(this.x!=x||this.y!=y||this.z!=z||taskKind!=kind){throw new IllegalStateException("上次窗口尚未关闭");}
        if(screen!=null){return frame();}
        verifyTarget();
        waitTick("未收到服务器窗口及完整槽位同步，可能无权限或容器不支持");
        if(opening!=null){
            RemoteOpening.Reply reply=RemoteProtocolClient.open(opening);
            if(reply==null){return null;}
            if(fluidConfiguration){awaitingSync=opening;}
            openingId=opening.id;opening=null;serverWindow=reply.window;
            if(serverWindow<=0){throw new IllegalStateException("服务端未能核实本次原生开窗权限、方块或窗口");}
        }
        Object gui=currentScreen(),opened=currentContainer();
        if(gui==originalScreen&&opened==field(player,"inventoryContainer","field_71069_bz")){return null;}
        if(gui==null||opened==field(player,"inventoryContainer","field_71069_bz")
                ||!Class.forName("net.minecraft.client.gui.inventory.GuiContainer").isInstance(gui)
                ||field(gui,"inventorySlots","field_147002_h")!=opened){
            throw new IllegalStateException("原生窗口被关闭、替换或未能识别");
        }
        int window=(Integer)field(opened,"windowId","field_75152_c");
        if(serverWindow!=0&&window!=serverWindow){throw new IllegalStateException("当前窗口与服务端开窗回执不符");}
        if(!sync.opened(window,slots(opened).size())){return null;}
        if(container==null){container=opened;id=window;return null;}
        if(container!=opened||id!=window){throw new IllegalStateException("同步期间原生窗口变化");}
        requireEmptyCursor();
        screen=gui;
        Frame first=frame();
        awaitingSync=null;
        return first;
    }

    static int emptyHandSlot(List<Object> contents,int selected){
        if(selected<0||selected>=9||contents.size()!=36){throw new IllegalStateException("快捷栏选择无法核实");}
        return contents.get(selected)==null?selected:contents.subList(0,9).indexOf(null);
    }

    private void request()throws Exception {
        player=field(mc,"thePlayer","field_71439_g");world=field(mc,"theWorld","field_71441_e");
        originalScreen=currentScreen();
        if(player==null||world==null||originalScreen!=null&&!TaskRunInputLock.owns(originalScreen)
                ||currentContainer()!=field(player,"inventoryContainer","field_71069_bz")){
            throw new IllegalStateException("请先关闭其他界面，再操作目标窗口");
        }
        bag=field(player,"inventory","field_71071_by");
        requireEmptyCursor();
        if(!reachable(mc,player,x,y,z,taskKind)){throw new IllegalStateException("玩家尚未到达目标的可触及位置");}
        block=at("getBlock","func_147439_a");tile=at("getTileEntity","func_147438_o");
        verifyChestBinding();
        Object handler=read(mc,"getNetHandler","func_147114_u");
        Object manager=read(handler,"getNetworkManager","func_147298_b");
        sync=new RemoteWindowSync();
        sync.attach(field(manager,"channel","field_150746_k"));
        Object controller=controller();
        Field current=ConfigurationClient.NativeUi.field(bag.getClass(),"currentItem","field_70461_c");
        int selected=current.getInt(bag),empty=emptyHandSlot(rawBag(),selected);
        // 流体选槽必须让服务器记录开窗时的真实液罐，不能从客户端右键反推。
        if(taskKind!=0||empty<0||fluidConfiguration){
            int kind=RemoteOpening.kind(world,block,tile,x,y,z);
            if(taskKind!=0&&kind!=taskKind){throw new IllegalStateException("任务目标与原生窗口类型不符");}
            if(kind==0){throw new IllegalStateException("打开原生界面需要空手，请腾出一个快捷栏位置");}
            // 自动任务由服务端按实际距离和封面权限开窗，不切换手持物，也不发送穿墙右键。
            InteractionReach.Hit hit=taskKind==0?InteractionReach.clientHit(mc,player,x,y,z,-1,RemoteGt.clickableFaces(tile)):null;
            verifyIdentity();requireEmptyCursor();
            boolean inRange=taskKind==0?hit!=null&&hit.sameClientPosition(player):InteractionReach.canReachClient(mc,player,x,y,z);
            if(!inRange||controller()!=controller||currentScreen()!=originalScreen
                    ||currentContainer()!=field(player,"inventoryContainer","field_71069_bz")
                    ||field(player,"inventory","field_71071_by")!=bag||current.getInt(bag)!=selected){
                throw new IllegalStateException("开窗前玩家、窗口或实际触及范围已变化");
            }
            side=hit==null?-1:hit.side;
            opening=new RemoteOpening.Request((Integer)field(player,"dimension","field_71093_bK"),x,y,z,kind,taskKind!=0);
            RemoteProtocolClient.open(opening);
            return;
        }
        Method use=method(controller.getClass(),new Class<?>[]{playerType(),Class.forName("net.minecraft.world.World"),
                Class.forName("net.minecraft.item.ItemStack"),int.class,int.class,int.class,int.class,Class.forName("net.minecraft.util.Vec3")},
                "onPlayerRightClick","func_78760_a");
        try{
            if(empty!=selected){current.setInt(bag,empty);}
            if(read(player,"getHeldItem","func_70694_bm")!=null){throw new IllegalStateException("打开前手持物品发生变化");}
            InteractionReach.Hit hit=InteractionReach.clientHit(mc,player,x,y,z,-1,RemoteGt.clickableFaces(tile));
            if(hit==null){throw new IllegalStateException("当前位置看不到目标的授权面或超出原生交互距离");}
            verifyIdentity();
            requireEmptyCursor();
            if(controller()!=controller||currentScreen()!=originalScreen
                    ||currentContainer()!=field(player,"inventoryContainer","field_71069_bz")
                    ||field(player,"inventory","field_71071_by")!=bag||current.getInt(bag)!=empty
                    ||read(player,"getHeldItem","func_70694_bm")!=null||!hit.sameClientPosition(player)){
                throw new IllegalStateException("开窗前玩家控制器、窗口或手持物品已变化");
            }
            side=hit.side;
            Object vector=method(Class.forName("net.minecraft.util.Vec3"),new Class<?>[]{double.class,double.class,double.class},
                    "createVectorHelper","func_72443_a").invoke(null,hit.x,hit.y,hit.z);
            use.invoke(controller,player,world,null,x,y,z,side,vector);
        }finally{
            if(empty!=selected&&current.getInt(bag)==empty){current.setInt(bag,selected);}
        }
    }

    Frame frame()throws Exception {
        if(screen==null||pending){throw new IllegalStateException("原生窗口或点击仍待确认");}
        verifyWindow();
        List<?> slots=slots(container);
        if(!sync.opened(id,slots.size())){throw new IllegalStateException("服务器已切换窗口");}
        List<Cell> cells=new ArrayList<>();
        int count=map(slots,cells);
        Frame next=new Frame(this,cells,count,bag(),describe(cursor(),64));
        if(previous!=null){
            if(previous.machineSize()!=count||previous.cells.size()!=cells.size()){
                throw new IllegalStateException("原生窗口槽位数量已变化");
            }
            for(Cell cell:cells){
                Cell old=previous.slot(cell.windowSlot);
                if(old.slot!=cell.slot||old.inventory!=cell.inventory||old.index!=cell.index||old.player!=cell.player){
                    throw new IllegalStateException("原生窗口槽位归属已变化，窗口槽 "+cell.windowSlot);
                }
            }
        }
        // 包括点击前最后一次重读，避免旧物理槽变成输出槽后沿用原绑定。
        if(catalystOperation){catalystLayout=next.requireCatalyst(expectedItem,catalystLayout);}
        verifyWindow();
        previous=next;
        return next;
    }

    private int map(List<?> slots,List<Cell> cells)throws ReflectiveOperationException {
        String type=container.getClass().getName();
        boolean chest="net.minecraft.inventory.ContainerChest".equals(type);
        boolean table="net.minecraft.inventory.ContainerWorkbench".equals(type)
                ||"tconstruct.tools.inventory.CraftingStationContainer".equals(type);
        Object owner=chest?read(container,"getLowerChestInventory","func_85151_d")
                :table?field(container,"craftMatrix","field_75162_e"):tile;
        if(chest&&(tile==null||!"net.minecraft.tileentity.TileEntityChest".equals(tile.getClass().getName()))){
            throw new IllegalStateException("普通箱子窗口与当前方块不匹配");
        }
        if(table&&((type.startsWith("tconstruct.")&&field(container,"logic")!=tile)
                ||(!type.startsWith("tconstruct.")&&!"net.minecraft.block.BlockWorkbench".equals(block.getClass().getName())))){
            throw new IllegalStateException("工作台与所选方块不匹配");
        }
        if(!table&&!chest){
            // 复用已审查的 MUI、GT 委托身份和物理槽映射。纯流体窗口可能只有背包槽。
            try{
                GenericNativeConfigurationSlots.Snapshot mapping=GenericNativeConfigurationSlots.capture(container,bag,tile);
                for(GenericNativeConfigurationSlots.Entry entry:mapping.entries){
                    cells.add(new Cell(player,entry.windowSlot,entry.physical,entry.nativeSlot,entry.inventory,
                            entry.player,entry.inventory==null,entry.inventory!=null,false));
                }
                return mapping.machineSlotCount;
            }catch(ReflectiveOperationException noMapping){
                if(!type.startsWith("com.cleanroommc.modularui.")&&!type.startsWith("com.gtnewhorizons.modularui.")){
                    throw noMapping;
                }
                cells.clear();
                // 非标准机器只允许独立核实的背包格，拒绝任何机器物品槽授权。
                owner=null;
            }
        }
        int size=owner==null?0:(Integer)read(owner,"getSizeInventory","func_70302_i_");
        if(size<0||size>4096||table&&size!=9||chest&&size!=27&&size!=54){
            throw new IllegalStateException("原生窗口库存布局不支持");
        }
        if(chest){verifyChestOwner(owner,size,slots.size());}
        for(int n=0;n<slots.size();n++){
            Object slot=slots.get(n);
            if((Integer)field(slot,"slotNumber","field_75222_d")!=n){throw new IllegalStateException("窗口槽位序号错误");}
            Object inventory=field(slot,"inventory","field_75224_c");
            int index=(Integer)read(slot,"getSlotIndex");
            boolean personal=inventory==bag;
            if(chest&&(!"net.minecraft.inventory.Slot".equals(slot.getClass().getName())
                    ||inventory!=(n<size?owner:bag)||index!=(n<size?n:(n-size+9)%36))){
                throw new IllegalStateException("原版箱子或背包的物理槽顺序不一致");
            }
            if(!personal&&owner==null&&index>=0&&index<36){
                personal=(Boolean)method(slot.getClass(),new Class<?>[]{Class.forName("net.minecraft.inventory.IInventory"),int.class},
                        "isSlotInInventory","func_75217_a").invoke(slot,bag,index);
                if(personal){inventory=bag;}
            }
            boolean result=table&&WorkbenchTransaction.nativeResultSlot(slot.getClass().getName());
            boolean enabled=personal||result||owner!=null&&inventory==owner;
            if(owner==null&&enabled){
                enabled=!Boolean.TRUE.equals(read(slot,"isPhantom"))
                        &&Boolean.TRUE.equals(read(slot,"isEnabled","func_111238_b"));
            }
            cells.add(new Cell(player,n,index,slot,inventory,personal,!enabled,enabled,result));
        }
        return size;
    }

    private void verifyChestOwner(Object owner,int size,int slots)throws ReflectiveOperationException {
        if(slots!=size+36||owner==bag||expectedItem!=null&&(expectedItem.inventorySlots!=size
                ||(expectedChest!=null)!=(size==54))){
            throw new IllegalStateException("箱子连接或同步槽数已变化");
        }
        // 原版联机只同步显示库存。物理两半由 verifyChestBinding 在每次读取前后核实，显示库存不能授权点击。
        if("net.minecraft.inventory.InventoryBasic".equals(owner.getClass().getName())){return;}
        if(size==27&&owner==tile){return;}
        // 原版每次查询都可能新建组合包装，必须逐一核对有序的两半实体。
        if(expectedChest!=null&&owner.getClass()==expectedChest.inventory.getClass()
                &&field(owner,"upperChest","field_70477_b")==expectedChest.first
                &&field(owner,"lowerChest","field_70478_c")==expectedChest.second){return;}
        throw new IllegalStateException("窗口箱子所有者与原版连接不一致");
    }

    void click(int number,int button)throws Exception {
        if(pending||previous==null||number<0||button<0||button>1){throw new IllegalStateException("原生点击参数无效或上次点击尚未确认");}
        if("net.minecraft.inventory.ContainerChest".equals(container.getClass().getName())){
            throw new IllegalStateException("原版箱子窗口仅供核验，搬运须由服务端执行");
        }
        Cell before=previous.slot(number);
        Stack held=previous.cursor;
        Cell now=frame().slot(number);
        if(now==null||!now.enabled||now.phantom||!now.stack.sameValue(before.stack)||!held.sameValue(previous.cursor)){
            throw new IllegalStateException("点击前窗口槽 "+number+" 或光标变化");
        }
        Object controller=controller();
        Method click=method(controller.getClass(),new Class<?>[]{int.class,int.class,int.class,int.class,playerType()},
                "windowClick","func_78753_a");
        short start=transaction();
        sync.arm(id,start);
        pending=true;acknowledged=false;ticks=settle=0;
        click.invoke(controller,id,number,button,0,player);
        if(transaction()!=(short)(start+1)){throw new IllegalStateException("点击流水号不符，禁止再次发送");}
    }

    Frame pollClick()throws Exception {
        if(!pending){throw new IllegalStateException("当前无待核实的原生点击");}
        verifyWindow();
        waitTick("服务器未确认本次点击，禁止重发");
        if(!acknowledged){
            if(!sync.confirmed(id,transaction())){return null;}
            acknowledged=true;
            return null;
        }
        // 服务端回执可能与后续槽更新同批入队，至少跨一个客户端刻再让调用方核对实物。
        if(++settle<2){return null;}
        pending=false;
        return frame();
    }

    static boolean restoreAfterClose(Object overlay,Object current,boolean owned,boolean allowed){
        return overlay!=null&&current==null&&owned&&allowed;
    }
    boolean close()throws Exception {
        if(!active()){return true;}
        sync.requireHealthy();
        if(screen==null||pending){throw new IllegalStateException("原生窗口或点击仍未核实，保留界面");}
        verifyWindow();
        requireEmptyCursor();
        read(player,"closeScreen","func_71053_j");
        if(currentContainer()!=field(player,"inventoryContainer","field_71069_bz")||currentScreen()==screen){
            throw new IllegalStateException("未能确认原生界面已关闭");
        }
        // 仅在本轮主动关窗并已核实默认容器后归还遮罩。Esc 和第三方窗口优先。
        if(restoreAfterClose(originalScreen,currentScreen(),TaskRunInputLock.owns(originalScreen),TaskRunInputLock.automaticInputAllowed())){
            method(mc.getClass(),new Class<?>[]{Class.forName("net.minecraft.client.gui.GuiScreen")},
                    "displayGuiScreen","func_147108_a").invoke(mc,originalScreen);
        }
        abandon();
        return true;
    }
    void abandon(){
        RemoteProtocolClient.cancelOpen(opening==null?awaitingSync:opening);
        awaitingSync=null;opening=null;serverWindow=0;openingId=0;fluidConfiguration=false;
        if(sync!=null){sync.detach();}
        sync=null;player=world=bag=originalScreen=block=tile=screen=container=null;
        previous=null;pending=acknowledged=false;id=ticks=settle=0;expectedItem=null;expectedChest=null;
        catalystOperation=false;catalystLayout=null;taskKind=0;
    }
    private void verifyWindow()throws ReflectiveOperationException {
        verifyTarget();
        if(screen!=currentScreen()||container!=currentContainer()||container!=field(screen,"inventorySlots","field_147002_h")
                ||id!=(Integer)field(container,"windowId","field_75152_c")){
            throw new IllegalStateException("原生窗口被关闭或替换，已暂停");
        }
    }
    private void verifyTarget()throws ReflectiveOperationException {
        if(!reachable(mc,player,x,y,z,taskKind)){throw new IllegalStateException("玩家、世界、目标方块或可触及范围发生变化");}
        verifyIdentity();
    }
    private void verifyIdentity()throws ReflectiveOperationException {
        if(player!=field(mc,"thePlayer","field_71439_g")||world!=field(mc,"theWorld","field_71441_e")
                ||!Boolean.TRUE.equals(at("blockExists","func_72899_e"))
                ||block!=at("getBlock","func_147439_a")
                ||tile!=at("getTileEntity","func_147438_o")){
            throw new IllegalStateException("玩家、世界、目标方块或可触及范围发生变化");
        }
        verifyChestBinding();
    }

    private void verifyChestBinding()throws ReflectiveOperationException {
        boolean chest=tile!=null&&"net.minecraft.tileentity.TileEntityChest".equals(tile.getClass().getName());
        if(expectedItem==null){expectedChest=null;return;}
        if(expectedItem.doubleChestAxis!=0){
            if(!chest){
                throw new IllegalStateException("双箱授权端点不是当前箱子");
            }
            if(!expectedItem.includesBlock(x,y,z)){throw new IllegalStateException("开窗方块不属于授权双箱");}
            Endpoint clicked=Endpoint.inventory(expectedItem.worldKey,expectedItem.dimension,x,y,z,27,0,-1);
            VanillaDoubleChest current=VanillaDoubleChest.find(world,tile,clicked);
            if(current==null||current.anchor.doubleChestAxis!=expectedItem.doubleChestAxis
                    ||!current.anchor.physicalInventoryId().equals(expectedItem.physicalInventoryId())){
                throw new IllegalStateException("原版双箱连接或方向已变化");
            }
            if(expectedChest!=null&&!expectedChest.samePair(current)){throw new IllegalStateException("原版双箱两半已变化");}
            expectedChest=current;
        }else{
            if(chest){
                VanillaDoubleChest current=VanillaDoubleChest.find(world,tile,expectedItem);
                if(current!=null){throw new IllegalStateException("授权单箱已连接双箱，槽位布局变化");}
            }
            expectedChest=null;
        }
    }
    private void waitTick(String reason)throws ReflectiveOperationException {
        if(++ticks>MAX_WAIT){
            if(screen==null&&currentScreen()==originalScreen&&currentContainer()==field(player,"inventoryContainer","field_71069_bz")){
                abandon();
            }
            throw new IllegalStateException(reason);
        }
    }
    private void requireEmptyCursor()throws ReflectiveOperationException {
        if(cursor()!=null){throw new IllegalStateException("请先放下光标上的物品");}
    }
    private Object cursor()throws ReflectiveOperationException {return read(bag,"getItemStack","func_70445_o");}
    private Object currentScreen()throws ReflectiveOperationException {return field(mc,"currentScreen","field_71462_r");}
    private Object currentContainer()throws ReflectiveOperationException {return field(player,"openContainer","field_71070_bA");}
    private Object controller()throws ReflectiveOperationException {return field(mc,"playerController","field_71442_b");}
    private short transaction()throws ReflectiveOperationException {return (Short)field(container,"transactionID","field_75150_e");}
    private Object at(String...names)throws ReflectiveOperationException {return method(world.getClass(),XYZ,names).invoke(world,x,y,z);}
    private static Class<?> playerType()throws ClassNotFoundException {return Class.forName("net.minecraft.entity.player.EntityPlayer");}
    private static List<?> slots(Object owner)throws ReflectiveOperationException {
        List<?> values=(List<?>)field(owner,"inventorySlots","field_75151_b");
        if(values==null||values.size()>4132){throw new IllegalStateException("服务器窗口槽数量超限");}
        return values;
    }
    static Object read(Object obj,String...names)throws ReflectiveOperationException {
        return method(obj.getClass(),NONE,names).invoke(obj);
    }
}
