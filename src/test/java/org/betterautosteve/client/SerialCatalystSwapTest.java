package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteStore;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRouteRun.Progress;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** 第 27 组固化机两配方共用槽 5。在模拟的原生窗口与机器库存上运行实际调度和账本。 */
public final class SerialCatalystSwapTest {
    private static final String PLATE="23:gregtech:gt.metaitem.01:32301:null";
    private static final String INGOT="23:gregtech:gt.metaitem.01:32306:null";
    private static final String PLASTIC="14:molten.plastic:null";
    private static final String PRODUCT="23:gregtech:gt.metaitem.01:11874:null";
    private static final Endpoint SLOT=Endpoint.inventory("world",0,19,64,20,8,5,3);
    private static final Endpoint STORE=Endpoint.inventory("world",0,25,64,20,1,0,1);
    private static final Endpoint OUTPUT=SLOT.inventorySlot(8,6,3);
    private static final GenericFluidPort.Address TANK=new GenericFluidPort.Address("world",0,19,64,20,0);
    private static final Stack EMPTY=new Stack(null,0,64,64);

    private SerialCatalystSwapTest() { }

    public static void main(String[] args)throws Exception{
        check(PLATE,1,-1,false);
        check(PLATE,5,-1,false);
        check(PLATE,5,5,false);
        check(PLATE,5,4,false);
        check(INGOT,2,-1,false);
        check(PLATE,1,0,false);
        check("unrelated",1,-1,false);
        check(PLATE.replace(":null",":compound{}"),1,-1,false);
        check(PLATE,1,-1,true);
        check(PLATE,5,5,true);
        swapAndReturn(false);
        swapAndReturn(true);
        for(int failures:new int[]{1,3,10}){changedReturnBag(failures);}
        sharedReturn();
        sharedSwap(false);
        sharedSwap(true);
        borrowedSlotAsOrdinaryInput();
        missingSharedMold();
        pauseOnReturn(false,false);
        pauseOnReturn(true,false);
        pauseOnReturn(true,true);
        Endpoint old=SLOT.inventorySlot(8,5,2),otherSlot=SLOT.inventorySlot(8,4,2);
        Fixture otherSide=new Fixture(PLATE,1,-1,false,true,old);
        otherSide.returnSlot=old;
        swapAndReturn(otherSide,false);
        if(otherSide.lookups!=0){throw new AssertionError("本树跨面授权无需查询其它树");}
        Fixture denied=new Fixture(PLATE,1,-1,false,false,otherSlot);
        for(int tick=0;tick<200&&denied.run.running();tick++){denied.access.sequence++;denied.run.tick();}
        if(denied.run.running()||denied.actions!=0||denied.ready||denied.access.read(SLOT).count!=1
                ||!String.valueOf(denied.run.status().get("reason")).contains("未授权")){
            throw new AssertionError("不能借用另一物理槽的旧件身份 "+denied.run.status());
        }
        Fixture cross=new Fixture(PLATE,1,-1,false,true,otherSlot);
        cross.returnSlot=old;
        SavedCatalystTest.save(cross.access.file.getParent(),old,PLATE);
        cross.verifyPreflight();
        swapAndReturn(cross,false);
        if(cross.lookups!=2){throw new AssertionError("预检和实操须分别核对原授权面");}
        Fixture mismatch=new Fixture(PLATE,1,-1,false,true,old);
        mismatch.mismatch=true;
        for(int tick=0;tick<200&&mismatch.run.running();tick++){mismatch.access.sequence++;mismatch.run.tick();}
        if(mismatch.actions!=0||mismatch.run.running()||!String.valueOf(mismatch.run.status().get("reason")).contains("已改变")){
            throw new AssertionError("同槽不同面读数不一致不得执行 "+mismatch.run.status());
        }
        Fixture changed=new Fixture(PLATE,1,-1,false,false,otherSlot);
        changed.delay=new CompletableFuture<>();
        for(int tick=0;tick<200&&changed.lookups==0;tick++){changed.access.sequence++;changed.run.tick();}
        if(changed.lookups!=1||changed.actions!=0||!changed.run.running()){throw new AssertionError("等待期间不得移动");}
        changed.access.values.put(SLOT.physicalSlotId(),new Stack("other",1,64,64));
        changed.delay.complete(Collections.singletonMap(PLATE,old));
        for(int tick=0;tick<100&&changed.run.running();tick++){changed.access.sequence++;changed.run.tick();}
        if(changed.actions!=0||changed.lookups!=1||!"other".equals(changed.inspect(SLOT).item)
                ||!String.valueOf(changed.run.status().get("reason")).contains("未授权")){
            throw new AssertionError("等待读档时换入的无关物品不得移动 "+changed.run.status());
        }
        System.out.println("SerialCatalystSwapTest passed");
    }

