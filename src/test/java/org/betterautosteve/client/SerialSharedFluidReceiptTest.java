package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Observation;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.SerialRoute.Resource;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 第 27 组第 10 步，两种产物共用三仓。GT 空仓及存放另一种产物时均可能返回 canDrain=false。 */
public final class SerialSharedFluidReceiptTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String IRON="23:gregtech:gt.metaitem.01:2032:null",ACID="21:hydrochloricacid_gt5u:null";
    private static final String CHLORIDE="15:ironiiichloride:null",HYDROGEN="8:hydrogen:null";
    private static final Endpoint BUS=Endpoint.inventory("world",180,24,66,26,5,0,2);
    private static final Address INPUT=new Address("world",180,25,66,26,0);
    private static final List<Address> OUTPUTS=Arrays.asList(new Address("world",180,23,66,26,2),
            new Address("world",180,23,65,26,2),new Address("world",180,23,64,26,2));

    private SerialSharedFluidReceiptTest() { }

    private static SerialRoute route(ExecutionPlan.Node recipe){
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(BUS,IRON),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.fluidKey(INPUT,ACID),Capacity.fluid(8000));
        for(Address output:OUTPUTS){
            limits.put(SerialRecipeConfiguration.fluidKey(output,CHLORIDE),Capacity.fluid(8000));
            limits.put(SerialRecipeConfiguration.fluidKey(output,HYDROGEN),Capacity.fluid(8000));
        }
        Group group=new Group(13,recipe.recipeKey,Arrays.asList("8","9","10"),limits,
                Collections.emptyMap(),recipe.outputFluidsMbPerRun);
        return new SerialRoute("world",PLAYER,180,Arrays.asList(
                new Node("8",Kind.ITEM_INPUT,IRON,1,BUS,null),
                new Node("9",Kind.FLUID_INPUT,ACID,3000,null,INPUT),
                Node.collection("10",new SerialRoute.CollectionOutput(Arrays.asList(
                        new Resource(true,CHLORIDE,1000),new Resource(true,HYDROGEN,3000)),Collections.emptyList(),OUTPUTS))))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
    }

    private static final class Scenario {
        final FakeAccess access=new FakeAccess();
        final SerialRouteRun run;
        final Constructor<Observation> observation=Observation.class.getDeclaredConstructor(
                Address.class,List.class,String.class,Boolean.class,Boolean.class);
        final int[] amounts=new int[3];
        int selected=-1,emptyChecks,otherChecks,deniedChecks;
        boolean produced;
        Scenario(ExecutionPlan.Node captured)throws Exception {
            observation.setAccessible(true);
            // 自备盐酸，只截取这一批两份，不需要运行上游制酸配方。
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(13,captured.recipeKey,captured.output,2000,captured.outputPerRun,
                    captured.inputsPerRun,captured.returnsPerRun,captured.fluidInputsMbPerRun,Collections.emptyList(),true,
                    captured.outputKind,captured.multipleOutputs);
            ExecutionPlan plan=ExecutionPlan.compile("group-27",Collections.singletonList(recipe),Collections.singletonList(13));
            SerialRoute route=route(captured);
            access.autoProduce=false;access.realFluid=true;access.fluidTankCapacity=8000;access.delayWalk=true;
            access.fluidName="hydrochloricacid_gt5u";
            access.fluidTotals=Collections.emptyMap();access.combinationCarriers=true;
            access.knownCarrierContents.put("acid",new Contents(ACID,6000,true));
            access.knownCarrierContents.put("filled-2000",new Contents(CHLORIDE,2000,false));
            access.knownCarrierContents.put("filled-6000",new Contents(HYDROGEN,6000,false));
            access.bag.set(0,new Stack(IRON,2,64,64));access.bag.set(1,new Stack("acid",1,64,64));
            for(int slot:new int[]{2,3}){
                access.bag.set(slot,new Stack("empty",1,64,64));access.fixedCarriers.add(slot);
                access.carrierCapacities.put(slot,slot==2?2000:6000);
            }
            Class<?> type=SerialRouteWorldPort.Access.class;
            SerialRouteWorldPort.Access ports=(SerialRouteWorldPort.Access)Proxy.newProxyInstance(type.getClassLoader(),
                    new Class<?>[]{type},(proxy,method,args)->{
                        if("pollFluid".equals(method.getName())){return poll((Address)args[0],(String)args[1],(Boolean)args[2]);}
                        if("pollInputCleanupTank".equals(method.getName())){select(-1);}
                        try{return method.invoke(access,args);}
                        catch(InvocationTargetException error){throw error.getCause();}
                    });
            run=new SerialRouteRun(route,new SerialRouteWorldPort(ports,()->access.sequence,route,plan,"episode",null));
        }

        // 复用真实转移内核，替身每次只挂载当前被访问的仓，切仓前记住刚才的实物余量。
        void select(int index){
            if(selected==index){return;}
            if(selected>=0){amounts[selected]=access.fluidAmount;}
            selected=index;
            access.fluidName=index<0?"hydrochloricacid_gt5u":index==2?"hydrogen":"ironiiichloride";
            access.fluidAmount=index<0?0:amounts[index];
        }

        Observation poll(Address endpoint,String identity,boolean fill)throws Exception {
            if(endpoint.x==25){select(-1);return access.pollFluid(endpoint,identity,fill);}
            int index=66-endpoint.y;
            if(!OUTPUTS.get(index).toData().equals(endpoint.toData())||fill){throw new AssertionError("越界访问输出仓");}
            select(index);
            Observation seen=access.pollFluid(endpoint,identity,false);
            boolean match=identity.equals(seen.tanks.get(0).identity);
            if(produced){
                if(access.fluidAmount==0){emptyChecks++;}
                else if(!match){otherChecks++;}
                else if(index==0){deniedChecks++;}
            }
            return observation.newInstance(endpoint,seen.tanks,identity,false,match&&index!=0);
        }

        void tick(){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            access.sequence++;run.tick();
        }

        void produce(int denied,int chloride,int hydrogen){
            for(int tick=0;tick<1000&&run.running()&&!"10".equals(run.status().get("nodeId"));tick++){tick();}
            Stack fed=access.values.remove(BUS.physicalSlotId());
            if(!"10".equals(run.status().get("nodeId"))||fed==null||fed.count!=2||access.fluidAmount!=6000
                    ||!access.filledIdentities.equals(Collections.singletonList(ACID))){
                throw new AssertionError("未按书签投入两份铁粉和 6000 mB 盐酸 "+run.status());
            }
            produced=true;amounts[0]=denied;amounts[1]=chloride;amounts[2]=hydrogen;
        }

        void advance(){
            for(int tick=0;tick<1500&&run.running();tick++){
                tick();
                if(Boolean.TRUE.equals(run.status().get("waiting"))){break;}
            }
        }

        void complete(int denied)throws Exception {
            advance();select(-1);
            if(!"COMPLETED".equals(run.status().get("phase"))||!Arrays.equals(amounts,new int[]{denied,0,0})
                    ||!access.actions.equals(Collections.singletonList("FEED"))
                    ||!access.movedFluidAmounts.equals(Arrays.asList(6000,2000,6000))
                    ||otherChecks==0||denied>0&&deniedChecks==0||denied==0&&emptyChecks==0
                    ||SerialRuntimeJournal.needsReview(access.file,"world")){
                throw new AssertionError("各仓应按匹配且允许的流体收齐，拒取仓不动 "+run.status()+access.movedFluidAmounts);
            }
        }
    }

    private static void waitThenCollect(ExecutionPlan.Node recipe)throws Exception {
        Scenario empty=new Scenario(recipe);empty.produce(0,0,0);empty.advance();
        if(!Boolean.TRUE.equals(empty.run.status().get("waiting"))||empty.emptyChecks<6||empty.access.fluidWrites!=1
                ||!empty.access.actions.equals(Collections.singletonList("FEED"))){
            throw new AssertionError("三仓均空时应等待，禁止重投 "+empty.run.status());
        }
        empty.select(-1);
        empty.amounts[1]=2000;empty.amounts[2]=6000;
        empty.complete(0);
    }

    private static void genuineRefusal(ExecutionPlan.Node recipe)throws Exception {
        Scenario denied=new Scenario(recipe);denied.produce(2000,0,6000);denied.advance();
        Map<String,Object> status=denied.run.status();
        String reason=String.valueOf(status.get("reason"));
        List<?> items=(List<?>)status.get("reasonItems");
        TaskFailureFeedback feedback=TaskFailureFeedback.from(status);
        String shown=feedback.lines.toString();
        if(!shown.contains("(23,66,26)")||!shown.contains("还缺 2000 mB")
                ||!shown.contains("取出权限")||!shown.contains("避免重复投料")
                ||feedback.items.size()!=1||!feedback.items.get(0).fluid||!CHLORIDE.equals(feedback.items.get(0).identity)){
            throw new AssertionError("拒取弹窗必须给出实际站点、流体、缺量和已投提醒 "+feedback.lines);
        }
        Map<?,?> item=items.isEmpty()?Collections.emptyMap():(Map<?,?>)items.get(0);
        if(!"BLOCKED".equals(status.get("phase"))||denied.deniedChecks==0
                ||!"(23,66,26)".equals(status.get("failureTarget"))||!"10".equals(status.get("reviewNodeId"))
                ||!CHLORIDE.equals(item.get("identity"))||!Long.valueOf(2000L).equals(item.get("amount"))
                ||!Boolean.TRUE.equals(item.get("fluid"))||!reason.contains("2000")||!reason.contains("23,66,26")
                ||denied.amounts[0]!=2000||denied.access.drainedPorts.size()!=1||!HYDROGEN.equals(denied.access.lastDrainedIdentity)){
            throw new AssertionError("匹配产物确实拒取且其余仓不足，应定位数量与坐标 "+status);
        }
    }

    private static void waitForHydrogen(ExecutionPlan.Node recipe)throws Exception {
        Scenario delayed=new Scenario(recipe);delayed.produce(1000,2000,0);delayed.advance();
        if(!Boolean.TRUE.equals(delayed.run.status().get("waiting"))||delayed.deniedChecks==0
                ||!delayed.access.movedFluidAmounts.equals(Arrays.asList(6000,2000))||delayed.amounts[0]!=1000){
            throw new AssertionError("氯化铁已收够，额外拒取仓不能打断等待氢气 "+delayed.run.status());
        }
        delayed.select(-1);
        delayed.amounts[2]=6000;
        delayed.complete(1000);
    }

    public static void main(String[] args)throws Exception {
        ExecutionPlan.Node recipe=FormalGroup27Test.capturedRecipe(13);
        Scenario available=new Scenario(recipe);available.produce(0,2000,6000);available.complete(0);
        Scenario enough=new Scenario(recipe);enough.produce(1000,2000,6000);enough.complete(1000);
        waitThenCollect(recipe);
        waitForHydrogen(recipe);
        genuineRefusal(recipe);
        System.out.println("SerialSharedFluidReceiptTest passed: 3 hatches / 2 fluids / 5 scenarios");
    }
}
