package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.Arrays;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** 通过正式串行调度和真实写前文件验证跨端点收货。 */
public final class SerialCollectionWorldPortTest {
    private static final String WATER="5:water:null", ACID="4:acid:null";
    private static int checks;

    public static void main(String[] args)throws Exception {
        mixedOutputs();
        fixedCarriersAcrossPorts();
        stopWithUnconfirmedResult();
        catalystStartIgnoresPreviousExecution(false);
        catalystStartIgnoresPreviousExecution(true);
        System.out.println("SerialCollectionWorldPortTest: "+checks+" checks passed");
    }

    private static void catalystStartIgnoresPreviousExecution(boolean recipeMode)throws Exception {
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.autoProduce=false;
        access.bag.set(0,stack("material",2));
        Endpoint feed=Endpoint.inventory("world",0,1,4,0,12,5,1);
        Endpoint catalyst=feed.inventorySlot(12,6,1),output=feed.inventorySlot(12,9,1);
        SerialRoute.Node input=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"material",2,feed,null);
        SerialRoute.Node group=SerialRoute.Node.collection("collect",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"product",2)),Collections.singletonList(output),Collections.emptyList()));
        String player="00000000-0000-0000-0000-000000000001";
        SerialRoute.Node setup=new SerialRoute.Node("catalyst",SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
        SerialRoute route=new SerialRoute("world",player,0,Arrays.asList(setup,input,group)).withCatalystBindings(
                Collections.singletonList(new CatalystRouteBindings.Binding(0,"press",Collections.singletonMap("mold",catalyst),
                        Collections.singletonList(input.id),group.id,setup.id)));
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","product",2,1,Collections.singletonMap("material",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap("mold",1L));
        ExecutionPlan plan=ExecutionPlan.compile("catalyst",Collections.singletonList(recipe),Collections.singletonList(0));
        if(recipeMode){
            Map<String,org.betterautosteve.task.SerialRecipeConfiguration.Capacity> limits=new java.util.LinkedHashMap<>();
            limits.put(org.betterautosteve.task.SerialRecipeConfiguration.itemKey(feed,"material"),
                    org.betterautosteve.task.SerialRecipeConfiguration.Capacity.item(64,64));
            limits.put(org.betterautosteve.task.SerialRecipeConfiguration.itemKey(output,"product"),
                    org.betterautosteve.task.SerialRecipeConfiguration.Capacity.item(64,64));
            route=org.betterautosteve.task.SerialRecipeConfiguration.normalize(plan,route.withRecipes(
                    new org.betterautosteve.task.SerialRecipeConfiguration(Collections.singletonList(
                    new org.betterautosteve.task.SerialRecipeConfiguration.Group(0,"press",Arrays.asList("catalyst","feed","collect"),limits)))));
        }
        CatalystLedger ledger=new CatalystLedger(access.file.getParent(),route,plan);
        access.catalystLedger=ledger;
        ArrayDeque<Runnable> files=new ArrayDeque<>();
        int[] gates={0,0};
        boolean[] registerCurrentUse={false};
        int[] returned={0};
        SerialRouteWorldPort.CatalystOperations operations=new SerialRouteWorldPort.CatalystOperations(){
            public SerialRouteRun.Progress prepare(CatalystRouteBindings.Stage stage,CatalystRunFile checkpoint,
                    SerialRouteWorldPort.CatalystSupply supply)throws Exception {
                gates[0]++;
                check(access.catalystLedger.read().nextNode==0,"催化剂只在独立节点准备，投料不重新装换");
                // 清槽已由专属回归覆盖；本夹具在准备端提供本轮已装配实物。
                access.values.put(catalyst.physicalSlotId(),stack("mold",1));
                if(registerCurrentUse[0]){
                    CatalystLedger.Snapshot current=checkpoint.poll();
                    if(current==null){return SerialRouteRun.Progress.busy();}
                    if(current.debts.isEmpty()){
                        check(access.values.get(catalyst.physicalSlotId()).count==1,"本轮从现场发现匹配的预装催化剂");
                        checkpoint.save(current.withDebt(access.catalystLedger.permittedDebts().get(0)));
                        return SerialRouteRun.Progress.busy();
                    }
                }
                return SerialRouteRun.Progress.done();
            }
            public void requireInPlace(CatalystRouteBindings.Stage stage){gates[1]++;}
            public SerialRouteRun.Progress returnCatalysts(CatalystLedger.Snapshot snapshot,CatalystRunFile checkpoint,
                    SerialRouteWorldPort.CatalystSupply supply){
                if(snapshot.debts.isEmpty()){return SerialRouteRun.Progress.done();}
                check(registerCurrentUse[0]&&access.values.get(output.physicalSlotId()).count==0,
                        "仅在本轮使用且实物收货结束后才归还");
                CatalystLedger.Debt debt=snapshot.debts.get(0);
                Stack item=stack("mold",1),empty=stack(null,0);
                if(snapshot.pending==null){
                    Map<String,Object> request=new java.util.LinkedHashMap<>();
                    request.put("kind","GT_CATALYST");request.put("install",false);request.put("item",debt.identity);
                    request.put("count",debt.amount);request.put("machineSlot",debt.slot.slot);request.put("station",debt.slot.toData());
                    request.put("source",item.toData());request.put("target",empty.toData());
                    checkpoint.save(snapshot.withPending(request));
                }else{
                    Map<String,Object> receipt=new java.util.LinkedHashMap<>();
                    receipt.put("request",snapshot.pending);receipt.put("sourceAfter",empty.toData());receipt.put("targetAfter",item.toData());
                    access.values.put(catalyst.physicalSlotId(),empty);access.bag.set(2,item);returned[0]++;
                    checkpoint.save(snapshot.confirmedCatalyst(receipt).withoutDebt(debt));
                }
                return SerialRouteRun.Progress.busy();
            }
        };
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null,
                Collections.emptyList(),new CatalystRunFile(ledger,files::add),operations);
        SerialRouteRun run=SerialRouteRun.withCatalysts(route,port);
        tick(access,run,4);
        check(access.actions.isEmpty()&&files.size()==1,"首节点检查点未落盘时无实物动作");
        access.values.put(output.physicalSlotId(),stack("previous-plate",2));
        boolean produced=false;
        for(int i=0;i<90&&run.running();i++){
            if(!produced&&access.actions.size()==2&&ledger.read().pending==null){
                produced=true;
                check(ledger.read().collected.stream().allMatch(value->value==0L)
                        &&access.bag.stream().anyMatch(value->"previous-plate".equals(value.item)&&value.count==2),
                        "催化剂检查点结清旧物回执，目标实收仍为零");
                access.values.put(output.physicalSlotId(),stack("product",1));
            }
            tick(access,run,1);
            if(!files.isEmpty()){files.remove().run();}
            if(ledger.read().collected.equals(Collections.singletonList(1L))){break;}
        }
        List<String> firstBatch=recipeMode?Arrays.asList("COLLECT","FEED","COLLECT"):Arrays.asList("FEED","COLLECT","COLLECT");
        check(access.actions.equals(firstBatch)&&ledger.read().pending==null
                &&ledger.read().collected.equals(Collections.singletonList(1L))&&gates[0]>0&&gates[1]==1,
                "盘上收货数量和原请求结清同时确认，投料在已授权且即时核槽后执行："+run.status()+" actions="+access.actions+" recipeMode="+recipeMode);
        run.pause();port.discard();
        CatalystLedger fresh=new CatalystLedger(access.file.getParent(),route,plan);
        access.catalystLedger=fresh;
        access.bag.set(0,stack("product",2));
        SerialRouteWorldPort satisfied=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null,
                Collections.emptyList(),new CatalystRunFile(fresh,files::add),operations);
        SerialRouteRun retry=SerialRouteRun.withCatalysts(route,satisfied);
        tick(access,retry,10);
        check("COMPLETED".equals(retry.status().get("phase"))&&"目标已满足".equals(retry.status().get("reason"))
                &&access.actions.size()==3&&access.values.get(catalyst.physicalSlotId()).count==1&&files.isEmpty(),
                "新轮目标已满足时直接结束，原催化剂留槽，零写入和搬运");

        CatalystLedger next=new CatalystLedger(access.file.getParent(),route,plan);
        access.catalystLedger=next;
        registerCurrentUse[0]=true;
        access.bag.set(0,stack("material",2));
        access.values.remove(catalyst.physicalSlotId());
        access.values.remove(feed.physicalSlotId());
        SerialRouteWorldPort fromFirst=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null,
                Collections.emptyList(),new CatalystRunFile(next,files::add),operations);
        SerialRouteRun renewed=SerialRouteRun.withCatalysts(route,fromFirst);
        for(int i=0;i<70&&renewed.running();i++){
            if(access.actions.size()==4){access.values.put(output.physicalSlotId(),stack("product",2));}
            tick(access,renewed,1);
            if(!files.isEmpty()){files.remove().run();}
        }
        check("COMPLETED".equals(renewed.status().get("phase"))
                &&access.actions.subList(0,3).equals(firstBatch)&&access.actions.subList(3,access.actions.size()).equals(Arrays.asList("FEED","COLLECT"))
                &&access.values.get(output.physicalSlotId()).count==0&&gates[1]==2
                &&ledger.read().collected.equals(Collections.singletonList(1L))
                &&returned[0]==1&&"mold".equals(access.bag.get(2).item)&&next.read().debts.isEmpty(),
                "新轮按现场从首步执行，不继承旧轮部分收货，旧文件保持原证据："+renewed.status()+" actions="+access.actions+" recipeMode="+recipeMode);
    }

    private static void fixedCarriersAcrossPorts()throws Exception {
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.delayWalk=true;
        access.realFluid=true;access.combinationCarriers=true;access.fluidTotals=Collections.emptyMap();
        access.fluidByPort=new java.util.LinkedHashMap<>();access.fluidByPort.put(2,2000);access.fluidByPort.put(5,1000);
        access.bag.set(2,stack("empty",1));access.bag.set(5,stack("empty",1));
        access.carrierCapacities.put(2,1000);access.carrierCapacities.put(5,2000);
        access.fixedCarriers.addAll(Arrays.asList(2,5));
        SerialRoute.Node group=SerialRoute.Node.collection("split",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(true,WATER,3000)),Collections.emptyList(),Arrays.asList(
                new GenericFluidPort.Address("world",0,2,4,0,1),new GenericFluidPort.Address("world",0,5,4,0,1))));
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Collections.singletonList(group));
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe",WATER,3000,1000,Collections.emptyMap(),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,
                ExecutionPlan.compile("split",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int i=0;i<120&&run.running();i++){
            if(access.fluidWrites==2){access.fluidTotals=Collections.singletonMap(WATER,3000L);}
            tick(access,run,1);
        }
        check("COMPLETED".equals(run.status().get("phase")),"1000及2000mB固定载体跨端口完整收齐");
        check(access.drainedPorts.equals(Arrays.asList(2,5))&&access.movedFluidAmounts.equals(Arrays.asList(2000,1000)),"先在大端口用2000容器，小端口留给1000容器");
    }

    private static void mixedOutputs()throws Exception {
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.delayWalk=true;
        access.realFluid=true;
        access.fluidTotals=Collections.emptyMap();
        access.otherFluidName="hydrogen";
        access.autoProduce=false;
        access.bag.set(2,stack("empty",1));
        access.bag.set(3,stack("empty",1));
        Endpoint first=at(2),second=at(4),unbound=Endpoint.inventory("world",0,4,4,0,2,1,1),after=at(6);
        access.values.put(first.physicalSlotId(),stack("product",1));
        access.values.put(second.physicalSlotId(),stack("byproduct",5));
        access.values.put(unbound.physicalSlotId(),stack("product",64));
        GenericFluidPort.Address endpoint=new GenericFluidPort.Address("world",0,2,4,0,1);
        SerialRoute.Node group=SerialRoute.Node.collection("shared",new SerialRoute.CollectionOutput(Arrays.asList(
                new SerialRoute.Resource(false,"product",3),new SerialRoute.Resource(false,"byproduct",2),
                new SerialRoute.Resource(true,WATER,1000),new SerialRoute.Resource(true,ACID,1000)),
                Arrays.asList(first,second),Collections.singletonList(endpoint)));
        SerialRoute.Node following=new SerialRoute.Node("after",SerialRoute.Kind.ITEM_INPUT,"byproduct",1,after,null);
        SerialRouteRun run=run(access,group,following);
        tick(access,run,100);
        check("shared".equals(run.status().get("nodeId"))&&collected(run,0)==1&&collected(run,1)==2,"主产物不足时可以收齐已出现的副产物");
        check(access.values.get(unbound.physicalSlotId()).count==64&&access.values.get(second.physicalSlotId()).count==3,"未绑定槽和副产物超额保留");
        check(!access.actions.contains("FEED"),"流体缺项期间下游零投料");

        access.values.put(first.physicalSlotId(),stack("unconfigured",8));
        access.values.put(second.physicalSlotId(),stack("product",9));
        access.fluidAmount=1500;
        tick(access,run,100);
        check(collected(run,0)==3&&collected(run,2)==1000&&collected(run,3)==0,"同种物品换出口累计，足量流体只收目标额度");
        check(access.fluidAmount==500&&access.values.get(first.physicalSlotId()).count==0
                &&access.values.get(second.physicalSlotId()).count==7
                &&access.bag.stream().anyMatch(stack->"unconfigured".equals(stack.item)&&stack.count==8),
                "已配置收货槽异物进背包，超额目标和流体留在机器");
        check(access.fluidWrites==1&&"shared".equals(run.status().get("nodeId"))&&!access.actions.contains("FEED"),"首种流体已齐仍等第二种");

        access.fluidName="acid";access.fluidAmount=1100;
        tick(access,run,100);
        check("COMPLETED".equals(run.status().get("phase"))&&access.actions.contains("FEED"),"全部确认后才运行后续投料");
        check(access.fluidWrites==2&&access.fluidAmount==100&&access.movedFluidAmounts.equals(Arrays.asList(1000,1000)),"第二种流体沿同一绑定端口收取，各量守恒");
        check(!SerialRuntimeJournal.needsReview(access.file,"world"),"成功搬运提交了结果确认");
    }

    private static void stopWithUnconfirmedResult()throws Exception {
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.delayConfirmation=true;
        Endpoint first=at(2),second=at(4);
        access.values.put(first.physicalSlotId(),stack("product",1));
        access.values.put(second.physicalSlotId(),stack("product",1));
        SerialRoute.Node group=SerialRoute.Node.collection("shared",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"product",2)),Arrays.asList(first,second),Collections.emptyList()));
        SerialRouteRun run=run(access,group);
        tick(access,run,20);
        check(access.delayedConfirmation!=null&&access.transferAttempts==1&&collected(run,0)==0,"实物已搬运但结果尚未确认，进度保持原值且没有第二动作");
        run.pause();access.delayedConfirmation.complete(null);
        tick(access,run,20);
        check(access.transferAttempts==1&&access.values.get(second.physicalSlotId()).count==1,"停止后迟到的结果确认不派发下一件");
    }

    private static SerialRouteRun run(SerialRouteWorldPortTest.FakeAccess access,SerialRoute.Node... nodes){
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Arrays.asList(nodes));
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",3,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("collection",Collections.singletonList(recipe),Collections.singletonList(0));
        return new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null));
    }
    private static void tick(SerialRouteWorldPortTest.FakeAccess access,SerialRouteRun run,int steps){
        for(int tick=0;tick<steps&&run.running();tick++){
            CompletableFuture<Void> gate=access.fluidGate;
            if(gate!=null){gate.complete(null);}
            access.sequence++;run.tick();
        }
    }
    private static long collected(SerialRouteRun run,int index){
        List<?> rows=(List<?>)run.status().get("collectionProgress");
        return ((Number)((Map<?,?>)rows.get(index)).get("collected")).longValue();
    }
    private static Endpoint at(int x){return Endpoint.inventory("world",0,x,4,0,x==4?2:1,0,1);}
    private static Stack stack(String item,int amount){return new Stack(item,amount,64,64);}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