    private static void changedReturnBag(int failures)throws Exception{
        Fixture f=new Fixture(PLATE,1,-1,false,true);
        advance(f,true);
        if(f.actions!=2||f.carried(PRODUCT)!=2||f.ledger.read().pending!=null){throw new AssertionError("收货后才模拟归还选槽变化");}
        f.bagFailures=failures;
        advance(f,false);
        Map<String,Object> status=f.run.status();
        if(f.access.fluidWrites!=1||f.carried(PRODUCT)!=2||f.carried("other")!=1||f.ledger.read().pending!=null){
            throw new AssertionError("归还重查不得重投、重收或覆盖新物品 "+status);
        }
        if(failures<=3){
            if(!"COMPLETED".equals(status.get("phase"))||f.actions!=3||f.inspect(SLOT).count!=0
                    ||f.carried(INGOT)!=1||!f.ledger.read().debts.isEmpty()||f.bagFailures!=0){
                throw new AssertionError("归还前观察失效应按新槽只取一次 "+status);
            }
        }else if(!"BLOCKED".equals(status.get("phase"))||!"COLLECTED".equals(status.get("batchFeedState"))
                ||!"CONFIRMED".equals(status.get("feedState"))||!String.valueOf(status.get("reason")).contains("尚未取回模具")
                ||f.actions!=2||f.inspect(SLOT).count!=1||f.ledger.read().debts.size()!=1||f.bagFailures!=6){
            throw new AssertionError("持续无法复核须保留已收货状态和归还义务 "+status);
        }
    }

    private static void pauseOnReturn(boolean fromTask,boolean storage)throws Exception{
        Fixture f=new Fixture(PLATE,1,-1,false,true);
        BackpackLedger account=new BackpackLedger();
        f.port.manageSpace(account);
        if(storage){f.port.useStorage(new ChainStorage(Collections.singletonList(f.storage)));}
        if(fromTask){
            List<Stack> before=new ArrayList<>(f.access.bag);before.set(3,EMPTY);
            account.confirmed(before,f.access.bag);
        }else{account.observe(f.access.bag);}
        boolean produced=false,filled=false;
        for(int tick=0;tick<600&&f.run.running()&&!f.port.spaceWaiting();tick++){
            f.access.sequence++;f.run.tick();
            if(f.access.fluidGate!=null){f.access.fluidGate.complete(null);}
            if(!produced&&f.access.fluidWrites==1){
                produced=true;f.access.values.put(OUTPUT.physicalSlotId(),new Stack(PRODUCT,2,64,64));
            }
            if(!filled&&"RETURN".equals(f.run.status().get("phase"))){
                filled=true;
                for(int i=0;i<f.access.bag.size();i++){
                    if(f.access.bag.get(i).count==0){f.access.bag.set(i,new Stack("stone",64,64,64));}
                }
            }
        }
        if(!filled||!f.port.spaceWaiting()||!f.run.running()||f.actions!=2||f.ledger.read().debts.size()!=1
                ||!f.port.spaceReason().contains("催化剂")||f.ledger.read().pending!=null||f.inspect(SLOT).count!=1){
            throw new AssertionError("背包满应保留机内原件、已确认债务及活动任务 "+f.run.status());
        }
        if(storage){
            // 入仓走执行端独立的物品写前文件，原模具仍由真实催化剂账本管理。
            f.access.catalystLedger=null;
        }else{
            for(int tick=0;tick<50;tick++){f.access.sequence++;f.run.tick();}
            if(f.actions!=2||!f.run.running()||!f.port.spaceWaiting()||f.access.fluidWrites!=1){
                throw new AssertionError("没有空间时不能重复投料或重复开窗");
            }
            f.access.bag.set(35,EMPTY);
        }
        for(int tick=0;tick<150&&f.run.running();tick++){
            f.access.sequence++;f.run.tick();
            if(f.access.fluidGate!=null){f.access.fluidGate.complete(null);}
        }
        if(storage&&(f.storedProduct()!=2||f.carried(PRODUCT)!=0||Collections.frequency(f.access.actions,"DEPOSIT")!=1)){
            throw new AssertionError("满包归还模具前，只允许将本轮两件成品入仓一次 "+f.access.actions+" "+f.run.status());
        }
        if(!"COMPLETED".equals(f.run.status().get("phase"))||f.actions!=3||f.access.fluidWrites!=1
                ||f.ledger.read().pending!=null||!f.ledger.read().debts.isEmpty()||f.carried(INGOT)!=1
                ||account.movable(INGOT)!=(fromTask?1:0)||account.movable(PLATE)!=0||account.movable("stone")!=0){
            throw new AssertionError("腾位后只归还一次，保护私人原件及预装旧件 "+f.run.status());
        }
    }

