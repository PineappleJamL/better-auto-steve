package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 纯库存原生端口边界；假端口不证明真实XP/事件或实机兼容。 */
public final class InventoryLogisticsAdapterTest {
    private static int checks;
    private InventoryLogisticsAdapterTest() { }
    public static void main(String[] args)throws Exception {
        gtMoves();readAndMoves();lateChanges();unknownWrites();boundaries();capacityAndShapes();unrelatedStackLimit();sourceGoals();craftStockProof();inputCleanup();
        System.out.println("InventoryLogisticsAdapterTest: "+checks+" checks passed");
    }
    private static void inputCleanup()throws Exception {
        Fake allowed=new Fake();allowed.furnace[0]=new Raw("residue",3);
        new InventoryLogisticsAdapter(allowed,"world").transfer(intent(TaskSession.Kind.INPUT_CLEANUP,"residue",3,input(),bag(0),3,0,0),
                config(),before(allowed),reserved(allowed,0),"episode",2);
        check(allowed.furnace[0]==null&&allowed.bag[0].count==3,"退料只依赖明确输入绑定且完整取回");
        Fake forbidden=new Fake();forbidden.furnace[2]=new Raw("product",2);
        reject(()->new InventoryLogisticsAdapter(forbidden,"world").transfer(intent(TaskSession.Kind.INPUT_CLEANUP,"product",2,output(),bag(0),2,0,0),
                config(),before(forbidden),reserved(forbidden,0),"episode",2),"清理授权不能从输出槽取货");
        check(forbidden.furnace[2].count==2&&forbidden.bag[0]==null,"拒绝时不改产物和背包");
    }
    private static void unrelatedStackLimit()throws Exception {
        Fake f=new Fake();f.bag[0]=new Raw("ore",2);f.bag[35]=new Raw("dynamic-unrelated",1);
        f.bag[35].limit=3;
        InventoryLogisticsAdapter adapter=new InventoryLogisticsAdapter(f,"world");
        adapter.transfer(intent(TaskSession.Kind.FEED,"ore",1,bag(0),input(),2,0,0),config(),before(f),reserved(f,0),"episode",2);
        check(f.furnace[0].count==1&&f.bag[35].count==1,"无关背包物品的自定义上限不应阻止熔炉投料");
    }
    private static void craftStockProof()throws Exception {
        Fake f=new Fake();f.chest[0]=new Raw("ore",3);f.insert=false;
        InventoryLogisticsAdapter adapter=new InventoryLogisticsAdapter(f,"world");
        List<TaskRuntime.Slot> observed=adapter.pollSourceSlots(Arrays.asList(chest()),null);
        check(adapter.pollCraftStockAllowed(observed).size()==1,"旧箱来源资格不依赖目标背包容量或插入");
        f.take=false;
        check(adapter.pollCraftStockAllowed(observed).isEmpty(),"原生取料门拒绝时不统计旧箱中的材料");
        check(f.decrements==0&&f.puts==0,"旧箱来源资格检查不执行搬运");
    }
    private static void sourceGoals()throws Exception {
        Fake f=new Fake();f.chest[0]=new Raw("ingot",3);f.bag[35]=new Raw("private",1);
        InventoryLogisticsAdapter adapter=new InventoryLogisticsAdapter(f,"world");
        adapter.transfer(intent(TaskSession.Kind.SOURCE_COLLECT,"ingot",2,chest(),bag(0),3,0,0),config(),before(f),reserved(f,0),"episode",2);
        check(f.chest[0].count==1&&f.bag[0].count==2&&f.bag[35].count==1,"来源成品实际取入背包且保持全双端守恒");
        Fake rejected=new Fake();rejected.furnace[2]=new Raw("ingot",2);
        reject(()->new InventoryLogisticsAdapter(rejected,"world").transfer(intent(TaskSession.Kind.SOURCE_COLLECT,"ingot",2,output(),bag(0),2,0,0),config(),before(rejected),reserved(rejected,0),"episode",2),"SOURCE收货不能借OUTPUT许可访问未配来源");
        check(rejected.decrements==0&&rejected.puts==0,"错误SOURCE角色在真实写前拒绝");
    }
    private static void gtMoves()throws Exception {
        Fake read=new Fake();read.gt[5]=new Raw("ore",1);read.gt[6]=new Raw("ingot",3);
        InventoryLogisticsAdapter observer=new InventoryLogisticsAdapter(read,"world");
        check(observer.read(gt(6,0)).count==3,"GT真实输出6旧货可直接读取");
        check(read.descriptions==1,"GT只描述当前目标库存，不查询加工状态");
        for(boolean full:new boolean[]{false,true}) {
            Fake f=new Fake();f.gt[6]=new Raw("ingot",full?2:5);f.bag[35]=new Raw("private",1);
            InventoryLogisticsAdapter adapter=new InventoryLogisticsAdapter(f,"world");
            adapter.transfer(intent(TaskSession.Kind.COLLECT,"ingot",2,gt(6,0),bag(0),full?2:5,0,0),gtConfig(),before(f),reserved(f,0),"episode",2);
            check(f.gt[6]==null?full:f.gt[6].count==3,"GT原库存全取清空/部分拆栈守恒");
            check(f.nativeDecrements==1&&f.decrements==0&&f.pickups==0,"GT只走自身Base库存拆栈，不伪造原版XP事件");
            check(f.bag[0].count==2&&f.bag[35].item.equals("private"),"GT收货保留36背包及私人物品");
        }
        Fake feed=new Fake();feed.bag[0]=new Raw("ore",3);feed.gt[5]=new Raw("ore",1);
        new InventoryLogisticsAdapter(feed,"world").transfer(intent(TaskSession.Kind.FEED,"ore",2,bag(0),gt(5,1),3,1,1),gtConfig(),before(feed),reserved(feed,1),"episode",2);
        check(feed.gt[5].count==3&&feed.bag[0].count==1,"GT输入5合堆实际量，不消费私人1");
        for(boolean permission:new boolean[]{false,true}) {
            Fake f=new Fake();f.gt[6]=new Raw("ingot",3);f.gt[7]=new Raw("other",1);
            f.mutateAt="validateSecond";f.mutate=()->{if(permission){f.gtPermission=new Object();}else{f.gt[7].count++;}};
            reject(()->new InventoryLogisticsAdapter(f,"world").transfer(intent(TaskSession.Kind.COLLECT,"ingot",2,gt(6,0),bag(0),3,0,0),gtConfig(),before(f),reserved(f,0),"episode",2),"第二端背包回调不能改已验证GT源权限或非目标槽");
            check(f.nativeDecrements==0&&f.puts==0,"第二端回调漂移在第一次写入前拒绝");
        }
        for(int kind=0;kind<4;kind++) {
            Fake f=new Fake();f.gt[6]=new Raw("ingot",3);f.gt[7]=new Raw("other",1);final int selected=kind;
            f.mutateAt="validateFinal";f.mutate=()->{if(selected==0){f.gt[7].count++;}else if(selected==1){f.gt[0]=new Raw("other",1);}else{f.gtPermission=new Object();}};
            InventoryLogisticsAdapter adapter=new InventoryLogisticsAdapter(f,"world");
            reject(()->adapter.transfer(intent(TaskSession.Kind.COLLECT,"ingot",2,gt(6,0),bag(0),3,0,0),gtConfig(),before(f),reserved(f,0),"episode",2),"GT晚非目标槽或权限变化拒绝");
            check(f.nativeDecrements==0&&f.puts==0,"GT首次写前失败保持零搬运");
        }
        for(int kind=0;kind<4;kind++) {
            Fake f=new Fake();f.gt[6]=new Raw("ingot",3);f.gtFailure=kind;
            InventoryLogisticsAdapter adapter=new InventoryLogisticsAdapter(f,"world");
            TransferIntent tx=intent(TaskSession.Kind.COLLECT,"ingot",2,gt(6,0),bag(0),3,0,0);
            reject(()->adapter.transfer(tx,gtConfig(),before(f),reserved(f,0),"episode",2),"GT拆栈少取/多取/异常/晚漂移均未知");
            check(adapter.needsRescan()&&adapter.hasAttemptEvidence(),"GT失败保留pending相关原始证据");
            int writes=f.puts,calls=f.nativeDecrements;
            reject(()->adapter.transfer(tx,gtConfig(),before(f),reserved(f,0),"episode",3),"GT未知搬运不重发");
            check(writes==f.puts&&calls==f.nativeDecrements,"GT没有第二次库存动作");
        }
        Fake unified=new Fake();unified.bag[0]=new Raw("ore",2);unified.unify=true;
        InventoryLogisticsAdapter adapter=new InventoryLogisticsAdapter(unified,"world");
        reject(()->adapter.transfer(intent(TaskSession.Kind.FEED,"ore",2,bag(0),gt(5,1),2,0,0),gtConfig(),before(unified),reserved(unified,0),"episode",2),"GT setter归一化改变身份不发布回执");
        check(adapter.needsRescan()&&adapter.hasAttemptEvidence(),"GT归一化未知不盲目回滚");
        for(Endpoint invalid:new Endpoint[]{gt(0,1),gt(5,0),gt(6,1),gt(7,0)}) {
            Fake f=new Fake();reject(()->new InventoryLogisticsAdapter(f,"world").read(invalid),"GT只授权5/top与6/bottom");
            check(f.validations==0,"GT不支持槽在读世界前拒绝");
        }
    }
    private static void readAndMoves()throws Exception {
        Fake f=new Fake();f.furnace[0]=new Raw("ore",2);f.furnace[2]=new Raw("ingot",5);
        InventoryLogisticsAdapter a=new InventoryLogisticsAdapter(f,"world");
        TaskRuntime.Slot read=a.read(output());check(read.item.equals("ingot")&&read.count==5,"原输出旧货可读，无配方或进度前置");
        f.bag[0]=new Raw("ore",5);TransferIntent feed=intent(TaskSession.Kind.FEED,"ore",2,bag(0),input(),5,2,3);
        a.transfer(feed,config(),before(f),reserved(f,3),"episode",2);
        check(f.bag[0].count==3&&f.furnace[0].count==4,"运行中的已有同料input0可合堆，私人3保持");
        for(boolean full:new boolean[]{false,true}) {
            Fake old=new Fake();old.furnace[2]=new Raw("ingot",full?2:5);old.bag[1]=new Raw("ingot",4);
            InventoryLogisticsAdapter adapter=new InventoryLogisticsAdapter(old,"world");
            TransferReceipt receipt=adapter.transfer(intent(TaskSession.Kind.COLLECT,"ingot",2,output(),bag(1),full?2:5,4,0),config(),before(old),reserved(old,0),"episode",2);
            check(receipt.sourceAfter==(full?0:3)&&old.bag[1].count==6,"没有FEED也可收匹配旧输出并保留私人目标4");
            check(old.decrements==1&&old.pickups==1&&old.pickedSlot==old.createdSlot,"同SlotFurnace拆栈与pickup各一次");
            check(full?old.furnace[2]==null:old.furnace[2].count==3,"原生全取清槽/部分原地拆栈均守恒");
            check(!adapter.needsRescan(),"全部终检后才清unknown");
        }
        Fake chest=new Fake();chest.chest[0]=new Raw("ore",3);
        InventoryLogisticsAdapter ch=new InventoryLogisticsAdapter(chest,"world");
        ch.transfer(intent(TaskSession.Kind.TAKE,"ore",2,chest(),bag(0),3,0,0),config(),before(chest),reserved(chest,0),"episode",2);
        check(chest.chest[0].count==1&&chest.bag[0].count==2,"普通单箱TAKE保留");
        TransferIntent deposit=intent(TaskSession.Kind.DEPOSIT,"ore",2,bag(0),chest(),2,1,0);
        check(ch.temporaryStorageAllowed(deposit,config(),before(chest),reserved(chest,0),"episode",null),"旧箱可按相同许可暂存");
        chest.rejectReverse=true;
        check(!ch.temporaryStorageAllowed(deposit,config(),before(chest),reserved(chest,0),"episode",null),"旧仓禁止抽取则不可暂存");
        try{
            ch.pollTemporaryStorage(deposit,config(),before(chest),reserved(chest,0),"episode",3);
            throw new AssertionError("旧仓禁止取出时不能写入");
        }catch(InventoryLogisticsAdapter.StorageRejectedException expected){
            check(chest.chest[0].count==1&&chest.bag[0].count==2&&!ch.needsRescan(),"旧仓拒绝暂存无副作用");
        }
        ch.transfer(deposit,config(),before(chest),reserved(chest,0),"episode",3);
        check(chest.chest[0].count==3&&chest.bag[0]==null,"普通DEPOSIT保留");
        Fake untouched=new Fake();untouched.furnace[0]=new Raw("ore",2);untouched.furnace[2]=new Raw("ingot",1);
        InventoryLogisticsAdapter pure=new InventoryLogisticsAdapter(untouched,"world");pure.read(output());
        check(untouched.descriptions==1,"只序列化所选output2，不读取或描述燃料物品/其它机器运行数据");
    }
    private static void lateChanges()throws Exception {
        for(int kind=0;kind<14;kind++) {
            Fake f=new Fake();f.bag[0]=new Raw("ore",5);final int k=kind;
            f.mutate=()->{
                if(k==0){f.bag[35]=new Raw("late",1);}else if(k==1){f.furnace[2]=new Raw("late",1);}
                else if(k==2){f.bag[0].count--;}else if(k==3){f.bag[0].identity++;}
                else if(k==4){f.allowed=false;}else if(k==5){f.cursor=true;}else if(k==6){f.open=true;}
                else if(k==7){f.side[0]=1;}else if(k==8){f.tile=new Object();}
                else if(k==9){f.bag[0].limit=1;}else if(k==10){f.loaded=false;}
                else if(k==11){f.lastCopy.item="wrong";}else if(k==12){f.bag[1]=new Raw("private",1);}else{f.bag[35].limit=1;}
            };
            if(kind==13){f.bag[35]=new Raw("reserved",1);}
            f.mutateAt=kind==12?"describe":"validateFinal";
            List<Stack> baseline=before(f);List<Integer> reserved=reserved(f,3);
            reject(()->new InventoryLogisticsAdapter(f,"world").transfer(intent(TaskSession.Kind.FEED,"ore",2,bag(0),input(),5,0,3),config(),baseline,reserved,"episode",2),"晚变化拒绝："+kind);
            check(f.puts==0&&f.decrements==0,"首写之前停止："+kind);
        }
        Fake read=new Fake();read.furnace[2]=new Raw("ingot",1);read.mutateAt="describe";read.mutate=()->read.furnace[0]=new Raw("late",1);
        reject(()->new InventoryLogisticsAdapter(read,"world").read(output()),"只读所选槽也保护同物理原库存不被晚回调改变");
        Fake corrupt=new Fake();corrupt.bag[0]=new Raw("ore",5);corrupt.corruptCopy=true;
        reject(()->new InventoryLogisticsAdapter(corrupt,"world").transfer(intent(TaskSession.Kind.FEED,"ore",2,bag(0),input(),5,0,3),config(),before(corrupt),reserved(corrupt,3),"episode",2),"复制身份失真拒绝");
        check(corrupt.puts==0,"失真副本不写");
    }
    private static void unknownWrites()throws Exception {
        for(int kind=0;kind<7;kind++) {
            Fake f=new Fake();f.furnace[2]=new Raw("ingot",5);f.failure=kind;
            InventoryLogisticsAdapter a=new InventoryLogisticsAdapter(f,"world");
            TransferIntent collect=intent(TaskSession.Kind.COLLECT,"ingot",2,output(),bag(0),5,0,0);
            List<Stack> base=before(f);List<Integer> reserved=reserved(f,0);
            reject(()->a.transfer(collect,config(),base,reserved,"episode",2),"取出/事件/放入/通知未知："+kind);
            check(a.needsRescan()&&a.hasAttemptEvidence(),"未知保留原生证据："+kind);
            int writes=f.puts,calls=f.decrements,pickups=f.pickups;
            reject(()->a.transfer(collect,config(),base,reserved,"episode",3),"未知不重发："+kind);
            check(f.puts==writes&&f.decrements==calls&&f.pickups==pickups,"没有第二次物品或XP动作："+kind);
        }
        for(int kind=4;kind<7;kind++) {
            Fake f=new Fake();f.bag[0]=new Raw("ore",5);f.failure=kind;
            InventoryLogisticsAdapter a=new InventoryLogisticsAdapter(f,"world");TransferIntent feed=intent(TaskSession.Kind.FEED,"ore",2,bag(0),input(),5,0,3);
            List<Stack> base=before(f);List<Integer> privateCounts=reserved(f,3);
            reject(()->a.transfer(feed,config(),base,privateCounts,"episode",2),"普通投料写入失败仍待确认");
            check(a.needsRescan(),"普通投料异常不回滚");int calls=f.puts;
            reject(()->a.transfer(feed,config(),base,privateCounts,"episode",3),"普通投料未知不重发");
            check(f.puts==calls,"普通投料没有第二次库存写");
        }
    }
    private static void capacityAndShapes()throws Exception {
        Fake capacity=new Fake();capacity.furnace[2]=new Raw("ingot",2);capacity.bag[0]=new Raw("ingot",1);capacity.bag[0].limit=1;
        reject(()->new InventoryLogisticsAdapter(capacity,"world").transfer(intent(TaskSession.Kind.COLLECT,"ingot",2,output(),bag(0),2,1,0),config(),before(capacity),reserved(capacity,0),"episode",2),"真实目标堆叠上限低于intent通用64时拒绝");
        check(capacity.puts==0&&capacity.decrements==0,"容量不足在native拆栈之前停止");
        Fake privateSource=new Fake();privateSource.bag[0]=new Raw("ore",5);
        reject(()->new InventoryLogisticsAdapter(privateSource,"world").transfer(intent(TaskSession.Kind.FEED,"ore",2,bag(0),input(),5,0,2),config(),before(privateSource),reserved(privateSource,3),"episode",2),"pending预留与完整私人基线必须一致");
        check(privateSource.puts==0,"不能借降低pending预留消费私人材料");
        for(Endpoint invalid:new Endpoint[]{Endpoint.block("world",0,1,4,0,"minecraft-furnace",1,1,0),
                Endpoint.block("world",0,1,4,0,"minecraft-furnace",1,0,0),Endpoint.block("world",0,1,4,0,"arbitrary-machine",1,0,1),
                Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,36),
                Endpoint.block("other",0,1,4,0,"minecraft-furnace",1,2,0)}) {
            Fake f=new Fake();reject(()->new InventoryLogisticsAdapter(f,"world").read(invalid),"未知物理或燃料/副手端点拒绝");
            check(f.validations==0,"未知端点不先访问世界");
        }
        Fake wrongRead=new Fake();wrongRead.furnace[2]=new Raw("ingot",1);wrongRead.mutateAt="validateFinal";wrongRead.mutate=()->wrongRead.furnace[2]=new Raw("different",1);
        // read只调用两次validate；在第二次验证修改当前被读槽仍不能返回旧库存。
        wrongRead.validations=1;
        reject(()->new InventoryLogisticsAdapter(wrongRead,"world").read(output()),"最终验证改变所选槽不发布旧观察");
    }
    private static void boundaries()throws Exception {
        for(int kind=0;kind<8;kind++) {
            Fake f=new Fake();f.furnace[2]=new Raw("ingot",2);List<Stack> baseline=before(f);List<Integer> reserves=reserved(f,0);
            TaskConfiguration cfg=config();TransferIntent tx=intent(TaskSession.Kind.COLLECT,"ingot",2,output(),bag(0),2,0,0);
            if(kind==0){baseline.remove(35);}else if(kind==1){reserves.set(1,1);}else if(kind==2){f.bag[35]=new Raw("late",1);}
            else if(kind==3){f.insert=false;}else if(kind==4){f.take=false;}else if(kind==5){f.extract=false;}
            else if(kind==6){cfg=new TaskConfiguration("world",2,cfg.bindings);}else{tx=intent(TaskSession.Kind.TAKE,"ingot",2,output(),bag(0),2,0,0);}
            final TaskConfiguration selected=cfg;final TransferIntent transfer=tx;
            reject(()->new InventoryLogisticsAdapter(f,"world").transfer(transfer,selected,baseline,reserves,"episode",2),"完整作用域/权限拒绝："+kind);
            check(f.decrements==0&&f.puts==0,"前置拒绝零写："+kind);
        }
        Fake full=new Fake();full.furnace[2]=new Raw("ingot",2);full.bag[0]=new Raw("ingot",63);
        reject(()->new InventoryLogisticsAdapter(full,"world").transfer(intent(TaskSession.Kind.COLLECT,"ingot",1,output(),bag(0),2,63,0),config(),before(full),reserved(full,0),"other",2),"错误代次拒绝");
        Fake f=new Fake();InventoryLogisticsAdapter adapter=new InventoryLogisticsAdapter(f,"world");Throwable[] error={null};
        Thread thread=new Thread(()->{try{adapter.read(input());}catch(Throwable denied){error[0]=denied;}});thread.start();thread.join();
        check(error[0] instanceof ReflectiveOperationException&&f.validations==0,"非owner在线程操作前拒绝");
        check(f.forbidden==0,"端口无timer/fuel/recipe入口");
    }
    private static List<Stack> before(Fake f){List<Stack> values=new ArrayList<Stack>();for(Raw raw:f.bag){values.add(describe(raw,64));}return values;}
    private static List<Integer> reserved(Fake f,int source){List<Integer> values=new ArrayList<Integer>();for(int i=0;i<36;i++){values.add(i==0?source:f.bag[i]==null?0:f.bag[i].count);}return values;}
    private static Stack describe(Raw raw,int limit){return new Stack(raw==null?null:raw.item,raw==null?0:raw.count,raw==null?64:raw.limit,limit);}
    private static TransferIntent intent(TaskSession.Kind kind,String item,int count,Endpoint from,Endpoint to,int source,int target,int reserved){return new TransferIntent("task","snapshot",1,"action",1,"episode",1,kind,item,count,from,to,source,target,64,64,reserved,0);}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot);}
    private static Endpoint input(){return Endpoint.block("world",0,1,4,0,"minecraft-furnace",1,0,1);}
    private static Endpoint output(){return Endpoint.block("world",0,1,4,0,"minecraft-furnace",1,2,0);}
    private static Endpoint chest(){return Endpoint.block("world",0,0,4,0,"minecraft-chest",1,0,-1);}
    private static Endpoint gt(int slot,int side){return Endpoint.block("world",0,2,4,0,"gregtech-steam-furnace-bronze",1,slot,side);}
    private static TaskConfiguration gtConfig(){List<TaskConfiguration.Binding> bindings=new ArrayList<TaskConfiguration.Binding>();
        for(TaskConfiguration.Binding old:config().bindings){Endpoint endpoint=old.role==TaskConfiguration.Role.INPUT?gt(5,1):old.role==TaskConfiguration.Role.OUTPUT?gt(6,0):old.endpoint;
            bindings.add(new TaskConfiguration.Binding(old.stepNodeId,old.role,endpoint));}return new TaskConfiguration("world",1,bindings);}
    private static TaskConfiguration config(){List<TaskConfiguration.Binding> b=new ArrayList<TaskConfiguration.Binding>();
        b.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,chest()));b.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.DEPOSIT,chest()));
        b.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.INPUT,input()));b.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.OUTPUT,output()));
        for(int i=0;i<36;i++){b.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.BACKPACK,bag(i)));}return new TaskConfiguration("world",1,b);}
    private static final class Raw {String item;int count,limit=64,identity;Raw(String item,int count){this.item=item;this.count=count;}}
    private static final class Guard {final Raw raw;final String item;final int count,limit,identity;Guard(Raw r){raw=r;item=r.item;count=r.count;limit=r.limit;identity=r.identity;}boolean unchanged(){return item.equals(raw.item)&&count==raw.count&&limit==raw.limit&&identity==raw.identity;}}
    private static final class Fake implements InventoryLogisticsAdapter.Access {
        final Raw[] bag=new Raw[36],furnace=new Raw[3],chest=new Raw[27],gt=new Raw[8];Object tile=new Object(),originalTile=tile,gtPermission=new Object();
        int[] side={0};boolean allowed=true,loaded=true,cursor,open,insert=true,take=true,extract=true,corruptCopy;
        int puts,decrements,pickups,validations,descriptions,forbidden,failure=-1,nativeDecrements,gtFailure=-1;boolean unify;String mutateAt="";Runnable mutate;Raw lastCopy;Object createdSlot,pickedSlot;
        void callback(String at){if(mutate!=null&&mutateAt.equals(at)){Runnable call=mutate;mutate=null;call.run();}}
        public long nanoTime(){return 0;}
        public Object inventory(Endpoint e)throws ReflectiveOperationException{validations++;callback(validations==2?"validateSecond":validations>2?"validateFinal":"validate");if(!loaded||!allowed||cursor||open){throw new ReflectiveOperationException("context");}return e.playerUuid!=null?bag:e.adapter.equals("minecraft-chest")?chest:e.adapter.equals("gregtech-steam-furnace-bronze")?gt:furnace;}
        public Object[] slots(Object inv){return (Object[])inv;}
        public int slotCount(Object inv){return inv==bag?36:inv==chest?27:inv==gt?8:3;}
        public int limit(Object inv){return 64;}
        public Stack describe(Object value,int limit){descriptions++;callback("describe");return InventoryLogisticsAdapterTest.describe((Raw)value,limit);}
        public Object freeze(Object value){return value==null?null:new Guard((Raw)value);}
        public boolean stable(Object guard){return guard==null||((Guard)guard).unchanged();}
        public Object freezeLimit(Object value,int expected){Raw raw=(Raw)value;if("dynamic-unrelated".equals(raw.item)){throw new AssertionError("不应认证无关物品的容量");}return new Object[]{raw,expected,raw.item,raw.identity};}
        public boolean stableLimit(Object guard){Object[] saved=(Object[])guard;Raw raw=(Raw)saved[0];return raw.limit==(Integer)saved[1]&&raw.item.equals(saved[2])&&raw.identity==(Integer)saved[3];}
        public Object copy(Object value,int count){if(count==0){return null;}Raw raw=(Raw)value;lastCopy=new Raw(corruptCopy?"wrong":raw.item,count);lastCopy.limit=raw.limit;lastCopy.identity=raw.identity;return lastCopy;}
        public boolean equivalent(Object a,Object b){if(a==null||b==null){return a==b;}Raw x=(Raw)a,y=(Raw)b;return x.item.equals(y.item)&&x.count==y.count&&x.identity==y.identity&&x.limit==y.limit;}
        public Object sideGuard(Object inv,Endpoint e){if(e.adapter.equals("minecraft-furnace")){side=new int[]{e.slot};return side.clone();}return null;}
        public boolean sideStable(Object inv,Endpoint e,Object guard){return guard==null||Arrays.equals(side,(int[])guard);}
        public boolean permitted(Object from,Object to,TransferIntent tx,Object subject){return allowed&&take&&insert&&extract;}
        boolean rejectReverse;
        public boolean craftSourceAllowed(Object inventory,Endpoint endpoint,Object subject){return !rejectReverse&&allowed&&take&&extract;}
        public boolean context(Object inv,Endpoint e){return loaded&&allowed&&!cursor&&!open&&tile==originalTile;}
        public Object inventoryGuard(Object inv,Endpoint e){return inv==gt?gtPermission:null;}
        public boolean inventoryStable(Object inv,Endpoint e,Object guard){return inv!=gt||gtPermission==guard;}
        public Object outputSlot(Object inventory){createdSlot=new Object();return createdSlot;}
        public boolean outputStable(Object slot,Object inventory){return slot==createdSlot&&inventory==furnace;}
        public Object decr(Object slot,int count)throws ReflectiveOperationException{decrements++;pickedSlot=slot;Raw raw=furnace[2],picked;
            if(raw.count==count){picked=raw;furnace[2]=null;}else{raw.count-=count;picked=new Raw(raw.item,count);picked.limit=raw.limit;picked.identity=raw.identity;}
            if(failure==0){throw new ReflectiveOperationException("decr");}return picked;}
        public void pickup(Object slot,Object actual)throws ReflectiveOperationException{pickups++;pickedSlot=slot;if(failure==1){throw new ReflectiveOperationException("pickup");}if(failure==2){((Raw)actual).item="mutated";}if(failure==3){bag[35]=new Raw("late",1);}}
        public Object decrInventory(Object inv,int slot,int count)throws ReflectiveOperationException{nativeDecrements++;Raw value=gt[slot];int taken=count+(gtFailure==0?-1:gtFailure==1?1:0);Raw result=new Raw(value.item,taken);value.count-=taken;if(value.count==0){gt[slot]=null;}if(gtFailure==2){throw new ReflectiveOperationException("gt decr");}if(gtFailure==3){bag[35]=new Raw("late",1);}return result;}
        public void put(Object inv,int slot,Object value)throws ReflectiveOperationException{puts++;((Object[])inv)[slot]=value;if(inv==gt&&unify&&value!=null){((Raw)value).item="unified";}if(failure==4){throw new ReflectiveOperationException("put");}}
        public void dirty(Object source,Object target)throws ReflectiveOperationException{if(failure==5){throw new ReflectiveOperationException("dirty");}if(failure==6){furnace[0]=new Raw("late",1);}}
    }
    private interface Operation {void run()throws Exception;}
    private static void reject(Operation op,String message)throws Exception{checks++;try{op.run();}catch(ReflectiveOperationException|IllegalArgumentException expected){return;}throw new AssertionError(message);}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
