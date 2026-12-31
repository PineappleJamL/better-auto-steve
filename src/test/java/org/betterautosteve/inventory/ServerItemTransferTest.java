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
        reject(full,LAST,false);
        reject(full,INPUT,true);
        check(full.takes==0,"背包满或材料不足必须明确停止，不得先扣物品");
        System.out.println("ServerItemTransferTest: "+checks+" checks passed");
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
            InventoryLogisticsAdapter.Access unsupported=(InventoryLogisticsAdapter.Access)Proxy.newProxyInstance(
                    getClass().getClassLoader(),new Class<?>[]{InventoryLogisticsAdapter.Access.class},
                    (proxy,method,args)->{throw new AssertionError("不得退回旧库存分支");});
            return ServerItemTransfer.move(port,new InventoryLogisticsAdapter(unsupported,"world",port),PLAYER,point,"ore",count,input,candidates,point==INPUT,record);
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
