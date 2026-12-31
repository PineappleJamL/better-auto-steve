package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.List;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

public final class NativeConfigurationWindowTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Fake access=new Fake();NativeConfigurationWindow window=create(access);
        window.open();NativeConfigurationWindow.Ticket ticket=window.ticket();
        check(access.opens==1&&access.reads==1,"正规打开前完整新读一次");
        check(ticket.state==NativeConfigurationWindow.State.OPEN&&ticket.windowId==7&&ticket.machineSlotCount==3,"票据绑定实际窗口");
        check(ticket.request==access.request&&ticket.generation==9&&ticket.slots.size()==39,"票据保留请求/代次与完整物理映射");
        check(ticket.slots.get(0).physicalSlot==0&&!ticket.slots.get(0).playerInventory&&ticket.slots.get(3).physicalSlot==9&&ticket.slots.get(3).playerInventory,"机器槽与玩家槽区分");
        try{ticket.slots.clear();throw new AssertionError("票据列表须不可变");}catch(UnsupportedOperationException expected){checks++;}
        window.tick();check(access.reads==1,"tick不重扫物品");
        check(window.ticket()!=ticket&&window.ticket().validatedNanos>=ticket.validatedNanos,"成功tick发布最近真实校验时戳");
        window.close();check(access.closes==1&&window.ticket().state==NativeConfigurationWindow.State.CLOSED,"正常关闭并确认默认窗口");
        window.close();check(access.closes==1,"关闭不重复派发");
        reject(()->window.open());check(access.opens==1,"同一窗口helper不重开");
        nativeSlotInteraction();catalystConfiguration();automationRejectsUnverifiedMachine();automationDoesNotCloseOccupiedCursor();automationDisplaced();automationReturn();fluidBinding();preflightFailures();activeFailures();callbackFailures();openFailures();closeFailures();closingScope();chest();wrongThread();
        System.out.println("NativeConfigurationWindowTest: "+checks+" checks");
    }
    private static NativeConfigurationWindow catalystConfiguration(Fake access){
        ConfigurationRead.Request r=access.request;
        ConfigurationRead.Request request=ConfigurationRead.Request.nativeCatalystConfiguration(r.token,r.worldKey,r.episode,
                r.playerUuid,r.snapshotId,r.dimension,r.x,r.y,r.z,r.revision,1);
        return new NativeConfigurationWindow(access,access.world,request,9);
    }
    private static void catalystConfiguration()throws Exception {
        Fake displaced=new Fake(ConfigurationRead.Kind.INVENTORY);
        displaced.hitChanged=true;
        NativeConfigurationWindow interrupted=catalystConfiguration(displaced);
        reject(interrupted::open);
        check(displaced.opens==0&&displaced.hitChecks==1,"交互回调改变命中点时不打开催化剂窗口");
        Fake access=new Fake(ConfigurationRead.Kind.INVENTORY);
        NativeConfigurationWindow window=catalystConfiguration(access);
        window.open();
        NativeConfigurationWindow.Ticket initial=window.ticket();
        check(access.hitChecks==1&&initial.request.side==1,"单人配置开窗前复核当前命中且保留原端口");
        check(access.catalystOpens==0&&access.ordinaryOpens==1,"催化剂配置由机器选择原生窗口版本");
        check(initial.catalystInputs.equals(java.util.Arrays.asList(5,7))&&initial.confirmedCatalystSlot==null
                &&initial.accessibleSides.isEmpty(),"只发布原生输入区可见实体槽，不请求侧面库存");
        NativeConfigurationWindow.Ticket refreshed=window.tick();
        check(NativeConfigurationWindow.acceptsCatalystSelection(refreshed,initial,5)
                &&!NativeConfigurationWindow.acceptsCatalystSelection(refreshed,initial,4)
                &&!NativeConfigurationWindow.acceptsCatalystSelection(refreshed,initial,6)
                &&!NativeConfigurationWindow.acceptsCatalystSelection(refreshed,initial,8)
                &&!NativeConfigurationWindow.acceptsCatalystSelection(refreshed,initial,27),
                "仅接受当前请求中的认证输入；忽略输出、背包、非实体槽");
        NativeConfigurationWindow.Ticket wrongWindow=new NativeConfigurationWindow.Ticket(initial.request,9,8,27,
                NativeConfigurationWindow.State.OPEN,"",initial.slots,initial.accessibleSides,null,-1,initial.catalystInputs,null);
        check(!NativeConfigurationWindow.acceptsCatalystSelection(refreshed,wrongWindow,5),"外来窗口号不得选择");
        window.close(true,5);
        check(window.ticket().state==NativeConfigurationWindow.State.CLOSED&&window.ticket().confirmedCatalystSlot.slot==5
                &&window.ticket().confirmedCatalystSlot.inventorySlots==27&&access.current==access.defaults,"双端关闭后才交还实际端点");

        Fake cancelled=new Fake(ConfigurationRead.Kind.INVENTORY);
        NativeConfigurationWindow cancelledWindow=catalystConfiguration(cancelled);
        cancelledWindow.open();cancelled.current=cancelled.defaults;cancelledWindow.tick();
        check(cancelledWindow.ticket().state==NativeConfigurationWindow.State.CLOSED&&cancelledWindow.ticket().confirmedCatalystSlot==null,
                "玩家直接关闭原生窗只取消，不发布绑定");

        Fake revoked=new Fake(ConfigurationRead.Kind.INVENTORY);
        NativeConfigurationWindow revokedWindow=catalystConfiguration(revoked);
        revokedWindow.open();revoked.revoked=true;
        reject(()->revokedWindow.close(true,5));
        check(revokedWindow.ticket().confirmedCatalystSlot==null,"保存前槽位失去输入许可，拒绝旧绑定");

        Fake swapped=new Fake(ConfigurationRead.Kind.INVENTORY);
        NativeConfigurationWindow swappedWindow=catalystConfiguration(swapped);
        swappedWindow.open();swapped.swapMetaOnClose=true;
        reject(()->swappedWindow.close(true,7));
        check(swappedWindow.ticket().state==NativeConfigurationWindow.State.FAILED&&swappedWindow.ticket().confirmedCatalystSlot==null,
                "关闭回调换元机器时不能保存旧槽");

        Fake unsuitable=new Fake(ConfigurationRead.Kind.INVENTORY);
        unsuitable.catalystMui1=false;
        NativeConfigurationWindow unsuitableWindow=catalystConfiguration(unsuitable);
        reject(unsuitableWindow::open);
        check(unsuitableWindow.ticket().state==NativeConfigurationWindow.State.FAILED&&unsuitableWindow.ticket().catalystInputs.isEmpty(),
                "未认证窗口没有资格保存催化剂槽");
        check(unsuitable.closes==1&&unsuitableWindow.ticket().error.contains("无法核对催化剂的原生机器窗口"),
                "错误窗口走正规关闭并明确提示窗口核对失败");

        Fake wrongSize=new Fake(ConfigurationRead.Kind.INVENTORY);
        wrongSize.catalystSlotCount=28;
        NativeConfigurationWindow sizeWindow=catalystConfiguration(wrongSize);
        reject(sizeWindow::open);
        check(wrongSize.closes==1&&sizeWindow.ticket().catalystInputs.isEmpty()
                &&sizeWindow.ticket().error.contains("物品槽数与机器库存不一致"),
                "窗口匹配但槽数不同应拒绝并给出该原因");
    }
    private static NativeConfigurationWindow automation(Fake access) {
        ConfigurationRead.Request request=access.request;
        ConfigurationRead.Request live=ConfigurationRead.Request.nativeSlotWindow(request.token,request.worldKey,request.episode,
                request.playerUuid,request.snapshotId,0,1,2,3,0,ConfigurationRead.Kind.INVENTORY,1,false);
        Endpoint station=Endpoint.inventory(request.worldKey,0,1,2,3,27,5,1);
        return new NativeConfigurationWindow(access,access.world,live,9,station,"catalyst",1,()->access.authorized);
    }
    private static void automationRejectsUnverifiedMachine()throws Exception {
        Fake moved=new Fake(ConfigurationRead.Kind.INVENTORY);
        moved.hitChanged=true;
        reject(automation(moved)::open);
        check(moved.opens==0&&moved.hitChecks==1,"自动任务也要在 Forge 回调后复核位置和许可面");
        for(int mode=0;mode<6;mode++){
            Fake access=new Fake(ConfigurationRead.Kind.INVENTORY);
            if(mode==0){access.meta=null;}
            if(mode==1){access.authorized=false;}
            if(mode==2){access.swapMetaOnActivation=true;}
            if(mode==3){access.swapMetaOnOpen=true;}
            if(mode==4){access.badFrame=true;}
            if(mode==5){access.throwAfterOpen=true;}
            NativeConfigurationWindow window=automation(access);
            reject(window::open);
            check(access.opens==(mode>=3?1:0)&&access.closes==(mode==3||mode==4?1:0)
                    &&window.ticket().state==NativeConfigurationWindow.State.FAILED,
                    "自动窗口拒绝未认证机器、授权或槽图，且只关闭已认领窗口 "+mode);
        }
    }
    private static void automationDoesNotCloseOccupiedCursor()throws Exception {
        Fake access=new Fake(ConfigurationRead.Kind.INVENTORY);
        NativeConfigurationWindow window=automation(access);
        window.open();
        check(access.catalystOpens==1&&access.ordinaryOpens==0,"自动搬运使用同一专用开窗入口");
        access.cursor=false;
        reject(window::tick);
        check(window.ticket().state==NativeConfigurationWindow.State.FAILED&&access.closes==0,
                "自动搬运光标异常时保留已打开的原生窗，避免关窗处置物品");
        reject(window::close);
        access.cursor=true;
        window.close();
        check(access.closes==1,"没有未知搬运且光标恢复为空时关闭自己窗口");
    }
    private static void automationDisplaced()throws Exception {
        Fake a=new Fake(ConfigurationRead.Kind.INVENTORY);
        NativeConfigurationWindow window=automation(a);
        window.open();
        a.valid=false;
        window.releaseForMovement();
        check(a.closes==1&&window.ticket().state==NativeConfigurationWindow.State.CLOSED,
                "被推离时仅释放已认领的空手自动窗口，不远读机器");
        a.valid=true;
        NativeConfigurationWindow reopened=automation(a);
        reopened.open(window);
        check(a.opens==2&&reopened.ticket().state==NativeConfigurationWindow.State.OPEN,"同一实体重新开窗");
        reopened.releaseForMovement();a.tile=new Object();
        reject(()->automation(a).open(reopened));
        check(a.opens==2,"换机即停止，不能借用先前窗口请求");
        Fake b=new Fake(ConfigurationRead.Kind.INVENTORY);
        NativeConfigurationWindow busy=automation(b);
        busy.open();b.cursor=false;
        reject(busy::releaseForMovement);
        check(b.closes==0,"位移不允许关闭光标持物窗口");
        Fake other=new Fake(ConfigurationRead.Kind.INVENTORY);
        NativeConfigurationWindow replaced=automation(other);
        replaced.open();other.current=new Object();
        reject(replaced::releaseForMovement);
        check(other.closes==0,"位移不接管第三方窗口");
        Fake d=new Fake();
        NativeConfigurationWindow manual=create(d);
        manual.open();
        reject(manual::releaseForMovement);
        check(d.closes==0,"普通配置窗口不能走自动任务的释放流程");
    }
    private static void automationReturn()throws Exception {
        Fake a=new Fake(ConfigurationRead.Kind.INVENTORY);
        Endpoint at=Endpoint.inventory("world",0,5,65,0,27,5,1);
        ConfigurationRead.Request req=ConfigurationRead.Request.nativeSlotWindow("token","world","episode",
                a.request.playerUuid,"snapshot",0,5,65,0,0,ConfigurationRead.Kind.INVENTORY,1,true);
        CatalystWindowTransfer transfer=new CatalystWindowTransfer(req,9,at,"scrap",0,1);
        CatalystWindowTransfer.Journal unwritten=(intent,result)->{throw new AssertionError("未开窗不能写清理日志");};
        org.betterautosteve.inventory.InteractionReachTest.Player player=
                new org.betterautosteve.inventory.InteractionReachTest.Player();
        int[] walks={0};
        CatalystWindowTransfer.Approach reach=endpoint->{
            check(endpoint==at,"只走回原来的输入槽");
            return ++walks[0]==3;
        };
        player.posX=-1;
        transfer.armed=true;
        transfer.pollCleanup(player,player.worldObj,()->true,null,unwritten,reach);
        check(transfer.returningToStation()&&transfer.ticket.state==NativeConfigurationWindow.State.CLOSED,"客户确认前被推走，发布等待并取消本次开窗");
        transfer.pollCleanup(player,player.worldObj,()->true,null,unwritten,reach);
        check(walks[0]==0,"两端未释放前不走动");
        transfer.released=true;
        for(int i=0;i<5;i++){transfer.pollCleanup(player,player.worldObj,()->true,null,unwritten,reach);}
        check(walks[0]==0,"失距关窗后至少间隔五次轮询再靠近，避免持续外力反复开窗");
        for(int i=0;i<35&&transfer.request==req;i++){
            transfer.pollCleanup(player,player.worldObj,()->true,null,unwritten,reach);
        }
        check(!transfer.returningToStation()&&walks[0]==3&&transfer.request!=req&&transfer.ticket==null&&!transfer.armed&&!transfer.released
                &&transfer.request.automaticInventory&&transfer.request.episode.equals(req.episode),"走回后重新索取同任务窗口确认");
        transfer.armed=true;
        transfer.pollCleanup(player,player.worldObj,()->true,null,unwritten,reach);
        check(transfer.ticket.state==NativeConfigurationWindow.State.CLOSED,"持续被推走不触发错误或点击");
        transfer.released=true;
        transfer.failedByClient=true;
        reject(()->transfer.pollCleanup(player,player.worldObj,()->true,null,unwritten,reach));
        check(walks[0]==3,"客户端撤销后不再寻路");

        Fake release=new Fake(ConfigurationRead.Kind.INVENTORY);
        NativeConfigurationWindow open=automation(release);open.open();
        CatalystWindowTransfer stale=new CatalystWindowTransfer(req,9,at,"scrap",0,1);
        stale.ticket=open.ticket();stale.armed=true;
        setTransfer(stale,"window",open);
        setTransfer(stale,"wroteResult",true);
        setTransfer(stale,"reselect",true);
        java.util.concurrent.CompletableFuture<Void> notApplied=new java.util.concurrent.CompletableFuture<>();
        setTransfer(stale,"file",notApplied);
        check(!stale.pollCleanup(player,player.worldObj,()->true,null,unwritten,reach).finished()&&release.closes==0,
                "零动作结算未落盘不能提前关闭或重选");
        notApplied.complete(null);
        check(!stale.pollCleanup(player,player.worldObj,()->true,null,unwritten,reach).finished()&&release.closes==1,
                "关窗后未等客户端释放不能提前重选");
        stale.released=true;
        try{stale.pollCleanup(player,player.worldObj,()->true,null,unwritten,reach);throw new AssertionError("未点击不能当作已搬运");}
        catch(CatalystWindowTransfer.BackpackReselect expected){checks++;}

        CatalystWindowTransfer disk=new CatalystWindowTransfer(req,9,at,"scrap",0,1);
        setTransfer(disk,"dispatched",true);setTransfer(disk,"wroteResult",true);
        java.util.concurrent.CompletableFuture<Void> failed=new java.util.concurrent.CompletableFuture<>();
        failed.completeExceptionally(new java.io.IOException("disk"));setTransfer(disk,"file",failed);
        try{disk.pollCleanup(player,player.worldObj,()->true,null,unwritten,reach);throw new AssertionError("写后落盘失败不能重选");}
        catch(IllegalStateException expected){check(expected.getMessage().contains("结果待核对"),"原生点击后持久失败明确提示结果未知");}

        CatalystWindowTransfer executed=new CatalystWindowTransfer(req,9,at,"scrap",0,1);
        NativeConfigurationWindow machine=automation(a);machine.open();
        executed.ticket=machine.ticket();executed.armed=true;
        setTransfer(executed,"window",machine);
        setTransfer(executed,"dispatched",true);
        reject(()->executed.pollCleanup(player,player.worldObj,()->true,null,unwritten,reach));
        check(a.closes==0&&walks[0]==3,"结果未知时禁止关窗、寻路或重发");
        setTransfer(executed,"wroteResult",true);
        setTransfer(executed,"file",java.util.concurrent.CompletableFuture.completedFuture(null));
        executed.pollCleanup(player,player.worldObj,()->true,null,unwritten,reach);
        executed.released=true;
        check(executed.pollCleanup(player,player.worldObj,()->true,null,unwritten,reach).finished()
                &&a.closes==1&&walks[0]==3,"超距时只收已确认动作回执，不需要重新到站");
    }
    private static void setTransfer(CatalystWindowTransfer transfer,String name,Object value)throws Exception {
        java.lang.reflect.Field field=CatalystWindowTransfer.class.getDeclaredField(name);
        field.setAccessible(true);field.set(transfer,value);
    }
    private static void nativeSlotInteraction()throws Exception {
        Fake access=new Fake();
        ConfigurationRead.Request live=ConfigurationRead.Request.nativeSlotWindow(access.request.token,access.request.worldKey,
                access.request.episode,access.request.playerUuid,access.request.snapshotId,0,1,2,3,0,ConfigurationRead.Kind.FURNACE,-1,false);
        NativeConfigurationWindow window=new NativeConfigurationWindow(access,access.world,live,9);
        window.open();
        access.cursor=false;
        check(window.tick().state==NativeConfigurationWindow.State.INTERACTING&&access.closes==0,"玩家拿起物品时保持原窗，暂停绑定");
        access.cursor=true;access.clean=false;
        check(window.tick().state==NativeConfigurationWindow.State.INTERACTING&&access.closes==0,"玩家拖动时交给原生窗口");
        access.clean=true;
        check(window.tick().state==NativeConfigurationWindow.State.OPEN,"放回物品后重新认证槽位");
        access.cursor=false;access.valid=false;
        reject(()->window.tick());
        check(window.ticket().state==NativeConfigurationWindow.State.FAILED&&access.closes==1,"持物时撤销权限，原生关闭已认证的窗口");
    }
    private static void fluidBinding()throws Exception {
        for(boolean save:new boolean[]{true,false}){
            Fake access=new Fake();ConfigurationRead.Request r=access.request;
            ConfigurationRead.Request fluid=ConfigurationRead.Request.nativeFluidWindow(r.token,r.worldKey,r.episode,r.playerUuid,
                    r.snapshotId,r.dimension,r.x,r.y,r.z,r.revision,2,"water",true);
            NativeConfigurationWindow window=new NativeConfigurationWindow(access,access.world,fluid,9);
            window.open();window.tick();window.close(save);
            check(window.ticket().state==NativeConfigurationWindow.State.CLOSED&&access.fluidChecks==(save?1:0)
                    &&(window.ticket().confirmedFluid!=null)==save,"只有显式绑定才在默认窗口确认流体访问面");
        }
        Fake access=new Fake();ConfigurationRead.Request r=access.request;
        ConfigurationRead.Request fluid=ConfigurationRead.Request.nativeFluidWindow(r.token,r.worldKey,r.episode,r.playerUuid,
                r.snapshotId,r.dimension,r.x,r.y,r.z,r.revision,2,"water",true);
        NativeConfigurationWindow window=new NativeConfigurationWindow(access,access.world,fluid,9);
        window.open();access.changeFluidTank=true;reject(()->window.close(true));
        check(window.ticket().state==NativeConfigurationWindow.State.FAILED&&window.ticket().confirmedFluid==null,"实际六面读取中换罐，同一机器壳也拒绝绑定");
    }
    private static void preflightFailures()throws Exception {
        for(int mode=0;mode<7;mode++){
            Fake a=new Fake();
            if(mode==0){a.cursor=false;}if(mode==1){a.clean=false;}if(mode==2){a.current=new Object();}
            if(mode==3){a.nowWorld=new Object();}if(mode==4){a.valid=false;}if(mode==5){a.changeDuringRead=true;}
            if(mode==6){a.cursorDuringRead=true;}
            NativeConfigurationWindow w=create(a);reject(()->w.open());
            check(a.opens==0,"不满足世界/cursor/drag/默认窗口/实体门时零打开 "+mode);
        }
    }
    private static void activeFailures()throws Exception {
        for(int mode=0;mode<7;mode++){
            Fake a=new Fake();NativeConfigurationWindow w=create(a);w.open();
            if(mode==0){a.current=new Object();}if(mode==1){a.cursor=false;}if(mode==2){a.clean=false;}
            if(mode==3){a.tile=new Object();}if(mode==4){a.windowId=8;}if(mode==5){a.changedSlot=true;}if(mode==6){a.valid=false;}
            reject(()->w.tick());check(w.ticket().state==NativeConfigurationWindow.State.FAILED,"活动身份失效发布失败票据 "+mode);
            check(a.closes==(mode==0||mode==1?0:1),"只正常关闭仍拥有且cursor空窗口 "+mode);
        }
        Fake a=new Fake();NativeConfigurationWindow w=create(a);w.open();a.current=a.defaults;
        check(w.tick().state==NativeConfigurationWindow.State.CLOSED&&a.closes==0,"原生关闭握手已完成时不再派发close");
    }
    private static void openFailures()throws Exception {
        Fake a=new Fake();a.throwAfterOpen=true;NativeConfigurationWindow w=create(a);
        reject(()->w.open());check(a.opens==1&&a.closes==1&&w.ticket().state==NativeConfigurationWindow.State.FAILED,"打开后异常仍识别并正规关闭已建窗口");
        Fake b=new Fake();b.badFrame=true;NativeConfigurationWindow second=create(b);
        reject(()->second.open());check(second.ticket().state==NativeConfigurationWindow.State.FAILED,"不完整槽图不能发布打开票据");
        Fake c=new Fake();c.readOpensSame=true;NativeConfigurationWindow third=create(c);
        reject(()->third.open());check(c.opens==0&&c.closes==0,"自有open调用之前的第三方窗口不冒领关闭");
        Fake d=new Fake();d.openNoWindow=true;NativeConfigurationWindow fourth=create(d);
        reject(()->fourth.open());check(d.opens==1&&d.closes==0,"原生拒绝打开时不能手造或关闭默认窗口");
        for(int mode=0;mode<4;mode++){
            Fake e=new Fake();e.badMapping=mode==0;e.duplicateSlot=mode==1;e.windowId=mode==2?0:mode==3?101:7;
            NativeConfigurationWindow invalid=create(e);reject(()->invalid.open());
            check(invalid.ticket().state==NativeConfigurationWindow.State.FAILED&&e.closes==1,"不完整映射或非法窗口ID失败后仍正规关闭 "+mode);
        }
    }
    private static void callbackFailures()throws Exception {
        for(int mode=0;mode<2;mode++){
            Fake a=new Fake();NativeConfigurationWindow w=create(a);w.open();
            a.replaceOnValidate=mode==0;a.cursorOnValidate=mode==1;
            reject(()->w.tick());check(w.ticket().state==NativeConfigurationWindow.State.FAILED,"权限回调晚改窗口或cursor也不发布有效票据 "+mode);
            check(a.closes==0,"晚改第三方窗口或非空cursor不发关闭 "+mode);
        }
    }
    private static void closeFailures()throws Exception {
        Fake a=new Fake();NativeConfigurationWindow w=create(a);w.open();a.cursor=false;
        reject(()->w.close());check(a.closes==0&&w.ticket().state==NativeConfigurationWindow.State.FAILED,"非空cursor不能借关闭触发物品返还");
        a.cursor=true;w.close();check(a.closes==1&&w.ticket().state==NativeConfigurationWindow.State.CLOSED&&!w.ticket().error.isEmpty(),"cursor回空后正常关闭并保留失败原因");
        Fake b=new Fake();NativeConfigurationWindow second=create(b);second.open();b.closeNoConfirm=true;
        reject(()->second.close());check(b.closes==1&&second.ticket().state==NativeConfigurationWindow.State.FAILED,"关闭未回默认Container时不谎报确认");
        b.closeNoConfirm=false;second.close();check(b.closes==2&&second.ticket().state==NativeConfigurationWindow.State.CLOSED,"失败保留句柄以便精确重试关闭");
        Fake c=new Fake();NativeConfigurationWindow third=create(c);third.open();c.nowWorld=new Object();
        reject(()->third.close());check(c.closes==0,"已换世界不对旧玩家发关闭");
        Fake d=new Fake();NativeConfigurationWindow fourth=create(d);fourth.open();d.current=new Object();
        reject(()->fourth.close());check(d.closes==0,"其它窗口不被close覆盖");
        d.current=d.defaults;fourth.close();check(d.closes==0&&fourth.ticket().state==NativeConfigurationWindow.State.CLOSED,"后来默认窗口确认可释放旧句柄");
    }
    private static void chest()throws Exception {
        Fake access=new Fake(ConfigurationRead.Kind.CHEST);NativeConfigurationWindow window=create(access);window.open();
        check(window.ticket().machineSlotCount==27&&window.ticket().slots.size()==63,"普通单箱完整27机器槽与36玩家槽");
        check(window.ticket().slots.get(26).physicalSlot==26&&!window.ticket().slots.get(26).playerInventory,"单箱末槽真实物理索引");
        check(window.ticket().slots.get(27).physicalSlot==9&&window.ticket().slots.get(62).physicalSlot==8,"窗口顺序不误作玩家物理槽号");
        window.close();
    }
    private static void closingScope()throws Exception {
        for(int early=0;early<2;early++){
            for(int mode=0;mode<4;mode++){
                Fake access=new Fake();NativeConfigurationWindow window=create(access);window.open();
                if(early==1){access.current=access.defaults;}
                if(mode==0){access.tile=new Object();}if(mode==1){access.valid=false;}
                if(mode==2){access.currentDefault=new Object();}if(mode==3){access.cursorOnValidate=true;}
                reject(()->{if(earlyClose(window,access)){window.tick();}else{window.close();}});
                check(window.ticket().state==NativeConfigurationWindow.State.FAILED&&!window.ticket().error.isEmpty(),"关闭前最终站点/默认容器/权限/回调变化不授保存 "+early+"/"+mode);
            }
        }
    }
    private static boolean earlyClose(NativeConfigurationWindow window,Fake access){return access.current==access.defaults;}
    private static void wrongThread()throws Exception {
        final Fake a=new Fake();final NativeConfigurationWindow w=create(a);final Throwable[] error={null};
        Thread other=new Thread(()->{try{w.open();}catch(Throwable failure){error[0]=failure;}});other.start();other.join();
        check(error[0] instanceof IllegalStateException&&a.opens==0,"异线程拒绝在首个native接口前");
    }
    private static NativeConfigurationWindow create(Fake access){return new NativeConfigurationWindow(access,access.world,access.request,9);}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception{try{action.run();throw new AssertionError("应拒绝");}catch(IllegalStateException expected){checks++;}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private static final class Fake implements NativeConfigurationWindow.Access {
        final Object world=new Object(),defaults=new Object(),opened=new Object();
        Object nowWorld=world,current=defaults,currentDefault=defaults,tile=new Object();
        final ConfigurationRead.Request request;
        boolean cursor=true,clean=true,valid=true,changeDuringRead,cursorDuringRead,throwAfterOpen,badFrame,changedSlot;
        boolean readOpensSame,openNoWindow,badMapping,duplicateSlot,closeNoConfirm;
        boolean replaceOnValidate,cursorOnValidate,changeFluidTank;
        boolean authorized=true,swapMetaOnActivation,swapMetaOnOpen;
        boolean catalystMui1=true,swapMetaOnClose;
        Object meta=new Object();
        int opens,ordinaryOpens,catalystOpens,reads,closes,fluidChecks,windowId=7,catalystSlotCount=27;
        public org.betterautosteve.inventory.GenericFluidPort.Observation confirmedFluid(ConfigurationRead.Request r)throws Exception{
            if(current!=defaults){throw new AssertionError("流体绑定必须先关闭原生窗口");}
            if(changeFluidTank){slots.set(0,new Object());}
            fluidChecks++;return FluidConfigurationReadTest.directional(
                    new org.betterautosteve.inventory.GenericFluidPort.Address(r.worldKey,r.dimension,r.x,r.y,r.z,4),
                    r.checkedFluidIdentity,r.fillDirection,true);
        }
        final List<Object> slots=new ArrayList<Object>();
        Fake(){this(ConfigurationRead.Kind.FURNACE);}
        Fake(ConfigurationRead.Kind kind){
            request=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001","snapshot",0,25,4,425,3,kind);
            for(int i=0;i<(kind==ConfigurationRead.Kind.FURNACE?39:63);i++){slots.add(new Object());}
        }
        public Object world(){return nowWorld;}public Object currentContainer(){return current;}public Object defaultContainer(){return currentDefault;}
        public boolean cursorEmpty(){return cursor;}public boolean clean(Object container){return clean;}
        public Object validate(ConfigurationRead.Request value){if(!valid){throw new IllegalStateException("权限失效");}if(replaceOnValidate){current=new Object();}if(cursorOnValidate){cursor=false;}return tile;}
        public void read(ConfigurationRead.Request value){reads++;if(changeDuringRead){tile=new Object();}if(cursorDuringRead){cursor=false;}if(readOpensSame){current=opened;throw new IllegalStateException("第三方已开同机窗口");}}
        public Object catalystMachine(Object selected,Endpoint station){return meta;}
        public NativeCatalystSlot.InputLayout catalystLayout(Object selected){
            return new NativeCatalystSlot.InputLayout(meta,5,8,catalystSlotCount);
        }
        public boolean catalystConfigurationContainer(Object container){return container==opened&&catalystMui1;}
        boolean revoked;
        public boolean catalystConfigurationSlot(Object slot){return slot!=slots.get(6)&&!(revoked&&slot==slots.get(5));}
        boolean hitChanged;
        int hitChecks;
        public void verifyActivation(ConfigurationRead.Request value){
            hitChecks++;
            if(hitChanged){throw new IllegalStateException("模拟 Forge 回调后命中改变");}
        }
        public void checkActivation(ConfigurationRead.Request value){if(swapMetaOnActivation){meta=new Object();}}
        public void open(ConfigurationRead.Request value,Object selected){ordinaryOpens++;openWindow();}
        public void openCatalystMui1(ConfigurationRead.Request value,Object selected){catalystOpens++;openWindow();}
        private void openWindow(){opens++;if(!openNoWindow){current=opened;}if(swapMetaOnOpen){meta=new Object();}if(throwAfterOpen){throw new IllegalStateException("原生派发后失败");}}
        public boolean owns(Object container,Object selected,ConfigurationRead.Kind kind){return container==opened;}
        public NativeConfigurationWindow.Frame frame(Object container,Object selected,ConfigurationRead.Kind kind){
            if(container!=opened||badFrame){throw new IllegalStateException("窗口形状不符");}
            List<NativeConfigurationWindow.SlotMapping> mappings=new ArrayList<NativeConfigurationWindow.SlotMapping>();
            if(kind==ConfigurationRead.Kind.FLUID){return new NativeConfigurationWindow.Frame(windowId,mappings,java.util.Collections.singletonList(slots.get(0)));}
            int count=kind==ConfigurationRead.Kind.FURNACE?3:27;
            for(int i=0;i<count+36;i++){int local=i-count,physical=i<count?i:local<27?local+9:local-27;mappings.add(new NativeConfigurationWindow.SlotMapping(i,badMapping?0:physical,i>=count));}
            List<Object> refs=new ArrayList<Object>(slots);if(changedSlot){refs.set(2,new Object());}
            if(duplicateSlot){refs.set(2,refs.get(0));}
            return kind==ConfigurationRead.Kind.INVENTORY?new NativeConfigurationWindow.Frame(windowId,mappings,refs,count)
                    :new NativeConfigurationWindow.Frame(windowId,mappings,refs);
        }
        public void close(){closes++;if(!closeNoConfirm){current=defaults;}if(swapMetaOnClose){meta=new Object();}}
    }
}
