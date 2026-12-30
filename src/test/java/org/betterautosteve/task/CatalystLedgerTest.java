package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystLedger.Debt;
import org.betterautosteve.task.CatalystLedger.Snapshot;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public final class CatalystLedgerTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String OTHER="00000000-0000-0000-0000-000000000002";
    private static int checks;
    private CatalystLedgerTest() { }

    public static void main(String[] args)throws Exception {
        Path directory=Files.createTempDirectory(Paths.get("build"),"catalyst-ledger-");
        SerialRoute route=route(PLAYER,1,6,false);
        ExecutionPlan plan=plan("first","press",2);
        UUID runId=UUID.randomUUID();
        CatalystLedger ledger=new CatalystLedger(directory,route,plan,runId);
        Debt mold=ledger.permittedDebts().get(0);
        ExecutionPlan candidatePlan=planWithCatalystAlternatives();
        CatalystLedger candidateLedger=new CatalystLedger(directory,route,candidatePlan);
        check(candidateLedger.permittedDebts().size()==2
                &&candidateLedger.permittedDebts().stream().anyMatch(debt->debt.identity.equals("mold"))
                &&candidateLedger.permittedDebts().stream().anyMatch(debt->debt.identity.equals("variant"))
                &&candidateLedger.permittedDebts().stream().allMatch(debt->debt.amount==1&&debt.slot.sameInventorySlot(mold.slot)),
                "催化剂候选只扩实际身份授权，保留原槽和件数");
        Snapshot candidateDebt=candidateLedger.write(candidateLedger.empty().withDebt(
                candidateLedger.permittedDebts().stream().filter(debt->debt.identity.equals("variant")).findFirst().get()));
        expectArgument(()->candidateLedger.write(candidateDebt.withDebt(new Debt("feed","collect",mold.slot,"unknown",1))),
                "NEI 未授权催化剂身份不能建立归还债务");
        Snapshot initial=ledger.read();
        check(initial.revision==0&&initial.nextNode==-1&&initial.debts.isEmpty(),"不存在的记录不授权任何实物");
        Snapshot ready=ledger.write(initial.withProgress(0,4,0).withDebt(mold));
        expectIOException(()->ledger.write(initial),"迟到旧版本不能覆盖已确认记录");

        Map<String,Object> feed=new LinkedHashMap<>();
        feed.put("action","feed-A");feed.put("count",2);feed.put("windowId",7);
        feed.put("station",mold.slot.toData());
        Snapshot written=ledger.write(ready.withPending(feed));
        CatalystLedger reopened=new CatalystLedger(directory,route,plan("new-snapshot","press",2),runId);
        Snapshot pending=reopened.read();
        check(pending.pending.get("count").equals(2L)&&pending.remaining==4&&pending.debts.equals(Collections.singletonList(mold)),
                "重启保留原完整请求、原剩余量和旧催化剂义务");
        check(CatalystLedger.sameRequest(feed,pending.pending),"原生窗口请求的 Integer 与落盘后的 Long 可逐字段核对");
        try{
            pending.pending.put("count",9L);
            throw new AssertionError("复读后的在途动作可变");
        }catch(UnsupportedOperationException immutable){checks++;}
        feed.put("count",3);
        check(!CatalystLedger.sameRequest(feed,pending.pending),"落盘请求的数量变化不能通过核对");
        check(written.pending.get("count").equals(2L),"待确认请求独立于调用方可变对象");
        expectArgument(()->pending.confirmed(feed),"不同请求不能结算旧的在途动作");
        expectIOException(()->reopened.write(pending.withProgress(0,2,0)),"未确认动作阻止推进");

        feed.put("count",2);
        Snapshot partial=reopened.write(pending.confirmed(feed).withProgress(0,2,0));
        Snapshot again=ledger.read();
        check(again.pending==null&&again.remaining==2&&again.debts.equals(Collections.singletonList(mold)),
                "已确认投料只扣实际进度，重开保留其余件数");
        expectIOException(()->ledger.write(partial.withProgress(0,4,0)),"不能重投已确认数量");
        expectIOException(()->ledger.write(partial.withoutDebt(mold)),"背包满或尚未实际取回时不能删债务");

        Map<String,Object> remainder=Collections.singletonMap("action","feed-B");
        Snapshot lastFeed=ledger.write(partial.withPending(remainder));
        expectIOException(()->ledger.write(lastFeed.confirmed(remainder).withProgress(1,0,0)),
                "最后一笔投入还未确认数量时不能直接跳转");
        Snapshot inputDone=ledger.write(lastFeed.confirmed(remainder).withProgress(0,0,0));
        Snapshot collect=ledger.write(inputDone.withProgress(1,0,0));
        Snapshot collected=ledger.write(collect.withCollectionProgress(Collections.singletonList(1L)));
        check(ledger.read().collected.equals(Collections.singletonList(1L))&&ledger.read().debts.size()==1,
                "按收取资源保留已确认部分，开始清理前不丢催化剂");
        expectIOException(()->ledger.write(collected.withCollectionProgress(Collections.singletonList(0L))),
                "不能覆盖已确认收货");
        expectIOException(()->ledger.write(collected.withProgress(2,0,0)),
                "收货数量不足时不能进入归还阶段");
        expectArgument(()->ledger.write(collected.withCollectionProgress(Collections.singletonList(3L))),
                "收货不能超过配置目标");
        expectIOException(()->new CatalystLedger(directory,route(PLAYER,1,7,false),plan,runId).read(),"同一运行编号不能换催化剂槽");
        expectIOException(()->new CatalystLedger(directory,route(PLAYER,2,6,false),plan,runId).read(),"同一运行编号不能换机器");
        expectIOException(()->new CatalystLedger(directory,route(PLAYER,1,6,true),plan,runId).read(),"同一运行编号不能重排节点");
        expectIOException(()->new CatalystLedger(directory,route,plan("different-target","press",3),runId).read(),
                "同一运行编号不能改目标数量");
        check(new CatalystLedger(directory,route(OTHER,1,6,false),plan).read().revision==0,"其他玩家不能读取当前催化剂债务");
        CatalystLedger otherTree=new CatalystLedger(directory,route(PLAYER,1,6,false,"other-press"),plan("other","other-press",2));
        check(!otherTree.file().equals(ledger.file())&&otherTree.read().revision==0,"另一棵树使用独立文件");
        expectArgument(()->otherTree.write(collected),"不同任务不能写入旧快照");
        expectArgument(()->ledger.write(collected.withDebt(new Debt("feed","collect",Endpoint.inventory("world",0,1,64,0,12,8,2),"mold",1))),
                "同一台机器的其他物理槽无归还授权");

        Snapshot finalCollected=ledger.write(collected.withCollectionProgress(Collections.singletonList(2L)));
        Snapshot cleanup=ledger.write(finalCollected.withProgress(2,0,0));
        Map<String,Object> wrongRemove=new LinkedHashMap<>();
        wrongRemove.put("action","remove-other-mold");wrongRemove.put("kind","GT_CATALYST");
        wrongRemove.put("install",false);wrongRemove.put("item",mold.identity);
        wrongRemove.put("count",mold.amount);wrongRemove.put("machineSlot",mold.slot.slot+1);
        wrongRemove.put("station",mold.slot.toData());
        Stack full=new Stack(mold.identity,1,64,64),empty=new Stack(null,0,64,64);
        wrongRemove.put("source",full.toData());wrongRemove.put("target",empty.toData());
        Snapshot otherPending=ledger.write(cleanup.withPending(wrongRemove));
        Map<String,Object> otherReceipt=receipt(wrongRemove,empty,full);
        expectIOException(()->ledger.write(otherPending.confirmedCatalyst(otherReceipt).withoutDebt(mold)),
                "确认另一物理槽不能顺带清除催化剂归还记录");
        Snapshot beforeReturn=ledger.write(otherPending.confirmedCatalyst(otherReceipt));
        Map<String,Object> remove=new LinkedHashMap<>(wrongRemove);
        remove.put("action","remove-mold");remove.put("machineSlot",mold.slot.slot);
        Snapshot removePending=ledger.write(beforeReturn.withPending(remove));
        check(ledger.read().pending!=null&&ledger.read().debts.equals(Collections.singletonList(mold)),
                "关闭程序后只能检查未确认取回，不能自动重发");
        expectArgument(()->removePending.confirmed(remove),"相同请求本身不能证明催化剂已归还");
        expectArgument(()->removePending.confirmedCatalyst(receipt(remove,empty,empty)),
                "玩家背包缺少催化剂的回执不能解锁待归还记录");
        expectArgument(()->removePending.confirmedCatalyst(receipt(remove,full,full)),
                "机器输入槽没扣除的回执不能证明归还");
        CatalystLedger nextRun=new CatalystLedger(directory,route,plan);
        Snapshot fresh=nextRun.write(nextRun.empty().withProgress(0,4,0));
        check(!nextRun.file().equals(ledger.file())&&fresh.debts.isEmpty()&&fresh.pending==null
                &&ledger.read().pending!=null,"旧轮未知取回不影响同树下一轮，也不会清掉旧证据");
        Snapshot done=ledger.write(removePending.confirmedCatalyst(receipt(remove,empty,full)).withoutDebt(mold).withProgress(-1,0,1));
        ledger.write(done.complete());
        expectIOException(()->ledger.write(ledger.read().withProgress(0,4,0)),"已结束账本不能开启另一轮");
        check(new CatalystLedger(directory,route(PLAYER,2,6,false),plan).read().debts.isEmpty(),
                "完整收尾后可更新同树绑定");
        check(otherTree.read().nextNode==-1&&otherTree.read().debts.isEmpty(),
                "原任务完成并归还后允许开始另一棵树");

        byte[] intact=Files.readAllBytes(ledger.file());
        String broken=new String(intact,StandardCharsets.UTF_8).replaceFirst("\"remaining\":0","\"remaining\":2");
        Files.write(ledger.file(),broken.getBytes(StandardCharsets.UTF_8));
        expectIOException(ledger::read,"篡改或损坏记录不能当作空记录");
        Files.write(ledger.file(),"{\"payload\":{},\"payload\":{}}".getBytes(StandardCharsets.UTF_8));
        expectIOException(ledger::read,"重复字段不能读取");
        inputCleanup(directory,route,plan);
        partialInstall(directory,route);
        independentPartialInstall(directory);
        System.out.println("CatalystLedgerTest: "+checks+" checks passed");
    }

    private static void partialInstall(Path directory,SerialRoute route)throws Exception {
        CatalystLedger ledger=new CatalystLedger(directory,route,plan("partial","press",2,2));
        Debt both=ledger.permittedDebts().get(0);
        Debt one=new Debt(both.nodeId,both.collectionNodeId,both.slot,both.identity,1);
        Snapshot recorded=ledger.write(ledger.empty().withDebt(one));
        expectIOException(()->ledger.write(recorded.withDebt(both)),"没有已确认搬运时不能扩增登记数量");
        Stack single=new Stack("mold",1,64,64),pair=new Stack("mold",2,64,64),empty=new Stack(null,0,64,64);
        Map<String,Object> install=new LinkedHashMap<>();
        install.put("kind","GT_CATALYST");install.put("install",true);install.put("count",1);
        install.put("item","mold");install.put("source",single.toData());install.put("target",single.toData());
        install.put("machineSlot",both.slot.slot);
        install.put("station",both.slot.inventorySlot(both.slot.inventorySlots,both.slot.slot,3).toData());
        Snapshot wrongSide=ledger.write(recorded.withPending(install));
        expectIOException(()->ledger.write(wrongSide.confirmedCatalyst(receipt(install,empty,pair)).withDebt(both)),
                "不同访问面不能扩大原槽债务");
        check(ledger.read().pending!=null&&ledger.read().debts.equals(Collections.singletonList(one)),
                "错误回执保留原来一件债务和写前请求");
    }

    private static void independentPartialInstall(Path directory)throws Exception {
        SerialRoute route=independentCatalystRoute();
        CatalystLedger ledger=new CatalystLedger(directory,route,plan("independent-partial","press",2,2));
        Debt permit=ledger.permittedDebts().get(0);
        Debt one=new Debt(permit.nodeId,permit.collectionNodeId,permit.slot,permit.identity,1);
        Snapshot recorded=ledger.write(ledger.empty().withDebt(one));
        Stack single=new Stack("mold",1,64,64),pair=new Stack("mold",2,64,64),empty=new Stack(null,0,64,64);
        Map<String,Object> install=new LinkedHashMap<String,Object>();
        install.put("kind","GT_CATALYST");install.put("install",true);install.put("count",1);
        install.put("item",permit.identity);install.put("source",single.toData());install.put("target",single.toData());
        install.put("machineSlot",permit.slot.slot);install.put("station",permit.slot.toData());
        install.put("catalystNodeId",permit.nodeId);install.put("catalystCollectionId",permit.collectionNodeId);
        Snapshot pending=ledger.write(recorded.withPending(install));
        Snapshot expanded=ledger.write(pending.confirmedCatalyst(receipt(install,empty,pair)).withDebt(permit));
        check(expanded.pending==null&&expanded.debts.equals(Collections.singletonList(permit)),
                "独立节点绑定的一件催化剂经核对补量后提交完整债务");
    }

    private static SerialRoute independentCatalystRoute() {
        Endpoint feed=Endpoint.inventory("world",0,3,64,0,12,5,2);
        Endpoint output=Endpoint.inventory("world",0,3,64,0,12,9,2);
        Endpoint mold=Endpoint.inventory("world",0,3,64,0,12,6,2);
        SerialRoute.Node setup=new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
        SerialRoute.Node input=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"metal",4,feed,null);
        SerialRoute.Node collect=new SerialRoute.Node("collect",SerialRoute.Kind.ITEM_OUTPUT,"part",2,output,null);
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<String,SerialRecipeConfiguration.Capacity>();
        capacities.put(SerialRecipeConfiguration.itemKey(feed,"metal"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(output,"part"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"press",
                Arrays.asList("setup","feed","collect"),capacities);
        return new SerialRoute("world",PLAYER,0,Arrays.asList(setup,input,collect))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)))
                .withCatalystBindings(Collections.singletonList(CatalystRouteBindings.Binding.forSlots(0,"press",
                        Collections.singletonMap("mold",mold),setup.id)));
    }

    private static void inputCleanup(Path directory,SerialRoute route,ExecutionPlan plan)throws Exception {
        CatalystLedger ledger=new CatalystLedger(directory,route,plan);
        Debt mold=ledger.permittedDebts().get(0);
        Stack empty=new Stack(null,0,64,64),scrap=new Stack("scrap",2,64,64),molds=new Stack("mold",2,64,64);
        Snapshot setup=ledger.write(ledger.empty().withProgress(0,4,0));
        Map<String,Object> cleanup=new LinkedHashMap<>();
        cleanup.put("action","cleanup-input");cleanup.put("kind","GT_INPUT_CLEANUP");cleanup.put("install",false);
        cleanup.put("count",2);cleanup.put("machineSlot",mold.slot.slot);
        cleanup.put("station",mold.slot.inventorySlot(mold.slot.inventorySlots,mold.slot.slot,3).toData());
        cleanup.put("item",scrap.item);cleanup.put("source",scrap.toData());cleanup.put("target",empty.toData());
        cleanup.put("windowId",7);
        Snapshot unused=ledger.write(setup.withPending(cleanup));
        expectArgument(()->ledger.read().cancelUnsentWindow(cleanup),"从磁盘读到的在途请求禁止推定未派发");
        Map<String,Object> forged=new LinkedHashMap<>(cleanup);forged.put("action","wrong");
        expectArgument(()->unused.cancelUnsentWindow(forged),"另一笔请求不得撤销");
        Snapshot cancelled=unused.cancelUnsentWindow(cleanup);
        expectArgument(()->unused.claimNativeDispatch(cleanup),"撤销后旧窗口不得点击");
        expectArgument(()->unused.cancelUnsentWindow(cleanup),"同一未派发许可不得二次撤销");
        check(ledger.read().pending!=null,"撤销提交前仍保留原请求");
        Snapshot safe=ledger.write(cancelled);
        check(safe.pending==null&&safe.remaining==setup.remaining&&safe.nextNode==setup.nextNode&&safe.debts.equals(setup.debts),
                "撤销只清未派发请求，不得计算进度");
        cleanup.put("action","cleanup-input-reselected");
        Snapshot firstWindow=ledger.write(safe.withPending(cleanup));
        Map<String,Object> renewed=new LinkedHashMap<>(cleanup);
        renewed.put("windowId",8);
        expectArgument(()->ledger.read().rebindUnsentWindow(renewed),"落盘回读窗口无未派发许可");
        Map<String,Object> changed=new LinkedHashMap<>(renewed);
        changed.put("count",1);
        expectArgument(()->firstWindow.rebindUnsentWindow(changed),"只换窗口 ID，不能改变数量");
        Snapshot beforeScrap=ledger.write(firstWindow.rebindUnsentWindow(renewed));
        expectArgument(()->firstWindow.rebindUnsentWindow(renewed),"已放弃的旧窗口不能重开第二次");
        expectArgument(()->beforeScrap.confirmedCatalyst(receipt(cleanup,empty,scrap)),"旧窗回执不能结算新窗口");
        beforeScrap.claimNativeDispatch(renewed);
        expectArgument(()->beforeScrap.cancelUnsentWindow(renewed),"派发后即使尚未读到回执也禁止撤销");
        expectArgument(()->beforeScrap.rebindUnsentWindow(renewed),"已派发或结果未知的窗口不能重开");
        expectArgument(()->beforeScrap.claimNativeDispatch(renewed),"同一授权只能派发一次");
        cleanup.put("windowId",8);
        expectArgument(()->beforeScrap.confirmed(cleanup),"原生清理必须确认两端实物，不能仅匹配原请求");
        Snapshot afterScrap=ledger.write(beforeScrap.confirmedCatalyst(receipt(cleanup,empty,scrap)));
        check(afterScrap.remaining==4&&afterScrap.debts.isEmpty(),"可清理未经催化剂配方登记的旧料，且不改投料剩余量");

        Snapshot recorded=ledger.write(afterScrap.withDebt(mold));
        cleanup.put("action","cleanup-prior-catalyst");cleanup.put("item",mold.identity);cleanup.put("source",molds.toData());
        Snapshot cancelledMold=ledger.write(recorded.withPending(cleanup)).cancelUnsentWindow(cleanup);
        expectIOException(()->ledger.write(cancelledMold.withoutDebt(mold)),"不能通过撤销清掉实际归还义务");
        Snapshot retry=ledger.write(cancelledMold);
        check(retry.debts.equals(recorded.debts)&&retry.pending==null,"撤销后保留模具原槽归还记录");
        cleanup.put("action","cleanup-prior-catalyst-next");
        Snapshot beforeMold=ledger.write(retry.withPending(cleanup));
        expectArgument(()->beforeMold.confirmedCatalyst(receipt(cleanup,empty,scrap)),"不同物品的回执不能结算本轮催化剂");
        Snapshot afterMold=ledger.write(beforeMold.confirmedCatalyst(receipt(cleanup,empty,molds)).withoutDebt(mold));
        check(afterMold.remaining==4&&afterMold.debts.isEmpty()&&afterMold.pending==null,
                "真实原槽完整取回时解除上组催化剂义务，兼容相同物理槽不同访问面");
    }
    private static Map<String,Object> receipt(Map<String,Object> request,Stack sourceAfter,Stack targetAfter){
        Map<String,Object> receipt=new LinkedHashMap<>();
        receipt.put("request",request);receipt.put("sourceAfter",sourceAfter.toData());receipt.put("targetAfter",targetAfter.toData());
        return receipt;
    }

    private static ExecutionPlan plan(String snapshot,String recipe,long amount){
        return plan(snapshot,recipe,amount,1);
    }

    private static ExecutionPlan plan(String snapshot,String recipe,long amount,long catalysts){
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,recipe,"part",amount,1,Collections.singletonMap("metal",2L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap("mold",catalysts));
        return ExecutionPlan.compile(snapshot,Collections.singletonList(node),Collections.singletonList(0));
    }

    private static ExecutionPlan planWithCatalystAlternatives(){
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"press","part",2,1,Collections.singletonMap("metal",2L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap("mold",1L),1L,false,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonList("part"),Collections.singletonMap("mold",Arrays.asList("mold","variant")));
        return ExecutionPlan.compile("candidate-catalyst",Collections.singletonList(node),Collections.singletonList(0));
    }

    private static SerialRoute route(String player,int x,int catalystSlot,boolean reorder){return route(player,x,catalystSlot,reorder,"press");}

    private static SerialRoute route(String player,int x,int catalystSlot,boolean reorder,String recipe){
        Endpoint feed=Endpoint.inventory("world",0,x,64,0,12,5,2);
        Endpoint out=Endpoint.inventory("world",0,x,64,0,12,9,2);
        Endpoint mold=Endpoint.inventory("world",0,x,64,0,12,catalystSlot,2);
        SerialRoute.Node input=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"metal",4,feed,null);
        SerialRoute.CollectionOutput group=new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"part",2)),Collections.singletonList(out),Collections.emptyList());
        SerialRoute.Node collect=SerialRoute.Node.collection("collect",group);
        SerialRoute.Node other=new SerialRoute.Node("other",SerialRoute.Kind.ITEM_OUTPUT,"other",1,out,null);
        return new SerialRoute("world",player,0,reorder?Arrays.asList(other,input,collect):Arrays.asList(input,collect))
                .withCatalystBindings(Collections.singletonList(new CatalystRouteBindings.Binding(0,recipe,
                        Collections.singletonMap("mold",mold),Collections.singletonList("feed"),"collect")));
    }

    private interface Action { void run() throws Exception; }

    private static void expectIOException(Action action,String note)throws Exception {
        try{action.run();throw new AssertionError(note);}
        catch(IOException expected){checks++;}
    }

    private static void expectArgument(Action action,String note)throws Exception {
        try{action.run();throw new AssertionError(note);}
        catch(IllegalArgumentException expected){checks++;}
    }

    private static void check(boolean result,String note){
        if(!result){throw new AssertionError(note);}
        checks++;
    }
}
