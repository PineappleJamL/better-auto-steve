package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 实际取料和写前回执验证。覆盖机器限量、运输限量及收货后的连续调度。 */
public final class SerialFluidPickupTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String WATER="5:water:null",FULL="filled-cell";
    private static final Endpoint CHEST=Endpoint.inventory("world",0,8,4,0,3,0,1);
    private static final Endpoint OUT=Endpoint.inventory("world",0,9,4,0,2,1,1);
    private static final Endpoint ITEM=OUT.inventorySlot(2,0,1),OIL_CELL=CHEST.inventorySlot(3,1,1);
    private static final Endpoint ORE=CHEST.inventorySlot(3,2,1);
    private static final Address SOURCE=new Address("world",0,6,4,0,1);

    public static void main(String[] args)throws Exception {
        Fixture stored=new Fixture(true,1,3);
        stored.untilFirstFeed();
        stored.check(stored.access.values.get(CHEST.physicalSlotId()).count==2,"三个机器批次应在首次投液前取齐三件");
        stored.finishThreeBatches();
        Fixture tank=new Fixture(false,1,3);
        tank.untilFirstFeed();
        tank.check(tank.access.fluidByPort.get(6)==2000,"跨机器批次一次备三桶水");
        Fixture limited=new Fixture(false,1,1);
        limited.untilFirstFeed();
        limited.check(limited.access.fluidByPort.get(6)==4000,"只有一桶时先投本批，不能因缺额外桶而停工");
        Fixture split=new Fixture(true,2,3);
        split.untilFirstFeed();
        split.check(split.access.values.get(CHEST.physicalSlotId()).count==2,"同液多入口合并取料，投量仍按单入口");
        Fixture mixed=new Fixture(true,1,3,true);
        mixed.access.delayWalk=true;
        mixed.untilFirstFeed();
        mixed.check(mixed.access.values.get(OIL_CELL.physicalSlotId()).count==2
                &&mixed.access.values.get(CHEST.physicalSlotId()).count==2
                &&mixed.access.actions.indexOf("FEED")>mixed.access.actions.lastIndexOf("TAKE"),
                "首次物品投料前先备齐水和油，取载体不能算作已投");
        Fixture fluidFirst=new Fixture(true,1,3,true,true);
        fluidFirst.access.delayWalk=true;
        fluidFirst.untilFirstFeed();
        fluidFirst.check(fluidFirst.access.values.get(ORE.physicalSlotId()).count==2
                &&fluidFirst.access.values.get(OIL_CELL.physicalSlotId()).count==2
                &&fluidFirst.access.values.get(CHEST.physicalSlotId()).count==2
                &&!fluidFirst.access.actions.contains("FEED"),"首节点为流体时，首投前从仓储取齐物品和两种流体");
        Fixture emptyIngredient=new Fixture(false,1,3,false,true);
        for(int tick=0;tick<300;tick++){emptyIngredient.access.sequence++;emptyIngredient.run.tick();}
        emptyIngredient.check(emptyIngredient.run.running()&&emptyIngredient.access.fluidJournalWrites==0
                &&emptyIngredient.access.actions.isEmpty()&&emptyIngredient.run.status().toString().contains("容器"),
                "三批的三件整件原料均须保护，等待额外容器");
        Fixture spare=new Fixture(false,1,5,false,true);
        spare.untilFirstFeed();
        spare.check(spare.access.drainedSlots.size()==2,"全树预留三件空桶后只应动用两件富余空桶");
        Fixture linked=new Fixture(false,1,3,false,false,1);
        linked.untilFirstFeed();
        linked.check(linked.access.drainedSlots.size()==2,"链接子任务不得用父任务预留的一件空桶取液");
        Fixture prior=new Fixture(true,1,3);
        prior.access.bag.set(7,new Stack(FULL,2,64,64));
        prior.untilFirstFeed();
        prior.check(prior.access.values.get(CHEST.physicalSlotId()).count==4,"跨批总量先抵扣已有两桶");
        Fixture tight=new Fixture(true,1,3);
        for(int slot=0;slot<34;slot++){tight.access.bag.set(slot,new Stack("held",64,64,64));}
        tight.untilFirstFeed();
        tight.check(tight.access.values.get(CHEST.physicalSlotId()).count==4,"空间不足时只搬当前批，不占用返还位");
        new Fixture(2).finishTankBatches(2,1);
        Fixture carried=new Fixture(1);
        carried.access.bag.set(2,new Stack("filled-1000",1,64,64));
        carried.access.carrierAmounts.put(2,1000);
        carried.finishTankBatches(1,1,1);
        Fixture none=new Fixture(0);
        for(int i=0;i<150&&none.run.running();i++){none.access.sequence++;none.run.tick();}
        none.check(none.run.running()&&none.run.status().toString().contains("容器")&&none.access.fluidJournalWrites==0
                &&none.access.fluidByPort.get(6)==5000&&none.access.actions.isEmpty(),
                "储罐足量但没有桶时保持等待，不能派发搬运");
        none.access.bag.set(2,new Stack("empty",1,64,64));none.access.carrierCapacities.put(2,1000);
        none.untilFirstFeed();
        none.check(none.access.drainedSlots.size()==1,"补桶后自动恢复且只取当前批次一件");
        System.out.println("SerialFluidPickupTest: passed");
    }

    private static final class Fixture {
        final FakeAccess access=new FakeAccess();
        final SerialRouteRun run;
        final int unit;

        /** 机器能一次做完三份，只有背包中的运输容器限制每个批次。 */
        Fixture(int buckets)throws Exception {
            this(false,1,buckets,false,false,0,1);
            access.fluidByPort=new LinkedHashMap<Integer,Integer>(access.fluidByPort){
                private static final long serialVersionUID=1L;
                @Override public Integer getOrDefault(Object key,Integer fallback){
                    // 夹具中的真实填充回调更新 fluidAmount，抽液回调按仓储坐标扣量。
                    return Integer.valueOf(9).equals(key)?Integer.valueOf(access.fluidAmount):super.getOrDefault(key,fallback);
                }
            };
            // 两只满载单元合堆后，首个可用返还位置仍是夹具已登记容器能力的原槽。
            access.bag.set(0,new Stack("held",64,64,64));access.bag.set(1,new Stack("held",64,64,64));
            access.knownCarrierContents.put("filled-1000",new Contents(WATER,1000,true));
        }
        Fixture(boolean stored,int ports,int capacity)throws Exception {
            this(stored,ports,capacity,false);
        }
        Fixture(boolean stored,int ports,int capacity,boolean mixed)throws Exception {
            this(stored,ports,capacity,mixed,false);
        }
        Fixture(boolean stored,int ports,int capacity,boolean mixed,boolean fluidFirst)throws Exception {
            this(stored,ports,capacity,mixed,fluidFirst,0);
        }
        Fixture(boolean stored,int ports,int capacity,boolean mixed,boolean fluidFirst,int parentHeld)throws Exception {
            this(stored,ports,capacity,mixed,fluidFirst,parentHeld,64);
        }
        Fixture(boolean stored,int ports,int capacity,boolean mixed,boolean fluidFirst,int parentHeld,int outputPerRun)throws Exception {
            unit=1000/ports;
            access.realFluid=true;access.autoProduce=false;access.fluidTankCapacity=ports==1?8000:unit;
            access.fluidTotals=Collections.emptyMap();
            Map<String,Long> fluids=new LinkedHashMap<>();fluids.put(WATER,1000L);
            if(mixed){fluids.put("3:oil:null",1000L);}
            String ingredient=mixed?"ore":"empty";
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"water-use","product",3L*outputPerRun,outputPerRun,
                    mixed||fluidFirst?Collections.singletonMap(ingredient,1L):Collections.emptyMap(),Collections.emptyMap(),fluids,Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("pickup",Collections.singletonList(recipe),Collections.singletonList(0));
            List<SerialRoute.Node> steps=new ArrayList<>();
            List<String> ids=new ArrayList<>();
            Map<String,Capacity> limits=new LinkedHashMap<>();
            if(mixed&&!fluidFirst){
                access.bag.set(4,new Stack("ore",3,64,64));
                steps.add(new SerialRoute.Node("ore",SerialRoute.Kind.ITEM_INPUT,"ore",1,ITEM,null));
                limits.put(SerialRecipeConfiguration.itemKey(ITEM,"ore"),Capacity.item(64,64));
            }
            for(int i=0;i<ports;i++){
                Address input=new Address("world",0,9+i,4,0,1);
                steps.add(new SerialRoute.Node("water"+i,SerialRoute.Kind.FLUID_INPUT,WATER,unit,null,input));
                limits.put(SerialRecipeConfiguration.fluidKey(input,WATER),Capacity.fluid(access.fluidTankCapacity));
            }
            if(fluidFirst){
                if(mixed){access.values.put(ORE.physicalSlotId(),new Stack("ore",5,64,64));}
                steps.add(new SerialRoute.Node("item",SerialRoute.Kind.ITEM_INPUT,ingredient,1,ITEM,null));
                limits.put(SerialRecipeConfiguration.itemKey(ITEM,ingredient),Capacity.item(64,64));
            }
            if(mixed){
                Address oil=new Address("world",0,12,4,0,1);
                access.knownCarrierContents.put("oil-cell",new Contents("3:oil:null",1000,true));
                access.values.put(OIL_CELL.physicalSlotId(),new Stack("oil-cell",5,64,64));
                steps.add(new SerialRoute.Node("oil",SerialRoute.Kind.FLUID_INPUT,"3:oil:null",1000,null,oil));
                limits.put(SerialRecipeConfiguration.fluidKey(oil,"3:oil:null"),Capacity.fluid(access.fluidTankCapacity));
            }
            steps.add(new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"product",outputPerRun,OUT,null));
            limits.put(SerialRecipeConfiguration.itemKey(OUT,"product"),Capacity.item(64,64));
            for(SerialRoute.Node step:steps){ids.add(step.id);}
            Group group=new Group(0,recipe.recipeKey,ids,limits);
            SerialRoute route=new SerialRoute("world",PLAYER,0,steps).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
            StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0);
            if(stored){
                access.knownCarrierContents.put(FULL,new Contents(WATER,1000,true));
                access.values.put(CHEST.physicalSlotId(),new Stack(FULL,5,64,64));
                saved=saved.putStorageContainer(CHEST,3);
            }else{
                access.combinationCarriers=true;
                access.fluidByPort=new LinkedHashMap<>();access.fluidByPort.put(6,5000);
                for(int slot=2;slot<2+capacity;slot++){
                    access.bag.set(slot,new Stack("empty",1,64,64));access.carrierCapacities.put(slot,1000);
                }
                saved=saved.putFluidPort(0,TaskConfiguration.Role.SOURCE,WATER,SOURCE);
            }
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved,
                    parentHeld==0?null:SerialRouteRun.Missing.preflight("product",false,192,192));
            if(parentHeld>0){
                ChainStock.Bag held=new ChainStock.Bag();held.items.put("empty",(long)parentHeld);
                port.inheritSupplyStock(new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved),held);
            }
            run=new SerialRouteRun(route,port);
        }
        void untilFirstFeed(){
            for(int i=0;i<600&&run.running()&&run.missing()==null&&access.filledSlots.isEmpty();i++){
                if(access.fluidGate!=null){access.fluidGate.complete(null);}
                access.sequence++;run.tick();
            }
            check(access.fluidAmount==unit,"首笔投液必须等于本批单入口量");
        }
        void finishThreeBatches(){
            for(int i=0;i<900&&run.running()&&run.missing()==null;i++){
                if(access.fluidGate!=null){access.fluidGate.complete(null);}
                if(access.fluidAmount==1000){
                    access.fluidAmount=0;
                    access.values.put(OUT.physicalSlotId(),new Stack("product",64,64,64));
                }
                access.sequence++;run.tick();
            }
            check("COMPLETED".equals(run.status().get("phase"))&&access.filledSlots.size()==3
                    &&access.actions.stream().filter("TAKE"::equals).count()==1
                    &&access.bag.stream().filter(slot->"product".equals(slot.item)).mapToLong(slot->slot.count).sum()==192,
                    "仅一次取三桶，每批仅投一桶，三次收齐 192 件后完成");
        }
        void finishTankBatches(int... batches){
            int initial="filled-1000".equals(access.bag.get(2).item)?1:0;
            int produced=0,delay=0;
            for(int i=0;i<1600&&run.running()&&run.missing()==null;i++){
                Map<String,Object> status=run.status();
                if("water0".equals(status.get("nodeId"))){
                    check(produced<batches.length&&((Number)status.get("nodeAmount")).longValue()==1000L*batches[produced],
                            "首次投料前必须冻结当前容器能承载的最大完整配方批次，批次 "+produced);
                }
                if("output".equals(status.get("nodeId"))&&access.fluidAmount>0){
                    int amount=batches[produced++];
                    check(access.fluidAmount==1000*amount,"投液核实后才按本批产率生成收货夹具");
                    access.fluidAmount=0;
                    access.values.put(OUT.physicalSlotId(),new Stack("product",amount,64,64));
                }
                if(access.actions.size()==1&&access.durable.get("receipt")!=null&&delay<12){
                    delay++;
                    check(access.filledSlots.size()==batches[0]&&access.drainedSlots.size()==batches[0]-initial,
                            "前批收货回执延迟时，不启动下批取液或投液");
                }else if(access.fluidGate!=null){access.fluidGate.complete(null);}
                access.sequence++;run.tick();
            }
            check("COMPLETED".equals(run.status().get("phase"))&&produced==batches.length&&delay==12
                    &&access.filledSlots.size()==3&&access.drainedSlots.size()==3-initial
                    &&access.fluidByPort.get(6)==2000+initial*1000
                    &&access.bag.stream().filter(slot->"product".equals(slot.item)).mapToInt(slot->slot.count).sum()==3,
                    "已收货后复用空桶，只取缺量并收齐三件");
        }
        void check(boolean ok,String reason){
            if(!ok){throw new AssertionError(reason+" "+run.status()+" moves="+access.movedFluidAmounts+" actions="+access.actions);}
        }
    }
}
