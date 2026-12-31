package org.betterautosteve.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Arrays;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 协议离线边界测试。不连接真实服务器，不伪造库存核验成功。 */
public final class RemoteProtocolTest {
    public static final class Player {
        public int field_71093_bK;
        public final World field_70170_p=new World();
    }
    public static final class World {
        int loadedThrough,reads,deniedX=-1;
        Object tile,other;
        boolean permitted=true;
        public boolean canMineBlock(Player player,int x,int y,int z){return permitted&&x!=deniedX;}
        public boolean func_72899_e(int x,int y,int z){return x<=loadedThrough;}
        public Object func_147438_o(int x,int y,int z){reads++;if(x==16&&other!=null){return other;}if(tile!=null){return tile;}throw new AssertionError("无授权或未加载时不能读方块");}
    }
    public static void main(String[] args){
        Endpoint endpoint=Endpoint.inventory("world",0,32,64,48,27,4,2);
        RemoteProtocol.Port port=RemoteProtocol.Port.item(endpoint);
        scope(port);
        check(port.equals(RemoteProtocol.Port.item(endpoint)),"同一配置端口应稳定匹配");
        RemoteProtocol.Hello hello=new RemoteProtocol.Hello();hello.version=RemoteProtocol.VERSION;
        RemoteProtocol.Hello copyHello=new RemoteProtocol.Hello();roundTrip(hello,copyHello);check(copyHello.version==RemoteProtocol.VERSION,"握手版本保持");
        RemoteProtocol.Query query=new RemoteProtocol.Query(93,7,port,Arrays.asList(4,6),null);RemoteProtocol.Query copyQuery=new RemoteProtocol.Query();roundTrip(query,copyQuery);
        check(copyQuery.requestId==7&&copyQuery.kind==0&&copyQuery.port.equals(port),"查询保持请求身份");
        RemoteProtocol.Snapshot snapshot=new RemoteProtocol.Snapshot();snapshot.requestId=7;snapshot.status=0;snapshot.reason="端口区块当前未加载";snapshot.rows.add(new RemoteProtocol.Row(4,"minecraft:iron_ingot",3,64,64));snapshot.fluids.add(new RemoteProtocol.FluidRow(null,0,1000));
        RemoteProtocol.Snapshot copySnapshot=new RemoteProtocol.Snapshot();roundTrip(snapshot,copySnapshot);
        check(copySnapshot.status==0&&copySnapshot.rows.size()==1&&copySnapshot.rows.get(0).count==3&&copySnapshot.fluids.get(0).identity==null,"UNKNOWN回执保持且不冒充库存成功");
        Endpoint chest=Endpoint.doubleChest("world",0,15,64,0,1,43);
        RemoteProtocol.Query second=new RemoteProtocol.Query(93,8,RemoteProtocol.Port.item(chest),Arrays.asList(43),null);
        check(copyQuery.valid()&&copyQuery.session==93&&copyQuery.slots.equals(Arrays.asList(4,6)),"授权槽和会话必须保留");
        copyQuery.slots.add(6);
        check(!copyQuery.valid(),"重复的槽不能计数两次");
        copyQuery=new RemoteProtocol.Query();roundTrip(second,copyQuery);
        check(copyQuery.port.endpoint().doubleChestAxis==1,"跨区块双箱方向和后半槽位必须保留");
        Player player=new Player();
        RemoteStockServer.Session empty=new RemoteStockServer.Session(93,player,player.field_70170_p);
        player.field_70170_p.loadedThrough=15;
        check(RemoteStockServer.read(second,empty,null,Player.class).status==3&&player.field_70170_p.reads==0,"后半区块未加载必须先到站，禁止读方块");
        RemoteProtocol.Query probe=new RemoteProtocol.Query(93,9,RemoteProtocol.Port.fluid(
                new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,5,66,19,0)),java.util.Collections.emptyList(),null);
        probe.survey=13;
        copyQuery=new RemoteProtocol.Query();roundTrip(probe,copyQuery);
        check(copyQuery.valid()&&copyQuery.survey==13,"共享容器允许探测流体能力");
        player.field_70170_p.tile=new Object();
        check(RemoteStockServer.read(probe,empty,null,Player.class).status==1,
                "已加载且权限允许的普通箱不必先到站探测");
        Player holder=new Player();holder.field_70170_p.loadedThrough=5;holder.field_70170_p.tile=new Object();
        RemoteStockServer.Session verified=new RemoteStockServer.Session(93,holder,holder.field_70170_p);
        verified.remember(0,5,66,19,new RemoteStockServer.Access(0,holder.field_70170_p.tile,null));
        RemoteProtocol.Snapshot ordinary=RemoteStockServer.read(probe,verified,null,Player.class);
        check(ordinary.status==1&&ordinary.fluids.isEmpty(),"已核准的普通箱没有流体能力时跳过");
        probe.survey=5;
        check(RemoteStockServer.read(probe,verified,null,Player.class).status!=1,"已登记储罐失去流体能力时不能当作空罐");
        probe.survey=8;
        check(!probe.valid(),"探测必须属于整罐盘点");
        probe.survey=13;probe.input="5:water:null";
        check(!probe.valid(),"输入罐不得降级为可选能力");
        player.field_70170_p.loadedThrough=16;
        player.field_70170_p.permitted=false;
        check(RemoteStockServer.read(second,empty,null,Player.class).status==0,"客户端声明不能授予读取权限");
        int before=player.field_70170_p.reads;
        second.onSite=true;
        check(RemoteStockServer.read(second,empty,null,Player.class).status==0,
                "客户端自称到站不得替代专服现场权限核验");
        second.onSite=false;
        player.field_71093_bK=1;
        check(RemoteStockServer.read(second,empty,null,Player.class).status==0&&player.field_70170_p.reads==before,
                "异维度禁止访问");
        snapshot.rows.get(0).contents=new org.betterautosteve.inventory.GenericFluidTransfer.Contents("5:water:null",1000,true);
        copySnapshot=new RemoteProtocol.Snapshot();roundTrip(snapshot,copySnapshot);
        check(copySnapshot.rows.get(0).contents.partial&&copySnapshot.rows.get(0).contents.amountMb==1000,"携液内容往返");
        snapshot.reason=new String(new char[31000]);
        check(!RemoteProtocol.fits(snapshot),"超长回执不能发送或截断");
        inputProof(probe.port);
        refreshedInput(probe.port);
        cleanup(port);
        configurationSession();
        spaceReceipt(probe.port);
        reservations(probe.port,port);
        System.out.println("RemoteProtocolTest passed");
    }
    private static void refreshedInput(RemoteProtocol.Port port){
        Object tile=new Object();
        RemoteStockServer.Session session=new RemoteStockServer.Session(93,new Object(),new Object());
        RemoteScope declared=new RemoteScope(port.worldKey,port.dimension);
        declared.add(port,0,RemoteScope.INPUT);
        session.scope=new RemoteScope(port.worldKey,port.dimension);
        for(RemoteScope.Packet page:declared.packets()){session.scope.accept(page);}
        session.beginInputs(0);
        RemoteProtocol.Query q=new RemoteProtocol.Query(93,20,port,java.util.Collections.emptyList(),"5:water:null");
        q.verifyDisplaced=true;
        RemoteProtocol.Snapshot seen=new RemoteProtocol.Snapshot(q,1,"");
        seen.fluids.add(new RemoteProtocol.FluidRow(q.input,1300,4000));
        RemoteStockServer.Access proof=new RemoteStockServer.Access(0,tile,null);
        session.remember(port.dimension,port.x,port.y,port.z,proof);
        check(session.accept(q.session,q.requestId),"重查请求须属于本轮");
        session.rememberInput(q,seen,proof);
        RemoteProtocol.Move move=new RemoteProtocol.Move(93,21,port,q.input,1000,false,0);
        move.cleanupCapacity=4000;move.expectedInputAmount=1300;
        check(session.permitsInput(move,tile),"收货后同一任务重查应立即更新原罐许可");
        session.inputMoved(move,400);
        check(session.accept(93,21),"后续请求必须递增");
        session.rememberInput(q,seen,proof);
        check(!session.permitsInput(move,tile),"迟到的重读不能恢复已取额度");
        session.beginInputs(0);
        check(!session.permitsInput(move,tile),"收尾证据不能加入下轮预检");
    }
    private static void inputProof(RemoteProtocol.Port port){
        Object tile=new Object();
        RemoteStockServer.Session session=new RemoteStockServer.Session(93,new Object(),new Object());
        RemoteProtocol.Query q=new RemoteProtocol.Query(93,7,port,java.util.Collections.emptyList(),"5:water:null");
        q.verifyDisplaced=true;
        RemoteProtocol.Snapshot seen=new RemoteProtocol.Snapshot(q,1,"");
        RemoteProtocol.FluidRow row=new RemoteProtocol.FluidRow(q.input,1300,4000);
        row.separateInput=true;seen.fluids.add(row);
        RemoteProtocol.Snapshot copy=new RemoteProtocol.Snapshot();roundTrip(seen,copy);
        check(copy.fluids.get(0).separateInput,"输入罐分离证据必须往返");
        session.rememberInput(q,copy,new RemoteStockServer.Access(0,tile,null));
        RemoteProtocol.Move move=new RemoteProtocol.Move(93,11,port,q.input,1000,false,0);
        move.cleanupCapacity=-4000;move.expectedInputAmount=1300;
        check(!session.permitsInput(move,tile),"预检未完成没有取回许可");
        session.beginInputs(7);
        check(!session.permitsInput(move,tile),"重查前的实物证据不能继承");
        q.requestId=8;seen.requestId=8;
        session.rememberInput(q,seen,new RemoteStockServer.Access(0,tile,null));
        session.beginInputs(7);
        check(session.permitsInput(move,tile)&&!session.permitsInput(move,new Object()),"换块须重新核验原液");
        move.cleanupCapacity=4000;
        check(!session.permitsInput(move,tile),"分罐约束不可取消");
        move.cleanupCapacity=-4000;session.inputMoved(move,400);
        check(!session.permitsInput(move,tile),"原罐额度不可重放");
        move.expectedInputAmount=900;move.amount=600;
        check(session.permitsInput(move,tile),"只允许按本轮回执后的真实余量继续");
        session.beginInputs(8);
        check(!session.permitsInput(move,tile),"新轮不能借用上次原罐证据");
    }
    public static java.util.function.Predicate<RemoteProtocol.Query> readScope(String world,int dimension,
            Iterable<RemoteScope.Packet> pages){
        RemoteScope received=new RemoteScope(world,dimension);
        for(RemoteScope.Packet page:pages){
            RemoteScope.Packet copy=new RemoteScope.Packet();
            roundTrip(page,copy);
            received.accept(copy);
        }
        return q->q.valid()&&received.permits(q);
    }
    private static void scope(RemoteProtocol.Port port){
        RemoteProtocol.Query q=new RemoteProtocol.Query(3,7,port,Arrays.asList(4,6),null);
        RemoteScope scope=new RemoteScope("world",0);
        check(!scope.permits(q),"未登记的端口不能盘点");
        scope.add(port,4,RemoteScope.STORE);
        check(!scope.permits(q),"不得扩大到未登记的同箱槽");
        scope.add(port,6,RemoteScope.STORE);
        RemoteScope.Packet packet=scope.packets().removeFirst();
        RemoteScope.Packet copy=new RemoteScope.Packet();
        roundTrip(packet,copy);
        RemoteScope received=new RemoteScope("world",0);
        received.accept(copy);
        check(received.permits(q),"按本轮配置复核仓储");
        q.automaticItemSide=true;
        check(!received.permits(q),"仓储不能扩大为自动面");
        q.automaticItemSide=false;q.catalysts.add(4);
        check(!received.permits(q),"仓储不能扩大为模具槽");
        q.catalysts.clear();q.slots.remove(1);q.inputCleanup=true;
        check(!received.permits(q),"仓储不能扩大为旧输入槽");
        q.inputCleanup=false;port.side++;
        check(!received.permits(q),"仓储不能扩大到另一面");
        port.side--;
        for(int i=0;i<81;i++){
            scope.add(RemoteProtocol.Port.item(Endpoint.inventory("world",0,i,64,48,27,4,2)),4,RemoteScope.STORE);
        }
        q.slots.add(6);
        check(scope.packets().size()==3&&readScope("world",0,scope.packets()).test(q),"多页范围完整接收后保留各槽");
        ServerCraft craft=new ServerCraft();craft.session=3;craft.id=8;
        check(RemoteStockServer.cancelled(new RemoteProtocol.Cancel(3,8),craft)
                &&!RemoteStockServer.cancelled(new RemoteProtocol.Cancel(2,8),craft)
                &&!RemoteStockServer.cancelled(new RemoteProtocol.Cancel(3,7),craft),"取消仅撤销本连接待处理合成");
    }
    private static void cleanup(RemoteProtocol.Port item){
        RemoteProtocol.Query query=new RemoteProtocol.Query(93,8,item,Arrays.asList(4),null);
        query.inputCleanup=true;
        check(query.valid(),"远程核实单个旧输入不能要求先到站");
        query.onSite=true;
        RemoteProtocol.Query read=new RemoteProtocol.Query();roundTrip(query,read);
        check(read.inputCleanup&&read.valid(),"现场只读输入槽应保留用途");
        read.slots.add(5);
        check(!read.valid(),"不能扩大清理到其它槽");
        RemoteProtocol.Snapshot snapshot=new RemoteProtocol.Snapshot(query,1,"");
        snapshot.nativeCleanup=true;
        RemoteProtocol.Snapshot result=new RemoteProtocol.Snapshot();roundTrip(snapshot,result);
        check(result.nativeCleanup,"需要原生窗口的旧输入不能改走普通提取");
        RemoteProtocol.Move prepare=new RemoteProtocol.Move(93,9,item,"ore",3,false,0);
        prepare.inputCleanup=true;
        RemoteProtocol.Move commit=new RemoteProtocol.Move();roundTrip(prepare,commit);
        commit.permit=9;commit.target.requestId++;
        check(commit.inputCleanup&&commit.valid()&&commit.commits(prepare),"清理许可往返");
        commit.inputCleanup=false;
        check(!commit.commits(prepare),"清理许可不能改作普通取料");
    }
    private static void spaceReceipt(RemoteProtocol.Port fluid){
        RemoteProtocol.Move request=new RemoteProtocol.Move(93,23,fluid,"8:chlorine:null",8000,true,22);
        RemoteProtocol.Moved skipped=new RemoteProtocol.Moved(request,RemoteProtocol.NO_SPACE,"返还需要空位");
        for(int i=0;i<36;i++){skipped.bag.add(new RemoteProtocol.Row(i,"stone",64,64,64));}
        RemoteProtocol.Row cells=new RemoteProtocol.Row(35,"chlorine cells",8,64,64);
        cells.contents=new org.betterautosteve.inventory.GenericFluidTransfer.Contents(request.identity,1000,true);
        skipped.bag.set(35,cells);skipped.keepSlot=12;
        RemoteProtocol.Moved received=new RemoteProtocol.Moved();
        roundTrip(skipped,received);
        check(received.state.session==93&&received.state.requestId==23&&received.state.status==RemoteProtocol.NO_SPACE
                &&received.moved==0&&received.keepSlot==12&&received.state.rows.isEmpty()&&received.state.fluids.isEmpty()
                &&received.bag.size()==36&&received.bag.get(35).count==8
                &&received.bag.get(35).contents.identity.equals(request.identity)
                &&received.bag.get(35).contents.amountMb==1000,"零写入回执必须保留真实槽位和载液状态");
        RemoteProtocol.Moved converted=new RemoteProtocol.Moved(request,1,"");
        converted.moved=1000;converted.carrierFrom="filled";converted.carrierTo="empty";
        RemoteProtocol.Moved decoded=new RemoteProtocol.Moved();roundTrip(converted,decoded);
        check("filled".equals(decoded.carrierFrom)&&"empty".equals(decoded.carrierTo),"联合事务保留单件载体变形证据");
    }
    private static void configurationSession(){
        check(RemoteProtocol.VERSION==12&&RemoteProtocol.CHANNEL.equals("bas-stock-v12"),"旧端不能混用缺空间回执和空容器合并动作");
        RemoteStockServer.Session left=new RemoteStockServer.Session(91,new Object(),new Object());
        RemoteStockServer.Session right=new RemoteStockServer.Session(92,new Object(),new Object());
        check(left.config!=null&&left.config!=right.config,"配置核验凭据必须按连接隔离");
        org.betterautosteve.client.RemoteConfigProbe.Query probe=new org.betterautosteve.client.RemoteConfigProbe.Query();
        probe.session=91;probe.id=11;
        check(left.accept(probe.session,probe.id)&&!left.accept(probe.session,probe.id)
                &&!right.accept(probe.session,probe.id),"配置请求不得重放或串用会话");
        check(!RemoteStockServer.cancelled(new RemoteProtocol.Cancel(92,11),probe)
                &&!RemoteStockServer.cancelled(new RemoteProtocol.Cancel(91,10),probe)
                &&RemoteStockServer.cancelled(new RemoteProtocol.Cancel(91,11),probe),"仅撤销同一会话中未超过撤销序号的配置核验");
    }
    private static void reservations(RemoteProtocol.Port fluid,RemoteProtocol.Port item){
        {
        RemoteProtocol.Move stow=new RemoteProtocol.Move(93,10,item,"ore",3,true,0);
        stow.bagSlot=3;stow.bagCount=3;stow.bagTotal=9;
        RemoteProtocol.Move commit=new RemoteProtocol.Move();roundTrip(stow,commit);
        commit.permit=10;commit.target.requestId++;
        check(stow.valid()&&commit.valid()&&commit.commits(stow),"整栈暂存必须绑定背包来源");
        commit.bagSlot=4;check(!commit.commits(stow),"不能换私人槽");
        commit.bagSlot=3;commit.bagTotal++;check(!commit.commits(stow),"总数不符须重查");
        commit.bagTotal=9;commit.bagCount=4;
        check(commit.valid()&&!commit.commits(stow),"拆栈前原槽数量变化必须重新申请许可");
        stow.bagCount=4;commit=new RemoteProtocol.Move();roundTrip(stow,commit);
        commit.permit=10;commit.target.requestId++;
        check(stow.valid()&&commit.valid()&&commit.commits(stow),"允许明确预留一件的部分暂存");
        commit.amount=2;check(!commit.commits(stow),"不能在提交时变更暂存量");
        commit.amount=5;check(!commit.valid(),"暂存量不能超过源槽栈数");
        commit.amount=0;check(!commit.valid(),"禁止零数量暂存");
        }
        RemoteProtocol.Move clean=new RemoteProtocol.Move(93,10,fluid,"oil",700,false,0);
        clean.cleanupCapacity=-4000;
        RemoteProtocol.Move oldLiquid=new RemoteProtocol.Move();roundTrip(clean,oldLiquid);
        oldLiquid.target.requestId++;oldLiquid.permit=10;
        check(clean.valid()&&oldLiquid.valid()&&oldLiquid.commits(clean),"异液清理身份、容量和许可");
        oldLiquid.cleanupCapacity=4000;check(!oldLiquid.commits(clean),"不得解除分罐约束");
        oldLiquid.cleanupCapacity=600;check(!oldLiquid.valid(),"不能抽出超过输入罐的量");
        clean.expectedInputAmount=1300;
        oldLiquid=new RemoteProtocol.Move();roundTrip(clean,oldLiquid);
        oldLiquid.target.requestId++;oldLiquid.permit=10;
        check(oldLiquid.expectedInputAmount==1300&&oldLiquid.valid()&&oldLiquid.commits(clean),"取回部分异液仍绑定原罐实量");
        oldLiquid.expectedInputAmount=0;check(!oldLiquid.commits(clean),"不能降级为整罐取回");
        oldLiquid.expectedInputAmount=600;check(!oldLiquid.valid(),"不能超过原罐实量");
        oldLiquid.expectedInputAmount=4001;check(!oldLiquid.valid(),"实量不得超过物理容量");
        RemoteProtocol.Query begin=RemoteProtocol.Query.bag(93,11,"world",0);begin.kind=4;
        check(begin.valid(),"新一轮必须确认撤销及本轮背包");
        begin.onSite=true;check(!begin.valid(),"新一轮确认不能变成到站搬运");
        RemoteProtocol.Move prepare=new RemoteProtocol.Move(93,10,fluid,"5:water:null",500,true,0);
        prepare.reservedItems.put("cell",1L);
        RemoteProtocol.Move copy=new RemoteProtocol.Move();roundTrip(prepare,copy);
        check(copy.valid()&&copy.reservedItems.equals(prepare.reservedItems),"整件保留应完整往返");
        RemoteProtocol.Move commit=new RemoteProtocol.Move(93,11,fluid,"5:water:null",500,true,10);
        check(!commit.commits(copy),"提交不能删除保留");
        commit.reservedItems.put("cell",2L);
        check(!commit.commits(copy),"提交不能更改保留量");
        commit.reservedItems.put("cell",1L);
        check(commit.valid()&&commit.commits(copy),"保留与准备一致时允许提交");
        RemoteProtocol.Move take=new RemoteProtocol.Move(93,12,fluid,"5:water:null",500,false,0);
        take.reservedItems.put("empty",1L);
        check(take.valid(),"取液也应保护整件");
        RemoteProtocol.Move ore=new RemoteProtocol.Move(93,13,item,"ore",1,false,0);
        ore.borrow=new RemoteProtocol.CarrierNeed("water",1000,500,12);
        RemoteStockServer.Session owner=new RemoteStockServer.Session(93,new Object(),new Object());
        RemoteScope stores=new RemoteScope("world",0);stores.add(item,item.slot,RemoteScope.STORE);
        owner.scope=new RemoteScope("world",0);owner.scope.accept(stores.packets().removeFirst());
        owner.beginInputs(0);
        check(!owner.permitsBorrow(ore),"未实查缺接收件不得借用");
        owner.rememberCarrier(ore.borrow,null);
        check(owner.permitsBorrow(ore),"服务端认可本轮需求和已授权共享仓槽");
        RemoteProtocol.Move wrong=new RemoteProtocol.Move(93,14,item,"ore",1,false,0);
        wrong.borrow=new RemoteProtocol.CarrierNeed("water",1000,500,11);
        check(!owner.permitsBorrow(wrong),"其它借用凭据不能重放");
        owner.beginInputs(12);
        check(!owner.permitsBorrow(ore),"新一轮不继承上轮载体需求");
        RemoteProtocol.Move borrow=new RemoteProtocol.Move();roundTrip(ore,borrow);
        borrow.target.requestId++;borrow.permit=13;
        check(borrow.valid()&&borrow.commits(ore)&&borrow.borrow.ticket==12,"借用请求须原样往返");
        borrow.borrow=new RemoteProtocol.CarrierNeed("water",1000,400,12);
        check(!borrow.commits(ore),"不能替换换装尾量");
        borrow.amount=2;check(!borrow.valid(),"每次只借一件空容器");
        ore.borrow=null;
        ore.reservedItems.put("cell",1L);
        check(!ore.valid(),"物品搬运不允许附带载体保留");
        prepare.reservedItems.put("cell",0L);
        check(!prepare.valid(),"保留量必须为正");
        prepare.reservedItems.clear();prepare.reservedItems.put("",1L);
        check(!prepare.valid(),"不可保留空身份");
        prepare.reservedItems.clear();
        for(int i=0;i<36;i++){prepare.reservedItems.put("cell"+i,1L);}
        check(prepare.valid(),"36 个主背包槽均可受保护");
        prepare.reservedItems.put("cell36",1L);
        check(!prepare.valid()&&!RemoteProtocol.fits(prepare),"预留身份不能超过主背包容量");
        ByteBuf buffer=Unpooled.buffer();
        try{
            copy.toBytes(buffer);
            int entry=4+4+8;
            buffer.setInt(buffer.writerIndex()-entry-4,2);
            buffer.writeInt(4).writeBytes(new byte[]{99,101,108,108}).writeLong(2L);
            try{new RemoteProtocol.Move().fromBytes(buffer);throw new AssertionError("重复保留身份不能覆盖");}
            catch(IllegalArgumentException expected){/* 拒绝重复键。 */}
        }finally{buffer.release();}
    }
    private static void roundTrip(cpw.mods.fml.common.network.simpleimpl.IMessage from,cpw.mods.fml.common.network.simpleimpl.IMessage to){ByteBuf buffer=Unpooled.buffer();from.toBytes(buffer);to.fromBytes(buffer);}
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}}
}
