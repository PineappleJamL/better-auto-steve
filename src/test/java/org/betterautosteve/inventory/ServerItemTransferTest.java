package org.betterautosteve.inventory;

import java.lang.reflect.Proxy;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.betterautosteve.inventory.GenericInventoryPort.Value;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 专服只接收经握手校验的单槽动作，写入仍须经过单人的双端即时核对。 */
public final class ServerItemTransferTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final Endpoint LAST=Endpoint.doubleChest("world",180,5,63,6,1,53);
    private static final Endpoint INPUT=Endpoint.inventory("world",180,5,63,6,54,4,3);
    private static int checks;
    private ServerItemTransferTest(){}
    public static void main(String[] args)throws Exception {
        List<String> candidates=Arrays.asList("ore","canonical","unrelated");
        check(ServerItemTransfer.authorized("ore","canonical",candidates).equals(Arrays.asList("ore","canonical")),
                "只认原物品和 GT 预览实际生成的身份");
        check(ServerItemTransfer.authorized("ore","ore",candidates).equals(Collections.singletonList("ore")),
                "客户端增加任意身份不能改变原生投料结果");
        try{ServerItemTransfer.authorized("ore","outside",candidates);throw new AssertionError("归一化不在同槽候选");}
        catch(ServerItemTransfer.Blocked expected){checks++;}
        try{ServerItemTransfer.authorized("ore","canonical",Collections.singletonList("canonical"));throw new AssertionError("缺少原料身份");}
        catch(ServerItemTransfer.Blocked expected){checks++;}
        Access rejected=new Access();rejected.bag[15]=ore(3);
        rejected.record=intent->{
            check(intent.source.slot==15&&intent.target.slot==4&&intent.sourceBefore==3&&intent.targetBefore==0&&intent.count==2,
                    "写前应有本次实际背包格、机器格、数量和双方前态");
            throw new java.io.UncheckedIOException(new java.io.IOException("fixture"));
        };
        try{rejected.move(INPUT,2,true);throw new AssertionError("无持久记录不能拆栈");}
        catch(java.io.UncheckedIOException expected){check(rejected.writes==0&&rejected.takes==0,"写前失败保留实物");}
        Access preview=new Access();preview.bag[0]=ore(3);
        try{preview.move(INPUT,1,true,Collections.singletonList("canonical"));throw new AssertionError("未确认原物品");}
        catch(ServerItemTransfer.Blocked expected){check(preview.takes==0&&preview.writes==0,"不合规候选不可先拆栈");}
        check(preview.move(INPUT,2,true,candidates)==2&&"ore".equals(preview.machine[4].item),
                "普通机器多候选没有自行替换原物品的权限");
        preview.machine[4]=new Value("canonical",2,64,64);
        rejectFeed(preview,candidates);
        splitFeed(candidates);
        deepStorage();
        temporaryStorage();
        inputCleanup();
        cleanupLayout();
        Access a=new Access();
        a.machine[53]=ore(25);a.bag[34]=ore(62);a.bag[35]=other();
        check(a.move(LAST,7,false)==2&&a.machine[53].count==23&&a.bag[34].count==64
                &&a.bag[0]==null&&a.bag[35].item.equals("private"),"双箱后半最后一槽优先合堆并按实际数量回执");
        check(a.move(LAST,7,false)==7&&a.machine[53].count==16&&a.bag[0].count==7,"只扣本次需要的数量");
        a.machine[4]=ore(61);
        check(a.move(INPUT,6,true)==3&&a.machine[4].count==64&&a.bag[0].count==4,"按真实机器余量投料");
        reject(a,INPUT,true);
        a.machine[4]=other();
        reject(a,INPUT,true);
        check(a.move(INPUT,1,false)==0&&a.writes==3,"异种物品不覆盖、不提取");
        a.machine[4]=null;a.denyInsert=true;
        reject(a,INPUT,true);a.denyInsert=false;
        a.denyExtract=true;reject(a,LAST,false);a.denyExtract=false;
        a.hide=true;reject(a,LAST,false);a.hide=false;
        Access hiddenEmpty=new Access();hiddenEmpty.hide=true;reject(hiddenEmpty,LAST,false);
        check(hiddenEmpty.takes==0,"无权读取的空槽不能被当成允许等待的输出");
        a.denied=true;reject(a,LAST,false);a.denied=false;
        a.virtual=true;reject(a,INPUT,true);a.virtual=false;
        check(a.writes==3&&a.takes==3,"拒绝访问、错误方向、不可见或虚拟槽均不得写");
        a.mutate=true;reject(a,LAST,false);
        check(a.takes==4&&a.writes==3,"原生拆栈回调改写其他槽后结果不明，不能继续写或再扣一次");
        Access full=new Access();
        java.util.Arrays.fill(full.bag,other());full.machine[53]=ore(2);
        full.record=intent->{throw new AssertionError("无空间时不得进入写前记录");};
        try{full.move(LAST,1,false);throw new AssertionError("背包已满");}
        catch(ServerItemTransfer.Blocked expected){
            check(expected instanceof ServerItemTransfer.NoSpace,"取料、收货缺位必须能独立辨认");
        }
        full.machine[4]=ore(2);
        try{full.cleanup(2);throw new AssertionError("清理满包");}
        catch(ServerItemTransfer.Blocked expected){
            check(expected instanceof ServerItemTransfer.NoSpace,"清槽尚未写入，须允许安全腾位");
        }
        try{full.move(INPUT,1,true);throw new AssertionError("没有原料");}
        catch(ServerItemTransfer.Blocked expected){
            check(expected.getClass()==ServerItemTransfer.Blocked.class,"缺料不能归为背包缺位");
        }
        reject(full,INPUT,true);
        check(full.takes==0,"背包满或材料不足必须明确停止，不得先扣物品");
        System.out.println("ServerItemTransferTest: "+checks+" checks passed");
    }
    private static void cleanupLayout()throws Exception {
        Access ordinary=new Access();
        check(!ServerStockReader.nativeCleanup(new GenericInventoryPort(ordinary,"world"),INPUT),"普通输入必须核验真实提取许可");
        Basic gt=new Basic();
        check(ServerStockReader.nativeInput(gt,gt,Basic.class,INPUT),"已核实的 GT 实体输入必须走原生窗口");
        check(!ServerStockReader.nativeInput(gt,gt,Basic.class,INPUT.inventorySlot(54,6,3)),"输出槽不能伪装为已核实的原生输入");
        try{ServerStockReader.nativeInput(gt,gt,Basic.class,INPUT.inventorySlot(55,4,3));throw new AssertionError("布局变化");}
        catch(ReflectiveOperationException expected){checks++;}
        try{ServerStockReader.nativeInput(gt,new Basic(),Basic.class,INPUT);throw new AssertionError("机器归属不符");}
        catch(ReflectiveOperationException expected){checks++;}
    }
    public static final class Basic {
        public int getInputSlot(){return 4;}
        public int getOutputSlot(){return 6;}
        public int getSizeInventory(){return 54;}
        public Object getBaseMetaTileEntity(){return this;}
    }
    private static void inputCleanup()throws Exception {
        Access a=new Access();
        a.machine[4]=ore(7);a.bag[0]=ore(62);a.bag[35]=other();
        a.record=intent->check(intent.kind==org.betterautosteve.task.TaskSession.Kind.INPUT_CLEANUP
                &&intent.source.sameInventorySlot(INPUT)&&intent.sourceBefore==7&&intent.target.slot==1
                &&intent.count==7&&a.takes==0,"清槽应先记录原输入槽和能完整接收的背包槽");
        check(a.cleanup(7)==7&&a.machine[4]==null&&a.bag[0].equals(ore(62))&&a.bag[1].equals(ore(7))
                &&a.bag[35].equals(other())&&a.takes==1&&a.writes==1,"取回旧输入保留背包已有份额");
        Access full=new Access();
        Arrays.fill(full.bag,other());full.machine[4]=ore(7);
        rejectCleanup(full);full.bag[0]=ore(62);
        check(full.cleanup(7)==2&&full.machine[4].equals(ore(5))&&full.bag[0].equals(ore(64)),"仅按实际空间清理并回执");
        Access after=new Access(){
            @Override public boolean sameFrozenContents(Object first,Object last){return java.util.Objects.equals(first,last);}
            @Override public boolean extractAllowed(Object inventory,Endpoint e,Object raw){throw new AssertionError("清槽终读不能要求再次取出");}
            @Override public Object stack(Object inventory,int slot){
                if(slot!=4){throw new AssertionError("清槽终读不能扫描其它槽");}
                return super.stack(inventory,slot);
            }
        };
        after.machine[4]=ore(5);
        GenericInventoryPort port=new GenericInventoryPort(after,"world");
        check(ServerStockReader.cleanedInput(port,INPUT).count==5,"不要求新提取许可即可核对已清槽位余量");
        after.machine[4]=null;
        check(ServerStockReader.cleanedInput(port,INPUT).count==0,"清空后仍应核对原槽");
        Access revoked=new Access(){
            int probes;
            @Override public int[] accessible(Object inventory,int side,int size){
                return ++probes==1?new int[]{4}:new int[0];
            }
        };
        try{ServerStockReader.cleanedInput(new GenericInventoryPort(revoked,"world"),INPUT);throw new AssertionError("终读期间槽位已隐藏");}
        catch(ReflectiveOperationException expected){checks++;}
        after.virtual=true;
        try{ServerStockReader.cleanedInput(port,INPUT);throw new AssertionError("不能改读虚拟槽");}
        catch(ReflectiveOperationException expected){checks++;}
        after.virtual=false;after.denied=true;
        try{ServerStockReader.cleanedInput(port,INPUT);throw new AssertionError("不能越权终读输入槽");}
        catch(ReflectiveOperationException expected){checks++;}
        Access denied=new Access();
        denied.machine[4]=other();
        rejectCleanup(denied);
        denied.machine[4]=ore(8);rejectCleanup(denied);
        denied.machine[4]=ore(6);rejectCleanup(denied);
        denied.machine[4]=ore(7);denied.denyExtract=true;rejectCleanup(denied);
        denied.denyExtract=false;denied.denied=true;rejectCleanup(denied);
        denied.denied=false;denied.virtual=true;rejectCleanup(denied);
        denied.virtual=false;denied.record=intent->denied.denyExtract=true;rejectCleanup(denied);
        denied.denyExtract=false;denied.record=intent->{throw new IllegalStateException("写前失败");};
        try{denied.cleanup(7);throw new AssertionError("清槽记录失败不得拆栈");}
        catch(IllegalStateException expected){check("写前失败".equals(expected.getMessage())&&denied.takes==0,"清槽保留写前屏障");}
        Access changed=new Access();changed.machine[4]=ore(7);changed.mutate=true;changed.bag[35]=other();
        try{changed.cleanup(7);throw new AssertionError("拆栈后异常不得继续");}
        catch(ReflectiveOperationException expected){
            check(!(expected instanceof ServerItemTransfer.Blocked)&&changed.takes==1&&changed.writes==0,"拆栈后变化须保留未知结果");
        }
    }
    private static void rejectCleanup(Access a)throws Exception {
        try{a.cleanup(7);throw new AssertionError("无库存许可或空间不得清理");}
        catch(ReflectiveOperationException expected){check(a.takes==0&&a.writes==0,"清槽拒绝时禁止写入");}
    }
    private static void temporaryStorage()throws Exception {
        Access a=new Access();
        a.bag[0]=ore(9);a.bag[22]=ore(3);a.bag[35]=other();
        a.machine[53]=ore(2);
        a.record=intent->check(intent.kind==org.betterautosteve.task.TaskSession.Kind.DEPOSIT
                &&intent.source.slot==22&&intent.count==3&&intent.target.slot==53&&intent.sourceReserved==0
                &&a.takes==0,"暂存必须在拆栈前记录选中整栈和原仓储槽");
        Access partial=new Access();
        partial.bag[0]=ore(9);partial.bag[22]=ore(3);partial.machine[53]=ore(62);
        partial.record=intent->check(intent.source.slot==22&&intent.sourceBefore==3&&intent.sourceReserved==1
                &&intent.target.slot==53&&intent.targetBefore==62&&intent.count==2&&partial.takes==0,
                "部分暂存的写前记录须保留未移动份额");
        rejectStow(partial,2,22,2,12);
        rejectStow(partial,2,22,3,11);
        rejectStow(partial,4,22,3,12);
        rejectStow(partial,0,22,3,12);
        check(partial.stow(2,22,3,12)==2&&partial.bag[22].equals(ore(1))&&partial.bag[0].equals(ore(9))
                &&partial.machine[53].equals(ore(64))&&partial.takes==1&&partial.writes==1,
                "只暂存本次份额，原槽留一件，其他槽不动");
        rejectStow(a,3,-1,3,12);
        rejectStow(a,3,36,3,12);
        rejectStow(a,3,22,3,11);
        rejectStow(a,3,0,3,12);
        rejectStow(a,3,35,3,12);
        a.bag[22]=ore(2);a.bag[0]=ore(10);
        rejectStow(a,3,22,3,12);
        a.bag[22]=ore(3);a.bag[0]=ore(9);
        a.machine[53]=ore(62);rejectStow(a,3,22,3,12);
        a.machine[53]=other();rejectStow(a,3,22,3,12);
        a.machine[53]=ore(2);a.denyInsert=true;rejectStow(a,3,22,3,12);a.denyInsert=false;
        Access locked=new Access(){
            @Override public boolean extractAllowed(Object inventory,Endpoint e,Object raw){return inventory!=machine;}
        };
        locked.bag[22]=ore(3);rejectStow(locked,3,22,3,3);rejectStow(locked,2,22,3,3);
        check(a.stow(3,22,3,12)==3&&a.bag[22]==null&&a.bag[0].count==9&&a.bag[35].equals(other())
                &&a.machine[53].count==5&&a.takes==1&&a.writes==1,"只暂存选中槽整栈，不动前面的同种私人份额");
        Access changed=new Access();
        changed.bag[22]=ore(3);changed.record=intent->changed.bag[0]=ore(1);
        rejectStow(changed,3,22,3,3);
        Access revoked=new Access();
        revoked.bag[22]=ore(3);revoked.record=intent->revoked.denyExtract=true;
        rejectStow(revoked,3,22,3,3);
        Access failed=new Access();
        failed.bag[22]=ore(3);failed.record=intent->{throw new IllegalStateException("写前日志不可用");};
        try{failed.stow(3,22,3,3);throw new AssertionError("暂存写前日志失败后不得继续");}
        catch(IllegalStateException expected){
            check("写前日志不可用".equals(expected.getMessage())&&failed.takes==0&&failed.writes==0,"无日志不得拆栈");
        }
    }
    private static void rejectStow(Access a,long amount,int index,int count,long total)throws Exception {
        try{a.stow(amount,index,count,total);throw new AssertionError("不允许暂存失效份额");}
        catch(ReflectiveOperationException|IllegalArgumentException rejected){
            check(a.takes==0&&a.writes==0,"失效份额或无权限仓储不能先拆栈");
        }
    }
    private static void deepStorage()throws Exception {
        Endpoint source=Endpoint.inventory("world",180,5,63,6,54,1,-1);
        Access a=new Access(){
            @Override public int limit(Object owner){return owner==machine?Integer.MAX_VALUE:64;}
            @Override public Value describe(Object raw,int limit){
                if(raw==null){return super.describe(null,limit);}
                Value value=(Value)raw;
                return new Value(value.item,value.count,value.stackLimit,limit);
            }
            @Override public boolean sameFrozenContents(Object first,Object last){return first==last;}
            @Override public Object resolveRemote(Endpoint at)throws ReflectiveOperationException{return resolve(at);}
            @Override public boolean passiveRemoteScope(Object owner,Endpoint at){return owner==machine;}
        };
        a.machine[1]=new Value("ore",130,64,Integer.MAX_VALUE);
        GenericInventoryPort remote=new GenericInventoryPort(a,"world",false,true);
        List<Integer> slots=Arrays.asList(1,2);
        check(ServerStockReader.items(remote,source,slots,new java.util.LinkedHashMap<>(),item->null).get(1).count==130,
                "远读保留抽屉底层总量，空槽也按外部库存容量核验");
        a.record=intent->check(intent.sourceBefore==130&&intent.sourceLimit==Integer.MAX_VALUE&&intent.count==64,
                "写前记录区分仓储总量与单次携带量");
        check(a.move(source,130,false)==64&&a.machine[1].count==66&&a.bag[0].count==64,
                "深储一次只搬一栈，剩余实物留在原槽");
        check(ServerStockReader.items(new GenericInventoryPort(a,"world"),source,slots,new java.util.LinkedHashMap<>(),
                item->null).get(1).count==66,"到站搬运回执保留超栈剩余量");
        a.record=intent->{};
        a.denyExtract=true;
        reject(a,source,false);
        check(a.takes==1&&a.writes==1,"禁取深储不得扣料");
    }
    private static void reject(Access a,Endpoint point,boolean input)throws Exception {
        try{a.move(point,1,input);throw new AssertionError("应当在未确认操作前失败");}
        catch(ReflectiveOperationException expected){checks++;}
    }
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
    private static Value ore(int n){return new Value("ore",n,64,64);}
    private static Value other(){return new Value("private",1,1,64);}
    private static void rejectFeed(Access access,List<String> candidates)throws Exception {
        int takes=access.takes,writes=access.writes;
        try{access.move(INPUT,1,true,candidates);throw new AssertionError("不允许合并未核实余量");}
        catch(ReflectiveOperationException expected){check(access.takes==takes&&access.writes==writes,"错误余量必须在拆栈前拒绝");}
    }
    private static void splitFeed(List<String> candidates)throws Exception {
        try(URLClassLoader loader=GenericInventoryVirtualNativeTest.fixture(Files.createTempDirectory(Paths.get("build"),"server-feed-"))){
            Object gt=loader.loadClass("gregtech.api.metatileentity.BaseMetaTileEntity").getConstructor().newInstance();
            Class<?> stack=loader.loadClass("net.minecraft.item.ItemStack"),item=loader.loadClass("net.minecraft.item.Item");
            Object oreItem=item.getConstructor().newInstance();
            Access a=new Access(){
                @Override public Object resolve(Endpoint e)throws ReflectiveOperationException {
                    Object owner=super.resolve(e);return owner==machine?gt:owner;
                }
                @Override public int size(Object owner){return super.size(owner==gt?machine:owner);}
                @Override public Object stack(Object owner,int slot){return super.stack(owner==gt?machine:owner,slot);}
                @Override public Object copy(Object raw,int count){
                    Value value=describe(raw,64);
                    try{return stack.getConstructor(item,int.class,int.class).newInstance(oreItem,count,"canonical".equals(value.item)?42:1);}
                    catch(ReflectiveOperationException error){throw new AssertionError(error);}
                }
                @Override public Value describe(Object raw,int limit){
                    if(!stack.isInstance(raw)){return super.describe(raw,limit);}
                    try{
                        int damage=stack.getField("itemDamage").getInt(raw);
                        return new Value(damage==42?"canonical":"ore",stack.getField("stackSize").getInt(raw),64,limit);
                    }catch(ReflectiveOperationException error){throw new AssertionError(error);}
                }
                @Override public void put(Object owner,int slot,Object raw){
                    if(owner!=gt){throw new AssertionError("投料目标错误");}
                    super.put(machine,slot,describe(raw,64));
                }
                @Override public boolean extractAllowed(Object owner,Endpoint slot,Object raw){
                    return owner==bag&&"ore".equals(describe(raw,64).item)&&super.extractAllowed(owner,slot,raw);
                }
                @Override public boolean insertAllowed(Object owner,Endpoint slot,Object raw){
                    // GT 5.09.54.275 的 CommonMetaTileEntity.canInsertItem 先比对余量身份。
                    Value addition=describe(raw,64),current=machine[slot.slot];
                    return owner==gt&&(current==null||current.item.equals(addition.item)&&addition.count<=3)
                            &&super.insertAllowed(owner,slot,raw);
                }
            };
            a.bag[0]=ore(2);a.bag[1]=ore(4);a.bag[35]=other();
            check(a.move(INPUT,5,true,candidates)==2&&a.bag[0]==null&&a.machine[4].equals(new Value("canonical",2,64,64)),
                    "首批按原生 GT 规则归一化");
            rejectFeed(a,Collections.singletonList("ore"));
            a.denyInsert=true;rejectFeed(a,candidates);a.denyInsert=false;
            a.denyExtract=true;rejectFeed(a,candidates);a.denyExtract=false;
            a.machine[4]=new Value("unrelated",2,64,64);rejectFeed(a,candidates);
            a.machine[4]=ore(2);rejectFeed(a,candidates);
            a.machine[4]=new Value("canonical",2,64,64);
            check(a.move(INPUT,3,true,candidates)==3&&a.machine[4].equals(new Value("canonical",5,64,64))
                    &&a.bag[1].equals(ore(1))&&a.bag[35].equals(other())&&a.takes==2&&a.writes==2,
                    "第二背包槽续投到同一归一化余量，回执只计增量，私人余量不动");
        }
    }
    private static class Access implements GenericInventoryPort.Access {
        final Value[] machine=new Value[54],bag=new Value[36];
        java.util.function.Consumer<org.betterautosteve.task.TransferIntent> record=intent->{};
        int takes,writes;
        boolean denied,denyInsert,denyExtract,hide,virtual,mutate;
        long move(Endpoint point,long count,boolean input)throws Exception {
            return move(point,count,input,input?Collections.singletonList("ore"):Collections.emptyList());
        }
        long move(Endpoint point,long count,boolean input,List<String> candidates)throws Exception {
            GenericInventoryPort port=new GenericInventoryPort(this,"world");
            return ServerItemTransfer.move(port,adapter(port),PLAYER,point,"ore",count,input,candidates,point==INPUT,record);
        }
        long cleanup(long amount)throws Exception {
            GenericInventoryPort port=new GenericInventoryPort(this,"world");
            return ServerItemTransfer.cleanup(port,adapter(port),PLAYER,INPUT,"ore",amount,record);
        }
        long stow(long amount,int index,int count,long total)throws Exception {
            GenericInventoryPort port=new GenericInventoryPort(this,"world");
            return ServerItemTransfer.stow(port,adapter(port),PLAYER,LAST,"ore",amount,index,count,total,record);
        }
        private InventoryLogisticsAdapter adapter(GenericInventoryPort port){
            InventoryLogisticsAdapter.Access unsupported=(InventoryLogisticsAdapter.Access)Proxy.newProxyInstance(
                    getClass().getClassLoader(),new Class<?>[]{InventoryLogisticsAdapter.Access.class},
                    (proxy,method,args)->{throw new AssertionError("不得退回旧库存分支");});
            return new InventoryLogisticsAdapter(unsupported,"world",port);
        }
        public Object resolve(Endpoint e)throws ReflectiveOperationException {
            if(denied||e.dimension!=180||e.playerUuid!=null&&!PLAYER.equals(e.playerUuid)){throw new ReflectiveOperationException("已拒绝");}
            return e.playerUuid==null?machine:bag;
        }
        public int size(Object inventory){return ((Value[])inventory).length;}
        public int limit(Object inventory){return 64;}
        public int[] accessible(Object inventory,int side,int size){
            return java.util.stream.IntStream.range(0,hide&&inventory==machine?53:size).toArray();
        }
        public Object stack(Object inventory,int slot){return ((Value[])inventory)[slot];}
        public Value describe(Object raw,int limit){return raw==null?new Value(null,0,64,limit):(Value)raw;}
        public int virtualSlot(Object inventory){return virtual&&inventory==machine?4:-1;}
        public Value describeVirtual(Object raw,int limit){return Value.virtual("circuit",limit);}
        public Object freeze(Object raw){return raw;}
        public boolean stable(Object guard){return true;}
        public Object copy(Object raw,int count){return ((Value)raw).withCount(count);}
        public boolean extractAllowed(Object inventory,Endpoint e,Object raw){return !denyExtract;}
        public boolean insertAllowed(Object inventory,Endpoint e,Object raw){return !denyInsert;}
        public Object decr(Object inventory,int slot,int count){
            Value[] values=(Value[])inventory;
            Value from=values[slot];takes++;
            values[slot]=from.count==count?null:from.withCount(from.count-count);
            if(mutate){bag[35]=null;}
            return from.withCount(count);
        }
        public void put(Object inventory,int slot,Object raw){writes++;((Value[])inventory)[slot]=(Value)raw;}
        public void dirty(Object inventory){}
    }
}
