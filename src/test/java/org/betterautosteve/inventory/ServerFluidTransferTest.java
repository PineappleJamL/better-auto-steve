package org.betterautosteve.inventory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.betterautosteve.client.FluidCarrierPlan;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime.FluidCarrierSelection;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 双端机器双罐、余液返还和禁止误选其它载体的独立回归。 */
public final class ServerFluidTransferTest {
    private static final String WATER="5:water:null";
    private static final Stack EMPTY=new Stack(null,0,64,64);
    private static int checks;
    private ServerFluidTransferTest(){}

    public static void main(String[] args)throws Exception {
        ServerFluidTransfer.Recovery sourceRecovery=new ServerFluidTransfer.Recovery(()->{},false);
        ServerFluidTransfer.Recovery outputRecovery=new ServerFluidTransfer.Recovery(()->{},true);
        check(sourceRecovery.needsReceiver(8000,144),"储罐现货超过缺口仍须借容器，不能按产物增长跳过");
        check(!outputRecovery.needsReceiver(2000,1000)&&outputRecovery.needsReceiver(1000,1000),"仅普通收货增长优先复核产量");
        List<Stack> cells=new ArrayList<>(Collections.nCopies(36,EMPTY));
        cells.set(0,new Stack("A",1,64,64));cells.set(1,new Stack("B",1,64,64));
        check(ServerFluidTransfer.reservedCarriers(cells,Collections.singletonMap("A",1L)).equals(Collections.singleton("A")),
                "整件 A 预留时不能先排 A，B 仍可用");
        cells.set(3,new Stack("A",2,64,64));
        List<Integer> slots=ServerFluidTransfer.protectedSlots(cells,Collections.singletonMap("A",2L));
        check(slots.size()==36&&slots.get(0)==1&&slots.get(3)==1&&slots.get(1)==0,
                "换装按整件预留跨槽分配，不占用另一种载体");
        check(ServerFluidTransfer.reservedCarriers(cells,Collections.singletonMap("A",2L)).isEmpty(),
                "按同身份全部背包槽汇总，多出的一件可以搬运");
        check(ServerFluidTransfer.reservedCarriers(cells,Collections.singletonMap("A",3L)).contains("A"),
                "保留恰等于全背包库存时不能用该载体");
        try{
            ServerFluidTransfer.reservedCarriers(cells,Collections.singletonMap("A",4L));
            throw new AssertionError("预约后整件消失时须在搬运前停止");
        }catch(ServerFluidTransfer.Blocked blocked){check(blocked.getMessage().contains("A × 1"),"应报告缺料数量");}
        cleanup();
        Access access=new Access();
        GenericFluidPort port=new GenericFluidPort(access,"world");
        check(ServerFluidTransfer.limit(port.capture(access.address,WATER,true),300,true)==300,"注液只认输入罐余量");
        try{ServerFluidTransfer.limit(port.capture(access.address,WATER,true),2000,true);throw new AssertionError("输入容量不足不先注一半");}
        catch(ServerFluidTransfer.Blocked expected){check(!(expected instanceof ServerFluidTransfer.NoSpace),"输入罐容量不足不能转为背包腾位");}
        check(ServerFluidTransfer.limit(port.capture(access.address,WATER,false),2000,false)==50,"取液只认输出罐存量");
        check(ServerFluidTransfer.limit(port.capture(access.address,WATER,false),20,false)==20,"不能超过本轮需求");
        GenericFluidPort.Observation output=port.capture(access.address,WATER,false);
        check(ServerFluidTransfer.noCarrier(output,20,false,false,-1)==0,"实查后新增液体只回报零写入，不能擅自扩大许可");
        try{ServerFluidTransfer.noCarrier(output,50,false,false,-1);throw new AssertionError("尚无新增实物，不得掩盖载体不足");}
        catch(ServerFluidTransfer.Blocked expected){checks++;}
        try{ServerFluidTransfer.noCarrier(port.capture(access.address,WATER,true),20,true,false,-1);throw new AssertionError("注入请求不可扩大或重试");}
        catch(ServerFluidTransfer.Blocked expected){check(!(expected instanceof ServerFluidTransfer.NoSpace),"真实缺载体不能变为缺空间");}
        ServerFluidTransfer.verifyDelta(output,Arrays.asList(access.input,new Tank(null,null,0,1000)),-50);
        try{
            ServerFluidTransfer.verifyDelta(output,Arrays.asList(new Tank("water","null",650,1000),access.output),-50);
            throw new AssertionError("总量守恒不能掩盖抽错同液输入罐");
        }catch(IllegalStateException expected){checks++;}
        access.output=new Tank(null,null,0,1000);
        check(ServerFluidTransfer.limit(port.capture(access.address,WATER,false),2000,false)==0,"输出空不能拿输入液");
        access.allowed=false;
        check(ServerFluidTransfer.limit(port.capture(access.address,WATER,false),2000,false)==0,"GT 空输出暂不可抽时仍应等待");
        access.allowed=true;
        access.output=new Tank("water","tag",500,1000);
        check(ServerFluidTransfer.limit(port.capture(access.address,WATER,false),2000,false)==0,"同名异标签不能混用");
        access.directed=false;
        try{ServerFluidTransfer.limit(port.capture(access.address,WATER,true),100,true);throw new AssertionError("未知输入不得猜罐");}
        catch(IllegalStateException expected){checks++;}
        access.directed=true;access.allowed=false;
        try{ServerFluidTransfer.limit(port.capture(access.address,WATER,true),100,true);throw new AssertionError("未授权不得注液");}
        catch(IllegalStateException expected){checks++;}

        Stack source=new Stack("carrier",2,64,64),filled=new Stack("filled",1,64,64);
        List<Stack> bag=new ArrayList<>(Collections.nCopies(36,source));
        FluidCarrierSelection split=new FluidCarrierSelection(new Stack("carrier",1,64,64),100,100,false,true,true,filled);
        check(!space(bag,split,false),"没有返还位置不能拆栈");
        bag.set(7,new Stack("other",1,64,64));
        check(!space(bag,split,false),"不可借异物品格");
        bag.set(7,filled);
        check(space(bag,split,false),"合法现有满载栈可接收");
        FluidCarrierSelection drain=new FluidCarrierSelection(new Stack("carrier",1,64,64),100,100,false,true,true,
                null,new Stack("empty",1,64,64),true,true);
        check(!space(bag,drain,true),"注液拆栈必须预留返还位置");
        FluidCarrierSelection returned=new FluidCarrierSelection(new Stack("chlorine",1,64,64),1000,1000,
                true,true,true,null,new Stack("empty",1,64,64),true,true);
        bag.set(0,new Stack("empty",56,64,64));bag.set(1,new Stack("empty",60,64,64));bag.set(35,new Stack("chlorine",8,64,64));
        check(space(bag,returned,true),"36 格满时允许同身份空单元接收返还物");
        FluidCarrierSelection half=new FluidCarrierSelection(new Stack("chlorine",1,64,64),500,1000,
                true,true,true,null,new Stack("empty",1,64,64),false,true);
        check(!space(bag,half,true),"余液未明确排空，不能预借空载体合堆容量");
        bag.set(0,new Stack("empty-other-tag",56,64,64));bag.set(1,new Stack("empty",64,64,64));
        check(!space(bag,returned,true),"不能以其它标签或已满单元堆代替空位");
        bag.set(7,EMPTY);
        check(space(bag,drain,true),"可用空位支持拆栈返还");
        deniedMerge();
        joint(true,false);
        joint(false,false);
        joint(true,true);
        System.out.println("ServerFluidTransferTest: "+checks+" checks");
    }

