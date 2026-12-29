package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.task.CatalystLedger.Snapshot;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 批次数量、分组跳步和未知请求必须在同一份检查点中核对。 */
public final class SerialRecipeLedgerTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final Endpoint INPUT=Endpoint.inventory("world",0,1,4,0,8,2,1),OUTPUT=INPUT.inventorySlot(8,3,1);
    private static int checks;
    public static void main(String[] args)throws Exception {
        ExecutionPlan.Node a=new ExecutionPlan.Node(0,"A","product",33,1,amounts("iron",2L),Collections.emptyMap(),Collections.emptyMap(),
                Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,amounts("mold",1L));
        ExecutionPlan.Node b=new ExecutionPlan.Node(1,"B","other",3,1,amounts("raw",1L),Collections.emptyMap(),Collections.emptyMap(),
                Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,
                Collections.singletonMap("raw",Arrays.asList("raw","alternate-raw")),
                Collections.singletonMap("raw",amounts("alternate-raw",2)));
        ExecutionPlan plan=ExecutionPlan.compile("ledger",Arrays.asList(a,b),Arrays.asList(0,1));
        SerialRoute.Node setup=new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
        SerialRoute.Node input=new SerialRoute.Node("inA",SerialRoute.Kind.ITEM_INPUT,"iron",2,INPUT,null);
        SerialRoute.Node other=new SerialRoute.Node("inB",SerialRoute.Kind.ITEM_INPUT,"raw",1,INPUT,null);
        SerialRoute.Node collection=SerialRoute.Node.collection("outA",new SerialRoute.CollectionOutput(Collections.singletonList(new SerialRoute.Resource(false,"product",1)),Collections.singletonList(OUTPUT),Collections.emptyList()));
        SerialRoute.Node otherOutput=new SerialRoute.Node("outB",SerialRoute.Kind.ITEM_OUTPUT,"other",1,OUTPUT,null);
        Map<String,Endpoint> molds=new LinkedHashMap<>();molds.put("mold",INPUT.inventorySlot(8,5,1));
        CatalystRouteBindings.Binding binding=new CatalystRouteBindings.Binding(0,"A",molds,Collections.singletonList("inA"),"outA","setup");
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(INPUT,"iron"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(OUTPUT,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group first=new SerialRecipeConfiguration.Group(0,"A",Arrays.asList("setup","inA","outA"),capacities);
        Map<String,SerialRecipeConfiguration.Capacity> otherCaps=new LinkedHashMap<>();
        otherCaps.put(SerialRecipeConfiguration.itemKey(INPUT,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        otherCaps.put(SerialRecipeConfiguration.alternativeItemKey(INPUT,"raw","alternate-raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        otherCaps.put(SerialRecipeConfiguration.itemKey(OUTPUT,"other"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group second=new SerialRecipeConfiguration.Group(1,"B",Arrays.asList("inB","outB"),otherCaps);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(setup,input,other,collection,otherOutput)).withCatalystBindings(Collections.singletonList(binding))
                .withRecipes(new SerialRecipeConfiguration(Arrays.asList(first,second)));
        check(SerialRecipeConfiguration.catalystStages(plan,route).size()==3,"组间交错不破坏A组连续投收范围");
        Path folder=Files.createTempDirectory(Paths.get("build"),"recipe-ledger-");
        SerialRouteStore.write(folder,plan,route);
        check(SerialRouteStore.read(folder,plan,"world",PLAYER,0).recipes.groups.size()==2,"交错存储按组分别核验催化剂并恢复");
        UUID run=UUID.randomUUID();CatalystLedger ledger=new CatalystLedger(folder,route,plan,run);
        List<String> ids=Arrays.asList("setup","inA","outA");
        Snapshot initial=ledger.read();
        reject(()->ledger.write(initial.withProgress(0,0,0)),"执行进度必须携带批次证据");
        reject(()->ledger.write(initial.withBatch(0,33,ids).withProgress(0,0,0)),"超容量批次拒绝");
        reject(()->ledger.write(initial.withBatch(0,32,Arrays.asList("setup","inA","inB","outA")).withProgress(0,0,0)),"批次不能偷带其它组步骤");
        Snapshot prepared=ledger.write(initial.withBatch(0,32,ids).withProgress(0,0,0).withDebt(ledger.permittedDebts().get(0)));
        check(prepared.batchRuns==32&&prepared.batchRecipeNodeId==0,"冻结完整批次数与对应步骤");
        reject(()->ledger.write(prepared.withProgress(2,1,0)),"不能跳到另一配方");
        reject(()->ledger.write(prepared.withProgress(1,2,0)),"下一投入必须从批次64件开始，不能从原每份2开始");
        Snapshot feed=ledger.write(prepared.withProgress(1,64,0));
        Map<String,Object> request=TaskConfiguration.data("kind","item-feed","count",2,"item","iron");
        Snapshot pending=ledger.write(feed.withPending(request));
        check(new CatalystLedger(folder,route,plan,run).read().batchNodeIds.equals(ids),"复读仍保同一batch与未知请求");
        reject(()->ledger.write(pending.withProgress(1,62,0)),"未知动作不能推进剩余量");
        reject(()->ledger.write(pending.withProgress(-1,0,0)),"未知动作不能清批次");
        Snapshot partial=ledger.write(pending.confirmed(request).withProgress(1,62,0));
        check(partial.pending==null&&partial.remaining==62&&partial.batchRuns==32,"同请求确认后保留精确批次余量");
        reject(()->ledger.write(partial.withProgress(3,0,0)),"投料未完不能跨组存储位置前进收货");
        Snapshot fed=ledger.write(partial.withProgress(1,0,0));
        Snapshot collect=ledger.write(fed.withProgress(3,0,0));
        check(collect.nextNode==3,"可越过全局位置2的另一组步骤，进入本批下一个步骤");
        Endpoint backpack=Endpoint.player("world",0,PLAYER,"minecraft-backpack",1,0);
        TransferIntent thirtyOne=new TransferIntent("task","ledger",1,"first-output",0,"episode",1,
                TaskSession.Kind.COLLECT,"product",31,OUTPUT,backpack,32,0,64,64,0,0);
        Snapshot firstOutput=ledger.write(collect.withPending(thirtyOne.toData()));
        Snapshot almost=ledger.write(firstOutput.confirmed(thirtyOne.toData()).withCollectionProgress(Collections.singletonList(31L)));
        reject(()->ledger.write(almost.withProgress(5,0,0)),"未收齐32不可结束本批");
        reject(()->ledger.write(almost.withCollectionProgress(Collections.singletonList(33L))),"不能超过冻结批量收货");
        TransferIntent finalOne=new TransferIntent("task","ledger",1,"last-output",0,"episode",2,
                TaskSession.Kind.COLLECT,"product",1,OUTPUT,backpack,1,31,64,64,0,0);
        Snapshot finalOutput=ledger.write(almost.withPending(finalOne.toData()));
        Snapshot collected=ledger.write(finalOutput.confirmed(finalOne.toData()).withCollectionProgress(Collections.singletonList(32L)));
        Snapshot round=ledger.write(collected.withProgress(5,0,0));
        Snapshot goal=ledger.write(round.withProgress(-1,0,1));
        check(goal.batch==null&&goal.rounds==1&&goal.debts.size()==1,"整批完成清batch证据，保催化剂归还义务");
        Snapshot last=ledger.write(goal.withBatch(0,1,ids).withProgress(0,0,1));
        check(last.batchRuns==1,"末批独立冻结1份，可重新从本组开始");
        Map<String,SerialRecipeConfiguration.Capacity> changed=new LinkedHashMap<>(capacities);
        changed.put(SerialRecipeConfiguration.itemKey(INPUT,"iron"),SerialRecipeConfiguration.Capacity.item(16,16));
        SerialRoute rebound=route.withRecipes(new SerialRecipeConfiguration(Arrays.asList(first.withCapacities(changed),second)));
        reject(()->new CatalystLedger(folder,rebound,plan,run).read(),"容量配置改变不能解释同一轮旧batch");
        alternateCheckpoint(folder,route,plan);
        chanceCheckpoint(folder);
        solidifierCheckpoint(folder);
        candidateOutputCheckpoint(folder);
        System.out.println("SerialRecipeLedgerTest: "+checks+" checks passed");
    }

    private static void candidateOutputCheckpoint(Path folder)throws Exception {
        String first="candidate-a",second="candidate-b";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"candidate-output-ledger",first,2,2,Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.emptyMap(),2,false,Collections.emptyMap(),Collections.emptyMap(),Arrays.asList(first,second));
        ExecutionPlan plan=ExecutionPlan.compile("candidate-ledger",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node output=new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,first,2,OUTPUT,null);
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(OUTPUT,first),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(OUTPUT,second),SerialRecipeConfiguration.Capacity.item(64,64));
        Map<String,Long> outputs=new LinkedHashMap<>();outputs.put(first,2L);outputs.put(second,2L);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,Collections.singletonList("out"),
                capacities,outputs,Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(output))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        UUID runId=UUID.randomUUID();CatalystLedger ledger=new CatalystLedger(folder,route,plan,runId);
        Snapshot start=ledger.write(ledger.read().withBatch(0,1,Collections.singletonList("out")).withProgress(0,0,0));
        Endpoint backpack=Endpoint.player("world",0,PLAYER,"minecraft-backpack",1,0);
        TransferIntent collectA=new TransferIntent("task","candidate-ledger",1,"collect-a",0,"episode",1,
                TaskSession.Kind.COLLECT,first,1,OUTPUT,backpack,2,0,64,64,0,0);
        Snapshot pending=ledger.write(start.withPending(collectA.toData()));
        Snapshot pendingAfterRestart=new CatalystLedger(folder,route,plan,runId).read();
        check(CatalystLedger.sameRequest(pendingAfterRestart.pending,collectA.toData()),
                "restart retains unresolved candidate write-ahead request");
        reject(()->pendingAfterRestart.withPending(collectA.toData()),
                "unknown candidate request blocks a second action after restart");
        reject(()->ledger.write(pending.confirmed(collectA.toData()).withCollectionProgress(Collections.singletonList(1L))),
                "candidate progress must identify which exact output was received");
        reject(()->pending.confirmed(new TransferIntent("task","candidate-ledger",1,"foreign",0,"episode",2,
                TaskSession.Kind.COLLECT,"candidate-c",1,OUTPUT,backpack,1,0,64,64,0,0).toData()),
                "foreign candidate cannot settle the written request");
        Snapshot firstConfirmed=ledger.write(pending.confirmed(collectA.toData()).withCollectionProgress(Arrays.asList(1L,0L)));
        Snapshot reopened=new CatalystLedger(folder,route,plan,runId).read();
        check(reopened.collected.equals(Arrays.asList(1L,0L)),"recovery preserves first actual candidate identity and count");
        Endpoint secondBackpack=Endpoint.player("world",0,PLAYER,"minecraft-backpack",1,1);
        TransferIntent collectB=new TransferIntent("task","candidate-ledger",1,"collect-b",0,"episode",3,
                TaskSession.Kind.COLLECT,second,1,OUTPUT,secondBackpack,2,0,64,64,0,0);
        Snapshot secondPending=ledger.write(firstConfirmed.withPending(collectB.toData()));
        Snapshot confirmed=ledger.write(secondPending.confirmed(collectB.toData()).withCollectionProgress(Arrays.asList(1L,1L)));
        check(new CatalystLedger(folder,route,plan,runId).read().collected.equals(Arrays.asList(1L,1L)),
                "different candidate identities combine toward the same frozen target");
        Snapshot done=ledger.write(confirmed.withProgress(1,0,0));
        check(done.nextNode==1,"either verified candidate fills the shared output target");
    }

    private static void alternateCheckpoint(Path folder,SerialRoute route,ExecutionPlan plan)throws Exception {
        UUID runId=UUID.randomUUID();
        CatalystLedger ledger=new CatalystLedger(folder,route,plan,runId);
        List<String> ids=Arrays.asList("inB","outB");
        Snapshot fresh=ledger.read();
        Map<String,Map<String,Long>> actual=Collections.singletonMap("raw",amounts("alternate-raw",6));
        SerialRecipePlan.Batch batch=SerialRecipePlan.batch(plan,route,1,3,0,actual);
        Snapshot prepared=fresh.withBatch(1,batch.runs,ids,0,batch.machineItemUse);
        reject(()->ledger.write(prepared.withProgress(2,3,0)),"替代批次不能使用原料的三件起始量");
        reject(()->ledger.write(fresh.withBatch(1,3,ids,0,Collections.singletonMap("raw",amounts("alternate-raw",5)))
                .withProgress(2,5,0)),"冻结证据拒绝配不成完整份数的替代投入");
        Snapshot feeding=ledger.write(prepared.withProgress(2,6,0));
        Endpoint backpack=Endpoint.player("world",0,PLAYER,"minecraft-backpack",1,0);
        TransferIntent action=new TransferIntent("task","ledger",1,"alternative",0,"episode",1,TaskSession.Kind.FEED,"alternate-raw",2,
                backpack,INPUT,6,0,64,64,0,0);
        ledger.write(feeding.withPending(action.toData()));
        CatalystLedger reopened=new CatalystLedger(folder,route,plan,runId);
        Snapshot reloaded=reopened.read();
        check(reloaded.batch.machineItemUse.equals(actual)&&reloaded.remaining==6&&reloaded.nextNode==2
                &&CatalystLedger.sameRequest(reloaded.pending,action.toData()),"复读保留催化剂路线另一批的替代身份、数量和同一未知请求");
        Snapshot partial=reopened.write(reloaded.confirmed(action.toData()).withProgress(2,4,0));
        check(partial.remaining==4&&partial.batch.machineItemUse.equals(actual),"确认实际两件投料后仍冻结整批替代料证据");
        reject(()->reopened.write(partial.withProgress(4,0,0)),"替代批次仍有待投四件时不能跳到收货");
    }

    private static void solidifierCheckpoint(Path folder)throws Exception {
        String glass="12:molten.glass:null",tube="gregtech:gt.metaitem.03@32012",mold="gregtech:gt.metaitem.01@32307";
        GenericFluidPort.Address port=new GenericFluidPort.Address("world",0,1,4,0,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(26,"gt.recipe.fluidsolidifier",tube,2,1,Collections.emptyMap(),
                Collections.emptyMap(),amounts(glass,144),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,amounts(mold,1));
        ExecutionPlan plan=ExecutionPlan.compile("solidifier",Collections.singletonList(recipe),Collections.singletonList(26));
        List<String> ids=Arrays.asList("mold","glass","tube");
        SerialRoute.Node setup=new SerialRoute.Node(ids.get(0),SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
        SerialRoute.Node input=new SerialRoute.Node(ids.get(1),SerialRoute.Kind.FLUID_INPUT,glass,144,null,port);
        SerialRoute.Node output=new SerialRoute.Node(ids.get(2),SerialRoute.Kind.ITEM_OUTPUT,tube,1,OUTPUT,null);
        Endpoint moldSlot=INPUT.inventorySlot(8,5,1);
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.fluidKey(port,glass),SerialRecipeConfiguration.Capacity.fluid(1000));
        caps.put(SerialRecipeConfiguration.itemKey(OUTPUT,tube),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(26,recipe.recipeKey,ids,caps);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(setup,input,output))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)))
                .withCatalystBindings(Collections.singletonList(new CatalystRouteBindings.Binding(26,recipe.recipeKey,
                        Collections.singletonMap(mold,moldSlot),Collections.singletonList(input.id),output.id,setup.id)));
        UUID runId=UUID.randomUUID();
        CatalystLedger ledger=new CatalystLedger(folder,route,plan,runId);
        Snapshot prepared=ledger.write(ledger.read().withBatch(26,2,ids).withProgress(0,0,0).withDebt(ledger.permittedDebts().get(0)));
        Snapshot feeding=ledger.write(prepared.withProgress(1,288,0));
        Snapshot fed=ledger.write(feeding.withProgress(1,0,0));
        Snapshot collecting=ledger.write(fed.withProgress(2,0,0));
        mixedOutputCheckpoint(folder,route,plan,ids,tube);
        reject(()->ledger.write(collecting.withProgress(3,0,0)),"玻璃管独立输出尚未收取时禁止跳步");
        Endpoint backpack=Endpoint.player("world",0,PLAYER,"minecraft-backpack",1,0);
        TransferIntent first=new TransferIntent("task","solidifier",1,"first",2,"episode",1,TaskSession.Kind.COLLECT,tube,1,
                OUTPUT,backpack,2,0,64,64,0,0);
        Snapshot pending=ledger.write(collecting.withPending(first.toData()));
        reject(()->ledger.write(pending.confirmed(first.toData()).withCollectionProgress(Collections.singletonList(2L))),
                "首笔独立收货仅一根，不得虚报两根");
        Snapshot partial=ledger.write(pending.confirmed(first.toData()).withCollectionProgress(Collections.singletonList(1L)));
        Snapshot reloaded=new CatalystLedger(folder,route,plan,runId).read();
        check(reloaded.collected.equals(Collections.singletonList(1L))&&reloaded.debts.size()==1,"首笔收货和原模具归还义务一并持久化");
        reject(()->ledger.write(partial.withProgress(3,0,0)),"只收到一根时保留模具义务并阻止结束批次");
        TransferIntent second=new TransferIntent("task","solidifier",1,"second",2,"episode",2,TaskSession.Kind.COLLECT,tube,1,
                OUTPUT,backpack,1,1,64,64,0,0);
        Snapshot secondPending=ledger.write(partial.withPending(second.toData()));
        Snapshot all=ledger.write(secondPending.confirmed(second.toData()).withCollectionProgress(Collections.singletonList(2L)));
        check(ledger.write(all.withProgress(3,0,0)).nextNode==3,"收到两根且回执都确认后才能结束本批");
    }
    private static void mixedOutputCheckpoint(Path folder,SerialRoute route,ExecutionPlan plan,List<String> ids,String tube)throws Exception {
        UUID run=UUID.randomUUID();
        CatalystLedger ledger=new CatalystLedger(folder,route,plan,run);
        Snapshot setup=ledger.write(ledger.read().withBatch(26,2,ids).withProgress(0,0,0).withDebt(ledger.permittedDebts().get(0)));
        Snapshot feeding=ledger.write(setup.withProgress(1,288,0));
        Snapshot fed=ledger.write(feeding.withProgress(1,0,0));
        Snapshot collecting=ledger.write(fed.withProgress(2,0,0));
        Endpoint bag=Endpoint.player("world",0,PLAYER,"player-main",1,35);
        TransferIntent move=new TransferIntent("task","solidifier",1,"mixed",2,"episode",1,TaskSession.Kind.COLLECT,
                tube,4,OUTPUT.inventorySlot(8,3,0),bag,7,0,64,64,0,0);
        Snapshot pending=ledger.write(collecting.withPending(move.toData()));
        Snapshot confirmed=pending.confirmed(move.toData());
        // 实搬四件，盘点时两件已计入，只有两件是本批新增量。
        reject(()->ledger.write(confirmed.withCollectionProgress(Collections.singletonList(2L))),"没有抵扣证据不得少记实收量");
        reject(()->ledger.write(confirmed.withOutputReceipt(0,1,3,1)),"不能把四件请求改为三件");
        reject(()->ledger.write(confirmed.withOutputReceipt(0,1,4,5)),"抵扣不能超过实搬量");
        reject(()->ledger.write(confirmed.withOutputReceipt(0,1,4,-1)),"抵扣不能为负");
        reject(()->ledger.write(confirmed.withOutputReceipt(0,1,4,2).withOutputReceipt(0,1,4,2)),"同笔不能重复抵扣");
        Snapshot done=ledger.write(confirmed.withOutputReceipt(0,1,4,2));
        check(done.pending==null&&new CatalystLedger(folder,route,plan,run).read().collected.equals(Collections.singletonList(2L)),
                "混收后只持久化净增量，实际四件回执结算一次");
        reject(()->ledger.write(confirmed.withOutputReceipt(0,1,4,2)),"结算后不能重放原请求");
        TransferIntent old=new TransferIntent("task","solidifier",1,"all-old",2,"episode",2,TaskSession.Kind.COLLECT,
                tube,3,OUTPUT,bag,3,4,64,64,0,0);
        Snapshot oldPending=ledger.write(done.withPending(old.toData()));
        Snapshot settled=ledger.write(oldPending.confirmed(old.toData()).withOutputReceipt(0,1,3,3));
        check(settled.pending==null&&settled.collected.equals(done.collected),"全部已盘点仍须确认搬运且不增加进度");
        TransferIntent wrong=new TransferIntent("task","solidifier",1,"wrong-slot",2,"episode",3,TaskSession.Kind.COLLECT,
                tube,3,INPUT,bag,3,7,64,64,0,0);
        Snapshot wrongPending=ledger.write(settled.withPending(wrong.toData()));
        reject(()->ledger.write(wrongPending.confirmed(wrong.toData()).withOutputReceipt(0,1,3,3)),"净增零仍拒绝未授权的槽位");
        check(CatalystLedger.sameRequest(ledger.read().pending,wrong.toData()),"拒绝错槽后仍保留原待核请求");
    }
    private static void chanceCheckpoint(Path folder)throws Exception {
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"chance","dust",7,6,amounts("wood",1),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),7,true);
        ExecutionPlan plan=ExecutionPlan.compile("chance-guard",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node feed=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"wood",1,INPUT,null);
        SerialRoute.Node collection=new SerialRoute.Node("collect",SerialRoute.Kind.ITEM_OUTPUT,"dust",6,OUTPUT,null);
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(INPUT,"wood"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(OUTPUT,"dust"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(feed,collection)).withRecipes(new SerialRecipeConfiguration(
                Collections.singletonList(new SerialRecipeConfiguration.Group(0,"chance",Arrays.asList("feed","collect"),capacities))));
        for(boolean observedBonus:new boolean[]{false,true}){
            UUID runId=UUID.randomUUID();
            CatalystLedger ledger=new CatalystLedger(folder,route,plan,runId);
            Snapshot fresh=ledger.read();List<String> ids=Arrays.asList("feed","collect");
            reject(()->ledger.write(fresh.withBatch(0,1,ids).withProgress(0,1,0)),"保底批次不能丢失收货上限");
            Snapshot feeding=ledger.write(fresh.withBatch(0,1,ids,7).withProgress(0,1,0));
            Snapshot processing=ledger.write(feeding.withProgress(0,0,0));
            Snapshot collecting=ledger.write(processing.withProgress(1,0,0));
            reject(()->ledger.write(collecting.withCollectionProgress(Collections.singletonList(6L))),"禁止无回执虚报保底产物");
            reject(()->ledger.write(collecting.withProgress(2,0,0)),"未收保底禁止结束批次");
            Endpoint backpack=Endpoint.player("world",0,PLAYER,"minecraft-backpack",1,0);
            TransferIntent six=new TransferIntent("task","chance-guard",1,"six",0,"episode",1,TaskSession.Kind.COLLECT,"dust",6,
                    OUTPUT,backpack,7,0,64,64,0,0);
            Snapshot pending=ledger.write(collecting.withPending(six.toData()));
            Snapshot durable=new CatalystLedger(folder,route,plan,runId).read();
            check(durable.batch.chanceCollectLimit==7&&CatalystLedger.sameRequest(durable.pending,six.toData()),
                    "重新读回保留冻结的可收上限和未知请求");
            reject(()->ledger.write(pending.confirmed(six.toData()).withCollectionProgress(Collections.singletonList(7L))),
                    "六件原请求不能虚报第七件");
            Snapshot minimum=ledger.write(pending.confirmed(six.toData()).withCollectionProgress(Collections.singletonList(6L)));
            Snapshot collected=minimum;
            if(observedBonus){
                TransferIntent bonus=new TransferIntent("task","chance-guard",1,"bonus",0,"episode",2,TaskSession.Kind.COLLECT,"dust",1,
                        OUTPUT,backpack,1,6,64,64,0,0);
                Snapshot bonusPending=ledger.write(minimum.withPending(bonus.toData()));
                reject(()->ledger.write(bonusPending.withProgress(2,0,0)),"加成收货未知时禁止推进");
                collected=ledger.write(bonusPending.confirmed(bonus.toData()).withCollectionProgress(Collections.singletonList(7L)));
            }
            check(ledger.write(collected.withProgress(2,0,0)).nextNode==2,"达到保底即可结束，不等待没有实际收到的随机加成");
        }
    }
    private static Map<String,Long> amounts(String identity,long amount){Map<String,Long> values=new LinkedHashMap<>();values.put(identity,amount);return values;}
    private interface Action {void run()throws Exception;}
    private static void reject(Action action,String message)throws Exception {try{action.run();}catch(IOException|IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError(message);}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
