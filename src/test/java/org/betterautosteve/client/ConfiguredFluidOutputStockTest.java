package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Observation;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 分组任务通过正式盘点和取料入口复用机器输出，对照组另授同罐另一面为共享来源。 */
public final class ConfiguredFluidOutputStockTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String WATER="5:water:null";
    private static final Address SOURCE=new Address("world",0,8,4,0,1);
    private static final Address OTHER_SIDE=new Address("world",0,8,4,0,2);
    private static final Address INPUT=new Address("world",0,4,4,0,1);
    private static final Endpoint RAW=Endpoint.inventory("world",0,SOURCE.x,4,0,2,0,1);
    private static final Endpoint PRODUCT=Endpoint.inventory("world",0,4,4,0,2,1,1);
    private enum Output { DIRECT, COLLECTION, SHARED, UNRESOLVED }

    public static void main(String[] args)throws Exception {
        List<String> errors=new ArrayList<>();
        for(int carried:new int[]{1000,400,0}){
            Fixture stock=new Fixture(1000,Output.COLLECTION,false);
            stock.access.delayWalk=true;
            stock.access.knownCarrierContents.put("cell",new org.betterautosteve.inventory.GenericFluidTransfer.Contents(
                    WATER,Math.max(1,carried),true));
            if(carried>0){stock.access.bag.set(0,new Stack("cell",1,64,64));}
            stock.advance();
            int reads=stock.access.tankPolls;
            String evidence="water carried="+carried+" stops="+(stock.access.arrived==null?0:1)+" portReads="+reads;
            System.out.println(evidence);
            if(!"COMPLETED".equals(stock.run.status().get("phase"))||!stock.untouched()
                    ||(stock.access.arrived==null)!=(carried==1000)||reads!=(carried==1000?0:1)){
                errors.add(evidence+" "+stock.run.status());
            }
        }
        Fixture insufficient=new Fixture(3000,Output.COLLECTION,false);
        insufficient.access.independentSideAmount=1500;
        insufficient.advance();
        if(!insufficient.missingRaw(2)||insufficient.access.tankPolls!=2||insufficient.access.goalFluidPolls>2){
            errors.add("多面均不足，应逐面核实且不随每面重复扫描背包 "+insufficient.access.goalFluidPolls);
        }
        for(Output output:Arrays.asList(Output.DIRECT,Output.COLLECTION)){
            Fixture ready=new Fixture(1000,output,false);
            ready.advance();
            if(!"COMPLETED".equals(ready.run.status().get("phase"))||!ready.untouched()){
                errors.add("已有 1000 mB 成品应直接完成 "+output+" "+ready.run.status());
            }
            Fixture partial=new Fixture(2000,output,false);
            partial.advance();
            if(!partial.missingRaw(1)||!partial.untouched()){
                errors.add("同一现货跨面只抵扣一次，剩余一份原料 "+output+" "+partial.run.status());
            }
            partialStockWaitsForNewOutput(output,errors);
            Fixture wrong=new Fixture(1000,output,false);
            wrong.access.fluidName="lava";
            wrong.advance();
            if(!wrong.missingRaw(1)||!wrong.untouched()){errors.add("错误流体不能抵扣或搬运 "+wrong.run.status());}
        }
        for(Output output:Arrays.asList(Output.DIRECT,Output.COLLECTION)){
            Fixture other=new Fixture(1000,output,true,"4:lava:null");
            other.access.fluidName="lava";
            other.access.bag.set(5,new Stack("empty",1,64,64));
            other.access.carrierCapacities.put(5,1000);
            other.advance();
            if(!other.access.drainedPorts.equals(Collections.singletonList(SOURCE.x))
                    ||!"4:lava:null".equals(other.access.lastDrainedIdentity)||other.access.fluidByPort.get(SOURCE.x)!=0
                    ||!other.access.actions.isEmpty()){
                errors.add("已绑定水输出口的旧熔岩应按实际身份供下游取用 "+output+" "+other.run.status());
            }
            Fixture duplicate=new Fixture(2000,output,true,"4:lava:null");
            duplicate.access.fluidName="lava";
            duplicate.advance();
            SerialRouteRun.Missing missing=duplicate.run.missing();
            if(missing==null||!missing.fluid||!"4:lava:null".equals(missing.identity)||missing.amount!=1000||!duplicate.untouched()){
                errors.add("已绑定异液多面可见时只抵扣一份 "+output+" "+duplicate.run.status());
            }
        }
        Fixture changed=new Fixture(1000,Output.DIRECT,true,"4:lava:null");
        changed.access.fluidName="lava";changed.access.delayWalk=true;
        changed.access.bag.set(5,new Stack("empty",1,64,64));
        changed.access.carrierCapacities.put(5,1000);
        boolean changedSource=false;
        for(int tick=0;tick<500&&changed.run.running()&&changed.access.fluidWrites==0;tick++){
            if(changed.access.fluidGate!=null){changed.access.fluidGate.complete(null);}
            changed.access.sequence++;changed.run.tick();
            if("input".equals(changed.run.status().get("nodeId"))&&changed.access.walk!=null&&changed.access.walk.x==SOURCE.x){
                changedSource=true;changed.access.fluidTankCapacity=8000;
            }
        }
        if(!changedSource||!"BLOCKED".equals(changed.run.status().get("phase"))||!changed.untouched()){
            errors.add("下游重访时绑定罐容量已改变，应保留原液并停止 "+changed.run.status());
        }
        Fixture denied=new Fixture(1000,Output.DIRECT,false);
        java.lang.reflect.Constructor<Observation> observation=Observation.class.getDeclaredConstructor(
                Address.class,List.class,String.class,Boolean.class,Boolean.class);
        observation.setAccessible(true);
        denied.access.fluid=observation.newInstance(SOURCE,denied.access.pollFluid(SOURCE,WATER,false).tanks,WATER,false,false);
        denied.advance();
        if(!denied.missingRaw(1)||!denied.untouched()){errors.add("拒绝抽液的端口不能作为现货 "+denied.run.status());}
        Fixture overlap=new Fixture(2000,Output.SHARED,true);
        overlap.advance();
        if(!overlap.missingRaw(1)||!overlap.untouched()){errors.add("输出与共享来源指向同一储罐时只算一次 "+overlap.run.status());}
        independentOutputMustNotSpendOtherSidesCredit(errors);
        Fixture wider=new Fixture(1000,Output.SHARED,false);
        wider.access.independentSideAmount=100;
        wider.advance();
        if(!"COMPLETED".equals(wider.run.status().get("phase"))||!wider.untouched()){
            errors.add("先看到可抽 100 mB，另一面单独足量 1000 mB 时应达标 "+wider.run.status());
        }
        for(Output output:Output.values()){
            Fixture intermediate=new Fixture(1000,output,true);
            intermediate.access.bag.set(2,new Stack("filled-600",1,64,64));
            intermediate.access.carrierAmounts.put(2,600);
            intermediate.access.fluidTotals=Collections.singletonMap(WATER,600L);
            intermediate.access.bag.set(5,new Stack("empty",1,64,64));
            intermediate.access.carrierCapacities.put(5,1000);
            intermediate.advance();
            FakeAccess access=intermediate.access;
            if(!access.drainedPorts.equals(Collections.singletonList(SOURCE.x))
                    ||!access.movedFluidAmounts.equals(Collections.singletonList(400))
                    ||!WATER.equals(access.lastDrainedIdentity)||access.fluidByPort.get(SOURCE.x)!=600
                    ||!access.actions.isEmpty()||access.fluidReplaces!=1){
                errors.add("背包已有 600 mB 时只从上游已配输出取 400 mB，不投上游原料 "
                        +output+" "+intermediate.run.status()+" moves="+access.movedFluidAmounts);
            }
            // 不确认这次抽液回执的持久化，后续 tick 不能再次抽取或向下游注液。
            for(int tick=0;tick<20;tick++){access.sequence++;intermediate.run.tick();}
            if(access.fluidGate==null||access.fluidGate.isDone()||access.fluidWrites!=1||access.fluidReplaces!=1
                    ||access.durable.get("receipt")==null||!access.filledSlots.isEmpty()){
                errors.add("等待抽液确认期间不能二次搬运 "+output+" "+intermediate.run.status());
            }
        }
        if(!errors.isEmpty()){throw new AssertionError(String.join("\n",errors));}
        System.out.println("ConfiguredFluidOutputStockTest: 31 checks passed");
    }

    private static void independentOutputMustNotSpendOtherSidesCredit(List<String> errors)throws Exception {
        Fixture fixture=new Fixture(2000,Output.SHARED,false);
        FakeAccess access=fixture.access;
        access.independentSideAmount=1000;
        access.fluidByPort.put(SOURCE.x,0);
        access.bag.set(0,new Stack("raw",2,64,64));
        access.bag.set(2,new Stack("empty",1,64,64));
        access.carrierCapacities.put(2,1000);
        fixture.advanceWithCarriers();
        if(!fixture.waitedForOutput||!access.actions.equals(Collections.singletonList("FEED"))
                ||!access.drainedPorts.isEmpty()||access.bag.get(0).count!=1){
            errors.add("共享面已有 1000 mB，独立输出面为空时仅投一份并等待 "+fixture.run.status()+" "+access.actions);
            return;
        }
        access.fluidByPort.put(SOURCE.x,1000);
        fixture.advanceWithCarriers();
        if(!"COMPLETED".equals(fixture.run.status().get("phase"))||!access.actions.equals(Collections.singletonList("FEED"))
                ||access.bag.get(0).count!=1||!access.movedFluidAmounts.equals(Collections.singletonList(1000))
                ||fixture.carriedWater()!=1000||access.independentSideAmount!=1000||access.fluidByPort.get(SOURCE.x)!=0){
            errors.add("独立输出面新增 1000 mB 应与共享面未动的 1000 mB 合计达标 "+fixture.run.status()
                    +" actions="+access.actions+" moves="+access.movedFluidAmounts+" carriers="+access.carrierAmounts);
        }
    }

    private static void partialStockWaitsForNewOutput(Output output,List<String> errors)throws Exception {
        Fixture fixture=new Fixture(2000,output,false);
        FakeAccess access=fixture.access;
        // 额外保留一份原料，确保无二次投料并非因原料耗尽。
        access.bag.set(0,new Stack("raw",2,64,64));
        for(int slot:new int[]{2,5}){
            access.bag.set(slot,new Stack("empty",1,64,64));
            access.carrierCapacities.put(slot,1000);
        }
        fixture.advanceWithCarriers();
        if(!fixture.waitedForOutput||!fixture.run.running()||fixture.run.missing()!=null||!access.actions.equals(Collections.singletonList("FEED"))
                ||access.bag.get(0).count!=1||!access.movedFluidAmounts.equals(Collections.singletonList(1000))
                ||fixture.carriedWater()!=1000||access.fluidByPort.get(SOURCE.x)!=0){
            errors.add("已有 1000 mB 只投一份，无新增时保持等待 "+output+" "+fixture.run.status()
                    +" actions="+access.actions+" moves="+access.movedFluidAmounts+" carriers="+access.carrierAmounts);
            return;
        }
        // 已抵扣的旧液装入载体后仍需等待，直到同一输出端再次出现一份。
        access.fluidByPort.merge(SOURCE.x,1000,Integer::sum);
        fixture.advanceWithCarriers();
        if(!"COMPLETED".equals(fixture.run.status().get("phase"))||!access.actions.equals(Collections.singletonList("FEED"))
                ||access.bag.get(0).count!=1||!access.movedFluidAmounts.equals(Arrays.asList(1000,1000))
                ||fixture.carriedWater()!=2000||access.fluidByPort.get(SOURCE.x)!=0){
            errors.add("新增 1000 mB 后须实际收货完成，不能再次投料 "+output+" "+fixture.run.status()
                    +" actions="+access.actions+" moves="+access.movedFluidAmounts+" carriers="+access.carrierAmounts);
        }
    }

    private static final class Fixture {
        final FakeAccess access=new FakeAccess();
        final SerialRouteRun run;
        boolean waitedForOutput;
        Fixture(long target,Output output,boolean intermediate)throws Exception {
            this(target,output,intermediate,WATER);
        }
        Fixture(long target,Output output,boolean intermediate,String consumed)throws Exception {
            boolean collection=output==Output.COLLECTION;
            access.realFluid=true;access.autoProduce=false;access.combinationCarriers=true;
            access.fluidTotals=Collections.emptyMap();
            access.fluidByPort=new LinkedHashMap<>();access.fluidByPort.put(SOURCE.x,1000);
            List<ExecutionPlan.Node> recipes=new ArrayList<>();
            List<SerialRoute.Node> nodes=new ArrayList<>();
            List<Group> groups=new ArrayList<>();
            recipes.add(new ExecutionPlan.Node(0,"water-recipe",WATER,target,1000,Collections.singletonMap("raw",1L),
                    Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB));
            nodes.add(new SerialRoute.Node("raw",SerialRoute.Kind.ITEM_INPUT,"raw",1,RAW,null));
            nodes.add(collection?SerialRoute.Node.collection("water",new SerialRoute.CollectionOutput(
                    Collections.singletonList(new SerialRoute.Resource(true,WATER,1000)),Collections.emptyList(),
                    Arrays.asList(SOURCE,OTHER_SIDE))):new SerialRoute.Node("water",SerialRoute.Kind.FLUID_OUTPUT,WATER,1000,null,SOURCE));
            Map<String,Capacity> capacities=new LinkedHashMap<>();
            capacities.put(SerialRecipeConfiguration.itemKey(RAW,"raw"),Capacity.item(64,64));
            capacities.put(SerialRecipeConfiguration.fluidKey(SOURCE,WATER),Capacity.fluid(4000));
            if(collection){capacities.put(SerialRecipeConfiguration.fluidKey(OTHER_SIDE,WATER),Capacity.fluid(4000));}
            groups.add(new Group(0,"water-recipe",Arrays.asList("raw","water"),capacities));
            boolean sharedGoal=output==Output.SHARED&&!intermediate;
            if(intermediate||sharedGoal){
                // 共享来源须由真实的流体投入授权。独立水目标测试中，另一根的成品已有现货，不再耗水。
                if(sharedGoal){access.bag.set(1,new Stack("product",1,64,64));}
                recipes.add(new ExecutionPlan.Node(1,"consume","product",1,1,Collections.emptyMap(),Collections.emptyMap(),
                        Collections.singletonMap(consumed,target),sharedGoal?Collections.emptyList():Collections.singletonList(0),true));
                nodes.add(new SerialRoute.Node("input",SerialRoute.Kind.FLUID_INPUT,consumed,target,null,INPUT));
                nodes.add(new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"product",1,PRODUCT,null));
                Map<String,Capacity> limits=new LinkedHashMap<>();
                limits.put(SerialRecipeConfiguration.fluidKey(INPUT,consumed),Capacity.fluid(4000));
                limits.put(SerialRecipeConfiguration.itemKey(PRODUCT,"product"),Capacity.item(64,64));
                groups.add(new Group(1,"consume",Arrays.asList("input","out"),limits));
            }
            ExecutionPlan plan=ExecutionPlan.compile("configured-fluid-stock",recipes,
                    sharedGoal?Arrays.asList(0,1):Collections.singletonList(intermediate?1:0));
            if(output==Output.UNRESOLVED){plan=plan.withUnavailableRecipes(Collections.singletonMap(0,"流体上游未解析"));}
            SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
            StationBindings saved=output==Output.SHARED?StationBindings.empty(plan,"world","episode",PLAYER,0)
                    .putFluidPort(1,Role.SOURCE,WATER,OTHER_SIDE):null;
            run=new SerialRouteRun(route,new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved));
        }
        void advance(){
            // 替身逐帧确认写前记录。只观察首次真实抽取，不模拟下游加工。
            for(int tick=0;tick<500&&run.running()&&run.missing()==null&&access.fluidReplaces==0;tick++){
                if(access.fluidGate!=null){access.fluidGate.complete(null);}
                access.sequence++;run.tick();
            }
        }
        long carriedWater(){
            // 相同满载容器会合堆，替身为每个槽记录的是单件液量。
            return access.carrierAmounts.entrySet().stream().mapToLong(entry->
                    (long)entry.getValue()*access.bag.get(entry.getKey()).count).sum();
        }
        void advanceWithCarriers(){
            for(int tick=0;tick<500&&run.running()&&run.missing()==null;tick++){
                if(access.fluidGate!=null){access.fluidGate.complete(null);}
                access.fluidTotals=Collections.singletonMap(WATER,carriedWater());
                access.sequence++;run.tick();
                waitedForOutput|=Boolean.TRUE.equals(run.status().get("waiting"));
            }
        }
        boolean untouched(){return access.actions.isEmpty()&&access.fluidWrites==0&&access.fluidJournalWrites==0;}
        boolean missingRaw(long amount){
            SerialRouteRun.Missing missing=run.missing();
            return missing!=null&&!missing.fluid&&"raw".equals(missing.identity)&&missing.amount==amount;
        }
    }
}