    /** 主批收齐、尚未归还时，两个独立分支先后用同一槽。每个分支保留自己的实际检查点。 */
    private static void sharedReturn()throws Exception{
        Fixture owner=new Fixture(INGOT,1,-1,false,true);
        advance(owner,true);
        if(owner.ledger.read().debts.size()!=1||owner.carried(PRODUCT)!=2||owner.actions!=0){
            throw new AssertionError("主批须已收齐并持有一笔归还义务 "+owner.run.status());
        }
        for(int i=0;i<2;i++){
            Fixture branch=new Fixture(INGOT,1,-1,false,true);
            branch.access.values.put(SLOT.physicalSlotId(),owner.inspect(SLOT));
            if(i==0){branch.port.shareLocations(owner.port);}else{branch.port.inheritSupplyStock(owner.port);}
            while(branch.access.fluidWrites==0&&branch.run.running()&&branch.access.sequence<300){
                branch.access.sequence++;branch.run.tick();
                if(branch.access.fluidGate!=null){branch.access.fluidGate.complete(null);}
            }
            if(branch.access.fluidWrites!=1){throw new AssertionError("共用分支未能投料 "+branch.run.status());}
            for(int tick=0;tick<10;tick++){owner.access.sequence++;owner.run.tick();}
            if(owner.actions!=0||!owner.run.running()){throw new AssertionError("共用批次收齐前不能取回");}
            branch.access.values.put(OUTPUT.physicalSlotId(),new Stack(PRODUCT,2,64,64));
            advance(branch,false);
            owner.access.values.put(SLOT.physicalSlotId(),branch.inspect(SLOT));
            if(!"COMPLETED".equals(branch.run.status().get("phase"))||branch.carried(PRODUCT)!=2||branch.access.fluidWrites!=1
                    ||branch.actions!=0||owner.inspect(SLOT).count!=1||owner.ledger.read().debts.size()!=1){
                throw new AssertionError("分支完成后不应再次认领并提前取走主批模具 "+branch.run.status());
            }
        }
        advance(owner,false);
        if(!"COMPLETED".equals(owner.run.status().get("phase"))||owner.actions!=1||owner.access.fluidWrites!=1
                ||owner.inspect(SLOT).count!=0||owner.carried(INGOT)!=2){
            throw new AssertionError("收齐后只归还一次，主批不得重复投料 "+owner.run.status());
        }
    }

