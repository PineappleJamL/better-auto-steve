package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class WorkbenchAdapterTest {
    private static int checks;
    public static void main(String[] args) throws Exception {
        updatedOccupiedSlots();
        refreshGuards();
        staleGridReturn();
        persistentGrid();
        Fake success = new Fake(); WorkbenchAdapter adapter = new WorkbenchAdapter(success, "world");
        WorkbenchTransaction.Receipt receipt = adapter.craft(intent(), "episode", 2);
        check(success.picks == 1 && success.bag.get(0).item.equals("drawer") && success.bag.get(1).count == 0,
                "原生取出结果进入真实背包且完整材料消耗");
        check(receipt.output.item.equals("drawer") && !adapter.needsRescan(), "真实原生结果回执");
        Fake mismatch = new Fake(); mismatch.result = new Stack("other", 1, 64, 64);
        reject(new WorkbenchAdapter(mismatch, "world")); check(mismatch.writes == 0 && mismatch.picks == 0, "错配方不扣材料");
        Fake changed = new Fake(); changed.bag.set(0, new Stack("slab", 7, 64, 64));
        try {
            new WorkbenchAdapter(changed,"world").craft(intent(),"episode",2);
            throw new AssertionError("过期整包观察不能加工");
        } catch (GenericInventoryPort.BackpackChangedException expected) {
            check(changed.writes == 0 && changed.picks == 0,"过期整包观察触发可安全重算的零写入信号");
        }
        Fake returned = new Fake(); returned.returned = true;
        WorkbenchAdapter unknown = new WorkbenchAdapter(returned, "world"); reject(unknown);
        check(unknown.needsRescan() && returned.picks == 1, "意外返还停为未知而不重试");
        reject(unknown); check(returned.picks == 1, "未知结果不得再加工");
        Fake failed = new Fake(); failed.failPick = true;
        WorkbenchAdapter failure = new WorkbenchAdapter(failed, "world"); reject(failure);
        check(failure.needsRescan() && failed.picks == 1 && failure.hasHeldOutput(), "真实API回调异常锁住并保留已取原生结果");
        Fake reentrant = new Fake(); reentrant.changeDuringPrepare = true;
        reject(new WorkbenchAdapter(reentrant, "world")); check(reentrant.writes == 0, "配方钩子改包后最后复核阻断");
        Fake partial = new Fake(); partial.partialConsume=true;
        WorkbenchAdapter consumed=new WorkbenchAdapter(partial,"world");reject(consumed);reject(consumed);
        check(partial.picks==0 && consumed.needsRescan() && partial.bag.get(0).count==0 && partial.bag.get(1).count==1,
                "部分扣料失败不取结果不重试，不把复制网格当退料余额");
        Fake inserted=new Fake();inserted.failInsert=true;
        WorkbenchAdapter insertion=new WorkbenchAdapter(inserted,"world");reject(insertion);reject(insertion);
        check(inserted.picks==1 && inserted.bag.get(0).item.equals("drawer") && insertion.needsRescan(),"产物写入后异常不重复产出");
        Fake dirty=new Fake();dirty.failDirty=true;
        WorkbenchAdapter dirtied=new WorkbenchAdapter(dirty,"world");reject(dirtied);reject(dirtied);
        check(dirty.picks==1 && dirtied.needsRescan(),"同步异常保留未知而不重发");
        for (String change : Arrays.asList("bag", "grid", "station")) {
            Fake callback = new Fake();
            callback.changeDuringDirty = change;
            WorkbenchAdapter syncing = new WorkbenchAdapter(callback, "world");
            reject(syncing);
            reject(syncing);
            check(callback.picks == 1 && syncing.needsRescan(),
                    "同步后现场改变不得签发旧回执或重发：" + change);
        }
        Stack worn=new Stack("worn-tool",1,1,64);
        Fake tool=new Fake();
        tool.bag.set(1,new Stack("new-tool",1,1,64));
        tool.prediction=Collections.singletonList(worn);
        tool.remainder=worn;
        WorkbenchAdapter workingTool=new WorkbenchAdapter(tool,"world");
        WorkbenchTransaction.Intent preview=intent(tool.bag,Collections.<Stack>emptyList());
        check(workingTool.preflight(preview).get(0).item.equals("worn-tool") && tool.writes==0,
                "原生返还预览读取工具下一次耐久，无真实扣料");
        WorkbenchTransaction.Receipt returnedTool=workingTool.craft(intent(tool.bag,tool.prediction),"episode",2);
        check(returnedTool.after.get(0).item.equals("worn-tool") && returnedTool.after.get(1).item.equals("drawer")
                && returnedTool.gridAfter.get(0).count==0,"工作台余料和成品都收进真实背包");
        Fake directTool=new Fake();
        directTool.bag.set(1,new Stack("new-tool",1,1,64));
        directTool.prediction=Collections.singletonList(worn);
        directTool.directReturn=worn;
        WorkbenchTransaction.Receipt direct=new WorkbenchAdapter(directTool,"world")
                .craft(intent(directTool.bag,directTool.prediction),"episode",2);
        check(direct.after.get(0).item.equals("worn-tool") && direct.after.get(1).item.equals("drawer"),
                "原生已直接返还背包的工具不重复收取");
        Fake packed=new Fake();
        packed.bag.set(0,new Stack("slab",9,64,64));
        packed.bag.set(1,new Stack("last-use-tool",1,1,64));
        for(int i=2;i<36;i++){packed.bag.set(i,new Stack("filler",64,64,64));}
        packed.prediction=Collections.singletonList(worn);
        WorkbenchAdapter full=new WorkbenchAdapter(packed,"world");
        try {
            full.preflight(intent(packed.bag,Collections.<Stack>emptyList()));
            throw new AssertionError("应拒绝满包");
        } catch(ReflectiveOperationException expected) {
            check(expected.getMessage().equals("背包物品栏不足") && packed.picks==0 && packed.writes==0,
                    "容量同时包含工具返还和主结果，预检满包保留全部材料");
        }
        packed.prediction=Collections.emptyList();
        WorkbenchTransaction.Receipt broken=full.craft(intent(packed.bag,packed.prediction),"episode",2);
        check(broken.after.get(0).item.equals("slab") && broken.after.get(1).item.equals("drawer"),
                "原生工具最后一次损坏后让出背包位置");
        String registry="gregtech:gt.metatool.01";
        Stack charged=new Stack(registry.length()+":"+registry+":22:charged",1,1,64);
        Fake electric=new Fake();
        electric.bag.set(1,charged);
        electric.prediction=Collections.singletonList(charged.withAlternativeReturn(worn));
        electric.remainder=worn;
        WorkbenchAdapter electricAdapter=new WorkbenchAdapter(electric,"world");
        electric.bag.set(34,new Stack("clock",1,1,64));
        WorkbenchTransaction.Intent initial=intent(electric.bag,Collections.<Stack>emptyList());
        List<Stack> choices=electricAdapter.preflight(initial);
        WorkbenchTransaction.Intent saved=WorkbenchTransaction.Intent.fromData(intent(electric.bag,choices).toData());
        List<Stack> changedTool=electric.backpack();
        for(Stack updated:Arrays.asList(worn,new Stack(registry.length()+":"+registry+":22:other-charge",1,1,64))){
            changedTool.set(34,updated);
            check(!saved.compatibleBackpack(changedTool),"可选工具返还与同类工具变化必须重新核实");
        }
        WorkbenchTransaction.Receipt electricReceipt=electricAdapter.craft(saved,"episode",2);
        check(electricReceipt.returnedCount("worn-tool")==1 && electricReceipt.returnedCount(charged.item)==0,
                "电动工具扣耐久时由实际背包事实记录获得的返还，不计另一种预览结果");
        WorkbenchTransaction.Receipt replay=WorkbenchTransaction.Receipt.fromData(electricReceipt.toData());
        check(replay.returnedCount("worn-tool")==1 && replay.returnedCount("drawer")==0,
                "持久化重放保留电动工具原生结果并分开计算主产物");
        ordinaryContainerReturn();
        mismatchedPreviewChecksOnlyStableResults();
        System.out.println("WorkbenchAdapterTest: " + checks + " assertions passed");
    }

    private static void mismatchedPreviewChecksOnlyStableResults() throws Exception {
        for (Stack result : Arrays.asList(new Stack("other", 1, 64, 64), new Stack("drawer", 2, 64, 64), empty())) {
            Fake mismatch = new Fake();
            mismatch.result = result;
            WorkbenchAdapter adapter = new WorkbenchAdapter(mismatch, "world");
            try {
                adapter.preflight(intent());
                throw new AssertionError("错误产物或数量应拒绝");
            } catch (WorkbenchAdapter.ResultMismatchException expected) {
                check(mismatch.writes == 0 && mismatch.picks == 0 && !adapter.needsRescan(),
                        "稳定的其他产物、错误数量或空结果归为可重选的错配方");
            }
            try {
                adapter.craft(intent(), "episode", 2);
                throw new AssertionError("实际操作的错误预览应阻断");
            } catch (ReflectiveOperationException expected) {
                check(!(expected instanceof WorkbenchAdapter.ResultMismatchException) && mismatch.writes == 0 && mismatch.picks == 0,
                        "已派发的加工仍按原路径阻断错配方");
            }
        }
        Fake changed = new Fake();
        changed.result = new Stack("other", 1, 64, 64);
        changed.changeDuringPrepare = true;
        checkPreflightFailure(changed, "加工前真实背包已改变");
        Fake moved = new Fake();
        moved.result = empty();
        moved.invalidateDuringPrepare = true;
        checkPreflightFailure(moved, "工作台已失效");
        Fake callback = new Fake();
        callback.failResultPreview = true;
        checkPreflightFailure(callback, "原生预览回调失败");
    }

    private static void checkPreflightFailure(Fake access, String message) throws Exception {
        WorkbenchAdapter adapter = new WorkbenchAdapter(access, "world");
        try {
            adapter.preflight(intent());
            throw new AssertionError("预检应停止");
        } catch (ReflectiveOperationException expected) {
            check(!(expected instanceof WorkbenchAdapter.ResultMismatchException) && message.equals(expected.getMessage())
                    && access.writes == 0 && access.picks == 0 && !adapter.needsRescan(),
                    "现场或原生回调异常直接停止预检：" + message);
        }
    }

    private static void ordinaryContainerReturn() throws Exception {
        String water="22:minecraft:water_bucket:0:null", bucket="16:minecraft:bucket:0:null";
        Stack full=new Stack(water,1,1,64), emptyBucket=new Stack(bucket,1,16,64);
        for(boolean direct:Arrays.asList(false,true)){
            Fake fake=new Fake();
            fake.bag.set(0,full);
            fake.bag.set(1,new Stack("flour",2,64,64));
            fake.bag.set(2,new Stack(bucket,2,16,64));
            fake.result=new Stack("dough",2,64,64);
            fake.prediction=Collections.singletonList(emptyBucket);
            if(direct){fake.directReturn=emptyBucket;}
            else{fake.remainder=emptyBucket;}
            WorkbenchAdapter adapter=new WorkbenchAdapter(fake,"world");
            List<Stack> predicted=adapter.preflight(bucketIntent(fake.bag,Collections.emptyList()));
            check(predicted.size()==1 && predicted.get(0).sameValue(emptyBucket) && fake.writes==0 && fake.picks==0,
                    "已装水的桶只预演为空桶，预检无真实扣料");
            WorkbenchTransaction.Intent request=bucketIntent(fake.bag,predicted);
            WorkbenchTransaction.Receipt saved=WorkbenchTransaction.Receipt.fromData(adapter.craft(request,"episode",2).toData());
            check(saved.output.sameValue(fake.result)&&saved.returnedCount(bucket)==1&&saved.returnedCount("dough")==0,
                    "空桶实际返还一次，独立于主产物计数");
            check(saved.after.stream().noneMatch(stack->water.equals(stack.item))
                    && saved.after.stream().filter(stack->bucket.equals(stack.item)).mapToInt(stack->stack.count).sum()==3
                    && saved.after.get(1).sameValue(new Stack("flour",1,64,64))
                    && saved.gridAfter.stream().allMatch(stack->stack.count==0)
                    && fake.picks==1&&!adapter.needsRescan(),"无论原生返还落在九格还是背包，实包守恒且网格清空");
        }
        Fake packed=new Fake();
        packed.bag.set(0,full);
        packed.bag.set(1,new Stack("flour",2,64,64));
        for(int index=2;index<36;index++){packed.bag.set(index,new Stack("filler",64,64,64));}
        packed.result=new Stack("dough",2,64,64);
        packed.prediction=Collections.singletonList(emptyBucket);
        WorkbenchAdapter fullBag=new WorkbenchAdapter(packed,"world");
        try {
            fullBag.preflight(bucketIntent(packed.bag,Collections.emptyList()));
            throw new AssertionError("满包只腾出一个格时无法同时接收空桶和主产物");
        } catch(ReflectiveOperationException expected) {
            check("背包物品栏不足".equals(expected.getMessage())&&packed.writes==0&&packed.picks==0
                    &&packed.bag.get(0).sameValue(full)&&!fullBag.needsRescan(),"空间不足在扣料前确认，不形成未知实物动作");
        }
        for (boolean preflight : Arrays.asList(true, false)) {
            packed.changeDuringPrepare = true;
            packed.bag.set(2, new Stack("filler", 64, 64, 64));
            WorkbenchTransaction.Intent request = bucketIntent(packed.bag, packed.prediction);
            try {
                if (preflight) { fullBag.preflight(request); }
                else { fullBag.craft(request, "episode", 2); }
                throw new AssertionError("配方回调改变背包应阻断");
            } catch (ReflectiveOperationException expected) {
                check("加工前真实背包已改变".equals(expected.getMessage()) && packed.writes == 0
                        && packed.picks == 0 && !fullBag.needsRescan(),
                        "满包不能掩盖预览回调改变背包，禁止按单纯缺空间处理");
            }
        }
    }

    private static WorkbenchTransaction.Intent bucketIntent(List<Stack> before,List<Stack> returns){
        return new WorkbenchTransaction.Intent("task","snapshot",1,"action",1,"episode",1,0,
                Endpoint.block("world",0,1,2,3,"minecraft-workbench",1,0,-1),"dough-recipe",
                Arrays.asList(0,1,-1,-1,-1,-1,-1,-1,-1),before,Collections.nCopies(36,0),"dough",2,null,returns);
    }
    private static void reject(WorkbenchAdapter adapter) throws Exception {
        try { adapter.craft(intent(), "episode", 2); throw new AssertionError("应拒绝"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static void check(boolean value, String message) { checks++; if (!value) { throw new AssertionError(message); } }
    private static WorkbenchTransaction.Intent intent() {
        return intent(bag(),Collections.<Stack>emptyList());
    }
    private static WorkbenchTransaction.Intent intent(List<Stack> bag,List<Stack> returns) {
        List<Integer> reserved = new ArrayList<Integer>(); for (int i=0;i<36;i++) { reserved.add(0); }
        return new WorkbenchTransaction.Intent("task", "snapshot", 1, "action", 1, "episode", 1, 0,
                Endpoint.block("world",0,1,2,3,"minecraft-workbench",1,0,-1), "recipe",
                Arrays.asList(0,0,0,0,1,0,0,0,0), bag, reserved, "drawer", 1,null,returns);
    }
    private static List<Stack> bag() {
        List<Stack> result = new ArrayList<Stack>(); for (int i=0;i<36;i++) { result.add(empty()); }
        result.set(0,new Stack("slab",8,64,64)); result.set(1,new Stack("chest",1,64,64)); return result;
    }
    private static Stack empty() { return new Stack(null,0,64,64); }
    private static void updatedOccupiedSlots()throws Exception {
        Fake f=new Fake();
        f.bag.set(33,new Stack("clock#1",1,1,64));
        WorkbenchAdapter adapter=new WorkbenchAdapter(f,"world");
        WorkbenchTransaction.Intent frozen=intent(f.backpack(),Collections.emptyList());
        Stack current=new Stack("clock#2",1,1,64);
        f.bag.set(33,current);
        WorkbenchTransaction.Receipt result=adapter.craftCurrent(frozen,"episode",2);
        check(f.picks==1&&f.bag.get(33).sameValue(current)&&frozen.toData().equals(result.intent.toData())
                &&result.toData().containsKey("operationBefore"),"等待写前日志时无关占位更新，沿用原请求并按实物守恒");
        f.persistent=new Object();
        f.original=new ArrayList<>(Collections.nCopies(9,empty()));
        f.original.set(0,new Stack("slab",1,64,64));
        WorkbenchAdapter.GridReturn plan=adapter.planGridReturn(frozen.station,f.backpack());
        Stack latest=new Stack("clock#3",1,1,64);
        f.bag.set(33,latest);
        java.util.Map<String,Object> receipt=adapter.returnGrid(plan);
        check(f.bag.get(33).sameValue(latest)&&plan.request().equals(receipt.get("request"))
                &&receipt.containsKey("operationBefore")&&f.original.get(0).count==0,"退格不覆盖已更新的无关占位，保留原请求及实际基线");
    }
    private static void refreshGuards()throws Exception {
        for(String mode:Arrays.asList("legacy","changedInput","validate","dirty")){
            Fake f=new Fake();
            f.bag.set(33,new Stack("clock#1",1,1,64));
            WorkbenchAdapter adapter=new WorkbenchAdapter(f,"world");
            WorkbenchTransaction.Intent frozen=intent(f.backpack(),Collections.emptyList());
            f.bag.set(33,new Stack("clock#2",1,1,64));
            if("changedInput".equals(mode)){f.bag.set(1,empty());}
            if("validate".equals(mode)){f.changeDuringValidate=true;}
            if("dirty".equals(mode)){f.changeDuringDirty="bag";}
            try{
                if("legacy".equals(mode)){adapter.craft(frozen,"episode",2);}
                else{adapter.craftCurrent(frozen,"episode",2);}
                throw new AssertionError("未拒绝异常 "+mode);
            }catch(ReflectiveOperationException failure){
                boolean stale="legacy".equals(mode)||"changedInput".equals(mode);
                check(stale==(failure instanceof GenericInventoryPort.BackpackChangedException)
                        &&("dirty".equals(mode)?adapter.needsRescan()&&f.picks==1:f.writes==0&&!adapter.needsRescan()),
                        "只有写前过期可重算，同刻回调不可忽略 "+mode);
            }
            if("dirty".equals(mode)){
                try{adapter.craftCurrent(frozen,"episode",3);throw new AssertionError("不得重复加工");}
                catch(ReflectiveOperationException expected){check(f.picks==1,"更新基线后发生写后异常不得重发");}
            }
        }
    }
    private static void staleGridReturn()throws Exception {
        Fake f=new Fake();
        f.persistent=new Object();
        f.original=new ArrayList<>(Collections.nCopies(9,empty()));
        f.original.set(0,new Stack("slab",1,64,64));
        WorkbenchAdapter adapter=new WorkbenchAdapter(f,"world");
        Endpoint station=intent().station;
        WorkbenchAdapter.GridReturn old=adapter.planGridReturn(station,f.backpack());
        Stack added=new Stack("private#new",1,1,64);
        f.bag.set(35,added);
        try{
            adapter.returnGrid(old);
            throw new AssertionError("旧计划不得覆盖新背包");
        }catch(GenericInventoryPort.BackpackChangedException changed){
            check(f.writes==0&&!adapter.needsRescan()&&f.original.get(0).count==1,
                    "退料写前背包变化可以安全重查");
        }
        adapter.returnGrid(adapter.planGridReturn(station,f.backpack()));
        check(f.writes==1&&f.bag.get(0).count==9&&f.bag.get(35).sameValue(added),
                "按最新背包重排，保留新物品且仅搬一次");
        f.original.set(1,new Stack("slab",1,64,64));
        f.changeDuringDirty="bag";
        try{
            adapter.returnGrid(adapter.planGridReturn(station,f.backpack()));
            throw new AssertionError("写后变化不得当成成功");
        }catch(ReflectiveOperationException failure){
            check(!(failure instanceof GenericInventoryPort.BackpackChangedException)&&adapter.needsRescan()&&f.writes==2,
                    "写后变化必须保留未知，禁止重新派发");
        }
    }
    private static void persistentGrid()throws Exception {
        for(boolean mutate:new boolean[]{false,true}){
            Fake station=new Fake();
            station.persistent=new Object();station.original=new ArrayList<>(Collections.nCopies(9,empty()));
            station.previewChanged=mutate;
            WorkbenchAdapter adapter=new WorkbenchAdapter(station,"world");
            adapter.preflight(intent());
            check(station.writes==0&&station.original.stream().allMatch(s->s.count==0),"试排不写入实体合成站");
            if(mutate){
                reject(adapter);
                check(station.writes==0&&station.picks==0,"预览回调篡改材料时不允许写入实体九宫格");
            }else{
                WorkbenchTransaction.Receipt result=adapter.craft(intent(),"episode",2);
                check(station.loaded&&station.picks==1&&WorkbenchTransaction.STATION_RESULT_SLOT.equals(
                        WorkbenchTransaction.Receipt.fromData(result.toData()).resultSlotClass),"真实站点结果槽只取一次，回执可读回");
            }
        }
        for(String scenario:Arrays.asList("return","full","changed","replaced","unknown","denied")){
            Fake f=new Fake();
            f.persistent=new Object();
            f.original=new ArrayList<>(Collections.nCopies(9,empty()));
            f.original.set(0,new Stack("slab",60,64,64));
            f.original.set(8,new Stack("chest#nbt",1,1,64));
            for(int slot="full".equals(scenario)?3:4;slot<36;slot++){f.bag.set(slot,new Stack("private",64,64,64));}
            WorkbenchAdapter adapter=new WorkbenchAdapter(f,"world");
            Endpoint station=intent().station;
            adapter.validate(station);
            check(f.writes==0,"配置时不触碰九宫格");
            WorkbenchAdapter.GridReturn plan;
            try{
                plan=adapter.planGridReturn(station,f.backpack());
                check(!"full".equals(scenario)&&plan!=null&&f.writes==0,"仅在可完整退回时生成计划");
            }catch(ReflectiveOperationException full){
                check("full".equals(scenario)&&full.getMessage().contains("背包")&&f.writes==0&&f.original.get(0).count==60,
                        "最后一格放不下时不先取前八格");
                continue;
            }
            if("changed".equals(scenario)){f.original.set(8,empty());}
            if("replaced".equals(scenario)){f.persistent=new Object();}
            if("denied".equals(scenario)){f.stationUnavailable=true;}
            if("unknown".equals(scenario)){f.failDirty=true;}
            try{
                adapter.returnGrid(plan);
                check("return".equals(scenario)&&f.bag.get(0).count==64&&f.bag.get(2).count==4
                        &&"chest#nbt".equals(f.bag.get(3).item)&&f.original.stream().noneMatch(s->s.count!=0)
                        &&adapter.planGridReturn(station,f.backpack())==null,"先合并再拆分，原物保留完整身份，九格退净");
            }catch(ReflectiveOperationException rejected){
                check(!"return".equals(scenario)&&("unknown".equals(scenario)?adapter.needsRescan():f.writes==0),
                        "现场变化拒绝执行，写后未知停止 "+scenario);
            }
            int writes=f.writes;
            try{adapter.returnGrid(plan);throw new AssertionError("不得重复退回");}
            catch(ReflectiveOperationException expected){check(writes==f.writes,"重放不写入");}
        }
    }
    /** 双端网络回归使用同一原生槽夹具，避免按预期结果伪造服务端合成回执。 */
    public static WorkbenchAdapter dedicatedFixture(boolean station,boolean failPick){
        Fake fake=new Fake();fake.failPick=failPick;
        if(station){
            fake.persistent=new Object();
            fake.original=new ArrayList<>(Collections.nCopies(9,empty()));
            fake.original.set(0,new Stack("old",1,64,64));
        }
        return new WorkbenchAdapter(fake,"world");
    }
    public static WorkbenchAdapter packedFixture(boolean oldGrid,boolean emptySlot,boolean lateReturn){
        Fake fake=new Fake();
        fake.bag.set(0,new Stack("slab",lateReturn?8:9,64,64));
        fake.bag.set(1,new Stack("chest",2,64,64));
        for(int i=emptySlot?3:2;i<36;i++){fake.bag.set(i,new Stack("private",64,64,64));}
        if(oldGrid){
            fake.persistent=new Object();
            fake.original=new ArrayList<>(Collections.nCopies(9,empty()));
            fake.original.set(0,new Stack("old",1,64,64));
        }
        fake.lateReturn=lateReturn;
        return new WorkbenchAdapter(fake,"world");
    }
    private static final class Fake implements WorkbenchAdapter.Access {
        boolean lateReturn;
        Object persistent;
        boolean loaded,previewChanged;
        List<Stack> original;
        @Override public Object executionTable(Endpoint station,Object preview){return persistent==null?preview:persistent;}
        @Override public void loadGrid(Object table,Object preview){
            check(table==persistent&&preview==this&&bag.get(0).count==0&&bag.get(1).count==0,"扣料后才摆入实体九宫格");
            original=new ArrayList<>(grid);loaded=true;
        }
        @Override public Object persistentStation(){return persistent;}
        @Override public List<Stack> stationGrid(){return new ArrayList<>(original);}
        @Override public void evacuate(WorkbenchAdapter.GridReturn plan){
            writes++;bag=new ArrayList<>(plan.after);Collections.fill(original,empty());
            if(lateReturn){prediction=Collections.singletonList(new Stack("unexpected",1,1,64));}
        }
        List<Stack> bag=bag(); Stack result=new Stack("drawer",1,64,64); List<Stack> grid=new ArrayList<Stack>();
        List<Stack> prediction=Collections.emptyList();
        Stack remainder,directReturn;
        int writes,picks; boolean returned,failPick,changeDuringPrepare,partialConsume,failInsert,failDirty;
        boolean invalidateDuringPrepare,stationUnavailable,failResultPreview,changeDuringValidate;
        String changeDuringDirty;
        @Override public void validate(Endpoint station) throws ReflectiveOperationException {
            if(changeDuringValidate){bag.set(33,new Stack("clock#3",1,1,64));}
            if(stationUnavailable){throw new ReflectiveOperationException("工作台已失效");}
        }
        @Override public List<Stack> backpack() { return new ArrayList<Stack>(bag); }
        @Override public Object prepare(WorkbenchTransaction.Intent intent) {
            grid.clear();
            for(int source:intent.grid){
                Stack material=source<0?empty():bag.get(source);
                grid.add(source<0?material:new Stack(material.item,1,material.stackLimit,64));
            }
            if(changeDuringPrepare){bag.set(2,new Stack("private",1,64,64));}
            stationUnavailable=invalidateDuringPrepare;
            return this;
        }
        @Override public Stack result(Object table) throws ReflectiveOperationException {
            if(failResultPreview){throw new ReflectiveOperationException("原生预览回调失败");}
            if(previewChanged){grid.set(0,new Stack("tampered",1,64,64));}
            return result;
        }
        @Override public List<Stack> previewReturns(Object table) { return prediction; }
        @Override public String resultSlotClass(Object table) {
            return table==persistent?WorkbenchTransaction.STATION_RESULT_SLOT:"net.minecraft.inventory.SlotCrafting";
        }
        @Override public void consume(WorkbenchTransaction.Intent intent) throws ReflectiveOperationException {
            for(int i=0;i<36;i++){int remove=0;for(Integer slot:intent.grid){if(slot==i){remove++;}}
                if(remove>0){Stack old=bag.get(i);bag.set(i,old.count==remove?empty():new Stack(old.item,old.count-remove,64,64));writes++;
                    if(partialConsume){throw new ReflectiveOperationException("partial consume");}}}
        }
        @Override public Object pick(Object table) throws ReflectiveOperationException {
            picks++;return result;
        }
        @Override public void completePickup(Object table,Object actual) throws ReflectiveOperationException {
            if(table==persistent){Collections.fill(original,empty());}
            for(int i=0;i<9;i++){grid.set(i,empty());}
            if(returned){grid.set(0,new Stack("bucket",1,16,64));}
            if(remainder!=null){grid.set(0,remainder);}
            if(directReturn!=null){insert(directReturn);}
            if(failPick){throw new ReflectiveOperationException("native hook");}
        }
        @Override public Stack describe(Object stack) { return (Stack)stack; }
        @Override public List<Stack> grid(Object table) { return new ArrayList<Stack>(table==persistent?original:grid); }
        @Override public void collectGrid(Object table,List<Stack> values) throws ReflectiveOperationException {
            for(int i=0;i<9;i++){if(values.get(i).count>0){insert(values.get(i));grid.set(i,empty());}}
        }
        @Override public void insert(Object stack) throws ReflectiveOperationException {
            for(int i=0;i<36;i++){
                if(bag.get(i).count!=0){continue;}
                bag.set(i,(Stack)stack);
                writes++;
                if(failInsert){throw new ReflectiveOperationException("applied insert");}
                return;
            }
            throw new ReflectiveOperationException("full backpack");
        }
        @Override public void dirty() throws ReflectiveOperationException {
            if(failDirty){throw new ReflectiveOperationException("dirty");}
            if ("bag".equals(changeDuringDirty)) { bag.set(0, empty()); }
            if ("grid".equals(changeDuringDirty)) { grid.set(0, new Stack("bucket", 1, 16, 64)); }
            if ("station".equals(changeDuringDirty)) { stationUnavailable = true; }
        }
    }
}