    private static boolean space(List<Stack> bag,FluidCarrierSelection selection,boolean input)throws Exception {
        FluidCarrierPlan choice=FluidCarrierPlan.choose(bag,Collections.emptyMap(),selection.amountMb,input,
                (slot,maximum)->selection.empty.item.equals(bag.get(slot).item)?selection:null);
        if(choice.slot>=0){return true;}
        Access access=new Access();
        GenericFluidPort.Observation seen=new GenericFluidPort(access,"world").capture(access.address,WATER,input);
        try{
            ServerFluidTransfer.noCarrier(seen,selection.amountMb,input,choice.noSpace,choice.keepSlot);
            throw new AssertionError("已有载体却无位置时必须说明缺位");
        }catch(ServerFluidTransfer.NoSpace expected){
            check(input?expected.keepSlot==-1:expected.keepSlot>=0&&selection.empty.item.equals(bag.get(expected.keepSlot).item),
                    "取液缺空间携带实查槽，注液不额外锁槽");
            return false;
        }
    }

    private static void deniedMerge()throws Exception {
        Joint access=new Joint(true);
        Collections.fill(access.bag,new Stack("other",1,64,64));
        access.bag.set(0,new Stack("filled",2,64,64));
        access.bag.set(9,new Stack("empty",60,64,64));
        Address point=new Address("world",180,10,68,11,3);
        GenericFluidTransfer transfer=new GenericFluidTransfer(access);
        GenericFluidTransfer.Direction input=GenericFluidTransfer.Direction.CARRIER_TO_TANK;
        try{ServerFluidTransfer.prepare(transfer,"task",point,input,0,WATER,50);throw new AssertionError("满包拒绝合堆须可腾位");}
        catch(ServerFluidTransfer.NoSpace expected){check(expected.keepSlot==-1&&access.writes==0,"写前合堆拒绝无写入");}
        access.denyQuery=true;
        try{ServerFluidTransfer.prepare(transfer,"task",point,input,0,WATER,50);throw new AssertionError("异常不能当作可腾位");}
        catch(IllegalStateException expected){check("权限读取异常".equals(expected.getMessage())&&access.writes==0,"权限查询异常原样上报");}
        access.denyQuery=false;
        access.bag.set(7,EMPTY);
        check(ServerFluidTransfer.prepare(transfer,"task",point,input,0,WATER,50).carrierSlot==7,"已有空格直接返还");
    }