    private static void missingSharedMold()throws Exception{
        Fixture owner=new Fixture(INGOT,1,-1,false,true);
        advance(owner,true);
        for(String actual:new String[]{null,PLATE}){
            Fixture branch=new Fixture(INGOT,1,-1,false,true);
            branch.port.shareLocations(owner.port);
            branch.access.values.put(SLOT.physicalSlotId(),actual==null?EMPTY:new Stack(actual,1,64,64));
            advance(branch,false);
            if(!"BLOCKED".equals(branch.run.status().get("phase"))||branch.actions!=0||branch.access.fluidWrites!=0
                    ||owner.ledger.read().debts.size()!=1){
                throw new AssertionError("没有取回回执，空槽或换物不能接手、补投或销账 "+branch.run.status());
            }
        }
        owner.access.values.put(SLOT.physicalSlotId(),EMPTY);
        advance(owner,false);
        if(!"BLOCKED".equals(owner.run.status().get("phase"))||owner.actions!=0||owner.ledger.read().debts.size()!=1){
            throw new AssertionError("无凭证空槽仍须阻断原任务");
        }
        Fixture fresh=new Fixture(INGOT,1,-1,false,true);
        swapAndReturn(fresh,true);
        if(owner.ledger.read().debts.size()!=1){throw new AssertionError("新一轮不得清除旧记录");}
    }

