package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.task.CatalystLedger.Snapshot;
import org.betterautosteve.task.SerialRecipeConfiguration.Candidate;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRecipeConfiguration.SlotCandidates;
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

/** 另一台机器使用催化剂时，合金炉仍须按真实槽位冻结并确认本批用料。 */
public final class SerialSlotCatalystLedgerTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String INGOT="23:gregtech:gt.metaitem.01:11054:null";
    private static final String BASE="33:ProjRed|Core:projectred.core.part:56:null";
    private static final String OTHER="23:gregtech:gt.metaitem.01:2812:null";
    private static final String OUTPUT="23:gregtech:gt.metaitem.01:11309:null";
    private static final Endpoint FIRST=Endpoint.inventory("world",0,12,64,20,9,5,3);
    private static final Endpoint SECOND=FIRST.inventorySlot(9,6,3),OUT=FIRST.inventorySlot(9,7,3);
    private static final Endpoint BAG=Endpoint.player("world",0,PLAYER,NearbyInventoryAdapter.BACKPACK,1,0);
    private static final List<String> IDS=Arrays.asList("first","second","out");
    private static int checks;

    public final ExecutionPlan plan;
    public final SerialRoute route;
    public final Map<String,String> selected;
    public SerialSlotCatalystLedgerTest(int firstSide){
        Endpoint first=FIRST.inventorySlot(9,5,firstSide);
        Map<String,Long> inputs=new LinkedHashMap<>();inputs.put(INGOT,1L);inputs.put(BASE,4L);
        ExecutionPlan.Node alloy=new ExecutionPlan.Node(20,"gt.recipe.alloysmelter",OUTPUT,2,1,inputs,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.emptyMap(),1,false,Collections.singletonMap(BASE,Arrays.asList(BASE,OTHER)),
                Collections.singletonMap(BASE,Collections.singletonMap(OTHER,4L)));
        ExecutionPlan.Node molded=new ExecutionPlan.Node(19,"molded","product",1,1,Collections.singletonMap(OUTPUT,2L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(20),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap("mold",1L));
        plan=ExecutionPlan.compile("alloy",Arrays.asList(molded,alloy),Collections.singletonList(19));
        Endpoint press=Endpoint.inventory("world",0,14,64,20,9,5,3),result=press.inventorySlot(9,7,3);
        List<SerialRoute.Node> nodes=Arrays.asList(
                new SerialRoute.Node("first",SerialRoute.Kind.ITEM_INPUT,INGOT,1,first,null),
                new SerialRoute.Node("second",SerialRoute.Kind.ITEM_INPUT,BASE,4,SECOND,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,OUTPUT,1,OUT,null),
                new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null),
                new SerialRoute.Node("press",SerialRoute.Kind.ITEM_INPUT,OUTPUT,2,press,null),
                new SerialRoute.Node("result",SerialRoute.Kind.ITEM_OUTPUT,"product",1,result,null));
        CatalystRouteBindings.Binding binding=new CatalystRouteBindings.Binding(19,"molded",
                Collections.singletonMap("mold",press.inventorySlot(9,6,3)),Collections.singletonList("press"),"result","setup");
        Map<String,Capacity> caps=new LinkedHashMap<>(),otherCaps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(first,INGOT),Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(SECOND,BASE),Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.alternativeItemKey(SECOND,BASE,OTHER),Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(OUT,OUTPUT),Capacity.item(64,64));
        otherCaps.put(SerialRecipeConfiguration.itemKey(press,OUTPUT),Capacity.item(64,64));
        otherCaps.put(SerialRecipeConfiguration.itemKey(result,"product"),Capacity.item(64,64));
        List<Group> groups=Arrays.asList(new Group(20,alloy.recipeKey,IDS,caps),
                new Group(19,molded.recipeKey,Arrays.asList("setup","press","result"),otherCaps));
        List<SlotCandidates> slots=Arrays.asList(
                new SlotCandidates(20,"first",true,false,first,null,Collections.singletonList(new Candidate(false,INGOT,1,"NEI",true))),
                new SlotCandidates(20,"second",true,false,SECOND,null,Arrays.asList(
                        new Candidate(false,BASE,4,"NEI",true),new Candidate(false,OTHER,4,"NEI",true))));
        route=new SerialRoute("world",PLAYER,0,nodes).withCatalystBindings(Collections.singletonList(binding))
                .withRecipes(new SerialRecipeConfiguration(groups,slots));
        selected=new LinkedHashMap<>();selected.put("first",INGOT);selected.put("second",OTHER);
    }
    public static void main(String[] args)throws Exception {
        new SerialSlotCatalystLedgerTest(3).checkBatch();
        new SerialSlotCatalystLedgerTest(-1).checkUnsided();
        System.out.println("SerialSlotCatalystLedgerTest: "+checks+" checks passed");
    }
    private void checkUnsided()throws IOException {
        SerialRecipePlan.Batch batch=SerialRecipePlan.batchWithSlotInputs(plan,route,20,2,2,selected);
        CatalystLedger ledger=new CatalystLedger(Files.createTempDirectory(Paths.get("build"),"slot-ledger-"),route,plan);
        Snapshot first=ledger.write(ledger.read().withBatch(batch).withProgress(0,2,0));
        reject(()->ledger.write(first.withPending(intent(TaskSession.Kind.FEED,INGOT,2,BAG,FIRST))),"无面端点不能改用指定面");
        feed(ledger,first,INGOT,2,route.nodes.get(0).item);
    }
    private void checkBatch()throws IOException {
        SerialRecipePlan.Batch batch=SerialRecipePlan.batchWithSlotInputs(plan,route,20,2,2,selected);
        check(batch.nodes.get(0).amount==2&&batch.nodes.get(1).amount==8&&OTHER.equals(batch.nodes.get(1).identity),
                "两份按实际候选冻结为两件和八件");
        Path folder=Files.createTempDirectory(Paths.get("build"),"slot-ledger-");UUID run=UUID.randomUUID();
        CatalystLedger ledger=new CatalystLedger(folder,route,plan,run);
        Snapshot initial=ledger.read();
        reject(()->ledger.write(initial.withBatch(20,2,IDS).withProgress(0,2,0)),"不能把旧无身份记录猜成默认候选");
        reject(()->ledger.write(initial.withBatch(forged(batch,2,INGOT)).withProgress(0,2,0)),"第二槽冒用第一槽候选");
        reject(()->ledger.write(initial.withBatch(forged(batch,17,OTHER)).withProgress(0,17,0)),"不能用十七份突破第二槽容量");
        Snapshot first=ledger.write(initial.withBatch(batch).withProgress(0,2,0));
        check(new CatalystLedger(folder,route,plan,run).read().batch.slotInputs.equals(selected),"磁盘重读保留逐槽实际身份");
        reject(()->ledger.write(first.withProgress(0,0,0)),"没有写前请求不能直接推进投料");
        Snapshot firstDone=feed(ledger,first,INGOT,2,FIRST);
        reject(()->ledger.write(firstDone.withProgress(1,4,0)),"第二槽不能按单份进入");
        Snapshot second=ledger.write(firstDone.withProgress(1,8,0));
        reject(()->ledger.write(second.withPending(intent(TaskSession.Kind.FEED,BASE,8,BAG,SECOND))),"不能换成本槽另一个合法候选");
        reject(()->ledger.write(second.withPending(intent(TaskSession.Kind.FEED,OTHER,8,BAG,FIRST))),"不能把正确候选投进另一槽");
        reject(()->ledger.write(second.withPending(intent(TaskSession.Kind.FEED,OTHER,9,BAG,SECOND))),"不能超过本槽剩余数量");
        reject(()->ledger.write(second.withPending(intent(TaskSession.Kind.FEED,OTHER,8,BAG,SECOND.inventorySlot(9,6,-1)))),"有面端点不能改成无面");
        for(Endpoint invalid:Arrays.asList(Endpoint.player("world",0,PLAYER,"other",1,0),
                Endpoint.player("world",0,PLAYER,NearbyInventoryAdapter.BACKPACK,2,0),
                Endpoint.player("world",0,PLAYER,NearbyInventoryAdapter.BACKPACK,1,36))){
            reject(()->ledger.write(second.withPending(intent(TaskSession.Kind.FEED,OTHER,8,invalid,SECOND))),"拒绝虚假背包来源");
        }
        Snapshot split=feed(ledger,second,OTHER,3,SECOND.inventorySlot(9,6,4));
        Snapshot secondDone=feed(new CatalystLedger(folder,route,plan,run),split,OTHER,5,SECOND);
        Snapshot collecting=ledger.write(secondDone.withProgress(2,0,0));
        Map<String,Object> receipt=intent(TaskSession.Kind.COLLECT,OUTPUT,2,OUT,BAG);
        Snapshot pending=ledger.write(collecting.withPending(receipt));
        Snapshot collected=ledger.write(pending.confirmed(receipt).withCollectionProgress(Collections.singletonList(2L)));
        Snapshot end=ledger.write(collected.withProgress(route.nodes.size(),0,0));
        Snapshot goal=ledger.write(end.withProgress(-1,0,1));
        check(goal.batch==null&&goal.rounds==1&&goal.pending==null,"两槽投料及收货均已确认后才结束批次");
        Snapshot next=ledger.write(goal.withBatch(SerialRecipePlan.batch(plan,route,19,1,1)).withProgress(3,0,1));
        check(next.batch.slotInputs.isEmpty()&&next.batchRecipeNodeId==19,"下一配方仍可走普通催化剂检查点");
    }

    private static SerialRecipePlan.Batch forged(SerialRecipePlan.Batch batch,long runs,String second){
        List<SerialRoute.Node> altered=Arrays.asList(batch.nodes.get(0),
                new SerialRoute.Node("second",SerialRoute.Kind.ITEM_INPUT,second,8,SECOND,null),batch.nodes.get(2));
        return new SerialRecipePlan.Batch(20,runs,altered,null,0,0,Collections.emptyMap(),Collections.emptyMap(),true);
    }
    private static Snapshot feed(CatalystLedger ledger,Snapshot before,String item,long amount,Endpoint slot)throws IOException {
        Map<String,Object> request=intent(TaskSession.Kind.FEED,item,amount,BAG,slot);
        Snapshot pending=ledger.write(before.withPending(request));
        reject(()->ledger.write(pending.withProgress(before.nextNode,before.remaining-amount,0)),"待确认请求不能推进投料");
        reject(()->ledger.write(pending.confirmed(request).withProgress(before.nextNode,before.remaining-1,0)),"回执数量必须匹配");
        Snapshot done=ledger.write(pending.confirmed(request).withProgress(before.nextNode,before.remaining-amount,0));
        check(done.pending==null&&done.remaining==before.remaining-amount,"按同一投料请求确认本槽实际进度");
        return done;
    }
    private interface Action {void run()throws IOException;}
    private static void reject(Action action,String message){
        try{action.run();}catch(IllegalArgumentException|IOException expected){checks++;return;}
        throw new AssertionError(message);
    }
    private static Map<String,Object> intent(TaskSession.Kind kind,String item,long amount,Endpoint from,Endpoint to){
        return new TransferIntent("task","alloy",1,UUID.randomUUID().toString(),0,"episode",1,kind,item,amount,
                from,to,amount,0,64,64,0,0).toData();
    }
    private static void check(boolean ok,String message){if(!ok){throw new AssertionError(message);}checks++;}
}