    private static void cleanup()throws Exception {
        Access access=new Access();
        GenericFluidPort port=new GenericFluidPort(access,"world");
        try{
            ServerStockReader.cleanup(port,access.address,true);
            throw new AssertionError("未知物理输入罐不能借输出罐");
        }catch(ReflectiveOperationException expected){checks++;}
        access.inputProved=true;
        GenericFluidPort.Observation observed=ServerStockReader.cleanup(port,access.address,true);
        check(observed.tanks.get(0)==access.input&&observed.tanks.get(1)==access.output,
                "同液双罐仅核实输入罐，不能将输出量相加");
        check(ServerFluidTransfer.cleanupAmount(observed,WATER,700)==700,"只取原输入实物");
        check(ServerFluidTransfer.cleanupAmount(observed,WATER,400,700,-1000)==400,"按需求只取回 400 mB，保留 300 mB");
        for(int[] args:new int[][]{{400,600,-1000},{400,700,1000},{400,700,-900},{750,700,-1000},{400,0,-1000}}){
            try{ServerFluidTransfer.cleanupAmount(observed,WATER,args[0],args[1],args[2]);throw new AssertionError("实量、分罐、容量或整罐权限变化");}
            catch(ServerFluidTransfer.Blocked expected){checks++;}
        }
        try{ServerFluidTransfer.cleanupAmount(observed,WATER,750);throw new AssertionError("不能把同液输出算入输入");}
        catch(ServerFluidTransfer.Blocked expected){checks++;}
        try{ServerFluidTransfer.cleanupAmount(observed,"5:water:tag",700);throw new AssertionError("不同标签不能抽取");}
        catch(ServerFluidTransfer.Blocked expected){checks++;}
        access.mutate=true;
        try{ServerStockReader.cleanup(port,access.address,true);throw new AssertionError("实体核验回调期间改罐必须拒绝");}
        catch(ReflectiveOperationException expected){checks++;}
    }

