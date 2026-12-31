package org.betterautosteve.inventory;

import org.betterautosteve.client.PlayerInventoryReader;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.WorkbenchTransaction.Intent;
import org.betterautosteve.task.WorkbenchTransaction.Receipt;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 普通九格加工。预览使用临时网格，实作按站点原生容器和结果槽执行。 */
public final class WorkbenchAdapter {
    public static final String WORKBENCH = "minecraft-workbench";

    /** 两种模式均只向原生返还钩子传递隔离的单件副本。无返还时返回 null。 */
    public static Stack previewReturn(Object material)throws ReflectiveOperationException {
        return ReflectiveAccess.previewReturn(material,Class.forName("net.minecraft.item.ItemStack"));
    }

    public static boolean isCraftingBlock(Object block,Object world,int x,int y,int z)throws ReflectiveOperationException {
        if(block==null){return false;}
        if(block==staticField("net.minecraft.init.Blocks","crafting_table","field_150462_ai")){return true;}
        // 匠魂 1.14.124 的原生容器只允许这两个方块，不能凭九个库存槽推断合成能力。
        if(!block.getClass().getName().startsWith("tconstruct.")){return false;}
        if(block==staticField("tconstruct.tools.TinkerTools","craftingStationWood")){return true;}
        if(block!=staticField("tconstruct.tools.TinkerTools","craftingSlabWood")){return false;}
        // 半砖上下朝向占用高位，其它低三位变体可能是工具站、部件加工台等。
        int meta=(Integer)call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{x,y,z},"getBlockMetadata","func_72805_g");
        return meta==0||meta==8;
    }

    /** 当前摆法的预览结果与冻结配方不符，可以检查另一种摆法。 */
    public static final class BackpackFullException extends ReflectiveOperationException {
        private static final long serialVersionUID=1L;
        private BackpackFullException(){super("背包物品栏不足");}
    }
    public static final class ResultMismatchException extends ReflectiveOperationException {
        private static final long serialVersionUID = 1L;
        public final transient Stack observed;

        public ResultMismatchException() {
            this(null);
        }
        public ResultMismatchException(Stack observed) {
            super("原生工作台实际结果与冻结路线不符");
            this.observed=observed;
        }
    }

    private final Access access;
    private final String worldKey;
    private final Thread owner = Thread.currentThread();
    private boolean uncertain;
    // 异常后保留原生对象作为未知证据，不是可全额退还的托管余额：部分扣料/插入可能已发生。
    // 不调用会把网格剩料丢地面的关闭接口，也不把尚未扣出的复制格归还玩家。
    private Object heldTable;
    private Object heldOutput;

    public WorkbenchAdapter(Object player, String worldKey) throws ReflectiveOperationException {
        this(new ReflectiveAccess(player, worldKey), worldKey);
    }
    WorkbenchAdapter(Access access, String worldKey) { this.access=access; this.worldKey=worldKey; }
    public boolean needsRescan() { return uncertain; }
    boolean hasHeldOutput() { return heldOutput!=null; }
    public static final class GridReturn {
        private final Object tile;
        private final Endpoint station;
        private final List<Stack> original,before;
        public final List<Stack> after;
        private GridReturn(Endpoint station,Object tile,List<Stack> grid,List<Stack> before)throws ReflectiveOperationException{
            this.station=station;this.tile=tile;
            this.original=new ArrayList<>(grid);this.before=new ArrayList<>(before);
            List<Stack> target=new ArrayList<>(before);
            try{
                for(Stack value:grid){if(value.count>0){reserveSpace(target,value);}}
            }catch(BackpackFullException full){throw failure("背包空间不足，无法退回合成站九宫格全部物品，已保留原物");}
            after=Collections.unmodifiableList(target);
        }
        private GridReturn forBackpack(List<Stack> current)throws ReflectiveOperationException{
            if(sameBag(before,current)){return this;}
            for(int i=0;i<36;i++){
                Stack old=before.get(i),now=current.get(i);
                if(old.sameValue(now)){continue;}
                if(old.count==0||now.count==0||old.slotLimit!=now.slotLimit||now.alternativeReturn!=null
                        ||!old.sameValue(after.get(i))||original.stream().anyMatch(s->old.item.equals(s.item)||now.item.equals(s.item))){
                    throw new GenericInventoryPort.BackpackChangedException();
                }
            }
            return new GridReturn(station,tile,original,current);
        }
        private static List<Object> values(List<Stack> stacks){
            List<Object> result=new ArrayList<>();
            for(Stack value:stacks){result.add(value.toData());}
            return result;
        }
        public Map<String,Object> request(){
            Map<String,Object> data=new java.util.LinkedHashMap<>();
            data.put("kind","RETURN_CRAFTING_GRID");data.put("station",station.toData());
            data.put("original",values(original));data.put("before",values(before));data.put("after",values(after));
            return Collections.unmodifiableMap(data);
        }
    }
    public GridReturn planGridReturn(Endpoint station,List<Stack> before)throws ReflectiveOperationException{
        validate(station);
        Object tile=access.persistentStation();
        if(tile==null){return null;}
        List<Stack> grid=access.stationGrid();
        if(grid.size()!=9){throw failure("合成站不是标准九宫格");}
        if(grid.stream().noneMatch(s->s.count>0)){return null;}
        requireInitialBag(before,access.backpack());
        return new GridReturn(station,tile,grid,before);
    }
    /** 只有本次请求已落盘且到站后，才可将已核定的九格原物一次退回。 */
    public Map<String,Object> returnGrid(GridReturn plan)throws ReflectiveOperationException{
        checkContext(plan.station);
        List<Stack> current=access.backpack();
        validate(plan.station);
        if(access.persistentStation()!=plan.tile||!sameStacks(plan.original,access.stationGrid())){throw failure("合成站或九宫格已改变，停止退回");}
        requireBag(current,access.backpack());
        GridReturn active=plan.forBackpack(current);
        try{
            access.evacuate(active);
            access.dirty();
            validate(plan.station);
            if(access.persistentStation()!=plan.tile){throw failure("合成站已更换");}
            List<Stack> empty=access.stationGrid(),actual=access.backpack();
            if(empty.size()!=9||empty.stream().anyMatch(s->s.count!=0)||!sameBag(active.after,actual)){
                throw failure("合成站退回数量或位置不符");
            }
            Map<String,Object> receipt=new java.util.LinkedHashMap<>();
            receipt.put("request",plan.request());receipt.put("after",GridReturn.values(actual));
            receipt.put("remainingGrid",GridReturn.values(empty));
            if(active!=plan){receipt.put("operationBefore",GridReturn.values(active.before));}
            return receipt;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            uncertain=true;
            throw new ReflectiveOperationException("合成站退回结果未知，请核对九宫格和背包，禁止重发",error);
        }
    }
    private void checkContext(Endpoint station) throws ReflectiveOperationException {
        if (Thread.currentThread()!=owner || station==null || !worldKey.equals(station.worldKey)
                || !WORKBENCH.equals(station.adapter) || station.adapterVersion!=1 || station.slot!=0
                || station.playerUuid!=null || station.side!=-1) { throw failure("工作台线程、世界或端点不符"); }
        if (uncertain) { throw failure("工作台上次加工结果未知，禁止重发"); }
    }
    public void validate(Endpoint station) throws ReflectiveOperationException {
        checkContext(station);
        access.validate(station);
    }
    /** 专服在权限事件前后锁定同一原生工作站。原版工作台没有方块实体。 */
    public Object validatedStation(Endpoint station)throws ReflectiveOperationException {
        validate(station);
        return access.persistentStation();
    }
    public List<Stack> stationBackpack(Endpoint station)throws ReflectiveOperationException {
        validate(station);
        return access.backpack();
    }
    public Receipt craft(Intent intent, String episode, long sequence) throws ReflectiveOperationException {
        return craft(intent,episode,sequence,false);
    }
    public Receipt craftCurrent(Intent intent,String episode,long sequence) throws ReflectiveOperationException {
        return craft(intent,episode,sequence,true);
    }
    private Receipt craft(Intent intent,String episode,long sequence,boolean refresh) throws ReflectiveOperationException {
        // 背包按玩家自身权限读取。站点及配方回调开始后，不能再把现场变化归为跨刻更新。
        checkContext(intent.station);
        List<Stack> operationBefore=refresh?access.backpack():intent.before;
        validate(intent.station);
        Object origin=access.persistentStation();
        if (!intent.episode.equals(episode) || sequence<=intent.serverSequence) { throw failure("加工代次或序号不符"); }
        if(refresh){
            requireBag(operationBefore,access.backpack());
            if(!intent.compatibleBackpack(operationBefore)){throw new GenericInventoryPort.BackpackChangedException();}
        }else{requireInitialBag(intent.before,access.backpack());}
        Object table=access.prepare(intent);
        Stack preview=access.result(table);
        if (!intent.output.equals(preview.item) || intent.outputCount!=preview.count) { throw failure("原生工作台实际结果与冻结路线不符"); }
        List<Stack> returns=access.previewReturns(table);
        if (!sameStacks(intent.expectedReturns,returns)) { throw failure("原生返还预览与加工日志不符"); }
        Object previewTable=table;
        if(origin!=null){
            // 试排格来自副本。配方钩子若改写了副本，不能再把它作为实物装进合成站。
            List<Stack> layout=access.grid(previewTable);
            if(layout.size()!=9){throw failure("合成站试排格数不符");}
            for(int i=0;i<9;i++){
                int source=intent.grid.get(i);
                Stack value=layout.get(i);
                if(source<0?value.count!=0:value.count!=1||!intent.before.get(source).item.equals(value.item)){
                    throw failure("合成站试排材料与写前记录不符");
                }
            }
        }
        table=access.executionTable(intent.station,previewTable);
        String nativeType=access.resultSlotClass(table);
        validate(intent.station); requireBag(operationBefore,access.backpack());
        if(origin!=access.persistentStation()){throw failure("加工前合成站已改变");}
        requireSpace(afterInputs(intent,operationBefore),preview,returns,0);
        heldTable=table;
        try {
            access.consume(intent);
            if(table!=previewTable){
                validate(intent.station);
                if(origin!=access.persistentStation()||!sameBag(afterInputs(intent,operationBefore),access.backpack())){
                    throw failure("实际扣料或合成站已改变");
                }
                access.loadGrid(table,previewTable);
                if(!sameStacks(access.grid(previewTable),access.grid(table))||!preview.sameValue(access.result(table))
                        ||!sameBag(afterInputs(intent,operationBefore),access.backpack())){throw failure("合成站实际配方或材料已改变");}
            }
            heldOutput=access.pick(table);
            access.completePickup(table,heldOutput);
            Stack actual=access.describe(heldOutput);
            if (!intent.output.equals(actual.item) || intent.outputCount!=actual.count) { throw failure("原生结果取出后身份或件数改变"); }
            // Forge 可能已将部分返还并入背包，其余仍在格中。先核对两处合计，再取格内返还。
            List<Stack> grid=access.grid(table);
            List<Stack> bag=access.backpack();
            verifyNativeReturns(intent,operationBefore,bag,grid);
            access.collectGrid(table,grid);
            access.insert(heldOutput);
            Receipt receipt=new Receipt(intent,episode,sequence,access.backpack(),access.grid(table),actual,nativeType,operationBefore);
            access.dirty();
            // 原生同步也会触发回调。同步前已守恒的回执只能用于未被回调改变的现场。
            validate(intent.station);
            if (origin!=access.persistentStation()||!sameBag(receipt.after,access.backpack()) || !sameStacks(receipt.gridAfter,access.grid(table))) {
                throw failure("工作台同步后背包或网格已改变");
            }
            heldOutput=null; heldTable=null; return receipt;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            uncertain=true;
            throw new ReflectiveOperationException("工作台加工已经尝试，结果待核对；不得重发",error);
        }
    }
    public List<Stack> preflight(Intent intent) throws ReflectiveOperationException {
        validate(intent.station);
        requireInitialBag(intent.before,access.backpack());
        Object table=access.prepare(intent);
        Stack output=access.result(table);
        if (!intent.output.equals(output.item) || intent.outputCount!=output.count) {
            // 配方回调可能改变现场。只有使用同一份实物和上下文的预览才能排除此摆法。
            validate(intent.station);
            requireBag(intent.before,access.backpack());
            throw new ResultMismatchException(output);
        }
        List<Stack> returns=access.previewReturns(table);
        validate(intent.station);
        requireBag(intent.before,access.backpack());
        requireSpace(afterInputs(intent,intent.before),output,returns,0);
        return Collections.unmodifiableList(new ArrayList<Stack>(returns));
    }
    /** 在工作台现场用已核对的仓储副本预览。实际扣料仍只接受背包 Intent。 */
    public List<Stack> previewStock(Endpoint station,List<Stack> before,List<Integer> grid,List<Object> samples,
            String expected,long count)throws ReflectiveOperationException {
        validate(station);
        requireInitialBag(before,access.backpack());
        Object table=access.prepare(station,grid,samples);
        Stack output=access.result(table);
        List<Stack> returns=expected.equals(output.item)&&count==output.count?access.previewReturns(table):null;
        validate(station);
        requireBag(before,access.backpack());
        if(returns==null){throw new ResultMismatchException(output);}
        return Collections.unmodifiableList(new ArrayList<>(returns));
    }
    private static void requireBag(List<Stack> before,List<Stack> actual) throws ReflectiveOperationException {
        if(!sameBag(before,actual)){throw failure("加工前真实背包已改变");}
    }
    private static void requireInitialBag(List<Stack> before,List<Stack> actual) throws ReflectiveOperationException {
        // 原生配方或返还回调前，快照过时可确认为本请求零扣料。
        if(!sameBag(before,actual)){throw new GenericInventoryPort.BackpackChangedException();}
    }
    private static boolean sameBag(List<Stack> before,List<Stack> actual) throws ReflectiveOperationException {
        if(before.size()!=36 || actual.size()!=36){throw failure("加工必须完整核对36槽");}
        return sameStacks(before,actual);
    }
    private static List<Stack> afterInputs(Intent intent,List<Stack> operationBefore) {
        List<Stack> bag=new ArrayList<Stack>(operationBefore);
        for (int source : intent.grid) {
            if (source<0) { continue; }
            Stack stack=bag.get(source);
            bag.set(source,stack.count==1?new Stack(null,0,64,stack.slotLimit):
                    new Stack(stack.item,stack.count-1,stack.stackLimit,stack.slotLimit));
        }
        return bag;
    }
    private static void requireSpace(List<Stack> bag,Stack output,List<Stack> returns,int index) throws ReflectiveOperationException {
        if (index==returns.size()) {
            reserveSpace(bag,output);
            return;
        }
        Stack stack=returns.get(index);
        if (stack.alternativeReturn!=null) {
            List<Stack> alternateBag=new ArrayList<Stack>(bag);
            reserveSpace(alternateBag,stack.alternativeReturn);
            requireSpace(alternateBag,output,returns,index+1);
        }
        reserveSpace(bag,stack);
        requireSpace(bag,output,returns,index+1);
    }
    private static void reserveSpace(List<Stack> bag,Stack item) throws ReflectiveOperationException {
        int left=item.count;
        for (int pass=0;pass<2;pass++) {
            for (int i=0;i<bag.size()&&left>0;i++) {
                Stack current=bag.get(i);
                if (!(pass==0?item.item.equals(current.item):current.item==null)) { continue; }
                int amount=Math.min(left,Math.min(current.slotLimit,item.stackLimit)-current.count);
                if (amount>0) {
                    bag.set(i,new Stack(item.item,current.count+amount,item.stackLimit,current.slotLimit));
                    left-=amount;
                }
            }
        }
        if (left>0) { throw new BackpackFullException(); }
    }
    private static boolean sameStacks(List<Stack> expected,List<Stack> actual) {
        if (expected.size()!=actual.size()) { return false; }
        for (int i=0;i<expected.size();i++) {
            if (!expected.get(i).sameValue(actual.get(i))) { return false; }
        }
        return true;
    }
    private static void verifyNativeReturns(Intent intent,List<Stack> operationBefore,List<Stack> bag,List<Stack> grid) throws ReflectiveOperationException {
        List<Stack> base=afterInputs(intent,operationBefore);
        Map<String,Long> actual=new java.util.LinkedHashMap<String,Long>();
        for (int i=0;i<36;i++) {
            Stack before=base.get(i),after=bag.get(i);
            if (before.count>0 && (!before.item.equals(after.item)||after.count<before.count)) {
                throw failure("原生取出改变了其他背包物品");
            }
            if (after.count>before.count) { actual.merge(after.item,(long)(after.count-before.count),Long::sum); }
        }
        for (Stack stack : grid) {
            if (stack.count>0) { actual.merge(stack.item,(long)stack.count,Long::sum); }
        }
        if (!WorkbenchTransaction.matchesReturns(intent.expectedReturns,actual)) { throw failure("原生工作台的实际返还与加工意图不符"); }
    }
    interface Access {
        default Object persistentStation(){return null;}
        default List<Stack> stationGrid()throws ReflectiveOperationException{throw failure("无法读取合成站九宫格");}
        default void evacuate(GridReturn plan)throws ReflectiveOperationException{throw failure("无法退回九宫格");}
        default Object executionTable(Endpoint station,Object preview)throws ReflectiveOperationException{return preview;}
        default void loadGrid(Object table,Object preview)throws ReflectiveOperationException{throw failure("无法装入合成站");}
        void validate(Endpoint station) throws ReflectiveOperationException;
        List<Stack> backpack() throws ReflectiveOperationException;
        Object prepare(Intent intent) throws ReflectiveOperationException;
        default Object prepare(Endpoint station,List<Integer> grid,List<Object> samples)throws ReflectiveOperationException {
            throw failure("仓储变体预览接口未接通");
        }
        Stack result(Object table) throws ReflectiveOperationException;
        default List<Stack> previewReturns(Object table) throws ReflectiveOperationException { return Collections.emptyList(); }
        String resultSlotClass(Object table) throws ReflectiveOperationException;
        void consume(Intent intent) throws ReflectiveOperationException;
        Object pick(Object table) throws ReflectiveOperationException;
        void completePickup(Object table,Object actual) throws ReflectiveOperationException;
        Stack describe(Object stack) throws ReflectiveOperationException;
        List<Stack> grid(Object table) throws ReflectiveOperationException;
        default void collectGrid(Object table,List<Stack> grid) throws ReflectiveOperationException {
            for (Stack stack : grid) {
                if (stack.count>0) { throw failure("工作台剩余物品未收取"); }
            }
        }
        void insert(Object actualOutput) throws ReflectiveOperationException;
        void dirty() throws ReflectiveOperationException;
    }
    private static final class ReflectiveAccess implements Access {
        final Object player,world,bag;
        final String worldKey;
        final Class<?> playerType,stackType,inventoryType;
        final NearbyInventoryAdapter inventory;
        private Object stationTile;
        final String uuid;
        final int dimension;
        ReflectiveAccess(Object player,String worldKey)throws ReflectiveOperationException{
            if(!Class.forName("net.minecraft.entity.player.EntityPlayerMP").isInstance(player)){throw failure("加工需要真实服务端玩家");}
            this.player=player;this.worldKey=worldKey;
            world=field(player,"worldObj","field_70170_p");bag=field(player,"inventory","field_71071_by");
            playerType=Class.forName("net.minecraft.entity.player.EntityPlayer");stackType=Class.forName("net.minecraft.item.ItemStack");
            inventoryType=Class.forName("net.minecraft.inventory.IInventory");
            uuid=String.valueOf(call(player,new Class<?>[0],new Object[0],"getUniqueID","func_110124_au"));
            dimension=((Number)field(player,"dimension","field_71093_bK")).intValue();
            inventory=new NearbyInventoryAdapter(player,worldKey);
        }
        Endpoint endpoint(int slot){return Endpoint.player(worldKey,dimension,uuid,"player-main",1,slot);}
        @Override public void validate(Endpoint e)throws ReflectiveOperationException{
            if(field(player,"worldObj","field_70170_p")!=world || field(player,"inventory","field_71071_by")!=bag
                    || dimension!=e.dimension || ((Number)field(player,"dimension","field_71093_bK")).intValue()!=dimension
                    || Boolean.TRUE.equals(field(world,"isRemote","field_72995_K"))){throw failure("加工玩家世界上下文已变");}
            if(!Boolean.TRUE.equals(call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{e.x,e.y,e.z},"blockExists","func_72899_e"))){throw failure("工作台未加载");}
            Object block=call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{e.x,e.y,e.z},"getBlock","func_147439_a");
            if(!isCraftingBlock(block,world,e.x,e.y,e.z)){throw failure("请选择支持普通 3×3 合成的方块");}
            if(!InteractionReach.canReach(player,e.x,e.y,e.z)){throw failure("工作台未加载或超出实际触及范围");}
            if(!Boolean.TRUE.equals(call(player,new Class<?>[]{int.class,int.class,int.class,int.class,stackType},new Object[]{e.x,e.y,e.z,1,null},"canPlayerEdit","func_82247_a"))){throw failure("玩家无工作台操作权限");}
            if(!NativeBlockAccess.allowed(world,player,playerType,e.x,e.y,e.z)){throw failure("工作台所在领地拒绝玩家操作");}
            if(call(bag,new Class<?>[0],new Object[0],"getItemStack","func_70445_o")!=null){throw failure("光标非空，不能加工");}
            Object opened=field(player,"openContainer","field_71070_bA");Object normal=field(player,"inventoryContainer","field_71069_bz");
            if(opened!=normal){throw failure("服务端仍有其他容器打开");}
            stationTile=null;
            if(block!=staticField("net.minecraft.init.Blocks","crafting_table","field_150462_ai")){
                Object tile=call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{e.x,e.y,e.z},"getTileEntity","func_147438_o");
                if(tile==null||!"tconstruct.tools.logic.CraftingStationLogic".equals(tile.getClass().getName())
                        ||Boolean.TRUE.equals(call(tile,new Class<?>[0],new Object[0],"isInvalid","func_145837_r"))
                        ||!Integer.valueOf(10).equals(call(tile,new Class<?>[0],new Object[0],"getSizeInventory","func_70302_i_"))
                        ||!Boolean.TRUE.equals(call(tile,new Class<?>[]{playerType},new Object[]{player},"isUseableByPlayer","func_70300_a"))){
                    throw failure("合成站九宫格或操作权限无法核实");
                }
                stationTile=tile;
            }
            // 复用已认证的主背包布局和权限检查，不读取盔甲或Backhand副手。
            inventory.read(endpoint(0));
        }
        @Override public List<Stack> backpack()throws ReflectiveOperationException{
            List<Stack> result=new ArrayList<Stack>();
            for(int i=0;i<36;i++){
                NearbyInventoryAdapter.Observation slot=inventory.read(endpoint(i));
                result.add(new Stack(slot.item,(int)slot.count,slot.stackLimit,slot.slotLimit));
            }return result;
        }
        Object stack(Object inv,int index)throws ReflectiveOperationException{return call(inv,new Class<?>[]{int.class},new Object[]{index},"getStackInSlot","func_70301_a");}
        static Object copy(Object value,int count)throws ReflectiveOperationException{
            if(count==0){return null;}
            Object result=call(value,new Class<?>[0],new Object[0],"copy","func_77946_l");
            setField(result,count,"stackSize","field_77994_a");return result;
        }
        void put(Object inv,int slot,Object value)throws ReflectiveOperationException{call(inv,new Class<?>[]{int.class,stackType},new Object[]{slot,value},"setInventorySlotContents","func_70299_a");}
        @Override public Object persistentStation(){return stationTile;}
        @Override public List<Stack> stationGrid()throws ReflectiveOperationException{
            List<Stack> values=new ArrayList<>();
            // InventoryCraftingStation 将格号映射到 1 至 9。0 是派生结果，直接提取会触发扣料。
            for(int slot=1;slot<=9;slot++){values.add(describe(stack(stationTile,slot)));}
            return values;
        }
        private Object stationContainer(Endpoint at)throws ReflectiveOperationException{
            Object table=Class.forName("tconstruct.tools.inventory.CraftingStationContainer")
                    .getConstructor(Class.forName("net.minecraft.entity.player.InventoryPlayer"),stationTile.getClass(),
                            int.class,int.class,int.class).newInstance(bag,stationTile,at.x,at.y,at.z);
            if(field(table,"logic")!=stationTile||!WorkbenchTransaction.STATION_RESULT_SLOT.equals(resultSlotClass(table))
                    ||!Boolean.TRUE.equals(call(table,new Class<?>[]{playerType},new Object[]{player},"canInteractWith","func_75145_c"))){
                throw failure("匠魂合成站拒绝操作或结果槽不匹配");
            }
            return table;
        }
        @Override public void evacuate(GridReturn plan)throws ReflectiveOperationException{
            Object table=stationContainer(plan.station);
            Object matrix=field(table,"craftMatrix");
            if(!sameStacks(plan.original,grid(table))){throw failure("九宫格内容发生变化");}
            for(int i=0;i<plan.after.size();i++){
                Stack target=plan.after.get(i);
                if(target.count==plan.before.get(i).count){continue;}
                int source=0;
                while(source<9&&!target.item.equals(plan.original.get(source).item)){source++;}
                if(source==9||permittedLimit(i,copy(stack(matrix,source),target.count))<target.count){
                    throw failure("背包目标槽无法完整接收九宫格原物");
                }
            }
            for(int i=0;i<9;i++){
                if(plan.original.get(i).count==0){continue;}
                Object slot=call(table,new Class<?>[]{int.class},new Object[]{i+1},"getSlot","func_75139_a");
                if(field(slot,"inventory","field_75224_c")!=matrix
                        ||!Boolean.TRUE.equals(call(slot,new Class<?>[]{playerType},new Object[]{player},"canTakeStack","func_82869_a"))){
                    throw failure("合成站拒绝取回第 "+(i+1)+" 格");
                }
            }
            validate(plan.station);
            if(stationTile!=plan.tile||!sameStacks(plan.original,stationGrid())){throw failure("合成站现场已改变");}
            requireBag(plan.before,backpack());
            call(table,new Class<?>[0],new Object[0],"beginBatchCraftingUpdate");
            try{
                for(int i=0;i<9;i++){
                    Stack original=plan.original.get(i);
                    if(original.count==0){continue;}
                    if(!original.sameValue(describe(stack(matrix,i)))){throw failure("九宫格原物改变");}
                    Object taken=call(matrix,new Class<?>[]{int.class,int.class},new Object[]{i,original.count},"decrStackSize","func_70298_a");
                    if(!original.sameValue(describe(taken))||stack(matrix,i)!=null){throw failure("九宫格实取数量异常");}
                    insert(taken);
                }
            }finally{call(table,new Class<?>[0],new Object[0],"endBatchCraftingUpdate");}
        }
        @Override public Object executionTable(Endpoint at,Object preview)throws ReflectiveOperationException{
            if(stationTile==null){return preview;}
            Object table=stationContainer(at);
            if(grid(table).stream().anyMatch(s->s.count!=0)){throw failure("合成站九宫格重新出现物品，已停止合成");}
            return table;
        }
        @Override public void loadGrid(Object table,Object preview)throws ReflectiveOperationException{
            Object from=field(preview,"craftMatrix","field_75162_e"),to=field(table,"craftMatrix");
            call(table,new Class<?>[0],new Object[0],"beginBatchCraftingUpdate");
            try{
                for(int i=0;i<9;i++){
                    if(stack(to,i)!=null){throw failure("合成站输入格被占用");}
                    Object ingredient=stack(from,i);
                    if(ingredient!=null){put(to,i,copy(ingredient,1));}
                }
            }finally{call(table,new Class<?>[0],new Object[0],"endBatchCraftingUpdate");}
        }
        @Override public Object prepare(Intent intent)throws ReflectiveOperationException{
            return prepare(intent.station,intent.grid,Collections.emptyList());
        }
        @Override public Object prepare(Endpoint station,List<Integer> grid,List<Object> samples)throws ReflectiveOperationException{
            Class<?> bagType=Class.forName("net.minecraft.entity.player.InventoryPlayer"),worldType=Class.forName("net.minecraft.world.World");
            Object table=Class.forName("net.minecraft.inventory.ContainerWorkbench").getConstructor(bagType,worldType,int.class,int.class,int.class)
                    .newInstance(bag,world,station.x,station.y,station.z);
            // 匠魂的真实矩阵直写方块。试排只在独立普通九格进行，落盘后用真实站点再次核对并取出。
            if(stationTile==null&&!Boolean.TRUE.equals(call(table,new Class<?>[]{playerType},new Object[]{player},"canInteractWith","func_75145_c"))){throw failure("原生工作台拒绝操作");}
            Object matrix=field(table,"craftMatrix","field_75162_e");
            for(int i=0;i<9;i++){
                int from=grid.get(i);
                Object material=from<0?null:from<36?stack(bag,from):samples.get(from-36);
                Object isolated=copy(material,material==null?0:1);
                if(from>=36){
                    Object tag=field(material,"stackTagCompound","field_77990_d");
                    if(isolated==material||tag!=null&&tag==field(isolated,"stackTagCompound","field_77990_d")){
                        throw failure("仓储材料副本未与预览格隔离");
                    }
                }
                put(matrix,i,isolated);
            }
            return table;
        }
        @Override public List<Stack> previewReturns(Object table)throws ReflectiveOperationException{
            Object matrix=field(table,"craftMatrix","field_75162_e");
            List<Stack> returns=new ArrayList<Stack>();
            for (int i=0;i<9;i++) {
                Object material=stack(matrix,i);
                if (material==null) { continue; }
                Stack returned=previewReturn(material,stackType);
                if(returned!=null){returns.add(returned);}
            }
            return returns;
        }
        static Stack previewReturn(Object material,Class<?> stackType)throws ReflectiveOperationException {
            Object sample=copy(material,1);
            if(sample==material){throw failure("合成材料副本未隔离");}
            Object item=call(sample,new Class<?>[0],new Object[0],"getItem","func_77973_b");
            if(!Boolean.TRUE.equals(call(item,new Class<?>[]{stackType},new Object[]{sample},"hasContainerItem"))){return null;}
            if(isGtElectricTool(item,sample,stackType)){return previewElectricTool(item,sample,stackType);}
            Stack returned=describeReturn(call(item,new Class<?>[]{stackType},new Object[]{sample},"getContainerItem"));
            return returned.count>0?returned:null;
        }
        private static boolean isGtElectricTool(Object item,Object sample,Class<?> stackType)throws ReflectiveOperationException {
            for (Class<?> type=item.getClass();type!=null;type=type.getSuperclass()) {
                if ("gregtech.api.items.MetaGeneratedTool".equals(type.getName())) {
                    return WorkbenchTransaction.toolCandidateKey(describeStack(sample).item)!=null
                            && call(item,new Class<?>[]{stackType},new Object[]{sample},"getElectricStats")!=null;
                }
            }
            return false;
        }
        private static Stack previewElectricTool(Object item,Object sample,Class<?> stackType)throws ReflectiveOperationException {
            Class<?>[] stackArg={stackType};
            Object[] one={sample};
            Object stats=call(item,stackArg,one,"getToolStats");
            int wear=((Number)call(stats,new Class<?>[0],new Object[0],"getToolDamagePerContainerCraft")).intValue();
            Class<?> living=Class.forName("net.minecraft.entity.EntityLivingBase");
            // GT 电动工具先走真实供电接口，再在原生取出时掷耐久。本处只算两种可能，实际取出只掷一次。
            boolean powered=Boolean.TRUE.equals(call(item,new Class<?>[]{stackType,double.class,living},
                    new Object[]{sample,(double)wear,null},"use"));
            Stack unchangedWear=describeStack(sample);
            if (!powered||wear==0) { return unchangedWear; }
            long newWear=Math.addExact(((Number)call(item,stackArg,one,"getToolDamage")).longValue(),wear);
            call(item,new Class<?>[]{stackType,long.class},new Object[]{sample,newWear},"setToolDamage");
            if (newWear>=((Number)call(item,stackArg,one,"getToolMaxDamage")).longValue()) {
                Object broken=call(call(item,stackArg,one,"getToolStats"),stackArg,one,"getBrokenItem");
                Class<?> utility=Class.forName("gregtech.api.util.GTUtility");
                Object replacement=utility.getMethod("setStack",stackType,stackType).invoke(null,sample,broken);
                if (replacement==null) { sample=null; }
            }
            return unchangedWear.withAlternativeReturn(describeReturn(sample));
        }
        private static Stack describeReturn(Object returned)throws ReflectiveOperationException {
            if (returned!=null&&Boolean.TRUE.equals(call(returned,new Class<?>[0],new Object[0],"isItemStackDamageable","func_77984_f"))) {
                int damage=((Number)call(returned,new Class<?>[0],new Object[0],"getItemDamage","func_77960_j")).intValue();
                int maxDamage=((Number)call(returned,new Class<?>[0],new Object[0],"getMaxDamage","func_77958_k")).intValue();
                if (damage>maxDamage) { returned=null; }
            }
            return describeStack(returned);
        }
        Object resultSlot(Object table)throws ReflectiveOperationException{return call(table,new Class<?>[]{int.class},new Object[]{0},"getSlot","func_75139_a");}
        @Override public Stack result(Object table)throws ReflectiveOperationException{
            Object slot=resultSlot(table);
            if(!WorkbenchTransaction.nativeResultSlot(slot.getClass().getName())
                    || !Boolean.TRUE.equals(call(slot,new Class<?>[]{playerType},new Object[]{player},"canTakeStack","func_82869_a"))){throw failure("原生结果槽未认证或拒绝取出");}
            return describe(call(slot,new Class<?>[0],new Object[0],"getStack","func_75211_c"));
        }
        @Override public String resultSlotClass(Object table)throws ReflectiveOperationException{return resultSlot(table).getClass().getName();}
        @Override public void consume(Intent intent)throws ReflectiveOperationException{
            for(int i=0;i<36;i++){
                int remove=0;for(Integer source:intent.grid){if(source==i){remove++;}}
                if(remove>0){Object actual=stack(bag,i);Stack observed=describe(actual);
                    Object slot=Class.forName("net.minecraft.inventory.Slot").getConstructor(inventoryType,int.class,int.class,int.class).newInstance(bag,i,0,0);
                    if(!Boolean.TRUE.equals(call(slot,new Class<?>[]{playerType},new Object[]{player},"canTakeStack","func_82869_a"))){throw failure("背包材料槽拒绝取出");}
                    put(bag,i,copy(actual,observed.count-remove));}
            }
        }
        @Override public Object pick(Object table)throws ReflectiveOperationException{
            Object slot=resultSlot(table);Stack value=result(table);
            Object actual=call(slot,new Class<?>[]{int.class},new Object[]{value.count},"decrStackSize","func_75209_a");
            if(actual==null){throw failure("原生结果槽未返回物品");}
            return actual;
        }
        @Override public void completePickup(Object table,Object actual)throws ReflectiveOperationException{
            call(resultSlot(table),new Class<?>[]{playerType,stackType},new Object[]{player,actual},"onPickupFromSlot","func_82870_a");
        }
        @Override public Stack describe(Object value)throws ReflectiveOperationException{return describeStack(value);}
        private static Stack describeStack(Object value)throws ReflectiveOperationException{
            Map<String,Object> data=new PlayerInventoryReader().captureStack(value);
            return new Stack((String)data.get("identity"),((Number)data.get("count")).intValue(),((Number)data.get("stackLimit")).intValue(),64);
        }
        @Override public List<Stack> grid(Object table)throws ReflectiveOperationException{
            Object matrix=field(table,"craftMatrix","field_75162_e");List<Stack> result=new ArrayList<Stack>();
            for(int i=0;i<9;i++){result.add(describe(stack(matrix,i)));}return result;
        }
        @Override public void collectGrid(Object table,List<Stack> grid)throws ReflectiveOperationException{
            Object matrix=field(table,"craftMatrix","field_75162_e");
            for (int i=0;i<9;i++) {
                if (grid.get(i).count==0) { continue; }
                insert(stack(matrix,i));
                put(matrix,i,null);
            }
        }
        private int permittedLimit(int i,Object value)throws ReflectiveOperationException{
            Object slot=Class.forName("net.minecraft.inventory.Slot").getConstructor(inventoryType,int.class,int.class,int.class).newInstance(bag,i,0,0);
            if(!Boolean.TRUE.equals(call(slot,new Class<?>[]{stackType},new Object[]{value},"isItemValid","func_75214_a"))
                    ||!Boolean.TRUE.equals(call(bag,new Class<?>[]{int.class,stackType},new Object[]{i,value},"isItemValidForSlot","func_94041_b"))){
                throw failure("产物背包目标槽拒绝插入");
            }
            return ((Number)call(slot,new Class<?>[0],new Object[0],"getSlotStackLimit","func_75219_a")).intValue();
        }
        @Override public void insert(Object actualOutput)throws ReflectiveOperationException{
            Stack output=describe(actualOutput);int remaining=output.count;
            for(int pass=0;pass<2;pass++){
                for(int i=0;i<36 && remaining>0;i++){
                    Object old=stack(bag,i);Stack previous=describe(old);
                    if(!(pass==0?output.item.equals(previous.item):previous.item==null)){continue;}
                    if(previous.count>=Math.min(previous.slotLimit,output.stackLimit)){continue;}
                    int limit=permittedLimit(i,actualOutput);
                    int add=Math.min(remaining,Math.min(limit,output.stackLimit)-previous.count);
                    if(add>0){put(bag,i,copy(actualOutput,previous.count+add));remaining-=add;}
                }
            }
            if(remaining!=0){throw failure("真实结果无法完整收纳");}
        }
        @Override public void dirty()throws ReflectiveOperationException{
            if(stationTile!=null){call(stationTile,new Class<?>[0],new Object[0],"markDirty","func_70296_d");}
            call(bag,new Class<?>[0],new Object[0],"markDirty","func_70296_d");
            call(field(player,"inventoryContainer","field_71069_bz"),new Class<?>[0],new Object[0],"detectAndSendChanges","func_75142_b");
        }
    }
    private static Object staticField(String type,String...names)throws ReflectiveOperationException{return field(Class.forName(type),null,names);}
    private static Object field(Object owner,String...names)throws ReflectiveOperationException{return field(owner.getClass(),owner,names);}
    private static Object field(Class<?> type,Object owner,String...names)throws ReflectiveOperationException{
        for(Class<?> current=type;current!=null;current=current.getSuperclass()){
            for(String name:names){try{Field found=current.getDeclaredField(name);found.setAccessible(true);return found.get(owner);}catch(NoSuchFieldException absent){/* 本地MCP/SRG别名。 */}}
        }throw new NoSuchFieldException(names[0]);
    }
    private static void setField(Object owner,int value,String...names)throws ReflectiveOperationException{
        for(String name:names){try{Field found=owner.getClass().getField(name);found.setInt(owner,value);return;}catch(NoSuchFieldException absent){/* 本地MCP/SRG别名。 */}}
        throw new NoSuchFieldException(names[0]);
    }
    private static Object call(Object owner,Class<?>[] types,Object[] args,String...names)throws ReflectiveOperationException{
        for(String name:names){try{Method found=owner.getClass().getMethod(name,types);return found.invoke(owner,args);}catch(NoSuchMethodException absent){/* 本地MCP/SRG别名。 */}}
        throw new NoSuchMethodException(names[0]);
    }
    private static ReflectiveOperationException failure(String message){return new ReflectiveOperationException(message);}
}