    private static void borrowedSlotAsOrdinaryInput()throws Exception{
        Fixture owner=new Fixture(PLATE,1,-1,false,true);
        CatalystLedger.Debt plate=owner.ledger.permittedDebts().stream().filter(d->PLATE.equals(d.identity)).findFirst().get();
        owner.port.saveCheckpoint(owner.port.pollCheckpoint().withDebt(plate));
        owner.port.pollCheckpoint();
        Fixture branch=new Fixture(PLATE,1,-1,false,true);
        branch.prior=owner;
        SerialRoute.Node input=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"ore",1,SLOT,null);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Arrays.asList(input,
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,PRODUCT,1,OUTPUT,null)));
        ExecutionPlan plan=ExecutionPlan.compile("ordinary",Collections.singletonList(new ExecutionPlan.Node(
                0,"machine",PRODUCT,1,1,Collections.singletonMap("ore",1L),Collections.emptyMap(),Collections.emptyList(),true)),
                Collections.singletonList(0));
        SerialRouteWorldPort ordinary=new SerialRouteWorldPort(branch.boundary,()->branch.access.sequence,route,plan,"test",null);
        ordinary.inheritSupplyStock(owner.port);
        for(int i=0;i<40&&(branch.actions==0||branch.closing);i++){
            branch.access.sequence++;
            Progress p=ordinary.step(input,1);
            if(p.blockage()!=null){throw new AssertionError(p.blockage());}
        }
        if(branch.actions!=1||!owner.ledger.read().debts.isEmpty()||branch.carried(PLATE)!=1||branch.inspect(SLOT).count!=0){
            throw new AssertionError("同槽后来用于普通输入，退回的物品必须在原账本结清");
        }
    }

    private static void sharedSwap(boolean interrupt)throws Exception{
        Fixture owner=new Fixture(PLATE,1,-1,false,true);
        CatalystLedger.Debt plate=owner.ledger.permittedDebts().stream().filter(d->PLATE.equals(d.identity)).findFirst().get();
        owner.port.saveCheckpoint(owner.port.pollCheckpoint().withDebt(plate));
        owner.port.pollCheckpoint();
        Fixture branch=new Fixture(PLATE,1,-1,interrupt,true);
        branch.port.inheritSupplyStock(owner.port);
        branch.prior=owner;
        if(interrupt){advance(branch,false);}else{swapAndReturn(branch,false);}
        CatalystLedger.Snapshot saved=owner.ledger.read();
        if(interrupt){
            if(branch.actions!=1||saved.pending==null||saved.debts.size()!=1||branch.access.fluidWrites!=0
                    ||!"BLOCKED".equals(branch.run.status().get("phase"))){
                throw new AssertionError("换模回执中断，原账本须保留在途记录，不重发 "+branch.run.status());
            }
        }else if(saved.pending!=null||!saved.debts.isEmpty()||branch.actions!=3){
            throw new AssertionError("原账本核实退件后才能装新件，不能再次归还旧件");
        }
    }

    private static void advance(Fixture f,boolean beforeReturn)throws Exception{
        boolean produced=f.access.fluidWrites!=0;
        for(int tick=0;tick<500&&f.run.running();tick++){
            f.access.sequence++;f.run.tick();
            if(f.access.fluidGate!=null){f.access.fluidGate.complete(null);}
            if(!produced&&f.access.fluidWrites==1){
                f.access.values.put(OUTPUT.physicalSlotId(),new Stack(PRODUCT,2,64,64));
                produced=true;
            }
            if(beforeReturn&&f.ledger.read().rounds==1){return;}
        }
    }

    private static void swapAndReturn(boolean correct)throws Exception{
        Fixture f=new Fixture(correct?INGOT:PLATE,1,-1,false,true);
        swapAndReturn(f,correct);
        if(f.lookups!=0){throw new AssertionError("本树已授权或可复用时不读取其它树");}
    }

    private static void swapAndReturn(Fixture f,boolean correct)throws Exception{
        int swaps=correct?0:2;
        int plates=correct?0:1;
        int ingots=correct?2:1;
        boolean produced=false;
        for(int tick=0;tick<500&&f.run.running();tick++){
            f.access.sequence++;f.run.tick();
            if(f.access.fluidGate!=null){f.access.fluidGate.complete(null);}
            if(!produced&&f.access.fluidWrites==1){
                if(f.actions!=swaps||f.carried(PLATE)!=plates||f.carried(INGOT)!=ingots-1||!INGOT.equals(f.inspect(SLOT).item)
                        ||f.ledger.read().debts.size()!=1||!f.access.movedFluidAmounts.equals(Collections.singletonList(288))){
                    throw new AssertionError("注液前应只取走板模并装入锭模，登记锭模一件");
                }
                // 此处只模拟机器产物到达，仍由产品的收货动作取出。
                f.access.values.put(OUTPUT.physicalSlotId(),new Stack(PRODUCT,2,64,64));
                produced=true;
            }
        }
        CatalystLedger.Snapshot saved=f.ledger.read();
        if(!produced||!"COMPLETED".equals(f.run.status().get("phase"))||f.actions!=swaps+1||f.access.fluidWrites!=1
                ||f.carried(PRODUCT)!=2||f.carried(PLATE)!=plates||f.carried(INGOT)!=ingots||f.inspect(SLOT).count!=0
                ||saved.pending!=null||!saved.debts.isEmpty()){
            throw new AssertionError("产物收齐后须归还一件锭模并结清本轮记录 "+f.run.status());
        }
    }

    /** free 为 -1 代表普通空背包，非负时只允许两格板模的剩余空间。 */
    private static void check(String item,int count,int free,boolean interrupted)throws Exception{
        Fixture f=new Fixture(item,count,free,interrupted,false);
        int before=f.carried(PLATE);
        for(int i=0;i<200&&f.run.running()&&!f.ready;i++){f.access.sequence++;f.run.tick();}
        if(interrupted){for(int i=0;i<20;i++){f.access.sequence++;f.run.tick();}}
        CatalystLedger.Snapshot state=f.ledger.read();
        if(f.access.transferAttempts!=0||f.access.fluidWrites!=0||!state.debts.isEmpty()){
            throw new AssertionError("换模前不允许普通物品搬运、注液或伪造归还记录");
        }
        int left=f.access.read(SLOT).count;
        if(interrupted){
            if(f.ready||f.actions!=1||state.pending==null||!"GT_INPUT_CLEANUP".equals(state.pending.get("kind"))
                    ||left!=(free>0?2:0)||f.carried(PLATE)!=before+count-left||f.run.running()){
                throw new AssertionError("原生动作失去回执后须保留写前记录并停止 "+f.run.status());
            }
        }else if(free>=0&&free<count||!PLATE.equals(item)&&!INGOT.equals(item)){
            if(f.ready||f.actions!=0||left!=count||f.run.running()||state.pending!=null
                    ||f.carried(PLATE)!=before||free>=0&&!String.valueOf(f.run.status().get("reason")).contains("背包")){
                throw new AssertionError("背包满或无关物品必须在搬运前停止 "+f.run.status());
            }
        }else if(!f.ready||state.pending!=null||!f.run.running()
                ||(PLATE.equals(item)?left!=0||f.carried(PLATE)!=before+count||f.actions!=(free>0?2:1):left!=count||f.actions!=0)){
            throw new AssertionError("槽 5 已配置的旧板模应完整取回，已有锭模应原位保留 "+f.run.status());
        }
    }

    private static final class Fixture implements SerialRouteWorldPort.CatalystOperations,CatalystMachineOperations.Machine {
        final SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        final CatalystLedger ledger;
        final SerialRouteRun run;
        final SerialRouteWorldPort port;
        final SerialRouteWorldPort.Access boundary;
        final ChainPreflight.Job job;
        final List<Integer> remoteFaces=new ArrayList<>();
        boolean mismatch;
        final StationBindings storage;
        final boolean interrupted;
        int actions,lookups,bagFailures;
        Endpoint returnSlot=SLOT;
        CompletableFuture<Map<String,Endpoint>> delay;
        boolean closing;
        boolean ready;
        Fixture prior;

        Fixture(String item,int count,int free,boolean interrupted,boolean complete)throws Exception{
            this(item,count,free,interrupted,complete,SLOT);
        }
        Fixture(String item,int count,int free,boolean interrupted,boolean complete,Endpoint plateSlot)throws Exception{
            this.interrupted=interrupted;
            List<ExecutionPlan.Node> recipes=new ArrayList<>();
            List<SerialRoute.Node> nodes=new ArrayList<>();
            List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
            List<CatalystRouteBindings.Binding> bindings=new ArrayList<>();
            if(free>=0){
                Collections.fill(access.bag,new Stack("stone",64,64,64));
                access.bag.set(4,new Stack(PLATE,64-free/2,64,64));
                access.bag.set(5,new Stack(PLATE,64-free+free/2,64,64));
            }
            for(int id:new int[]{3,40}){
                String mold=id==3?PLATE:INGOT;
                String product=id==3?"23:gregtech:gt.metaitem.01:17874:null":PRODUCT;
                String key="gt.recipe.fluidsolidifier."+id;
                recipes.add(new ExecutionPlan.Node(id,key,product,2,1,Collections.emptyMap(),Collections.emptyMap(),
                        Collections.singletonMap(PLASTIC,144L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                        false,Collections.singletonMap(mold,1L)));
                List<String> ids=Arrays.asList("setup"+id,"input"+id,"output"+id);
                nodes.add(new SerialRoute.Node(ids.get(0),SerialRoute.Kind.BIND_CATALYST,null,0,null,null));
                nodes.add(new SerialRoute.Node(ids.get(1),SerialRoute.Kind.FLUID_INPUT,PLASTIC,144,null,TANK));
                nodes.add(new SerialRoute.Node(ids.get(2),SerialRoute.Kind.ITEM_OUTPUT,product,1,OUTPUT,null));
                Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
                caps.put(SerialRecipeConfiguration.fluidKey(TANK,PLASTIC),SerialRecipeConfiguration.Capacity.fluid(4000));
                caps.put(SerialRecipeConfiguration.itemKey(OUTPUT,product),SerialRecipeConfiguration.Capacity.item(64,64));
                groups.add(new SerialRecipeConfiguration.Group(id,key,ids,caps));
                bindings.add(CatalystRouteBindings.Binding.forSlots(id,key,Collections.singletonMap(mold,id==3?plateSlot:SLOT),ids.get(0)));
                if(id==3){access.bag.set(0,new Stack(product,2,64,64));}
            }
            ExecutionPlan plan=ExecutionPlan.compile("solidifier",recipes,Arrays.asList(3,40));
            SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,nodes)
                    .withRecipes(new SerialRecipeConfiguration(groups)).withCatalystBindings(bindings);
            job=new ChainPreflight.Job("test",plan,route,null,null,null);
            storage=StationBindings.empty(plan,"world","test",route.playerUuid,0).putStorageContainer(STORE,1);
            access.values.put(SLOT.physicalSlotId(),new Stack(item,count,64,64));
            access.realFluid=true;access.fluidName="molten.plastic";access.autoProduce=false;
            access.fluidTotals=Collections.singletonMap(PLASTIC,288L);
            access.bag.set(2,new Stack("filled",1,64,64));access.carrierAmounts.put(2,288);
            access.bag.set(3,new Stack(INGOT,1,64,64));
            ledger=new CatalystLedger(access.file.getParent(),route,plan);access.catalystLedger=ledger;
            CatalystRunFile checkpoint=new CatalystRunFile(ledger,Runnable::run);
            boundary=(SerialRouteWorldPort.Access)Proxy.newProxyInstance(
                    getClass().getClassLoader(),new Class<?>[]{SerialRouteWorldPort.Access.class},(proxy,method,args)->{
                        if(bagFailures>0&&("pollBackpack".equals(method.getName())||"freshBackpack".equals(method.getName()))){
                            bagFailures--;
                            access.bag.set(35,new Stack("other",1,64,64));
                            throw new org.betterautosteve.inventory.GenericInventoryPort.BackpackChangedException(35,"other");
                        }
                        if(method.getName().equals("remoteCatalystSlot")){remoteFaces.add(((Endpoint)args[0]).side);}
                        if(mismatch&&method.getName().equals("pollCatalystCleanupRead")&&((Endpoint)args[0]).side==2){
                            return new org.betterautosteve.task.TaskRuntime.Slot((Endpoint)args[0],"other",1,64,64);
                        }
                        if(method.getName().equals("readSavedCatalysts")){
                            lookups++;
                            if(delay!=null){return delay;}
                            return CompletableFuture.completedFuture(SerialRouteStore.readSavedCatalystReturns(
                                    access.file.getParent(),route.playerUuid,(Endpoint)args[0],SavedCatalystTest.SCOPES));
                        }
                        if(method.getName().equals("pollNativeInputCleanup")){
                            SerialRouteWorldPort.CatalystReturn permit=(SerialRouteWorldPort.CatalystReturn)args[7];
                            if(returnSlot.side!=SLOT.side&&(permit==null||!permit.permits(returnSlot,PLATE)
                                    ||permit.permits(SLOT,PLATE)||permit.permits(returnSlot,INGOT)||!permit.configured.toData().equals(SLOT.toData()))){
                                throw new AssertionError("退件授权必须限定原面、同一实槽和旧件身份");
                            }
                            return cleanup((Endpoint)args[0],(String)args[1],(int)args[2],(int)args[3],(CatalystRunFile)args[4]);
                        }
                        try{return method.invoke(access,args);}
                        catch(InvocationTargetException failure){throw failure.getCause();}
                    });
            port=new SerialRouteWorldPort(boundary,()->access.sequence,route,plan,"test",
                    null,Collections.emptyList(),checkpoint,complete?new CatalystMachineOperations(this,ledger):this);
            run=SerialRouteRun.withCatalysts(route,port);
        }

        void verifyPreflight()throws Exception{
            access.remoteMachines=true;
            access.knownCarrierContents.put("filled",new GenericFluidTransfer.Contents(PLASTIC,288,true));
            ChainStock stock=new ChainStock();
            for(int tick=0;tick<100;tick++){
                access.sequence++;
                SerialRecipePlan.Result result=port.pollPreflight(stock,Collections.emptyMap());
                if(result==null){continue;}
                ChainPreflight.Scan scan=ChainPreflight.Scan.read(job,port,result);
                if(!scan.problems.isEmpty()||!scan.needs.isEmpty()||!remoteFaces.equals(Arrays.asList(SLOT.side,returnSlot.side))
                        ||!access.reached.isEmpty()||actions!=0||lookups!=1){
                    throw new AssertionError("预检须只读核对新旧两面，不走动、不搬动 "+remoteFaces+" "+scan.problems+" "+
                            (scan.needs.isEmpty()?"":scan.needs.get(0).row.identity)+" "+access.reached);
                }
                port.resetPreflight();
                return;
            }
            throw new AssertionError("换模预检未完成");
        }

        int storedProduct(){
            Stack stack=access.values.getOrDefault(STORE.physicalSlotId(),EMPTY);
            return PRODUCT.equals(stack.item)?stack.count:0;
        }

        int carried(String item){
            return access.bag.stream().filter(stack->item.equals(stack.item)).mapToInt(stack->stack.count).sum();
        }

        Progress cleanup(Endpoint point,String item,int target,int amount,CatalystRunFile file)throws Exception{
            if(closing){closing=false;return Progress.done();}
            if(file==null){throw new AssertionError("同一槽的待还模具不能按无账本普通物品清理");}
            if(!point.toData().equals(returnSlot.toData())||!PLATE.equals(item)||file.poll().debts.size()!=(prior==null?0:1)){
                throw new AssertionError("清槽必须使用原生槽与确切实物，不依赖本轮归还记录");
            }
            return move(null,false,target,amount,file);
        }

        @Override public boolean reach(Endpoint station){return access.reach(station);}
        @Override public Stack inspect(Endpoint station){return access.values.get(station.physicalSlotId());}
        @Override public Progress move(CatalystLedger.Debt permit,boolean install,int target,int amount,CatalystRunFile file)throws Exception{
            if(closing){closing=false;return Progress.done();}
            Endpoint point=permit==null?returnSlot:permit.slot;
            String item=permit==null?PLATE:permit.identity;
            Stack from=install?access.bag.get(target):inspect(point),to=install?inspect(point):access.bag.get(target);
            if(!(permit==null?returnSlot:SLOT).toData().equals(point.toData())||!NativeCatalystSlot.canMove(from,to,item,amount)
                    ||permit!=null&&(!INGOT.equals(item)||amount!=1||(install?actions!=1:carried(PRODUCT)+storedProduct()!=2))){
                throw new AssertionError("原生换模必须使用绑定槽位，先清后装，收齐后归还");
            }
            Map<String,Object> request=new LinkedHashMap<>();
            request.put("action","mold-"+actions);request.put("kind",permit==null?"GT_INPUT_CLEANUP":"GT_CATALYST");
            request.put("install",install);
            if(permit!=null){
                request.put("catalystNodeId",permit.nodeId);request.put("catalystCollectionId",permit.collectionNodeId);
            }
            request.put("station",point.toData());request.put("machineSlot",point.slot);request.put("backpackSlot",target);
            request.put("item",item);request.put("count",amount);request.put("source",from.toData());request.put("target",to.toData());
            file.save(file.poll().withPending(request));
            CatalystLedger.Snapshot pending=file.poll();
            CatalystLedger journal=permit==null&&prior!=null?prior.ledger:ledger;
            if(pending.pending==null||!pending.pending.equals(journal.read().pending)){throw new AssertionError("缺少写前记录");}
            actions++;
            Stack after=new Stack(item,to.count+amount,to.stackLimit,to.slotLimit);
            Stack left=from.count==amount?EMPTY:new Stack(item,from.count-amount,from.stackLimit,from.slotLimit);
            access.values.put(point.physicalSlotId(),install?after:left);access.bag.set(target,install?left:after);
            if(interrupted){throw new IllegalStateException("测试中断原生回执");}
            Map<String,Object> receipt=new LinkedHashMap<>();receipt.put("request",request);
            receipt.put("sourceAfter",left.toData());receipt.put("targetAfter",after.toData());
            CatalystLedger.Snapshot applied=pending.confirmedCatalyst(receipt);
            if(permit!=null){applied=install?applied.withDebt(permit):applied.withoutDebt(permit);}
            else if(prior!=null){applied=applied.withoutDebt(pending.debts.get(0));}
            file.save(applied);
            if(amount==3){return Progress.done();}
            closing=true;
            return Progress.busy();
        }

        @Override public Progress prepare(CatalystRouteBindings.Stage stage,CatalystRunFile file,
                SerialRouteWorldPort.CatalystSupply supply)throws Exception{
            if(stage.recipe.id!=40||file.poll().pending!=null){throw new AssertionError("只应执行尚缺的锭配方");}
            ready=true;
            return Progress.busy();
        }
        @Override public void requireInPlace(CatalystRouteBindings.Stage stage){throw new AssertionError("测试止于装模前");}
        @Override public Progress returnCatalysts(CatalystLedger.Snapshot state,CatalystRunFile file,
                SerialRouteWorldPort.CatalystSupply supply){throw new AssertionError("测试止于装模前");}
    }
}