    private static void joint(boolean fill,boolean invalidate)throws Exception {
        Path folder=Files.createTempDirectory(Files.createDirectories(Paths.get("build")),"server-fluid-");
        Endpoint anchor=Endpoint.player("world",180,"00000000-0000-0000-0000-000000000001",NearbyInventoryAdapter.BACKPACK,1,0);
        Address point=new Address("world",180,10,68,11,3);
        Joint access=new Joint(fill);
        GenericFluidTransfer transfer=new GenericFluidTransfer(access);
        GenericFluidTransfer.Direction direction=fill?GenericFluidTransfer.Direction.CARRIER_TO_TANK:GenericFluidTransfer.Direction.TANK_TO_CARRIER;
        GenericFluidTransfer.Request request=transfer.prepare("task","snapshot","action","episode",1,0,0,0,point,
                direction,0,WATER,50,Collections.nCopies(36,0));
        ServerFluidTransfer.Journal pending=new ServerFluidTransfer.Journal(folder,anchor,"task",request.toData());
        Path file;
        try(java.util.stream.Stream<Path> files=Files.list(folder)){file=files.findFirst().get();}
        try{
            check(SerialRuntimeJournal.needsReview(file,"world"),"写前必须留下未确认记录");
            if(invalidate){
                Files.delete(file);
                try{transfer.execute(request,pending);throw new AssertionError("未找到写前记录时必须拒绝");}
                catch(java.io.IOException expected){check(access.writes==0,"不可触碰罐体或载体");}
                return;
            }
            GenericFluidTransfer.Result result=transfer.execute(request,pending);
            check(result.confirmed&&result.actualMb==50&&access.writes==1,"一件一回执");
            check(access.volume==(fill?100:0)&&access.bag.get(0).item.equals(fill?"empty":"filled"),"背包与原罐联合守恒");
            pending.finish(result.evidence);
            check(!SerialRuntimeJournal.needsReview(file,"world"),"真实回执确认后关闭原动作");
            try{pending.requireDurablePending(request.toData());throw new AssertionError("已确认请求不能再用");}
            catch(IllegalStateException expected){checks++;}
        }finally{Files.deleteIfExists(file);Files.delete(folder);}
    }

    private static final class Joint implements GenericFluidTransfer.Access {
        final List<Stack> bag=new ArrayList<>(Collections.nCopies(36,EMPTY));
        final boolean fill;
        int volume=50,writes;
        boolean denyQuery;
        public boolean allowReturnMerge(GenericFluidTransfer.State state,int source,int target,GenericFluidTransfer.Candidate candidate){
            if(denyQuery){throw new IllegalStateException("权限读取异常");}
            return false;
        }
        Joint(boolean fill){this.fill=fill;bag.set(0,new Stack(fill?"filled":"empty",1,64,64));}
        public GenericFluidTransfer.State capture(Address point){
            return new GenericFluidTransfer.State(this,bag,Collections.singletonList(Tank.fromIdentity(volume==0?null:WATER,volume,100)),null);
        }
        public GenericFluidTransfer.Candidate candidate(GenericFluidTransfer.State before,Address at,GenericFluidTransfer.Direction direction,int slot,String identity,int amount){
            return new GenericFluidTransfer.Candidate(new Stack(fill?"empty":"filled",1,64,64),Tank.fromIdentity(identity,amount,amount),null);
        }
        public boolean stable(GenericFluidTransfer.State state){return true;}
        public boolean candidateStable(GenericFluidTransfer.Candidate candidate){return true;}
        public boolean permitted(GenericFluidTransfer.State state,Address point,GenericFluidTransfer.Direction direction,GenericFluidTransfer.Candidate candidate){return true;}
        public int fill(GenericFluidTransfer.State state,Address point,GenericFluidTransfer.Candidate candidate){writes++;volume+=candidate.fluid.amountMb;return candidate.fluid.amountMb;}
        public Tank drain(GenericFluidTransfer.State state,Address point,GenericFluidTransfer.Candidate candidate){writes++;volume-=candidate.fluid.amountMb;return candidate.fluid;}
        public void replaceCarrier(GenericFluidTransfer.State state,int slot,GenericFluidTransfer.Candidate candidate){bag.set(slot,candidate.after);}
        public void dirty(GenericFluidTransfer.State state){}
    }

    private static void check(boolean ok,String message){if(!ok){throw new AssertionError(message);}checks++;}
    private static final class Access implements GenericFluidPort.Access {
        final Address address=new Address("world",180,10,68,11,3);
        final Tank input=new Tank("water","null",700,1000);
        Tank output=new Tank("water","null",50,1000);
        boolean directed=true,allowed=true,inputProved,mutate;
        public Object inputCleanupTarget(Object tile,Address at,List<Tank> tanks,boolean separate){
            if(mutate){output=new Tank("water","null",49,1000);}
            return inputProved&&separate&&tanks.size()==2?input:null;
        }
        public Object resolve(Address at){if(at!=address){throw new AssertionError("不能换面");}return this;}
        public boolean passiveScope(Object tile,Address at){return at==address;}
        public Object currentTile(Address at){return this;}
        public List<Tank> read(Object tile,Address at){return Arrays.asList(input,output);}
        public int directedTank(Object tile,boolean fill,List<Tank> tanks){return directed?(fill?0:1):-1;}
        public boolean allows(Object tile,Address at,String name,boolean fill){return allowed;}
    }
}
